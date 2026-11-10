package com.example.campusnav.depth

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.cos
import kotlin.math.sin

class RoomSideLabelsTest {
    private fun asset(name: String) = listOf(File("src/main/assets/object_depth/$name"), File("app/src/main/assets/object_depth/$name")).first { it.isFile }.readText()
    private val mapText = asset("map.json")
    private val map = MetricMap.parse(mapText)
    private val labels = RoomSideLabels.parse(asset("room_side_labels.json"), mapText)

    private fun route(from: MetricPoint, to: MetricPoint): MetricRoute =
        MetricRoute(listOf(from, to), from.distance(to), map.items.single { it.id == "A" }, true)

    @Test fun b508UsesUserLabelOnlyForMatchingApproach() {
        val up = route(MetricPoint(31.0, 6.0), MetricPoint(31.0, 7.0))
        assertTrue(labels.previewFor(map, up)!!.contains("pintu Ruangan B508 di kanan"))
        val down = route(MetricPoint(31.0, 8.0), MetricPoint(31.0, 7.0))
        assertNull(labels.previewFor(map, down))
        assertNull(labels.previewFor(map.copy(sourceSha256 = "different"), up))
        assertNull(labels.previewFor(map, up.copy(points = listOf(MetricPoint(31.0, 7.0)))))
    }

    @Test fun labelFileRequiresMatchingMapAndRejectsDuplicateApproaches() {
        val json = org.json.JSONObject(asset("room_side_labels.json"))
        json.put("map", "Denah lain")
        assertThrows(IllegalArgumentException::class.java) { RoomSideLabels.parse(json.toString(), mapText) }
        val valid = org.json.JSONObject(asset("room_side_labels.json"))
        val array = valid.getJSONArray("labels")
        array.put(array.getJSONObject(0))
        assertThrows(IllegalArgumentException::class.java) { RoomSideLabels.parse(valid.toString(), mapText) }
    }

    @Test fun routePreviewIncludesLabelOnlyAsAnEstimate() {
        val route = route(MetricPoint(31.0, 6.0), MetricPoint(31.0, 7.0))
        val message = ReferenceRoutePreview.message(route, map.strideM, 90.0, true, labels.previewFor(map, route))
        assertTrue(message.contains("Perkiraan")); assertTrue(message.contains("label")); assertTrue(message.contains("kanan"))
        assertFalse(message.contains("sudah di depan"))
    }

    @Test fun everyUserLabelMatchesItsRoomAndApproachButNotTheReverse() {
        val entries = org.json.JSONObject(asset("room_side_labels.json")).getJSONArray("labels")
        assertEquals(8, entries.length())
        for (i in 0 until entries.length()) {
            val entry = entries.getJSONObject(i)
            val id = entry.getString("room_id")
            val degrees = entry.getDouble("approach_heading_degrees")
            val direction = Math.toRadians(degrees)
            val end = MetricPoint(cos(direction), sin(direction))
            val target = map.items.single { it.id == id }
            val forward = MetricRoute(listOf(MetricPoint(0.0, 0.0), end), 1.0, target, true)
            val backward = MetricRoute(listOf(end, MetricPoint(0.0, 0.0)), 1.0, target, true)
            val expected = when (entry.getString("door_side")) { "left" -> "kiri"; "right" -> "kanan"; "front" -> "depan"; else -> null }
            val actual = labels.previewFor(map, forward)
            if (expected == null) assertNull(id, actual) else assertTrue(id, actual?.contains("di $expected") == true)
            assertNull("Opposite direction for $id must not reuse the label", labels.previewFor(map, backward))
        }
    }

    @Test fun unknownSideAndMismatchedApproachesDoNotBecomeInstructions() {
        val json = org.json.JSONObject(asset("room_side_labels.json"))
        val entries = json.getJSONArray("labels")
        for (i in 0 until entries.length()) if (entries.getJSONObject(i).getString("room_id") == "A") entries.getJSONObject(i).put("door_side", "unknown")
        val unknown = RoomSideLabels.parse(json.toString(), mapText)
        assertNull(unknown.previewFor(map, route(MetricPoint(31.0, 6.0), MetricPoint(31.0, 7.0))))
        assertNull(labels.previewFor(map, route(MetricPoint(30.0, 6.0), MetricPoint(31.0, 7.0))))
    }
}
