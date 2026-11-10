package com.example.campusnav.depth

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class B5RoutePreviewTest {
    private fun map(): MetricMap {
        val f = listOf(File("src/main/assets/b5_review/metric_access_graph_draft.json"), File("app/src/main/assets/b5_review/metric_access_graph_draft.json")).first { it.isFile }
        return MetricMap.parse(f.readText())
    }
    private fun pose(map: MetricMap) = PoseEstimate(map.nodes.first().point, 1000, 0.0, 1.0, "hydrant", true, "visual_reference")

    @Test fun `b506 voice alias gives a preview only and never an active route`() {
        val map = map(); val destination = requireNotNull(map.destinationForVoice("b506"))
        assertEquals("Ruangan B506", destination.name)
        val preview = requireNotNull(B5RoutePreview.plan(map, pose(map), destination, 1100))
        assertTrue(preview.previewOnly)
        assertEquals(destination.position, preview.points.last())
        assertNull(NavigationDecision(preview, "Simulasi").activeWalkingRoute())
        val spoken = B5SpokenPreview.describe(preview, pose(map), map.strideM)
        assertTrue(spoken.contains("langkah"))
        assertFalse(spoken.contains("Simulasi rute"))
        assertNull(map.route(pose(map).position, destination, allowDraft = true))
    }

    @Test fun `every placed proposed destination can produce a connected draft preview`() {
        val map = map(); val destinations = map.items.filter { it.type == "room" && it.waypointNodeId != null }
        assertEquals(24, destinations.size)
        destinations.forEach { assertNotNull(it.name, B5RoutePreview.plan(map, pose(map), it, 1100)) }
    }

    @Test fun `b504 uses first fresh candidate only for simulation`() {
        val map = map(); val target = requireNotNull(map.destinationForVoice("b504"))
        val first = map.nodes.first().point
        val second = map.nodes.last().point
        val candidates = CandidatePositions(listOf(first, second), 1000, 90.0, "trahsbin")
        val preview = requireNotNull(B5RoutePreview.planCandidate(map, candidates, target, 1100))
        assertEquals(first, preview.points.first())
        assertTrue(preview.previewOnly)
        assertNull(NavigationDecision(preview, "").activeWalkingRoute())
        assertTrue(B5SpokenPreview.describeCandidate(preview, candidates, map.strideM).startsWith("Simulasi kandidat pertama"))
        assertNull(B5RoutePreview.planCandidate(map, candidates, target, 2801))
        val historical = requireNotNull(B5RoutePreview.planSnapshot(map, candidates, target, 10000))
        assertEquals(first, historical.points.first())
        assertTrue(historical.previewOnly)
        assertNull(NavigationDecision(historical, "").activeWalkingRoute())
        val speech = B5SpokenPreview.describeSnapshot(historical, candidates, map.strideM, 10000)
        assertTrue(speech.contains("langkah"))
        assertFalse(speech.contains("Simulasi posisi terakhir"))
        assertFalse(speech.contains("bukan panduan berjalan"))
        assertNull(B5RoutePreview.planSnapshot(map, candidates, target, 999))
        assertNull(B5RoutePreview.planCandidate(map, candidates, target, 999))
        assertNull(B5RoutePreview.planCandidate(map, candidates.copy(referenceHeadingDegrees = null), target, 1100))
        assertNull(B5RoutePreview.planCandidate(map, candidates.copy(landmarkId = null), target, 1100))
        assertNull(B5RoutePreview.planCandidate(map, candidates.copy(points = emptyList()), target, 1100))
    }

    @Test fun `missing stale future off corridor and unplaced observations are rejected`() {
        val map = map(); val target = requireNotNull(map.destinationForVoice("b506")); val p = pose(map)
        assertNull(B5RoutePreview.plan(map, null, target, 1000))
        val ambiguous = DepthResult(null, "Dua kandidat", listOf(p.position, map.nodes.last().point))
        assertNull(B5RoutePreview.plan(map, ambiguous.pose, target, 1100))
        assertNull(B5RoutePreview.plan(map, p, target, 2801))
        assertNull(B5RoutePreview.plan(map, p, target, 999))
        assertNull(B5RoutePreview.plan(map, p.copy(position = MetricPoint(10000.0, 10000.0)), target, 1100))
        assertNull(B5RoutePreview.plan(map, p, map.items.first { it.type == "room" && it.position == null }, 1100))
    }
}
