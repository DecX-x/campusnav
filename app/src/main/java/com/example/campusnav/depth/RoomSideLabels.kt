package com.example.campusnav.depth

import org.json.JSONObject
import kotlin.math.abs

data class RoomSideLabel(val roomId: String, val approachDegrees: Double, val side: String)

/** User-provided labels apply only to the exact bundled map and the labelled approach. */
class RoomSideLabels private constructor(private val mapHash: String, private val labels: List<RoomSideLabel>) {
    fun previewFor(map: MetricMap, route: MetricRoute): String? {
        if (map.sourceSha256 == null || map.sourceSha256 != mapHash) return null
        val heading = route.walkingLegs(map.strideM).lastOrNull()?.headingDegrees ?: return null
        if (!heading.isFinite()) return null
        val label = labels.singleOrNull {
            it.roomId == route.destination.id && abs(DepthMath.normalize(heading - it.approachDegrees)) <= 15.0
        } ?: return null
        val side = when (label.side) { "left" -> "kiri"; "right" -> "kanan"; "front" -> "depan"; else -> return null }
        return "Menurut label untuk arah pendekatan ini, pintu ${route.destination.name} di $side."
    }

    companion object {
        fun parse(text: String, mapText: String): RoomSideLabels {
            val root = JSONObject(text)
            val rawMap = JSONObject(mapText)
            val map = MetricMap.parse(mapText)
            require(root.getString("schema") == "campusnav.room-side-labels.v1")
            require(root.getString("map") == map.name && root.getInt("reference_layout_version") == rawMap.getInt("reference_layout_version"))
            val array = root.getJSONArray("labels")
            val labels = (0 until array.length()).map { index ->
                val item = array.getJSONObject(index)
                val id = item.getString("room_id")
                val angle = item.getDouble("approach_heading_degrees")
                val side = item.getString("door_side")
                require(map.items.any { it.id == id && it.type == "room" })
                require(angle in listOf(0.0, 90.0, 180.0, 270.0))
                require(side in setOf("left", "right", "front", "unknown"))
                RoomSideLabel(id, angle, side)
            }
            require(labels.map { it.roomId to it.approachDegrees }.distinct().size == labels.size)
            return RoomSideLabels(requireNotNull(map.sourceSha256), labels)
        }
    }
}
