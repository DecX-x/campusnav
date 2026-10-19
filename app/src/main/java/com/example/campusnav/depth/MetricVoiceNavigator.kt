package com.example.campusnav.depth

import com.example.campusnav.speech.TtsEngine
import com.example.campusnav.asr.PoiMatcher
import java.util.Locale

/** Receives the existing ASR transcript and speaks through the existing TTS instance. */
class MetricVoiceNavigator(private val tts: TtsEngine) {
    var destinationId: String? = null
        private set

    fun reset() { destinationId = null }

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
                else NavigationPlanner.plan(map, pose, target, nowMs, heading, experimental)
            }
            else -> {
                val target = map.destination(transcript) ?: legacyAliasDestination(map, transcript)
                if (target == null) {
                    reset()
                    NavigationDecision(null, "Tujuan tidak cocok atau ambigu. Sebutkan nama ruangan pada denah, misalnya Lab Komputer Informatika atau ruangan A.")
                } else {
                    destinationId = target.id
                    NavigationPlanner.plan(map, pose, target, nowMs, heading, experimental)
                }
            }
        }
        tts.speak(decision.message)
        return decision
    }

    private fun legacyAliasDestination(map: MetricMap, text: String): MetricItem? {
        val poi = PoiMatcher.match(text) ?: return null
        // Retain old spoken room/lab aliases, but resolve ONLY into actual rooms
        // in the new metric map. Never fall back to the legacy demo graph.
        // Drop spoken suffix ", ruang B ...": its building letter must not be
        // mistaken for metric-map room ID B when resolving a lab name.
        val display = poi.displayName.substringBefore(',').trim()
        val candidates = mutableListOf(display, "Lab $display", display.replace("Robotik", "Robotika"))
        if (poi.id == "depan_lab_dkv") candidates += listOf("Lab DKV", "Lab Desain Komunikasi Visual")
        return candidates.mapNotNull(map::destination).distinctBy { it.id }.singleOrNull()
    }
}
