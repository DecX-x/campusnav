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
