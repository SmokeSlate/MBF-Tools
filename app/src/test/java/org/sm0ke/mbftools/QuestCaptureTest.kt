package org.sm0ke.mbftools

import kotlin.test.*

class QuestCaptureTest {
    private val photo = QuestCapture.SCREENSHOT
    private val video = QuestCapture.VIDEO
    private val old = "5817583|239668|1750291443|com.oculus.vrshell-20250618-200402.jpg"
    private val shot = "5817584|1000|1750291500|com.beatgames.beatsaber-20261211-235811.jpg"
    private val clip = "5996560|93101899|1749343979|com.oculus.metacam-20250607-205110-0.mp4"

    @Test fun ignoresUnrelatedFilesAndUntrustedPaths() {
        val data = listOf(old, clip, "1|2|3|../old.jpg", "1|2|3|.pending-abc.jpg",
            "1|2|3|bad;name.png", "1|2|3|a.jpg.tmp", "x|2|3|broken.png").joinToString("\n")
        assertEquals("image/jpeg", photo.parse(data).single().mime)
        assertEquals("video/mp4", video.parse(data).single().mime)
        assertEquals("image/png", photo.mime("com.oculus.vrshell-20261211-225000.PNG"))
    }

    @Test fun waitsForTheNextCaptureAndDoesNotAttachExistingPhotos() {
        val watch = CaptureWatch(photo, photo.parse(old))
        assertNull(watch.poll(photo.parse(old.replace("239668","300000")), 0))
        val list = photo.parse("$old\n$shot")
        assertNull(watch.poll(list, 1000))
        assertEquals(list.last(),watch.poll(list,2000))
    }

    @Test fun waitsForVideoToStopGrowing() {
        val watch = CaptureWatch(video, emptyList())
        assertNull(watch.poll(video.parse(clip),0))
        val updated = video.parse(clip.replace("93101899","98000000"))
        assertNull(watch.poll(updated,4000))
        assertNull(watch.poll(updated,6500))
        assertEquals(updated.single(),watch.poll(updated,7200))
    }

    @Test fun multipleNewShotsRequireManualSelection() {
        val watch = CaptureWatch(photo,emptyList())
        assertFailsWith<IllegalStateException> { watch.poll(photo.parse("$old\n$shot"), 1000) }
    }

    @Test fun rejectsOversizeAndSkipsEmptyCaptures() {
        val watch = CaptureWatch(video,emptyList())
        val empty = video.parse(clip.replace("93101899","0"))
        val huge = video.parse(clip.replace("93101899","524288001"))
        assertNull(watch.poll(empty,0))
        assertNull(watch.poll(empty,4000))
        assertNull(watch.poll(huge,5000))
        assertFailsWith<IllegalStateException> { watch.poll(huge,9000) }
    }

    @Test fun draftsOnlyAcceptValidatedInputs() {
        assertFailsWith<IllegalArgumentException> { ChatLinks.diagnosticDraft("not-a-code") }
        assertFailsWith<IllegalArgumentException> { ChatLinks.attachCapture("untrusted", "video/mp4") }
        val nonce = java.util.UUID.randomUUID().toString()
        assertFailsWith<IllegalStateException> { ChatLinks.attachCapture(nonce, "text/html") }
        assertTrue(ChatLinks.attachCapture(nonce, "video/mp4").contains(ChatLinks.CAPTURE_URL + nonce))
        assertTrue(ChatLinks.diagnosticDraft("abc12").contains("https://logs.mbf.tools/abc12"))
    }
}
