package com.example.campusnav.depth

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class OrbMissToleranceTest {
    private fun asset(path: String) = listOf(File("src/main/assets/$path"), File("app/src/main/assets/$path")).first { it.isFile }.readText()
    private val map = MetricMap.parse(asset("b5_review/metric_orb_localization_draft.json"))
    private val profiles = DepthSession.profiles(asset("object_depth/range_profiles.json"))
    private val frame = DetectionFrame(listOf(ObjectBox("meja", .9f, .275, .275, .725, .725)), 480, 640, 0)
    private val pass = VisualDirection(90.0, "reference hypothesis", "meja1/frames/frame_000000.jpg")
    private val miss = VisualDirection(null, "Tidak ada foto referensi yang cukup cocok.")
    private val conflict = VisualDirection(null, "Referensi dengan arah berbeda sama-sama cocok.", ambiguous = true)

    private fun run(steps: List<Pair<Long, VisualDirection>>): List<LiveVisualResult> {
        val session = DepthSession(map, profiles)
        return steps.map { (t, d) -> LiveVisualPipeline.evaluate(session, map, profiles, frame, d, t, true) }
    }

    @Test fun `fixture produces confirmation samples`() {
        val r = run(listOf(1000L to pass, 1400L to pass))
        assertTrue(r.last().observation.message, r.last().observation.message.contains("(2/3)"))
    }

    @Test fun `single ORB miss keeps collected samples`() {
        val withMiss = run(listOf(1000L to pass, 1400L to miss, 1800L to pass, 2200L to pass))
        val without = run(listOf(1000L to pass, 1800L to pass, 2200L to pass))
        assertNull(withMiss[1].observation.pose)
        assertNotNull(without.last().observation.message, without.last().observation.pose)  // 3/3 over 1.2 s
        assertEquals(without.last().observation, withMiss.last().observation)
        assertEquals(without.last().landmarkId, withMiss.last().landmarkId)
    }

    @Test fun `heading conflict still restarts confirmation`() {
        val r = run(listOf(1000L to pass, 1400L to conflict, 1800L to pass))
        assertTrue(r.last().observation.message, r.last().observation.message.contains("(1/3)"))
    }

    @Test fun `gap above two seconds still restarts confirmation`() {
        val r = run(listOf(1000L to pass, 1400L to miss, 3500L to pass))
        assertTrue(r.last().observation.message, r.last().observation.message.contains("(1/3)"))
    }
}
