package com.example.campusnav.ui

import com.example.campusnav.asr.PoiMatcher
import com.example.campusnav.vision.VisionLocationLabels

sealed interface VisionDestinationMatch {
    data class Matched(val label: String) : VisionDestinationMatch
    data class Ambiguous(val labels: List<String>) : VisionDestinationMatch
    data object NotFound : VisionDestinationMatch
}

/** Resolves an ASR transcript to a destination label present in the test bundle. */
object VisionDestinationResolver {
    fun spokenLabel(label: String): String = VisionLocationLabels.spokenName(label)

    fun resolve(transcript: String, availableLabels: Collection<String>): VisionDestinationMatch {
        if (transcript.isBlank() || availableLabels.isEmpty()) return VisionDestinationMatch.NotFound
        val labels = availableLabels.distinct()
        val normalized = normalizeCommand(transcript)

        // Exact campus room numbers have priority over generic "lab" aliases.
        PoiMatcher.match(transcript)?.id
            ?.takeIf { it.startsWith("room_") }
            ?.removePrefix("room_")
            ?.let { room ->
                labels.firstOrNull { it == "depan_lab_$room" }?.let {
                    return VisionDestinationMatch.Matched(it)
                }
            }

        val directScores = labels.mapNotNull { label ->
            aliases(label).filter { containsPhrase(normalized, it) }
                .maxOfOrNull(String::length)?.let { label to it }
        }
        val longestAlias = directScores.maxOfOrNull { it.second }
        val direct = directScores.filter { it.second == longestAlias }.map { it.first }
        if (direct.size == 1) return VisionDestinationMatch.Matched(direct.single())
        if (direct.size > 1) return VisionDestinationMatch.Ambiguous(direct)

        val poi = PoiMatcher.match(transcript) ?: return VisionDestinationMatch.NotFound
        val candidates = when (poi.id) {
            "laboratorium" -> labels.filter { it.startsWith("depan_lab_") }
            "mushola" -> labels.filter { it == "depan_musholla" }
            else -> labels.filter { it == poi.id }
        }
        return when (candidates.size) {
            0 -> VisionDestinationMatch.NotFound
            1 -> VisionDestinationMatch.Matched(candidates.single())
            else -> VisionDestinationMatch.Ambiguous(candidates)
        }
    }

    private fun aliases(label: String): Set<String> = buildSet {
        add(label.replace('_', ' '))
        when {
            label.startsWith("depan_lab_") -> {
                val roomOrArea = label.removePrefix("depan_lab_").replace('_', ' ')
                add(roomOrArea)
                add("lab $roomOrArea")
                add("ruang $roomOrArea")
                add("ruangan $roomOrArea")
                add("depan lab $roomOrArea")
            }
            label.startsWith("koridor_") -> add("koridor ${label.removePrefix("koridor_")}")
            label == "depan_musholla" -> {
                add("musholla")
                add("mushola")
                add("musala")
            }
        }
    }.map(::normalize).filter(String::isNotBlank).toSet()

    private fun normalizeCommand(text: String): String {
        var value = normalize(text)
        value = value.replace(Regex("^(hello|halo|hei)\\s+"), "")
        val prefixes = listOf(
            "tolong arahkan saya ke", "tolong antar saya ke", "bawa saya ke",
            "antar saya ke", "arahkan saya ke", "tolong ke", "navigasi ke",
            "pergi ke", "carikan", "tujuan saya ke", "mau ke", "ingin ke", "ke",
        )
        prefixes.firstOrNull { value.startsWith("$it ") }?.let { value = value.removePrefix("$it ") }
        return value.trim()
    }

    private fun normalize(text: String): String = text.lowercase()
        .replace(Regex("[^a-z0-9\\s]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun containsPhrase(text: String, phrase: String): Boolean =
        " $text ".contains(" $phrase ")

}
