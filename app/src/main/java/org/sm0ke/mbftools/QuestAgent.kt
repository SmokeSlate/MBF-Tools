package org.sm0ke.mbftools

import android.content.Context
import android.util.Base64
import java.io.File
import java.io.FileNotFoundException
import java.net.URL
import java.security.MessageDigest
import java.util.UUID
import javax.net.ssl.HttpsURLConnection
import org.json.JSONArray
import org.json.JSONObject

internal fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
internal fun JSONObject.mods() = getJSONArray("installed_mods").objects()

internal class DownloadError(val status: Int) : IllegalStateException("Download failed (HTTP $status). Try again later.")

internal fun questDownload(url: String, limit: Int, json: Boolean = false): ByteArray {
    val connection = URL(url).openConnection() as HttpsURLConnection
    try {
        connection.connectTimeout = 15000
        connection.readTimeout = 45000
        connection.setRequestProperty("User-Agent", "MBFTools/${BuildConfig.VERSION_NAME}")
        if (json) connection.setRequestProperty("Accept", "application/json")
        if (connection.responseCode != 200) throw DownloadError(connection.responseCode)
        check(connection.contentLength <= limit) { "Download exceeds the size limit." }
        return connection.inputStream.use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(32768)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                check(count <= limit - output.size()) { "Download exceeds the size limit." }
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
    } finally {
        connection.disconnect()
    }
}

internal fun digest(bytes: ByteArray, algorithm: String = "SHA-256") =
    MessageDigest.getInstance(algorithm).digest(bytes).joinToString("") { "%02x".format(it) }

internal fun Context.headset() = AdbManager.getAuthorizedDevices(this).singleOrNull()?.name
    ?: error("Connect one headset in Setup before continuing.")

internal fun Context.command(device: String, command: String, timeout: Long = 30000,
                             onLine: ((String) -> Unit)? = null): String {
    val result = AdbManager.shellArgs(this, device, listOf(command), timeout, onLine)
    check(result.exitCode == 0) { result.stderr.take(320).ifBlank { "Headset command failed. Check the connection." } }
    return result.stdout.trim()
}

internal fun Context.modCatalog(): List<JSONObject> =
    assets.open("mod-catalog.json").bufferedReader().use { JSONArray(it.readText()).objects() }

internal class QuestAgent private constructor(private val context: Context, private val device: String) {
    private val dir = "/data/local/tmp/mbftools-${UUID.randomUUID()}"
    private val agent = "$dir/agent"

    private fun shell(command: String) = context.command(device, command)

    private fun push(bytes: ByteArray, name: String): String {
        require(name.matches(Regex("[a-zA-Z0-9_-][a-zA-Z0-9._-]{0,110}")))
        val dest = "$dir/$name"
        val tmp = File.createTempFile("mbf", ".tmp", context.cacheDir)
        try {
            tmp.writeBytes(bytes)
            check(AdbManager.push(context, device, tmp, dest).exitCode == 0) { "Could not stage $name." }
            check(shell("sha256sum $dest").substringBefore(' ') == digest(bytes)) { "Transfer verification failed." }
            return dest
        } finally { tmp.delete() }
    }

    private fun prepare() {
        val binary = try { context.assets.open("mbf-agent").use { it.readBytes() } }
        catch (_: FileNotFoundException) { questDownload(MbfConfig.APP_URL + "mbf-agent", 16_000_000) }
        check(digest(binary) == AGENT_SHA256) { "The verified setup agent is unavailable. Update MBF Tools or use Advanced." }
        shell("mkdir -m 700 $dir")
        push(binary, "agent")
        shell("chmod 700 $agent")
    }

