package org.sm0ke.mbftools

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal object LibraryDiagnostic {
    fun collectHeadset(context: Context): JSONObject {
        val payload = LibraryDiagnostic.attach(context, DiagnosticsCollector.collect(context))
        val setup = payload.getJSONObject("setup")
        val device = setup.optString("connectedDevice").takeIf { AppPrefs.getGameId(context) == GAME }.orEmpty()
        val frames = if (device.isBlank()) "" else runCatching {
            gameCrashFrames(context.command(device, "logcat -b crash -d -t 500", 5000))
        }.getOrDefault("")
        if (frames.isNotEmpty()) payload.put("latestBeatSaberCrash", frames)
        // Only retain whether the Quest recently reported a tracking-related launch block.
        val trackingBlock = device.isNotBlank() && runCatching {
            context.command(device, "logcat -d -t 5000 | grep -E 'LaunchCheckRequires6dofDialogActivity|com.oculus.guardian.*3dof_enabled' | tail -1", 5000).isNotEmpty()
        }.getOrDefault(false)
        if (trackingBlock) payload.put("recentTrackingWarning", true)
        if (AppPrefs.getGameId(context)==GAME) runCatching {
            RecoveryLedger(context.noBackupFilesDir).attach(payload)
        }
        return payload
    }

    private fun group(items: List<String>) = JSONObject().put("available",true)
        .put("count",items.size).put("items",JSONArray(items))

    private fun unavailable(reason: String) = group(emptyList()).put("available",false).put("reason",reason)

    fun collect(read: ((String) -> String)?): JSONObject {
        fun readGroup(command: String, missing: String, parse: (String) -> List<String>): JSONObject {
            if (read == null) return unavailable("Wireless debugging is disconnected.")
            return runCatching { group(parse(read(command))) }.getOrElse { unavailable(missing) }
        }
        fun directory(kind: Library, type: String) = readGroup(
            "find ${kind.root} -mindepth 1 -maxdepth 1 -type $type -print0",
            "No readable ${kind.name.lowercase()} folder."
        ) { raw ->
            raw.split('\u0000').filter { it.startsWith("${kind.root}/") }.map { it.removePrefix("${kind.root}/") }
                .filter { kind == Library.Maps || it.endsWith(".bplist",true) || it.endsWith(".json",true) }
                .sortedWith(String.CASE_INSENSITIVE_ORDER)
        }
        val recent = readGroup("cat /sdcard/ModData/$GAME/Configs/RecentlyPlayed.json",
            "RecentlyPlayed has no readable history.") { raw ->
            val rows = JSONObject(raw).getJSONArray("History of played hashes")
            (0 until rows.length()).map { rows.optString(it).removePrefix("custom_level_") }
                .filter { it.matches(Regex("[a-fA-F0-9]{40}")) }.take(25)
        }
        return JSONObject().put("songs",directory(Library.Maps,"d"))
            .put("recent",recent).put("playlists",directory(Library.Playlists,"f"))
    }

    fun attach(context: Context, payload: JSONObject): JSONObject {
        val device = payload.optJSONObject("setup")?.optString("connectedDevice").orEmpty()
        val read: ((String) -> String)? = if (device.isBlank() || AppPrefs.getGameId(context) != GAME) null
            else { cmd -> context.command(device,cmd,12000) }
        return payload.put("library",collect(read))
    }

    fun summary(payload: JSONObject): String {
        fun count(g: JSONObject?) = if (g==null || !g.optBoolean("available",true)) "unavailable" else g.optInt("count").toString()
        val library = payload.optJSONObject("library")
        val summary = listOf("Installed mods" to payload.optJSONObject("mods"), "Installed songs" to library?.optJSONObject("songs"),
            "Recently played" to library?.optJSONObject("recent"), "Playlists" to library?.optJSONObject("playlists"))
            .joinToString("\n") { (name,data) -> "$name · ${count(data)}" }
        val events = payload.optJSONObject("troubleshooting")?.optJSONArray("events")?.length() ?: 0
        return if (events>0) "$summary\nTroubleshooting history · $events entries" else summary
    }
}
