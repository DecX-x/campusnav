package com.example.campusnav.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CampusDatasetMapTest {
    private val edges = listOf(
        CampusMapEdge("s1", "koridor_a", "depan_lab_b508", 18, false),
        CampusMapEdge("s1", "depan_lab_b508", "depan_lab_ilkom", 18, false),
        CampusMapEdge("s1", "depan_lab_ilkom", "koridor_b", 40, false),
        CampusMapEdge("s1", "koridor_b", "depan_lab_b506", 46, false),
        CampusMapEdge("s1", "depan_lab_b506", "koridor_c", 40, false),
        CampusMapEdge("s1", "koridor_c", "koridor_d", 44, false),
        CampusMapEdge("s1", "koridor_d", "depan_lab_sif", 32, false),
        CampusMapEdge("s2", "koridor_b", "koridor_e", 26, false),
        CampusMapEdge("s2", "koridor_e", "depan_musholla", 12, false),
        CampusMapEdge("s2", "depan_musholla", "koridor_toilet", 28, false),
        CampusMapEdge("s2", "koridor_toilet", "toilet", 34, false),
        CampusMapEdge("s2", "toilet", "koridor_e", 82, true), // cut transition, not a traversable edge
        CampusMapEdge("s2", "koridor_e", "depan_lab_psi", 14, false),
        CampusMapEdge("s2", "depan_lab_psi", "depan_lab_dkv", 24, true), // cut transition
        CampusMapEdge("sketch", "depan_lab_dkv", "depan_lab_psi", 6, false),
        CampusMapEdge("s2", "depan_lab_dkv", "koridor_f", 24, false),
        CampusMapEdge("s2", "koridor_f", "koridor_g", 32, false),
        CampusMapEdge("s2", "koridor_g", "lift", 16, false),
    )

    @Test
    fun `combined session graph connects all 17 annotated locations`() {
        val labels = CampusDatasetMap.nodePositions.keys
        assertEquals(17, labels.size)
        labels.forEach { label ->
            assertNotNull("no graph path from koridor_a to $label", CampusDatasetMap.findRoute("koridor_a", label, edges))
        }
    }

    @Test
    fun `route returns ordered map path and sums step estimates`() {
        val route = CampusDatasetMap.findRoute("koridor_a", "toilet", edges)
        assertNotNull(route)
        assertEquals("koridor_a", route!!.nodes.first())
        assertEquals("toilet", route.nodes.last())
        assertEquals(route.traversals.sumOf { it.estimatedSteps }, route.totalEstimatedSteps)
        assertTrue(route.totalEstimatedSteps > 0)
    }

    @Test
    fun `cut transition is not treated as a hallway`() {
        val route = CampusDatasetMap.findRoute("toilet", "koridor_e", edges)
        assertNotNull(route)
        assertTrue(route!!.traversals.none { it.crossesCut })
        assertTrue(route.nodes.contains("koridor_toilet"))
        assertTrue(route.nodes.contains("depan_musholla"))
    }

    @Test
    fun `same-node route has zero steps`() {
        val route = CampusDatasetMap.findRoute("toilet", "toilet", edges)
        assertNotNull(route)
        assertEquals(0, route!!.totalEstimatedSteps)
        assertTrue(route.traversals.isEmpty())
    }
}
