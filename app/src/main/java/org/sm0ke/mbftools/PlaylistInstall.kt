package org.sm0ke.mbftools

import org.json.JSONObject

private val songHash = Regex("[0-9a-f]{40}")
private val mapKey = Regex("[0-9a-f]{1,12}")

/** SongCore keeps stale cache entries after a folder is moved out of CustomLevels. */
internal fun installedSongHashes(files: String, cache: String): Set<String> {
    val index = runCatching { JSONObject(cache) }.getOrNull()
    return files.splitToSequence('\u0000').mapNotNull { path ->
        val folder = path.removePrefix("./").substringBeforeLast('/')
        val cached = index?.optJSONObject("${Library.Maps.root}/$folder")?.optString("sha1")?.lowercase()
        cached?.takeIf(songHash::matches) ?: folder.lowercase().takeIf(songHash::matches)
    }.toSet()
}

internal class PlaylistPaused : IllegalStateException("Paused. Resume to download the remaining songs.")
internal data class SongProgress(val index: Int, val total: Int, val name: String)
internal data class PlaylistResult(val added: Int, val existing: Int, val failures: List<String>) {
    val summary get() = "$added downloaded  ·  $existing already installed"
}

// Drive the batch from the downloaded file. Preview pages can be incomplete or change order.
internal fun installPlaylistSongs(
    playlist: JSONObject,
    installed: Set<String>,
    progress: (SongProgress) -> Unit,
    resolveKey: (String) -> String,
    onReady: (String) -> Unit = {},
    install: (String) -> Unit
): PlaylistResult {
    val songs = playlist.optJSONArray("songs")
    require(!playlist.isNull("playlistTitle") && songs != null) { "Invalid playlist file." }
    val seen = mutableSetOf<String>()
    val failures = mutableListOf<String>()
    var added = 0
    var existing = 0
    for (index in 0 until songs.length()) {
        val song = songs.optJSONObject(index)
        val name = song?.optString("songName").orEmpty().ifBlank { "Track ${index + 1}" }.take(100)
        progress(SongProgress(index + 1, songs.length(), name))
        try {
            requireNotNull(song) { "Missing song information." }
            val hash = (if (song.isNull("hash")) "" else song.optString("hash")).trim().lowercase().ifBlank {
                val key = song.optString("key").trim().lowercase()
                require(mapKey.matches(key)) { "Missing BeatSaver ID." }
                resolveKey(key).lowercase()
            }
            require(songHash.matches(hash)) { "Invalid BeatSaver song hash." }
            if (!seen.add(hash)) continue
            if (hash in installed) {
                existing++
            } else {
                install(hash)
                added++
            }
            onReady(hash)
        } catch (e: java.util.concurrent.CancellationException) {
            throw e
        } catch (e: Exception) {
            failures += "$name · ${e.message?.take(130) ?: "Download failed"}"
        }
    }
    return PlaylistResult(added, existing, failures)
}

internal fun resolveSongKey(key: String): String {
    require(mapKey.matches(key))
    val data = questDownload("https://api.beatsaver.com/maps/id/$key", 4_000_000, true)
    val item = QuestCatalog.mapItem(JSONObject(data.toString(Charsets.UTF_8)))
    return requireNotNull(item) { "Map is unavailable." }.file.removeSuffix(".zip")
}

internal fun downloadSong(hash: String): ByteArray {
    require(songHash.matches(hash))
    // The hash is a Beat Saber level ID, not a digest of the zip container.
    val bytes = try {
        questDownload("https://cdn.beatsaver.com/$hash.zip", 64_000_000)
    } catch (e: DownloadError) {
        if (e.status != 404) throw e
        questDownload("https://r2cdn.beatsaver.com/$hash.zip", 64_000_000)
    }
    localManifest(bytes, Library.Maps)
    return bytes
}
