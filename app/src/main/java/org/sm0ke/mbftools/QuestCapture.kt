package org.sm0ke.mbftools

import android.content.Context
import android.media.MediaMetadataRetriever
import android.os.SystemClock
import java.io.File
import kotlinx.coroutines.delay

internal enum class QuestCapture(val folder: String, val instruction: String, val timeoutMs: Long) {
    SCREENSHOT("Screenshots",
        "Look at what you want to capture. Hold the Meta button and click the right trigger. Your screenshot will appear here.", 180_000),
    VIDEO("VideoShots",
        "Look at what you want to record. Hold the Meta button and long-press the right trigger. Repeat to stop. Your video will appear here.", 900_000);

    val directory get() = "/sdcard/Oculus/$folder"
    fun mime(name: String): String? {
        if (!safeName.matches(name)) return null
        return when (name.substringAfterLast('.').lowercase()) {
            "mp4" -> if (this == VIDEO) "video/mp4" else null
            "jpg", "jpeg" -> if (this == SCREENSHOT) "image/jpeg" else null
            "png" -> if (this == SCREENSHOT) "image/png" else null
            else -> null
        }
    }

    fun parse(output: String) = output.lineSequence().mapNotNull { line ->
        val fields = line.split('|', limit = 4)
        if (fields.size != 4 || fields[0].toLongOrNull() == null) return@mapNotNull null
        val name = fields[3]
        CaptureEntry(name, fields[1].toLongOrNull() ?: return@mapNotNull null,
            fields[2].toLongOrNull() ?: return@mapNotNull null, mime(name) ?: return@mapNotNull null)
    }.toList()

    companion object {
        const val LIMIT = 500L * 1024 * 1024
        private val safeName = Regex("[a-zA-Z0-9_][a-zA-Z0-9._-]{0,240}")
    }
}

internal data class CaptureEntry(val name: String, val size: Long, val modified: Long, val mime: String)

internal class CaptureWatch(private val kind: QuestCapture, initial: List<CaptureEntry>) {
    private val excluded = initial.map { it.name }.toSet()
    private var last: CaptureEntry? = null
    private var unchangedSince = 0L

    fun poll(entries: List<CaptureEntry>, now: Long): CaptureEntry? {
        val fresh = entries.filterNot { it.name in excluded }
        check(fresh.size <= 1) { "Several captures were saved. Choose the one you want with Attach." }
        val entry = fresh.singleOrNull()
        if (entry != last) {
            last = entry
            unchangedSince = now
            return null
        }
        if (entry == null || entry.size <= 0L) return null
        check(entry.size <= QuestCapture.LIMIT) { "This file exceeds 500 MB. Choose a shorter clip." }
        val settle = if (kind == QuestCapture.VIDEO) 3000L else 600L
        return entry.takeIf { now - unchangedSince >= settle }
    }
}

internal class CaptureReader(private val context: Context, private val kind: QuestCapture) {
    private val device = context.headset()
    private fun entries(): List<CaptureEntry> {
        val command = "if [ -d ${kind.directory} ]; then cd ${kind.directory} && " +
            "find . -maxdepth 1 -type f -exec stat -c '%i|%s|%Y|%n' {} +; fi"
        return kind.parse(context.command(device, command, 12000).replace("|./", "|"))
    }

    private val watch = CaptureWatch(kind, entries())

    suspend fun await(target: File): CaptureEntry {
        val start = SystemClock.elapsedRealtime()
        while (SystemClock.elapsedRealtime() - start < kind.timeoutMs) {
            delay(if (kind == QuestCapture.VIDEO) 1600 else 950)
            val entry = watch.poll(entries(), SystemClock.elapsedRealtime()) ?: continue
            val source = "${kind.directory}/${entry.name}"
            val result = AdbManager.pull(context, device, source, target)
            check(result.exitCode == 0) { "Could not copy the capture. Choose it with Attach." }
            if (target.length() != entry.size || entry !in entries()) continue
            if (kind == QuestCapture.VIDEO) {
                val metadata = MediaMetadataRetriever()
                val complete = try {
                    metadata.setDataSource(target.absolutePath)
                    metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { it > 0 } == true
                } catch (_: RuntimeException) {
                    false
                } finally {
                    metadata.release()
                }
                check(complete) { "No finished video found. Stop recording and choose the video with Attach." }
            }
            return entry
        }
        error("No new capture found. Try again or use Attach.")
    }
}
