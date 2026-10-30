package com.example.campusnav.depth

import kotlin.math.*

data class NormalizedRangeInput(val box: ObjectBox, val assumptions: List<String>)

/** Explicit experiment crop model. Never stretches pixels or silently marks calibration verified. */
object RangeImageNormalization {
    fun normalize(box: ObjectBox, profile: RangeProfile, width: Int, height: Int,
        focal35mm: Double? = null, digitalZoom: Double? = null): NormalizedRangeInput? {
        if (!box.valid() || box.clipped() || width <= 0 || height <= 0 ||
            !profile.sourceAspectRatio.isFinite() || profile.sourceAspectRatio <= 0) return null
        val aspect = width.toDouble() / height
        val reference = profile.sourceAspectRatio
        val notes = mutableListOf("Jarak dianggap horizontal; kamera diproyeksikan ke garis tengah jalur.")
        var sx = 1.0; var sy = 1.0
        if (abs(aspect - reference) > .02) {
            if (aspect < reference) sx = aspect / reference else sy = reference / aspect
            notes += "Rasio disesuaikan dengan asumsi center-crop dari mode kalibrasi, bukan resize/stretch. Crop sebenarnya belum diverifikasi."
        }
        val focalScale = if (focal35mm != null && profile.referenceFocal35mm != null) {
            if (!focal35mm.isFinite() || focal35mm <= 0 || profile.referenceFocal35mm <= 0) return null
            notes += "Skala lensa diestimasi dari EXIF ekuivalen 35 mm."
            focal35mm / profile.referenceFocal35mm
        } else {
            notes += "Metadata lensa tidak lengkap: diasumsikan lensa yang sama dengan kalibrasi."
            1.0
        }
        if (digitalZoom != null && (!digitalZoom.isFinite() || digitalZoom < 1.0)) return null
        val zoom = digitalZoom ?: 1.0
        if (digitalZoom == null) notes += "Zoom tidak tercatat: diasumsikan 1×."
        if (zoom != 1.0) notes += "Digital zoom dikoreksi dari EXIF."
        val scale = focalScale * zoom
        if (scale !in .1..20.0) return null
        fun x(value: Double) = .5 + (value - .5) * sx / scale
        fun y(value: Double) = .5 + (value - .5) * sy / scale
        val normalized = box.copy(left=x(box.left),right=x(box.right),top=y(box.top),bottom=y(box.bottom))
        if (!normalized.valid() || normalized.clipped()) return null
        return NormalizedRangeInput(normalized, notes)
    }
}

/** Solve circle–edge intersections, then keep positions for which the landmark is in front. */
object CorridorRangeSolver {
    fun candidates(map: MetricMap, landmark: MetricPoint, horizontalRange: Double, heading: Double): List<MetricPoint> {
        if (!landmark.finite() || !horizontalRange.isFinite() || horizontalRange <= 0 || !heading.isFinite()) return emptyList()
        val theta = Math.toRadians(heading)
        val forwardX = cos(theta); val forwardY = sin(theta)
        val nodes = map.nodes.associate { it.id to it.point }
        val output = mutableListOf<MetricPoint>()
        for (edge in map.edges) {
            val a = nodes[edge.from] ?: continue; val b = nodes[edge.to] ?: continue
            val dx=b.x-a.x;val dy=b.y-a.y;val ax=a.x-landmark.x;val ay=a.y-landmark.y
            val aa=dx*dx+dy*dy
            if(aa<=1e-12)continue
            val bb=2*(ax*dx+ay*dy);val cc=ax*ax+ay*ay-horizontalRange*horizontalRange
            val discriminant=bb*bb-4*aa*cc
            if(discriminant < -1e-8)continue
            val root=sqrt(maxOf(0.0,discriminant))
            for(t in listOf((-bb-root)/(2*aa),(-bb+root)/(2*aa))) {
                if(t < -1e-8 || t > 1+1e-8)continue
                val p=MetricPoint(a.x+t.coerceIn(0.0,1.0)*dx,a.y+t.coerceIn(0.0,1.0)*dy)
                val towardX=landmark.x-p.x;val towardY=landmark.y-p.y
                // A perspective camera cannot see a landmark behind its optical axis.
                if((towardX*forwardX+towardY*forwardY)/horizontalRange<=1e-6)continue
                if(output.none { it.distance(p)<1e-5 })output+=p
            }
        }
        return output
    }
}

