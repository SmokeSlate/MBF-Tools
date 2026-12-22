package org.sm0ke.mbftools

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import org.json.JSONObject

internal object AppAnalytics {
    private val screens = setOf("launch", "home", "guide", "setup", "game", "advanced", "support", "shell")
    private val worker by lazy { Executors.newSingleThreadExecutor() }
    private fun prefs(context: Context) = context.getSharedPreferences("analytics", Context.MODE_PRIVATE)
    fun enabled(context: Context) = prefs(context).getBoolean("enabled", false)
    fun setEnabled(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("enabled", value).apply()
    }

    fun view(context: Context, screen: String?) {
        if (BuildConfig.UMAMI_WEBSITE.isEmpty() || screen !in screens || !enabled(context)) return
        val app = context.applicationContext
        worker.execute {
            if (!enabled(app)) return@execute
            runCatching {
                val payload = JSONObject().put("website", BuildConfig.UMAMI_WEBSITE)
                    .put("hostname", "app.mbf.tools").put("url", "/$screen")
                val event = JSONObject().put("type", "event").put("payload", payload)
                val connection = URL("https://umami.smke.gg/api/send").openConnection() as HttpURLConnection
                try {
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = 5000
                    connection.readTimeout = 5000
                    connection.requestMethod = "POST"
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.setRequestProperty("User-Agent", "MBFTools/Android")
                    connection.outputStream.use { it.write(event.toString().toByteArray()) }
                    connection.responseCode
                } finally {
                    connection.disconnect()
                }
            }
        }
    }
}
