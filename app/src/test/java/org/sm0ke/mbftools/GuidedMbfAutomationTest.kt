package org.sm0ke.mbftools

import java.io.ByteArrayInputStream
import java.util.Base64
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuidedMbfAutomationTest {
    @Test
    fun stagesHaveMonotonicMilestoneProgress() {
        val progress = GuidedMbfStage.entries.filter { it != GuidedMbfStage.FAILED }.map { it.progress }
        assertEquals(progress.sorted(), progress)
        assertEquals(100, GuidedMbfStage.COMPLETE.progress)
    }

    @Test
    fun scriptTargetsExactVersionAndExpectedMods() {
        val template =
                "__TARGET_VERSION_NAME__ __TARGET_VERSION_TAG__ __INITIAL_VERSION_TAG__ __EXPECTED_MOD_IDS__"
        val script =
                GuidedMbfAutomation.buildScript(
                        template,
                        "1.41.0_9000",
                        listOf("BeatLeader", "songcore")
                )

        assertTrue(script.contains("1.40.8_7379"))
        assertTrue(script.contains("1.41.0_9000"))
        assertTrue(script.contains("BeatLeader"))
        assertFalse(script.contains("__TARGET_VERSION_TAG__"))
        assertFalse(script.contains("__EXPECTED_MOD_IDS__"))
    }

    @Test
    fun wireStagesRejectUnknownValues() {
        assertEquals(GuidedMbfStage.PATCHING, GuidedMbfStage.fromWire("patching"))
        assertEquals(null, GuidedMbfStage.fromWire("made-up-stage"))
    }

    @Test
    fun targetVersionHasBundledRecommendedPack() {
        val pack = RecommendedModPacks.forVersion(GuidedMbfAutomation.TARGET_VERSION_TAG)

        assertNotNull(pack)
        assertEquals(GuidedMbfAutomation.TARGET_VERSION_TAG, pack?.versionTag)
        assertTrue(pack?.mods?.isNotEmpty() == true)
        assertTrue(pack?.bundledQmodBase64?.isNotBlank() == true)
    }

    @Test
    fun targetVersionPackOmitsNoodleExtensionsFromTheUiAndQmod() {
        val pack = requireNotNull(RecommendedModPacks.forVersion(GuidedMbfAutomation.TARGET_VERSION_TAG))
        assertFalse(pack.mods.any { it.id.equals("NoodleExtensions", ignoreCase = true) })

        val bundle = Base64.getDecoder().decode(requireNotNull(pack.bundledQmodBase64))
        ZipInputStream(ByteArrayInputStream(bundle)).use { zip ->
            assertEquals("mod.json", zip.nextEntry?.name)
            val manifest = zip.readBytes().toString(Charsets.UTF_8)
            assertFalse(manifest.contains("\"NoodleExtensions\"", ignoreCase = true))
        }
    }
}
