package com.example.campusnav.depth

import org.junit.Assert.*
import org.junit.Test

class B5TimedSequenceTest {
    private fun sequence() = B5TimedSequence(
        listOf("Maju sekitar 3 langkah.", "Setelah itu, Hadap kiri, lalu maju sekitar 4 langkah.", "Setelah itu, Putar balik, lalu maju sekitar 2 langkah."),
        listOf(3, 4, 2),
    )

    @Test fun durationIsStepsTimes550PlusTwoSecondsForTurns() {
        val s = sequence()
        assertEquals(1650L, s.durationOf(0))
        assertEquals(4 * 550L + 2000L, s.durationOf(1))
        assertEquals(2 * 550L + 2000L, s.durationOf(2))
        assertTrue(B5TimedSequence.isTurn("Hadap kanan, lalu maju"))
        assertFalse(B5TimedSequence.isTurn("Maju sekitar 3 langkah."))
    }

    @Test fun clockStartsOnlyAfterSpeechEndsAndAdvancesOnTime() {
        val s = sequence()
        assertNull(s.update(0, speechPlaying = true))
        assertNull(s.update(5000, speechPlaying = true))     // speaking: no time counted
        assertFalse(s.started)
        assertNull(s.update(6000, speechPlaying = false))    // clock starts at 6000
        assertNull(s.update(7649, speechPlaying = false))
        assertEquals(B5TimedSequence.Event.Next("Setelah itu, Hadap kiri, lalu maju sekitar 4 langkah."), s.update(7650, false))
        assertNull(s.update(7700, speechPlaying = true))     // next instruction is being spoken
        assertNull(s.update(12000, speechPlaying = false))
        assertEquals(4200L, s.remainingMs)
        assertEquals(B5TimedSequence.Event.Next("Setelah itu, Putar balik, lalu maju sekitar 2 langkah."), s.update(16200, false))
        assertNull(s.update(16200, false))
        assertEquals(B5TimedSequence.Event.Finished, s.update(19300, false))
        assertFalse(s.active)
        assertNull(s.update(30000, false))
    }

    @Test fun skipAndRestart() {
        val s = sequence()
        s.update(0, false)
        assertNull(s.update(1000, false))
        s.restartCurrent()
        assertNull(s.update(1100, false))
        assertNull(s.update(2700, false))                    // 1600 ms after restart < 1650
        assertNotNull(s.update(2750, false))
        assertEquals(B5TimedSequence.Event.Next("Setelah itu, Putar balik, lalu maju sekitar 2 langkah."), s.skip())
        assertEquals(B5TimedSequence.Event.Finished, s.skip())
        assertNull(s.skip())
    }
}
