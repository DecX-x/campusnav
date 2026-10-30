package com.example.campusnav.ui

import com.example.campusnav.depth.ObjectBox
import org.junit.Assert.*
import org.junit.Test

class CameraPreviewTransformTest {
    @Test fun `portrait image fills a taller phone viewport by centered crop`() {
        val transform = CameraPreviewTransform.fillCenter(360, 640, 360f, 800f)!!
        assertEquals(1.25f, transform.scale, 1e-6f)
        assertEquals(-45f, transform.offsetX, 1e-4f)
        assertEquals(0f, transform.offsetY, 1e-4f)
        val rect = transform.map(ObjectBox("hydrant", .9f, .4, .4, .6, .6))
        assertEquals(180f, (rect.left + rect.right) / 2f, 1e-4f)
        assertEquals(400f, (rect.top + rect.bottom) / 2f, 1e-4f)
    }

    @Test fun `four by three source crops equally on both sides on portrait screen`() {
        val transform = CameraPreviewTransform.fillCenter(480, 640, 360f, 800f)!!
        assertEquals(1.25f, transform.scale, 1e-6f)
        assertEquals(-120f, transform.offsetX, 1e-4f)
        assertEquals(0f, transform.offsetY, 1e-4f)
        val center = transform.map(ObjectBox("chair", .9f, .5, .5, .5, .5))
        assertEquals(180f, center.left, 1e-4f)
        assertEquals(400f, center.top, 1e-4f)
    }

    @Test fun `invalid dimensions return no preview transform`() {
        assertNull(CameraPreviewTransform.fillCenter(0, 640, 360f, 800f))
        assertNull(CameraPreviewTransform.fillCenter(480, 640, 0f, 800f))
    }
}
