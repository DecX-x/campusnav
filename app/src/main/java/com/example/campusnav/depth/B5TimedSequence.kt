package com.example.campusnav.depth

/**
 * Time-driven route simulation: each instruction advances after an estimated walking
 * time instead of step-sensor events (hardware step sensors may report short walks late).
 * Duration = steps x [msPerStep] (+ [turnMs] when the instruction starts with a turn).
 * The clock for an instruction only starts after its speech has finished.
 * Time cannot prove direction or arrival.
 */
class B5TimedSequence(
    private val instructions: List<String>,
    private val steps: List<Int>,
    private val msPerStep: Long = MS_PER_STEP,
    private val turnMs: Long = TURN_MS,
) {
    init { require(instructions.isNotEmpty() && instructions.size == steps.size && steps.all { it > 0 }) }

    var index = 0
        private set
    var active = true
        private set
    private var legStartMs: Long? = null
    private var elapsedMs = 0L

    val instruction: String get() = instructions[index]
    val target: Int get() = steps[index]
    val durationMs: Long get() = durationOf(index)
    val remainingMs: Long get() = (durationMs - elapsedMs).coerceAtLeast(0)
    val started: Boolean get() = legStartMs != null

    sealed interface Event {
        data class Next(val instruction: String) : Event
        data object Finished : Event
    }

    fun durationOf(i: Int): Long = steps[i] * msPerStep + if (isTurn(instructions[i])) turnMs else 0L

    /** Called periodically. While speech plays the clock is held at zero for the current leg. */
    fun update(nowMs: Long, speechPlaying: Boolean): Event? {
        if (!active) return null
        if (speechPlaying) { legStartMs = null; elapsedMs = 0; return null }
        val start = legStartMs ?: nowMs.also { legStartMs = it }
        elapsedMs = (nowMs - start).coerceAtLeast(0)
        return if (elapsedMs >= durationMs) advance() else null
    }

    /** User said "lanjut": skip the remaining time of the current instruction. */
    fun skip(): Event? = if (active) advance() else null

    /** User said "ulangi": the current instruction will be spoken again and its clock restarts. */
    fun restartCurrent() { legStartMs = null; elapsedMs = 0 }

    private fun advance(): Event {
        legStartMs = null; elapsedMs = 0
        if (index == instructions.lastIndex) { active = false; return Event.Finished }
        index++
        return Event.Next(instruction)
    }

    companion object {
        const val MS_PER_STEP = 550L
        const val TURN_MS = 2000L
        private val TURN = Regex("\\b(putar balik|hadap kiri|hadap kanan|belok)\\b", RegexOption.IGNORE_CASE)
        fun isTurn(instruction: String) = TURN.containsMatchIn(instruction)
    }
}
