package org.sm0ke.mbftools

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistInstallTest {
    private val a = "a".repeat(40)
    private val b = "b".repeat(40)
    private val c = "c".repeat(40)
    private fun song(hash: String) = JSONObject().put("hash", hash).put("songName", "Test")
    private fun playlist(vararg songs: JSONObject) = JSONObject().put("playlistTitle","Set")
        .put("songs", JSONArray(songs.toList()))

    @Test fun skipsExistingAndDuplicateVersionsButLeavesPlaylistOrderAlone() {
        val data = playlist(song(a.uppercase()), song(b), song(a), song(b.uppercase()))
        val progress = mutableListOf<SongProgress>()
        val calls = mutableListOf<String>()
        val ready = mutableListOf<String>()
        val result = installPlaylistSongs(data, setOf(a), { progress += it }, { error("unexpected ID") },
            { ready += it }) { calls += it }
        assertEquals(listOf(a,b), ready)
        assertEquals(listOf(b), calls)
        assertEquals(PlaylistResult(1,1, emptyList()), result)
        assertEquals(4, data.getJSONArray("songs").length())
        assertEquals(SongProgress(4,4,"Test"),progress.last())
    }

    @Test fun processesEntirePlaylistRegardlessOfPreviewPageSize() {
        val data = playlist(*(1..240).map { song(it.toString(16).padStart(40,'0')) }.toTypedArray())
        val result = installPlaylistSongs(data,emptySet(),{}, { error("unexpected") }) {}
        assertEquals(240, result.added)
    }

    @Test fun missingHashUsesKeyAndMalformedInputNeverBecomesAUrl() {
        val data = playlist(JSONObject().put("key","123AB"), song("../other"), JSONObject().put("key","/bad"), song(b))
        val calls = mutableListOf<String>()
        val result = installPlaylistSongs(data, emptySet(), {}, { assertEquals("123ab",it); a }) { calls += it }
        assertEquals(listOf(a,b), calls)
        assertEquals(2,result.failures.size)
    }

    @Test fun retriesOnlyFailuresAndContinuesPastUnavailableMaps() {
        val data = playlist(song(a), song(b), song(c))
        val onDisk = mutableSetOf<String>()
        val first = installPlaylistSongs(data, onDisk, {}, { error("unexpected") }) {
            if (it == b) error("missing")
            onDisk += it
        }
        assertEquals(setOf(a,c),onDisk)
        assertTrue(first.failures.single().contains("missing"))
        val retry = installPlaylistSongs(data, onDisk, {}, { error("unexpected") }) { assertEquals(b,it) }
        assertEquals(PlaylistResult(1,2,emptyList()),retry)
    }

    @Test fun pauseLeavesCompletedTracksOnDisk() {
        val onDisk = mutableSetOf<String>()
        val failure = runCatching {
            installPlaylistSongs(playlist(song(a),song(b)),onDisk,{ check(it.index < 2) { "Pause" } },{ a }) { onDisk += it }
        }.exceptionOrNull()
        assertEquals("Pause",failure?.message)
        assertEquals(setOf(a),onDisk)
    }

    @Test fun cacheOnlyCountsFoldersStillOnDisk() {
        val cache = JSONObject().put("${Library.Maps.root}/Artist - Title",JSONObject().put("sha1",a.uppercase()))
            .put("${Library.Maps.root}/Removed",JSONObject().put("sha1",c))
        val files = "./Artist - Title/Info.dat\u0000./$b/info.dat\u0000"
        assertEquals(setOf(a,b),installedSongHashes(files,cache.toString()))
        assertEquals(setOf(b),installedSongHashes(files,""))
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidPlaylistDoesNotStartDownloads() {
        installPlaylistSongs(JSONObject(),emptySet(),{}, { a }) { error("unexpected") }
    }
}
