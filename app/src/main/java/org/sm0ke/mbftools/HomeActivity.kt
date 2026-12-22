package org.sm0ke.mbftools

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import java.io.File
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class HomeActivity : ComponentActivity() {
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val pollingRunnable =
            object : Runnable {
                override fun run() {
                    refreshState()
                    mainHandler.postDelayed(this, POLL_INTERVAL_MS)
                }
            }

    private lateinit var homeStatus: TextView
    private lateinit var homeDetail: TextView
    private lateinit var updateStatus: TextView
    private lateinit var checkUpdatesButton: Button
    @Volatile private var connectedDeviceName: String? = null
    @Volatile private var autoReconnectAttempted = false
    @Volatile private var updateCheckInProgress = false
    private var pendingUpdateApk: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) AppAnalytics.view(this, "home")
        AppLog.init(this)
        AppPrefs.clearCurrentGuideStep(this)
        AppLog.info("Home", "Home screen opened.")
        setContentView(R.layout.activity_home)
        studioNav(R.id.chatHome)

        homeStatus = findViewById(R.id.txtHomeStatus)
        homeDetail = findViewById(R.id.txtHomeDetail)
        updateStatus = findViewById(R.id.txtUpdateStatus)
        checkUpdatesButton = findViewById(R.id.btnHomeCheckUpdates)
        pendingUpdateApk = savedInstanceState?.getString(PENDING_UPDATE_APK_KEY)
                ?.takeIf { it == File(it).name && it.endsWith(".apk", ignoreCase = true) }
                ?.let { File(File(cacheDir, "updates"), it) }
                ?.takeIf { it.isFile }

        findViewById<Button>(R.id.btnManage).setOnClickListener { startActivity(QuestActivity.game(this)) }
        findViewById<Button>(R.id.btnSupport).setOnClickListener { startActivity(QuestActivity.support(this)) }
        findViewById<Button>(R.id.btnHomeAdvanced).setOnClickListener { startActivity(QuestActivity.advanced(this)) }
        checkUpdatesButton.setOnClickListener { checkForUpdates(showNoUpdateToast = true) }
        if (pendingUpdateApk == null) {
            checkForUpdates(showNoUpdateToast = false)
        } else {
            updateStatus.setText(R.string.update_status_downloaded)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(PENDING_UPDATE_APK_KEY, pendingUpdateApk?.name)
    }

    override fun onResume() {
        super.onResume()
        studioAvailability()
        if (redirectToWirelessRequiredIfNeeded()) {
            return
        }
        autoReconnectAttempted = false
        refreshState()
        startPolling()
        resumePendingUpdateInstallIfAllowed()
    }

    override fun onPause() {
        stopPolling()
        super.onPause()
    }

    override fun onDestroy() {
        stopPolling()
        super.onDestroy()
        worker.shutdownNow()
    }

    private fun startPolling() {
        mainHandler.removeCallbacks(pollingRunnable)
        mainHandler.postDelayed(pollingRunnable, POLL_INTERVAL_MS)
    }

    private fun stopPolling() {
        mainHandler.removeCallbacks(pollingRunnable)
    }

    private fun refreshState() {
        worker.execute {
            val setupComplete = AppPrefs.isSetupComplete(this)
            val device =
                    runCatching { AdbManager.getAuthorizedDevices(this).firstOrNull() }.getOrNull()
            connectedDeviceName = device?.name
            val devMode = SetupState.isDeveloperModeEnabled(this)
            val wireless = SetupState.isWirelessDebuggingEnabled(this)

            if (device == null && setupComplete && !autoReconnectAttempted) {
                autoReconnectAttempted = true
                AppLog.info(
                        "Home",
                        "No authorized headset found on open. Re-detecting wireless debug port."
                )
                val reconnectResult = autoReconnectAfterSetup()
                if (reconnectResult.connectedDeviceName != null) {
                    connectedDeviceName = reconnectResult.connectedDeviceName
                    AppLog.info(
                            "Home",
                            "Post-setup reconnect succeeded on port ${reconnectResult.debugPort} for ${reconnectResult.connectedDeviceName}."
                    )
                } else if (reconnectResult.debugPort > 0) {
                    AppLog.warn(
                            "Home",
                            "Detected wireless debug port ${reconnectResult.debugPort}, but reconnect did not authorize a device."
                    )
                } else {
                    AppLog.warn(
                            "Home",
                            "Post-setup reconnect could not detect a usable wireless debug port."
                    )
                }
            }

            runOnUiThread {
                if (redirectToWirelessRequiredIfNeeded()) {
                    return@runOnUiThread
                }
                val connected = connectedDeviceName != null
                homeStatus.text =
                        if (connected) {
                            "Beat Saber " + runCatching { packageManager.getPackageInfo(GAME,0).versionName }.getOrNull().orEmpty().ifBlank { "not installed" }
                        } else {
                            getString(R.string.home_status_setup_complete)
                        }
                homeDetail.text =
                        if (connected) {
                            getString(R.string.home_detail_connected, Build.MODEL)
                        } else {
                            getString(
                                    R.string.home_detail_not_connected,
                                    if (devMode) getString(R.string.status_enabled)
                                    else getString(R.string.status_not_detected),
                                    if (wireless) getString(R.string.status_enabled)
                                    else getString(R.string.status_not_detected)
                            )
                        }
            }
        }
    }

    private fun redirectToWirelessRequiredIfNeeded(): Boolean {
        if (!AppPrefs.isSetupComplete(this)) {
            return false
        }
        if (SetupState.isWirelessDebuggingEnabled(this)) {
            return false
        }
        AppLog.warn("Home", "Wireless Debugging is disabled after setup. Redirecting to blocker screen.")
        startActivity(Intent(this, WirelessDebugRequiredActivity::class.java))
        finish()
        return true
    }

    private fun autoReconnectAfterSetup(): HomeReconnectResult {
        val savedDebugPort = parseAdbPort(AppPrefs.getDebugPort(this))
        val initialPort = savedDebugPort ?: runCatching { AdbManager.detectDebugPort(this) }.getOrDefault(0)
        if (initialPort <= 0) {
            return HomeReconnectResult()
        }

        val connectAttempt = connectWithRecoveredDebugPort(initialPort)
        if (connectAttempt.finalPort > 0) {
            AppPrefs.setDebugPort(this, connectAttempt.finalPort.toString())
        }

        val command = connectAttempt.result.getOrNull()
        if (command != null && isSuccessfulConnect(command)) {
            val deviceName = runCatching { AdbManager.getAuthorizedDevices(this).firstOrNull()?.name }.getOrNull()
            if (deviceName != null) {
                runCatching { AdbManager.grantSelfPermissions(this, deviceName) }
                return HomeReconnectResult(
                        debugPort = connectAttempt.finalPort,
                        connectedDeviceName = deviceName
                )
            }
        }

        return HomeReconnectResult(debugPort = connectAttempt.finalPort)
    }

    private fun connectWithRecoveredDebugPort(initialPort: Int): HomeReconnectAttempt {
        AppPrefs.setDebugPort(this, initialPort.toString())
        val initialResult = runCatching { AdbManager.connect(this, initialPort) }
        if (initialResult.isSuccess && isSuccessfulConnect(initialResult.getOrThrow())) {
            return HomeReconnectAttempt(finalPort = initialPort, result = initialResult)
        }

        val redetectedPort = runCatching { AdbManager.detectDebugPort(this) }.getOrDefault(0)
        if (redetectedPort <= 0) {
            return HomeReconnectAttempt(finalPort = initialPort, result = initialResult)
        }

        AppPrefs.setDebugPort(this, redetectedPort.toString())
        val retryResult = runCatching { AdbManager.connect(this, redetectedPort) }
        return HomeReconnectAttempt(
                finalPort = redetectedPort,
                result = retryResult,
                redetectedPort = redetectedPort
        )
    }

    private fun isSuccessfulConnect(command: AdbCommandResult): Boolean = command.connected()

    private fun checkForUpdates(showNoUpdateToast: Boolean) {
        if (updateCheckInProgress) {
            return
        }

        updateCheckInProgress = true
        updateStatus.text = getString(R.string.update_status_checking)
        checkUpdatesButton.isEnabled = false
        AppLog.info("Updater", "Checking GitHub releases for updates.")

        worker.execute {
            val result = runCatching { AppUpdater.checkForUpdate(this) }
            runOnUiThread {
                updateCheckInProgress = false
                checkUpdatesButton.isEnabled = true
                result
                        .onSuccess { check ->
                            if (check.updateAvailable) {
                                AppLog.info(
                                        "Updater",
                                        "Update available: ${check.release.versionLabel}."
                                )
                                updateStatus.text =
                                        getString(
                                                R.string.update_status_available,
                                                check.release.versionLabel
                                        )
                                showUpdateAvailableDialog(check)
                            } else {
                                val status =
                                        if (check.comparison == null) {
                                            getString(
                                                    R.string.update_status_unknown,
                                                    check.release.versionLabel
                                            )
                                        } else {
                                            getString(
                                                    R.string.update_status_current,
                                                    check.currentVersionName
                                            )
                                        }
                                updateStatus.text = status
                                if (showNoUpdateToast) {
                                    toast(status)
                                }
                            }
                        }
                        .onFailure {
                            val message = it.message ?: getString(R.string.update_status_failed)
                            AppLog.warn("Updater", "Update check failed: $message")
                            updateStatus.text = getString(R.string.update_status_failed)
                            if (showNoUpdateToast) {
                                toast(message)
                            }
                        }
            }
        }
    }

    private fun showUpdateAvailableDialog(check: AppUpdateCheck) {
        val release = check.release
        val notes =
                release.body
                        .trim()
                        .take(MAX_RELEASE_NOTES_CHARS)
                        .ifBlank { getString(R.string.update_no_release_notes) }
        AlertDialog.Builder(this)
                .setTitle(getString(R.string.update_available_title, release.versionLabel))
                .setMessage(
                        getString(
                                R.string.update_available_body,
                                check.currentVersionName,
                                release.versionLabel,
                                formatSize(release.asset.sizeBytes),
                                notes
                        )
                )
                .setNegativeButton(R.string.update_later, null)
                .setNeutralButton(R.string.update_release_page) { _, _ ->
                    if (release.htmlUrl.isNotBlank()) {
                        openUrl(release.htmlUrl)
                    }
                }
                .setPositiveButton(R.string.update_download_install) { _, _ ->
                    downloadAndInstallUpdate(release)
                }
                .show()
    }

    private fun downloadAndInstallUpdate(release: GitHubRelease) {
        setActionButtonsEnabled(false)
        updateStatus.text = getString(R.string.update_status_downloading, release.versionLabel)
        AppLog.info("Updater", "Downloading update APK ${release.asset.name}.")

        worker.execute {
            val result = runCatching { AppUpdater.downloadApk(this, release) }
            runOnUiThread {
                setActionButtonsEnabled(true)
                result
                        .onSuccess { apk ->
                            AppLog.info("Updater", "Downloaded update APK to ${apk.absolutePath}.")
                            updateStatus.text = getString(R.string.update_status_downloaded)
                            launchDownloadedUpdate(apk)
                        }
                        .onFailure {
                            val message = it.message ?: getString(R.string.update_download_failed)
                            AppLog.error("Updater", "Update download failed: $message")
                            updateStatus.text = getString(R.string.update_download_failed)
                            toast(message)
                        }
            }
        }
    }

    private fun launchDownloadedUpdate(apk: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                        !packageManager.canRequestPackageInstalls()
        ) {
            showInstallPermissionDialog(apk)
            return
        }

        runCatching {
                    updateStatus.text = getString(R.string.update_status_installing)
                    startActivity(AppUpdater.createInstallIntent(this, apk))
                }
                .onSuccess {
                    AppLog.info("Updater", "Opened Android package installer for update.")
                }
                .onFailure {
                    val message = it.message ?: getString(R.string.update_install_failed)
                    AppLog.error("Updater", "Could not open update installer: $message")
                    updateStatus.text = getString(R.string.update_install_failed)
                    toast(message)
                }
    }

    private fun showInstallPermissionDialog(apk: File) {
        AlertDialog.Builder(this)
                .setTitle(R.string.update_install_permission_title)
                .setMessage(R.string.update_install_permission_body)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.update_action_open_install_settings) { _, _ ->
                    pendingUpdateApk = apk
                    openInstallPermissionSettings()
                }
                .show()
    }

    private fun openInstallPermissionSettings() {
        val fallbackIntent = Intent(Settings.ACTION_SECURITY_SETTINGS)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val settingsIntent =
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                            .setData(Uri.parse("package:$packageName"))
            if (settingsIntent.tryLaunch()) return
        }
        fallbackIntent.tryLaunch()
    }

    private fun resumePendingUpdateInstallIfAllowed() {
        val apk = pendingUpdateApk ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                        packageManager.canRequestPackageInstalls()
        ) {
            pendingUpdateApk = null
            launchDownloadedUpdate(apk)
        }
    }

    private fun openUrl(url: String) {
        AppLog.info("Home", "Opening support page: $url")
        startActivity(
                Intent(this, BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_URL, url)
        )
    }

    private fun Intent.tryLaunch(): Boolean {
        return try {
            startActivity(this)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun formatSize(sizeBytes: Long): String {
        if (sizeBytes <= 0L) {
            return getString(R.string.update_size_unknown)
        }
        val sizeMb = sizeBytes / (1024.0 * 1024.0)
        return String.format(Locale.US, "%.1f MB", sizeMb)
    }

    private fun setActionButtonsEnabled(enabled: Boolean) {
        for (id in listOf(R.id.btnManage, R.id.btnSupport, R.id.btnHomeAdvanced)) {
            findViewById<Button>(id).isEnabled = enabled
        }
        checkUpdatesButton.isEnabled = enabled && !updateCheckInProgress
    }

    companion object {
        private const val POLL_INTERVAL_MS = 3_000L
        private const val MAX_RELEASE_NOTES_CHARS = 900
        private const val PENDING_UPDATE_APK_KEY = "pending_update_apk"
    }
}

private data class HomeReconnectAttempt(
        val finalPort: Int,
        val result: Result<AdbCommandResult>,
        val redetectedPort: Int? = null
)

private data class HomeReconnectResult(
        val debugPort: Int = 0,
        val connectedDeviceName: String? = null
)
