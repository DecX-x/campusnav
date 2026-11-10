package com.example.campusnav.sensors

import org.junit.Assert.*
import org.junit.Test

class DestinationStepSessionTest {
    @Test fun countsOnlyAfterBaselineAndRejectsCounterReset() {
        val session = DestinationStepSession()
        session.start(LiveEnvironmentSnapshot(steps = 20, stepsReady = true, stepEpoch = 1))
        assertEquals(0L, session.steps)
        session.observe(LiveEnvironmentSnapshot(steps = 23, stepsReady = true, stepEpoch = 1))
        assertEquals(3L, session.steps)
        session.observe(LiveEnvironmentSnapshot(steps = 1, stepsReady = true, stepEpoch = 2))
        assertNull(session.steps); assertTrue(session.interrupted)
    }

    @Test fun waitsForSensorAndRestartsForNewDestination() {
        val session = DestinationStepSession()
        session.start(LiveEnvironmentSnapshot())
        assertNull(session.steps)
        session.observe(LiveEnvironmentSnapshot(steps = 14, stepsReady = true, stepEpoch = 4))
        assertEquals(0L, session.steps)
        session.observe(LiveEnvironmentSnapshot(steps = 20, stepsReady = true, stepEpoch = 4))
        assertEquals(6L, session.steps)
        session.start(LiveEnvironmentSnapshot(steps = 20, stepsReady = true, stepEpoch = 4))
        assertEquals(0L, session.steps)
    }
    @Test fun decreasingCounterOrLostSensorDoesNotLookLikeValidProgress() {
        val session = DestinationStepSession()
        session.start(LiveEnvironmentSnapshot(steps = 10, stepsReady = true, stepEpoch = 1))
        session.observe(LiveEnvironmentSnapshot(steps = 20, stepsReady = true, stepEpoch = 1))
        session.observe(LiveEnvironmentSnapshot(steps = 15, stepsReady = true, stepEpoch = 1))
        assertNull(session.steps); assertTrue(session.interrupted)
        session.start(LiveEnvironmentSnapshot(steps = 10, stepsReady = true, stepEpoch = 1))
        session.observe(LiveEnvironmentSnapshot())
        assertNull(session.steps); assertTrue(session.interrupted)
    }
}