object AutomaticCorridorLocalization {
    fun evaluate(map: MetricMap, profiles: List<RangeProfile>, boxes: List<ObjectBox>, width: Int, height: Int,
        landmarkId: String?, heading: Double?, timeMs: Long, focal35mm: Double? = null, digitalZoom: Double? = null): DepthResult {
        fun fail(reason: String)=DepthResult(null,reason)
        if(timeMs<0)return fail("Waktu pengamatan tidak valid.")
        if(heading==null || !heading.isFinite())return fail("Pilih arah kamera saat foto diambil: kanan, atas, kiri, atau bawah pada denah.")
        val match=LandmarkAssociation.resolve(map,profiles,boxes,landmarkId,true)
        if(match.id==null)return fail(match.message)
        val item=map.items.singleOrNull { it.id==match.id && it.position!=null }?:return fail("Landmark belum memiliki koordinat.")
        val label=item.detectorClass.ifBlank { item.id }
        val profile=profiles.singleOrNull { it.label==label }?:return fail("Fungsi jarak $label belum tersedia.")
        val observations=boxes.filter { it.fresh && it.label==label && it.valid() && it.confidence>=.35f }
        if(observations.size!=1)return fail("Objek sekelas ambigu atau belum terdeteksi; koordinat tidak ditebak.")
        val normalized=RangeImageNormalization.normalize(observations.single(),profile,width,height,focal35mm,digitalZoom)
            ?:return fail("Bbox terpotong atau metadata gambar tidak valid. Gunakan objek yang terlihat utuh.")
        val rangeEstimate=profile.estimateWithStatus(normalized.box)
            ?:return fail("Ukuran objek terlalu jauh di luar rentang jarak data $label (${profile.minDistanceM}–${profile.maxDistanceM} m) dan batas ekstrapolasi aman. Ambil foto lebih dekat/jauh tanpa zoom, atau tambah kalibrasi.")
        val range=rangeEstimate.distanceM
        val candidates=CorridorRangeSolver.candidates(map,item.position!!,range,heading)
        if(candidates.isEmpty())return fail("Tidak ada posisi di jalur yang cocok dengan jarak dan arah tersebut. Periksa arah foto/denah dan objek fisiknya.")
        if(candidates.size!=1)return fail("Ada ${candidates.size} posisi koridor yang sama-sama mungkin. Perlu landmark tambahan; app tidak memilih sembarang posisi.")
        val extrapolationAssumption=if(rangeEstimate.extrapolated)
            "Jarak diekstrapolasi di luar rentang empiris ${profile.minDistanceM}–${profile.maxDistanceM} m; hasil tidak tervalidasi untuk jarak tersebut." else ""
        val pose=PoseEstimate(candidates.single(),timeMs,heading,range,item.id,true,"corridor_centerline",
            normalized.assumptions + match.message + extrapolationAssumption + "Posisi hanya unik di bawah asumsi garis tengah dan arah yang diberikan.",
            rangeExtrapolated=rangeEstimate.extrapolated)
        val message=if(rangeEstimate.extrapolated)
            "EKSPERIMEN · posisi garis tengah memakai ekstrapolasi jarak di luar rentang kalibrasi $label; ketidakpastian lebih tinggi."
        else "Estimasi otomatis pada garis tengah koridor; FOV manual tidak diperlukan. Bukan posisi 2D presisi terkalibrasi."
        return DepthResult(pose,message)
    }
}
