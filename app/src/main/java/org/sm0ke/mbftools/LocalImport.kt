package org.sm0ke.mbftools

import java.io.InputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import org.json.JSONObject

internal fun importKind(extension: String) = when (extension) {
    "qmod" -> Library.Mods
    "zip" -> Library.Maps
    "bplist", "json" -> Library.Playlists
    in QuestCatalog.modelExtensions -> Library.Models
    else -> error("Choose a Quest QMOD, map ZIP, playlist or Quest model.")
}

internal fun InputStream.readLimited(limit: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(32768)
    while (true) {
        val n = read(buffer)
        if (n < 0) break
        check(n <= limit - output.size()) { "File exceeds the import size limit." }
        output.write(buffer,0,n)
    }
    check(output.size() > 0) { "File is empty." }
    return output.toByteArray()
}

internal fun localManifest(bytes: ByteArray, kind: Library): JSONObject {
    val filename = if (kind == Library.Mods) "mod.json" else "Info.dat"
    var manifest: JSONObject? = null
    ZipInputStream(bytes.inputStream()).use { zip ->
        val buffer = ByteArray(32768)
        var remaining = 256_000_000
        while (true) {
            val entry = zip.nextEntry ?: break
            require(!entry.name.startsWith('/') && '\\' !in entry.name && ".." !in entry.name.split('/')) {
                "Invalid archive path."
            }
            if (entry.name.equals(filename,true)) {
                check(manifest == null) { "Duplicate $filename." }
                manifest = JSONObject(zip.readLimited(1_000_000).toString(Charsets.UTF_8).removePrefix("\uFEFF"))
            } else {
                while (true) {
                    val n = zip.read(buffer)
                    if (n < 0) break
                    remaining -= n
                    check(remaining >= 0) { "Archive expands beyond the import size limit." }
                }
            }
        }
    }
    return requireNotNull(manifest) { "Missing $filename. Choose a single Quest mod or map archive." }
}

internal fun localModId(manifest: JSONObject): String {
    val id = manifest.getString("id")
    require(id.isNotBlank() && id !in QuestAgent.CORE_IDS && id != PACK_ID) { "Use setup to manage core mods." }
    require(manifest.optString("packageId").ifBlank { GAME } == GAME &&
        manifest.optString("packageVersion").ifBlank { TARGET } == TARGET &&
        manifest.optString("modloader").ifBlank { "Scotland2" } == "Scotland2") {
        "This mod does not target Beat Saber 1.40.8 with Scotland2."
    }
    return id
}
