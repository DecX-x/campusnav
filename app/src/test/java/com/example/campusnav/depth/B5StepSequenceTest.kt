package com.example.campusnav.depth

import org.junit.Assert.*
import org.junit.Test

class B5StepSequenceTest {
    private fun sequence() = B5StepSequence(listOf("kanan 3", "kiri 20", "kanan 3"), listOf(3, 20, 3), 100, 1, 0)

    @Test fun advancesOneLegAtATimeAndUsesNewBaseline() {
        val s = sequence()
        assertNull(s.update(102, 1, true, 1000, false))
        assertEquals(B5StepSequence.Event.Next("kiri 20"), s.update(103, 1, true, 1200, false))
        assertEquals(0L, s.progress)
        assertNull(s.update(122, 1, true, 2000, false))
        assertEquals(B5StepSequence.Event.Next("kanan 3"), s.update(123, 1, true, 2200, false))
        assertEquals(B5StepSequence.Event.Finished, s.update(126, 1, true, 3000, false))
        assertFalse(s.active)
    }

    @Test fun stallRequiresStrictlyOverHalfAndFiveSecondsAndConfirmation() {
        val s = sequence()
        s.update(103, 1, true, 100, false)
        s.update(113, 1, true, 200, false)
        assertNull(s.update(113, 1, true, 8000, false)) // exactly 10 of 20
        s.update(114, 1, true, 8100, false)
        assertNull(s.update(114, 1, true, 13099, false))
        assertEquals(B5StepSequence.Event.Ask(11, 20), s.update(114, 1, true, 13100, false))
        assertNull(s.update(114, 1, true, 18000, false))
        assertEquals(1, s.index)
        assertEquals(B5StepSequence.Event.Next("kanan 3"), s.confirm(114, 1, true, 18000))
        assertEquals(0L, s.progress)
    }

    @Test fun epochResetCounterRegressionAndPermissionLossInterrupt() {
        assertEquals(B5StepSequence.Event.Interrupted, sequence().update(100, 2, true, 100, false))
        assertEquals(B5StepSequence.Event.Interrupted, sequence().update(99, 1, true, 100, false))
        assertEquals(B5StepSequence.Event.Interrupted, sequence().update(100, 1, false, 100, false))
    }

    @Test fun neverSpeaksNextBeforeCurrentSpeechEnds() {
        val s = sequence()
        assertNull(s.update(103, 1, true, 100, true))
        assertEquals(B5StepSequence.Event.Next("kiri 20"), s.update(103, 1, true, 101, false))
    }

    @Test fun earlyConfirmationCannotBeIssuedBeforeStall() {
        val s = sequence()
        assertNull(s.confirm(100, 1, true, 5000))
        assertEquals(0, s.index)
    }
}
