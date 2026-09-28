package com.example.campusnav.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CampusDataTest {

    private val graph = CampusData.buildGraph()

    @Test
    fun `graph has unique node ids`() {
        val ids = graph.nodes.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun `graph has unique edge ids`() {
        val ids = graph.edges.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun `every edge references existing nodes`() {
        val nodeIds = graph.nodes.map { it.id }.toSet()
        graph.edges.forEach { edge ->
            assertTrue("edge ${edge.id} from ${edge.from} missing", edge.from in nodeIds)
            assertTrue("edge ${edge.id} to ${edge.to} missing", edge.to in nodeIds)
        }
    }

    @Test
    fun `every poi references an existing node`() {
        val nodeIds = graph.nodes.map { it.id }.toSet()
        graph.pois.forEach { poi ->
            assertTrue("poi ${poi.id} node ${poi.nodeId} missing", poi.nodeId in nodeIds)
        }
    }

    @Test
    fun `graph is bidirectionally reachable from lobby`() {
        val reachable = mutableSetOf<String>()
        val stack = ArrayDeque<String>()
        stack.add("N001")
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            if (current in reachable) continue
            reachable.add(current)
            graph.neighborsOf(current).forEach { stack.add(it.to) }
        }
        graph.nodes.forEach { node ->
            assertTrue("node ${node.id} unreachable from lobby", node.id in reachable)
        }
    }

    @Test
    fun `every poi id maps to a navigable route`() {
        graph.pois.forEach { poi ->
            val route = RouteFinder.findRoute(graph, "N001", poi.nodeId)
            assertNotNull("no route to poi ${poi.id}", route)
        }
    }
}
