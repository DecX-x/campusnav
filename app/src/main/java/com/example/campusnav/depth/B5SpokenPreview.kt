package com.example.campusnav.depth

import kotlin.math.abs

/** Spoken, static simulation only: reference heading is not measured camera orientation. */
object B5SpokenPreview {
    fun describe(route: MetricRoute, pose: PoseEstimate, strideM: Double): String {
        require(route.previewOnly)
        require(strideM.isFinite() && strideM in .1..1.99)
        val legs = route.walkingLegs(strideM)
        if (legs.isEmpty()) return "Titik awal berada di waypoint tujuan pada denah. Lokasi sebenarnya belum dipastikan."
        if (pose.method != "visual_reference" || !pose.headingDegrees.isFinite()) {
            return "Arah hadap tidak diketahui, jadi arah belok tidak tersedia."
        }
        return PhotoRouteGuidance.instructions(route, pose.headingDegrees, strideM).joinToString(" ")
    }

    fun describeCandidate(route: MetricRoute, candidate: CandidatePositions, strideM: Double): String {
        require(route.previewOnly)
        require(strideM.isFinite() && strideM in .1..1.99)
        val heading = requireNotNull(candidate.referenceHeadingDegrees).also { require(it.isFinite()) }
        val directions = if (route.walkingLegs(strideM).isEmpty()) "Titik pada denah dekat tujuan; lokasi belum dipastikan."
            else PhotoRouteGuidance.instructions(route, heading, strideM).joinToString(" ")
        return "Simulasi kandidat pertama, arah belum pasti. $directions"
    }

    fun describeSnapshot(route: MetricRoute, snapshot: CandidatePositions, strideM: Double, nowMs: Long): String {
        val saved = requireNotNull(candidateForSnapshot(snapshot, nowMs))
        return describeCandidate(route, saved, strideM).removePrefix("Simulasi kandidat pertama, arah belum pasti. ")
    }

    /** Missing frames do not invalidate a frozen simulation; newer contradictory observations do. */
    fun snapshotConflicts(origin: CandidatePositions, candidates: CandidatePositions?, pose: PoseEstimate?, nowMs: Long): Boolean {
        val newestCandidate = candidateForPreview(candidates, nowMs)?.takeIf { it.timeMs > origin.timeMs }
        val newestPose = pose?.takeIf { it.timeMs > origin.timeMs && nowMs >= it.timeMs && nowMs - it.timeMs <= 1800 }
        val latest = if (newestPose != null && (newestCandidate == null || newestPose.timeMs > newestCandidate.timeMs))
            CandidatePositions(listOf(newestPose.position), newestPose.timeMs, newestPose.headingDegrees, newestPose.landmarkId)
        else newestCandidate
        if (latest == null) return false
        return !candidateIsCurrent(origin, latest, nowMs)
    }

    fun candidateIsCurrent(origin: CandidatePositions, latest: CandidatePositions?, nowMs: Long): Boolean {
        val current = candidateForPreview(latest, nowMs) ?: return false
        val oldHeading = origin.referenceHeadingDegrees ?: return false
        if (!oldHeading.isFinite() || current.timeMs < origin.timeMs || origin.points.isEmpty() ||
            current.landmarkId != origin.landmarkId) return false
        return current.points.first().distance(origin.points.first()) < .5 &&
            abs(DepthMath.normalize(current.referenceHeadingDegrees!! - oldHeading)) < 30.0
    }

    /** A preview must stop if observation is lost or changes substantially. */
    fun isCurrent(origin: PoseEstimate, latest: PoseEstimate?, nowMs: Long): Boolean {
        if (latest == null || nowMs < latest.timeMs || nowMs - latest.timeMs > 1800 ||
            latest.timeMs < origin.timeMs || !latest.position.finite() || !origin.position.finite() ||
            latest.method != "visual_reference" || origin.method != "visual_reference" ||
            !latest.headingDegrees.isFinite() || !origin.headingDegrees.isFinite()) return false
        return latest.position.distance(origin.position) < .5 &&
            abs(DepthMath.normalize(latest.headingDegrees - origin.headingDegrees)) < 30.0
    }
}
