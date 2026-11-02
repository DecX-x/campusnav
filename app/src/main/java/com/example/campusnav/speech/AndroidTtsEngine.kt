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
    private var utteranceSerial = 0L
    private val pendingUtterances = mutableSetOf<String>()
    var onPlaybackChanged: ((Boolean) -> Unit)? = null
    var onSpeechError: ((String) -> Unit)? = null
    /** Diagnostic callbacks carry only an opaque id and lifecycle, never spoken text. */
    var onUtteranceEvent: ((String, String) -> Unit)? = null

    private fun playbackChanged() = onPlaybackChanged?.invoke(pendingUtterances.isNotEmpty())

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
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) { mainHandler.post {
                    if (utteranceId != null) onUtteranceEvent?.invoke(utteranceId, "started")
                } }
                override fun onDone(utteranceId: String?) = finish(utteranceId, "done")
                @Deprecated("Deprecated in Android")
                override fun onError(utteranceId: String?) = finish(utteranceId, "error")
                override fun onError(utteranceId: String?, errorCode: Int) = finish(utteranceId, "error")
                override fun onStop(utteranceId: String?, interrupted: Boolean) = finish(utteranceId, "stopped")
                private fun finish(id: String?, event: String) { mainHandler.post {
                    if (id != null) {
                        onUtteranceEvent?.invoke(id, event)
                        if (pendingUtterances.remove(id)) {
                            if (event == "error") onSpeechError?.invoke("Pemutaran Text-to-Speech gagal. Periksa mesin dan bahasa suara.")
                            if (pendingUtterances.isEmpty()) abandonFocus()
                            playbackChanged()
                        }
                    }
                } }
            })
            engine.language = Locale.forLanguageTag("id-ID")

            val voice = engine.voices
                .firstOrNull { it.locale.language == "id" }
            if (voice != null) {
                engine.voice = voice
            }

            engine.setSpeechRate(0.85f)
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
        val engine = tts
        if (engine == null || !ready) {
            onSpeechError?.invoke("Text-to-Speech belum siap. Instruksi tidak dibacakan.")
            return
        }

        if (!requestFocus()) {
            onSpeechError?.invoke("Fokus audio ditolak. Instruksi tidak dibacakan.")
            return
        }

        val queueMode = if (interrupt) {
            TextToSpeech.QUEUE_FLUSH
        } else {
            TextToSpeech.QUEUE_ADD
        }

        if (interrupt) pendingUtterances.clear()
        val id = "campusnav-${++utteranceSerial}"
        pendingUtterances.add(id)
        playbackChanged()
        if (engine.speak(text, queueMode, null, id) != TextToSpeech.SUCCESS) {
            pendingUtterances.remove(id)
            onSpeechError?.invoke("Text-to-Speech menolak instruksi.")
            if (pendingUtterances.isEmpty()) abandonFocus()
            playbackChanged()
        }
    }

    override fun speakPaced(text: String, interrupt: Boolean) {
        val segments = SpeechPacer.segments(text)
        if (segments.isEmpty()) return
        val engine = tts
        if (engine == null || !ready) {
            onSpeechError?.invoke("Text-to-Speech belum siap. Instruksi tidak dibacakan.")
            return
        }
        if (!requestFocus()) {
            onSpeechError?.invoke("Fokus audio ditolak. Instruksi tidak dibacakan.")
            return
        }
        data class Part(val id: String, val text: String?, val silenceMs: Long)
        val parts = segments.flatMap { segment ->
            buildList {
                add(Part("campusnav-${++utteranceSerial}", segment.text, 0))
                if (segment.pauseAfterMs > 0) add(Part("campusnav-${++utteranceSerial}", null, segment.pauseAfterMs))
            }
        }
        // Register the entire sequence first, so ASR stays paused through silence.
        if (interrupt) pendingUtterances.clear()
        pendingUtterances.addAll(parts.map { it.id })
        playbackChanged()
        for ((index, part) in parts.withIndex()) {
            val queueMode = if (interrupt && index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val result = if (part.text != null) engine.speak(part.text, queueMode, null, part.id)
                else engine.playSilentUtterance(part.silenceMs, queueMode, part.id)
            if (result != TextToSpeech.SUCCESS) {
                engine.stop()
                pendingUtterances.clear()
                onSpeechError?.invoke("Text-to-Speech menolak instruksi.")
                abandonFocus()
                playbackChanged()
                return
            }
        }
    }

    override fun isSpeaking(): Boolean = pendingUtterances.isNotEmpty() || tts?.isSpeaking == true

    override fun stop() {
        tts?.stop()
        pendingUtterances.clear()
        playbackChanged()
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { manager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            manager.abandonAudioFocus(focusListener)
        }
        focusGranted = false
    }
}
