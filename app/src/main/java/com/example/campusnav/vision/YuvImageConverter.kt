package com.example.campusnav.vision

import androidx.camera.core.ImageProxy

object YuvImageConverter {

    fun toRgb(image: ImageProxy): IntArray {
        val width = image.width
        val height = image.height

        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuffer = yPlane.buffer
        val uBuffer = uPlane.buffer
        val vBuffer = vPlane.buffer

        yBuffer.rewind()
        uBuffer.rewind()
        vBuffer.rewind()

        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        val uvRowStride = uPlane.rowStride
        val uvPixelStride = uPlane.pixelStride

        val rgb = IntArray(width * height)

        for (row in 0 until height) {
            val yOffset = row * yRowStride
            for (col in 0 until width) {
                val yIndex = yOffset + col * yPixelStride
                val y = if (yIndex < yBuffer.capacity()) yBuffer.get(yIndex).toInt() and 0xFF else 0

                val uvCol = col / 2
                val uvRow = row / 2
                val uIndex = uvRow * uvRowStride + uvCol * uvPixelStride
                val vIndex = uvRow * uvRowStride + uvCol * uvPixelStride

                val u = if (uIndex < uBuffer.capacity()) uBuffer.get(uIndex).toInt() and 0xFF else 128
                val v = if (vIndex < vBuffer.capacity()) vBuffer.get(vIndex).toInt() and 0xFF else 128

                rgb[row * width + col] = ColorMath.yuvToRgb(y, u, v)
            }
        }

        return rgb
    }

    fun yuvToRgb(y: Int, u: Int, v: Int): Int = ColorMath.yuvToRgb(y, u, v)
}
