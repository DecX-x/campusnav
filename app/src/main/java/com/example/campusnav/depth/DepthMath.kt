package com.example.campusnav.depth

import kotlin.math.*

data class MetricPoint(val x: Double, val y: Double) {
    fun distance(other: MetricPoint) = hypot(x - other.x, y - other.y)
    fun finite() = x.isFinite() && y.isFinite()
}

/** Bounding box in the original UPRIGHT camera image, not the letterboxed input. */
data class ObjectBox(val label: String, val confidence: Float, val left: Double, val top: Double, val right: Double, val bottom: Double,
    val trackId: Long? = null, val fresh: Boolean = true) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = (left + right) / 2
    val centerY get() = (top + bottom) / 2
    fun valid() = listOf(left, top, right, bottom).all { it.isFinite() && it in 0.0..1.0 } && width > 0 && height > 0 && confidence.isFinite() && confidence in 0f..1f
    fun clipped() = left <= .005 || top <= .005 || right >= .995 || bottom >= .995
}

data class RangeEstimate(val distanceM: Double, val extrapolated: Boolean)

data class RangeProfile(val label: String, val feature: String, val coefficient: Double,
    val minFeature: Double, val maxFeature: Double, val minDistanceM: Double, val maxDistanceM: Double,
    val validated: Boolean = false, val sourceAspectRatio: Double = .75,
    val referenceFocal35mm: Double? = null, val sensitivityErrorM: Double? = null) {
    /** Returns bounded empirical extrapolations with a flag; this does not make them calibrated. */
    fun estimateWithStatus(box: ObjectBox): RangeEstimate? {
        if (!box.fresh || !box.valid() || box.clipped() || box.label != label ||
            !coefficient.isFinite() || coefficient <= 0 ||
            !minFeature.isFinite() || !maxFeature.isFinite() || minFeature <= 0 || maxFeature < minFeature ||
            !minDistanceM.isFinite() || !maxDistanceM.isFinite() || minDistanceM <= 0 || maxDistanceM < minDistanceM) return null
        val value = when (feature) { "height" -> box.height; "width" -> box.width; "sqrt_area" -> sqrt(box.height * box.width); else -> return null }
        if (!value.isFinite() || value <= 0) return null
        val distance = coefficient / value
        // Extrapolate only within a shared safety envelope: 0.5× the nearest
        // measured distance through 2× the farthest. Beyond it, the estimate
        // becomes too unconstrained to turn into a map coordinate.
        if (!distance.isFinite() || distance !in minDistanceM * MIN_EXTRAPOLATION_FACTOR..maxDistanceM * MAX_EXTRAPOLATION_FACTOR) return null
        val extrapolated = value !in minFeature..maxFeature || distance !in minDistanceM..maxDistanceM
        return RangeEstimate(distance, extrapolated)
    }

    fun estimate(box: ObjectBox): Double? = estimateWithStatus(box)?.distanceM

    companion object {
        const val MIN_EXTRAPOLATION_FACTOR = .5
        const val MAX_EXTRAPOLATION_FACTOR = 2.0
    }
}

