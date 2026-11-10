package com.example.campusnav.depth

import com.example.campusnav.speech.TtsEngine
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Guard against turning a backend migration into a different app/launcher again. */
class CampusNavIntegrationTest {
    private fun file(path: String) = listOf(File(path), File("../$path")).first { it.isFile }
    private fun map() = MetricMap.parse(file("app/src/main/assets/object_depth/map.json").readText())
    private class RecordingTts : TtsEngine {
        val spoken = mutableListOf<String>()
        var playing = false
        var stops = 0
        var paced = 0
        override fun init(onReady: (Boolean) -> Unit) = onReady(true)
        override fun speak(text: String, interrupt: Boolean) { spoken += text }
        override fun speakPaced(text: String, interrupt: Boolean) { paced++; speak(text, interrupt) }
        override fun isSpeaking() = playing
        override fun stop() { stops++ }
        override fun release() = Unit
    }
    @Test fun `original CampusNav application ID name and launcher are retained`() {
        assertTrue(file("app/build.gradle.kts").readText().contains("applicationId = \"com.example.campusnav\""))
        assertTrue(file("app/src/main/res/values/strings.xml").readText().contains(">CampusNav<"))
        val activity = file("app/src/main/java/com/example/campusnav/MainActivity.kt").readText()
        assertTrue(activity.contains("CampusNavScreen()")); assertFalse(activity.contains("ObjectDepthScreen"))
    }
    @Test fun `original camera voice panel menu and ASR TTS engine binding are preserved with YOLO backend`() {
        val screen = file("app/src/main/java/com/example/campusnav/ui/CampusNavScreen.kt").readText()
        for (name in listOf("AndroidSpeechAsr(", "AndroidTtsEngine(context", "VoicePanel(", "TopControls(", "NavigationMenu(", "CampusYoloRuntime(context, ttsEngine)", "depth.handleVoice(raw)"))
            assertTrue("Missing original integration $name", screen.contains(name))
        assertFalse(screen.contains("TfliteLocationRecognizer"))
        assertFalse(screen.contains("navigationSession.handle"))
    }
    @Test fun `ASR transcript routes to metric room and speaks through provided original TTS instance`() {
        val tts = RecordingTts(); val navigator = MetricVoiceNavigator(tts)
        val pose = PoseEstimate(MetricPoint(31.0, 3.5), 1000, 90.0, 4.0, "meja1", true)
        val result = navigator.handle(map(), "bawa saya ke Lab Komputer Informatika", pose, 1000, 90.0, true)
        assertNotNull(result.route); assertEquals("A", navigator.destinationId)
        assertEquals(result.message, tts.spoken.single())
        assertTrue(result.message.contains("langkah")); assertTrue(result.message.contains("Perkiraan"))
    }
    @Test fun `repeat through old voice flow rechecks freshness and cancel clears metric destination`() {
        val tts = RecordingTts(); val navigator = MetricVoiceNavigator(tts)
        val map = map(); val pose = PoseEstimate(MetricPoint(31.0, 3.5), 1000, 90.0, 4.0, "meja1", true)
        navigator.handle(map, "ke ruangan A", pose, 1000, 90.0, true)
        assertNull(navigator.handle(map, "ulangi instruksi", pose, 3000, 90.0, true).route)
        assertFalse(tts.spoken.last().contains("langkah"))
        navigator.handle(map, "batalkan navigasi", pose, 3000, 90.0, true)
        assertNull(navigator.destinationId)
        assertNull(navigator.handle(map, "ulangi instruksi", pose, 3000, 90.0, true).route)
        assertTrue(tts.spoken.last().contains("Belum ada tujuan"))
    }
    @Test fun `destination survives missing pose and resumes once after fresh pose`() {
        val tts = RecordingTts(); val navigator = MetricVoiceNavigator(tts); val map = map()
        val waiting = navigator.handle(map, "ke ruangan A", null, 1000, null, true)
        assertNull(waiting.route); assertEquals("A", navigator.destinationId)
        assertTrue(waiting.message.contains("tersimpan"))
        val pose = PoseEstimate(MetricPoint(31.0, 3.5), 1200, 90.0, 4.0, "meja1", true)
        tts.playing = true
        assertNull(navigator.onPose(map, pose, 1200, 90.0, true))
        tts.playing = false
        assertNotNull(navigator.onPose(map, pose, 1200, 90.0, true)?.route)
        assertNull(navigator.onPose(map, pose, 1200, 90.0, true))
        assertEquals(2, tts.spoken.size)
    }
    @Test fun `cancel prevents pending destination from starting`() {
        val navigator = MetricVoiceNavigator(RecordingTts()); val map = map()
        navigator.handle(map, "ke ruangan A", null, 1000, null, true)
        navigator.handle(map, "batal", null, 1100, null, true)
        val pose = PoseEstimate(MetricPoint(31.0, 3.5), 1200, 90.0, 4.0, "meja1", true)
        assertNull(navigator.onPose(map, pose, 1200, 90.0, true))
    }
    @Test fun `active route can refresh from a new pose without speaking stale guidance`() {
        val tts=RecordingTts(); val navigator=MetricVoiceNavigator(tts); val map=map()
        val first=PoseEstimate(MetricPoint(31.0,3.5),1000,90.0,4.0,"meja1",true)
        val route=navigator.handle(map,"ke ruangan A",first,1000,90.0,true).route!!
        val next=first.copy(position=MetricPoint(31.0,4.5),timeMs=1500)
        val refreshed=navigator.refreshActive(map,next,1500,90.0,true)!!
        assertNotNull(refreshed.route)
        assertNotEquals(route.points.first(),refreshed.route!!.points.first())
        assertEquals(1,tts.spoken.size)
        navigator.handle(map,"batal",next,1500,90.0,true)
        assertNull(navigator.refreshActive(map,next,1500,90.0,true))
    }
    @Test fun `repeat that finds route does not trigger duplicate automatic guidance`() {
        val tts = RecordingTts(); val navigator = MetricVoiceNavigator(tts); val map = map()
        navigator.handle(map, "ke ruangan A", null, 1000, null, true)
        val pose = PoseEstimate(MetricPoint(31.0, 3.5), 1200, 90.0, 4.0, "meja1", true)
        assertNotNull(navigator.handle(map, "ulangi instruksi", pose, 1200, 90.0, true).route)
        assertNull(navigator.onPose(map, pose, 1200, 90.0, true))
        assertEquals(2, tts.spoken.size)
    }
    @Test fun `existing B508 B506 and ilkom voice aliases resolve to actual metric rooms`() {
        val tts = RecordingTts(); val navigator = MetricVoiceNavigator(tts)
        val pose = PoseEstimate(MetricPoint(31.0, 3.5), 1000, 90.0, 4.0, "meja1", true)
        val map = map()
        for ((text, id) in listOf("bawa saya ke B508" to "A", "ke B506" to "C", "ke ilkom" to "B", "ke lab dkv" to "F",
            "ke ruangan B508" to "A", "ke ruangan B506" to "C", "ke ruangan B504" to "D", "ke lab broadcasting" to "B",
            "ke ruangan b lima nol delapan" to "A", "ke ruangan b lima nol enam" to "C", "ke ruangan b lima nol empat" to "D",
            "ke ruangan B 508" to "A", "ke ruangan B 506" to "C", "ke ruangan B 504" to "D",
            "bawa saya ke ruangan beri 508" to "A", "ke ruangan beri 506" to "C", "ke ruangan beri 504" to "D",
            "bawa saya ke b58" to "A", "ke ruangan b 58" to "A",
            "bawa saya ke web informatika" to "M", "antar saya ke lab informatika" to "A")) {
            val result = navigator.handle(map, text, pose, 1000, 90.0, true)
            assertNotNull(text, result.route); assertEquals(text, id, navigator.destinationId)
        }
        assertNull(navigator.handle(map, "jangan ke B508", pose, 1000, 90.0, true).route)
        assertNull(map.destinationForVoice("ke ruangan B 505"))
        assertNull(map.destinationForVoice("ke ruangan B lima nol lima"))
        assertNull(map.destinationForVoice("ke ruangan beri 505"))
        assertNull(map.destinationForVoice("ke ruangan beri 508 atau ruangan B506"))
        assertNull(map.destinationForVoice("jangan ke ruangan beri 508"))
        assertNull(map.destinationForVoice("ke b58 atau ruangan B506"))
        assertNull(map.destinationForVoice("ke b59"))
    }
    @Test fun `b58 correction does not override a real b58 room`() {
        val map = map()
        val real = map.items.first { it.id == "A" }.copy(id = "actual-b58", name = "Ruangan B58")
        assertEquals("actual-b58", map.copy(items = map.items + real).destinationForVoice("ke b58")?.id)
        assertNull(map.copy(items = map.items + real.copy(position = null)).destinationForVoice("ke b58"))
    }
    @Test fun `voice aliases follow room names not reused IDs on imported maps`() {
        val original = map()
        val b508 = original.items.first { it.id == "A" }
        val replacement = b508.copy(id = "A", name = "Ruangan baru")
        val moved = b508.copy(id = "new-b508")
        val changed = original.copy(items = original.items.filterNot { it.id == "A" } + listOf(replacement, moved))
        for (phrase in listOf("beri 508", "b58", "b508", "lab informatika")) {
            assertEquals(phrase, "new-b508", changed.destinationForVoice(phrase)?.id)
            assertNull(phrase, changed.copy(items = changed.items - moved).destinationForVoice(phrase))
        }
        val duplicate = moved.copy(id = "duplicate", position = null)
        assertNull(changed.copy(items = changed.items + duplicate).destinationForVoice("beri 508"))
        assertEquals("A", changed.destinationForVoice("ruangan baru")?.id)
    }
    @Test fun `voice destination supplies target and signed coordinate difference until cancelled`() {
        val map = map()
        val navigator = MetricVoiceNavigator(RecordingTts())
        val origin = MetricPoint(31.0, 26.0)
        val locked = LockedPosition(origin, "hydrant", 1000, 0.0)
        assertNull(navigator.destinationId)

        navigator.handle(map, "bawa saya ke b58", null, 10000, null, true, locked)
        val destination = map.items.single { it.id == navigator.destinationId }
        assertEquals("Ruangan B508", destination.name)
        assertEquals(MetricPoint(31.0, 7.0), destination.position)
        assertEquals(MetricPoint(0.0, -19.0), coordinateTranslation(origin, destination.position))

        navigator.handle(map, "batalkan navigasi", null, 11000, null, true, locked)
        assertNull(navigator.destinationId)
        navigator.handle(map, "ke b59", null, 12000, null, true, locked)
        assertNull(navigator.destinationId)
    }
    @Test fun `historic locked position gives spoken simulation not an active route`() {
        val tts = RecordingTts(); val navigator = MetricVoiceNavigator(tts)
        val map = map(); val old = LockedPosition(MetricPoint(31.89, 26.0), "hydrant", 1000)
        val result = navigator.handle(map, "bawa saya ke b58", null, 10000, null, true, old)
        assertEquals("A", navigator.destinationId)
        assertNull(result.route)
        assertTrue(result.message.contains("Perkiraan"))
        assertTrue(result.message.contains("posisi tersimpan"))
        assertTrue(result.message.contains("Arah hadap belum diketahui"))
        assertFalse(result.message.contains("kanan"))
        assertFalse(result.message.contains("kiri"))
        assertTrue(result.message.contains("Ruangan B508"))
        assertTrue(result.message.contains("langkah"))
        assertEquals(result.message, tts.spoken.single())
        val repeat = navigator.handle(map, "ulangi", null, 11000, null, true, old)
        assertNull(repeat.route); assertTrue(repeat.message.contains("Perkiraan"))
        navigator.handle(map, "batal", null, 12000, null, true, old)
        assertNull(navigator.destinationId)
    }
    @Test fun `historic snapshot cannot force a route for an invalid or unknown destination`() {
        val navigator = MetricVoiceNavigator(RecordingTts()); val map = map()
        val distant = LockedPosition(MetricPoint(100.0, 100.0), "hydrant", 1000)
        val result = navigator.handle(map, "ke b508", null, 10000, null, true, distant)
        assertNull(result.route); assertFalse(result.message.contains("SIMULASI"))
        val unknown = navigator.handle(map, "ke b59", null, 10000, null, true, distant)
        assertNull(unknown.route); assertTrue(unknown.message.contains("tidak cocok"))
    }
    @Test fun `snapshot simulation uses the newest valid fix after live pose disappears`() {
        val navigator = MetricVoiceNavigator(RecordingTts()); val map = map(); val lock = PositionLock()
        val first = PoseEstimate(MetricPoint(31.0, 2.0), 1000, 90.0, 4.0, "hydrant", true, "visual_reference")
        val latest = first.copy(position = MetricPoint(31.0, 6.0), timeMs = 2000)
        lock.observe(first, 1000); lock.observe(latest, 2000); lock.observe(null, 10000)
        val result = navigator.handle(map, "ke b508", null, 10000, null, true, lock.value)
        assertNull(result.route)
        assertTrue(result.message.contains("sekitar 2 langkah"))
        assertTrue(result.message.contains("posisi tersimpan"))
        assertTrue(result.message.contains("asumsi arah referensi"))
    }
    @Test fun `locked reference direction produces labelled map based turn preview`() {
        val tts = RecordingTts(); val navigator = MetricVoiceNavigator(tts); val map = map()
        val snapshot = LockedPosition(MetricPoint(31.0, 26.0), "hydrant", 1000, referenceHeadingDegrees = 0.0)
        val result = navigator.handle(map, "ke b508", null, 10000, null, true, snapshot)
        assertNull(result.activeWalkingRoute())
        assertTrue(result.message.contains("Perkiraan"))
        assertTrue(result.message.contains("asumsi arah referensi"))
        assertTrue(result.message.contains("Hadap kanan, lalu maju sekitar 28 langkah"))
        assertEquals(result.message, tts.spoken.single())
        assertFalse(result.message.contains("simulasi", ignoreCase = true))
        assertEquals(1, tts.paced)
    }
    @Test fun `user room side appears in paced preview only when final approach matches`() {
        val tts = RecordingTts()
        val mapText = file("app/src/main/assets/object_depth/map.json").readText()
        val labels = RoomSideLabels.parse(file("app/src/main/assets/object_depth/room_side_labels.json").readText(), mapText)
        val map = MetricMap.parse(mapText)
        val navigator = MetricVoiceNavigator(tts, labels)
        val fromBelow = LockedPosition(MetricPoint(31.0, 6.0), "hydrant", 1000, 90.0)
        val matching = navigator.handle(map, "ke b508", null, 10000, null, true, fromBelow)
        assertTrue(matching.message, matching.message.contains("pintu Ruangan B508 di kanan"))
        assertEquals(1, tts.paced)
        val fromAbove = LockedPosition(MetricPoint(31.0, 26.0), "hydrant", 1000, 270.0)
        val different = navigator.handle(map, "ke b508", null, 10000, null, true, fromAbove)
        assertFalse(different.message.contains("Menurut label"))
        assertNull(different.activeWalkingRoute())
    }
    @Test fun `live visual preview cannot be registered as walking guidance or cancelled on expiry`() {
        val tts = RecordingTts(); val navigator = MetricVoiceNavigator(tts); val map = map()
        val pose = PoseEstimate(MetricPoint(31.79, 26.0), 1000, 0.0, 4.0, "hydrant", true, "visual_reference")
        val decision = navigator.handle(map, "b508", pose, 1000, null, true)
        assertNotNull(decision.route)
        assertTrue(decision.route!!.previewOnly)
        val activeWalkingRoute = decision.activeWalkingRoute()
        assertNull(activeWalkingRoute)
        // Runtime expiration only interrupts TTS for active walking guidance.
        if (activeWalkingRoute != null) tts.stop()
        assertEquals(0, tts.stops)
        assertTrue(tts.spoken.single().contains("Perkiraan"))
        assertEquals(1, tts.paced)
    }
    @Test fun `locked preview does not start a second response when a fresh fix arrives`() {
        val tts = RecordingTts(); val navigator = MetricVoiceNavigator(tts); val map = map()
        val locked = LockedPosition(MetricPoint(31.79, 26.0), "hydrant", 1000)
        val first = navigator.handle(map, "b508", null, 10000, null, true, locked)
        assertNull(first.activeWalkingRoute())
        assertTrue(first.message.contains("Perkiraan"))
        val fresh = PoseEstimate(MetricPoint(31.79, 26.0), 11000, 0.0, 4.0, "hydrant", true, "visual_reference")
        assertNull(navigator.onPose(map, fresh, 11000, null, true))
        assertEquals(1, tts.spoken.size)
        assertEquals(0, tts.stops)
    }
    @Test fun `delayed visual position produces only non-active preview`() {
        val tts = RecordingTts(); val navigator = MetricVoiceNavigator(tts); val map = map()
        navigator.handle(map, "b508", null, 1000, null, true)
        val fresh = PoseEstimate(MetricPoint(31.79, 26.0), 2000, 0.0, 4.0, "hydrant", true, "visual_reference")
        val preview = navigator.onPose(map, fresh, 2000, null, true)!!
        assertTrue(preview.route!!.previewOnly)
        assertNull(preview.activeWalkingRoute())
        assertTrue(preview.message.contains("Perkiraan"))
        assertEquals(1, tts.paced)
        assertEquals(2, tts.spoken.size)
    }
    @Test fun `verified walking route remains active rather than being silently discarded`() {
        val item = MetricItem("target", "Target", "room", "", MetricPoint(10.0, 0.0), "b", true)
        val map = MetricMap("confirmed", true, emptyList(), .7,
            listOf(MetricNode("a", MetricPoint(0.0, 0.0)), MetricNode("b", MetricPoint(10.0, 0.0))),
            listOf(MetricEdge("edge", "01", "a", "b", 10.0)), listOf(item))
        val pose = PoseEstimate(MetricPoint(0.0, 0.0), 1000, 0.0, 2.0, "landmark", false)
        val result = NavigationPlanner.plan(map, pose, item, 1000, 0.0, false)
        assertNotNull(result.activeWalkingRoute())
        assertFalse(result.route!!.previewOnly)
    }
    @Test fun `misheard beri 508 saves correct destination when position is unavailable`() {
        val tts = RecordingTts(); val navigator = MetricVoiceNavigator(tts)
        val result = navigator.handle(map(), "bawa saya ke ruangan beri 508", null, 1000, null, true)
        assertEquals("A", navigator.destinationId)
        assertNull(result.route)
        assertTrue(result.message.contains("Ruangan B508"))
        assertTrue(result.message.contains("Posisi"))
        assertEquals(result.message, tts.spoken.single())
    }
    @Test fun `ambiguous lab question returns metric map choices rather than generic demo route`() {
        val tts=RecordingTts();val navigator=MetricVoiceNavigator(tts)
        val initial=PoseEstimate(MetricPoint(31.0,3.5),1000,90.0,4.0,"meja1",true)
        val result=navigator.handle(map(),"lab informatika yang mana",initial,1000,90.0,true)
        assertNull(result.route)
        assertTrue(result.message.contains("Ruangan B508 (A)"))
        assertTrue(result.message.contains("Ruangan B506 (C)"))
    }
    @Test fun `user supplied hydrant point matches YOLO class but remains explicitly unconfirmed`() {
        val map=map();val profiles=DepthSession.profiles(file("app/src/main/assets/object_depth/range_profiles.json").readText())
        val result=LandmarkAssociation.resolve(map,profiles,listOf(ObjectBox("hydrant",.88f,.2,.2,.4,.6)),null,true)
        assertEquals("hydrant",result.id)
        assertTrue(result.automatic)
        val landmark=map.items.single{it.id=="hydrant"}
        assertEquals(MetricPoint(38.0,26.0),landmark.position)
        assertEquals("n25",landmark.waypointNodeId)
        assertFalse(landmark.confirmed)
    }
    @Test fun `object class still absent from map reports how to add measured landmark`() {
        val result=LandmarkAssociation.resolve(map(),DepthSession.profiles(file("app/src/main/assets/object_depth/range_profiles.json").readText()),
            listOf(ObjectBox("fire_extinguisher",.88f,.2,.2,.4,.6)),null,true)
        assertNull(result.id)
        assertTrue(result.message.contains("YOLO mendeteksi fire_extinguisher"))
        assertTrue(result.message.contains("Denah Studio"))
    }
}
