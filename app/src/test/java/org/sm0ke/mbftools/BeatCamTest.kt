package org.sm0ke.mbftools

import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BeatCamTest {
    private val xml = JSONObject(File("src/main/assets/setup-1408.json").readText()).getString("manifest_mod")
    private fun status(manifest: String) = JSONObject().put("app_info", JSONObject().put("manifest_xml", manifest))

    @Test fun addsVirtualCameraOnceAndPreservesGameSettings() {
        val patched = requireNotNull(BeatCam.patch(status(xml)))
        assertTrue(patched.contains(BeatCam.permission))
        assertTrue(patched.contains("horizonos:minSdkVersion=\"81\""))
        assertTrue(patched.contains("horizonos:targetSdkVersion=\"81\""))
        assertTrue(patched.contains("android.permission.MANAGE_EXTERNAL_STORAGE"))
        assertNull(BeatCam.patch(status(patched)))
        assertNull(BeatCam.patch(status(patched.replace("\"81\"", "\"85\""))))
        assertThrows(IllegalStateException::class.java) { BeatCam.patch(status(xml.replace(GAME, "other"))) }
    }

    @Test fun completesExistingHorizonDeclarationWithoutLoweringTarget() {
        val sdk = """<h:uses-horizonos-sdk xmlns:h="http://schemas.horizonos/sdk" h:minSdkVersion="79" h:targetSdkVersion="85"/>"""
        val patched = requireNotNull(BeatCam.patch(status(xml.replace("</manifest>", "$sdk</manifest>"))))
        assertTrue(patched.contains("targetSdkVersion=\"85\""))
        assertNull(BeatCam.patch(status(patched)))
    }

    @Test fun repairsExpiredCameraPermissionAndKeepsOtherLimits() {
        val ready = requireNotNull(BeatCam.patch(status(xml), 34))
        val capped = ready.replace(BeatCam.permission + "\"", BeatCam.permission + "\" android:maxSdkVersion=\"33\"")
            .replace("</manifest>", """<uses-permission android:name="other" android:maxSdkVersion="28"/></manifest>""")
        assertNull(BeatCam.patch(status(capped), 33))
        val fixed = requireNotNull(BeatCam.patch(status(capped), 34))
        assertTrue(fixed.contains("android:maxSdkVersion=\"28\""))
        assertFalse(fixed.contains("android:maxSdkVersion=\"33\""))
        assertNull(BeatCam.patch(status(fixed), 34))
    }

    @Test fun ordinarySetupDoesNotRequestVirtualCameraAccess() {
        assertFalse(xml.contains(BeatCam.permission))
        assertFalse(versionManifest(xml, TARGET).contains(BeatCam.permission))
    }
}
