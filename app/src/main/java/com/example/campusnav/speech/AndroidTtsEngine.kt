package com.example.campusnav.speech

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

class AndroidTtsEngine(
    private val context: Context,
    private val onReady: (Boolean) -> Unit = {}
) : TtsEngine, TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var ready = false

    private val audioManager: AudioManager?
        get() = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val speechAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private var focusRequest: AudioFocusRequest? = null
    private var focusGranted = false

    private val focusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                focusGranted = false
            }

            AudioManager.AUDIOFOCUS_GAIN -> focusGranted = true
        }
    }

    override fun init(onReady: (Boolean) -> Unit) {
        if (ready) {
            onReady(true)
            return
        }

        tts = TextToSpeech(context.applicationContext, this)
        mainHandler.postDelayed({ onReady(ready) }, 1_500L)
    }

    override fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        if (ready) {
            val engine = tts ?: return
            engine.language = Locale.forLanguageTag("id-ID")

            val voice = engine.voices
                .firstOrNull { it.locale.language == "id" }
            if (voice != null) {
                engine.voice = voice
            }

            engine.setSpeechRate(0.95f)
            engine.setPitch(1.0f)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                engine.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
            }
        }
        onReady(ready)
    }

    override fun speak(text: String, interrupt: Boolean) {
        val engine = tts ?: return
        if (!ready) return

        if (!requestFocus()) return

        val queueMode = if (interrupt) {
            TextToSpeech.QUEUE_FLUSH
        } else {
            TextToSpeech.QUEUE_ADD
        }

        engine.speak(text, queueMode, null, "campusnav-tts")
    }

    override fun isSpeaking(): Boolean = tts?.isSpeaking ?: false

    override fun stop() {
        tts?.stop()
        abandonFocus()
    }

    override fun release() {
        stop()
        tts?.shutdown()
        tts = null
        ready = false
    }

    private fun requestFocus(): Boolean {
        val manager = audioManager ?: return true

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (focusRequest == null) {
                focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(speechAttributes)
                    .setOnAudioFocusChangeListener(focusListener, mainHandler)
                    .build()
            }
            val result = manager.requestAudioFocus(focusRequest!!)
            focusGranted = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            focusGranted
        } else {
            @Suppress("DEPRECATION")
            val result = manager.requestAudioFocus(
                focusListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            )
            focusGranted = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            focusGranted
        }
    }

    private fun abandonFocus() {
        val manager = audioManager ?: return
        if (!focusGranted) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { manager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            manager.abandonAudioFocus(focusListener)
        }
        focusGranted = false
    }
}
