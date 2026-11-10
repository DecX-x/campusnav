package com.example.campusnav.depth

import org.json.JSONObject
import kotlin.math.*
import java.util.PriorityQueue

data class MetricNode(val id: String, val point: MetricPoint)
data class MetricEdge(val id: String, val segmentId: String, val from: String, val to: String, val distanceM: Double)
data class EdgeProjection(val edge: MetricEdge, val point: MetricPoint, val distanceM: Double)
data class MetricItem(val id: String, val name: String, val type: String, val detectorClass: String,
    val position: MetricPoint?, val waypointNodeId: String?, val confirmed: Boolean)
data class WalkingLeg(val from: MetricPoint, val to: MetricPoint, val distanceM: Double, val steps: Int, val headingDegrees: Double)
data class MetricRoute(val points: List<MetricPoint>, val distanceM: Double, val destination: MetricItem, val previewOnly: Boolean) {
    fun walkingLegs(strideM: Double): List<WalkingLeg> {
        require(strideM.isFinite() && strideM in .1..1.99)
        val legs = mutableListOf<WalkingLeg>()
        var index = 0
        while (index < points.lastIndex) {
            val start = points[index]
            var next = index + 1
            if (start.distance(points[next]) <= 1e-6) { index++; continue }
            val heading = Math.toDegrees(atan2(points[next].y - start.y, points[next].x - start.x))
            while (next < points.lastIndex) {
                val a = points[next]; val b = points[next + 1]
                val following = Math.toDegrees(atan2(b.y - a.y, b.x - a.x))
                if (abs(DepthMath.normalize(following - heading)) > 15) break
                next++
            }
            val end = points[next]
            val distance = (index until next).sumOf { points[it].distance(points[it + 1]) }
            legs += WalkingLeg(start, end, distance, ceil(distance / strideM).toInt(), heading)
            index = next
        }
        return legs
    }
    fun firstInstruction(heading: Double?, strideM: Double): String {
        if(heading==null || !heading.isFinite())return "Arah hadap belum dikalibrasi. Arahan berjalan belum dapat diberikan."
        if(!strideM.isFinite() || strideM !in .1..1.99)return "Panjang langkah tidak valid. Arahan berjalan ditolak."
        if (points.size < 2) return "Anda dekat waypoint tujuan. Pastikan pintu ${destination.name} secara langsung."
        val start = points.first(); var next = points[1]; var i = 2
        while (i < points.size) {
            val a = atan2(next.y-start.y,next.x-start.x)
            val b = atan2(points[i].y-next.y,points[i].x-next.x)
            if (abs(DepthMath.normalize(Math.toDegrees(b-a))) > 15) break
            next = points[i++ ]
        }
        val direction = Math.toDegrees(atan2(next.y-start.y,next.x-start.x))
        val turn = DepthMath.normalize(direction - heading)
        val prefix = when {
            abs(turn) > 150 -> "Putar balik, kemudian"
            turn > 30 -> "Hadap ke kiri, kemudian"
            turn < -30 -> "Hadap ke kanan, kemudian"
            else -> "Lanjut"
        }
        return "$prefix berjalan lurus sekitar ${ceil(start.distance(next)/strideM).toInt()} langkah. Tujuan ${destination.name}, sisa jalur sekitar ${"%.1f".format(java.util.Locale.US,distanceM)} meter."
    }
}

