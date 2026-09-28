package com.example.campusnav.speech

interface TtsEngine {
    fun init(onReady: (Boolean) -> Unit)
    fun speak(text: String, interrupt: Boolean = true)
    fun isSpeaking(): Boolean
    fun stop()
    fun release()
}
