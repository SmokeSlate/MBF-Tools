package org.sm0ke.mbftools

import com.google.gson.JsonObject
import org.json.JSONArray
import org.json.JSONObject

internal data class Finding(
    val step: String, val evidence: String, val confidence: String,
    val song: String? = null, val mod: String? = null, val version: String? = null,
    val action: String = "inspect", val outcome: String = "reported", val recovery: String? = null
) {
    fun json(): JSONObject = JSONObject().put("step",step).put("evidence",evidence).put("confidence",confidence)
        .put("song",song).put("mapId",song?.let { Regex("""(?i)^([a-f0-9]{40}|[a-f0-9]{1,12})(?: |$)""").find(it)?.groupValues?.get(1) })
        .put("mod",mod).put("version",version).put("action",action).put("outcome",outcome).put("recovery",recovery)

    fun summary() = listOfNotNull(song,mod,version,step,confidence,evidence,action,outcome,recovery).joinToString(" · ")
}

internal fun crashEvidence(frames: String, versions: Map<String,String>): List<Finding> {
    val native = Regex("""^#(\d+)\s+pc\s+[a-fA-F0-9]+\s+\S*?/lib([A-Za-z0-9_+.-]+)\.so\b""")
    return frames.lineSequence().mapNotNull { line ->
        val (frame,lib) = native.find(line)?.destructured ?: return@mapNotNull null
        val id = versions.keys.singleOrNull { it.equals(lib,true) } ?: return@mapNotNull null
        Finding("native-crash","Frame #$frame in lib$lib.so","suspected",mod=id,version=versions[id])
    }.distinctBy { it.mod }.take(8).toList()
}

internal fun diagnosticFindings(payload: JSONObject): List<Finding> {
    val versions = mutableMapOf<String,String>()
    val packages = payload.optJSONObject("mods")?.optJSONArray("items") ?: JSONArray()
    for (i in 0 until packages.length()) {
        val (id,version) = Regex("""([a-zA-Z0-9_+.-]{1,64})_v([0-9][0-9a-zA-Z.+-]{0,47})""")
            .matchEntire(packages.optString(i))?.destructured ?: continue
        versions[id] = version
    }
    val result = crashEvidence(payload.optString("latestBeatSaberCrash"),versions).toMutableList()
    val lines = payload.optJSONObject("beatSaberLogs")?.optJSONArray("lines") ?: JSONArray()
    // Concurrent loaders interleave lines. Attribute a song only on an explicit failure line.
    val songError = Regex("""(?i)\b(?:failed to (?:load|parse)|error (?:loading|parsing))\s+(?:song |map )?(?:.*/CustomLevels/|custom_level_)([a-z0-9_ ()+.,-]{1,120})(?:/|$)""")
    for (i in 0 until lines.length()) {
        val line = lines.optString(i).take(1200)
        val name = songError.find(line)?.groupValues?.get(1)
        if (name != null && safeName(name)) result += Finding("song-load","Explicit loader error","observed",song=name)
        if (result.size >= 16) break
    }
    val guide = payload.optJSONObject("setup")?.optString("currentGuideStep").orEmpty()
    if (guide.isNotBlank() && payload.optJSONObject("app")?.optBoolean("setupComplete")==false)
        result += Finding("setup","Incomplete at ${guide.take(80)}","observed")
    return result.distinct()
}

internal data class MapInspection(val finding: Finding, val repair: ByteArray? = null)

/** The file inventory must be complete. A missing optional V4 field is never proof of corruption. */
internal fun inspectMap(folder: String, info: ByteArray, files: Map<String,Long>, songCore: String?): MapInspection? {
    fun issue(reason: String, confidence: String = "confirmed", action: String = "quarantine", repair: ByteArray? = null) =
        MapInspection(Finding("song-metadata",reason,confidence,folder,"songcore",songCore,action),repair)
    if (info.isEmpty()) return issue("Empty Info.dat")
    val text = info.decodeToString(throwOnInvalidSequence=true)
    val clean = text.trimEnd('\u0000')
    val json = runCatching { strictObject(clean) }.getOrNull()
        ?: return if (clean.trimStart().startsWith("{") && !clean.trimEnd().endsWith("}") &&
            Regex(""""_?version"\s*:""").containsMatchIn(clean))
            issue("Truncated Info.dat") else issue("Unrecognized Info.dat","uncertain","inspect")
    val version = json.text("version") ?: json.text("_version") ?: return null
    val required = mutableListOf<String>()
    val risks = linkedSetOf<String>()
    fun reference(row: JsonObject, field: String) {
        row.text(field)?.takeIf(::safeName)?.let { required += it }
    }
    when (version.substringBefore('.')) {
        "4" -> {
            json["audio"]?.takeIf { it.isJsonObject }?.asJsonObject?.let { reference(it,"songFilename") }
            json.rows("difficultyBeatmaps")?.forEach {
                val row = it.asJsonObject
                reference(row,"beatmapDataFilename")
                if (row.text("lightshowDataFilename").isNullOrBlank()) risks += "lightshowDataFilename"
            }
            json.rows("colorSchemes")?.forEach {
                for (key in listOf("saberAColor","saberBColor"))
                    if (it.asJsonObject.text(key).isNullOrBlank()) risks += key
            }
        }
        "2","3" -> {
            reference(json,"_songFilename")
            json.rows("_difficultyBeatmapSets")?.forEach { set ->
                set.asJsonObject.rows("_difficultyBeatmaps")?.forEach { reference(it.asJsonObject,"_beatmapFilename") }
            }
        }
        else -> return null
    }
    for (name in required) {
        val matches = files.filterKeys { it.equals(name,true) }
        if (matches.isEmpty()) return issue("Missing referenced file $name")
        if (matches.values.singleOrNull() == 0L) return issue("Empty referenced file $name")
    }
    if (clean != text) return issue("Trailing NUL bytes in Info.dat",action="repair",repair=clean.toByteArray())
    if (risks.isNotEmpty()) return issue("V4 omits ${risks.joinToString()}. May affect SongCore 1.1.26 on 1.40.8.",
        "compatibility","inspect")
    return null
}

internal data class ModState(val id: String, val version: String, val enabled: Boolean, val core: Boolean) {
    fun json() = JSONObject().put("id",id).put("version",version).put("is_enabled",enabled).put("is_core",core)
    companion object {
        fun parse(mod: JSONObject): ModState {
            val id = mod.getString("id")
            val version = mod.getString("version")
            require(LiveMods.validId.matches(id) && version.matches(Regex("[0-9a-zA-Z.+-]{1,64}")))
            return ModState(id,version,mod.get("is_enabled") as Boolean,
                mod.get("is_core") as Boolean || QuestAgent.CORE_IDS.any { it.equals(id,true) })
        }
    }
}

internal fun isolationTarget(frames: String, mods: List<ModState>): ModState? {
    if (mods.distinctBy { it.id.lowercase() }.size != mods.size || mods.none { it.core && it.enabled }) return null
    val first = crashEvidence(frames,mods.associate { it.id to it.version }).firstOrNull() ?: return null
    if (!first.evidence.startsWith("Frame #00 ")) return null
    return mods.singleOrNull { it.id == first.mod && it.enabled && !it.core &&
        it.id !in setOf(PACK_ID,"LiteralFix") }
}

internal fun changedMods(before: List<ModState>, after: List<ModState>): List<ModState> {
    require(before.size == after.size)
    return before.filter { old ->
        val current = after.single { it.id == old.id }
        check(old.version == current.version && current.core == old.core)
        if (current.enabled == old.enabled) false
        else {
            check(old.enabled && !old.core)
            true
        }
    }
}
