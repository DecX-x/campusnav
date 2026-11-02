package com.example.campusnav.speech

interface TtsEngine {
    fun init(onReady: (Boolean) -> Unit)
    fun speak(text: String, interrupt: Boolean = true)
    /** Speak the same displayed text with pauses between instructions. */
    fun speakPaced(text: String, interrupt: Boolean = true) = speak(text, interrupt)
    fun isSpeaking(): Boolean
    fun stop()
    fun release()
}
