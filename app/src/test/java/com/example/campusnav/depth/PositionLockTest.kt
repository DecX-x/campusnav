package com.example.campusnav.depth

import org.junit.Assert.*
import org.junit.Test

class PositionLockTest {
    private fun pose(x: Double = 1.0, time: Long = 1000) =
        PoseEstimate(MetricPoint(x, 2.0), time, 0.0, 3.0, "hydrant", true, "visual_reference")

    @Test fun keepsLatestFreshPoseAndRetainsItWhenLivePoseDisappears() {
        val lock = PositionLock()
        assertNull(lock.observe(null, 1000))
        val first = lock.observe(pose(), 1000)!!
        assertEquals(MetricPoint(1.0, 2.0), first.position)
        assertEquals(0.0, first.referenceHeadingDegrees!!, 0.0)
        assertEquals(first, lock.observe(null, 5000))
        val latest = lock.observe(pose(x = 5.0, time = 5000), 5000)!!
        assertEquals(MetricPoint(5.0, 2.0), latest.position)
        assertEquals(latest, lock.observe(null, 10000))
        assertEquals(latest, lock.observe(pose(x = 9.0, time = 4500), 5000))
    }

    @Test fun ignoresStaleFutureAndNonfinitePosesAndSupportsReset() {
        val lock = PositionLock()
        assertNull(lock.observe(pose(time = 1000), 2801))
        assertNull(lock.observe(pose(time = 2000), 1000))
        assertNull(lock.observe(pose(x = Double.NaN), 1000))
        assertNotNull(lock.observe(pose(), 1000))
        lock.clear()
        assertNull(lock.value)
        assertEquals(MetricPoint(5.0, 2.0), lock.observe(pose(x = 5.0, time = 5000), 5000)?.position)
    }
    @Test fun onlyVisualReferenceHeadingIsStoredAsReferenceAssumption() {
        val lock = PositionLock()
        assertNull(lock.observe(pose().copy(method = "range_bearing"), 1000)!!.referenceHeadingDegrees)
        lock.clear()
        assertNull(lock.observe(pose().copy(headingDegrees = Double.NaN), 1000)!!.referenceHeadingDegrees)
    }
}
