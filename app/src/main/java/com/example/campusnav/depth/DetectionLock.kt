package com.example.campusnav.depth

/** Display-only snapshot; never a current observation or a navigation pose. */
data class LockedDetection(val label: String, val confidence: Float, val trackId: Long?, val timeMs: Long)

class DetectionLock {
    var value: LockedDetection? = null
        private set

    fun observe(boxes: List<ObjectBox>, timeMs: Long): LockedDetection? {
        if (value == null) {
            boxes.asSequence().filter { it.fresh && it.valid() }
                .maxByOrNull { it.confidence }
                ?.let { value = LockedDetection(it.label, it.confidence, it.trackId, timeMs) }
        }
        return value
    }

    fun clear() { value = null }
}
