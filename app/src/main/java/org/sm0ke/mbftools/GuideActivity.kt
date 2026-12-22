package org.sm0ke.mbftools

import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class GuideActivity : ComponentActivity() {
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val pollingRunnable =
            object : Runnable {
                override fun run() {
                    refreshGuideState()
                    mainHandler.postDelayed(this, POLL_INTERVAL_MS)
                }
            }

    private lateinit var stepCounter: TextView
    private lateinit var stepTitle: TextView
    private lateinit var stepBody: TextView
    private lateinit var stepImage: ImageView
    private lateinit var stepCaption: TextView
    private lateinit var guideStatus: TextView
    private lateinit var pairSummary: TextView
    private lateinit var primaryButton: Button
    private lateinit var nextButton: Button
    private lateinit var backButton: Button
    private lateinit var pairingPanel: android.view.View
    private lateinit var pairDetailsPanel: android.view.View
    private lateinit var connectPanel: android.view.View
    private lateinit var pairingCodeInput: EditText
    private lateinit var pairingPortInput: EditText
    private lateinit var debugPortInput: EditText
    private lateinit var changeDetailsButton: Button
    private lateinit var detectPairingPortButton: Button
    private lateinit var detectPortButton: Button

    private var connectedDeviceName: String? = null
    private var connectionChecked = false

    private var stepIndex = 0
    private val autoOpenedSteps = mutableSetOf<Int>()
    private var detectedWirelessDebugging = false
    private var hasPromptedLaunchAfterSetup = false
    private var pairDetailsExpanded = false
    private var busy = false
    private var refreshing = false

    private val steps by lazy {
        listOf(
                GuideStep(
                        titleRes = R.string.guide_step_welcome_title,
                        bodyRes = R.string.guide_step_welcome_body,
                        captionRes = R.string.guide_caption_welcome,
                        imageRes = R.drawable.guide_step_intro_logo,
                        primaryLabelRes = null,
                        panel = GuidePanel.NONE,
                        primaryAction = null
                ),
                GuideStep(
                        titleRes = R.string.guide_step_settings_title,
                        bodyRes = R.string.guide_step_settings_body,
                        captionRes = R.string.guide_caption_enable_dev_mode,
                        imageRes = R.drawable.guide_step_settings_open,
                        primaryLabelRes = R.string.action_open_settings,
                        panel = GuidePanel.NONE,
                        primaryAction = { openSettingsAppInfo() }
                ),
                GuideStep(
                        titleRes = R.string.guide_step_about_open_title,
                        bodyRes = R.string.guide_step_about_open_body,
                        captionRes = R.string.guide_caption_about_open,
                        imageRes = R.drawable.guide_step_about,
                        primaryLabelRes = null,
                        panel = GuidePanel.NONE,
                        primaryAction = null
                ),
                GuideStep(
                        titleRes = R.string.guide_step_build_number_title,
                        bodyRes = R.string.guide_step_build_number_body,
                        captionRes = R.string.guide_caption_build_number,
                        imageRes = R.drawable.guide_step_build_number,
                        primaryLabelRes = null,
                        panel = GuidePanel.NONE,
                        primaryAction = null
                ),
                GuideStep(
                        titleRes = R.string.guide_step_wireless_menu_title,
                        bodyRes = R.string.guide_step_wireless_menu_body,
                        captionRes = R.string.guide_caption_dev_settings,
                        imageRes = R.drawable.guide_step_dev_options,
                        primaryLabelRes = R.string.open_wireless_debug,
                        panel = GuidePanel.NONE,
                        primaryAction = { openWirelessDebugMenu() }
                ),
                GuideStep(
                        titleRes = R.string.guide_step_wireless_title,
                        bodyRes = R.string.guide_step_wireless_body,
                        captionRes = R.string.guide_caption_wireless_debugging,
                        imageRes = R.drawable.guide_step_wireless_debugging,
                        primaryLabelRes = R.string.open_wireless_debug,
                        panel = GuidePanel.NONE,
                        primaryAction = { openWirelessDebugMenu() }
                ),
                GuideStep(
                        titleRes = R.string.guide_step_pair_title,
                        bodyRes = R.string.guide_step_pair_body,
                        captionRes = R.string.guide_caption_pair_code,
                        imageRes = R.drawable.guide_step_pair_dialog,
                        primaryLabelRes = R.string.action_pair_device,
                        panel = GuidePanel.PAIR,
                        primaryAction = { pairDevice() }
                ),
                GuideStep(
                        titleRes = R.string.guide_step_launch_title,
                        bodyRes = R.string.guide_step_launch_body,
                        captionRes = R.string.guide_caption_launch_mbf,
                        imageRes = R.drawable.guide_step_intro_logo,
                        primaryLabelRes = null,
                        panel = GuidePanel.NONE,
                        primaryAction = null
                )
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) AppAnalytics.view(this, "guide")
        AppLog.init(this)
        setContentView(R.layout.activity_guide)
        studioNav(setup = true)

        savedInstanceState?.getIntArray("openedSteps")?.let { autoOpenedSteps.addAll(it.toList()) }
        findViewById<Button>(R.id.btnPairDebugMenu).setOnClickListener { if (!busy) openWirelessDebugMenu() }
        stepCounter = findViewById(R.id.txtStepCounter)
        stepTitle = findViewById(R.id.txtGuideTitle)
        stepBody = findViewById(R.id.txtGuideBody)
        stepImage = findViewById(R.id.imgGuideStep)
        stepCaption = findViewById(R.id.txtGuideCaption)
        guideStatus = findViewById(R.id.txtGuideStatus)
        pairSummary = findViewById(R.id.txtGuidePairSummary)
        primaryButton = findViewById(R.id.btnGuidePrimary)
        nextButton = findViewById(R.id.btnGuideNext)
        backButton = findViewById(R.id.btnGuideBack)
        pairingPanel = findViewById(R.id.panelGuidePair)
        pairDetailsPanel = findViewById(R.id.panelGuidePairDetails)
        connectPanel = findViewById(R.id.panelGuideConnect)
        pairingCodeInput = findViewById(R.id.inputGuidePairingCode)
        pairingPortInput = findViewById(R.id.inputGuidePairingPort)
        debugPortInput = findViewById(R.id.inputGuideDebugPort)
        changeDetailsButton = findViewById(R.id.btnGuideChangeDetails)
        detectPairingPortButton = findViewById(R.id.btnGuideDetectPairingPort)
        detectPortButton = findViewById(R.id.btnGuideDetectPort)

        pairingPortInput.setText(AppPrefs.getPairingPort(this))
        debugPortInput.setText(AppPrefs.getDebugPort(this))


        pairingCodeInput.doAfterTextChanged { updateNextAvailability() }
        pairingCodeInput.setOnEditorActionListener { _, actionId, event ->
            val isSubmit =
                    actionId == EditorInfo.IME_ACTION_DONE ||
                            (event?.keyCode == KeyEvent.KEYCODE_ENTER &&
                                    event.action == KeyEvent.ACTION_DOWN)
            if (isSubmit) {
                pairDevice()
                true
            } else {
                false
            }
        }

        changeDetailsButton.setOnClickListener {
            pairDetailsExpanded = !pairDetailsExpanded
            updatePairDetailVisibility()
        }

        detectPairingPortButton.setOnClickListener { detectPairingPort() }

        detectPortButton.setOnClickListener { detectDebugPort() }

        backButton.setOnClickListener { goBackOneStep() }

        findViewById<Button>(R.id.btnGuideMod).setOnClickListener {
            if (!busy) startActivity(QuestActivity.setup(this))
        }
        findViewById<Button>(R.id.btnGuideManual).setOnClickListener { launchIntegratedMbf() }

        nextButton.setOnClickListener {
            if (stepIndex < steps.lastIndex) {
                stepIndex += 1
                renderStep()
            } else {
                startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
                finish()
            }
        }

        onBackPressedDispatcher.addCallback(
                this,
                object : OnBackPressedCallback(true) {
                    override fun handleOnBackPressed() {
                        if (!goBackOneStep()) {
                            isEnabled = false
                            onBackPressedDispatcher.onBackPressed()
                        }
                    }
                }
        )

        stepIndex = computeInitialStep()
        if (stepIndex > STEP_PRECHECK) {
            AppLog.info(
                    "Guide",
                    "Skipping to step ${stepIndex + 1} because dev mode / wireless debugging already detected."
            )
        }

        updatePairSummary()
        renderStep()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putIntArray("openedSteps", autoOpenedSteps.toIntArray())
        super.onSaveInstanceState(outState)
    }

    private fun computeInitialStep(): Int {
        return when {
            isDeveloperModeEnabled() && isWirelessDebuggingSettingEnabled() -> STEP_PAIR
            isDeveloperModeEnabled() -> STEP_WIRELESS_MENU
            else -> STEP_PRECHECK
        }
    }

    override fun onResume() {
        super.onResume()
        refreshGuideState()
        startPolling()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || busy) return
        val nextStep = when {
            stepIndex in STEP_SETTINGS..STEP_WIRELESS_ENABLE &&
                isWirelessDebuggingSettingEnabled() && isDeveloperModeEnabled() -> STEP_PAIR
            stepIndex in STEP_SETTINGS..STEP_BUILD_NUMBER && isDeveloperModeEnabled() -> STEP_WIRELESS_MENU
            else -> stepIndex
        }
        if (stepIndex != nextStep) {
            stepIndex = nextStep
            renderStep()
        } else {
            maybePromptToLaunchAfterSetup()
            maybeAutoOpenCurrentStep()
        }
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

    private fun renderStep() {
        val step = steps[stepIndex]
        AppPrefs.setCurrentGuideStep(this, getString(step.titleRes))
        AppLog.info("Guide", "Showing step ${stepIndex + 1}/${steps.size}: ${getString(step.titleRes)}")
        stepCounter.text = getString(R.string.guide_step_counter, stepIndex + 1, steps.size)
        findViewById<android.widget.ProgressBar>(R.id.guideProgress).progress = stepIndex + 1
        stepTitle.setText(step.titleRes)
        stepBody.setText(step.bodyRes)
        stepCaption.setText(step.captionRes)
        stepImage.setImageResource(when (stepIndex) {
            STEP_PRECHECK -> R.drawable.studio_game
            else -> step.imageRes ?: android.R.drawable.ic_menu_gallery
        })
        updatePanelVisibility(step.panel)
        val launch = stepIndex == STEP_LAUNCH
        val covers = findViewById<android.widget.LinearLayout>(R.id.guideModCovers)
        covers.visibility = if (launch) android.view.View.VISIBLE else android.view.View.GONE
        if (launch && covers.childCount == 0) {
            val size = (110 * resources.displayMetrics.density).toInt()
            for (id in listOf("BeatLeader", "BetterSongSearch", "graphicstweaks")) {
                val image = ImageView(this).apply { visibility = android.view.View.GONE }
                covers.addView(image, android.widget.LinearLayout.LayoutParams(0, size, 1f))
                lifecycleScope.launch {
                    val bitmap = ModCovers.get(this@GuideActivity, id) { true } ?: return@launch
                    image.setImageBitmap(bitmap)
                    image.visibility = android.view.View.VISIBLE
                    if (stepIndex == STEP_LAUNCH) stepImage.visibility = android.view.View.GONE
                }
            }
        }
        stepImage.visibility = if (launch && (0 until covers.childCount).any { covers.getChildAt(it).visibility == android.view.View.VISIBLE })
            android.view.View.GONE else android.view.View.VISIBLE
        val visible = android.view.View.VISIBLE
        val gone = android.view.View.GONE
        findViewById<android.view.View>(R.id.guideLaunchActions).visibility = if (launch) visible else gone
        guideStatus.visibility = if (launch) gone else visible
        findViewById<android.widget.ScrollView>(R.id.guideScroll).scrollTo(0, 0)
        if (step.primaryLabelRes != null && step.primaryAction != null) {
            primaryButton.visibility = android.view.View.VISIBLE
            primaryButton.setText(step.primaryLabelRes)
            primaryButton.setOnClickListener { step.primaryAction.invoke() }
        } else {
            primaryButton.visibility = android.view.View.GONE
        }
        backButton.visibility = if (stepIndex == 0) gone else visible
        nextButton.visibility = if (launch) gone else visible
        backButton.isEnabled = !busy && stepIndex > 0
        nextButton.text =
                getString(
                        if (stepIndex == steps.lastIndex) R.string.guide_action_finish
                        else R.string.guide_action_next
                )
        if (hasWindowFocus()) maybeAutoOpenCurrentStep()
        updateNextAvailability()
        refreshGuideState()
    }

    private fun goBackOneStep(): Boolean {
        if (busy) return true
        if (stepIndex <= 0) {
            return false
        }
        stepIndex -= 1
        renderStep()
        return true
    }

    private fun openAdvanced() {
        AppLog.info("Guide", "Opening advanced setup screen.")
        startActivity(Intent(this, MainActivity::class.java))
    }

    private fun openUrl(url: String) {
        AppLog.info("Guide", "Opening support page: $url")
        startActivity(
                Intent(this, BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_URL, url)
        )
    }

    private fun startPolling() {
        mainHandler.removeCallbacks(pollingRunnable)
        mainHandler.postDelayed(pollingRunnable, POLL_INTERVAL_MS)
    }

    private fun stopPolling() {
        mainHandler.removeCallbacks(pollingRunnable)
    }

    private fun updatePanelVisibility(panel: GuidePanel) {
        pairingPanel.visibility =
                if (panel == GuidePanel.PAIR) android.view.View.VISIBLE else android.view.View.GONE
        connectPanel.visibility =
                if (panel == GuidePanel.CONNECT || panel == GuidePanel.PAIR) android.view.View.VISIBLE
                else android.view.View.GONE
        updatePairDetailVisibility()
    }

    private fun updateNextAvailability() {
        nextButton.isEnabled = !busy && isNextStepAvailable()
        nextButton.alpha = if (nextButton.isEnabled) 1f else 0.43f
        nextButton.visibility = if (stepIndex==STEP_LAUNCH || (stepIndex==STEP_PAIR && connectedDeviceName==null)) android.view.View.GONE else android.view.View.VISIBLE
        studioAvailability(setup=true,busy=busy)
        val code = pairingCodeInput.text
        primaryButton.isEnabled = !busy && (stepIndex != STEP_PAIR ||
                (code.length == 6 && code.all { it in '0'..'9' }))
        primaryButton.alpha = if (primaryButton.isEnabled) 1f else 0.45f
        if (stepIndex == STEP_LAUNCH) {
            val connected = connectedDeviceName != null
            for (id in listOf(R.id.btnGuideMod, R.id.btnGuideManual)) {
                findViewById<Button>(id).apply {
                    isEnabled = !busy && connected
                    alpha = if (isEnabled) 1f else 0.45f
                }
            }
            guideStatus.visibility = if (connected) android.view.View.GONE else android.view.View.VISIBLE
        }
    }

    private fun refreshGuideState() {
        if (busy || refreshing) return
        refreshing = true
        worker.execute {
            val device =
                    runCatching { AdbManager.getAuthorizedDevices(this).firstOrNull() }.getOrNull()

            runOnUiThread {
                refreshing = false
                if (isFinishing || isDestroyed || busy) return@runOnUiThread
                connectedDeviceName = device?.name
                connectionChecked = true
                detectedWirelessDebugging = isWirelessDebuggingSettingEnabled()
                guideStatus.text =
                        if (device != null) {
                            getString(R.string.status_connected_device, device.name)
                        } else {
                            getString(R.string.status_not_connected)
                        }
                maybePromptToLaunchAfterSetup()
                if (stepIndex == STEP_PAIR && hasWindowFocus()) maybeAutoOpenCurrentStep()
                updateNextAvailability()
            }
        }
    }

    private fun pairDevice() {
        if (busy) return
        val pairingCode = pairingCodeInput.text.toString().trim()
        if (pairingCode.length != 6 || pairingCode.any { it !in '0'..'9' }) {
            AppLog.warn("Guide", "Pairing blocked because the entered pairing code was invalid.")
            toast(getString(R.string.toast_invalid_pairing))
            return
        }

        val enteredPairingPort = if (pairDetailsExpanded) parseAdbPort(pairingPortInput.text) else null
        val enteredDebugPort = if (pairDetailsExpanded) parseAdbPort(debugPortInput.text) else null
        if (pairDetailsExpanded && pairingPortInput.text.isNotBlank() && enteredPairingPort == null) {
            pairingPortInput.error = getString(R.string.error_pairing_port_range)
            pairingPortInput.requestFocus()
            return
        }
        if (pairDetailsExpanded && debugPortInput.text.isNotBlank() && enteredDebugPort == null) {
            debugPortInput.error = getString(R.string.error_debug_port_range)
            debugPortInput.requestFocus()
            return
        }
        AppLog.info(
                "Guide",
                if (enteredPairingPort != null) {
                    "Pairing requested with entered pairing port $enteredPairingPort."
                } else {
                    "Pairing requested without a pairing port. Auto-detecting pairing port first."
                }
        )
        setBusy(true)
        worker.execute {
            val pairingPort =
                    enteredPairingPort
                            ?: runCatching { AdbManager.detectPairingPort(this) }.getOrDefault(0)
            val pairResult =
                    if (pairingPort > 0) {
                        AppPrefs.setPairingPort(this, pairingPort.toString())
                        runCatching { AdbManager.pair(this, pairingPort, pairingCode) }
                    } else {
                        Result.failure(
                                IllegalArgumentException(
                                        getString(R.string.toast_pairing_port_missing)
                                )
                        )
                    }

            val detectedDebugPort =
                    if (pairResult.isSuccess &&
                                    pairResult.getOrNull()?.exitCode == 0 &&
                                    !pairResult.getOrNull()!!.stdout.startsWith(
                                            "Failed:",
                                            ignoreCase = true
                                    )
                    ) {
                        runCatching {
                                    enteredDebugPort
                                            ?: parseAdbPort(AppPrefs.getDebugPort(this))
                                                    ?: AdbManager.detectDebugPort(this)
                                }
                                .getOrDefault(0)
                    } else {
                        0
                    }

            val connectAttempt =
                    if (detectedDebugPort > 0) {
                        connectWithRecoveredDebugPort(detectedDebugPort)
                    } else {
                        GuideConnectAttempt(
                                finalPort = 0,
                                result =
                                        Result.failure(
                                                IllegalArgumentException(
                                                        getString(R.string.toast_connect_failed)
                                                )
                                        )
                        )
                    }

            val authorizedDevice =
                if (connectAttempt.result.getOrNull()?.let(::isSuccessfulConnect) == true) {
                    runCatching { AdbManager.getAuthorizedDevices(this).firstOrNull()?.name }.getOrNull()
                        ?.also { runCatching { AdbManager.grantSelfPermissions(this, it) } }
                } else {
                    null
                }

            runOnUiThread {
                setBusy(false)
                if (enteredPairingPort == null && pairingPort > 0) {
                    autofillPairingPort(pairingPort)
                    AppLog.info("Guide", "Detected pairing port $pairingPort during pair flow.")
                    toast(getString(R.string.toast_pairing_port_detected, pairingPort))
                }
                if (connectAttempt.finalPort > 0) {
                    autofillDebugPort(connectAttempt.finalPort, force = true)
                    AppLog.info(
                            "Guide",
                            "Using wireless debug port ${connectAttempt.finalPort} after pairing."
                    )
                }
                pairResult
                        .onSuccess { command ->
                            if (command.exitCode == 0 &&
                                            !command.stdout.startsWith("Failed:", ignoreCase = true)
                            ) {
                                connectAttempt.result.onSuccess { connectCommand ->
                                    if (isSuccessfulConnect(connectCommand) && authorizedDevice != null) {
                                        connectedDeviceName = authorizedDevice
                                        AppPrefs.setSetupComplete(this, true)
                                        AppLog.info(
                                                "Guide",
                                                "Pairing and connection succeeded${connectedDeviceName?.let { " for $it" } ?: ""}."
                                        )
                                        pairDetailsExpanded = false
                                        updatePairSummary()
                                        updatePairDetailVisibility()
                                        toast(getString(R.string.toast_connect_success))
                                        if (stepIndex == STEP_PAIR) {
                                            stepIndex = STEP_LAUNCH
                                            renderStep()
                                        }
                                        refreshGuideState()
                                    } else {
                                        AppLog.warn(
                                                "Guide",
                                                "Pairing succeeded but ADB connect failed: ${connectCommand.bestMessage(getString(R.string.toast_connect_failed))}"
                                        )
                                        toast(
                                                connectCommand.bestMessage(
                                                        getString(R.string.toast_connect_failed)
                                                )
                                        )
                                    }
                                }
                                connectAttempt.result.onFailure {
                                    AppLog.error(
                                            "Guide",
                                            "Pairing succeeded but connect threw an error: ${it.message ?: getString(R.string.toast_connect_failed)}"
                                    )
                                    toast(it.message ?: getString(R.string.toast_connect_failed))
                                }
                            } else {
                                AppLog.warn(
                                        "Guide",
                                        "Pairing failed: ${command.bestMessage(getString(R.string.toast_pair_failed))}"
                                )
                                toast(command.bestMessage(getString(R.string.toast_pair_failed)))
                            }
                        }
                        .onFailure {
                            AppLog.error(
                                    "Guide",
                                    "Pairing threw an error: ${it.message ?: getString(R.string.toast_pair_failed)}"
                            )
                            toast(it.message ?: getString(R.string.toast_pair_failed))
                        }
            }
        }
    }

    private fun detectDebugPort() {
        detectDebugPort(showToast = true)
    }

    private fun detectPairingPort() {
        AppLog.info("Guide", "Manual pairing-port detection requested.")
        setBusy(true)
        worker.execute {
            val port = runCatching { AdbManager.detectPairingPort(this) }.getOrDefault(0)
            runOnUiThread {
                setBusy(false)
                if (port > 0) {
                    autofillPairingPort(port)
                    updatePairSummary()
                    AppLog.info("Guide", "Detected pairing port $port.")
                    toast(getString(R.string.toast_pairing_port_detected, port))
                } else {
                    AppLog.warn("Guide", "Pairing-port detection did not find a port.")
                    toast(getString(R.string.toast_pairing_port_missing))
                }
            }
        }
    }

    private fun detectDebugPort(showToast: Boolean) {
        AppLog.info("Guide", "Wireless debug-port detection requested.")
        setBusy(true)
        worker.execute {
            val port = runCatching { AdbManager.detectDebugPort(this) }.getOrDefault(0)
            runOnUiThread {
                setBusy(false)
                if (port > 0) {
                    autofillDebugPort(port, force = true)
                    updatePairSummary()
                    AppLog.info("Guide", "Detected wireless debug port $port.")
                    if (showToast) {
                        toast(getString(R.string.toast_debug_port_detected, port))
                    }
                } else if (showToast) {
                    AppLog.warn("Guide", "Wireless debug-port detection did not find a port.")
                    toast(getString(R.string.toast_debug_port_missing))
                }
            }
        }
    }

    private fun connectWithRecoveredDebugPort(initialPort: Int): GuideConnectAttempt {
        AppPrefs.setDebugPort(this, initialPort.toString())
        val initialResult = runCatching { AdbManager.connect(this, initialPort) }
        if (initialResult.isSuccess && isSuccessfulConnect(initialResult.getOrThrow())) {
            return GuideConnectAttempt(finalPort = initialPort, result = initialResult)
        }

        val redetectedPort = runCatching { AdbManager.detectDebugPort(this) }.getOrDefault(0)
        if (redetectedPort <= 0) {
            return GuideConnectAttempt(finalPort = initialPort, result = initialResult)
        }

        AppPrefs.setDebugPort(this, redetectedPort.toString())
        val retryResult = runCatching { AdbManager.connect(this, redetectedPort) }
        return GuideConnectAttempt(
                finalPort = redetectedPort,
                result = retryResult,
                redetectedPort = redetectedPort
        )
    }

    private fun isSuccessfulConnect(command: AdbCommandResult): Boolean = command.connected()

    private fun launchIntegratedMbf() {
        if (busy) return
        val device = connectedDeviceName
        if (device == null) {
            AppLog.warn("Guide", "Launch MBF blocked because no headset is connected.")
            toast(getString(R.string.toast_connect_first))
            refreshGuideState()
            return
        }

        AppLog.info("Guide", "Launching MBF from the guide.")
        setBusy(true)
        worker.execute {
            runCatching { AdbManager.grantSelfPermissions(this, device) }
            val beatSaberVersionTag =
                    BeatSaberVersionResolver.resolveVersionTag(
                            context = this,
                            packageName = AppPrefs.getGameId(this),
                            deviceName = device
                    )
            AppLog.info(
                    "Guide",
                    "Resolved Beat Saber version tag for MBF launch: ${beatSaberVersionTag ?: "<none>"}"
            )
            val browserUrl = runCatching {
                val baseUrl = BridgeManager.startOrGetBrowserUrl(this, MbfConfig.APP_URL)
                buildBrowserUrl(baseUrl)
            }

            runOnUiThread {
                setBusy(false)
                browserUrl
                        .onSuccess { url ->
                            AppLog.info("Guide", "MBF browser launched successfully.")
                            startActivity(
                                    Intent(this, BrowserActivity::class.java)
                                            .putExtra(
                                                    BrowserActivity.EXTRA_CLOSE_TO_HOME_ON_EXIT,
                                                    true
                                            )
                                            .putExtra(
                                                    BrowserActivity.EXTRA_ENABLE_RECOMMENDED_MOD_PACK_PROMPT,
                                                    true
                                            )
                                            .putExtra(
                                                    BrowserActivity.EXTRA_BEAT_SABER_VERSION_TAG,
                                                    beatSaberVersionTag
                                            )
                                            .putExtra(
                                                    BrowserActivity.EXTRA_INITIAL_BEAT_SABER_VERSION_TAG,
                                                    beatSaberVersionTag
                                            )
                                            .putExtra(
                                                    BrowserActivity.EXTRA_CONNECTED_DEVICE_NAME,
                                                    device
                                            )
                                            .putExtra(BrowserActivity.EXTRA_URL, url)
                            )
                        }
                        .onFailure {
                            AppLog.error(
                                    "Guide",
                                    "Failed to launch MBF: ${it.message ?: getString(R.string.toast_launch_failed)}"
                            )
                            toast(it.message ?: getString(R.string.toast_launch_failed))
                        }
            }
        }
    }

    private fun setBusy(isBusy: Boolean) {
        busy = isBusy
        updateNextAvailability()
        findViewById<Button>(R.id.btnPairDebugMenu).isEnabled = !isBusy
        detectPairingPortButton.isEnabled = !isBusy
        detectPortButton.isEnabled = !isBusy
        backButton.isEnabled = !isBusy && stepIndex > 0
    }

    private fun isNextStepAvailable(): Boolean {
        return when (stepIndex) {
            STEP_BUILD_NUMBER -> isDeveloperModeEnabled()
            STEP_WIRELESS_ENABLE -> isWirelessDebuggingEnabled()
            STEP_PAIR -> connectedDeviceName != null
            else -> true
        }
    }

    private fun buildBrowserUrl(baseUrl: String): String {
        val params = mutableListOf<String>()
        val gameId = AppPrefs.getGameId(this)
        if (gameId.isNotBlank()) {
            params.add("game_id=${Uri.encode(gameId)}")
        }
        if (params.isEmpty()) {
            return baseUrl
        }
        val separator = if (baseUrl.contains("?")) "&" else "?"
        return baseUrl + separator + params.joinToString("&")
    }

    private fun autofillDebugPort(port: Int, force: Boolean = false) {
        if (port <= 0) {
            return
        }
        if (!force && debugPortInput.text.toString().trim().toIntOrNull() != null) {
            return
        }
        debugPortInput.setText(port.toString())
        AppPrefs.setDebugPort(this, port.toString())
        updatePairSummary()
    }

    private fun autofillPairingPort(port: Int) {
        if (port <= 0) {
            return
        }
        pairingPortInput.setText(port.toString())
        AppPrefs.setPairingPort(this, port.toString())
        updatePairSummary()
    }

    private fun updatePairDetailVisibility() {
        val showPairUi = stepIndex == STEP_PAIR
        val showDetails = showPairUi && pairDetailsExpanded
        pairingCodeInput.visibility =
                if (showPairUi) android.view.View.VISIBLE else android.view.View.GONE
        pairSummary.visibility =
                if (showPairUi) android.view.View.VISIBLE else android.view.View.GONE
        changeDetailsButton.visibility =
                if (showPairUi) android.view.View.VISIBLE else android.view.View.GONE
        pairDetailsPanel.visibility =
                if (showDetails) android.view.View.VISIBLE else android.view.View.GONE
    }

    private fun updatePairSummary() {
        val pairingPort = pairingPortInput.text.toString().trim().ifBlank { "Auto" }
        val debugPort = debugPortInput.text.toString().trim().ifBlank { "Auto" }
        pairSummary.text =
                if (pairingCodeInput.text.toString().trim().isBlank()) {
                    getString(R.string.guide_pair_summary_default)
                } else {
                    getString(R.string.guide_pair_summary_ready, pairingPort, debugPort)
                }
    }

    private fun openSettingsAppInfo(): Boolean {
        val launched =
                launchFirstAvailable(
                        listOf(
                                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                            data = Uri.parse("package:$SETTINGS_PACKAGE")
                                            `package` = SETTINGS_PACKAGE
                                            addFlags(
                                                    Intent.FLAG_ACTIVITY_NEW_TASK or
                                                            Intent.FLAG_ACTIVITY_MULTIPLE_TASK
                                            )
                                        },
                                        Intent(Intent.ACTION_MAIN).apply {
                                            component =
                                                    ComponentName(
                                                            SETTINGS_PACKAGE,
                                                            "com.android.settings.SubSettings"
                                                    )
                                            putExtra(
                                                    ":settings:show_fragment",
                                                    "com.android.settings.applications.InstalledAppDetails"
                                            )
                                            putExtra(":settings:show_fragment_title_resid", 0)
                                            putExtra(
                                                    ":settings:show_fragment_args",
                                                    Bundle().apply {
                                                        putString("package", SETTINGS_PACKAGE)
                                                    }
                                            )
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        },
                                        packageManager.getLaunchIntentForPackage(SETTINGS_PACKAGE)
                                                ?.apply {
                                                    addFlags(
                                                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                                                    Intent.FLAG_ACTIVITY_MULTIPLE_TASK
                                                    )
                                                }
                                )
                                .filterNotNull()
                )

        if (!launched) {
            toast(
                    getString(
                            R.string.toast_could_not_open,
                            getString(R.string.target_settings_app_info)
                    )
            )
        }
        return launched
    }

    private fun maybeAutoOpenCurrentStep() {
        if (busy || isFinishing || isDestroyed) return
        if (stepIndex == STEP_PAIR && (!connectionChecked || connectedDeviceName != null ||
                    pairingCodeInput.text.isNotEmpty())) return
        if (!autoOpenedSteps.add(stepIndex)) return

        when (stepIndex) {
            STEP_SETTINGS -> openSettingsAppInfo()
            STEP_WIRELESS_MENU, STEP_PAIR -> openWirelessDebugMenu()
            STEP_WIRELESS_ENABLE -> if (!isWirelessDebuggingSettingEnabled()) openWirelessDebugMenu()
        }
    }

    private fun isDeveloperModeEnabled(): Boolean {
        return readGlobalOrSecureFlag(DEVELOPMENT_SETTINGS_KEY) ||
                readGlobalOrSecureFlag(ADB_ENABLED_KEY)
    }

    private fun isWirelessDebuggingEnabled(): Boolean {
        return detectedWirelessDebugging || isWirelessDebuggingSettingEnabled()
    }

    private fun isWirelessDebuggingSettingEnabled(): Boolean {
        return readGlobalOrSecureFlag(ADB_WIFI_KEY)
    }

    private fun readGlobalOrSecureFlag(name: String): Boolean {
        fun getIntSecure(): Int =
                try {
                    @Suppress("DEPRECATION") Settings.Secure.getInt(contentResolver, name, 0)
                } catch (_: Exception) {
                    0
                }

        fun getIntGlobal(): Int =
                try {
                    Settings.Global.getInt(contentResolver, name, 0)
                } catch (_: Exception) {
                    0
                }

        return getIntGlobal() == 1 || getIntSecure() == 1
    }

    private fun maybePromptToLaunchAfterSetup() {
        if (!hasWindowFocus() || hasPromptedLaunchAfterSetup || connectedDeviceName == null) {
            return
        }
        if (!isDeveloperModeEnabled() || !isWirelessDebuggingEnabled()) {
            return
        }

        hasPromptedLaunchAfterSetup = true
        if (stepIndex != STEP_LAUNCH) {
            stepIndex = STEP_LAUNCH
            renderStep()
        }

    }

    private fun launchFirstAvailable(intents: List<Intent>): Boolean {
        for (intent in intents) {
            try {
                startActivity(intent)
                return true
            } catch (_: Exception) {}
        }
        return false
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val STEP_PRECHECK = 0
        private const val STEP_SETTINGS = 1
        private const val STEP_ABOUT = 2
        private const val STEP_BUILD_NUMBER = 3
        private const val STEP_WIRELESS_MENU = 4
        private const val STEP_WIRELESS_ENABLE = 5
        private const val STEP_PAIR = 6
        private const val STEP_LAUNCH = 7
        private const val SETTINGS_PACKAGE = "com.android.settings"
        private const val ADB_WIFI_KEY = "adb_wifi_enabled"
        private const val DEVELOPMENT_SETTINGS_KEY = "development_settings_enabled"
        private const val ADB_ENABLED_KEY = "adb_enabled"
        private const val FIX_FORM_URL = "https://wiki.sm0ke.org/fix"
        private const val FAQ_PAGE_URL = "https://wiki.sm0ke.org/faq"
        private const val POLL_INTERVAL_MS = 3_000L
    }
}

private data class GuideStep(
        val titleRes: Int,
        val bodyRes: Int,
        val captionRes: Int,
        val imageRes: Int?,
        val primaryLabelRes: Int?,
        val panel: GuidePanel,
    val primaryAction: (() -> Unit)?
)

private data class GuideConnectAttempt(
        val finalPort: Int,
        val result: Result<AdbCommandResult>,
        val redetectedPort: Int? = null
)

private enum class GuidePanel {
    NONE,
    PAIR,
    CONNECT
}
