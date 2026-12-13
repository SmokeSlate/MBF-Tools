package org.sm0ke.mbftools

import java.util.Base64
import java.util.zip.ZipInputStream
import org.junit.Assert.*
import org.junit.Test

class QuestRulesTest {
    @Test fun progressShowsStepsAndAvoidsRawPaths() {
        assertEquals("Downgrading Beat Saber · Step 2/2",setupProgress("Applying diffs set 2/2 (source --> target)"))
        assertEquals("Downloading songcore v1.1.24",setupProgress("Downloading songcore v1.1.24"))
        assertNull(setupProgress("Downloading /sdcard/private"))
        assertNull(setupProgress("Progress: 40.8%"))
    }

    @Test fun exactTargetIsRequiredBeforeReplacingTheGame() {
        assertEquals(SetupRoute.PATCH, setupRoute(TARGET,null,emptySet()))
        assertEquals(SetupRoute.DOWNGRADE, setupRoute("1.47.0_38915",null,setOf(TARGET)))
        assertEquals(SetupRoute.CHANNEL, setupRoute("1.47.0_38915",null,setOf("1.40.8_73790","1.40.8")))
        assertEquals(SetupRoute.MANUAL, setupRoute("1.45.3_30054","Scotland2",setOf(TARGET)))
        assertEquals(SetupRoute.MANUAL, setupRoute(TARGET,"Unknown",emptySet()))
        assertEquals(SetupRoute.MODS, setupRoute(TARGET,"Scotland2",emptySet()))
    }

