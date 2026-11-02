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
