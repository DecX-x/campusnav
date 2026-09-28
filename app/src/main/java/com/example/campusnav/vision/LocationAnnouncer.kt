package com.example.campusnav.vision

import com.example.campusnav.speech.TtsEngine
import com.example.campusnav.navigation.NavigationSpeechTemplates

class LocationAnnouncer(
    private val tts: TtsEngine,
    private val stabilityFrames: Int = 2,
    private val cooldownMs: Long = 4_000L,
    private val confidenceThreshold: Float = 0.6f
) {
    private var lastLabel: String? = null
    private var consecutiveCount = 0
    private var lastAnnounceMs: Long? = null

    fun onPrediction(prediction: LocationPrediction?, nowMs: Long) {
        val currentLabel = prediction?.label ?: run {
            consecutiveCount = 0
            lastLabel = null
            return
        }

        if (currentLabel == lastLabel) {
            consecutiveCount++
        } else {
            lastLabel = currentLabel
            consecutiveCount = 1
        }

        if (consecutiveCount < stabilityFrames) return
        if (prediction.confidence < confidenceThreshold) return

        val last = lastAnnounceMs
        if (last != null && nowMs - last < cooldownMs) return

        lastAnnounceMs = nowMs
        tts.speak(NavigationSpeechTemplates.spokenLocation(currentLabel), interrupt = false)
    }

    fun reset() {
        lastLabel = null
        consecutiveCount = 0
        lastAnnounceMs = null
    }
}
