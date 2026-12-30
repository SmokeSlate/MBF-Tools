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
internal fun JSONObject.gameReady(target: String = TARGET): Boolean {
    val game = optJSONObject("app_info") ?: return false
    return game.optString("version") == target && game.optString("loader_installed") == "Scotland2" &&
        game.optBoolean("obb_present") && optString("modloader_install_status") == "Ready" &&
        optJSONObject("core_mods")?.optString("core_mod_install_status") == "Ready"
}

internal fun JSONObject.recommendationsReady(): Boolean {
    val enabled = mods().filter { it.optBoolean("is_enabled") }.associateBy { it.getString("id") }
    return enabled[PACK_ID]?.optString("version") == PACK_VERSION &&
        enabled["LiteralFix"]?.optString("version") == "0.1.1" &&
        missingRecommendations(enabled.keys).isEmpty()
}

// Old releases set pending before discovering missing diffs. An intact stock
// game, including one restored after a failed install, is also safe to launch.
internal fun JSONObject.canResumeLaunch(): Boolean {
    val game = optJSONObject("app_info") ?: return false
    val version = game.optString("version")
    if (version.isBlank()) return false
    return gameReady(version) || (game.has("loader_installed") && game.isNull("loader_installed") &&
        game.optBoolean("obb_present"))
}

internal fun checkEffectSupport(id: String, version: String, installed: List<JSONObject>) {
    if (id == "LiteralFix" && version == "0.1.0") {
        check(installed.none { it.optString("id") == "replay" && it.optBoolean("is_enabled") }) {
            "Disable Replay before installing Literal Fix 0.1.0."
        }
    }
    val supported = LiveMods.effectVersions[id] ?: return
    val fix = installed.singleOrNull { it.optString("id") == "LiteralFix" && it.optBoolean("is_enabled") }
    val fixVersion = fix?.optString("version")
    check(version == supported) { "This build supports $id $supported." }
    check(fixVersion == "0.1.1" || (id != "replay" && fixVersion == "0.1.0")) {
        "Enable Literal Fix 0.1.1 before using $id. To install it, open Advanced and choose Mod Beat Saber."
    }
}

internal fun RecommendedModPack.missingMods(installed: Map<String, JSONObject>): List<RecommendedMod> {
    for (mod in mods) {
        val existing = installed[mod.id] ?: continue
        check(existing.optString("game_version") == versionTag) {
            "Remove the incompatible ${mod.displayName} in Open MBF before retrying setup."
        }
    }
    return mods.filterNot { it.id in installed }
}

internal fun JSONObject.mods() = getJSONArray("installed_mods").objects()

internal class DownloadError(val status: Int) : IllegalStateException("Download failed (HTTP $status). Try again later.")

