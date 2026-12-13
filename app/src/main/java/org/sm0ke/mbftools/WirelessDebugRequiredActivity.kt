package org.sm0ke.mbftools

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.activity.ComponentActivity

class WirelessDebugRequiredActivity : ComponentActivity() {
    private lateinit var statusDetail: TextView
    private lateinit var retryButton: Button
    private lateinit var openDeveloperSettingsButton: Button
    private lateinit var guideButton: Button
    private lateinit var advancedButton: Button
    private lateinit var shareLogsButton: Button
    private var attemptedAutoOpen = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLog.init(this)
        AppLog.warn("WirelessBlock", "Opened blocker screen because Wireless Debugging is disabled after setup.")
        setContentView(R.layout.activity_wireless_required)
        studioNav(setup = true)
        attemptedAutoOpen = savedInstanceState?.getBoolean("opened") == true

        statusDetail = findViewById(R.id.txtWirelessRequiredDetail)
        retryButton = findViewById(R.id.btnWirelessRequiredRetry)
        openDeveloperSettingsButton = findViewById(R.id.btnWirelessRequiredOpenDeveloperSettings)
        guideButton = findViewById(R.id.btnWirelessRequiredGuide)
        advancedButton = findViewById(R.id.btnWirelessRequiredAdvanced)
        shareLogsButton = findViewById(R.id.btnWirelessRequiredShareLogs)

        retryButton.setOnClickListener { routeForwardIfReady() }
        openDeveloperSettingsButton.setOnClickListener { openWirelessDebugMenu() }
        guideButton.setOnClickListener {
            startActivity(Intent(this, GuideActivity::class.java))
        }
        advancedButton.setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java))
        }
        shareLogsButton.setOnClickListener {
            DebugShareHelper.share(
                    activity = this,
                    sourceTag = "WirelessBlock",
                    onBusyChanged = { busy -> setButtonsEnabled(!busy) }
            )
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("opened", attemptedAutoOpen)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        routeForwardIfReady()
        if (!attemptedAutoOpen && !SetupState.isWirelessDebuggingEnabled(this)) {
            attemptedAutoOpen = true
            openWirelessDebugMenu()
        }
    }

    private fun routeForwardIfReady() {
        val wirelessEnabled = SetupState.isWirelessDebuggingEnabled(this)
        val developerModeEnabled = SetupState.isDeveloperModeEnabled(this)
        if (wirelessEnabled) {
            AppLog.info("WirelessBlock", "Wireless Debugging is enabled again. Returning to home.")
            startActivity(Intent(this, HomeActivity::class.java))
            finish()
            return
        }

        statusDetail.text =
                getString(
                        R.string.wireless_required_detail,
                        if (developerModeEnabled) getString(R.string.status_enabled)
                        else getString(R.string.status_not_detected)
                )
    }

    private fun setButtonsEnabled(enabled: Boolean) {
        studioAvailability(setup = true, busy = !enabled)
        retryButton.isEnabled = enabled
        openDeveloperSettingsButton.isEnabled = enabled
        guideButton.isEnabled = enabled
        advancedButton.isEnabled = enabled
        shareLogsButton.isEnabled = enabled
    }
}
