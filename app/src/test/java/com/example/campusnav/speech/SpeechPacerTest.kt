package com.example.campusnav.speech

import org.junit.Assert.*
import org.junit.Test

class SpeechPacerTest {
    @Test fun addsPausesWithoutChangingDisplayedText() {
        val text = "SIMULASI: Putar balik, lalu maju sekitar 1 langkah. Setelah itu, Hadap kiri, lalu maju sekitar 28 langkah."
        val result = SpeechPacer.segments(text)
        assertEquals(listOf("SIMULASI: Putar balik", "lalu maju sekitar 1 langkah.",
            "Setelah itu, Hadap kiri", "lalu maju sekitar 28 langkah."), result.map { it.text })
        assertEquals(listOf(750L, 1300L, 750L, 0L), result.map { it.pauseAfterMs })
        assertFalse(text.contains("..."))
    }

    @Test fun decimalsAndEmptyTextDoNotCreateExtraSpeech() {
        assertEquals(listOf(SpeechSegment("Jarak 1.5 meter.", 0)), SpeechPacer.segments("Jarak 1.5 meter."))
        assertTrue(SpeechPacer.segments("  ").isEmpty())
    }
}
