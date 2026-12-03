package com.example.campusnav.depth

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import org.json.JSONObject
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.calib3d.Calib3d
import org.opencv.core.*
import org.opencv.features2d.BFMatcher
import org.opencv.features2d.ORB
import org.opencv.imgproc.Imgproc
import java.io.Closeable
import kotlin.math.roundToInt

/** [ambiguous]: references with different headings matched equally well — a real conflict, not a mere miss. */
data class VisualDirection(val heading: Double?, val message: String, val referenceId: String? = null, val ambiguous: Boolean = false)

/** Explicit session-to-landmark binding; kursib binds to the separate "kursi B" key object (added 2026-11-12). */
object B5OrbReferenceBindings {
    fun landmarkId(referenceId: String?): String? = when (referenceId?.substringBefore('/')) {
        "hydrant1" -> "hydrant"
        "kursi1" -> "kursi1"
        "kursib" -> "kursib"
        "meja1" -> "meja1"
        "printer" -> "printer"
        "trashbin" -> "trahsbin"
        else -> null
    }
    fun detectorClass(referenceId: String?): String? = when (referenceId?.substringBefore('/')) {
        "hydrant1" -> "hydrant"
        "kursi1", "kursib" -> "kursi"
        "meja1" -> "meja"
        "printer" -> "printer"
        "trashbin" -> "trashbin"
        else -> null
    }
}

/** Reference heading is a hypothesis, not a measured query orientation or position. */
class VisualReferenceLocalizer(context: Context) : Closeable {
    private data class Reference(val id: String, val heading: Double, val points: List<Point>, val descriptors: Mat)
    private val orb: ORB
    private val refs: List<Reference>
    /** Only touched by the single visual worker thread that owns this localizer. */
    private var lastHitId: String? = null
    private val referenceMap = MetricMap.parse(context.assets.open("object_depth/map.json").bufferedReader().use { it.readText() })
    private val b5ReferenceMap = MetricMap.parse(context.assets.open("b5_review/metric_orb_localization_draft.json").bufferedReader().use { it.readText() })

    init {
        check(OpenCVLoader.initLocal()) { "OpenCV tidak tersedia pada perangkat ini" }
        orb = ORB.create(1800)
        // Android's asset packager expands .gz assets and removes the suffix.
        val json = context.assets.open("object_depth/visual_references.json")
            .bufferedReader().use { JSONObject(it.readText()) }
        val array = json.getJSONArray("references")
        refs = (0 until array.length()).map { index ->
            val entry = array.getJSONObject(index)
            val points = entry.getJSONArray("points")
            val bytes = Base64.decode(entry.getString("descriptors"), Base64.DEFAULT)
            require(points.length() >= 2 && bytes.size == points.length() * 32)
            val descriptors = Mat(points.length(), 32, CvType.CV_8U).apply { put(0, 0, bytes) }
            Reference(entry.getString("id"), entry.getDouble("heading"), (0 until points.length()).map { i ->
                val point = points.getJSONArray(i); Point(point.getDouble(0), point.getDouble(1))
            }, descriptors)
        }
    }

