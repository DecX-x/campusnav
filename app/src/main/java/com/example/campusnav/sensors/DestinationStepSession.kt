package com.example.campusnav.sensors

/** A count for observation only; it is not evidence of movement toward a room. */
class DestinationStepSession {
    private var baseline: Long? = null
    private var sourceEpoch: Long? = null
    private var previous: Long? = null
    var steps: Long? = null
        private set
    var interrupted: Boolean = false
        private set

    fun start(snapshot: LiveEnvironmentSnapshot) {
        baseline = null; sourceEpoch = null; previous = null; steps = null; interrupted = false
        observe(snapshot)
    }

    fun observe(snapshot: LiveEnvironmentSnapshot) {
        if (interrupted) return
        if (!snapshot.stepsReady) {
            if (baseline != null) { interrupted = true; steps = null }
            return
        }
        val base = baseline
        if (base == null) {
            baseline = snapshot.steps; previous = snapshot.steps; sourceEpoch = snapshot.stepEpoch; steps = 0
        } else if (sourceEpoch != snapshot.stepEpoch || snapshot.steps < (previous ?: base)) {
            interrupted = true; steps = null
        } else { previous = snapshot.steps; steps = snapshot.steps - base }
    }
}
