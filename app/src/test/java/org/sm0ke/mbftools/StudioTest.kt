package org.sm0ke.mbftools

import org.json.JSONObject
import kotlin.test.*

class StudioTest {
    @Test fun combinedReview() {
        val hash="B".repeat(40)
        val groups=LibraryDiagnostic.collect { command ->
            when {
                command.startsWith("cat ") -> """{"History of played hashes":["custom_level_$hash","invalid"]}"""
                command.contains("SongCore") -> "${Library.Maps.root}/Song 2\u0000${Library.Maps.root}/Song 1\u0000"
                else -> "${Library.Playlists.root}/Quest.bplist\u0000${Library.Playlists.root}/Private.txt\u0000"
            }
        }
        assertEquals(2,groups.getJSONObject("songs").getInt("count"))
        assertEquals(1,groups.getJSONObject("playlists").getInt("count"))
        assertEquals(hash,groups.getJSONObject("recent").getJSONArray("items").getString(0))
        val payload=JSONObject().put("mods",JSONObject().put("count",3)).put("library",groups)
        assertEquals("Installed mods · 3\nInstalled songs · 2\nRecently played · 1\nPlaylists · 1",LibraryDiagnostic.summary(payload))
    }

    @Test fun missingHistoryIsNotAnEmptyLibrary() {
        val result=LibraryDiagnostic.collect { if(it.startsWith("cat")) error("No mod") else "" }
        assertFalse(result.getJSONObject("recent").getBoolean("available"))
        assertTrue(result.getJSONObject("songs").getBoolean("available"))
        assertFalse(LibraryDiagnostic.collect(null).getJSONObject("playlists").getBoolean("available"))
    }

    @Test fun draftRejectsInjectedTextAndNeverPosts() {
        val js=ChatLinks.diagnosticDraft("a3x9f")
        assertTrue(js.contains("https://logs.mbf.tools/a3x9f"))
        assertFalse(js.contains("submit",true))
        assertFailsWith<IllegalArgumentException> { ChatLinks.diagnosticDraft("abcde&extra") }
    }

    @Test fun onlyTrustedStaffLinks() {
        val token="abcd".repeat(8)
        assertEquals(token,ChatLinks.staffToken("https://staff.mbf.tools/plan/$token"))
        assertEquals(token,ChatLinks.staffToken("mbftools://staff-plan/$token"))
        assertNull(ChatLinks.staffToken("https://staff.mbf.tools.test/plan/$token"))
        assertNull(ChatLinks.staffToken("https://staff.mbf.tools/plan/$token?run=1"))
    }
}
