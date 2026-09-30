package com.example.campusnav.navigation

import com.example.campusnav.speech.TtsEngine
import com.example.campusnav.vision.VisionLocationLabels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationSessionSpeechTest {
    private class RecordingTts : TtsEngine {
        val phrases = mutableListOf<String>()
        override fun init(onReady: (Boolean) -> Unit) = onReady(true)
        override fun speak(text: String, interrupt: Boolean) { phrases += text }
        override fun isSpeaking(): Boolean = false
        override fun stop() = Unit
        override fun release() = Unit
    }

    private val datasetEdges = listOf(
        CampusMapEdge("s1", "koridor_a", "depan_lab_b508", 8, false),
        CampusMapEdge("s1", "depan_lab_b508", "depan_lab_ilkom", 5, false),
        CampusMapEdge("s1", "depan_lab_ilkom", "koridor_b", 7, false),
        CampusMapEdge("s2", "koridor_b", "koridor_e", 19, false),
        CampusMapEdge("s2", "koridor_e", "depan_musholla", 4, false),
        CampusMapEdge("s2", "depan_musholla", "koridor_toilet", 8, false),
        CampusMapEdge("s2", "koridor_toilet", "toilet", 8, false),
        CampusMapEdge("s2", "toilet", "koridor_e", 19, true),
    )

    @Test
    fun `full room name is accepted and spoken instead of generic lab`() {
        val tts = RecordingTts()
        val event = NavigationSession().handle("Hello bawa saya ke Lab Komputer Informatika", tts)
        assertTrue(event is NavigationEvent.Started)
        assertEquals("Lab Komputer Informatika, ruang B lima nol delapan", (event as NavigationEvent.Started).destinationName)
        assertTrue(tts.phrases.first().contains("Lab Komputer Informatika"))
    }

    @Test
    fun `live node announcement uses expanded room name`() {
        assertEquals(
            "Anda sekarang berada di Lab Komputer Informatika, ruang B lima nol delapan.",
            NavigationSpeechTemplates.spokenLocation("depan_lab_b508"),
        )
        assertEquals("Lab Robotik Informatika, ruang B lima nol enam", VisionLocationLabels.spokenName("depan_lab_b506"))
    }

    @Test
    fun `voice route starts at confirmed B508 and only speaks first segment`() {
        val tts = RecordingTts()
        val session = NavigationSession()
        session.updateDatasetTopology(datasetEdges)
        session.updateCurrentLocation("depan_lab_b508")

        val event = session.handle("bawa saya ke toilet", tts)

        assertTrue(event is NavigationEvent.DatasetRouteStarted)
        val started = event as NavigationEvent.DatasetRouteStarted
        assertEquals("depan_lab_b508", started.route.nodes.first())
        assertEquals("toilet", started.route.nodes.last())
        assertEquals(51, started.route.totalEstimatedSteps)
        assertTrue(started.instruction.startsWith("Anda sekarang berada di Lab Komputer Informatika"))
        assertTrue(started.instruction.contains("berjalan lurus sekitar 12 langkah menuju Koridor B"))
        assertFalse(started.instruction.contains("hadap ke kiri"))
        assertFalse(started.instruction.contains("Anda sudah sampai"))
        assertEquals(listOf(started.instruction), tts.phrases)
    }

    @Test
    fun `SIF route speaks next turn after counted steps and never announces early arrival`() {
        val tts = RecordingTts()
        val session = NavigationSession()
        session.updateDatasetTopology(listOf(
            CampusMapEdge("test", "koridor_a", "koridor_b", 38, false),
            CampusMapEdge("test", "koridor_b", "depan_lab_sif", 14, false),
        ))
        session.updateCurrentLocation("koridor_a")
        session.syncStepCount(100)

        val started = session.handle("bawa saya ke lab sistem informasi", tts) as NavigationEvent.DatasetRouteStarted
        assertTrue(started.instruction.contains("38 langkah"))
        assertFalse(started.instruction.contains("14 langkah"))
        assertEquals(null, session.updateSteps(137, tts))
        assertEquals(1, tts.phrases.size)

        val next = session.updateSteps(138, tts) as NavigationEvent.StepSpoken
        assertTrue(next.instruction.contains("hadap ke kanan"))
        assertTrue(next.instruction.contains("14 langkah"))
        assertEquals(2, tts.phrases.size)
        assertEquals(null, session.updateSteps(151, tts))
        assertTrue(session.hasActiveRoute())

        val complete = session.updateSteps(152, tts) as NavigationEvent.RouteProgressComplete
        assertTrue(complete.instruction.contains("Pastikan Anda berada di depan"))
        assertFalse(complete.instruction.contains("sudah sampai"))
        assertFalse(session.hasActiveRoute())
        assertEquals(3, tts.phrases.size)
    }

    @Test
    fun `cancelled dataset route does not speak later turns`() {
        val tts = RecordingTts()
        val session = NavigationSession()
        session.updateDatasetTopology(datasetEdges)
        session.updateCurrentLocation("depan_lab_b508")
        session.handle("bawa saya ke toilet", tts)
        session.handle("batalkan navigasi", tts)
        val before = tts.phrases.size
        assertEquals(null, session.updateSteps(100, tts))
        assertEquals(before, tts.phrases.size)
    }

    @Test
    fun `dataset destination is not routed from a made-up lobby when current node is unknown`() {
        val tts = RecordingTts()
        val session = NavigationSession()
        session.updateDatasetTopology(datasetEdges)

        val event = session.handle("bawa saya ke toilet", tts)

        assertTrue(event is NavigationEvent.Rejected)
        assertTrue((event as NavigationEvent.Rejected).message.contains("Lokasi awal belum dikenali"))
        assertFalse(session.hasActiveRoute())
    }

    @Test
    fun `dataset destination waits for topology instead of using the demo graph`() {
        val tts = RecordingTts()
        val session = NavigationSession()
        session.updateDatasetTopology(emptyList())
        session.updateCurrentLocation("depan_lab_b508")

        val event = session.handle("bawa saya ke toilet", tts)

        assertTrue(event is NavigationEvent.Rejected)
        assertTrue((event as NavigationEvent.Rejected).message.contains("Denah rute kampus belum siap"))
        assertFalse(session.hasActiveRoute())
    }

    @Test
    fun `same location route says the user is already at the destination`() {
        val tts = RecordingTts()
        val session = NavigationSession()
        session.updateDatasetTopology(datasetEdges)
        session.updateCurrentLocation("toilet")

        val event = session.handle("bawa saya ke toilet", tts)

        assertTrue(event is NavigationEvent.DatasetRouteStarted)
        assertTrue((event as NavigationEvent.DatasetRouteStarted).instruction.contains("Anda sudah berada di tujuan"))
    }

    @Test
    fun `straight dataset route does not invent a left or right turn`() {
        val tts = RecordingTts()
        val session = NavigationSession()
        session.updateDatasetTopology(datasetEdges)
        session.updateCurrentLocation("depan_lab_b508")

        val event = session.handle("bawa saya ke ilkom", tts) as NavigationEvent.DatasetRouteStarted

        assertTrue(event.instruction.contains("berjalan lurus sekitar 5 langkah"))
        assertFalse(event.instruction.contains("hadap ke kiri"))
        assertFalse(event.instruction.contains("hadap ke kanan"))
    }
}
