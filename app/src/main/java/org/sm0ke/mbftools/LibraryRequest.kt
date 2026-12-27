package org.sm0ke.mbftools

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import org.json.JSONObject
import java.io.StringReader
import java.util.UUID

private val sensitive = Regex("key|pass|pin|code|reset|delete|wipe|save|backup|execute|token|secret|auth|cookie|login|session|account|credential|identity|user|email|url|host|port|path|file|command|script|debug|server|network|webhook|address|private|access|upload|download|remote|socket|tracking|telemetry", RegexOption.IGNORE_CASE)
internal fun safeName(name: String) = Regex("[A-Za-z0-9_][A-Za-z0-9_ ()+.,-]{0,119}").matches(name) &&
    ".." !in name && !name.endsWith('.') && !name.endsWith(' ')
private fun safeSetting(key: String) = Regex("[a-zA-Z][a-zA-Z0-9 _-]{0,47}").matches(key) && !sensitive.containsMatchIn(key)
private fun scalar(value: String) = value == "true" || value == "false" || value.toIntOrNull()?.let { it in -10000..10000 } == true

// Reject ambiguous duplicate keys before rewriting a file. Never return parser errors with file contents.
internal fun strictObject(text: String): JsonObject {
    try {
        val source = text.removePrefix("\uFEFF")
        val reader = JsonReader(StringReader(source)).apply { strictness = Strictness.STRICT }
        fun visit(depth: Int) {
            require(depth <= 32)
            when (reader.peek()) {
                JsonToken.BEGIN_OBJECT -> {
                    val keys = mutableSetOf<String>()
                    reader.beginObject()
                    while (reader.hasNext()) {
                        require(keys.add(reader.nextName()))
                        visit(depth+1)
                    }
                    reader.endObject()
                }
                JsonToken.BEGIN_ARRAY -> {
                    reader.beginArray()
                    while (reader.hasNext()) visit(depth+1)
                    reader.endArray()
                }
                JsonToken.STRING, JsonToken.NUMBER, JsonToken.BOOLEAN, JsonToken.NULL -> reader.skipValue()
                else -> error("Invalid token")
            }
        }
        visit(0)
        require(reader.peek() == JsonToken.END_DOCUMENT)
        return JsonParser.parseString(source).asJsonObject
    } catch (_: Exception) {
        error("Invalid or unsupported JSON. No changes made.")
    }
}

internal fun JsonObject.text(key: String) = get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
internal fun JsonObject.rows(key: String) = get(key)?.takeIf { it.isJsonArray }?.asJsonArray
private fun JsonElement.setting() = isJsonPrimitive && !asJsonPrimitive.isString && scalar(toString())

internal class LibraryRequest private constructor(val action: String, val id: String, val key: String, val value: String) {
    val changes = action.endsWith("-add") || action.endsWith("-remove") || action == "config-edit"
    val label = listOfNotNull(labels.getValue(action), id.ifEmpty { null }, if (key.isEmpty()) null else "$key = $value").joinToString(" · ")
    val root = when (action.substringBefore('-')) {
        "config" -> "/sdcard/ModData/$GAME/Configs"
        "song" -> Library.Maps.root
        else -> Library.Playlists.root
    }

    fun edited(config: JsonObject): ByteArray {
        require(action == "config-edit")
        val old = config.get(key)
        check(old != null && old.setting() && old.asJsonPrimitive.isBoolean == (value.toBooleanStrictOrNull()!=null)) {
            "No matching switch or integer. The file was left alone."
        }
        config.add(key, JsonParser.parseString(value))
        return config.toString().toByteArray()
    }

    fun projection(data: JsonObject): String = when (action) {
        "config-read" -> data.entrySet().filter { safeSetting(it.key) && it.value.setting() }
            .joinToString("\n") { "${it.key} = ${it.value}" }.ifBlank { "No shareable switches or small integers." }
        "song-info" -> listOf("version","_version","_songName","_songAuthorName","_levelAuthorName","_beatsPerMinute")
            .mapNotNull { k -> data[k]?.takeIf { it.isJsonPrimitive }?.let { "$k = $it" } }
            .plus(data["song"]?.takeIf { it.isJsonObject }?.asJsonObject?.text("title").orEmpty())
            .joinToString("\n").ifBlank { "No recognized song metadata." }
        "playlist-read" -> data.rows("songs")?.joinToString("\n") { song ->
            val row = song.asJsonObject
            listOfNotNull(row.text("songName")?.take(120), row.text("key")?.take(12),row.text("hash")?.take(40)).joinToString(" · ")
        }?.ifBlank { "Empty playlist." } ?: error("Invalid playlist.")
        else -> error("Not a read request.")
    }

    companion object {
        val labels = mapOf(
            "config-list" to "List mod config files", "config-read" to "Read config switches and small integers",
            "config-edit" to "Back up and edit config", "song-list" to "List song folders",
            "song-info" to "Read song title, authors and version from Info.dat",
            "song-add" to "Download and add BeatSaver song", "song-remove" to "Move song to backup",
            "playlist-list" to "List playlist files", "playlist-read" to "Read playlist track names and IDs",
            "playlist-add" to "Add BeatSaver playlist file only", "playlist-remove" to "Move playlist to backup"
        )
        fun parse(step: JSONObject): LibraryRequest {
            val op = step.getString("action")
            require(op in labels)
            val list = op.endsWith("-list")
            val edit = op == "config-edit"
            require(step.length() == when { list -> 1; edit -> 4; else -> 2 })
            val id = if (list) "" else step.get("id") as String
            if (!list) require(when {
                op == "song-add" -> Regex("[0-9a-f]{1,12}").matches(id)
                op == "playlist-add" -> Regex("[1-9][0-9]{0,8}").matches(id)
                !safeName(id) -> false
                op.startsWith("config-") -> Regex("""[\w.-]+\.json""", RegexOption.IGNORE_CASE).matches(id) && !sensitive.containsMatchIn(id)
                op.startsWith("playlist-") -> id.substringAfterLast('.').lowercase() in setOf("json","bplist")
                else -> true
            })
            val key = if (edit) step.get("key") as String else ""
            val value = if (edit) step.get("value") else ""
            if (edit) require(safeSetting(key) && (value is Boolean || value is Int || value is Long) && scalar(value.toString()))
            return LibraryRequest(op,id,key,value.toString())
        }
    }
}

internal class ReviewedResult(val text: String, private val post: (JSONObject) -> Unit) {
    private val attempt = UUID.randomUUID().toString()
    private var sent = false
    @Synchronized fun send() {
        if (sent) return
        post(JSONObject().put("result",text).put("attempt",attempt))
        sent = true
    }
}
