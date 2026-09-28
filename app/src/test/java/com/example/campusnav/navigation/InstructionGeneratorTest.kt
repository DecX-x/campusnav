package com.example.campusnav.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InstructionGeneratorTest {

    @Test
    fun `start navigation includes destination`() {
        val text = InstructionGenerator.startNavigation("Ruang Dosen")
        assertTrue(text.contains("Ruang Dosen"))
    }

    @Test
    fun `arrived includes destination`() {
        val text = InstructionGenerator.arrived("Perpustakaan")
        assertTrue(text.contains("Perpustakaan"))
    }

    @Test
    fun `destination not found message`() {
        val text = InstructionGenerator.destinationNotFound()
        assertTrue(text.contains("tidak ditemukan"))
    }

    @Test
    fun `repeat returns original instruction`() {
        val original = "Belok kiri."
        assertEquals(original, InstructionGenerator.repeatInstruction(original))
    }

    @Test
    fun `spatially sampled photo count maps to two steps`() {
        assertEquals(0, NavigationSpeechTemplates.stepsForSpatialImages(-2))
        assertEquals(2, NavigationSpeechTemplates.stepsForSpatialImages(1))
        assertEquals(10, NavigationSpeechTemplates.stepsForSpatialImages(5))
    }

    @Test
    fun `meters become an Indonesian approximate step instruction`() {
        val graph = CampusData.buildGraph()
        val edge = graph.edges.first { it.direction.equals("Lurus", ignoreCase = true) }
        val route = RouteFinder.findRoute(graph, edge.from, edge.to)!!
        val phrase = InstructionGenerator.stepInstruction(route.steps.first(), isLast = false)
        assertTrue(phrase.startsWith("Dari "))
        assertTrue(phrase.contains("maju sekitar"))
        assertTrue(phrase.contains("langkah"))
    }

    @Test
    fun `vision progress template gives natural Indonesian location and steps`() {
        assertEquals(
            "Anda sekarang berada di Koridor B. Silakan maju sekitar 10 langkah menuju Ruang B806.",
            NavigationSpeechTemplates.walkingProgress("koridor_b", 10, "maju", "Ruang B806")
        )
    }

    @Test
    fun `room arrival phrase uses natural Indonesian template`() {
        assertEquals(
            "Anda sekarang berada di depan pintu Ruang B806. Silakan hadap ke kanan.",
            NavigationSpeechTemplates.arrivedAtRoom("Ruang B806")
        )
    }
}
