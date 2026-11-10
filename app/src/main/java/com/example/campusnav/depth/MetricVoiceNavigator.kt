package com.example.campusnav.depth

import com.example.campusnav.speech.TtsEngine
import java.util.Locale

/** Receives the existing ASR transcript and speaks through the existing TTS instance. */
class MetricVoiceNavigator(private val tts: TtsEngine, private val roomSides: RoomSideLabels? = null) {
    var destinationId: String? = null
        private set
    private var waitingForPose = false

    fun reset() { destinationId = null; waitingForPose = false }

    /** Replan an active destination without automatically speaking every frame. */
    fun refreshActive(map: MetricMap, pose: PoseEstimate?, nowMs: Long, heading: Double?, experimental: Boolean): NavigationDecision? {
        if (waitingForPose) return null
        val target = map.items.find { it.id == destinationId } ?: return null
        return NavigationPlanner.plan(map, pose, target, nowMs, heading, experimental, roomSides)
    }

    /** Retry a saved destination only once a fresh usable pose actually arrives. */
    fun onPose(map: MetricMap?, pose: PoseEstimate?, nowMs: Long, heading: Double?, experimental: Boolean): NavigationDecision? {
        // Finish the waiting response before making a route active: loss of an
        // active route must stop route guidance, not cut off that response.
        if (!waitingForPose || map == null || pose == null || tts.isSpeaking()) return null
        val target = map.items.find { it.id == destinationId } ?: return null
        val decision = NavigationPlanner.plan(map, pose, target, nowMs, heading, experimental, roomSides)
        if (decision.route == null) return null
        waitingForPose = false
        if (decision.pacedSpeech) tts.speakPaced(decision.message, interrupt = false)
        else tts.speak(decision.message, interrupt = false)
        return decision
    }

    fun handle(map: MetricMap?, transcript: String, pose: PoseEstimate?, nowMs: Long,
        heading: Double?, experimental: Boolean, lockedPosition: LockedPosition? = null): NavigationDecision {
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
                else voiceDecision(map, target, pose, nowMs, heading, experimental, lockedPosition)
            }
            else -> {
                val target = map.destinationForVoice(transcript)
                if (target == null) {
                    reset()
                    val hint=if("informatika" in text) "Pilihan Informatika pada denah: Ruangan B508 (A), Ruangan B506 (C), atau Kantor Informatika (M). Sebutkan salah satu nama lengkap."
                        else "Sebutkan nama ruangan pada denah, misalnya Ruangan B508, Lab Broadcasting, atau Kantor Informatika."
                    NavigationDecision(null, "Tujuan ‘$text’ tidak cocok atau ambigu. $hint")
                } else {
                    destinationId = target.id
                    voiceDecision(map, target, pose, nowMs, heading, experimental, lockedPosition)
                }
            }
        }
        if (decision.pacedSpeech) tts.speakPaced(decision.message)
        else tts.speak(decision.message)
        return decision
    }

    private fun voiceDecision(map: MetricMap, target: MetricItem, pose: PoseEstimate?, nowMs: Long,
        heading: Double?, experimental: Boolean, lockedPosition: LockedPosition?): NavigationDecision {
        val planned = NavigationPlanner.plan(map, pose, target, nowMs, heading, experimental, roomSides)
        waitingForPose = planned.route == null
        if (!waitingForPose) return planned
        val positionMissing = pose == null || nowMs < pose.timeMs || nowMs - pose.timeMs > 1800 ||
            (pose.method != "visual_reference" && (heading == null || !heading.isFinite()))
        if (positionMissing && lockedPosition != null && nowMs >= lockedPosition.timeMs && lockedPosition.position.finite()) {
            val preview = map.route(lockedPosition.position, target, allowDraft = true)
            if (preview != null) {
                // The requested preview has been answered. Do not start a second
                // automatic response when a later live observation arrives.
                waitingForPose = false
                // Never expose the historic route as active walking guidance.
                return NavigationDecision(null, ReferenceRoutePreview.message(preview, map.strideM, lockedPosition.referenceHeadingDegrees, stored = true, roomSide = roomSides?.previewFor(map, preview)), pacedSpeech = true)
            }
        }
        return if (positionMissing) NavigationDecision(null, "Tujuan ${target.name} tersimpan. Posisi atau arah belum tersedia. Arahkan kamera perlahan dan tunggu estimasi posisi.")
        else NavigationDecision(null, "Tujuan ${target.name} tersimpan. ${planned.message}")
    }

}
