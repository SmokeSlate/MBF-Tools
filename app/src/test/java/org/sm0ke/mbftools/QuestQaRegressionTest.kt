package org.sm0ke.mbftools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestQaRegressionTest {
    @Test
    fun adbPortsAcceptOnlyValuesWithinTheTcpPortRange() {
        assertEquals(1, parseAdbPort("1"))
        assertEquals(65535, parseAdbPort(" 65535 "))
        for (input in listOf("", "   ", "0", "-7", "65536", "99999999999", "localhost:5555")) {
            assertNull("Port: $input", parseAdbPort(input))
        }
    }

    @Test
    fun adbConnectRequiresASuccessMessage() {
        assertTrue(AdbCommandResult(0, "connected to 127.0.0.1:4444", "").connected())
        assertTrue(AdbCommandResult(0, "already connected to 127.0.0.1:4444", "").connected())
        assertFalse(AdbCommandResult(0, "disconnected from 127.0.0.1:4444", "").connected())
        assertFalse(AdbCommandResult(1, "connected to 127.0.0.1:4444", "").connected())
    }

    @Test
    fun recommendedPacksListModsAvailableForTheInstalledVersion() {
        assertEquals(
            listOf("BetterSongSearch", "BeatLeader", "bsl"),
            RecommendedModPacks.forVersion("1.45.3_30054")?.mods?.map { it.id },
        )
        assertEquals(
            listOf("BetterSongSearch", "BeatLeader"),
            RecommendedModPacks.forVersion("1.40.7_7060")?.mods?.map { it.id },
        )
    }

    @Test
    fun newestSessionsWinAcrossBothLogFolders() {
        val root = "/sdcard/ModData/com.beatgames.beatsaber"
        val newest = "$root/logs2/Latest crash.log"
        val listing = (1..10).map { "$it $root/logs/session-$it.log" }
            .plus("11 $newest")
            .plus("11 $newest")
            .plus("50 $root/settings.log")
            .joinToString("\n")
        val selected = DiagnosticsCollector.newestBeatSaberLogPaths(listing, root)
        assertEquals(listOf(newest) + (10 downTo 4).map { "$root/logs/session-$it.log" }, selected)
    }
}