data class MetricMap(val name: String, val ready: Boolean, val warnings: List<String>, val strideM: Double,
    val nodes: List<MetricNode>, val edges: List<MetricEdge>, val items: List<MetricItem>, val sourceSha256: String? = null) {
    companion object {
        fun parse(text: String): MetricMap {
            val root = JSONObject(text)
            require(root.getString("schema") == "campusnav.metric-map" && root.getInt("schema_version") == 1)
            val coordinates=root.getJSONObject("coordinateSystem")
            require(coordinates.getString("units") == "meter")
            require(coordinates.getString("xAxis")=="right on drawing" && coordinates.getString("yAxis")=="up on drawing") { "Unsupported coordinate axes; expected X right and Y up" }
            val nodes = root.getJSONArray("nodes").let { a -> (0 until a.length()).map { i ->
                val o = a.getJSONObject(i); MetricNode(o.getString("id"), point(o)) } }
            require(nodes.isNotEmpty() && nodes.map { it.id }.distinct().size == nodes.size)
            require(nodes.all { it.id.isNotBlank() && it.id!="__camera_origin__" })
            require(nodes.map { it.point }.distinct().size==nodes.size) { "Duplicate node coordinates; merge junction nodes first" }
            val byId = nodes.associateBy { it.id }
            val edges = root.getJSONArray("edges").let { a -> (0 until a.length()).map { i ->
                val o=a.getJSONObject(i)
                require(o.getBoolean("bidirectional")) { "Only explicitly bidirectional edges are supported" }
                val from=o.getString("from"); val to=o.getString("to"); val d=o.getDouble("distanceM")
                require(from in byId && to in byId && from!=to && d.isFinite() && d>0)
                val geometric=byId.getValue(from).point.distance(byId.getValue(to).point)
                require(geometric>1e-6 && abs(geometric-d)<=maxOf(1e-6,geometric*1e-6)) { "Edge length differs from metric geometry" }
                MetricEdge(o.getString("id"),o.getString("segmentId"),from,to,d) } }
            require(edges.isNotEmpty() && edges.all { it.id.isNotBlank() } && edges.map { it.id }.distinct().size==edges.size)
            val items=root.getJSONArray("items").let { a -> (0 until a.length()).map { i ->
                val o=a.getJSONObject(i); val pos=o.optJSONObject("position")?.let(::point)
                val waypoint=if(o.isNull("waypointNodeId")) null else o.getString("waypointNodeId")
                require(waypoint==null || waypoint in byId)
                if(pos!=null && waypoint!=null){
                    val statedWaypoint=o.optJSONObject("waypoint")?.let(::point)
                    val nodePoint=byId.getValue(waypoint).point
                    require(statedWaypoint!=null && statedWaypoint.distance(nodePoint)<1e-6){"Item waypoint differs from referenced graph node"}
                    val offset=o.getDouble("offsetM")
                    require(offset.isFinite() && offset>=0 && abs(pos.distance(nodePoint)-offset)<1e-6){"Item position differs from measured waypoint offset"}
                }
                MetricItem(o.getString("id"),o.getString("name"),o.getString("type"),o.optString("detectorClass"),pos,waypoint,o.optBoolean("confirmed")) } }
            require(items.map { it.id }.distinct().size==items.size && items.all { it.id.isNotBlank() && it.name.isNotBlank() && it.type in setOf("room","landmark") })
            val validation=root.getJSONObject("validation")
            val warnings=mutableListOf<String>()
            for(key in listOf("errors","warnings")) { val a=validation.getJSONArray(key); for(i in 0 until a.length()) warnings+=a.getString(i) }
            val stride=root.getDouble("stepLengthM");require(stride.isFinite() && stride in .1..1.99)
            val ready=root.getBoolean("navigationReady") && warnings.isEmpty() && items.all { it.confirmed && it.position!=null && it.waypointNodeId!=null && (it.type!="landmark" || it.detectorClass.isNotBlank()) }
            val hash=java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it.toInt() and 255)}
            return MetricMap(root.getString("name"),ready,warnings,stride,nodes,edges,items,hash)
        }
        private fun point(o: JSONObject) = MetricPoint(o.getDouble("x"),o.getDouble("y")).also { require(it.finite()) }
    }
    fun destination(transcript: String): MetricItem? {
        val text=normalize(transcript)
        if(text.isBlank())return null
        if(Regex("(?:^| )(jangan|bukan|tidak|gak|nggak)(?: |$)").containsMatchIn(text))return null
        val candidates=items.filter { it.type=="room" && it.position!=null && it.waypointNodeId!=null }
        val matches=candidates.filter { normalize(it.name)==text || " $text ".contains(" ${normalize(it.name)} ") ||
            " $text ".contains(" ruang ${normalize(it.id)} ") || " $text ".contains(" ruangan ${normalize(it.id)} ") }
        return matches.singleOrNull() // no approximate guess of a destination
    }
    /** Explicit ASR aliases map only onto rooms that actually exist on this floor plan. */
    fun destinationForVoice(transcript: String): MetricItem? {
        val text=normalize(transcript)
            .replace(Regex("^(?:bawa saya ke|antar saya ke|tolong antar ke|tolong arahkan ke|arahkan saya ke|navigasi ke|mulai navigasi ke|pergi ke|tujuan saya ke|tujuan saya|tolong ke|mau ke|ingin ke|ke)\\s+"), "")
            .trim()
        if(text.isBlank() || Regex("(?:^| )(jangan|bukan|tidak|gak|nggak|atau|maupun)(?: |$)").containsMatchIn(text))return null
        // Resolve aliases by the room's actual name, never by a reusable map ID.
        // Include unplaced duplicates when checking ambiguity, then reject them.
        fun namedRoom(name: String): MetricItem? = items
            .filter { it.type == "room" && normalize(it.name) == name }
            .singleOrNull()?.takeIf { it.position != null && it.waypointNodeId != null }
        val exactRooms = items.filter { it.type == "room" && normalize(it.name) == text }
        if (exactRooms.isNotEmpty()) return exactRooms.singleOrNull()?.takeIf { it.position != null && it.waypointNodeId != null }
        // Observed ASR omission: "B58" for B508. Do not override a real B58
        // room, and only use the correction on a map that actually names B508.
        if (Regex("^(?:(?:ruang|ruangan|lab) )?b\\s*58$").matches(text)) {
            val realB58 = items.filter { it.type == "room" &&
                (normalize(it.id).replace(" ", "") == "b58" ||
                    normalize(it.name).replace(" ", "") in setOf("b58", "ruangb58", "ruanganb58", "labb58")) }
            if (realB58.isNotEmpty()) return realB58.singleOrNull()?.takeIf { it.position != null && it.waypointNodeId != null }
            return namedRoom("ruangan b508")
        }
        // Some Indonesian ASR services transcribe the spoken letter B as "beri".
        // Only correct a complete, known room-number expression; never fuzzy-match
        // an arbitrary number or a sentence containing multiple destinations.
        val spokenRoom = Regex("^(?:(?:ruang|ruangan|lab) )?(?:b|be|beri)\\s*(508|506|504)$").matchEntire(text)
        if (spokenRoom != null) {
            return namedRoom("ruangan b${spokenRoom.groupValues[1]}")
        }
        val aliases=mapOf(
            "A" to listOf("lab informatika","laboratorium informatika","lab komputer","lab komputer informatika","b508","b 508","lab b 508", "ruang b508", "ruang b 508", "ruangan b 508", "b 5 0 8", "ruangan b 5 0 8", "b lima nol delapan", "be lima nol delapan", "ruangan b lima nol delapan", "ruangan be lima nol delapan"),
            "B" to listOf("ilkom","ilmu komunikasi","lab ilmu komunikasi", "broadcasting", "lab broadcasting"),
            "C" to listOf("b506","b 506","lab robotik","lab robotika","lab robotika informatika", "ruang b506", "ruang b 506", "ruangan b 506", "b 5 0 6", "ruangan b 5 0 6", "b lima nol enam", "be lima nol enam", "ruangan b lima nol enam", "ruangan be lima nol enam"),
            "D" to listOf("sif","lab sif","sistem informasi","lab sistem informasi", "b504", "b 504", "ruang b504", "ruang b 504", "ruangan b 504", "b 5 0 4", "ruangan b 5 0 4", "b lima nol empat", "be lima nol empat", "ruangan b lima nol empat", "ruangan be lima nol empat"),
            "E" to listOf("lab psi","psi","psikologi","lab psikologi"),
            "F" to listOf("dkv","lab dkv","desain komunikasi visual"),
            "L" to listOf("kantor dp","ruang dp","dp"),
            "M" to listOf("kantor informatika","ruang informatika","web informatika","web kantor informatika"),
        )
        val canonicalNames = mapOf("A" to "ruangan b508", "B" to "lab broadcasting", "C" to "ruangan b506",
            "D" to "ruangan b504", "E" to "lab psikologi", "F" to "lab dkv", "L" to "kantor dp", "M" to "kantor informatika")
        val aliasMatches = aliases.filterValues { entries->entries.any{normalize(it)==text} }.keys
            .mapNotNull { id -> namedRoom(canonicalNames.getValue(id)) }
        if (aliasMatches.isNotEmpty()) return aliasMatches.singleOrNull()
        // An unknown spaced B-room number must not be mistaken for map ID B.
        if (Regex("(?:^| )(?:ruang|ruangan) (?:b|be) (?:[0-9]+|nol|satu|dua|tiga|empat|lima|enam|tujuh|delapan|sembilan|ratus)(?: |$)").containsMatchIn(text)) return null
        return destination(text)
    }
    fun route(start: MetricPoint, destination: MetricItem, allowDraft: Boolean = false, maxSnapM: Double = 1.5): MetricRoute? {
        // V2 is a visual-review build: neither the old graph nor the new sketch
        // has been validated for walking. Block every caller, including imports.
        if (BuildConfigV2.reviewOnly) return null
        if (!start.finite() || (!ready && !allowDraft) || destination.waypointNodeId==null || !maxSnapM.isFinite() || maxSnapM<0) return null
        if(items.none { it==destination && it.type=="room" && it.position!=null })return null
        val nodeMap=nodes.associate { it.id to it.point }.toMutableMap()
        val closest=projectToEdge(start) ?: return null
        if(closest.distanceM>maxSnapM) return null // never snap a distant coordinate through walls
        // The graph does not encode traversable space between the camera and
        // centerline. Do not silently walk that unverified segment in live mode.
        if(!allowDraft && closest.distanceM>0.05) return null
        val e=closest.edge;val p=closest.point
        val origin="__camera_origin__";if(origin in nodeMap)return null
        nodeMap[origin]=p
        val graphEdges=edges+listOf(MetricEdge("start_a",e.segmentId,origin,e.from,p.distance(nodeMap.getValue(e.from))),
            MetricEdge("start_b",e.segmentId,origin,e.to,p.distance(nodeMap.getValue(e.to))))
        val costs=mutableMapOf(origin to 0.0);val prev=mutableMapOf<String,String>()
        val queue=PriorityQueue<Pair<String,Double>>(compareBy { it.second });queue+=origin to 0.0
        while(queue.isNotEmpty()) {
            val (current,cost)=queue.poll()?:break;if(cost>costs.getValue(current))continue
            if(current==destination.waypointNodeId) {
                val path=mutableListOf(current);var n=current
                while(n in prev){n=prev.getValue(n);path.add(0,n)}
                val points=(listOf(start)+path.map(nodeMap::getValue)).fold(mutableListOf<MetricPoint>()) { out,v -> if(out.isEmpty()||out.last().distance(v)>.001)out+=v;out }
                return MetricRoute(points,cost+closest.distanceM,destination,!ready || allowDraft)
            }
            for(edge in graphEdges) {
                val next=when(current){edge.from->edge.to;edge.to->edge.from;else->continue}
                val nc=cost+edge.distanceM
                if(nc<(costs[next]?:Double.POSITIVE_INFINITY)){costs[next]=nc;prev[next]=current;queue+=next to nc}
            }
        }
        return null
    }
    fun projectToEdge(point: MetricPoint): EdgeProjection? {
        if(!point.finite())return null
        val nodeMap=nodes.associate { it.id to it.point }
        return edges.mapNotNull { edge ->
            val a=nodeMap[edge.from]?:return@mapNotNull null
            val b=nodeMap[edge.to]?:return@mapNotNull null
            val vx=b.x-a.x;val vy=b.y-a.y;val lengthSquared=vx*vx+vy*vy
            if(!lengthSquared.isFinite() || lengthSquared<=1e-12)return@mapNotNull null
            val t=(((point.x-a.x)*vx+(point.y-a.y)*vy)/lengthSquared).coerceIn(0.0,1.0)
            val projected=MetricPoint(a.x+t*vx,a.y+t*vy)
            EdgeProjection(edge,projected,point.distance(projected))
        }.minByOrNull { it.distanceM }
    }
    fun segmentIdAt(point: MetricPoint): String? = projectToEdge(point)?.edge?.segmentId
    fun corridorDistance(point: MetricPoint): Double = edges.minOfOrNull { e ->
        val a=nodes.first { it.id==e.from }.point;val b=nodes.first { it.id==e.to }.point
        val dx=b.x-a.x;val dy=b.y-a.y;val t=(((point.x-a.x)*dx+(point.y-a.y)*dy)/(dx*dx+dy*dy)).coerceIn(0.0,1.0)
        point.distance(MetricPoint(a.x+t*dx,a.y+t*dy))
    } ?: Double.POSITIVE_INFINITY
    private fun normalize(text:String)=text.lowercase(java.util.Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]+")," ").trim()
}
