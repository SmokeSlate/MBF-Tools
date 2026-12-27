package org.sm0ke.mbftools

import java.net.URL
import java.util.UUID
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

/** Only a staff-issued diagnostic can have a Discord destination. Opening it never uploads data. */
internal class DiscordLogRequest private constructor(
    val destination: String,
    val state: String,
    private val post: (String, String) -> Unit
) {
    private val attempt = UUID.randomUUID().toString()
    private var uploaded: String? = null
    private var sent = false

    // A timeout after upload must not create another log or another Discord message.
    @Synchronized fun accept(upload: () -> String) {
        check(state == "open")
        if (sent) return
        val code = uploaded ?: upload().also {
            check(Regex("[a-z0-9]{5}").matches(it)) { "Invalid log receipt." }
            uploaded = it
        }
        try {
            post(code, attempt)
        } catch (_: Exception) {
            error("Log uploaded. Discord delivery is unconfirmed. Retry to check the same request.")
        }
        sent = true
    }

    companion object {
        const val BASE = "https://botapi.sm0ke.org/api/discord-logs/"

        fun review(token: String, staff: Boolean, plan: JSONObject,
                   lookup: (String) -> JSONObject = { url ->
                       JSONObject(questDownload(url, 2048, true, 10000).toString(Charsets.UTF_8))
                   },
                   submit: (String, String, String) -> Unit = ::deliver): DiscordLogRequest? {
            val steps = plan.getJSONArray("steps")
            if (!staff || steps.length() != 1 || steps.getJSONObject(0).getString("action") != "diagnostic") return null
            require(Regex("[a-f0-9]{32}").matches(token))
            val url = BASE + token
            val result = lookup(url)
            val state = result.getString("state")
            if (state == "manual") return null
            require(state in setOf("open", "pending", "sent"))
            val destination = result.getString("destination")
            require(destination.isNotBlank() && destination.length <= 240 && destination.none { it.isISOControl() })
            return DiscordLogRequest(destination, state) { code, attempt -> submit(url, code, attempt) }
        }

        private fun deliver(url: String, code: String, attempt: String) {
            submit(url,JSONObject().put("code",code).put("attempt",attempt))
        }

        fun submit(url: String, body: JSONObject) {
            val connection = URL(url).openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.requestMethod = "POST"
                connection.connectTimeout = 10000
                connection.readTimeout = 25000
                connection.doOutput = true
                connection.setRequestProperty("User-Agent", "MBFTools/${BuildConfig.VERSION_NAME}")
                connection.setRequestProperty("Content-Type", "application/json")
                val data = body.toString().toByteArray()
                connection.setFixedLengthStreamingMode(data.size)
                connection.outputStream.use { it.write(data) }
                check(connection.responseCode == 204)
            } finally {
                connection.disconnect()
            }
        }
    }
}
