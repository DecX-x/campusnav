package com.example.campusnav.depth

import org.json.JSONObject
import kotlin.math.abs

data class PoseEstimate(val position: MetricPoint, val timeMs: Long, val headingDegrees: Double,
    val empiricalDistanceM: Double, val landmarkId: String, val experimental: Boolean,
    val method: String = "range_bearing", val assumptions: List<String> = emptyList(),
    val rangeExtrapolated: Boolean = false)
/** Candidates are diagnostic only, never pose estimates or inputs to routing. */
data class DepthResult(val pose: PoseEstimate?, val message: String, val candidates: List<MetricPoint> = emptyList())

/** No unobservable single-range position, no nearest-landmark identity guessing. */
class DepthSession(private val map: MetricMap, private val profiles: List<RangeProfile>) {
    private val samples=ArrayDeque<PoseEstimate>()
    private var lastInstance: String?=null
    fun reset(){samples.clear();lastInstance=null}
    fun update(boxes: List<ObjectBox>, instanceId: String?, headingDegrees: Double?, horizontalFovDegrees: Double,
        timeMs: Long, experimental: Boolean, calibrationVerified: Boolean = false,
        width: Int = 0, height: Int = 0, automaticGeometry: Boolean = false): DepthResult {
        val observed=if(automaticGeometry && experimental)AutomaticCorridorLocalization.evaluate(map,profiles,boxes,width,height,instanceId,headingDegrees,timeMs)
            else evaluateSnapshot(boxes,instanceId,headingDegrees,horizontalFovDegrees,timeMs,experimental,calibrationVerified,width,height)
        val estimate=observed.pose ?: run { reset();return observed }
        if(lastInstance!=estimate.landmarkId || samples.lastOrNull()?.let { timeMs<=it.timeMs || timeMs-it.timeMs>2000 }==true)samples.clear()
        lastInstance=estimate.landmarkId
        samples.addLast(estimate)
        // Keep at least three observations and a sample spanning 800 ms, at
        // both fast and slow frame rates. Bound memory and very old samples.
        while(samples.size>3 && timeMs-samples[1].timeMs>=800)samples.removeFirst()
        while(samples.size>1 && timeMs-samples.first().timeMs>4000)samples.removeFirst()
        while(samples.size>256)samples.removeFirst()
        if(samples.size<3 || samples.last().timeMs-samples.first().timeMs<800)return DepthResult(null,"Konfirmasi posisi: tahan kamera stabil (${minOf(samples.size,3)}/3).")
        if(samples.any { it.position.distance(estimate.position)>.75 }) { samples.removeFirst();return DepthResult(null,"Posisi belum stabil; belum dipakai sebagai awal rute.") }
        return observed.copy(message=if(estimate.rangeExtrapolated)"EKSPERIMEN · jarak diekstrapolasi di luar rentang kalibrasi kelas ini; ketidakpastian lebih tinggi."
            else if(estimate.method=="corridor_centerline")"Estimasi di garis tengah koridor; bukan posisi 2D presisi terkalibrasi."
            else if(experimental)"ESTIMASI EKSPERIMEN · asumsi jarak horizontal, FOV dan identitas manual; bukan akurasi lapangan." else "Estimasi lokasi tersedia.")
    }
    /** Single-image diagnostic: no temporal confirmation is claimed or synthesized. */
    fun evaluateSnapshot(boxes: List<ObjectBox>, instanceId: String?, headingDegrees: Double?, horizontalFovDegrees: Double,
        timeMs: Long, experimental: Boolean, calibrationVerified: Boolean = false,
        width: Int = 0, height: Int = 0): DepthResult {
        fun fail(message:String)=DepthResult(null,message)
        if(timeMs<0)return fail("Waktu pengamatan tidak valid.")
        if(instanceId==null)return fail("Pilih landmark fisik yang sedang terlihat. Kelas YOLO saja tidak membuktikan identitas objek.")
        val landmark=map.items.singleOrNull { it.id==instanceId && it.type=="landmark" && it.position!=null }
            ?:return fail("Landmark belum memiliki koordinat pada denah.")
        if(!experimental && (!map.ready || !landmark.confirmed))return fail("Denah/landmark masih DRAFT. Konfirmasi pengukuran sebelum navigasi nyata.")
        // Current data does not establish horizontal-vs-optical-vs-slant semantics.
        if(!experimental && !calibrationVerified)return fail("Kalibrasi kamera, orientasi, dan definisi jarak belum tervalidasi.")
        if(headingDegrees==null || !headingDegrees.isFinite())return fail("Kalibrasikan arah kamera terhadap denah; jangan gunakan kompas sebagai utara denah tanpa alignment.")
        val detectorClass=landmark.detectorClass.ifBlank {
            if(experimental && profiles.any { it.label==landmark.id })landmark.id else ""
        }
        if(detectorClass.isEmpty())return fail("Kelas YOLO untuk landmark ini belum disetel pada denah.")
        val profile=profiles.singleOrNull { it.label==detectorClass }?:return fail("Fungsi jarak kelas $detectorClass belum tersedia.")
        if(width<=0 || height<=0 || !profile.sourceAspectRatio.isFinite() || abs(width.toDouble()/height-profile.sourceAspectRatio)>.02)
            return fail("Rasio kamera berbeda dari dataset kelas $detectorClass (${profile.sourceAspectRatio}). Pilih mode kamera yang sesuai dan kalibrasi FOV.")
        val matches=boxes.filter { it.fresh && it.label==detectorClass && it.valid() && it.confidence>=.35f }
        if(matches.size!=1)return fail(if(matches.isEmpty())"Objek $detectorClass belum terdeteksi dengan yakin." else "Lebih dari satu $detectorClass terlihat. Identitas landmark ambigu.")
        val box=matches.single()
        if(box.clipped())return fail("Objek terpotong di tepi gambar; jarak ditolak.")
        if(!experimental && !profile.validated)return fail("Fungsi jarak belum lulus validasi untuk lokalisasi.")
        val rangeEstimate=profile.estimateWithStatus(box)?:return fail("Ukuran bbox terlalu jauh di luar rentang kalibrasi kelas $detectorClass (${profile.minDistanceM}–${profile.maxDistanceM} m). Batas ekstrapolasi eksperimen juga terlampaui; mendekat/menjauh tanpa zoom.")
        if(rangeEstimate.extrapolated && !experimental)return fail("Ukuran bbox di luar rentang kalibrasi; ekstrapolasi hanya tersedia dalam mode eksperimen.")
        val range=rangeEstimate.distanceM
        val bearing=DepthMath.bearingDegrees(box.centerX,horizontalFovDegrees)?:return fail("FOV tidak valid.")
        val point=DepthMath.positionFromLandmark(landmark.position!!,range,headingDegrees,bearing)?:return fail("Koordinat tidak dapat dihitung.")
        if(map.corridorDistance(point)>1.5)return fail("Estimasi di luar jalur (>1,5 m). Periksa arah kamera, objek fisik, dan fungsi jarak.")
        val estimate=PoseEstimate(point,timeMs,headingDegrees,range,landmark.id,experimental,
            rangeExtrapolated=rangeEstimate.extrapolated)
        val note=if(rangeEstimate.extrapolated)" Jarak diekstrapolasi di luar rentang empiris; estimasi lebih tidak pasti." else ""
        return DepthResult(estimate,"Diagnostik satu gambar;$note belum membuktikan kestabilan live atau akurasi lapangan.")
    }
    companion object {
        fun profiles(text:String):List<RangeProfile> {
            val a=JSONObject(text).getJSONArray("profiles")
            return (0 until a.length()).map { i -> val o=a.getJSONObject(i)
                RangeProfile(o.getString("label"),o.getString("feature"),o.getDouble("coefficient"),
                    o.getDouble("minFeature"),o.getDouble("maxFeature"),o.getDouble("minDistanceM"),o.getDouble("maxDistanceM"),o.optBoolean("validatedForLocalization"),
                    o.optJSONArray("sourceAspectRatios")?.let { if(it.length()==1)it.getDouble(0) else Double.NaN }?:Double.NaN,
                    if(o.has("referenceFocal35mm") && !o.isNull("referenceFocal35mm"))o.getDouble("referenceFocal35mm") else null,
                    o.optJSONObject("featureSelectionLooMaeM")?.optDouble(o.getString("feature"))?.takeIf { it.isFinite() && it > 0 }) }
        }
    }
}