    private fun request(body: JSONObject, expected: String, progress: ((String) -> Unit)? = null): JSONObject {
        body.put("agent_parameters", JSONObject().put("game_id", GAME).put("ignore_package_id", false))
        val input = push((body.toString() + "\n").toByteArray(), "request.json")
        val timeout = if (expected == "ModStatus") 90_000L else 3_600_000L
        val response = context.command(device, "$agent < $input", timeout) { line ->
            if (progress != null && line.contains("LogMsg")) {
                val message = runCatching { JSONObject(line).optString("message") }.getOrNull()
                if (message != null) progress(message)
            }
        }
        val messages = response.lineSequence().filter { it.startsWith("{") }.map { JSONObject(it) }.toList()
        val failure = messages.lastOrNull { it.optString("level") == "Error" }
        if (failure != null) error(failure.getString("message").take(600))
        val receipt = messages.lastOrNull { it.optString("type") == expected }
            ?: error("No $expected receipt. Check the installed game before retrying.")
        if (!receipt.isNull("failures")) error(receipt.getString("failures").take(600))
        return receipt
    }

    fun status() = request(JSONObject().put("type", "GetModStatus"), "ModStatus")

    private fun checkGame(status: JSONObject) {
        val app = status.optJSONObject("app_info")
        check(app?.optString("version") == TARGET && app.optString("loader_installed") == "Scotland2" &&
            app.optBoolean("obb_present")) { "A modded $TARGET installation with game data is required." }
    }

    fun change(id: String, action: String) {
        val current = status()
        checkGame(current)
        val mod = current.mods().singleOrNull { it.getString("id") == id } ?: error("Mod is not installed.")
        check(id != PACK_ID) { "Use setup to manage the recommended pack." }
        check(!mod.optBoolean("is_core") && id !in CORE_IDS) { "Core dependencies are protected." }
        when (action) {
            "mod-remove" -> {
                val result = request(JSONObject().put("type","RemoveMod").put("id",id),"Mods")
                check(result.mods().none { it.getString("id") == id }) { "Removal was not confirmed." }
            }
            "mod-enable", "mod-disable" -> enable(id, action == "mod-enable")
            else -> error("Unsupported action.")
        }
    }

    private fun enable(id: String, enabled: Boolean, progress: ((String) -> Unit)? = null) {
        val updated = request(JSONObject().put("type","SetModsEnabled")
            .put("statuses", JSONObject().put(id, enabled)), "ModSyncResult", progress)
        check(updated.mods().any { it.getString("id") == id && it.getBoolean("is_enabled") == enabled }) {
            "The requested mod state was not confirmed."
        }
    }

    private fun requireDependencies(vararg ids: String) {
        val current = status()
        checkGame(current)
        val enabled = current.mods().filter { it.optBoolean("is_enabled") }.map { it.optString("id") }.toSet()
        for (id in ids) {
            check(id in enabled) { "Enable $id in Manage Game before importing this file." }
        }
    }

    private fun existingSongs(): Set<String> {
        val root = Library.Maps.root
        val files = shell("if [ -d $root ]; then cd $root && find . -mindepth 2 -maxdepth 2 -iname info.dat -print0; fi")
        val cache = shell("cat ${root.substringBeforeLast('/')}/CachedSongData.json 2>/dev/null || true")
        return installedSongHashes(files, cache)
    }

