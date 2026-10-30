package com.example.campusnav.depth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoRouteGuidanceTest {
    @Test fun `photo guidance lists every straight segment and turn`() {
        val destination = MetricItem("A", "Lab A", "room", "", MetricPoint(1.0, 1.0), "n2", true)
        val route = MetricRoute(
            points = listOf(MetricPoint(0.0, 0.0), MetricPoint(1.0, 0.0), MetricPoint(1.0, 1.0)),
            distanceM = 2.0,
            destination = destination,
            previewOnly = true,
        )

        assertEquals(
            listOf("Maju sekitar 2 langkah.", "Setelah itu, Hadap kiri, lalu maju sekitar 2 langkah."),
            PhotoRouteGuidance.instructions(route, initialHeadingDegrees = 0.0, strideM = .5),
        )
    }

    @Test fun `home narration includes photo coordinate destination all directions and disclosure`() {
        val map = MetricMap(
            name = "Fixture", ready = false, warnings = emptyList(), strideM = .5,
            nodes = emptyList(), edges = emptyList(), items = emptyList(),
        )
        val pose = PoseEstimate(MetricPoint(2.0, 3.0), 0, 0.0, 1.0, "landmark", true, "corridor_centerline", emptyList())
        val destination = MetricItem("A", "Lab A", "room", "", MetricPoint(1.0, 1.0), "n2", true)
        val route = MetricRoute(listOf(MetricPoint(2.0, 3.0), MetricPoint(2.0, 4.0), MetricPoint(3.0, 4.0)), 2.0, destination, true)

        val narration = PhotoRouteGuidance.narration(map, pose, route)
        assertTrue(narration.contains("X 2.00, Y 3.00"))
        assertTrue(narration.contains("Menuju Lab A"))
        assertTrue(narration.contains("Hadap kiri"))
        assertTrue(narration.contains("bukan posisi live"))
    }
}
