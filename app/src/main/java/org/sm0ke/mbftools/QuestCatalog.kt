package org.sm0ke.mbftools

import java.net.URI
import org.json.JSONObject

internal enum class Library(val folder: String) {
    Mods(""), Models("CustomModels"), Maps("SongCore/CustomLevels"), Playlists("PlaylistManager/Playlists");
    val root get() = "/sdcard/ModData/$GAME/Mods/$folder"
}

internal data class CatalogItem(val name: String, val file: String, val url: String,
                                val kind: Library, val checksum: String = "",
                                val cover: String = "", val subtitle: String = "",
                                val displayTitle: String = name, val unverified: Boolean = false,
                                val description: String = "", val facts: Map<String,String> = emptyMap(),
                                val playlistId: Long? = null) {
    fun install(agent: QuestAgent, onReady: (String) -> Unit = {}, progress: (SongProgress) -> Unit = {}): String {
        val host = URI(url).host
        val approved = when (kind) {
            Library.Maps -> host in setOf("cdn.beatsaver.com","r2cdn.beatsaver.com","cfcdn.beatsaver.com")
            Library.Playlists -> host == "api.beatsaver.com"
            Library.Models -> host == "beatmods.com"
            else -> false
        }
        require(approved && url.startsWith("https://") && file.isNotBlank())
        if (kind == Library.Maps) return agent.installMap(file) { questDownload(url, 64_000_000) }
        val bytes = questDownload(url, 64_000_000)
        if (kind == Library.Playlists) return agent.installPlaylist(bytes, file, progress, onReady)
        if (kind == Library.Models && checksum.isNotBlank()) {
            check(digest(bytes,"MD5").equals(checksum,true)) { "Model checksum mismatch." }
        }
        agent.import(bytes, file, "ImportedFileCopy")
        return "Model installed. Restart Beat Saber."
    }
}

internal object QuestCatalog {
    const val modelsUrl = "https://beatmods.com/assets?type=saber_whacker%2Cwall_box%2Cnote_cyoob"
    private const val modelApi = "https://beatmods.com/api/trpc/v3.assets.getAssets?input=%7B%22json%22%3A%7B%7D%7D"
    private val questTypes = mapOf("saber_whacker" to "whacker", "wall_box" to "box", "note_cyoob" to "cyoob")
    private val modelHash = Regex("[a-fA-F0-9]{32}")
    val modelExtensions = setOf("whacker","cyoob","box","qsaber","qbloq","qwall")
    fun search(kind: Library, term: String, page: Int, filter: Int = 0,
               sort: BeatSaverSort = BeatSaverSort()): CatalogPage {
        if (kind == Library.Models) {
            val data = JSONObject(questDownload(modelApi, 12_000_000, true).toString(Charsets.UTF_8))
            val items = models(data, term, page, filter)
            return CatalogPage(items, items.size == 24)
        }
        val data = JSONObject(questDownload(sort.url(kind, term, page), 4_000_000, true).toString(Charsets.UTF_8))
        return searchResults(data, kind, page, sort)
    }

    internal fun searchResults(data: JSONObject, kind: Library, page: Int, sort: BeatSaverSort): CatalogPage {
        val docs = data.getJSONArray("docs")
        val items = docs.objects().mapNotNull { entry ->
            if (kind == Library.Playlists) playlist(entry) else mapItem(entry)
        }
        val pages = data.optJSONObject("info")?.optInt("pages", -1) ?: -1
        val sorted = if (sort.order == BeatSaverOrder.Random && pages == 1) items.shuffled() else sort.arrange(items)
        return CatalogPage(sorted, if (pages >= 0) page + 1 < pages else docs.length() >= 20)
    }

