package com.example.campusnav.depth

/** Historical snapshot for display or explicitly labelled simulation, never live navigation. */
data class LockedPosition(val position: MetricPoint, val landmarkId: String, val timeMs: Long,
    val referenceHeadingDegrees: Double? = null)

/** Display-only: retained positions never acquire the live/fresh label. */
data class PositionDisplay(val position: MetricPoint, val isLive: Boolean, val ageMs: Long)

/** Ephemeral hypotheses, never converted into a live PoseEstimate. */
data class CandidatePositions(val points: List<MetricPoint>, val timeMs: Long,
    val referenceHeadingDegrees: Double? = null, val landmarkId: String? = null)
fun freshCandidatePositions(value: CandidatePositions?, nowMs: Long): CandidatePositions? = value?.takeIf {
    nowMs >= it.timeMs && nowMs - it.timeMs <= 1800 && it.points.isNotEmpty() && it.points.all(MetricPoint::finite)
}

/** Candidate #1 is a user-requested assumption for simulation only. */
fun candidateForPreview(value: CandidatePositions?, nowMs: Long): CandidatePositions? =
    freshCandidatePositions(value, nowMs)?.takeIf {
        it.referenceHeadingDegrees?.isFinite() == true && !it.landmarkId.isNullOrBlank()
    }

/** Historical snapshots are allowed only for explicitly labelled static previews. */
fun candidateForSnapshot(value: CandidatePositions?, nowMs: Long): CandidatePositions? = value?.takeIf {
    nowMs >= it.timeMs && it.points.isNotEmpty() && it.points.all(MetricPoint::finite) &&
        it.referenceHeadingDegrees?.isFinite() == true && !it.landmarkId.isNullOrBlank()
}

class CandidateLock {
    var value: CandidatePositions? = null
        private set
    fun observe(candidate: CandidatePositions?, nowMs: Long): CandidatePositions? {
        val fresh = candidateForPreview(candidate, nowMs)
        if (fresh != null && (value == null || fresh.timeMs > value!!.timeMs))
            value = fresh.copy(points = fresh.points.toList())
        return value
    }
    fun clear() { value = null }
}

fun latestPreviewSnapshot(candidate: CandidatePositions?, position: LockedPosition?, nowMs: Long): CandidatePositions? {
    val savedPosition = position?.let { CandidatePositions(listOf(it.position), it.timeMs, it.referenceHeadingDegrees, it.landmarkId) }
    return listOfNotNull(candidateForSnapshot(candidate, nowMs), candidateForSnapshot(savedPosition, nowMs)).maxByOrNull { it.timeMs }
}

fun positionForDisplay(pose: PoseEstimate?, last: LockedPosition?, nowMs: Long): PositionDisplay? {
    if (pose != null && pose.position.finite() && nowMs >= pose.timeMs && nowMs - pose.timeMs <= 1800)
        return PositionDisplay(pose.position, true, nowMs - pose.timeMs)
    if (last != null && last.position.finite() && nowMs >= last.timeMs)
        return PositionDisplay(last.position, false, nowMs - last.timeMs)
    return null
}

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
