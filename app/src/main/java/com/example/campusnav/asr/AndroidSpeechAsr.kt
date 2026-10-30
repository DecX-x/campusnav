package com.example.campusnav.asr

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat

/** Uses the installed Android recognizer; prefers on-device recognition when available. */
class AndroidSpeechAsr(
    private val context: Context,
    private val onPartial: (String) -> Unit,
    private val onFinal: (String) -> Unit,
    private val onVolume: (Float) -> Unit,
    private val onError: (Throwable) -> Unit,
    private val onSpeechStart: (() -> Unit)? = null,
) : OfflineAsrEngine {
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var active = false
    private var listening = false
    private var retries = 0
    private var onDevice = false
    private var speechPlayback = false

    /** Half duplex: never restart recognition while the app is speaking. */
    fun setSpeechPlayback(playing: Boolean) = onMain {
        speechPlayback = playing
        if (playing) {
            handler.removeCallbacksAndMessages(null)
            if (listening) { listening = false; recognizer?.cancel() }
        } else if (active) scheduleRestart(350L)
    }

    // The Android platform, rather than this app, supplies the language model.
    private val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "id-ID")
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
    }

    override fun init() {
        onMain {
            if (recognizer != null) return@onMain
            try {
                val candidate = when {
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        SpeechRecognizer.isOnDeviceRecognitionAvailable(context) -> {
                        onDevice = true
                        SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                    }
                    SpeechRecognizer.isRecognitionAvailable(context) ->
                        SpeechRecognizer.createSpeechRecognizer(context)
                    else -> throw IllegalStateException("Layanan pengenal suara Android tidak tersedia.")
                }
                candidate.setRecognitionListener(listener)
                recognizer = candidate
            } catch (e: Exception) {
                active = false
                onError(e)
            }
        }
    }

    override fun start() {
        onMain {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                onError(SecurityException("Izin mikrofon belum diberikan."))
                return@onMain
            }
            active = true
            retries = 0
            if (recognizer == null) init()
            listen()
        }
    }

    private fun listen() {
        if (!active || listening || speechPlayback) return
        val service = recognizer ?: return
        try {
            listening = true
            service.startListening(request)
        } catch (e: Exception) {
            listening = false
            active = false
            onError(e)
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() { onSpeechStart?.invoke() }
        override fun onRmsChanged(rmsdB: Float) {
            onVolume(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
        }
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
        override fun onPartialResults(partialResults: Bundle?) {
            partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()?.takeIf { it.isNotBlank() }?.let(onPartial)
        }
        override fun onResults(results: Bundle?) {
            listening = false
            if (!active || speechPlayback) return
            retries = 0
            results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()?.takeIf { it.isNotBlank() }?.let(onFinal)
            scheduleRestart(500L)
        }
        override fun onError(error: Int) {
            listening = false
            if (!active || speechPlayback) return
            if (onDevice && (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                    error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)) {
                onDevice = false
                recognizer?.destroy()
                recognizer = null
                if (SpeechRecognizer.isRecognitionAvailable(context)) {
                    try {
                        recognizer = SpeechRecognizer.createSpeechRecognizer(context).also {
                            it.setRecognitionListener(this)
                        }
                        scheduleRestart(500L)
                        return
                    } catch (e: Exception) {
                        active = false
                        onError(e)
                        return
                    }
                }
            }
            if (error == SpeechRecognizer.ERROR_NO_MATCH ||
                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                retries = 0
                scheduleRestart(700L)
                return
            }
            // A missing Indonesian language pack is reported by the installed service.
            if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                error == SpeechRecognizer.ERROR_CLIENT ||
                error == SpeechRecognizer.ERROR_NETWORK ||
                error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
                error == SpeechRecognizer.ERROR_SERVER) {
                if (++retries <= 3) {
                    scheduleRestart(1500L * retries)
                    return
                }
            }
            active = false
            onError(IllegalStateException("Pengenal suara Android gagal (kode $error). Periksa layanan dan paket bahasa Indonesia."))
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ listen() }, delayMs)
    }

    override fun stop() {
        onMain {
            active = false
            handler.removeCallbacksAndMessages(null)
            listening = false
            recognizer?.cancel()
        }
    }

    override fun release() {
        onMain {
            active = false
            handler.removeCallbacksAndMessages(null)
            listening = false
            recognizer?.destroy()
            recognizer = null
        }
    }

    private fun onMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action() else handler.post(action)
    }
}
