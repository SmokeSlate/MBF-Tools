package org.sm0ke.mbftools

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SupportSessionGateTest {
    @Test fun createResponseAfterActivityPausesIsRejected() {
        val gate = SupportSessionGate()
        gate.enter()
        val pendingCreation = gate.ticket()
        // The activity pauses while create is in flight and no session is running yet.
        gate.leave()
        assertFalse(gate.accepts(pendingCreation))
    }

    @Test fun creationCompletingAfterStopCannotActivate() {
        val gate = SupportSessionGate()
        gate.enter()
        val pendingCreation = gate.ticket()
        gate.leave()
        gate.enter()
        assertFalse(gate.accepts(pendingCreation))
    }

    @Test fun pendingPollCannotActAfterStop() {
        val gate = SupportSessionGate()
        gate.enter()
        val pendingPoll = gate.ticket()
        assertTrue(gate.accepts(pendingPoll))
        gate.invalidate()
        assertFalse(gate.accepts(pendingPoll))
    }
}
