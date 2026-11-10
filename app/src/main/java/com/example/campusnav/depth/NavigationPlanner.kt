package com.example.campusnav.depth

data class NavigationDecision(val route: MetricRoute?, val message: String, val pacedSpeech: Boolean = false)

/** Preview routes must never be treated as active turn-by-turn guidance. */
fun NavigationDecision.activeWalkingRoute(): MetricRoute? = route?.takeUnless { it.previewOnly }

/** Shared live and photo-test route gates. Do not replay stale speech without rechecking. */
object NavigationPlanner {
    fun plan(map: MetricMap, pose: PoseEstimate?, destination: MetricItem?, nowMs: Long,
        headingDegrees: Double?, allowDraft: Boolean, roomSides: RoomSideLabels? = null): NavigationDecision {
        if(destination==null)return NavigationDecision(null,"Pilih tujuan ruangan yang ada pada denah.")
        if(pose==null || nowMs<pose.timeMs || nowMs-pose.timeMs>1800)
            return NavigationDecision(null,"Posisi awal belum tersedia atau sudah kedaluwarsa. Dapatkan pengamatan baru.")
        if (pose.method == "visual_reference") {
            val route = map.route(pose.position, destination, allowDraft = true)
                ?: return NavigationDecision(null, "Perkiraan rute belum tersedia: posisi atau tujuan tidak terhubung pada denah draft.")
            return NavigationDecision(route, ReferenceRoutePreview.message(route, map.strideM, pose.headingDegrees, stored = false, roomSide = roomSides?.previewFor(map, route)), pacedSpeech = true)
        }
        if(headingDegrees==null || !headingDegrees.isFinite())
            return NavigationDecision(null,"Arah hadap belum dikalibrasi atau sensor tidak siap. Arahan berjalan ditolak.")
        if(pose.experimental && !allowDraft)return NavigationDecision(null,"Posisi eksperimen tidak boleh dipakai sebagai posisi navigasi tervalidasi.")
        val route=map.route(pose.position,destination,allowDraft=allowDraft)
            ?:return NavigationDecision(null,"Rute ditolak: denah belum terverifikasi, posisi di luar jalur, atau tujuan belum dipetakan.")
        val prefix=if(allowDraft || pose.experimental || route.previewOnly)"Perkiraan eksperimen, bukan panduan berjalan tervalidasi. " else ""
        return NavigationDecision(route,prefix+route.firstInstruction(headingDegrees,map.strideM), pacedSpeech = prefix.isNotEmpty())
    }
}

data class PhotoNavigationResult(val observation: DepthResult, val navigation: NavigationDecision,
    val groundTruthPositionErrorM: Double?)

object PhotoNavigationTest {
    fun evaluate(map: MetricMap, profiles: List<RangeProfile>, boxes: List<ObjectBox>, width: Int, height: Int,
        landmarkId: String?, destinationId: String?, photoHeadingDegrees: Double?, fovDegrees: Double,
        experimental: Boolean, groundTruth: MetricPoint? = null, automaticGeometry: Boolean = false,
        focal35mm: Double? = null, digitalZoom: Double? = null): PhotoNavigationResult {
        require(groundTruth==null || groundTruth.finite()) { "Ground truth harus berisi angka X/Y yang valid." }
        // Photo heading is supplied for the photo capture, never borrowed from current phone IMU.
        val match=LandmarkAssociation.resolve(map,profiles,boxes,landmarkId,experimental)
        val observation=if(automaticGeometry && experimental)AutomaticCorridorLocalization.evaluate(map,profiles,boxes,width,height,landmarkId,
            photoHeadingDegrees,0,focal35mm,digitalZoom) else if(match.id==null)DepthResult(null,match.message) else
            DepthSession(map,profiles).evaluateSnapshot(boxes,match.id,photoHeadingDegrees,fovDegrees,
                timeMs=0,experimental=experimental,width=width,height=height)
        val destination=map.items.singleOrNull { it.id==destinationId && it.type=="room" }
        val navigation=if(observation.pose==null)NavigationDecision(null,observation.message)
            else NavigationPlanner.plan(map,observation.pose,destination,0,photoHeadingDegrees,experimental)
        return PhotoNavigationResult(observation,navigation,
            observation.pose?.position?.let { p -> groundTruth?.let(p::distance) })
    }
}
