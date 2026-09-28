package com.example.campusnav.vision

import com.example.campusnav.speech.TtsEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationAnnouncerTest {

    private class FakeTts : TtsEngine {
        val spoken = mutableListOf<String>()
        override fun init(onReady: (Boolean) -> Unit) = onReady(true)
        override fun speak(text: String, interrupt: Boolean) {
            spoken.add(text)
        }

        override fun isSpeaking(): Boolean = false
        override fun stop() = Unit
        override fun release() = Unit
    }

    @Test
    fun `announces stable location after enough consecutive frames`() {
        val tts = FakeTts()
        val announcer = LocationAnnouncer(tts, stabilityFrames = 2, cooldownMs = 0L)

        announcer.onPrediction(LocationPrediction("lobby", 0.9f), nowMs = 0L)
        assertEquals(0, tts.spoken.size)

        announcer.onPrediction(LocationPrediction("lobby", 0.9f), nowMs = 100L)
        assertEquals(1, tts.spoken.size)
        assertTrue(tts.spoken.first().contains("Lobby"))
        assertTrue(tts.spoken.first().startsWith("Anda sekarang berada di"))
    }

    @Test
    fun `does not announce unstable location`() {
        val tts = FakeTts()
        val announcer = LocationAnnouncer(tts, stabilityFrames = 3, cooldownMs = 0L)

        announcer.onPrediction(LocationPrediction("lobby", 0.9f), 0L)
        announcer.onPrediction(LocationPrediction("koridor", 0.9f), 100L)
        assertEquals(0, tts.spoken.size)
    }

    @Test
    fun `respects cooldown`() {
        val tts = FakeTts()
        val announcer = LocationAnnouncer(tts, stabilityFrames = 1, cooldownMs = 4_000L)

        announcer.onPrediction(LocationPrediction("lobby", 0.9f), 0L)
        announcer.onPrediction(LocationPrediction("lobby", 0.9f), 1_000L)
        assertEquals(1, tts.spoken.size)
    }

    @Test
    fun `low confidence is not announced`() {
        val tts = FakeTts()
        val announcer = LocationAnnouncer(tts, stabilityFrames = 2, cooldownMs = 0L, confidenceThreshold = 0.6f)

        announcer.onPrediction(LocationPrediction("lobby", 0.4f), 0L)
        announcer.onPrediction(LocationPrediction("lobby", 0.4f), 100L)
        assertEquals(0, tts.spoken.size)
    }

    @Test
    fun `null prediction resets stability`() {
        val tts = FakeTts()
        val announcer = LocationAnnouncer(tts, stabilityFrames = 2, cooldownMs = 0L)

        announcer.onPrediction(LocationPrediction("lobby", 0.9f), 0L)
        announcer.onPrediction(null, 100L)
        announcer.onPrediction(LocationPrediction("lobby", 0.9f), 200L)
        assertEquals(0, tts.spoken.size)
    }
}
