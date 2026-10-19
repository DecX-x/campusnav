package com.example.campusnav.depth

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class PhotoInputDiagnosticsTest {
    private fun map() = MetricMap.parse(listOf(File("src/main/assets/object_depth/map.json"), File("app/src/main/assets/object_depth/map.json")).first { it.isFile }.readText())
    private val profile = RangeProfile("meja", "height", .8, .1, .5, 1.0, 8.0)
    private val boxes = listOf(ObjectBox("meja", .89f, .4, .3, .6, .5))
    @Test fun `missing heading and 9 by 16 input both explain why 3 by 4 desk calibration cannot localize`() {
        val issues = PhotoInputDiagnostics.issues(map(), listOf(profile), boxes, 720, 1280, null, null, 60.0, true)
        assertTrue(issues.any { it.contains("PADA FOTO belum diisi") })
        assertTrue(issues.any { it.contains("9:16") && it.contains("3:4") && it.contains("Jangan stretch") })
        assertNull(PhotoNavigationTest.evaluate(map(), listOf(profile), boxes, 720, 1280, null, "A", null, 60.0, true).observation.pose)
    }
    @Test fun `correct ratio and known heading do not manufacture a prerequisite error`() {
        assertTrue(PhotoInputDiagnostics.issues(map(), listOf(profile), boxes, 480, 640, null, 90.0, 60.0, true).isEmpty())
    }
    @Test fun `invalid FOV is explained separately from missing camera heading`() {
        val issues = PhotoInputDiagnostics.issues(map(), listOf(profile), boxes, 480, 640, null, null, Double.NaN, true)
        assertTrue(issues.any { it.contains("FOV") }); assertTrue(issues.any { it.contains("arah", ignoreCase = true) })
    }
}
