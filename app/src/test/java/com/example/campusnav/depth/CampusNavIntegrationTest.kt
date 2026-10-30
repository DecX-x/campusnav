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
        override fun init(onReady: (Boolean) -> Unit) = onReady(true)
        override fun speak(text: String, interrupt: Boolean) { spoken += text }
        override fun isSpeaking() = playing
        override fun stop() = Unit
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
        assertTrue(result.message.contains("langkah")); assertTrue(result.message.contains("SIMULASI"))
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
            "bawa saya ke web informatika" to "M", "antar saya ke lab informatika" to "A")) {
            val result = navigator.handle(map, text, pose, 1000, 90.0, true)
            assertNotNull(text, result.route); assertEquals(text, id, navigator.destinationId)
        }
        assertNull(navigator.handle(map, "jangan ke B508", pose, 1000, 90.0, true).route)
    }
    @Test fun `ambiguous lab question returns metric map choices rather than generic demo route`() {
        val tts=RecordingTts();val navigator=MetricVoiceNavigator(tts)
        val initial=PoseEstimate(MetricPoint(31.0,3.5),1000,90.0,4.0,"meja1",true)
        val result=navigator.handle(map(),"lab informatika yang mana",initial,1000,90.0,true)
        assertNull(result.route)
        assertTrue(result.message.contains("Lab Komputer Informatika (A)"))
        assertTrue(result.message.contains("Lab Robotika Informatika (C)"))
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
