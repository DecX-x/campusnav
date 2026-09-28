package com.example.campusnav.vision

object ColorMath {

    /** Maps an upright-orientation sample coordinate back into the raw camera crop. */
    fun mapOrientedToSource(
        x: Float,
        y: Float,
        cropLeft: Int,
        cropTop: Int,
        cropWidth: Int,
        cropHeight: Int,
        rotationDegrees: Int,
        out: FloatArray,
    ) {
        require(out.size >= 2)
        when (((rotationDegrees % 360) + 360) % 360) {
            90 -> {
                out[0] = cropLeft + y
                out[1] = cropTop + cropHeight - 1 - x
            }
            180 -> {
                out[0] = cropLeft + cropWidth - 1 - x
                out[1] = cropTop + cropHeight - 1 - y
            }
            270 -> {
                out[0] = cropLeft + cropWidth - 1 - y
                out[1] = cropTop + x
            }
            else -> {
                out[0] = cropLeft + x
                out[1] = cropTop + y
            }
        }
    }

    fun yuvToRgb(y: Int, u: Int, v: Int): Int {
        var r = (y + 1.402 * (v - 128)).toInt()
        var g = (y - 0.344 * (u - 128) - 0.714 * (v - 128)).toInt()
        var b = (y + 1.772 * (u - 128)).toInt()

        r = r.coerceIn(0, 255)
        g = g.coerceIn(0, 255)
        b = b.coerceIn(0, 255)

        return 0xFF000000.toInt() or (r shl 16) or (g shl 8) or b
    }

    fun resizeBilinear(src: IntArray, srcW: Int, srcH: Int, dstW: Int, dstH: Int): IntArray {
        if (srcW == dstW && srcH == dstH) return src

        return resizeBilinear(src, srcW, srcH, dstW, dstH, IntArray(dstW * dstH))
    }

    /** Reuses a caller-provided destination buffer for repeated frame resizing. */
    fun resizeBilinear(
        src: IntArray,
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int,
        dst: IntArray
    ): IntArray {
        require(src.size >= srcW * srcH) { "RGB source buffer is smaller than its dimensions." }
        require(dst.size >= dstW * dstH) { "RGB destination buffer is smaller than its dimensions." }
        if (srcW == dstW && srcH == dstH) {
            src.copyInto(dst, endIndex = dstW * dstH)
            return dst
        }

        val xRatio = (srcW - 1).toFloat() / (dstW - 1).coerceAtLeast(1)
        val yRatio = (srcH - 1).toFloat() / (dstH - 1).coerceAtLeast(1)

        for (y in 0 until dstH) {
            val srcY = y * yRatio
            val y0 = srcY.toInt()
            val y1 = (y0 + 1).coerceAtMost(srcH - 1)
            val yFrac = srcY - y0

            for (x in 0 until dstW) {
                val srcX = x * xRatio
                val x0 = srcX.toInt()
                val x1 = (x0 + 1).coerceAtMost(srcW - 1)
                val xFrac = srcX - x0

                val p00 = src[y0 * srcW + x0]
                val p01 = src[y0 * srcW + x1]
                val p10 = src[y1 * srcW + x0]
                val p11 = src[y1 * srcW + x1]

                dst[y * dstW + x] = bilinearBlend(p00, p01, p10, p11, xFrac, yFrac)
            }
        }

        return dst
    }

    fun bilinearBlend(p00: Int, p01: Int, p10: Int, p11: Int, xFrac: Float, yFrac: Float): Int {
        val r = blendChannel(
            p00 ushr 16 and 0xFF,
            p01 ushr 16 and 0xFF,
            p10 ushr 16 and 0xFF,
            p11 ushr 16 and 0xFF,
            xFrac,
            yFrac
        )
        val g = blendChannel(
            p00 ushr 8 and 0xFF,
            p01 ushr 8 and 0xFF,
            p10 ushr 8 and 0xFF,
            p11 ushr 8 and 0xFF,
            xFrac,
            yFrac
        )
        val b = blendChannel(p00 and 0xFF, p01 and 0xFF, p10 and 0xFF, p11 and 0xFF, xFrac, yFrac)
        return 0xFF000000.toInt() or (r shl 16) or (g shl 8) or b
    }

    fun blendChannel(c00: Int, c01: Int, c10: Int, c11: Int, xFrac: Float, yFrac: Float): Int {
        val top = c00 + (c01 - c00) * xFrac
        val bottom = c10 + (c11 - c10) * xFrac
        return (top + (bottom - top) * yFrac).toInt()
    }
}
