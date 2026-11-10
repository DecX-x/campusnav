package com.example.campusnav.depth

import org.junit.Assert.*
import org.junit.Test

class VisualPoseGateTest {
    private val map = MetricMap("fixture", false, emptyList(), .7,
        listOf(MetricNode("a", MetricPoint(0.0, 0.0)), MetricNode("b", MetricPoint(0.0, 30.0))),
        listOf(MetricEdge("edge", "01", "a", "b", 30.0)),
        listOf(MetricItem("desk", "Desk", "landmark", "meja", MetricPoint(0.0, 0.0), null, false)))
    private val pose = PoseEstimate(MetricPoint(0.0, 4.0), 1000, -90.0, 4.0, "desk", true, "corridor_centerline")
    private fun profile(error: Double) = RangeProfile("meja", "height", 1.0, .01, .9, .1, 10.0, sensitivityErrorM = error)
    private val direction = VisualDirection(-90.0, "Arah referensi adalah asumsi")

    @Test fun rejectsMissingReferenceEvenIfCallerPassesPose() {
        val result = VisualPoseGate.apply(DepthResult(pose, ""), map, listOf(profile(.1)), VisualDirection(null, "Tidak cocok"))
        assertNull(result.pose)
        assertEquals("Tidak cocok", result.message)
    }
    @Test fun unstableEstimateIsRejected() {
        val result = VisualPoseGate.apply(DepthResult(pose, ""), map, listOf(profile(1.5)), direction)
        assertNull(result.pose)
        assertTrue(result.message.contains("sensitif"))
        assertEquals(listOf(pose.position), result.candidates)
    }
    @Test fun stableEstimateIsExplicitlyExperimental() {
        val result = VisualPoseGate.apply(DepthResult(pose, ""), map, listOf(profile(.2)), direction)
        assertEquals("visual_reference", result.pose!!.method)
        assertTrue(result.pose!!.experimental)
        assertTrue(result.message.contains("belum tervalidasi"))
    }
}