    @Test fun requiredPackAndVisibleListAgree() {
        val expected = targetPack.mods.map { it.id }.toSet() + PACK_ID
        val bytes = Base64.getDecoder().decode(targetPack.bundledQmodBase64)
        val manifest = ZipInputStream(bytes.inputStream()).use {
            assertEquals("mod.json",it.nextEntry.name)
            it.readBytes().toString(Charsets.UTF_8)
        }
        val actual = Regex(""""id":"([^"]+)"""").findAll(manifest).map { it.groupValues[1] }.toSet()
        val archive = java.io.File(requireNotNull(System.getProperty("literalFixArchive")))
        assertEquals(archive.isFile, BuildConfig.HAS_LITERAL_FIX)
        assertNull(RecommendedModPacks.forVersion("1.40.8_9999"))
        val extras = targetPack.mods.filter { it.asset != null }
        if (archive.isFile) {
            val patch = extras.single()
            assertEquals("LiteralFix", patch.id)
            assertEquals(archive.name, patch.asset)
            assertTrue(patch.id in actual)
            java.util.zip.ZipFile(archive).use { zip ->
                val meta = org.json.JSONObject(zip.getInputStream(zip.getEntry("mod.json")).reader().readText())
                assertEquals("0.1.1",meta.getString("version"))
                assertEquals(patch.id, meta.getString("id"))
                assertEquals(archive.name, "LiteralFix-" + meta.getString("version") + ".qmod")
                assertEquals(TARGET, meta.getString("packageVersion"))
                assertTrue(zip.getEntry(meta.getJSONArray("modFiles").getString(0)).size > 0)
            }
        } else {
            assertTrue(extras.isEmpty())
        }
        assertTrue(actual.containsAll(expected))
        assertTrue((actual - expected).all { it in QuestAgent.CORE_IDS })
        assertTrue(manifest.contains("\"version\":\"$PACK_VERSION\""))
        val deps = org.json.JSONObject(manifest).getJSONArray("dependencies").objects().associateBy { it.getString("id") }
        assertTrue("replay" in expected)
        val fix = deps.getValue("LiteralFix")
        assertEquals("=0.1.1",fix.getString("version"))
        assertEquals("https://github.com/SmokeSlate/BSlitFix/releases/download/v0.1.1/LiteralFix-0.1.1.qmod",
            fix.getString("downloadIfMissing"))
        val pinned = mapOf("chroma" to "2.10.3","NoodleExtensions" to "1.6.3","replay" to "0.5.2",
            "qbeatsaberplus-multiplayer" to "6.4.5", "chatplex-sdk-bs" to "6.4.5", "BetterHaptics" to "0.2.2")
        for ((id,version) in pinned) {
            assertTrue(id in expected)
            val dep = deps.getValue(id)
            assertEquals("=$version",dep.getString("version"))
            assertTrue(dep.getString("downloadIfMissing").contains("/releases/download/v$version"))
        }
        assertTrue(missingRecommendations(actual).isEmpty())
        assertEquals(listOf("songcore"),missingRecommendations(actual - "songcore"))
    }

    @Test fun customTypesCrashDoesNotBlameAnUnrelatedMod() {
        val trace = "signal 11 (SIGSEGV)\n#00 pc 00000000002f689c /data/data/$GAME/files/libs/libcustom-types.so"
        val result = HeadsetCheck("Quest 3", TARGET, true, true, true, true, true, trace, "").findings().single()
        assertTrue(result.contains("Custom Types"))
        assertTrue(result.contains("Keep this core mod enabled"))
        assertFalse(result.contains("ChatPlex"))
        assertFalse(result.contains("Multiplayer"))
    }

    @Test fun reportOnlyIncludesBeatSaberCrashFrames() {
        val raw = """
            12-11 23:54:24.347 10329 10329 F DEBUG   : Cmdline: $GAME
            12-11 23:54:24.347 10329 10329 F DEBUG   : signal 11 (SIGSEGV)
            12-11 23:54:24.347 10329 10329 F DEBUG   :       #01 pc 000039a22c  /data/data/$GAME/files/mods/libreplay.so
            12-11 23:54:24.347 10329 10329 F DEBUG   : other details
            12-11 23:54:24.349 10992 10992 F DEBUG   : Cmdline: other.package
            12-11 23:54:24.349 10992 10992 F DEBUG   :       #01 pc 000039a22c /other/libchroma.so
        """.trimIndent()
        val frames = gameCrashFrames(raw)
        assertTrue(frames.contains("signal 11"))
        assertTrue(frames.contains("libreplay.so"))
        assertFalse(frames.contains("other"))
        assertTrue(gameCrashFrames(raw.replace(GAME,"other.package")).isEmpty())
    }

    @Test fun literalFixGuidanceMatchesOnlyRecordedStartupFramesOnTheTargetBuild() {
        val check = HeadsetCheck("Quest 3",TARGET,true,true,true,true,true,"","")
        for ((id,offset) in mapOf("replay" to "39a22c", "playlistcore" to "3481c8", "chroma" to "333f44",
            "custommodels" to "31e638", "noodleextensions" to "2a5610")) {
            val crash = check.copy(gameLog="SIGSEGV\n#01 pc 0000000000$offset /game/lib$id.so")
            assertTrue(crash.findings().single().contains("Literal Fix 0.1.1"))
            assertTrue(crash.copy(version="1.45.3").findings().none { it.contains("Literal Fix") })
            assertFalse(crash.copy(gameLog="SIGSEGV\n#01 pc 1234 /game/lib$id.so").findings().single().contains("Literal Fix"))
        }
    }

    @Test fun checksUseCrashFramesNotInstalledModNames() {
        val check = HeadsetCheck("Quest 3",TARGET,true,true,true,true,true,"Loaded libchroma.so","")
        assertTrue(check.findings().isEmpty())
        assertTrue(check.copy(recentTrackingWarning=true).findings().single().contains("tracking"))
        assertTrue(check.copy(gameLog = "UnauthorizedAccessException: Access to AvatarData.dat denied")
            .findings().single().contains("ownership"))
        assertTrue(check.copy(gameLog = "UnauthorizedAccessException: AnotherFile").findings().isEmpty())
        val replay = check.copy(gameLog="SIGSEGV\n#01 pc 039a22c /game/libreplay.so\nLoaded libchroma.so")
        assertEquals(1,replay.findings().size)
        assertTrue(replay.findings().single().contains("replay"))
        assertTrue(check.copy(gameLog="signal 11\n#02 pc 0 libplaylistcore.so").findings().single().contains("Keep"))
        assertTrue(check.copy(connected=false).findings().single().contains("port"))
        assertTrue(check.copy(appLog="Creating extracted file").findings().single().contains("Song"))
    }
}
