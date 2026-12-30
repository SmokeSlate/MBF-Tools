package org.sm0ke.mbftools

import org.junit.Test
import org.junit.Assert.*

class InstallProgressTest {
    @Test fun fileProgressRestartsButOverallProgressDoesNot() {
        val updates = mutableListOf<InstallUpdate>()
        val progress = InstallProgress { updates.add(it) }
        progress.route(SetupRoute.DOWNGRADE,false)
        progress.stage(InstallPhase.PATCH,6,"Preparing")
        progress.agent("Signing")
        assertEquals(6, updates.last().percent)
        for (i in 1..2) {
            progress.agent("Applying diffs set $i/2 (from --> to)")
            progress.agent("Downloading diff for OBB main.123")
            progress.agent("Progress: 95.38%")
            val previous = updates.last()
            assertEquals(95,previous.filePercent)
            progress.agent("Downloading diff for OBB main.456")
            progress.agent("Patching APK")
            progress.agent("Signing")
            progress.agent("Progress: 2.01%")
            assertEquals(2,updates.last().filePercent)
            assertTrue(updates.last().percent >= previous.percent)
            progress.agent("Applying APK patch")
        }
        progress.agent("Reinstalling modded app")
        progress.agent("Preparing core mods")
        progress.stage(InstallPhase.MODS,89,"Enabling")
        progress.agent("Downloading songcore v1.1.24")
        progress.agent("Progress: 100.00%")
        progress.agent("Progress: NaN%")
        progress.agent("Downloading /sdcard/private")
        progress.stage(InstallPhase.VERIFY,97,"Verifying")
        assertTrue(updates.zipWithNext().all { (a,b) -> a.percent <= b.percent })
        assertTrue(updates.none { it.percent == 100 || it.message.contains("/sdcard") })
        progress.stage(InstallPhase.VERIFY,100,"Verified")
        assertEquals(0,updates.last().secondsLeft(431,431))
    }
    @Test fun estimateRespondsToElapsedTimeAndSkipsUnneededStages() {
        val updates = mutableListOf<InstallUpdate>()
        val progress = InstallProgress { updates.add(it) }
        progress.route(SetupRoute.MODS,false)
        progress.stage(InstallPhase.PATCH,77,"Verifying existing game")
        val start = updates.last()
        assertTrue(start.modsOnly)
        assertEquals(15,start.percent)
        assertEquals(start.secondsLeft(4,4)!! - 4,start.secondsLeft(8,4))
        assertNull(start.secondsLeft(300,4))
        progress.stage(InstallPhase.MODS,89,"Enabling")
        progress.agent("Downloading songcore v1.1.24")
        progress.agent("Progress: 100%")
        assertTrue(updates.last().percent in 16..96)
    }
}
