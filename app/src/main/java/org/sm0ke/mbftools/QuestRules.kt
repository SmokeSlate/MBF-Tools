package org.sm0ke.mbftools

internal const val GAME = "com.beatgames.beatsaber"
internal const val TARGET = GuidedMbfAutomation.TARGET_VERSION_TAG
internal const val PACK_ID = "MBF_Tools_RecMod_1.40.8_7379"
internal const val PACK_VERSION = "1.0.9"
internal val targetPack get() = requireNotNull(RecommendedModPacks.forVersion(TARGET))

internal enum class SetupRoute { PATCH, DOWNGRADE, MODS, CHANNEL, MANUAL }

internal fun setupRoute(version: String, loader: String?, targets: Set<String>, target: String = TARGET): SetupRoute = when {
    loader != null && (version != target || loader != "Scotland2") -> SetupRoute.MANUAL
    loader != null -> SetupRoute.MODS
    version == target -> SetupRoute.PATCH
    target in targets -> SetupRoute.DOWNGRADE
    else -> SetupRoute.CHANNEL
}

internal fun missingRecommendations(enabled: Set<String>): List<String> =
    (targetPack.mods.map { it.id } + PACK_ID).filterNot { it in enabled }

// Keep just the latest Beat Saber signal and stack frames, excluding other apps and registers.
internal fun gameCrashFrames(log: String): String {
    var reporter: String? = null
    val frames = mutableListOf<String>()
    val android = Regex("""\s(\d+)\s+\d+\s+F\s+DEBUG\s*:\s*(.*)$""")
    for (line in log.lineSequence()) {
        val (pid, message) = android.find(line)?.destructured ?: continue
        if (message.startsWith("Cmdline:")) {
            reporter = if (message.trim() == "Cmdline: $GAME") pid else null
            if (reporter != null) frames.clear()
        } else if (pid == reporter && frames.size < 18 &&
            (message.startsWith("signal ") || message.startsWith("#"))) {
            frames.add(message.take(500))
        }
    }
    return frames.joinToString("\n")
}

// Frame #01 offsets in the affected 1.40.8 releases. Other crashes need separate diagnosis.
private val literalFixFrames = mapOf(
    "chroma" to "333f44", "noodleextensions" to "2a5610", "replay" to "39a22c",
    "custommodels" to "31e638", "playlistcore" to "3481c8"
)

internal data class HeadsetCheck(
    val model: String, val version: String, val developer: Boolean,
    val wireless: Boolean, val connected: Boolean, val installed: Boolean,
    val online: Boolean, val gameLog: String, val appLog: String,
    val recentTrackingWarning: Boolean = false
) {
    fun findings(): List<String> = buildList {
        if (recentTrackingWarning) add("Quest recently reported limited tracking. If Beat Saber will not open, turn on room lights, uncover the cameras and enable headset tracking before retrying.")
        if (!developer) add("Enable Developer Mode, then restart the headset.")
        if (!wireless) add("Turn on Wireless Debugging in Developer Options.")
        if (wireless && !connected) add("Reconnect with the current debugging port. Pairing uses a separate port.")
        if (!online) add("Connect to Wi-Fi before downloading mods or sharing logs.")
        if (!installed && connected) add("Beat Saber was not found. Restore it from your library before setup.")
        if (installed && version.isNotBlank() && version != TARGET)
            add("One-click setup targets $TARGET. Check the installed version before adding mods.")
        if (gameLog.contains("SIGSEGV", true) || gameLog.contains("signal 11", true)) {
            val matches = literalFixFrames.keys.filter {
                Regex("""(?im)^.*#\d+.*lib$it\.so\b""").containsMatchIn(gameLog)
            }
            val customTypes = Regex("""(?im)^.*#00\s+pc\s+\w+.*libcustom-types\.so\b""").containsMatchIn(gameLog)
            if (customTypes) {
                add("The crash trace starts in Custom Types. Keep this core mod enabled. If Menu crashed after a song, try core mods only. Repeat the same song, then re-enable optional mods in small groups.")
            } else if (matches.isEmpty()) add("Native crash recorded. Start with core mods only and check the first crash frame.")
            for (id in matches) {
                val startupOffset = literalFixFrames.getValue(id)
                val knownCrash = version == TARGET && Regex(
                    """(?im)#01\s+pc\s+0*$startupOffset\s+.*lib$id\.so\b"""
                ).containsMatchIn(gameLog)
                add(when {
                    knownCrash -> "The $id crash matches a known startup issue. Keep core mods enabled. " +
                        "Check that Literal Fix 0.1.1 is enabled or run Mod Beat Saber in Advanced to update it."
                    id == "playlistcore" -> "PlaylistCore appears in a crash. Keep this core mod enabled and turn off optional playlist mods."
                    else -> "$id appears in a crash. Disable it and dependent mods, then restart Beat Saber."
                })
            }
        }
        if (gameLog.contains("UnauthorizedAccessException", true) &&
            Regex("""(PlayerData|AvatarData|ControllerProfiles)\.dat""", RegexOption.IGNORE_CASE).containsMatchIn(gameLog)) {
            add("Beat Saber could not access a save or profile. Keep your backup. Ask support to check file ownership before reinstalling.")
        }
        if (gameLog.contains("cannot locate symbol", true))
            add("A mod could not load a required library. Check the game version and repair core mods.")
        if (gameLog.contains("resource installation", true))
            add("Check free storage. If you restored a backup, keep saves separate from generated Unity cache files.")
        if (appLog.contains("Creating extracted file", true))
            add("Song import failed. Back up the map and check the audio path in Info.dat before retrying.")
        if (appLog.contains("INSUFFICIENT_STORAGE", true) || appLog.contains("No space left", true))
            add("Free up space for the original game, temporary files and replacement package.")
    }
}

internal fun setupProgress(message: String): String? = when {
    message.startsWith("Downloading unstripped") -> "Downloading the game engine"
    message == "Copying APK to temporary location" -> "Staging the game files"
    message == "Reusing verified game data" -> "Using verified game data from this headset"
    message == "Saving OBB files" -> "Saving game data"
    message == "Patching APK" -> "Patching the game"
    message == "Signing" -> "Signing the modified app"
    message == "Granting external storage permission" -> "Granting storage access"
    message.startsWith("Installing modloader to ") -> "Installing the mod loader"
    message.startsWith("Applying diffs set ") -> "Downgrading Beat Saber · Step " +
        message.removePrefix("Applying diffs set ").substringBefore(' ')
    message.startsWith("Downloading diff for OBB") -> "Downloading and applying game data"
    message.startsWith("Downloading diff for APK") -> "Downloading the app update"
    message.startsWith("Applying patch") -> "Applying the update. This can take several minutes."
    message.startsWith("Preparing the original APK") -> "Preparing recovery files"
    message.startsWith("Reinstalling modded app") -> "Installing the modded game"
    message.startsWith("Restoring OBB files") -> "Restoring game data"
    message.startsWith("Preparing core mods") -> "Installing core mods"
    message.matches(Regex("""Downloading [\w.+-]+ v[\w.+-]+""")) -> message
    else -> null
}

internal class MissingDiff(target: String = TARGET) : Exception("No downgrade files lead to $target. Back up your saves. In your Quest library, open Beat Saber settings and choose Release channels. If an older supported build is offered, install it and try again. Otherwise wait for new downgrade files.")
