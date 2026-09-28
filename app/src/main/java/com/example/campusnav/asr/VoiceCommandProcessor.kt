package com.example.campusnav.asr

sealed interface VoiceCommandResult {
    data class DestinationMatched(val poi: Poi) : VoiceCommandResult
    data object RepeatInstruction : VoiceCommandResult
    data object CancelNavigation : VoiceCommandResult
    data class Unknown(val raw: String) : VoiceCommandResult
}

object VoiceCommandProcessor {
    fun process(raw: String): VoiceCommandResult {
        val normalized = raw.lowercase().trim()

        if (normalized.isBlank()) {
            return VoiceCommandResult.Unknown(raw)
        }

        if (containsAny(normalized, "ulangi", "ulang", "repeat")) {
            return VoiceCommandResult.RepeatInstruction
        }

        if (containsAny(normalized, "batalkan", "batal", "stop", "berhenti")) {
            return VoiceCommandResult.CancelNavigation
        }

        val poi = PoiMatcher.match(raw)
        return if (poi != null) {
            VoiceCommandResult.DestinationMatched(poi)
        } else {
            VoiceCommandResult.Unknown(raw)
        }
    }

    private fun containsAny(text: String, vararg keywords: String): Boolean {
        return keywords.any { keyword -> text.contains(keyword) }
    }
}
