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
    fun browserResolvesBothFullBuildNamesAndSeparateVersionCodes() {
        for (build in RecommendedModPacks.supportedVersionTags()) {
            val name = build.substringBefore('_')
            val code = build.substringAfter('_').toLong()
            assertEquals(build, BeatSaberVersionResolver.buildTag(name, code))
            assertEquals(build, BeatSaberVersionResolver.buildTag(build, 123L))
            val unknown = BeatSaberVersionResolver.buildTag("${name}_9999", code)
            assertNull(RecommendedModPacks.forVersion(unknown))
        }
    }

    @Test
    fun selectedRecommendationsStayOnTheirBuilds() {
        fun ids(build: String) = requireNotNull(RecommendedModPacks.forVersion(build)).mods.map { it.id }
        assertEquals(listOf("BetterSongSearch", "bsl", "graphicstweaks", "BSFixes"), ids("1.47.0_38915"))
        assertTrue("transitions" in ids(TARGET))
        assertTrue(ids("1.35.0_8016709773").containsAll(listOf("haptic-revert", "qosmetics-notes",
            "qosmetics-sabers", "qosmetics-walls")))
        assertEquals(setOf("1.40.4_5283", "1.40.7_7060"),
            RecommendedModPacks.supportedVersionTags().filter { "BeatTogether" in ids(it) }.toSet())
    }

    @Test
    fun recommendedPacksCoverSupportedBuildsWithoutCrossingBuilds() {
        val builds = setOf("1.35.0_8016709773", "1.37.0_9064817954", "1.40.4_5283",
            "1.40.6_6407", "1.40.7_7060", TARGET, "1.45.3_30054", "1.47.0_38915")
        assertEquals(builds, RecommendedModPacks.supportedVersionTags())
        for (build in builds) {
            val pack = requireNotNull(RecommendedModPacks.forVersion(build.replace('_', '+')))
            assertEquals(build, pack.versionTag)
            val ids = pack.mods.map { it.id }
            assertEquals(ids.size, ids.distinct().size)
            assertTrue(ids.isNotEmpty())
            assertNull(RecommendedModPacks.forVersion(build.substringBefore('_') + "_9999"))
            if (build != TARGET) {
                assertNull(pack.bundledQmodBase64)
                assertTrue(pack.mods.none { it.asset != null || it.id == "LiteralFix" ||
                    it.id in LiveMods.effectVersions || it.id in QuestAgent.CORE_IDS })
            }
        }
        assertEquals("1.47.0_38915", RecommendedModPacks.forVersion("1.47.0")?.versionTag)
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
