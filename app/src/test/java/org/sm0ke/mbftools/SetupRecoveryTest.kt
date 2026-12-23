package org.sm0ke.mbftools

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SetupRecoveryTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun recoveryNeedsGameDataAndCoreButNotOptionalMods() {
        val app = JSONObject().put("version", TARGET).put("loader_installed","Scotland2").put("obb_present",true)
        val core = JSONObject().put("core_mod_install_status","Ready")
        val state = JSONObject().put("app_info",app).put("core_mods",core).put("modloader_install_status","Ready")
        assertTrue(state.gameReady())
        for (key in listOf("version","loader_installed","obb_present")) {
            val value = app.remove(key)
            assertFalse(state.gameReady())
            app.put(key,value)
        }
        assertFalse(state.put("modloader_install_status","Missing").gameReady())
        state.put("modloader_install_status","Ready")
        core.put("core_mod_install_status","Missing")
        assertFalse(state.gameReady())
        assertFalse(state.canResumeLaunch())
        app.put("loader_installed",JSONObject.NULL)
        assertTrue(state.canResumeLaunch())
        app.put("obb_present",false)
        assertFalse(state.canResumeLaunch())
    }

    private fun shell(script: String): String {
        val process = ProcessBuilder("sh","-s").directory(temp.root).redirectErrorStream(true).start()
        process.outputStream.bufferedWriter().use { it.write(script + "\n") }
        val result = process.inputStream.bufferedReader().use { it.readText() }
        check(process.waitFor() == 0) { result }
        return result.trim()
    }

    @Test fun recordsOnlyCompletedBackupsEvenIfStagingStops() {
        var latest = "previous"
        val backup = SharedSaveBackup("game", "keeper", "new") { latest = it }
        assertThrows(IllegalStateException::class.java) { backup.stage(null) { error("Snapshot failed") } }
        assertEquals("previous", latest)
        assertThrows(SaveConflict::class.java) { backup.stage(null) { "PlayerData.dat" } }
        assertEquals("new", latest)
    }

    @Test fun unmodSnapshotLeavesBothOriginalsAlone() {
        val active = temp.newFolder("active").resolve("PlayerData.dat").apply { writeText("game") }
        val keeper = temp.newFolder("keeper").resolve("PlayerData.dat").apply { writeText("keeper") }
        val conflicts = SharedSaveBackup("active","keeper","snapshot").snapshot(::shell)
        assertEquals(listOf("PlayerData.dat"),conflicts)
        assertEquals("game",active.readText())
        assertEquals("keeper",keeper.readText())
        assertEquals("game",temp.root.resolve("snapshot/PlayerData.dat").readText())
        assertEquals("keeper",temp.root.resolve("snapshot/datakeeper/PlayerData.dat").readText())
    }

    @Test fun missingGameDirectoryStopsBeforeStaging() {
        val keeper = temp.newFolder("keeper").resolve("PlayerData.dat")
        keeper.writeText("previous progress")
        val error = assertThrows(IllegalStateException::class.java) {
            SharedSaveBackup("missing","keeper","backup").stage(null,::shell)
        }
        assertTrue(error.message.orEmpty().contains("Open Beat Saber"))
        assertEquals("previous progress",keeper.readText())
        assertFalse(temp.root.resolve("backup").exists())
    }

    @Test fun verifyStagingAndKeepBothProfilesWhenTheNewerSaveIsEmpty() {
        val game = temp.newFolder("game")
        val keeper = temp.newFolder("keeper")
        val files = listOf("PlayerData.dat","PlayerData.dat.bak","AvatarData.dat","ControllerProfiles.dat","ControllerProfiles.dat.bak")
        val previous = keeper.resolve("PlayerData.dat")
        previous.writeText("years of progress")
        previous.setLastModified(1000000)
        for (f in files) game.resolve(f).writeText("new $f")
        val conflict = assertThrows(SaveConflict::class.java) {
            SharedSaveBackup("game","keeper","first").stage(null,::shell)
        }
        assertEquals(listOf("PlayerData.dat"),conflict.names)
        assertEquals("years of progress",previous.readText())
        SharedSaveBackup("game","keeper","second").stage(SaveSource.DATAKEEPER,::shell)
        assertEquals("years of progress",previous.readText())
        for (f in files.drop(1)) assertEquals("new $f",keeper.resolve(f).readText())
        SharedSaveBackup("game","keeper","third").stage(SaveSource.GAME,::shell)
        assertEquals("years of progress",temp.root.resolve("third/datakeeper/PlayerData.dat").readText())
        for (f in files) {
            assertEquals("new $f",temp.root.resolve("third/$f").readText())
            assertEquals("new $f",keeper.resolve(f).readText())
        }
    }
}
