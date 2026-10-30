package com.example.campusnav.depth

import com.example.campusnav.speech.TtsEngine
import java.util.Locale

/** Receives the existing ASR transcript and speaks through the existing TTS instance. */
class MetricVoiceNavigator(private val tts: TtsEngine) {
    var destinationId: String? = null
        private set
    private var waitingForPose = false

    fun reset() { destinationId = null; waitingForPose = false }

    /** Replan an active destination without automatically speaking every frame. */
    fun refreshActive(map: MetricMap, pose: PoseEstimate?, nowMs: Long, heading: Double?, experimental: Boolean): NavigationDecision? {
        if (waitingForPose) return null
        val target = map.items.find { it.id == destinationId } ?: return null
        return NavigationPlanner.plan(map, pose, target, nowMs, heading, experimental)
    }

    /** Retry a saved destination only once a fresh usable pose actually arrives. */
    fun onPose(map: MetricMap?, pose: PoseEstimate?, nowMs: Long, heading: Double?, experimental: Boolean): NavigationDecision? {
        // Finish the waiting response before making a route active: loss of an
        // active route must stop route guidance, not cut off that response.
        if (!waitingForPose || map == null || pose == null || tts.isSpeaking()) return null
        val target = map.items.find { it.id == destinationId } ?: return null
        val decision = NavigationPlanner.plan(map, pose, target, nowMs, heading, experimental)
        if (decision.route == null) return null
        waitingForPose = false
        tts.speak(decision.message, interrupt = false)
        return decision
    }

    fun handle(map: MetricMap?, transcript: String, pose: PoseEstimate?, nowMs: Long,
        heading: Double?, experimental: Boolean): NavigationDecision {
        val text = transcript.lowercase(Locale.ROOT).trim()
        val decision = when {
            Regex("\\b(batal|batalkan|berhenti|stop)\\b").containsMatchIn(text) -> {
                reset(); NavigationDecision(null, "Navigasi dibatalkan.")
            }
            map == null -> NavigationDecision(null, "Denah belum tersedia. Periksa pengaturan denah.")
            Regex("\\b(jangan|bukan|tidak|gak|nggak)\\b").containsMatchIn(text) -> {
                reset(); NavigationDecision(null, "Perintah negatif tidak memulai navigasi. Sebutkan tujuan yang ingin dituju.")
            }
            Regex("\\b(ulangi|lanjut)\\b").containsMatchIn(text) -> {
                val target = map.items.find { it.id == destinationId }
                if (target == null) NavigationDecision(null, "Belum ada tujuan aktif. Sebutkan nama ruangan terlebih dahulu.")
                else NavigationPlanner.plan(map, pose, target, nowMs, heading, experimental).also {
                    waitingForPose = it.route == null
                }
            }
            else -> {
                val target = map.destinationForVoice(transcript)
                if (target == null) {
                    reset()
                    val hint=if("informatika" in text) "Pilihan Informatika pada denah: Lab Komputer Informatika (A), Lab Robotika Informatika (C), atau Kantor Informatika (M). Sebutkan salah satu nama lengkap."
                        else "Sebutkan nama ruangan pada denah, misalnya Lab Komputer Informatika, Kantor Informatika, atau ruangan A."
                    NavigationDecision(null, "Tujuan ‘$text’ tidak cocok atau ambigu. $hint")
                } else {
                    destinationId = target.id
                    val planned = NavigationPlanner.plan(map, pose, target, nowMs, heading, experimental)
                    waitingForPose = planned.route == null
                    val positionMissing = pose == null || nowMs < pose.timeMs || nowMs - pose.timeMs > 1800 || heading == null || !heading.isFinite()
                    if (waitingForPose && positionMissing) NavigationDecision(null, "Tujuan ${target.name} tersimpan. Posisi atau arah belum tersedia. Arahkan kamera perlahan dan tunggu estimasi posisi.")
                    else if (waitingForPose) NavigationDecision(null, "Tujuan ${target.name} tersimpan. ${planned.message}")
                    else planned
                }
            }
        }
        tts.speak(decision.message)
        return decision
    }

}
