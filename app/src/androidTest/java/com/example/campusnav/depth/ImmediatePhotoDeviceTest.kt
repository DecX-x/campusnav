package com.example.campusnav.depth

import android.graphics.BitmapFactory
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertIsEnabled
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.campusnav.ui.ObjectDepthTestScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real native detector + UI flow, synthetic calibration fixture (not a field accuracy test). */
@RunWith(AndroidJUnit4::class)
class ImmediatePhotoDeviceTest {
    @get:Rule val compose = createComposeRule()
    @Test fun detectShowsCameraCoordinateAndMapBeforeDestinationThenShowsSteps() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val original = MetricMap.parse(context.assets.open("object_depth/map.json").bufferedReader().use { it.readText() })
        val source = original.items.first { it.id == "meja1" }
        val fixtureMap = original.copy(items = original.items + source.copy(id = "fixture_hydrant", detectorClass = "hydrant", name = "Fixture hydrant"))
        val bitmap = instrumentation.context.assets.open("object_depth_smoke.jpg").use { BitmapFactory.decodeStream(it) }
        val profile = RangeProfile("hydrant", "height", .55, .01, .9, .1, 20.0)
        compose.setContent { MaterialTheme {
            ObjectDepthTestScreen(fixtureMap, listOf(profile), onBack = {}, initialExperimental = true,
                startingImage = TestImage(bitmap, "native-test-fixture"), initialPhotoHeading = "90")
        } }
        compose.onNodeWithTag("detect_photo").performScrollTo().performClick()
        compose.waitUntil(30000) { compose.onAllNodes(androidx.compose.ui.test.hasText("ESTIMASI EKSPERIMEN", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("photo_coordinates").performScrollTo()
        compose.onNodeWithText("X — · Y — (belum dapat dihitung)").assertDoesNotExist()
        compose.onNodeWithTag("metric_position_map").assertExists()
        // Previously reselecting the same default Auto cleared the result while
        // unchanged LaunchedEffect keys never recalculated it: permanent "Menghitung".
        compose.onNodeWithText("Landmark, arah foto & parameter").performScrollTo().performClick()
        compose.onNodeWithText("Landmark fisik: Otomatis jika unik (eksperimen)").performScrollTo().performClick()
        compose.onNodeWithText("Otomatis jika unik (eksperimen)").performClick()
        compose.onNodeWithTag("photo_coordinates").performScrollTo()
        compose.onNodeWithText("X — · Y — (belum dapat dihitung)").assertDoesNotExist()
        compose.onNodeWithText("Menghitung…").assertDoesNotExist()
        compose.onNodeWithText("Tujuan ruangan: Pilih").performScrollTo().performClick()
        compose.onNodeWithText("A · Lab Komputer Informatika").performClick()
        compose.onNodeWithTag("calculate_photo_steps").performScrollTo().performClick()
        compose.onNodeWithTag("photo_total_steps").performScrollTo().assertExists()
    }
    @Test fun missingPhotoHeadingShowsReasonAndStillAllowsDiagnosticReport() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val original = MetricMap.parse(context.assets.open("object_depth/map.json").bufferedReader().use { it.readText() })
        val source = original.items.first { it.id == "meja1" }
        val fixtureMap = original.copy(items = original.items + source.copy(id = "fixture_hydrant", detectorClass = "hydrant", name = "Fixture hydrant"))
        val bitmap = instrumentation.context.assets.open("object_depth_smoke.jpg").use { BitmapFactory.decodeStream(it) }
        val profile = RangeProfile("hydrant", "height", .55, .01, .9, .1, 20.0)
        compose.setContent { MaterialTheme {
            ObjectDepthTestScreen(fixtureMap, listOf(profile), onBack = {}, initialExperimental = true,
                startingImage = TestImage(bitmap, "native-test-fixture"))
        } }
        compose.onNodeWithTag("detect_photo").performScrollTo().performClick()
        compose.waitUntil(30000) { compose.onAllNodes(androidx.compose.ui.test.hasTestTag("photo_coordinate_reason")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("photo_coordinate_reason").performScrollTo().assertExists()
        compose.onNodeWithText("Menghitung…").assertDoesNotExist()
        compose.onNodeWithText("Simpan laporan JSON").performScrollTo().assertIsEnabled()
    }
}
