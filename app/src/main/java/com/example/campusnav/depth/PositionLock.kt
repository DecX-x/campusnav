package com.example.campusnav.depth

/** Historical snapshot for display or explicitly labelled simulation, never live navigation. */
data class LockedPosition(val position: MetricPoint, val landmarkId: String, val timeMs: Long,
    val referenceHeadingDegrees: Double? = null)

class PositionLock {
    var value: LockedPosition? = null
        private set

    fun observe(pose: PoseEstimate?, nowMs: Long): LockedPosition? {
        if (pose != null && pose.position.finite() && nowMs >= pose.timeMs &&
            nowMs - pose.timeMs <= 1800 && (value == null || pose.timeMs > value!!.timeMs)) {
            val referenceHeading = pose.headingDegrees.takeIf { pose.method == "visual_reference" && it.isFinite() }
            value = LockedPosition(pose.position, pose.landmarkId, pose.timeMs, referenceHeading)
        }
        return value
    }

    fun clear() { value = null }
}