    internal fun playlist(entry: JSONObject): CatalogItem {
        val id = entry.getLong("playlistId")
        val stats = entry.optJSONObject("stats")
        val count = stats?.number("totalMaps").orEmpty()
        return CatalogItem(entry.getString("name"), "playlist-$id.bplist",
            "https://api.beatsaver.com/playlists/id/$id/download", Library.Playlists,
            cover = entry.clean("playlistImage512").ifBlank { entry.clean("playlistImage") },
            subtitle = listOf(entry.optJSONObject("owner")?.clean("name").orEmpty(),
                when (count) { "" -> ""; "1" -> "1 map"; else -> "$count maps" }).joined(),
            description = entry.clean("description"), playlistId = id,
            facts = facts("Type" to entry.clean("type"), "Duration" to duration(stats?.optInt("totalDuration")),
                "Mappers" to stats?.number("mapperCount"), "Updated" to entry.date(), "Requires" to "PlaylistCore and SongCore"))
    }

    data class TrackPage(val items: List<CatalogItem>, val total: Int?)

    fun tracks(id: Long, page: Int): TrackPage {
        val data = questDownload("https://api.beatsaver.com/playlists/id/$id/$page", 8_000_000, true)
        val response = JSONObject(data.toString(Charsets.UTF_8))
        val total = response.optJSONObject("playlist")?.optJSONObject("stats")
            ?.optInt("totalMaps", -1)?.takeIf { it >= 0 }
        return TrackPage(response.getJSONArray("maps").objects()
            .mapNotNull { it.optJSONObject("map")?.let(::mapItem) }, total)
    }

    internal fun mapItem(entry: JSONObject): CatalogItem? {
        val version = entry.optJSONArray("versions")?.objects()?.firstOrNull { it.optString("state") == "Published" }
            ?: return null
        val hash = version.clean("hash")
        if (!hash.matches(Regex("[a-fA-F0-9]{40}")) || version.clean("downloadURL").isEmpty()) return null
        val meta = entry.optJSONObject("metadata")
        val diffs = version.optJSONArray("diffs")?.objects().orEmpty()
        val stats = entry.optJSONObject("stats")
        val modes = diffs.groupBy { it.clean("characteristic").ifBlank { "Standard" } }.mapValues { (_, levels) ->
            levels.map { it.clean("difficulty").replace("ExpertPlus","Expert+") }.distinct().joined()
        }
        val score = stats?.optDouble("score")?.takeIf { it in 0.0..1.0 }
            ?.let { "%.1f%%".format(java.util.Locale.ROOT, it * 100) }
        val votes = stats?.let { it.optInt("upvotes") + it.optInt("downvotes") } ?: 0
        val rating = if (votes > 0) "${stats?.optInt("upvotes")} of $votes positive" else ""
        val name = meta?.clean("songName").orEmpty().ifBlank { entry.clean("name") }
        val bpm = meta?.number("bpm").orEmpty()
        val author = meta?.clean("levelAuthorName").orEmpty()
        val credit = if (author.isBlank()) "Uploader" to entry.optJSONObject("uploader")?.clean("name")
            else "Mapper" to author
        return CatalogItem(name, "$hash.zip", version.getString("downloadURL"), Library.Maps,
            cover = version.clean("coverURL"), subtitle = listOf(meta?.clean("songAuthorName").orEmpty(),
                if (bpm.isEmpty()) "" else "$bpm BPM").joined(),
            description = entry.clean("description"),
            facts = facts(credit, "Length" to duration(meta?.optInt("duration")),
                "Rating" to score?.takeIf { votes > 0 }, "Votes" to rating, "BeatSaver ID" to entry.clean("id")) + modes +
                facts("Tags" to entry.strings("tags"), "Updated" to entry.date(), "Requires" to "SongCore"))
    }

