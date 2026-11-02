package com.example.campusnav.speech

data class SpeechSegment(val text: String, val pauseAfterMs: Long)

/** Split speech without inserting dots or markup into the displayed transcript. */
object SpeechPacer {
    private val boundary = Regex(",\\s*(?=lalu\\b)|(?<=[.!?])\\s+(?=\\p{L})", RegexOption.IGNORE_CASE)

    fun segments(text: String): List<SpeechSegment> {
        val segments = mutableListOf<SpeechSegment>()
        var start = 0
        for (match in boundary.findAll(text)) {
            val chunk = text.substring(start, match.range.first).trim()
            if (chunk.isNotEmpty()) {
                val pause = if (match.value.startsWith(",")) 750L else 1300L
                segments += SpeechSegment(chunk, pause)
            }
            start = match.range.last + 1
        }
        val tail = text.substring(start).trim()
        if (tail.isNotEmpty()) segments += SpeechSegment(tail, 0)
        return segments
    }
}
