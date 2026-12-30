package org.sm0ke.mbftools

import android.content.Context
import java.io.File
import java.net.URI
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject

internal data class ModListing(
    val id: String, val name: String, val version: String, val author: String,
    val description: String, val url: String, val hash: String, val cover: String
) {
    val recommended = targetPack.mods.any { it.id == id }
    fun matches(query: String) = listOf(name, author, id, description).any { it.contains(query.trim(), true) }

    fun verify(bytes: ByteArray, target: String = TARGET, release: (String) -> JSONObject) {
        // A re-uploaded asset can have a stale BSQMods hash. Only accept the exact release asset's SHA-256.
        if (!digest(bytes, "SHA-1").equals(hash, true)) {
            val path = URI(url).rawPath
            val repo = path.substringBefore("/releases/download/")
            val tag = path.substringAfter("/releases/download/").substringBefore('/')
            val metadata = release("https://api.github.com/repos$repo/releases/tags/$tag")
            val asset = metadata.getJSONArray("assets").objects().singleOrNull {
                it.optString("browser_download_url") == url.substringBefore('?')
            }
            check(asset?.optString("digest") == "sha256:" + digest(bytes)) {
                "Mod checksum mismatch. Refresh Add Mods and try again."
            }
        }
        val meta = localManifest(bytes, Library.Mods)
        checkModTarget(meta, target)
        check(id !in QuestAgent.CORE_IDS && id != PACK_ID && meta.getString("id") == id && meta.optString("version") == version &&
            meta.optString("packageVersion") == target && meta.optString("modloader") == "Scotland2" &&
            !LiveMods.blockedDependency(meta)) { "This QMOD does not match the selected release or its requirements." }
    }
}

internal data class ModCatalog(val items: Map<String, ModListing>, val cached: Boolean = false)

internal object LiveMods {
    private fun download(target: String): ByteArray {
        require(target in RecommendedModPacks.supportedVersionTags())
        return questDownload("https://mods.bsquest.xyz/$target.json", 4_000_000, json = true, timeout = 10_000)
    }

    fun recommendations(target: String, missing: List<RecommendedMod>): Map<String, ModListing> {
        if (missing.isEmpty()) return emptyMap()
        val catalog = parse(download(target))
        return missing.associate { mod ->
            val listing = catalog[mod.id] ?: error(
                "${mod.displayName} is unavailable for $target. Retry or choose core mods only."
            )
            mod.id to listing
        }
    }

    val effectVersions = mapOf("chroma" to "2.10.3", "NoodleExtensions" to "1.6.3", "replay" to "0.5.2")
    private val excluded = setOf(PACK_ID.lowercase())
    // Dependencies are resolved by the agent, outside the direct listing's version check.
    private val blockedDependencies = excluded + effectVersions.keys.map { it.lowercase() }
    val validId = Regex("[a-zA-Z0-9_-][a-zA-Z0-9_+.-]{0,63}")
    private val release = Regex("""\d{1,8}\.\d{1,8}\.\d{1,8}""")
    private val checksum = Regex("[0-9a-fA-F]{40}")
    private val coverUrl = Regex("""https?://mods\.bsquest\.xyz/covers/[a-fA-F0-9]{40}\.png""")
    private val downloadPath = Regex("""/[^/]+/[^/]+/releases/download/[^/]+/[^/]+\.qmod""", RegexOption.IGNORE_CASE)
    private val scope = CoroutineScope(Dispatchers.IO)
    private var current: ModCatalog? = null

    // The launcher finishes immediately. Share its request with the next activity.
    fun preload(context: Context) {
        scope.launch { load(context, refresh = true) }
    }

    @Synchronized
    fun load(context: Context, refresh: Boolean = false): ModCatalog {
        if (!refresh) current?.let { return it }
        val file = File(context.cacheDir, "bsqmods-$TARGET.json")
        return refreshCatalog(file, current) {
            download(TARGET)
        }.also { current = it }
    }

    internal fun refreshCatalog(file: File, previous: ModCatalog?, fetch: () -> ByteArray): ModCatalog =
        runCatching {
            val bytes = fetch()
            val items = parse(bytes)
            runCatching {
                val tmp = File(file.parentFile, file.name + ".tmp")
                try {
                    tmp.writeBytes(bytes)
                    if (!tmp.renameTo(file)) {
                        // Some filesystems cannot rename over an existing file.
                        tmp.copyTo(file, overwrite = true)
                    }
                } finally {
                    tmp.delete()
                }
            }.onFailure { AppLog.warn("Mods", "Could not cache the mod list.") }
            ModCatalog(items)
        }.getOrElse {
            AppLog.warn("Mods", "Could not refresh the mod list: " + it.javaClass.simpleName)
            val saved = previous?.items?.takeIf { it.isNotEmpty() } ?: runCatching {
                parse(file.inputStream().use { it.readLimited(4_000_000) })
            }.getOrDefault(emptyMap())
            ModCatalog(saved, cached = true)
        }

    fun blockedDependency(entry: JSONObject): Boolean {
        val dependencies = entry.optJSONArray("dependencies") ?: return false
        return (0 until dependencies.length()).any { index ->
            val dep = dependencies.getJSONObject(index)
            dep.optBoolean("required", true) && dep.getString("id").lowercase() in blockedDependencies
        }
    }

    fun parse(bytes: ByteArray): Map<String, ModListing> {
        val data = JSONObject(bytes.toString(Charsets.UTF_8))
        val result = mutableMapOf<String, ModListing>()
        for (id in data.keys()) {
            if (!validId.matches(id) || id in QuestAgent.CORE_IDS || id.lowercase() in excluded) continue
            val versions = data.optJSONObject(id) ?: continue
            val entries = versions.keys().asSequence().filter(release::matches).mapNotNull { version ->
                val entry = versions.optJSONObject(version) ?: return@mapNotNull null
                runCatching { listing(id, version, entry) }.getOrNull()
            }
            entries.maxWithOrNull(compareBy<ModListing> { it.version.substringBefore('.').toInt() }
                .thenBy { it.version.split('.')[1].toInt() }
                .thenBy { it.version.substringAfterLast('.').toInt() })?.let { result[id] = it }
        }
        check(result.isNotEmpty()) { "No compatible mods found." }
        return result
    }

    private fun listing(id: String, version: String, entry: JSONObject): ModListing? {
        if (id.lowercase() in blockedDependencies && effectVersions[id] != version) return null
        if (entry.getString("id") != id || entry.getString("version") != version ||
            entry.getString("modloader") != "Scotland2" || entry.optBoolean("isLibrary") ||
            blockedDependency(entry)) return null
        val hash = entry.optString("hash")
        val url = URI(entry.getString("download"))
        if (!checksum.matches(hash) || url.scheme != "https" || url.rawAuthority != "github.com" ||
            !downloadPath.matches(url.rawPath) || url.normalize() != url) return null
        val cover = entry.optString("cover").takeIf(coverUrl::matches)?.replaceFirst("http:", "https:").orEmpty()
        fun text(key: String) = (entry.opt(key) as? String)?.trim().orEmpty()
        return ModListing(id, text("name").ifBlank { id }, version, text("author"), text("description"),
            url.toASCIIString(), hash, cover)
    }
}
