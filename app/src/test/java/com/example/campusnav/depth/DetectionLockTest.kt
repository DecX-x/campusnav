package com.example.campusnav.depth

import org.junit.Assert.*
import org.junit.Test

class DetectionLockTest {
    private fun box(label: String, confidence: Float, fresh: Boolean = true) =
        ObjectBox(label, confidence, .1, .1, .5, .5, trackId = 1, fresh = fresh)

    @Test fun firstFreshFrameLocksStrongestAndMissingFramesDoNotClearIt() {
        val lock = DetectionLock()
        assertNull(lock.observe(listOf(box("ghost", .9f, fresh = false)), 10))
        val first = lock.observe(listOf(box("kursi", .6f), box("meja", .8f)), 20)!!
        assertEquals("meja", first.label)
        assertEquals(first, lock.observe(emptyList(), 30))
        assertEquals(first, lock.observe(listOf(box("printer", .99f)), 40))
        assertEquals(20L, first.timeMs)
    }

    @Test fun clearAllowsNextFreshDetectionToLock() {
        val lock = DetectionLock()
        lock.observe(listOf(box("kursi", .8f)), 10)
        lock.clear()
        assertNull(lock.value)
        assertEquals("printer", lock.observe(listOf(box("printer", .7f)), 20)?.label)
    }
}
