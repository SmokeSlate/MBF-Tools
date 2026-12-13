package org.sm0ke.mbftools

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GameVersionsTest {
    private val newer = "1.45.3_30054"
    private val older = "1.37.0_9064817954"
    private fun state(version: String, loader: String?, paths: List<String> = emptyList()): JSONObject =
        JSONObject().put("app_info",JSONObject().put("version",version).put("loader_installed",loader ?: JSONObject.NULL)
            .put("obb_present",true))
            .put("modloader_install_status","Ready")
            .put("core_mods",JSONObject().put("core_mod_install_status","Ready")
                .put("supported_versions",JSONArray(listOf(older,TARGET,newer,TARGET,"not a version")))
                .put("downgrade_versions",JSONArray(paths)))

    @Test fun onlyOfferSupportedPathsForTheCurrentOfficialBuild() {
        val modded = state(newer,"Scotland2").installation()!!
        assertEquals(listOf(TARGET,older),modded.choices())
        val stock = state(newer,null,listOf(older,"1.35.0_123")).installation()!!
        assertEquals(listOf(newer,older),stock.choices())
        assertEquals(listOf(TARGET),state("1.47.0_38915",null,listOf(TARGET)).installation()!!.choices())
        assertTrue(state("1.47.0_38915",null).installation()!!.choices().isEmpty())
        assertNull(JSONObject().installation())
    }

    @Test fun neverRemoveAnOfficialOrChangedInstallation() {
        val game = state(TARGET,"Scotland2").installation()!!
        val stock = game.copy(loader=null)
        game.checkRemoval(game,null)
        game.checkRemoval(game,newer)
        assertThrows(IllegalStateException::class.java) { stock.checkRemoval(stock,null) }
        assertThrows(IllegalStateException::class.java) { game.checkRemoval(stock,null) }
        assertThrows(IllegalStateException::class.java) { game.checkRemoval(game.copy(version=newer),null) }
        assertThrows(IllegalStateException::class.java) { game.checkRemoval(game,TARGET) }
        assertThrows(IllegalStateException::class.java) { game.checkRemoval(game.copy(supported=emptySet()),newer) }
    }

    @Test fun removalStopsIfBackupFailsOrGameStartsOrChangesDuringBackup() {
        val game = state(TARGET,"Scotland2").installation()!!
        var apk = "package:original"
        var pid = ""
        var removed = false
        fun shell(cmd: String) = when (cmd) {
            "pm path $GAME" -> apk
            "pidof $GAME || true" -> pid
            "pm uninstall $GAME" -> "Success".also { removed = true }
            "pm list packages $GAME" -> if (removed) "" else "package:$GAME"
            else -> error("Unexpected command $cmd")
        }
        assertThrows(IllegalStateException::class.java) {
            game.removeAfterBackup(game,null,::shell) { error("Out of space") }
        }
        assertThrows(IllegalStateException::class.java) {
            game.removeAfterBackup(game,newer,::shell) { pid = "123"; "saves" }
        }
        pid = ""
        assertThrows(IllegalStateException::class.java) {
            game.removeAfterBackup(game,null,::shell) { apk = "package:changed"; "saves" }
        }
        assertFalse(removed)
        assertEquals("saves", game.removeAfterBackup(game,newer,::shell) { "saves" })
        assertTrue(removed)
    }

    @Test fun alternativeBuildCannotFallBackToTheRecommendedPack() {
        assertEquals(SetupRoute.PATCH,setupRoute(newer,null,emptySet(),newer))
        assertEquals(SetupRoute.MANUAL,setupRoute(TARGET,"Scotland2",setOf(newer),newer))
        assertEquals(SetupRoute.CHANNEL,setupRoute("1.47.0_38915",null,setOf(TARGET),newer))
        assertEquals(SetupRoute.DOWNGRADE,setupRoute("1.47.0_38915",null,setOf(newer),newer))
        val installed = state(newer,"Scotland2")
        assertTrue(installed.gameReady(newer))
        assertFalse(installed.gameReady())
        assertTrue(installed.canResumeLaunch())
        installed.getJSONObject("app_info").put("obb_present",false)
        assertFalse(installed.canResumeLaunch())
    }

    @Test fun manifestUsesTheSelectedGameAndKeepsItsExistingSettings() {
        val xml = """<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="$GAME"
            android:versionName="$newer" android:versionCode="3237">
            <uses-permission android:name="android.permission.READ_EXTERNAL_STORAGE"/>
            <application android:label="Music"><meta-data android:name="com.oculus.supportedDevices" android:value="quest3"/>
            <activity android:name="Main"/></application></manifest>"""
        val patched = versionManifest(versionManifest(xml,newer),newer)
        assertTrue(patched.contains("3237"))
        assertTrue(patched.contains("Main"))
        assertTrue(patched.contains("quest|quest2"))
        assertTrue(patched.contains("android:hardwareAccelerated=\"true\""))
        for (access in listOf("READ","WRITE","MANAGE"))
            assertEquals(1,Regex("${access}_EXTERNAL_STORAGE").findAll(patched).count())
        assertThrows(IllegalStateException::class.java) { versionManifest(xml,TARGET) }
        assertThrows(IllegalStateException::class.java) { versionManifest(xml.replace(GAME,"other"),newer) }
        assertThrows(IllegalArgumentException::class.java) { versionManifest("<!DOCTYPE manifest>$xml",newer) }
    }
}
