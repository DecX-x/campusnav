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
    @Test fun defaultAllowsNextCompletedMatchAfterHalfSecond() {
        val gate = VisualWorkGate()
        assertNotNull(gate.tryStart(1000))
        gate.finish()
        assertNull(gate.tryStart(1499))
        assertNotNull(gate.tryStart(1500))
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
