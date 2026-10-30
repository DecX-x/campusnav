package com.example.campusnav.depth

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ImmediatePositionTest {
    private fun map() = MetricMap.parse(listOf(File("src/main/assets/object_depth/map.json"), File("app/src/main/assets/object_depth/map.json")).first { it.isFile }.readText())
    private val profile = RangeProfile("meja", "height", .8, .1, .5, 1.0, 8.0)
    private val boxes = listOf(ObjectBox("meja", .9f, .4, .3, .6, .5))

    @Test fun `single unique mapped detection produces diagnostic XY before any destination is chosen`() {
        val result = PhotoNavigationTest.evaluate(map(), listOf(profile), boxes, 480, 640, null, null, 90.0, 60.0, true)
        assertNotNull(result.observation.pose)
        assertEquals("meja1", result.observation.pose!!.landmarkId)
        assertEquals(31.0, result.observation.pose!!.position.x, 1e-6)
        assertEquals(3.5, result.observation.pose!!.position.y, 1e-6)
        assertNull(result.navigation.route)
    }
    @Test fun `choosing a destination changes route but never changes computed camera coordinate`() {
        val before = PhotoNavigationTest.evaluate(map(), listOf(profile), boxes, 480, 640, null, null, 90.0, 60.0, true)
        val after = PhotoNavigationTest.evaluate(map(), listOf(profile), boxes, 480, 640, null, "D", 90.0, 60.0, true)
        assertEquals(before.observation.pose!!.position, after.observation.pose!!.position)
        val route = after.navigation.route!!
        val legs = route.walkingLegs(map().strideM)
        assertEquals(2, legs.size)
        assertEquals(route.distanceM, legs.sumOf { it.distanceM }, 1e-6)
        assertTrue(legs.all { it.steps > 0 })
        assertEquals(39, legs.sumOf { it.steps })
    }
    @Test fun `automatic matching does not silently bypass normal map and calibration guards`() {
        val result = PhotoNavigationTest.evaluate(map(), listOf(profile), boxes, 480, 640, null, "A", 90.0, 60.0, false)
        assertNull(result.observation.pose); assertNull(result.navigation.route)
    }
    @Test fun `no heading must not turn one distance into a fabricated XY even in experiment`() {
        val result = PhotoNavigationTest.evaluate(map(), listOf(profile), boxes, 480, 640, null, "A", null, 60.0, true)
        assertNull(result.observation.pose); assertNull(result.navigation.route)
    }
    @Test fun `same class mapped twice and multiple visible copies remain ambiguous`() {
        val source = map(); val item = source.items.first { it.id == "meja1" }
        val duplicate = source.copy(items = source.items + item.copy(id = "meja2"))
        assertNull(LandmarkAssociation.resolve(duplicate, listOf(profile), boxes, null, true).id)
        assertNull(LandmarkAssociation.resolve(source, listOf(profile), boxes + boxes, null, true).id)
    }
    @Test fun `unmapped detection never inherits another object's coordinates`() {
        val input = listOf(ObjectBox("fire_extinguisher", .9f, .4, .3, .6, .5))
        assertNull(LandmarkAssociation.resolve(map(), listOf(profile), input, null, true).id)
    }
    @Test fun `walking plan merges collinear POI edges and handles already-at-goal without artificial steps`() {
        val source = map(); val room = source.items.first { it.id == "A" }
        val start = source.nodes.first { it.id == room.waypointNodeId }.point
        val stationary = source.route(start, room, true)!!
        assertTrue(stationary.walkingLegs(.7).isEmpty())
        val along = source.route(MetricPoint(31.0, 3.5), room, true)!!
        assertEquals(1, along.walkingLegs(.7).size)
        assertEquals(5, along.walkingLegs(.7).single().steps)
    }
}
