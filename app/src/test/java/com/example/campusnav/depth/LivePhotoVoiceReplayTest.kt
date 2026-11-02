package com.example.campusnav.depth

import com.example.campusnav.speech.TtsEngine
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

/** Replay of recorded TFLite output: camera/ORB/ASR/TTS hardware are not exercised here. */
class LivePhotoVoiceReplayTest {
    private fun asset(name: String) = listOf(File("src/main/assets/object_depth/$name"), File("app/src/main/assets/object_depth/$name")).first { it.isFile }
    private val map by lazy { MetricMap.parse(asset("map.json").readText()) }
    private val profiles by lazy { DepthSession.profiles(asset("range_profiles.json").readText()) }
    private class RecordingTts : TtsEngine {
        val messages = mutableListOf<String>()
        override fun init(onReady: (Boolean) -> Unit) = onReady(true)
        override fun speak(text: String, interrupt: Boolean) { messages.add(text) }
        override fun isSpeaking() = false
        override fun stop() = Unit
        override fun release() = Unit
    }
    private fun recordedFrame(name: String): DetectionFrame {
        val json = JSONObject(javaClass.getResourceAsStream("/yolo_decoder_cases.json")!!.bufferedReader().use { it.readText() })
        val classes = json.getJSONArray("classes").let { a -> (0 until a.length()).map(a::getString) }
        val cases = json.getJSONArray("cases")
        val row = (0 until cases.length()).map(cases::getJSONObject).single { it.getString("id") == name }
        val raw = row.getJSONArray("raw"); val data = FloatArray(raw.length()) { raw.getDouble(it).toFloat() }
        val width = row.getInt("width"); val height = row.getInt("height")
        val boxes = YoloBoxDecoder.decode(data, classes, 640, row.getInt("anchors"), width, height,
            row.getDouble("scale"), row.getInt("padLeft"), row.getInt("padTop"))
        return DetectionFrame(boxes, width, height, 0)
    }
    private val direction = VisualDirection(0.0, "Referensi hydrant · arah adalah asumsi")
    private fun runFrame(session: DepthSession, frame: DetectionFrame, time: Long, visual: VisualDirection = direction) =
        LiveVisualPipeline.evaluate(session, map, profiles, frame, visual, time).observation
    private fun confirmedPose(frame: DetectionFrame): PoseEstimate {
        val session = DepthSession(map, profiles)
        assertNull(runFrame(session, frame, 1000).pose)
        assertNull(runFrame(session, frame, 1500).pose)
        return requireNotNull(runFrame(session, frame, 2000).pose)
    }
    @Test fun recordedDetectorToVisualPositionToVoiceDestinationAndCancel() {
        val frame = recordedFrame("hydrant1/frames/frame_000002.jpg")
        assertEquals("hydrant", frame.boxes.single().label)
        // Repeating a recorded frame exercises the temporal state machine, not real camera motion.
        val pose = confirmedPose(frame)
        assertEquals("visual_reference", pose.method)
        assertTrue(pose.position.finite())
        val tts = RecordingTts(); val navigator = MetricVoiceNavigator(tts)
        val result = navigator.handle(map, "bawa saya ke lab komputer informatika", pose, 2000, null, false)
        assertEquals("A", result.route?.destination?.id)
        assertTrue(result.route!!.previewOnly)
        assertTrue(result.message.contains("Perkiraan"))
        assertTrue(result.message.contains("langkah"))
        assertTrue(result.message.contains("asumsi arah referensi"))
        assertNull(result.activeWalkingRoute())
        assertEquals(result.message, tts.messages.single())
        assertNotNull(navigator.handle(map, "ulangi instruksi", pose, 2100, null, false).route)
        assertNull(navigator.handle(map, "batalkan navigasi", pose, 2200, null, false).route)
        assertNull(navigator.destinationId)
    }
    @Test fun missingOrStalePositionDoesNotProduceSimulatedRoute() {
        val frame = recordedFrame("hydrant1/frames/frame_000002.jpg")
        val session = DepthSession(map, profiles)
        assertNull(runFrame(session, frame, 1000, VisualDirection(null, "Tidak cocok")).pose)
        assertNull(runFrame(session, frame.copy(boxes = emptyList()), 1500).pose)
        val pose = confirmedPose(frame)
        val navigator = MetricVoiceNavigator(RecordingTts())
        assertNull(navigator.handle(map, "ke lab komputer informatika", pose, 3801, null, false).route)
    }
    @Test fun pendingVoiceRequestRespondsOnceAVisualPositionAppears() {
        val tts = RecordingTts(); val navigator = MetricVoiceNavigator(tts)
        val waiting = navigator.handle(map, "bawa saya ke lab komputer informatika", null, 1000, null, false)
        assertNull(waiting.route); assertTrue(waiting.message.contains("tersimpan"))
        val pose = confirmedPose(recordedFrame("hydrant1/frames/frame_000002.jpg"))
        val ready = navigator.onPose(map, pose, 2000, null, false)
        assertEquals("A", ready?.route?.destination?.id)
        assertEquals(2, tts.messages.size)
        assertNull(navigator.onPose(map, pose, 2000, null, false))
    }
    @Test fun conflictingVisualReferenceAndDuplicateLandmarksResetConfirmation() {
        val frame = recordedFrame("hydrant1/frames/frame_000002.jpg"); val session = DepthSession(map, profiles)
        assertNull(runFrame(session, frame, 1000).pose)
        assertNull(runFrame(session, frame, 1500, VisualDirection(null, "Arah referensi ambigu")).pose)
        assertNull(runFrame(session, frame, 2000).pose)
        assertNull(runFrame(session, frame.copy(boxes = frame.boxes + frame.boxes), 2500).pose)
        assertNull(runFrame(session, frame, 3000).pose)
    }
    @Test fun everyRecordedDetectorCaseReplaysThroughLiveAndVoicePipeline() {
        val bank = JSONObject(GZIPInputStream(asset("visual_references.json.gz").inputStream()).bufferedReader().use { it.readText() }).getJSONArray("references")
        val references = (0 until bank.length()).map(bank::getJSONObject).associate { it.getString("id") to it.getDouble("heading") }
        val json = JSONObject(javaClass.getResourceAsStream("/yolo_decoder_cases.json")!!.bufferedReader().use { it.readText() })
        val cases = json.getJSONArray("cases")
        var positions = 0; var routes = 0
        val reasons = mutableMapOf<String, Int>()
        for (i in 0 until cases.length()) {
            val name = cases.getJSONObject(i).getString("id")
            val frame = recordedFrame(name)
            val session = DepthSession(map, profiles)
            // Simulates a successful same-image reference match; it does not run ORB.
            val ref = VisualDirection(references.getValue(name), "Uji: arah referensi yang sama")
            val observation = listOf(1000L, 1500L, 2000L).map { runFrame(session, frame, it, ref) }.last()
            val pose = observation.pose
            println("Replay $name: ${if (pose == null) observation.message else "posisi eksperimen tersedia"}")
            if (pose == null) { reasons[observation.message] = (reasons[observation.message] ?: 0) + 1; continue }
            positions++
            assertEquals(name, "visual_reference", pose.method)
            val tts = RecordingTts()
            val result = MetricVoiceNavigator(tts).handle(map, "bawa saya ke lab komputer informatika", pose, 2000, null, false)
            assertEquals(name, result.message, tts.messages.single())
            if (result.route != null) {
                routes++
                assertEquals(name, "A", result.route!!.destination.id)
                assertTrue(name, result.route!!.previewOnly && result.message.contains("Perkiraan"))
                assertTrue(name, result.message.contains("asumsi arah referensi"))
            }
        }
        println("Recorded replay: ${cases.length()} images; $positions experimental positions; $routes simulated room-A responses; rejected=$reasons")
        assertEquals(42, cases.length())
        assertTrue("Replay must exercise both accepted and rejected cases", positions in 1 until cases.length())
        assertTrue("At least one successful simulated room response expected", routes > 0)
    }
}