    fun match(bitmap: Bitmap, map: MetricMap, detectorClass: String? = null): VisualDirection {
        if (map != referenceMap && map != b5ReferenceMap) return VisualDirection(null, "Referensi visual hanya berlaku untuk denah bawaan yang sesuai, bukan denah yang berubah.")
        // Filter only after a unique YOLO class has been observed. Matching the
        // selected subset is faster but does not exclude a cross-class false match.
        val filtered = if (detectorClass == null) refs else refs.filter { B5OrbReferenceBindings.detectorClass(it.id) == detectorClass }
        if (filtered.isEmpty()) return VisualDirection(null, "Tidak ada referensi ORB untuk kelas objek ini.")
        // Speed-up without changing the result: try the last matched reference first. When every
        // candidate reference belongs to one session (one landmark, one heading), the heading-conflict
        // rule can never fire, so the first accepted reference already determines the output.
        val searchRefs = filtered.sortedByDescending { it.id == lastHitId }
        val singleSession = filtered.map { it.id.substringBefore('/') }.distinct().size == 1
        val rgba = Mat(); val gray = Mat(); val scaled = Mat(); val keypoints = MatOfKeyPoint(); val descriptors = Mat(); val empty = Mat()
        try {
            Utils.bitmapToMat(bitmap, rgba)
            Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
            val scale = minOf(1.0, 1024.0 / maxOf(bitmap.width, bitmap.height))
            if (scale < 1.0) Imgproc.resize(gray, scaled, Size((bitmap.width * scale).roundToInt().toDouble(), (bitmap.height * scale).roundToInt().toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
            else gray.copyTo(scaled)
            orb.detectAndCompute(scaled, empty, keypoints, descriptors)
            if (descriptors.rows() < 2) return VisualDirection(null, "Fitur visual tidak cukup.")
            val queryPoints = keypoints.toArray()
            val matcher = BFMatcher.create(Core.NORM_HAMMING, false)
            data class Hit(val ref: Reference, val count: Int)
            val hits = mutableListOf<Hit>()
            try {
                for (ref in searchRefs) {
                    val pairs = mutableListOf<MatOfDMatch>()
                    try {
                        matcher.knnMatch(descriptors, ref.descriptors, pairs, 2)
                        val good = pairs.mapNotNull { pair -> pair.toArray().let { m -> if (m.size == 2 && m[0].distance < .75 * m[1].distance) m[0] else null } }
                        if (good.size < 20) continue
                        val a = MatOfPoint2f(*good.map { queryPoints[it.queryIdx].pt }.toTypedArray())
                        val b = MatOfPoint2f(*good.map { ref.points[it.trainIdx] }.toTypedArray())
                        val mask = Mat()
                        try {
                            val homography = Calib3d.findHomography(a, b, Calib3d.RANSAC, 4.0, mask)
                            val inliers = if (mask.empty()) 0 else Core.countNonZero(mask)
                            homography.release()
                            if (inliers >= 20 && inliers.toDouble() / good.size >= .4) hits.add(Hit(ref, inliers))
                        } finally { a.release(); b.release(); mask.release() }
                    } finally { pairs.forEach { it.release() } }
                    if (singleSession && hits.isNotEmpty()) break
                }
            } finally { matcher.clear() }
            val best = hits.maxByOrNull { it.count } ?: return VisualDirection(null, "Tidak ada foto referensi yang cukup cocok.")
            if (hits.any { it.ref.heading != best.ref.heading && it.count >= .6 * best.count })
                return VisualDirection(null, "Referensi dengan arah berbeda sama-sama cocok.", ambiguous = true)
            lastHitId = best.ref.id
            return VisualDirection(best.ref.heading, "Referensi ${best.ref.id}: ${best.count} kecocokan${if (detectorClass != null) " dalam kelas $detectorClass" else ""}; arah hanya asumsi, bukan sensor atau arah terukur.", best.ref.id)
        } finally { rgba.release(); gray.release(); scaled.release(); keypoints.release(); descriptors.release(); empty.release() }
    }

    override fun close() { refs.forEach { it.descriptors.release() }; orb.clear() }
}

/** Same heuristic range perturbation screen used by the website; not a confidence interval. */
object VisualPoseGate {
    fun apply(result: DepthResult, map: MetricMap, profiles: List<RangeProfile>, direction: VisualDirection): DepthResult {
        if (direction.heading == null) return DepthResult(null, direction.message)
        val pose = result.pose ?: return result
        val item = map.items.singleOrNull { it.id == pose.landmarkId } ?: return DepthResult(null, "Landmark tidak tersedia.")
        val profile = profiles.singleOrNull { it.label == item.detectorClass.ifBlank { item.id } }
        val error = profile?.sensitivityErrorM
        if (error != null && item.position != null) {
            for (radius in listOf(pose.empiricalDistanceM - error, pose.empiricalDistanceM + error)) {
                val candidates = CorridorRangeSolver.candidates(map, item.position, radius, pose.headingDegrees)
                if (candidates.size != 1 || candidates[0].distance(pose.position) > 1.0)
                    return DepthResult(null, "Kandidat sangat sensitif terhadap perkiraan jarak; posisi belum pasti.", listOf(pose.position))
            }
        }
        return DepthResult(pose.copy(method = "visual_reference", assumptions = pose.assumptions + direction.message),
            "EKSPERIMEN tanpa sensor · ${direction.message} Posisi belum tervalidasi; bukan panduan berjalan.")
    }
}

data class LiveVisualResult(val observation: DepthResult, val landmarkId: String?, val referenceHeadingDegrees: Double? = null)

/** Shared by live CameraX and JVM replay tests. Detector and ORB run before this stage. */
object LiveVisualPipeline {
    fun evaluate(session: DepthSession, map: MetricMap, profiles: List<RangeProfile>, frame: DetectionFrame,
        direction: VisualDirection, timeMs: Long, requireBoundReference: Boolean = false): LiveVisualResult {
        if (direction.heading == null) {
            // A single ORB miss (blur, too few features) keeps the confirmation samples collected so
            // far; DepthSession still drops them after a 2 s gap or a landmark change. A heading
            // conflict between references is real ambiguity and still starts over.
            if (direction.ambiguous) session.reset()
            return LiveVisualResult(DepthResult(null, direction.message), null)
        }
        val bound = if (requireBoundReference) B5OrbReferenceBindings.landmarkId(direction.referenceId) else null
        val match = LandmarkAssociation.resolve(map, profiles, frame.boxes, null, true, restrictToId = bound)
        if (match.id == null) {
            session.reset()
            return LiveVisualResult(DepthResult(null, match.message), null)
        }
        if (requireBoundReference) {
            val expected = B5OrbReferenceBindings.landmarkId(direction.referenceId)
            if (expected == null || expected != match.id) {
                session.reset()
                return LiveVisualResult(DepthResult(null, "Referensi ORB dan objek B5 belum cocok atau belum dipetakan; posisi tidak ditebak."), null)
            }
        }
        val observed = session.update(frame.boxes, match.id, direction.heading, Double.NaN, timeMs, true,
            width = frame.width, height = frame.height, automaticGeometry = true)
        return LiveVisualResult(VisualPoseGate.apply(observed, map, profiles, direction), match.id, direction.heading)
    }
}
