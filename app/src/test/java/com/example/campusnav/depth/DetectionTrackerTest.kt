package com.example.campusnav.depth

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class DetectionTrackerTest {
    private fun map() = MetricMap.parse(listOf(
        File("src/main/assets/object_depth/map.json"),
        File("app/src/main/assets/object_depth/map.json")
    ).first { it.isFile }.readText())

    @Test fun `nearby detections keep a stable ID and smooth box jitter`() {
        val tracker = DetectionTracker(alpha = .25)
        val first = tracker.update(listOf(ObjectBox("hydrant", .88f, .40, .30, .60, .60)), 1000).single()
        val next = tracker.update(listOf(ObjectBox("hydrant", .80f, .44, .30, .64, .60)), 1250).single()

        assertEquals(first.trackId, next.trackId)
        assertEquals(.41, next.left, 1e-9)
        assertEquals(.86f, next.confidence, .0001f)
        assertTrue(next.fresh)
    }

    @Test fun `short detector miss leaves a visual ghost but no localization input`() {
        val tracker = DetectionTracker(maxAgeMs = 650)
        val first = tracker.update(listOf(ObjectBox("hydrant", .90f, .40, .30, .60, .60)), 1000).single()
        val ghost = tracker.update(emptyList(), 1250).single()

        assertEquals(first.trackId, ghost.trackId)
        assertFalse(ghost.fresh)
        val profile = RangeProfile("hydrant", "height", .5, .01, .9, .1, 20.0)
        assertNull(profile.estimate(ghost))
        assertNull(LandmarkAssociation.resolve(map(), listOf(profile), listOf(ghost), null, true).id)
        assertTrue(tracker.update(emptyList(), 1800).isEmpty())
    }

    @Test fun `different classes and distant objects receive separate track IDs`() {
        val tracker = DetectionTracker()
        val first = tracker.update(listOf(ObjectBox("hydrant", .9f, .10, .10, .20, .20)), 1000).single()
        val distant = tracker.update(listOf(ObjectBox("hydrant", .9f, .80, .80, .95, .95)), 1250)
            .single { it.fresh }
        val otherClass = tracker.update(listOf(ObjectBox("printer", .9f, .81, .80, .96, .95)), 1500)
            .single { it.fresh }

        assertNotEquals(first.trackId, distant.trackId)
        assertNotEquals(distant.trackId, otherClass.trackId)
    }

    @Test fun `expired track is not revived by a later matching detection`() {
        val tracker = DetectionTracker(maxAgeMs = 500)
        val first = tracker.update(listOf(ObjectBox("hydrant", .9f, .40, .30, .60, .60)), 1000).single()
        val replacement = tracker.update(listOf(ObjectBox("hydrant", .9f, .40, .30, .60, .60)), 1501).single()
        assertNotEquals(first.trackId, replacement.trackId)
    }
}
