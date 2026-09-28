package com.example.campusnav.sensors

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class AdaptiveStepDetectorTest {
    @Test
    fun `two gravity-aligned acceleration pulses count as two steps`() {
        val detector = AdaptiveStepDetector()
        var count = 0
        val gravity = floatArrayOf(0f, 0f, 9.81f)

        for (sample in 0..120) {
            val timestampNs = sample * SAMPLE_INTERVAL_NS
            val seconds = timestampNs / 1_000_000_000.0
            val inStepPulse = (seconds in 0.8..0.92) || (seconds in 1.4..1.52)
            val verticalAcceleration = if (inStepPulse) 1.5f else 0f
            if (detector.addLinearAcceleration(
                    timestampNs,
                    floatArrayOf(0f, 0f, verticalAcceleration),
                    timestampNs,
                    gravity,
                )
            ) count++
        }

        assertEquals(2, count)
    }

    @Test
    fun `horizontal acceleration while turning does not become vertical steps`() {
        val detector = AdaptiveStepDetector()
        var count = 0

        for (sample in 0..500) {
            val timestampNs = sample * SAMPLE_INTERVAL_NS
            val angle = sample * 0.035
            // A horizontal acceleration remains perpendicular to gravity while the phone yaws.
            val gravity = floatArrayOf(0f, 0f, 9.81f)
            val horizontalAcceleration = floatArrayOf(
                (2f * cos(angle)).toFloat(),
                (2f * sin(angle)).toFloat(),
                0f,
            )
            if (detector.addLinearAcceleration(
                    timestampNs,
                    horizontalAcceleration,
                    timestampNs,
                    gravity,
                )
            ) count++
        }

        assertEquals(0, count)
    }

    @Test
    fun `gravity projection stays stable as the phone tilts`() {
        val detector = AdaptiveStepDetector()
        var count = 0

        for (sample in 0..100) {
            val timestampNs = sample * SAMPLE_INTERVAL_NS
            val angle = sample * 0.06
            val gravity = floatArrayOf(
                (9.81f * sin(angle)).toFloat(),
                0f,
                (9.81f * cos(angle)).toFloat(),
            )
            val pulse = if ((sample in 30..35) || (sample in 60..65)) 1.5f else 0f
            val unitX = sin(angle).toFloat()
            val unitZ = cos(angle).toFloat()
            val acceleration = floatArrayOf(pulse * unitX, 0f, pulse * unitZ)

            if (detector.addLinearAcceleration(
                    timestampNs,
                    acceleration,
                    timestampNs,
                    gravity,
                )
            ) count++
        }

        assertEquals(2, count)
    }

    @Test
    fun `raw accelerometer gravity is subtracted before counting`() {
        val detector = AdaptiveStepDetector()
        val gravity = floatArrayOf(0f, 0f, 9.81f)
        var count = 0

        for (sample in 0..100) {
            val timestampNs = sample * SAMPLE_INTERVAL_NS
            val inStepPulse = (sample in 30..35) || (sample in 60..65)
            val verticalAcceleration = if (inStepPulse) 1.5f else 0f
            val raw = floatArrayOf(0f, 0f, 9.81f + verticalAcceleration)
            if (detector.addAccelerometer(timestampNs, raw, timestampNs, gravity)) count++
        }

        assertEquals(2, count)
    }

    @Test
    fun `out of order samples cannot create a step`() {
        val detector = AdaptiveStepDetector()
        val gravity = floatArrayOf(0f, 0f, 9.81f)
        assertFalse(
            detector.addLinearAcceleration(
                1_000_000_000L,
                floatArrayOf(0f, 0f, 0f),
                1_000_000_000L,
                gravity,
            )
        )
        assertFalse(
            detector.addLinearAcceleration(
                900_000_000L,
                floatArrayOf(0f, 0f, 2f),
                900_000_000L,
                gravity,
            )
        )
        assertTrue(
            detector.addLinearAcceleration(
                1_020_000_000L,
                floatArrayOf(0f, 0f, 1.5f),
                1_020_000_000L,
                gravity,
            )
        )
    }

    private companion object {
        const val SAMPLE_INTERVAL_NS = 20_000_000L
    }
}
