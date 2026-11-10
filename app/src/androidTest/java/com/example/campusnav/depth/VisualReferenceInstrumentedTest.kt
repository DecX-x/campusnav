package com.example.campusnav.depth

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VisualReferenceInstrumentedTest {
    @Test fun existingHydrantPhotoRunsOrbYoloAndB5Localization() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val map = MetricMap.parse(context.assets.open("b5_review/metric_orb_localization_draft.json").bufferedReader().use { it.readText() })
        val profiles = DepthSession.profiles(context.assets.open("object_depth/range_profiles.json").bufferedReader().use { it.readText() })
        val image = instrumentation.context.assets.open("visual_reference_test.jpg").use { BitmapFactory.decodeStream(it) }
        try {
            val frame = YoloDetector(context).use { it.detect(image) }
            val direction = VisualReferenceLocalizer(context).use { matcher ->
                val unfiltered = matcher.match(image, map)
                val filtered = matcher.match(image, map, "hydrant")
                assertEquals(unfiltered.heading!!, filtered.heading!!, 0.0)
                assertEquals("hydrant", B5OrbReferenceBindings.landmarkId(filtered.referenceId))
                assertNull(matcher.match(image, map, "unknown").heading)
                val baseline = mutableListOf<Long>(); val restricted = mutableListOf<Long>()
                repeat(3) {
                    var start = android.os.SystemClock.elapsedRealtime(); matcher.match(image, map); baseline += android.os.SystemClock.elapsedRealtime() - start
                    start = android.os.SystemClock.elapsedRealtime(); matcher.match(image, map, "hydrant"); restricted += android.os.SystemClock.elapsedRealtime() - start
                }
                android.util.Log.i("CampusNavORBTest", "same_fixture_unfiltered_ms=$baseline class_filtered_ms=$restricted")
                filtered
            }
            assertEquals("Foto uji seharusnya cocok dengan sesi hydrant", "hydrant", B5OrbReferenceBindings.landmarkId(direction.referenceId))
            val session = DepthSession(map, profiles)
            // One repeated fixture tests the state machine only, not live motion or field accuracy.
            val result = listOf(1000L, 1500L, 2000L).map { LiveVisualPipeline.evaluate(session, map, profiles, frame, direction, it, true) }.last()
            assertEquals("B5 gagal mengikat ORB dan YOLO: ${result.observation.message}", "hydrant", result.landmarkId)
            assertNotNull("B5 belum menghasilkan estimasi dari foto fixture: ${result.observation.message}", result.observation.pose)
            assertEquals("visual_reference", result.observation.pose!!.method)
        } finally { image.recycle() }
    }

    @Test fun tableReferenceTimingAndDirection() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val map = MetricMap.parse(context.assets.open("object_depth/map.json").bufferedReader().use { it.readText() })
        val image = instrumentation.context.assets.open("visual_reference_meja.jpg").use { BitmapFactory.decodeStream(it) }
        try {
            val start = android.os.SystemClock.elapsedRealtime()
            VisualReferenceLocalizer(context).use { matcher ->
                val loaded = android.os.SystemClock.elapsedRealtime()
                val known = matcher.match(image, map)
                val elapsed = android.os.SystemClock.elapsedRealtime() - loaded
                println("Meja reference: init=${loaded - start}ms, match=${elapsed}ms, result=${known.message}")
                assertEquals(90.0, known.heading!!, 0.0)
                val b5 = MetricMap.parse(context.assets.open("b5_review/metric_orb_localization_draft.json").bufferedReader().use { it.readText() })
                val b5Match = matcher.match(image, b5)
                assertEquals(90.0, b5Match.heading!!, 0.0)
                assertEquals("meja1", B5OrbReferenceBindings.landmarkId(b5Match.referenceId))
            }
        } finally { image.recycle() }
    }

    @Test fun blankAndKnownReferenceAreHandledWithoutSensor() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val map = MetricMap.parse(context.assets.open("object_depth/map.json").bufferedReader().use { it.readText() })
        val blank = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)
        val image = InstrumentationRegistry.getInstrumentation().context.assets.open("visual_reference_test.jpg").use { BitmapFactory.decodeStream(it) }
        try {
            VisualReferenceLocalizer(context).use { matcher ->
                assertNull(matcher.match(blank, map).heading)
                val known = matcher.match(image, map)
                assertEquals(0.0, known.heading!!, 0.0)
                assertTrue(known.message.contains("asumsi"))
                assertNull(matcher.match(image, map.copy(name = "another map")).heading)
            }
        } finally { blank.recycle(); image.recycle() }
    }
}
