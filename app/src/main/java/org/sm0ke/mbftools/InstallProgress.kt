package org.sm0ke.mbftools

import kotlin.math.roundToInt

internal enum class InstallPhase(val label: String) {
    CHECK("Check Beat Saber"),
    BACKUP("Back up shared saves"),
    PATCH("Install 1.40.8 and core mods"),
    MODS("Enable recommended mods"),
    VERIFY("Verify installation")
}

internal data class InstallUpdate(
    val phase: InstallPhase,
    val message: String,
    val percent: Int,
    val filePercent: Int? = null,
    val expectedSeconds: Int? = null,
    val modsOnly: Boolean = false
) {
    fun secondsLeft(elapsed: Int, lastUpdate: Int): Int? {
        if (percent == 100) return 0
        val estimate = expectedSeconds ?: return null
        val nominal = estimate * percent / 100.0
        // A slow download should adjust the estimate without extrapolating startup time.
        val pace = ((lastUpdate + 60) / (nominal + 60)).coerceIn(0.5, 4.0)
        val remaining = (estimate - nominal) * pace - (elapsed - lastUpdate)
        return remaining.roundToInt().takeIf { it > 0 }
    }
}

/** Convert individual agent file transfers and patch sets to monotonic setup milestones. */
internal class InstallProgress(private val emit: (InstallUpdate) -> Unit) {
    private var current = InstallUpdate(InstallPhase.CHECK, "Preparing the setup agent", 0)
    private var downgrading = false
    private var diffIndex = 0
    private var diffCount = 1
    private var transferEnd = 0
    private var transferStart = 0
    private var repairOnly = false

    fun route(route: SetupRoute, repair: Boolean) {
        // Initial estimates for the streaming agent. Download progress adjusts the pace.
        val seconds = when (route) {
            SetupRoute.DOWNGRADE -> 250
            SetupRoute.PATCH -> 120
            SetupRoute.MODS -> if (repair) 75 else 45
            else -> return
        }
        downgrading = route == SetupRoute.DOWNGRADE
        repairOnly = route == SetupRoute.MODS && repair
        current = current.copy(expectedSeconds = seconds, modsOnly = route == SetupRoute.MODS)
    }

    fun stage(phase: InstallPhase, percent: Int, message: String) {
        transferEnd = 0
        val base = if (repairOnly) 44 else 15
        val overall = if (current.modsOnly && percent >= 77) base + (percent - 77) * (100 - base) / 23 else percent
        current = current.copy(phase = phase, percent = overall.coerceIn(current.percent, 100),
            message = message, filePercent = null)
        emit(current)
    }

    fun agent(message: String) {
        if (message.startsWith("Progress: ")) {
            val value = message.removePrefix("Progress: ").removeSuffix("%").toDoubleOrNull() ?: return
            if (value !in 0.0..100.0 || transferEnd == 0) return
            val file = value.toInt()
            if (file == current.filePercent) return
            val overall = transferStart + (transferEnd - transferStart) * file / 100
            current = current.copy(percent = maxOf(current.percent, overall), filePercent = file)
            emit(current)
            return
        }
        // Signing now runs alongside OBB processing. Keep reporting the active download.
        if (downgrading && (message == "Patching APK" || message == "Signing")) return
        val label = setupProgress(message) ?: return
        fun point(fraction: Int) = 10 + (diffIndex * 100 + fraction) * 48 / (diffCount * 100)
        var end = 0
        val percent = when {
            message.startsWith("Applying diffs set ") -> {
                val (index, count) = diffSet.find(message)?.destructured ?: return
                diffCount = count.toInt().coerceAtLeast(1)
                diffIndex = (index.toInt() - 1).coerceIn(0, diffCount - 1)
                current = current.copy(expectedSeconds = 70 + 90 * diffCount)
                point(0)
            }
            message.startsWith("Downloading unstripped") -> 6.also { end = 9 }
            message.startsWith("Downloading diff for OBB") -> point(0).also { end = point(95) }
            message == "Patching APK" -> 58
            message == "Signing" -> 62
            message.startsWith("Reinstalling modded app") -> 65
            message.startsWith("Restoring OBB files") -> 69
            message.startsWith("Preparing core mods") -> if (current.modsOnly) 14 else 73
            message.startsWith("Downloading ") -> 0.also { end = current.percent }
            else -> 0
        }
        stage(current.phase, percent, label)
        transferStart = current.percent
        transferEnd = maxOf(transferStart, end).takeIf { end > 0 } ?: 0
    }

    private val diffSet = Regex("""Applying diffs set (\d{1,3})/(\d{1,3})\b""")
}
