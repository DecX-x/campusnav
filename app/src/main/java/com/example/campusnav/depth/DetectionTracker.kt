package com.example.campusnav.depth

import kotlin.math.hypot

/** Lightweight class-aware IoU/center association with EMA box smoothing. */
class DetectionTracker(
    private val maxAgeMs: Long = 650,
    private val alpha: Double = .55,
    private val minIou: Double = .05,
    private val maxCenterDelta: Double = .16,
) {
    private data class Track(var id: Long, var box: ObjectBox, var seenAt: Long)
    private val tracks = mutableListOf<Track>()
    private var nextId = 1L

    init {
        require(maxAgeMs >= 0)
        require(alpha in 0.0..1.0)
        require(minIou in 0.0..1.0)
        require(maxCenterDelta.isFinite() && maxCenterDelta >= 0.0)
    }

    fun reset() { tracks.clear(); nextId = 1L }

    fun update(detections: List<ObjectBox>, nowMs: Long): List<ObjectBox> {
        require(nowMs >= 0)
        if (tracks.any { nowMs < it.seenAt }) reset()
        // Expired tracks must not be revived by a later, spatially similar detection.
        tracks.removeAll { nowMs - it.seenAt > maxAgeMs }
        val available = tracks.indices.toMutableSet()
        val fresh = mutableListOf<ObjectBox>()
        for (detection in detections.filter { it.fresh && it.valid() }.sortedByDescending { it.confidence }) {
            val choice = available.mapNotNull { index ->
                val previous = tracks[index].box
                if (previous.label != detection.label) null else {
                    val overlap = YoloBoxDecoder.iou(previous, detection)
                    val center = hypot(previous.centerX - detection.centerX, previous.centerY - detection.centerY)
                    if (overlap < minIou && center > maxCenterDelta) null else Triple(index, overlap, center)
                }
            }.minWithOrNull(compareByDescending<Triple<Int,Double,Double>> { it.second }.thenBy { it.third })
            if (choice == null) {
                val tracked = detection.copy(trackId = nextId++, fresh = true)
                tracks += Track(tracked.trackId!!, tracked, nowMs); fresh += tracked
            } else {
                val index = choice.first; available.remove(index)
                val track = tracks[index]
                fun blend(old: Double, new: Double) = old * (1-alpha) + new * alpha
                val smooth = detection.copy(
                    confidence = (track.box.confidence * (1-alpha) + detection.confidence * alpha).toFloat(),
                    left = blend(track.box.left,detection.left), top = blend(track.box.top,detection.top),
                    right = blend(track.box.right,detection.right), bottom = blend(track.box.bottom,detection.bottom),
                    trackId = track.id, fresh = true)
                track.box = smooth; track.seenAt = nowMs; fresh += smooth
            }
        }
        val ghosts = tracks.filter { nowMs > it.seenAt && nowMs - it.seenAt <= maxAgeMs }
            .map { it.box.copy(confidence = it.box.confidence * .8f, fresh = false) }
        return (fresh + ghosts).sortedByDescending { it.confidence }
    }
}
