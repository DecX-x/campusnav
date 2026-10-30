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