object DepthMath {
    /** Degrees counter-clockwise from map +X. Pixel-right bearing is clockwise. */
    fun normalize(degrees: Double): Double = ((degrees + 180) % 360 + 360) % 360 - 180
    /** User camera-yaw offset is right-positive; map heading is counter-clockwise. */
    fun headingAfterCameraYaw(baseMapHeadingDegrees: Double, cameraYawRightPositiveDegrees: Double): Double? {
        if (listOf(baseMapHeadingDegrees, cameraYawRightPositiveDegrees).any { !it.isFinite() }) return null
        return normalize(baseMapHeadingDegrees - cameraYawRightPositiveDegrees)
    }
    fun bearingDegrees(centerX: Double, horizontalFovDegrees: Double): Double? {
        if (!centerX.isFinite() || centerX !in 0.0..1.0 || !horizontalFovDegrees.isFinite() || horizontalFovDegrees !in 10.0..150.0) return null
        return Math.toDegrees(atan((centerX - .5) * 2 * tan(Math.toRadians(horizontalFovDegrees / 2))))
    }
    fun horizontalRange(slantM: Double, cameraHeightM: Double, landmarkCenterHeightM: Double): Double? {
        if (listOf(slantM, cameraHeightM, landmarkCenterHeightM).any { !it.isFinite() } || slantM <= 0 || cameraHeightM < 0 || landmarkCenterHeightM < 0) return null
        val square = slantM * slantM - (cameraHeightM - landmarkCenterHeightM).pow(2)
        return square.takeIf { it > 0 }?.let(::sqrt)
    }
    fun opticalDepth(physicalHeightM: Double, fyPx: Double, heightPx: Double): Double? {
        if (listOf(physicalHeightM, fyPx, heightPx).any { !it.isFinite() || it <= 0 }) return null
        return fyPx * physicalHeightM / heightPx
    }
    fun positionFromLandmark(landmark: MetricPoint, horizontalRangeM: Double, cameraMapHeadingDegrees: Double, rightBearingDegrees: Double): MetricPoint? {
        if (!landmark.finite() || listOf(horizontalRangeM, cameraMapHeadingDegrees, rightBearingDegrees).any { !it.isFinite() } || horizontalRangeM <= 0) return null
        val theta = Math.toRadians(cameraMapHeadingDegrees - rightBearingDegrees)
        return MetricPoint(landmark.x - horizontalRangeM * cos(theta), landmark.y - horizontalRangeM * sin(theta))
    }
    /** First-order sensitivity bound, not a statistically calibrated confidence interval. */
    fun sensitivityM(rangeM: Double, rangeErrorM: Double, headingErrorDegrees: Double): Double =
        hypot(rangeErrorM, rangeM * Math.toRadians(headingErrorDegrees))
}

/** Tested LiteRT export: [1,4+classes,anchors], xywh normalized to letterboxed input. */
object YoloBoxDecoder {
    fun decode(output: FloatArray, classes: List<String>, size: Int, anchors: Int,
        originalWidth: Int, originalHeight: Int, scale: Double, padLeft: Int, padTop: Int,
        confidence: Float = .35f, nmsIou: Double = .45): List<ObjectBox> {
        require(classes.isNotEmpty() && anchors>0 && size>0 && output.size == (classes.size + 4) * anchors && originalWidth > 0 && originalHeight > 0 && scale.isFinite() && scale > 0)
        val candidates = mutableListOf<ObjectBox>()
        for (a in 0 until anchors) {
            var best = 0
            for (c in classes.indices) if (output[(4 + c) * anchors + a] > output[(4 + best) * anchors + a]) best = c
            val score = output[(4 + best) * anchors + a]
            if (!score.isFinite() || score < confidence || score > 1f) continue
            val cx = output[a].toDouble()*size; val cy = output[anchors + a].toDouble()*size
            val w = output[2 * anchors + a].toDouble()*size; val h = output[3 * anchors + a].toDouble()*size
            if (listOf(cx,cy,w,h).any { !it.isFinite() } || w <= 0 || h <= 0 || w > size * 2 || h > size * 2) continue
            val box = ObjectBox(classes[best], score,
                (cx-w/2-padLeft)/scale/originalWidth,
                (cy-h/2-padTop)/scale/originalHeight,
                (cx+w/2-padLeft)/scale/originalWidth,
                (cy+h/2-padTop)/scale/originalHeight)
            // NMS must see the UNCLIPPED rectangles, as in the reference export.
            // Clipping first can change IoU and suppress distinct border proposals.
            candidates += box
        }
        val kept = mutableListOf<ObjectBox>()
        for (box in candidates.sortedByDescending { it.confidence }.take(1000)) {
            if (kept.none { it.label == box.label && iou(it, box) > nmsIou }) kept += box
            if (kept.size >= 30) break
        }
        return kept.map { it.copy(left=it.left.coerceIn(0.0,1.0),top=it.top.coerceIn(0.0,1.0),right=it.right.coerceIn(0.0,1.0),bottom=it.bottom.coerceIn(0.0,1.0)) }.filter { it.valid() }
    }
    fun iou(a: ObjectBox, b: ObjectBox): Double {
        val area = max(0.0, min(a.right,b.right)-max(a.left,b.left)) * max(0.0,min(a.bottom,b.bottom)-max(a.top,b.top))
        val union = a.width*a.height + b.width*b.height - area
        return if (union > 0) area / union else 0.0
    }
}
