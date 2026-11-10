package com.example.campusnav.depth

/** Counter-driven simulation of a fixed route; steps cannot prove direction or arrival. */
class B5StepSequence(private val instructions: List<String>, private val targets: List<Int>,
    initialTotal: Long, private val epoch: Long, nowMs: Long) {
    init { require(instructions.isNotEmpty() && instructions.size == targets.size && targets.all { it > 0 } && initialTotal >= 0) }
    var index = 0
        private set
    var waitingForConfirmation = false
        private set
    var active = true
        private set
    private var baseline = initialTotal
    private var lastTotal = initialTotal
    private var lastChangeMs = nowMs
    val instruction: String get() = instructions[index]
    val progress: Long get() = lastTotal - baseline
    val target: Int get() = targets[index]

    sealed interface Event {
        data class Next(val instruction: String) : Event
        data class Ask(val progress: Long, val target: Int) : Event
        data object Finished : Event
        data object Interrupted : Event
    }

    fun update(total: Long, sensorEpoch: Long, ready: Boolean, nowMs: Long, speechPlaying: Boolean): Event? {
        if (!active) return null
        if (!ready || sensorEpoch != epoch || total < lastTotal || nowMs < lastChangeMs) {
            active = false; return Event.Interrupted
        }
        if (total > lastTotal) { lastTotal = total; lastChangeMs = nowMs }
        if (speechPlaying) return null
        if (progress >= target) return advance(nowMs)
        if (!waitingForConfirmation && progress * 2 > target && nowMs - lastChangeMs >= 5000L) {
            waitingForConfirmation = true
            return Event.Ask(progress, target)
        }
        return null
    }

    /** Explicit user confirmation is required to advance before reaching the target. */
    fun confirm(total: Long, sensorEpoch: Long, ready: Boolean, nowMs: Long): Event? {
        if (!active || !waitingForConfirmation) return null
        if (!ready || sensorEpoch != epoch || total < lastTotal || nowMs < lastChangeMs) {
            active = false; return Event.Interrupted
        }
        lastTotal = total
        return advance(nowMs)
    }

    private fun advance(nowMs: Long): Event {
        waitingForConfirmation = false
        if (index == instructions.lastIndex) { active = false; return Event.Finished }
        index++; baseline = lastTotal; lastChangeMs = nowMs
        return Event.Next(instruction)
    }
}
