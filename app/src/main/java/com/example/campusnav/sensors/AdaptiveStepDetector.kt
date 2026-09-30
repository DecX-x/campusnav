package com.example.campusnav.sensors

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/** Orientation-tolerant accelerometer fallback for phones without a step sensor. */
internal class AdaptiveStepDetector(
    private val highPassCutoffHz: Double = 0.5,
    private val minStepIntervalNs: Long = 350_000_000L,
    private val rearmRatio: Float = 0.30f,
) {
    private var baseline: Double? = null
    private var lastSampleNs: Long? = null
    private var lastStepNs: Long? = null
    private var armed = true

    /** Prefer gravity-aligned linear acceleration so phone yaw/pitch does not change the signal. */
    fun addLinearAcceleration(
        timestampNs: Long,
        acceleration: FloatArray,
        gravityTimestampNs: Long?,
        gravity: FloatArray?,
    ): Boolean {
        val vertical = verticalComponent(
            timestampNs = timestampNs,
            values = acceleration,
            gravityTimestampNs = gravityTimestampNs,
            gravity = gravity,
            includesGravity = false,
        )
        return if (vertical != null) {
            addSignal(timestampNs, vertical, VERTICAL_THRESHOLD_MPS2)
        } else {
            addSignal(timestampNs, magnitude(acceleration), LINEAR_MAGNITUDE_THRESHOLD_MPS2)
        }
    }

    /** Raw accelerometer fallback; subtract gravity along its measured direction when available. */
    fun addAccelerometer(
        timestampNs: Long,
        acceleration: FloatArray,
        gravityTimestampNs: Long?,
        gravity: FloatArray?,
    ): Boolean {
        val vertical = verticalComponent(
            timestampNs = timestampNs,
            values = acceleration,
            gravityTimestampNs = gravityTimestampNs,
            gravity = gravity,
            includesGravity = true,
        )
        return if (vertical != null) {
            addSignal(timestampNs, vertical, VERTICAL_THRESHOLD_MPS2)
        } else {
            // The norm is rotation-invariant; its slow gravity component is removed by addSignal.
            addSignal(timestampNs, magnitude(acceleration), RAW_MAGNITUDE_THRESHOLD_MPS2)
        }
    }

    fun reset() {
        baseline = null
        lastSampleNs = null
        lastStepNs = null
        armed = true
    }

    private fun verticalComponent(
        timestampNs: Long,
        values: FloatArray,
        gravityTimestampNs: Long?,
        gravity: FloatArray?,
        includesGravity: Boolean,
    ): Float? {
        if (values.size < 3 || gravity == null || gravity.size < 3) return null
        val gravityTime = gravityTimestampNs ?: return null
        if (abs(timestampNs - gravityTime) > MAX_GRAVITY_AGE_NS) return null
        if (!(values[0].isFinite() && values[1].isFinite() && values[2].isFinite() &&
                gravity[0].isFinite() && gravity[1].isFinite() && gravity[2].isFinite())) return null

        val gx = gravity[0].toDouble()
        val gy = gravity[1].toDouble()
        val gz = gravity[2].toDouble()
        val gravityMagnitude = sqrt(gx * gx + gy * gy + gz * gz)
        if (!gravityMagnitude.isFinite() || gravityMagnitude !in MIN_GRAVITY_MPS2..MAX_GRAVITY_MPS2) return null

        val projection = (
            values[0] * gx + values[1] * gy + values[2] * gz
        ) / gravityMagnitude
        return (projection - if (includesGravity) gravityMagnitude else 0.0).toFloat()
            .takeIf { it.isFinite() }
    }

    private fun addSignal(timestampNs: Long, signal: Float, threshold: Float): Boolean {
        if (!signal.isFinite() || !threshold.isFinite() || threshold <= 0f) return false

        val previousTimestamp = lastSampleNs
        if (previousTimestamp == null) {
            baseline = signal.toDouble()
            lastSampleNs = timestampNs
            return false
        }
        if (timestampNs <= previousTimestamp) return false

        val intervalNs = timestampNs - previousTimestamp
        if (intervalNs > MAX_SAMPLE_GAP_NS) {
            baseline = signal.toDouble()
            lastSampleNs = timestampNs
            armed = true
            return false
        }

        val dtSeconds = intervalNs / 1_000_000_000.0
        val alpha = 1.0 - exp(-2.0 * PI * highPassCutoffHz * dtSeconds)
        val currentBaseline = baseline ?: signal.toDouble()
        val nextBaseline = currentBaseline + alpha * (signal - currentBaseline)
        val highPass = signal - nextBaseline
        baseline = nextBaseline
        lastSampleNs = timestampNs

        if (!armed && highPass <= threshold * rearmRatio) armed = true
        val previousStep = lastStepNs
        val outsideRefractory = previousStep == null || timestampNs - previousStep >= minStepIntervalNs
        if (armed && outsideRefractory && highPass >= threshold) {
            lastStepNs = timestampNs
            armed = false
            return true
        }
        return false
    }

    private fun magnitude(values: FloatArray): Float {
        if (values.size < 3 || !(values[0].isFinite() && values[1].isFinite() && values[2].isFinite())) return Float.NaN
        return sqrt(
            values[0] * values[0] +
                values[1] * values[1] +
                values[2] * values[2]
        )
    }

    private companion object {
        const val VERTICAL_THRESHOLD_MPS2 = 0.62f
        const val LINEAR_MAGNITUDE_THRESHOLD_MPS2 = 1.2f
        const val RAW_MAGNITUDE_THRESHOLD_MPS2 = 1.15f
        const val MAX_GRAVITY_AGE_NS = 150_000_000L
        const val MAX_SAMPLE_GAP_NS = 500_000_000L
        const val MIN_GRAVITY_MPS2 = 7.5
        const val MAX_GRAVITY_MPS2 = 12.0
    }
}
