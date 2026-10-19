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
        override fun init(onReady: (Boolean) -> Unit) = onReady(true)
        override fun speak(text: String, interrupt: Boolean) { spoken += text }
        override fun isSpeaking() = false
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
    @Test fun `existing B508 B506 and ilkom voice aliases resolve to actual metric rooms`() {
        val tts = RecordingTts(); val navigator = MetricVoiceNavigator(tts)
        val pose = PoseEstimate(MetricPoint(31.0, 3.5), 1000, 90.0, 4.0, "meja1", true)
        val map = map()
        for ((text, id) in listOf("bawa saya ke B508" to "A", "ke B506" to "C", "ke ilkom" to "B", "ke lab dkv" to "F")) {
            val result = navigator.handle(map, text, pose, 1000, 90.0, true)
            assertNotNull(text, result.route); assertEquals(text, id, navigator.destinationId)
        }
        assertNull(navigator.handle(map, "jangan ke B508", pose, 1000, 90.0, true).route)
    }
}
