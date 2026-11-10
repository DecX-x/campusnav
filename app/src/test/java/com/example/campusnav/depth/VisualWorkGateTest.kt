package com.example.campusnav.depth

import org.junit.Assert.*
import org.junit.Test

class VisualWorkGateTest {
    @Test fun stalePositionIsRejectedButFailureReasonIsPreserved() {
        val failure = DepthResult(null, "Pemrosesan visual terlalu lambat; posisi ditolak.")
        assertEquals(failure, freshVisualResult(failure, 1000, 4000))
        val pose = PoseEstimate(MetricPoint(1.0, 2.0), 1000, 90.0, 2.0, "meja1", true, "visual_reference")
        val success = DepthResult(pose, "OK")
        assertEquals(success, freshVisualResult(success, 1000, 2800))
        assertNull(freshVisualResult(success, 1000, 2801).pose)
        assertNull(freshVisualResult(success, 1000, 999).pose)
    }
    @Test fun candidateCoordinatesExpireWithoutLosingDiagnosticReason() {
        val points = listOf(MetricPoint(1.0, 2.0), MetricPoint(3.0, 4.0))
        val result = DepthResult(null, "Dua kandidat", points)
        assertEquals(points, freshVisualResult(result, 1000, 2800).candidates)
        val stale = freshVisualResult(result, 1000, 2801)
        assertTrue(stale.candidates.isEmpty())
        assertEquals("Dua kandidat", stale.message)
        assertTrue(freshVisualResult(result, 1000, 999).candidates.isEmpty())
        val visible = CandidatePositions(points, 1000)
        assertNotNull(freshCandidatePositions(visible, 2800))
        assertNull(freshCandidatePositions(visible, 2801))
        assertNull(freshCandidatePositions(visible, 999))
        assertNull(freshCandidatePositions(CandidatePositions(listOf(MetricPoint(Double.NaN, 0.0)), 1000), 1000))
    }
    @Test fun candidateLockRetainsLastOnFailureAndOnlyAcceptsNewFreshValidData() {
        val lock = CandidateLock()
        val first = CandidatePositions(listOf(MetricPoint(1.0, 2.0)), 1000, 90.0, "trahsbin")
        assertEquals(first, lock.observe(first, 1100))
        assertEquals(first, lock.observe(null, 5000))
        assertNull(freshCandidatePositions(lock.value, 5000))
        assertEquals(first, candidateForSnapshot(lock.value, 5000))
        assertEquals(first, lock.observe(first.copy(timeMs = 900), 1100))
        assertEquals(first, lock.observe(first.copy(timeMs = 6000), 5000))
        assertEquals(first, lock.observe(first.copy(timeMs = 4900, referenceHeadingDegrees = null), 5000))
        val second = first.copy(points = listOf(MetricPoint(2.0, 3.0)), timeMs = 4900)
        assertEquals(second, lock.observe(second, 5000))
        lock.clear()
        assertNull(lock.value)
    }
    @Test fun lastPositionIsVisibleButNeverPresentedAsLive() {
        val pose = PoseEstimate(MetricPoint(1.0, 2.0), 1000, 90.0, 2.0, "meja1", true, "visual_reference")
        val locked = LockedPosition(pose.position, "meja1", 1000)
        assertTrue(positionForDisplay(pose, locked, 2800)!!.isLive)
        val expired = positionForDisplay(pose, locked, 2801)!!
        assertFalse(expired.isLive)
        assertEquals(1801L, expired.ageMs)
        assertEquals(pose.position, expired.position)
        assertFalse(positionForDisplay(null, locked, 8000)!!.isLive)
        assertNull(positionForDisplay(null, null, 8000))
        assertNull(positionForDisplay(pose, locked, 999))
    }
    @Test fun defaultAllowsNextCompletedMatchAfterHalfSecond() {
        val gate = VisualWorkGate()
        assertNotNull(gate.tryStart(1000))
        gate.finish()
        assertNull(gate.tryStart(1499))
        assertNotNull(gate.tryStart(1500))
    }
    @Test fun downstreamWorkKeepsGateBusyUntilEntirePipelineFinishes() {
        val gate = VisualWorkGate(0)
        val token = gate.tryStart(1000)!!
        // ORB has returned, but its result is still queued for session processing.
        assertNull(gate.tryStart(1500))
        assertTrue(gate.isCurrent(token))
        gate.finish()
        assertNotNull(gate.tryStart(1501))
    }
    @Test fun onlyOneMatchRunsAndStartsAreRateLimited() {
        val gate = VisualWorkGate(800)
        val first = gate.tryStart(1000)
        assertNotNull(first)
        assertNull(gate.tryStart(2000))
        gate.finish()
        assertNull(gate.tryStart(1799))
        assertNotNull(gate.tryStart(1800))
    }

    @Test fun invalidatedResultCannotBecomeCurrentAfterCompletion() {
        val gate = VisualWorkGate(0)
        val old = gate.tryStart(100)!!
        gate.invalidate()
        assertFalse(gate.isCurrent(old))
        gate.finish()
        val current = gate.tryStart(101)!!
        assertTrue(gate.isCurrent(current))
        assertFalse(gate.isCurrent(old))
    }
}
