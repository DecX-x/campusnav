package com.example.campusnav.depth

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.campusnav.speech.AndroidTtsEngine
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Real device TTS and planner. A transcript is injected: this is not a microphone-ASR test. */
@RunWith(AndroidJUnit4::class)
class VoiceHandoffDeviceTest {
    @Test fun b508LabelPreviewRunsThroughDeviceTtsForInjectedPosition() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val mapText = context.assets.open("object_depth/map.json").bufferedReader().use { it.readText() }
        val labelText = context.assets.open("object_depth/room_side_labels.json").bufferedReader().use { it.readText() }
        val map = MetricMap.parse(mapText)
        val labels = RoomSideLabels.parse(labelText, mapText)
        val initialized = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val utterances = Collections.synchronizedList(mutableListOf<String>())
        lateinit var engine: AndroidTtsEngine
        lateinit var navigator: MetricVoiceNavigator
        instrumentation.runOnMainSync {
            engine = AndroidTtsEngine(context) { if (it) initialized.countDown() }
            engine.onUtteranceEvent = { _, event -> utterances.add(event) }
            engine.onPlaybackChanged = { playing -> if (!playing) finished.countDown() }
            navigator = MetricVoiceNavigator(engine, labels)
            engine.init { }
        }
        try {
            assertTrue("TTS initialization failed", initialized.await(30, TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                val lock = LockedPosition(MetricPoint(31.0, 6.0), "hydrant", 1000, 90.0)
                val decision = navigator.handle(map, "ke b508", null, 10000, null, true, lock)
                assertEquals("A", navigator.destinationId)
                assertTrue(decision.message, decision.message.contains("Perkiraan"))
                assertTrue(decision.message, decision.message.contains("pintu Ruangan B508 di kanan"))
                assertNull(decision.activeWalkingRoute())
                assertTrue(engine.isSpeaking())
            }
            assertTrue("B508 speech did not finish", finished.await(90, TimeUnit.SECONDS))
            assertTrue("No TTS completion: $utterances", utterances.contains("done"))
            assertFalse("TTS error: $utterances", utterances.contains("error"))
        } finally {
            instrumentation.runOnMainSync { engine.release() }
        }
    }

    @Test fun pacedSpeechKeepsPlaybackActiveAcrossSilence() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val initialized = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val playback = Collections.synchronizedList(mutableListOf<Boolean>())
        val utterances = Collections.synchronizedList(mutableListOf<String>())
        lateinit var engine: AndroidTtsEngine
        instrumentation.runOnMainSync {
            engine = AndroidTtsEngine(instrumentation.targetContext) { if (it) initialized.countDown() }
            engine.onUtteranceEvent = { _, event -> utterances.add(event) }
            engine.onPlaybackChanged = { playing -> playback.add(playing); if (!playing) finished.countDown() }
            engine.init { }
        }
        try {
            assertTrue("Android TTS did not initialize", initialized.await(30, TimeUnit.SECONDS))
            val start = android.os.SystemClock.elapsedRealtime()
            instrumentation.runOnMainSync {
                engine.speakPaced("Putar balik, lalu maju satu langkah.")
                assertTrue(engine.isSpeaking())
            }
            assertTrue("Paced TTS did not finish", finished.await(60, TimeUnit.SECONDS))
            assertTrue("Expected an actual silent pause", android.os.SystemClock.elapsedRealtime() - start >= 750)
            assertTrue("Playback should remain active until the end: $playback",
                playback.firstOrNull() == true && playback.lastOrNull() == false &&
                    playback.dropLast(1).all { it })
            assertTrue("Expected two speech segments and one pause: $utterances", utterances.count { it == "done" } >= 3)
            assertFalse("TTS failed: $utterances", utterances.contains("error"))
        } finally {
            instrumentation.runOnMainSync { engine.release() }
        }
    }

    @Test fun missingPoseSpeechCompletesBeforeSavedDestinationCanStart() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val map = MetricMap.parse(context.assets.open("object_depth/map.json").bufferedReader().use { it.readText() })
        val initialized = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val events = Collections.synchronizedList(mutableListOf<Boolean>())
        val utterances = Collections.synchronizedList(mutableListOf<String>())
        lateinit var engine: AndroidTtsEngine
        lateinit var navigator: MetricVoiceNavigator
        instrumentation.runOnMainSync {
            engine = AndroidTtsEngine(context) { if (it) initialized.countDown() }
            engine.onUtteranceEvent = { _, event -> utterances.add(event) }
            engine.onPlaybackChanged = { playing ->
                events.add(playing)
                if (!playing) finished.countDown()
            }
            navigator = MetricVoiceNavigator(engine)
            engine.init { }
        }
        try {
            assertTrue("Android TTS did not initialize", initialized.await(30, TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                val result = navigator.handle(map, "ke ruangan A", null, 1000, null, true)
                assertNull(result.route)
                assertEquals("A", navigator.destinationId)
                assertTrue(result.message.contains("tersimpan"))
                assertTrue("Speech must be queued or playing", engine.isSpeaking())
                val pose = PoseEstimate(MetricPoint(31.0, 3.5), 1200, 90.0, 4.0, "meja1", true)
                assertNull("Do not activate route while waiting speech is playing", navigator.onPose(map, pose, 1200, 90.0, true))
            }
            assertTrue("Waiting speech did not finish", finished.await(60, TimeUnit.SECONDS))
            assertTrue("Speech finished without TTS onDone; events: $utterances", utterances.contains("done"))
            assertFalse("Waiting speech was stopped: $utterances", utterances.contains("stopped"))
            assertFalse("Waiting speech failed: $utterances", utterances.contains("error"))
            instrumentation.runOnMainSync {
                assertFalse(engine.isSpeaking())
                val pose = PoseEstimate(MetricPoint(31.0, 3.5), 1200, 90.0, 4.0, "meja1", true)
                assertNotNull(navigator.onPose(map, pose, 1200, 90.0, true)?.route)
            }
            assertTrue(events.contains(true))
            assertTrue(events.contains(false))
        } finally {
            instrumentation.runOnMainSync { engine.release() }
        }
    }
}
