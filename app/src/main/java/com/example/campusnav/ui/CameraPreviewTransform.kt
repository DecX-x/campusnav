package com.example.campusnav.ui

import com.example.campusnav.depth.ObjectBox
import kotlin.math.max

data class PreviewBoxRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
}

/** Pixel mapping for PreviewView.ScaleType.FILL_CENTER / ContentScale.Crop. */
class CameraPreviewTransform private constructor(
    private val sourceWidth: Float,
    private val sourceHeight: Float,
    val scale: Float,
    val offsetX: Float,
    val offsetY: Float,
) {
    fun map(box: ObjectBox): PreviewBoxRect = PreviewBoxRect(
        left = offsetX + (box.left.toFloat() * sourceWidth) * scale,
        top = offsetY + (box.top.toFloat() * sourceHeight) * scale,
        right = offsetX + (box.right.toFloat() * sourceWidth) * scale,
        bottom = offsetY + (box.bottom.toFloat() * sourceHeight) * scale,
    )

    companion object {
        fun fillCenter(sourceWidth: Int, sourceHeight: Int, viewWidth: Float, viewHeight: Float): CameraPreviewTransform? {
            if (sourceWidth <= 0 || sourceHeight <= 0 || !viewWidth.isFinite() || !viewHeight.isFinite() ||
                viewWidth <= 0f || viewHeight <= 0f) return null
            val sourceW = sourceWidth.toFloat()
            val sourceH = sourceHeight.toFloat()
            val scale = max(viewWidth / sourceW, viewHeight / sourceH)
            return CameraPreviewTransform(sourceW, sourceH, scale,
                (viewWidth - sourceW * scale) / 2f,
                (viewHeight - sourceH * scale) / 2f)
        }
    }
}
