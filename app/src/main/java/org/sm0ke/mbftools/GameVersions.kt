package org.sm0ke.mbftools

import java.io.StringWriter
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element

internal val gameBuild = Regex("""\d{1,3}\.\d{1,3}\.\d{1,3}_\d{1,15}""")

internal data class GameInstallation(
    val version: String,
    val loader: String?,
    val supported: Set<String>,
    val downgrades: Set<String>
) {
    val modded get() = loader != null

    // MBF cannot calculate diff paths against a patched APK. Check again after store install.
    fun choices(): List<String> = supported.filter {
        if (modded) it != version else it == version || it in downgrades
    }.sortedWith(compareByDescending<String> { it == TARGET }.thenByDescending {
        it.split('.', '_').joinToString(".") { part -> part.padStart(15, '0') }
    })

    fun removeAfterBackup(current: GameInstallation, next: String?, shell: (String) -> String, backup: () -> String): String {
        checkRemoval(current, next)
        check(shell("pidof $GAME || true").isEmpty()) { "Close Beat Saber before uninstalling." }
        val apk = shell("pm path $GAME")
        check(apk.startsWith("package:")) { "Cannot verify the installed game." }
        val path = backup()
        check(shell("pm path $GAME") == apk && shell("pidof $GAME || true").isEmpty()) {
            "Beat Saber started or changed. Check the game and retry."
        }
        val result = shell("pm uninstall $GAME")
        check(result.lines().any { it.trim() == "Success" } &&
            shell("pm list packages $GAME").lines().none { it.trim() == "package:$GAME" }) {
            "Uninstall could not be verified. Check the game in your Quest library."
        }
        return path
    }

    fun checkRemoval(current: GameInstallation, next: String?) {
        check(modded && current.loader == loader && current.version == version) {
            "The installation changed. Check the game again before uninstalling."
        }
        check(next == null || next in current.choices()) { "The selected version is no longer supported." }
    }
}

internal fun JSONObject.installation(): GameInstallation? {
    val app = optJSONObject("app_info") ?: return null
    check(app.has("loader_installed")) { "Cannot verify the mod loader." }
    val core = optJSONObject("core_mods")
    fun versions(name: String): Set<String> {
        val items = core?.optJSONArray(name) ?: JSONArray()
        return (0 until items.length()).map { items.getString(it) }.filter(gameBuild::matches).toSet()
    }
    return GameInstallation(app.getString("version"), if (app.isNull("loader_installed")) null
        else app.getString("loader_installed"), versions("supported_versions"), versions("downgrade_versions"))
}

internal const val ANDROID_NS = "http://schemas.android.com/apk/res/android"

// Apply MBF's standard permissions to the manifest supplied for the exact selected build.
internal fun versionManifest(xml: String, target: String): String = updateManifest(xml, target) { root ->
    fun Element.children(tag: String): List<Element> {
        val nodes = childNodes
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }.filter { it.tagName == tag }
    }
    fun Element.setAndroid(key: String, value: String) = setAttributeNS(ANDROID_NS,"android:$key",value)
    fun Element.named(tag: String, name: String): Element {
        val matches = children(tag).filter { it.getAttributeNS(ANDROID_NS,"name") == name }
        matches.drop(1).forEach { removeChild(it) }
        return matches.firstOrNull() ?: ownerDocument.createElement(tag).also {
            it.setAndroid("name",name)
            appendChild(it)
        }
    }
    val app = root.children("application").single()
    for (key in listOf("debuggable","hardwareAccelerated","requestLegacyExternalStorage")) app.setAndroid(key,"true")
    for (access in listOf("MANAGE","WRITE","READ")) root.named("uses-permission","android.permission.${access}_EXTERNAL_STORAGE")
    app.named("meta-data","com.oculus.supportedDevices").setAndroid("value","quest|quest2")
}

internal fun updateManifest(xml: String, target: String, update: (Element) -> Unit): String {
    require(gameBuild.matches(target) && !xml.contains("<!DOCTYPE", ignoreCase = true))
    val document = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        isExpandEntityReferences = false
    }.newDocumentBuilder().parse(xml.byteInputStream())
    val root = document.documentElement
    check(root.tagName == "manifest" && root.getAttribute("package") == GAME &&
        root.getAttributeNS(ANDROID_NS,"versionName") == target) { "MBF returned a different game manifest." }
    update(root)
    val output = StringWriter()
    TransformerFactory.newInstance().newTransformer().apply {
        setOutputProperty(OutputKeys.OMIT_XML_DECLARATION,"yes")
        transform(DOMSource(document),StreamResult(output))
    }
    return output.toString()
}
