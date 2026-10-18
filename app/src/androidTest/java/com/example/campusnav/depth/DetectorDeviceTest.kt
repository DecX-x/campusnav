package com.example.campusnav.depth

import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Must run on an actual ARM64 device; compilation alone is NOT a passing device test. */
@RunWith(AndroidJUnit4::class)
class DetectorDeviceTest {
    @Test fun trainedYoloRunsInAndroidAndReturnsOriginalImageBoxes() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val bitmap=instrumentation.context.assets.open("object_depth_smoke.jpg").use { BitmapFactory.decodeStream(it) }
        assertNotNull(bitmap)
        YoloDetector(instrumentation.targetContext).use { detector ->
            val result=detector.detect(bitmap)
            assertEquals(480,result.width);assertEquals(640,result.height)
            val hydrant=result.boxes.filter { it.label=="hydrant" }.maxByOrNull { it.confidence }
            assertNotNull("Expected known hydrant fixture from training set (smoke only)",hydrant)
            assertTrue(hydrant!!.valid())
            assertTrue(hydrant.confidence>=.35f)
        }
        bitmap.recycle()
    }
}
