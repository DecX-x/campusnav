package com.example.campusnav.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RouteFinderTest {

    private val graph = CampusData.buildGraph()

    @Test
    fun `find route from lobby to ruang dosen`() {
        val route = RouteFinder.findRoute(graph, "N001", "N005")
        assertNotNull(route)
        val ids = route!!.steps.map { it.edge.id }
        assertEquals(listOf("E001", "E002", "E004"), ids)
        assertEquals(20.0, route.totalDistanceMeters, 0.001)
    }

    @Test
    fun `find route from lobby to perpustakaan`() {
        val route = RouteFinder.findRoute(graph, "N001", "N006")
        assertNotNull(route)
        val ids = route!!.steps.map { it.edge.id }
        assertEquals(listOf("E001", "E005"), ids)
    }

    @Test
    fun `same node returns empty route`() {
        val route = RouteFinder.findRoute(graph, "N001", "N001")
        assertNotNull(route)
        assertEquals(0, route!!.steps.size)
    }

    @Test
    fun `unreachable destination returns null`() {
        val nodes = listOf(
            NavNode("A", "A", NodeType.START_POINT),
            NavNode("B", "B", NodeType.POINT_OF_INTEREST)
        )
        val isolated = NavGraph(nodes, emptyList(), emptyList())
        assertNull(RouteFinder.findRoute(isolated, "A", "B"))
    }

    @Test
    fun `poi lookup by alias is case insensitive`() {
        val poi = graph.poiByAlias("LAB")
        assertNotNull(poi)
        assertEquals("laboratorium", poi!!.id)
    }
}
