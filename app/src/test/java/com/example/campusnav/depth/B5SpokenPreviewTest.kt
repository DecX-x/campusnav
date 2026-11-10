package com.example.campusnav.depth

import org.junit.Assert.*
import org.junit.Test

class B5SpokenPreviewTest {
    private val destination = MetricItem("room", "B506", "room", "", MetricPoint(4.0, 2.0), "door", false)
    private val pose = PoseEstimate(MetricPoint(0.0, 0.0), 1000, 0.0, 1.0, "hydrant", true, "visual_reference")
    private val route = MetricRoute(listOf(MetricPoint(0.0, 0.0), MetricPoint(4.0, 0.0), MetricPoint(4.0, 2.0)), 6.0, destination, true)

    @Test fun spokenSimulationIncludesTurnsAndStepsButDoesNotClaimArrival() {
        val text = B5SpokenPreview.describe(route, pose, 0.5)
        assertTrue(text.startsWith("Maju sekitar 8 langkah"))
        assertFalse(text.contains("Simulasi rute"))
        assertFalse(text.contains("perkiraan total"))
        assertTrue(text.contains("Maju sekitar 8 langkah"))
        assertTrue(text.contains("Hadap kiri, lalu maju sekitar 4 langkah"))
        assertFalse(text.contains("Akhir simulasi"))
        assertNull(NavigationDecision(route, text).activeWalkingRoute())
    }

    @Test fun unknownReferenceHeadingDoesNotInventTurns() {
        for (p in listOf(pose.copy(headingDegrees = Double.NaN), pose.copy(method = "range_bearing"))) {
            val text = B5SpokenPreview.describe(route, p, 0.5)
            assertTrue(text.contains("arah belok tidak tersedia"))
            assertFalse(text.contains("Hadap kiri"))
        }
    }

    @Test fun zeroLengthDoesNotClaimPhysicalArrival() {
        val text = B5SpokenPreview.describe(route.copy(points = listOf(MetricPoint(0.0, 0.0)), distanceM = 0.0), pose, 0.5)
        assertTrue(text.contains("Lokasi sebenarnya belum dipastikan"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun activeRouteCannotBePresentedAsSimulation() {
        B5SpokenPreview.describe(route.copy(previewOnly = false), pose, 0.5)
    }

    @Test fun guardRejectsMissingExpiredMovedAndChangedHeading() {
        assertTrue(B5SpokenPreview.isCurrent(pose, pose, 2800))
        assertFalse(B5SpokenPreview.isCurrent(pose, pose, 2801))
        assertFalse(B5SpokenPreview.isCurrent(pose, null, 1000))
        assertFalse(B5SpokenPreview.isCurrent(pose, pose, 999))
        assertFalse(B5SpokenPreview.isCurrent(pose, pose.copy(position = MetricPoint(.5, 0.0)), 1100))
        assertFalse(B5SpokenPreview.isCurrent(pose, pose.copy(headingDegrees = 30.0), 1100))
        assertFalse(B5SpokenPreview.isCurrent(pose, pose.copy(headingDegrees = Double.NaN), 1100))
        assertFalse(B5SpokenPreview.isCurrent(pose, pose.copy(timeMs = 999), 1100))
    }

    @Test fun candidateGuardStopsIfFirstCandidateChangesOrExpires() {
        val origin = CandidatePositions(listOf(MetricPoint(1.0, 2.0), MetricPoint(7.0, 8.0)), 1000, 90.0, "trahsbin")
        assertTrue(B5SpokenPreview.candidateIsCurrent(origin, origin.copy(timeMs = 1500), 1500))
        assertFalse(B5SpokenPreview.candidateIsCurrent(origin, origin, 2801))
        assertFalse(B5SpokenPreview.candidateIsCurrent(origin, null, 1100))
        assertFalse(B5SpokenPreview.candidateIsCurrent(origin, origin.copy(points = origin.points.reversed()), 1100))
        assertFalse(B5SpokenPreview.candidateIsCurrent(origin, origin.copy(landmarkId = "hydrant"), 1100))
        assertFalse(B5SpokenPreview.candidateIsCurrent(origin, origin.copy(referenceHeadingDegrees = 120.0), 1100))
        assertFalse(B5SpokenPreview.candidateIsCurrent(origin, origin.copy(timeMs = 999), 1100))
    }
    @Test fun frozenSnapshotSurvivesMissingFramesButStopsForConflictingNewObservation() {
        val origin = CandidatePositions(listOf(MetricPoint(1.0, 2.0)), 1000, 90.0, "trahsbin")
        assertFalse(B5SpokenPreview.snapshotConflicts(origin, null, null, 9000))
        assertFalse(B5SpokenPreview.snapshotConflicts(origin, origin.copy(timeMs = 8900), null, 9000))
        val moved = origin.copy(points = listOf(MetricPoint(3.0, 2.0)), timeMs = 8900)
        assertTrue(B5SpokenPreview.snapshotConflicts(origin, moved, null, 9000))
        assertFalse(B5SpokenPreview.snapshotConflicts(origin, moved.copy(timeMs = 1001), null, 9000))
        assertTrue(B5SpokenPreview.snapshotConflicts(origin, null, pose.copy(position = MetricPoint(3.0, 2.0), landmarkId = "trahsbin", headingDegrees = 90.0, timeMs = 8900), 9000))
    }
}
