package com.example.campusnav.vision

import com.example.campusnav.navigation.CampusMapEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LivePlaceTrackerTest {
    private val labels = listOf("koridor_a", "depan_lab_b508", "depan_lab_ilkom", "koridor_d")
    private val edges = listOf(
        CampusMapEdge("sketch", "koridor_a", "depan_lab_b508", 8, false),
        CampusMapEdge("sketch", "depan_lab_b508", "depan_lab_ilkom", 5, false),
        CampusMapEdge("video", "depan_lab_b508", "koridor_d", 5, true),
    )

    private fun scores(label: String): LocationScores {
        val p = FloatArray(labels.size) { 0.02f }
        p[labels.indexOf(label)] = 0.94f
        return LocationScores(labels, p)
    }

    @Test fun `duplicate headings do not form three independent observations`() {
        val tracker = LivePlaceTracker(edges)
        assertNull(tracker.add(scores("koridor_a"), 0, 0f))
        assertNull(tracker.add(scores("koridor_a"), 800, 5f))
        assertNull(tracker.add(scores("koridor_a"), 1600, 10f))
        assertNull(tracker.add(scores("koridor_a"), 2400, 30f))
        assertEquals("koridor_a", tracker.add(scores("koridor_a"), 3200, 60f)?.label)
    }

    @Test fun `window discards stale evidence and accepts adjacent location`() {
        val tracker = LivePlaceTracker(edges, windowMs = 2_500L)
        listOf(0f, 30f, 60f).forEachIndexed { i, h ->
            tracker.add(scores("koridor_a"), i * 800L, h)
        }
        assertEquals("koridor_a", tracker.add(scores("koridor_a"), 2400, 90f)?.label)
        assertNull(tracker.add(scores("depan_lab_b508"), 4800, 120f))
        assertNull(tracker.add(scores("depan_lab_b508"), 5600, 150f))
        assertEquals("depan_lab_b508", tracker.add(scores("depan_lab_b508"), 6400, 180f)?.label)
    }

    @Test fun `cut and distant graph jumps are rejected`() {
        val tracker = LivePlaceTracker(edges)
        listOf(0f, 30f, 60f).forEachIndexed { i, h ->
            tracker.add(scores("depan_lab_b508"), i * 800L, h)
        }
        assertEquals("depan_lab_b508", tracker.add(scores("depan_lab_b508"), 2400, 90f)?.label)
        // Only the cut connects B508 and koridor D.
        (3..16).forEach { i ->
            val prediction = tracker.add(scores("koridor_d"), i * 800L, i * 30f)
            org.junit.Assert.assertNotEquals("koridor_d", prediction?.label)
        }
    }

    @Test fun `weak vote or insufficient time without orientation cannot trigger`() {
        val tracker = LivePlaceTracker(edges)
        val weak = LocationScores(labels, floatArrayOf(.28f, .25f, .24f, .23f))
        assertNull(tracker.add(weak, 0, null))
        assertNull(tracker.add(weak, 800, null))
        assertNull(tracker.add(weak, 1600, null))
        assertNull(tracker.add(weak, 3200, null))
        assertNull(tracker.add(weak, 4800, null))
    }

    @Test fun `fallback without orientation waits for three separated observations`() {
        val tracker = LivePlaceTracker(edges)
        assertNull(tracker.add(scores("koridor_a"), 0, null))
        assertNull(tracker.add(scores("koridor_a"), 800, null))
        assertNull(tracker.add(scores("koridor_a"), 1600, null))
        assertEquals("koridor_a", tracker.add(scores("koridor_a"), 3200, null)?.label)
    }

    @Test fun `sensor heading wraparound does not create fake independent view`() {
        val tracker = LivePlaceTracker(edges)
        assertNull(tracker.add(scores("koridor_a"), 0, 350f))
        assertNull(tracker.add(scores("koridor_a"), 800, 5f))
        assertNull(tracker.add(scores("koridor_a"), 1600, 20f))
        assertNull(tracker.add(scores("koridor_a"), 2400, 40f))
        assertEquals("koridor_a", tracker.add(scores("koridor_a"), 3200, 70f)?.label)
    }

    @Test fun `low confidence alternatives contribute without hiding a strong winner`() {
        val tracker = LivePlaceTracker(edges)
        val p = LocationScores(labels, floatArrayOf(.55f, .35f, .06f, .04f))
        assertNull(tracker.add(p, 0, 0f))
        assertNull(tracker.add(p, 800, 30f))
        assertEquals("koridor_a", tracker.add(p, 1600, 60f)?.label)
    }

    @Test fun `normalization preserves class order and top one threshold`() {
        val p = LocationScores.fromLogits(labels, floatArrayOf(-1000f, -999f, 1000f, -1000f))!!
        assertEquals(labels, p.labels)
        assertEquals(1f, p.probabilities.sum(), .0001f)
        assertEquals("depan_lab_ilkom", p.bestPrediction(.6f)?.label)
        assertNull(LocationScores.fromLogits(labels, floatArrayOf(Float.NaN, 0f, 0f, 0f)))
        assertNull(LocationScores.fromLogits(labels, floatArrayOf(1f)))
        val uncertain = LocationScores.fromLogits(labels, floatArrayOf(1f, 1f, 1f, 1f))!!
        assertNull(uncertain.bestPrediction(.6f))
    }
}