    // BeatMods supplies a single catalog for PC and Quest. Filter before pagination.
    internal fun models(data: JSONObject, term: String, page: Int, filter: Int = 0): List<CatalogItem> {
        val assets = data.getJSONObject("result").getJSONObject("data").getJSONObject("json").getJSONArray("assets")
        val query = term.trim()
        return (0 until assets.length()).asSequence().mapNotNull { index ->
            val row = assets.optJSONObject(index) ?: return@mapNotNull null
            val ext = questTypes[row.optString("type")] ?: return@mapNotNull null
            val id = row.optLong("id")
            val status = row.optString("status")
            if (filter in 1..3 && ext != listOf("whacker","box","cyoob")[filter-1]) return@mapNotNull null
            if (filter == 4 && status != "verified") return@mapNotNull null
            if (id <= 0 || row.optString("gameName") != "beatsaber" || status !in setOf("verified", "unverified")) return@mapNotNull null
            val name = row.optString("name").trim()
            val uploader = row.optJSONObject("uploader")
            val author = uploader?.clean("displayName").orEmpty().ifBlank { uploader?.clean("username").orEmpty() }
            val title = listOf(name, author, if (status == "verified") "" else "Unverified").filter { it.isNotBlank() }.joinToString(" · ")
            if (name.isBlank() || !title.contains(query, true)) return@mapNotNull null
            val url = row.optString("downloadUrl").replace(" ", "%20")
            val hash = row.optString("fileHash")
            if (!url.startsWith("https://beatmods.com/files/$id/") || !url.endsWith(".$ext", true) ||
                !modelHash.matches(hash)) return@mapNotNull null
            val type = when (ext) { "whacker" -> "Saber"; "cyoob" -> "Note"; else -> "Wall" }
            CatalogItem(title, "model-$id.$ext", url, Library.Models, hash,
                row.optJSONArray("iconUrls")?.optString(0).orEmpty().replace(" ", "%20"),
                listOf(author,type).filter { it.isNotBlank() }.joinToString("  ·  "),
                name.removeSuffix(" (Quest)"), status == "unverified",
                description = row.clean("description"),
                facts = facts("BeatMods" to status.replaceFirstChar { it.uppercase() },
                    "Format" to ".$ext", "Download" to sizeLabel(row.optLong("fileSize")),
                    "License" to row.clean("license"), "Tags" to row.strings("tags"),
                    "Updated" to row.date(), "Requires" to "Custom Models"))
        }.drop(page * 24).take(24).toList()
    }
}

private fun JSONObject.clean(key: String) = if (isNull(key)) "" else optString(key).trim()
private fun JSONObject.date() = clean("updatedAt").ifBlank { clean("createdAt") }.substringBefore('T')
private fun JSONObject.number(key: String) = clean(key).removeSuffix(".0")
private fun JSONObject.strings(key: String) = optJSONArray(key)?.let { values ->
    (0 until values.length()).map { values.optString(it) }.joined()
}.orEmpty()

private fun List<String>.joined() = filter { it.isNotBlank() }.joinToString("  ·  ")
private fun facts(vararg entries: Pair<String,String?>) =
    entries.mapNotNull { (key, value) -> value?.takeIf { it.isNotBlank() }?.let { key to it } }.toMap()

private fun duration(seconds: Int?) = if (seconds == null || seconds <= 0) "" else
    "${seconds / 60}:${(seconds % 60).toString().padStart(2,'0')}"

private fun sizeLabel(bytes: Long) = when {
    bytes <= 0 -> ""
    bytes < 1_000_000 -> "${(bytes + 999) / 1000} KB"
    else -> "%.1f MB".format(java.util.Locale.ROOT, bytes / 1_000_000.0)
}

internal data class ModListing(val id: String, val name: String, val version: String, val author: String,
                               val description: String, val recommended: Boolean, val facts: Map<String,String>) {
    fun matches(query: String) = listOf(name, author, id, description).any { it.contains(query.trim(), true) }

    companion object {
        fun from(entry: JSONObject): ModListing {
            val id = entry.getString("id")
            return ModListing(id, entry.getString("name"), entry.getString("version"), entry.clean("author"),
                entry.clean("description"), targetPack.mods.any { it.id == id },
                facts("Beat Saber" to "1.40.8", "Version" to entry.getString("version"),
                    "Download" to sizeLabel(entry.optLong("size")), "Dependencies" to entry.strings("dependencies")))
        }
    }
}
