package com.example.campusnav.depth

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class B5ReviewSafetyTest {
    private fun asset(path: String) = listOf(File("src/main/assets/$path"), File("app/src/main/assets/$path")).first { it.isFile }.readText()

    @Test fun `saved points remain a separate unconnected review dataset`() {
        val data = JSONObject(asset("b5_review/destinations.json"))
        assertEquals("campusnav.b5.destination-review", data.getString("schema"))
        val entries = data.getJSONArray("destinations")
        assertEquals(44, entries.length())  // 43 + kursi B
        assertEquals(30, (0 until entries.length()).count { !entries.getJSONObject(it).isNull("image") })
        assertEquals(0, (0 until entries.length()).count { entries.getJSONObject(it).optJSONObject("access") != null })
        assertEquals(17, JSONObject(asset("b5_review/sketch.json")).getJSONArray("routeLines").length())
    }

    @Test fun `review build blocks routes even with draft mode enabled`() {
        val map = MetricMap.parse(asset("object_depth/map.json"))
        val room = map.items.first { it.type == "room" && it.position != null && it.waypointNodeId != null }
        assertTrue(BuildConfigV2.reviewOnly)
        assertNull(map.route(MetricPoint(31.0, 3.5), room, allowDraft = true))
        assertNull(map.route(MetricPoint(31.0, 3.5), room, allowDraft = false))
    }

    @Test fun `converted sketch parses without binding any unverified door`() {
        val map = MetricMap.parse(asset("b5_review/metric_map_draft.json"))
        assertFalse(map.ready)
        assertEquals(19, map.nodes.size)
        assertEquals(18, map.edges.size)
        assertEquals(44, map.items.size)
        assertTrue(map.items.all { it.waypointNodeId == null && !it.confirmed })
    }

    @Test fun `proposed access graph parses but navigation remains blocked`() {
        val map = MetricMap.parse(asset("b5_review/metric_access_graph_draft.json"))
        assertFalse(map.ready)
        assertEquals(24, map.items.count { it.type == "room" && it.waypointNodeId != null })
        assertTrue(map.items.all { !it.confirmed })
        val room = map.items.first { it.type == "room" && it.waypointNodeId != null }
        assertNull(map.route(MetricPoint(31.0, 3.5), room, allowDraft = true))
    }

    @Test fun `existing labels bind ORB and object observations only when identities agree`() {
        val map = MetricMap.parse(asset("b5_review/metric_orb_localization_draft.json"))
        val profiles = DepthSession.profiles(asset("object_depth/range_profiles.json"))
        val expected = mapOf("meja1" to "meja", "kursi1" to "kursi", "trahsbin" to "trashbin", "printer" to "printer", "hydrant" to "hydrant", "kursib" to "kursi")
        assertEquals(expected, map.items.filter { it.type == "landmark" }.associate { it.id to it.detectorClass })
        assertFalse(map.ready)
        val frame = DetectionFrame(listOf(ObjectBox("meja", .9f, .4, .3, .6, .5)), 480, 640, 0)
        val pass = LiveVisualPipeline.evaluate(DepthSession(map, profiles), map, profiles, frame,
            VisualDirection(90.0, "reference hypothesis", "meja1/frames/frame_000000.jpg"), 1000, true)
        assertEquals("meja1", pass.landmarkId)
        val mismatch = LiveVisualPipeline.evaluate(DepthSession(map, profiles), map, profiles, frame,
            VisualDirection(0.0, "reference hypothesis", "hydrant1/frames/frame_000000.jpg"), 1000, true)
        assertNull(mismatch.landmarkId)
        assertNull(mismatch.observation.pose)
        assertEquals("kursib", B5OrbReferenceBindings.landmarkId("kursib/frames/frame_000000.jpg"))
        assertEquals("kursi1", B5OrbReferenceBindings.landmarkId("kursi1/frames/frame_000000.jpg"))
        val kursiFrame = DetectionFrame(listOf(ObjectBox("kursi", .9f, .4, .3, .6, .5)), 480, 640, 0)
        val kursiB = LiveVisualPipeline.evaluate(DepthSession(map, profiles), map, profiles, kursiFrame,
            VisualDirection(180.0, "reference hypothesis", "kursib/frames/frame_000000.jpg"), 1000, true)
        assertEquals("kursib", kursiB.landmarkId)
        // kursi1 must still resolve although two landmarks share the kursi class.
        val kursi1 = LiveVisualPipeline.evaluate(DepthSession(map, profiles), map, profiles, kursiFrame,
            VisualDirection(90.0, "reference hypothesis", "kursi1/frames/frame_000000.jpg"), 1000, true)
        assertEquals("kursi1", kursi1.landmarkId)
        assertEquals("kursi", LandmarkAssociation.resolveClass(map, profiles, kursiFrame.boxes).id)
        assertNull(LandmarkAssociation.resolve(map, profiles, kursiFrame.boxes, null, true).id)  // class alone is ambiguous
        assertEquals("kursi", B5OrbReferenceBindings.detectorClass("kursib/frames/frame_000000.jpg"))
        assertEquals("hydrant", B5OrbReferenceBindings.detectorClass("hydrant1/frames/frame_000000.jpg"))
        assertNull(B5OrbReferenceBindings.detectorClass("unknown/frames/frame_000000.jpg"))
    }
}
