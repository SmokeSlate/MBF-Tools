package org.sm0ke.mbftools

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

internal object AppAnalytics {
    private val screens = setOf("launch", "home", "guide", "setup", "game", "advanced", "support", "shell")
    private val worker by lazy { Executors.newSingleThreadExecutor() }
    private fun prefs(context: Context) = context.getSharedPreferences("analytics", Context.MODE_PRIVATE)
    internal const val DEFAULT_ENABLED = true
    internal fun shouldSend(website: String, screen: String?, enabled: Boolean) =
        website.isNotEmpty() && enabled && screen in screens

    fun enabled(context: Context) = prefs(context).getBoolean("enabled", DEFAULT_ENABLED)

    fun setEnabled(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("enabled", value).apply()
    }

    fun view(context: Context, screen: String?) {
        if (!shouldSend(BuildConfig.UMAMI_WEBSITE, screen, enabled(context))) return
        val app = context.applicationContext
        worker.execute {
            if (!enabled(app)) return@execute
            runCatching {
                val connection = URL("https://staff.mbf.tools/api/usage").openConnection() as HttpURLConnection
                try {
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = 5000
                    connection.readTimeout = 5000
                    connection.requestMethod = "POST"
                    connection.setRequestProperty("X-MBF-Website", BuildConfig.UMAMI_WEBSITE)
                    connection.setRequestProperty("X-MBF-Screen", screen)
                    connection.setRequestProperty("User-Agent", "MBFTools/Android")
                    if (!enabled(app)) return@execute
                    connection.responseCode
                } finally {
                    connection.disconnect()
                }
            }
        }
    }
}
