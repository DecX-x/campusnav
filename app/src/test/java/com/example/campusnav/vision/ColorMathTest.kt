package com.example.campusnav.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorMathTest {

    @Test
    fun `yuv black maps to rgb black`() {
        val rgb = ColorMath.yuvToRgb(0, 128, 128)
        assertEquals(0xFF000000.toInt(), rgb)
    }

    @Test
    fun `yuv white maps to rgb white`() {
        val rgb = ColorMath.yuvToRgb(255, 128, 128)
        assertEquals(0xFFFFFFFF.toInt(), rgb)
    }

    @Test
    fun `red channel extracted correctly`() {
        val rgb = ColorMath.yuvToRgb(76, 84, 255)
        val r = rgb ushr 16 and 0xFF
        assertTrue("red should dominate, got $r", r > 200)
    }

    @Test
    fun `resize bilinear same size returns identity`() {
        val src = intArrayOf(1, 2, 3, 4)
        val out = ColorMath.resizeBilinear(src, 2, 2, 2, 2)
        assertEquals(src.toList(), out.toList())
    }

    @Test
    fun `resize bilinear upscales to correct dimensions`() {
        val src = IntArray(4) { 0xFF808080.toInt() }
        val out = ColorMath.resizeBilinear(src, 2, 2, 224, 224)
        assertEquals(224 * 224, out.size)
        assertTrue("upscaled pixels should stay gray", out.all { it == 0xFF808080.toInt() })
    }

    @Test
    fun `resize bilinear downscales to correct dimensions`() {
        val src = IntArray(640 * 480) { 0xFF808080.toInt() }
        val out = ColorMath.resizeBilinear(src, 640, 480, 224, 224)
        assertEquals(224 * 224, out.size)
    }

    @Test
    fun `resize bilinear reuses caller destination`() {
        val src = IntArray(4) { 0xFF808080.toInt() }
        val destination = IntArray(16)
        val out = ColorMath.resizeBilinear(src, 2, 2, 4, 4, destination)
        assertTrue(out === destination)
        assertTrue(out.all { it == 0xFF808080.toInt() })
    }

    @Test
    fun `blend channel is weighted average at midpoint`() {
        val mid = ColorMath.blendChannel(0, 100, 0, 100, 0.5f, 0.5f)
        assertEquals(50, mid)
    }

    @Test
    fun `camera rotation maps upright corners to source coordinates`() {
        val point = FloatArray(2)
        ColorMath.mapOrientedToSource(0f, 0f, 4, 7, 2, 3, 90, point)
        assertEquals(4f, point[0])
        assertEquals(9f, point[1])

        ColorMath.mapOrientedToSource(2f, 1f, 4, 7, 2, 3, 90, point)
        assertEquals(5f, point[0])
        assertEquals(7f, point[1])

        ColorMath.mapOrientedToSource(0f, 0f, 4, 7, 2, 3, 270, point)
        assertEquals(5f, point[0])
        assertEquals(7f, point[1])
    }
}