internal fun questDownload(url: String, limit: Int, json: Boolean = false, timeout: Int = 45_000): ByteArray {
    val connection = URL(url).openConnection() as HttpsURLConnection
    try {
        connection.connectTimeout = minOf(15_000, timeout)
        connection.readTimeout = timeout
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

    private fun checkGame(status: JSONObject, target: String = TARGET) {
        val app = status.optJSONObject("app_info")
        check(target.isNotBlank() && app?.optString("version") == target && app.optString("loader_installed") == "Scotland2" &&
            app.optBoolean("obb_present")) { "A modded $target installation with game data is required." }
    }

    fun disableOptionalMods() {
        val current = status()
        check(current.gameReady()) { "Repair your game and core mods before trying core only." }
        check(shell("pidof $GAME || true").isEmpty()) { "Close Beat Saber before changing the enabled mods." }
        val ids = current.mods().filter { it.optBoolean("is_enabled") && !it.optBoolean("is_core") &&
            it.getString("id") !in CORE_IDS }.map { it.getString("id") }
        if (ids.isEmpty()) return
        val changes = JSONObject()
        ids.forEach { changes.put(it,false) }
        request(JSONObject().put("type","SetModsEnabled").put("statuses",changes), "ModSyncResult")
        val after = status()
        check(after.gameReady() && after.mods().none { it.getString("id") in ids && it.optBoolean("is_enabled") }) {
            "Could not verify core-only mode. Check Manage Game."
        }
    }

    fun change(id: String, action: String) {
        val current = status()
        checkGame(current)
        val mod = current.mods().singleOrNull { it.getString("id") == id } ?: error("Mod is not installed.")
        check(id != PACK_ID) { "Use setup to manage the recommended pack." }
        check(!mod.optBoolean("is_core") && id !in CORE_IDS) { "Core dependencies are protected." }
        if (action == "mod-enable") checkEffectSupport(id, mod.optString("version"), current.mods())
        if (id == "LiteralFix" && action in setOf("mod-disable","mod-remove")) {
            check(current.mods().none { it.optBoolean("is_enabled") && it.optString("id") in LiveMods.effectVersions }) {
                "Disable Chroma, Noodle Extensions and Replay before turning off Literal Fix."
            }
        }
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
                val manifest = localManifest(bytes,kind)
                val current = status()
                val installed = current.mods()
                val gameVersion = current.optJSONObject("app_info")?.optString("version").orEmpty()
                val id = localModId(manifest, installed, gameVersion)
                checkGame(current, importTarget(id, gameVersion))
                checkEffectSupport(id, manifest.optString("version"), installed)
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

    fun addMod(id: String, selected: ModListing? = null) {
        val current = status()
        checkGame(current)
        check(current.mods().none { it.getString("id") == id }) { "This mod is already installed." }
        val entry = LiveMods.load(context).items[id]
            ?: error("This mod is unavailable for Beat Saber 1.40.8. Refresh Add Mods and try again.")
        check(selected == null || selected == entry) { "This listing changed. Reopen Add Mods and try again." }
        checkEffectSupport(id, entry.version, current.mods())
        importListing(entry, TARGET)
        enable(id, true)
    }

    private fun importListing(entry: ModListing, target: String) {
        val bytes = questDownload(entry.url, 48_000_000)
        entry.verify(bytes, target) { url ->
            JSONObject(questDownload(url, 2_000_000, json = true).toString(Charsets.UTF_8))
        }
        val result = import(bytes, "install.qmod", "ImportedMod")
        check(result.getString("imported_id") == entry.id)
    }

    private fun installEssentials(pack: RecommendedModPack, patched: JSONObject, progress: InstallProgress) {
        val target = pack.versionTag
        progress.stage(InstallPhase.MODS, 80, "Checking recommended mods for $target")
        val installed = patched.mods().associateBy { it.getString("id") }
        val missing = pack.missingMods(installed)
        val downloads = LiveMods.recommendations(target, missing)
        for ((index, mod) in pack.mods.withIndex()) {
            progress.stage(InstallPhase.MODS, 81 + 15 * index / pack.mods.size, "Checking ${mod.displayName}")
            downloads[mod.id]?.let { importListing(it, target) }
            if (installed[mod.id]?.optBoolean("is_enabled") != true) enable(mod.id, true, progress::agent)
        }
        progress.stage(InstallPhase.VERIFY, 97, "Checking the installed mods")
        val verified = status()
        check(verified.gameReady(target)) { "Core mods or loader could not be verified." }
        val enabled = verified.mods().filter {
            it.optBoolean("is_enabled") && it.optString("game_version") == target
        }.map { it.getString("id") }
        val inactive = pack.mods.filterNot { it.id in enabled }
        check(inactive.isEmpty()) { "Could not enable ${inactive.joinToString { it.displayName }}. Check Open MBF." }
        progress.stage(InstallPhase.VERIFY, 100, "Game and recommended mods verified")
    }

    private fun patchTemplate(): JSONObject {
        val patch = JSONObject(context.assets.open("setup-1408.json").bufferedReader().use { it.readText() })
        check(patch.getString("downgrade_to") == TARGET)
        return patch
    }

    private fun applyPatch(patch: JSONObject, progress: InstallProgress? = null) {
        val receipt = request(patch, "Patched") { message ->
            if (message.startsWith("Reinstalling modded app")) AppPrefs.setGameSetupPending(context, true)
            progress?.agent(message)
        }
        if (receipt.optBoolean("did_remove_dlc")) AppLog.warn("Setup","Downloaded music packs need to be downloaded again.")
    }

    fun patchVirtualCamera(source: SaveSource?): Boolean {
        val current = status()
        checkGame(current)
        check(shell("pm list permissions").lineSequence().any { it.trim() == "permission:${BeatCam.permission}" }) {
            "Virtual camera support is unavailable. BeatCam requires Horizon OS v81 or newer."
        }
        val manifest = BeatCam.patch(current) ?: return false
        check(current.gameReady()) { "Repair core mods before patching Beat Saber." }
        check(shell("pidof $GAME || true").isEmpty()) { "Close Beat Saber before applying the patch." }
        val patch = patchTemplate()
            .put("downgrade_to", JSONObject.NULL).put("remodding", true).put("manifest_mod", manifest)
        backupSaves(source)
        applyPatch(patch)
        val after = status()
        check(after.gameReady() && BeatCam.patch(after) == null) { "Could not verify the virtual camera patch. Check Manage Game." }
        AppPrefs.setGameSetupPending(context, false)
        return true
    }

    private fun packBytes() = Base64.decode(requireNotNull(targetPack.bundledQmodBase64), Base64.DEFAULT)

    private fun backupSaves(source: SaveSource?, snapshotOnly: Boolean = false): String {
        // Paths are resolved by the paired headset shell.
        val storage = "/sdcard"
        val path = "$storage/MBFTools/Backups/${UUID.randomUUID()}"
        val backup = SharedSaveBackup("$storage/Android/data/$GAME/files", "$storage/ModData/$GAME/Mods/datakeeper", path) { saved ->
            AppPrefs.rememberBackup(context, saved)
            AppLog.info("Setup", "Shared save backup saved to $saved")
        }
        if (snapshotOnly) backup.snapshot(::shell) else backup.stage(source, ::shell)
        return path
    }

    fun removeModdedGame(expected: GameInstallation, next: String?, source: SaveSource?): String {
        val current = status().installation() ?: error("Beat Saber is no longer installed.")
        val path = expected.removeAfterBackup(current, next, { context.command(device,it,120_000) }) {
            val snapshot = backupSaves(source, snapshotOnly = next == null)
            if (current.version == TARGET) {
                // A cache miss only means a future downgrade will download the patches.
                runCatching { request(JSONObject().put("type", "CacheGameData"), "GameDataCached") }
                    .onFailure { AppLog.warn("Setup", "Could not cache game data for a later install.") }
            }
            snapshot
        }
        AppPrefs.setRequestedVersion(context,next)
        AppPrefs.setGameSetupPending(context,false)
        return path
    }

    fun setup(progress: InstallProgress, saveSource: SaveSource? = null, target: String = TARGET,
              includeRecommended: Boolean = true) {
        progress.stage(InstallPhase.CHECK, 2, "Checking the game and available versions")
        val before = status()
        val state = before.installation() ?: error("Install Beat Saber and start it once first.")
        val app = before.getJSONObject("app_info")
        val core = before.optJSONObject("core_mods") ?: error("Cannot check available versions. Check your internet connection.")
        check(target in state.supported) { "Core mods are unavailable for $target. Choose another version in Advanced." }
        val route = setupRoute(state.version, state.loader, state.downgrades, target)
        if (route == SetupRoute.CHANNEL) throw MissingDiff(target)
        check(route != SetupRoute.MANUAL) { "Use Change Modded Version in Advanced to reinstall the official game first." }
        check(app.optBoolean("obb_present")) { "Open the official game once to finish downloading game data." }
        val repair = core.optString("core_mod_install_status") != "Ready" || before.optString("modloader_install_status") != "Ready"
        progress.route(route, repair)
        if (route != SetupRoute.MODS) {
            val patch = patchTemplate()
            if (target != TARGET) {
                val xml = if (route == SetupRoute.PATCH) app.getString("manifest_xml") else
                    request(JSONObject().put("type","GetDowngradedManifest").put("version",target),
                        "DowngradedManifest").getString("manifest_xml")
                patch.put("manifest_mod",versionManifest(xml,target))
            }
            patch.put("downgrade_to", if (route == SetupRoute.PATCH) JSONObject.NULL else target)
            if (target == TARGET) {
                val files = JSONArray()
                for (mod in targetPack.mods) {
                    val asset = mod.asset ?: continue
                    val path = push(context.assets.open(asset).use { it.readBytes() }, asset)
                    files.put(JSONArray().put(mod.id).put(path))
                }
                files.put(JSONArray().put(PACK_ID).put(push(packBytes(), "mods.qmod")))
                patch.put("setup_mods", files)
            }
            progress.stage(InstallPhase.BACKUP, 4, "Backing up shared saves")
            shell("am force-stop $GAME")
            backupSaves(saveSource)
            progress.stage(InstallPhase.PATCH, 6, "Preparing Beat Saber ${target.substringBefore('_')}")
            applyPatch(patch, progress)
        } else if (repair) {
            progress.stage(InstallPhase.PATCH, 10, "Repairing core mods")
            AppPrefs.setGameSetupPending(context, true)
            request(JSONObject().put("type","QuickFix").put("wipe_existing_mods", false), "Mods", progress::agent)
        }
        progress.stage(InstallPhase.PATCH, 77, "Verifying Beat Saber ${target.substringBefore('_')}")
        val patched = if (route == SetupRoute.MODS && !repair) before else status()
        check(patched.gameReady(target)) { "Core mods or game data need repair. Retry setup." }
        AppPrefs.setGameSetupPending(context, false)
        if (target != TARGET) {
            val pack = RecommendedModPacks.forVersion(target)?.takeIf { it.versionTag == target }
            if (includeRecommended && pack != null) installEssentials(pack, patched, progress)
            else progress.stage(InstallPhase.VERIFY, 100, "Game and core mods verified")
            return
        }
        val installed = patched.mods()
        progress.stage(InstallPhase.MODS, 80, "Checking recommended mods")
        val previousPack = installed.singleOrNull { it.getString("id") == PACK_ID }
        if (patched.recommendationsReady()) {
            progress.stage(InstallPhase.VERIFY, 100, "Game and recommended mods verified")
            return
        }
        if (previousPack?.getString("version") != PACK_VERSION) {
            progress.stage(InstallPhase.MODS, 81, "Adding recommended mods")
            val result = import(packBytes(),"mods.qmod","ImportedMod")
            check(result.getString("imported_id") == PACK_ID)
        }
        val bundled = targetPack.mods.filter { it.asset != null }
        for ((index, mod) in bundled.withIndex()) {
            val asset = mod.asset ?: continue
            val percent = 82 + 6 * index / bundled.size
            val existing = installed.singleOrNull { it.getString("id") == mod.id }
            val upgrade = mod.id == "LiteralFix" && existing?.optString("version") == "0.1.0"
            if (existing == null || upgrade) {
                progress.stage(InstallPhase.MODS, percent, "Adding ${mod.displayName}")
                val bytes = context.assets.open(asset).use { it.readBytes() }
                check(import(bytes, asset, "ImportedMod").getString("imported_id") == mod.id)
            }
            if (upgrade || existing?.optBoolean("is_enabled") != true) {
                progress.stage(InstallPhase.MODS, percent, "Enabling ${mod.displayName}")
                enable(mod.id, true, progress::agent)
            }
        }
        progress.stage(InstallPhase.MODS, 89, "Enabling recommended mods and dependencies")
        enable(PACK_ID, true, progress::agent)
        progress.stage(InstallPhase.VERIFY, 97, "Checking the installed mods")
        val verified = status()
        check(verified.gameReady()) { "Core mods or loader could not be verified." }
        val enabled = verified.mods().filter { it.optBoolean("is_enabled") }
        check(enabled.any { it.optString("id") == "LiteralFix" && it.optString("version") == "0.1.1" }) {
            "Literal Fix 0.1.1 is required for Replay. Retry setup before launching Beat Saber."
        }
        val missing = missingRecommendations(enabled.map { it.getString("id") }.toSet())
        check(missing.isEmpty()) { "Could not enable ${missing.joinToString()}. Check Support and Debug." }
        progress.stage(InstallPhase.VERIFY, 100, "Game and recommended mods verified")
    }

    companion object {
        const val AGENT_SHA256 = "2f435be928685fcac0ac4b4e3e2026c52c2acd704f355f39c0cf94b39206b127"
        val CORE_IDS = setOf("bsml","custom-types","FakeId","lapiz","metacore","paper2_scotland2",
            "datakeeper","playlistcore","songcore","songdownloader","unicode",HOOK_ID,"tinyxml2",
            "web-utils","beatsaverplusplus","song-details")

        @Synchronized fun <T> use(context: Context, block: QuestAgent.() -> T): T {
            context.requireDefaultGame()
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
