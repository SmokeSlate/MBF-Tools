package org.sm0ke.mbftools

import org.json.JSONObject
import org.w3c.dom.Element

internal object BeatCam {
    const val permission = "horizonos.permission.CREATE_VIRTUAL_CAMERA"
    private const val HORIZON_NS = "http://schemas.horizonos/sdk"

    // MBF reports mod IDs and enabled state, but no Android permission requirements.
    fun enabled(mods: JSONObject) = mods.optJSONArray("installed_mods")?.objects()?.any {
        it.optString("id").equals("beatcam", ignoreCase = true) && it.optBoolean("is_enabled")
    } == true

    fun needsPatch(game: JSONObject, mods: JSONObject = game): Boolean =
        game.gameReady() && enabled(mods) && patch(game) != null

    // Preserve the installed game's other manifest customizations. Skip reinstalls when ready.
    fun patch(status: JSONObject, androidApi: Int = android.os.Build.VERSION.SDK_INT): String? {
        val xml = status.getJSONObject("app_info").getString("manifest_xml")
        var changed = false
        val result = updateManifest(xml, TARGET) { root ->
            val document = root.ownerDocument
            val permissions = root.getElementsByTagName("uses-permission")
            val camera = (0 until permissions.length).map { permissions.item(it) as Element }
                .filter { it.getAttributeNS(ANDROID_NS, "name") == permission }
            if (camera.isEmpty()) {
                root.appendChild(document.createElement("uses-permission").apply {
                    setAttributeNS(ANDROID_NS, "android:name", permission)
                })
                changed = true
            }
            // Android ignores a permission once the headset exceeds its API cap.
            for (entry in camera) {
                if (!entry.hasAttributeNS(ANDROID_NS, "maxSdkVersion")) continue
                val limit = entry.getAttributeNS(ANDROID_NS, "maxSdkVersion").toIntOrNull()
                if (limit == null || limit < androidApi) {
                    entry.removeAttributeNS(ANDROID_NS, "maxSdkVersion")
                    changed = true
                }
            }
            val nodes = root.getElementsByTagNameNS(HORIZON_NS, "uses-horizonos-sdk")
            check(nodes.length <= 1) { "Multiple Horizon SDK declarations in Beat Saber." }
            val sdk = nodes.item(0) as? Element ?: document.createElementNS(HORIZON_NS, "horizonos:uses-horizonos-sdk").also {
                root.appendChild(it)
            }
            for (key in listOf("minSdkVersion", "targetSdkVersion")) {
                if ((sdk.getAttributeNS(HORIZON_NS, key).toIntOrNull() ?: 0) < 81) {
                    sdk.setAttributeNS(HORIZON_NS, "horizonos:$key", "81")
                    changed = true
                }
            }
        }
        return result.takeIf { changed }
    }
}