    fun installPlaylist(bytes: ByteArray, file: String, progress: (SongProgress) -> Unit, onReady: (String) -> Unit): String {
        val playlist = JSONObject(bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF"))
        requireDependencies("playlistcore", "songcore")
        val result = installPlaylistSongs(playlist, existingSongs(), progress, ::resolveSongKey, onReady) { hash ->
            importChecked(downloadSong(hash), "$hash.zip", "ImportedSong")
        }
        importChecked(bytes, file, "ImportedFileCopy")
        if (result.failures.isNotEmpty()) {
            result.failures.take(10).forEach { AppLog.warn("Playlist", it) }
            error("Playlist saved. ${result.failures.size} failed. ${result.summary}. Retry to get missing songs.\n${result.failures.first()}")
        }
        return "Playlist installed. ${result.summary}."
    }

    fun installMap(file: String, download: () -> ByteArray): String {
        requireDependencies("songcore")
        if (file.removeSuffix(".zip").lowercase() in existingSongs()) return "Map already installed."
        val bytes = download()
        localManifest(bytes, Library.Maps)
        importChecked(bytes, file, "ImportedSong")
        return "Map installed. Restart Beat Saber."
    }

    fun import(bytes: ByteArray, name: String, type: String): JSONObject {
        when (type) {
            "ImportedSong" -> requireDependencies("songcore")
            "ImportedFileCopy" -> requireDependencies(if (name.endsWith(".bplist")) "playlistcore" else "custommodels")
        }
        return importChecked(bytes, name, type)
    }

    private fun importChecked(bytes: ByteArray, name: String, type: String): JSONObject {
        val result = request(JSONObject().put("type","Import").put("from_path", push(bytes, name)),
            "ImportResult").getJSONObject("result")
        check(result.getString("type") == type) { "Unsupported file for the installed mods." }
        return result
    }

    fun importLocal(bytes: ByteArray, extension: String, kind: Library) {
        val base = "import-" + digest(bytes).take(20)
        when (kind) {
            Library.Mods -> {
                val id = localModId(localManifest(bytes,kind))
                val current = status()
                checkGame(current)
                check(current.mods().none { it.getString("id") == id && it.optBoolean("is_core") }) { "Core mod protected." }
                check(import(bytes,"$base.qmod","ImportedMod").getString("imported_id") == id)
                enable(id,true)
            }
            Library.Maps -> {
                localManifest(bytes,kind)
                import(bytes,"$base.zip","ImportedSong")
            }
            Library.Playlists -> {
                val playlist = JSONObject(bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF"))
                check(playlist.has("playlistTitle") && playlist.optJSONArray("songs") != null) { "Invalid playlist." }
                import(bytes,"$base.bplist","ImportedFileCopy")
            }
            Library.Models -> {
                require(extension in QuestCatalog.modelExtensions)
                import(bytes,"$base.$extension","ImportedFileCopy")
            }
        }
    }

    fun addMod(id: String) {
        val current = status()
        checkGame(current)
        check(current.mods().none { it.getString("id") == id }) { "This mod is already installed." }
        val entry = context.modCatalog().singleOrNull { it.getString("id") == id }
            ?: error("This mod is not available in the 1.40.8 catalog.")
        val url = entry.getString("url")
        require(id !in CORE_IDS && url.startsWith("https://github.com/"))
        val bytes = questDownload(url, 48_000_000)
        check(digest(bytes) == entry.getString("sha256")) { "This download has changed. Check for an app update." }
        val result = import(bytes, "install.qmod", "ImportedMod")
        check(result.getString("imported_id") == id)
        enable(id, true)
    }

    private fun packBytes() = Base64.decode(requireNotNull(targetPack.bundledQmodBase64), Base64.DEFAULT)

    fun setup(progress: InstallProgress) {
        progress.stage(InstallPhase.CHECK, 2, "Checking the game and available versions")
        val before = status()
        val app = before.optJSONObject("app_info") ?: error("Install Beat Saber and start it once first.")
        val core = before.optJSONObject("core_mods") ?: error("Cannot check available versions. Check your internet connection.")
        val targets = core.getJSONArray("downgrade_versions")
        val route = setupRoute(app.getString("version"), if (app.isNull("loader_installed")) null else app.getString("loader_installed"),
            (0 until targets.length()).map { targets.getString(it) }.toSet())
        if (route == SetupRoute.CHANNEL) throw MissingDiff()
        check(route != SetupRoute.MANUAL) { "Another version is already modded. Back up your saves and use Advanced." }
        check(app.optBoolean("obb_present")) { "Open the official game once to finish downloading game data." }
        val repair = core.optString("core_mod_install_status") != "Ready" || before.optString("modloader_install_status") != "Ready"
        progress.route(route, repair)
        if (route != SetupRoute.MODS) {
            progress.stage(InstallPhase.BACKUP, 4, "Backing up shared saves")
            val saves = "/sdcard/Android/data/$GAME/files"
            val backup = "/sdcard/MBFTools/Backups/${UUID.randomUUID()}"
            shell("am force-stop $GAME && mkdir -p $backup && cd $saves || exit 1; " +
                "for f in PlayerData.dat PlayerData.dat.bak AvatarData.dat ControllerProfiles.dat ControllerProfiles.dat.bak; do " +
                "if [ -f \$f ]; then cp \$f $backup/\$f && cmp \$f $backup/\$f || exit 1; fi; done")
            AppLog.info("Setup", "Shared save backup saved to $backup")
            val patch = JSONObject(context.assets.open("setup-1408.json").bufferedReader().use { it.readText() })
            check(patch.getString("downgrade_to") == TARGET)
            if (route == SetupRoute.PATCH) patch.put("downgrade_to", JSONObject.NULL)
            progress.stage(InstallPhase.PATCH, 6, "Preparing Beat Saber 1.40.8")
            val receipt = request(patch, "Patched", progress::agent)
            if (receipt.optBoolean("did_remove_dlc")) AppLog.warn("Setup","Downloaded music packs need to be downloaded again.")
        } else if (repair) {
            progress.stage(InstallPhase.PATCH, 10, "Repairing core mods")
            request(JSONObject().put("type","QuickFix").put("wipe_existing_mods", false), "Mods", progress::agent)
        }
        progress.stage(InstallPhase.PATCH, 77, "Verifying Beat Saber 1.40.8")
        val patched = status()
        checkGame(patched)
        val installed = patched.mods()
        progress.stage(InstallPhase.MODS, 80, "Checking recommended mods")
        if (installed.none { it.getString("id") == PACK_ID && it.getString("version") == "1.0.2" }) {
            progress.stage(InstallPhase.MODS, 81, "Adding recommended mods")
            val result = import(packBytes(),"mods.qmod","ImportedMod")
            check(result.getString("imported_id") == PACK_ID)
        }
        val bundled = targetPack.mods.filter { it.asset != null }
        for ((index, mod) in bundled.withIndex()) {
            val asset = mod.asset ?: continue
            val percent = 82 + 6 * index / bundled.size
            val existing = installed.singleOrNull { it.getString("id") == mod.id }
            if (existing == null) {
                progress.stage(InstallPhase.MODS, percent, "Adding ${mod.displayName}")
                val bytes = context.assets.open(asset).use { it.readBytes() }
                check(import(bytes, asset, "ImportedMod").getString("imported_id") == mod.id)
            }
            if (existing?.optBoolean("is_enabled") != true) {
                progress.stage(InstallPhase.MODS, percent, "Enabling ${mod.displayName}")
                enable(mod.id, true, progress::agent)
            }
        }
        progress.stage(InstallPhase.MODS, 89, "Enabling recommended mods and dependencies")
        enable(PACK_ID, true, progress::agent)
        progress.stage(InstallPhase.VERIFY, 97, "Checking the installed mods")
        val verified = status()
        checkGame(verified)
        check(verified.optJSONObject("core_mods")?.optString("core_mod_install_status") == "Ready" &&
            verified.optString("modloader_install_status") == "Ready") { "Core mods or loader could not be verified." }
        val missing = missingRecommendations(verified.mods().filter { it.optBoolean("is_enabled") }.map { it.getString("id") }.toSet())
        check(missing.isEmpty()) { "Could not enable ${missing.joinToString()}. Check Support and Debug." }
        progress.stage(InstallPhase.VERIFY, 100, "Game and recommended mods verified")
    }

    companion object {
        const val AGENT_SHA256 = "feeaa7e7064226633a7166c84431286820db226b1b5f39be143dff9f2cccf383"
        val CORE_IDS = setOf("bsml","custom-types","FakeId","lapiz","metacore","paper2_scotland2",
            "datakeeper","playlistcore","songcore","songdownloader","unicode","beatsaber-hook","tinyxml2",
            "web-utils","beatsaverplusplus","song-details")

        @Synchronized fun <T> use(context: Context, block: QuestAgent.() -> T): T {
            check(AppPrefs.getGameId(context) == GAME) { "Use Advanced for a custom package." }
            val session = QuestAgent(context, context.headset())
            try {
                session.prepare()
                return session.block()
            } finally {
                runCatching { session.shell("rm -f ${session.dir}/* && rmdir ${session.dir}") }
            }
        }
    }
}
