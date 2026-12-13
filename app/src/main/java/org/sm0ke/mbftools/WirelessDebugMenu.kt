package org.sm0ke.mbftools

import android.app.Activity
import android.content.Intent
import android.provider.Settings
import android.widget.Toast

/** Some Quest builds only expose Developer options. Ask Settings to focus its wireless row. */
internal fun Activity.openWirelessDebugMenu(): Boolean {
    val settings = "com.android.settings"
    val intents = listOf(
        Intent("android.settings.WIRELESS_DEBUGGING_SETTINGS").setPackage(settings),
        Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).setPackage(settings),
        Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
        Intent().setClassName(settings, "com.android.settings.Settings\$DevelopmentSettingsDashboardActivity"),
        Intent().setClassName(settings, "com.android.settings.Settings\$DevelopmentSettingsActivity"),
        Intent().setClassName(settings, "com.android.settings.DevelopmentSettings")
    )
    for (intent in intents) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        intent.putExtra(":settings:fragment_args_key", "toggle_adb_wireless")
        try {
            startActivity(intent)
            return true
        } catch (_: android.content.ActivityNotFoundException) {
            continue
        } catch (_: SecurityException) {
            continue
        }
    }
    Toast.makeText(this, R.string.debug_menu_fallback, Toast.LENGTH_LONG).show()
    return false
}
