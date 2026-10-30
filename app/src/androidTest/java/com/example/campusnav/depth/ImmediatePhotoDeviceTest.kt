package com.example.campusnav.depth

import android.graphics.BitmapFactory
import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.campusnav.ui.ObjectDepthTestScreen
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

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
    @Test fun croppedPortraitPhotoAndUpButtonComputePositionWithNoFovInput() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val original = MetricMap.parse(context.assets.open("object_depth/map.json").bufferedReader().use { it.readText() })
        val source = original.items.first { it.id == "meja1" }
        val fixtureMap = original.copy(items = original.items + source.copy(id = "fixture_hydrant", detectorClass = "hydrant", name = "Fixture hydrant"))
        val full = instrumentation.context.assets.open("object_depth_smoke.jpg").use { BitmapFactory.decodeStream(it) }
        // Real horizontal center crop: same image height, not distorted/stretched.
        val cropped = Bitmap.createBitmap(full, 60, 0, 360, 640)
        val profile = RangeProfile("hydrant", "height", .55, .01, .9, .1, 20.0)
        compose.setContent { MaterialTheme {
            ObjectDepthTestScreen(fixtureMap, listOf(profile), onBack = {}, initialExperimental = true,
                startingImage = TestImage(cropped, "native-crop-fixture"), initialFov = "")
        } }
        compose.onNodeWithText("↑ Atas").performScrollTo().performClick()
        compose.onNodeWithTag("detect_photo").performScrollTo().performClick()
        compose.waitUntil(30000) { compose.onAllNodes(androidx.compose.ui.test.hasText("PROYEKSI GARIS TENGAH KORIDOR", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("photo_coordinates").performScrollTo()
        compose.onNodeWithText("X — · Y — (belum dapat dihitung)").assertDoesNotExist()
        compose.onNodeWithTag("metric_position_map").assertExists()
    }

    @Test fun realPrinterPhotoFacingLeftProjectsToHorizontalRuas03() {
        val instrumentation=InstrumentationRegistry.getInstrumentation();val context=instrumentation.targetContext
        val source=MetricMap.parse(context.assets.open("object_depth/map.json").bufferedReader().use{it.readText()})
        // The published room/landmark map was intentionally not rewritten for the fixture.
        val adjusted=source.copy(items=source.items.map{if(it.id=="printer")it.copy(detectorClass="printer") else it})
        val profiles=DepthSession.profiles(context.assets.open("object_depth/range_profiles.json").bufferedReader().use{it.readText()})
        val bytes=instrumentation.context.assets.open("printer_corridor_7m.jpg").use{it.readBytes()}
        val temp=File.createTempFile("campusnav-printer-",".jpg",context.cacheDir);temp.writeBytes(bytes)
        val photo=TestImageLoader.load(context,android.net.Uri.fromFile(temp))
        try {
            compose.setContent { MaterialTheme {
                ObjectDepthTestScreen(adjusted,profiles,onBack={},initialExperimental=true,
                    startingImage=photo,initialPhotoHeading="180",initialFov="")
            } }
            compose.onNodeWithTag("detect_photo").performScrollTo().performClick()
            compose.waitUntil(30000){compose.onAllNodes(androidx.compose.ui.test.hasText("PROYEKSI GARIS TENGAH KORIDOR",substring=true)).fetchSemanticsNodes().isNotEmpty()}
            compose.onNodeWithTag("photo_coordinates").performScrollTo()
            compose.onNodeWithText("Jalur terpilih: Ruas 03",substring=true).assertExists()
            compose.onNodeWithText("Jalur terpilih: Ruas 02",substring=true).assertDoesNotExist()
            compose.onNodeWithText("Arah kamera saat FOTO diambil · sesuai sumbu DENAH",substring=true).assertExists()
            compose.onNodeWithText("← Kiri",substring=true).assertExists()
            compose.onNodeWithText("Tujuan ruangan: Pilih").performScrollTo().performClick()
            compose.onNodeWithText("A · Lab Komputer Informatika").performClick()
            compose.onNodeWithTag("calculate_photo_steps").performScrollTo().performClick()
            compose.onNodeWithTag("photo_total_steps").performScrollTo().assertExists()
        } finally { photo.bitmap.recycle();temp.delete() }
    }

    @Test fun demoOffersThreeYawOffsetsAndAppliesSuccessfulPhotoResultToHomeCallback() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val original = MetricMap.parse(context.assets.open("object_depth/map.json").bufferedReader().use { it.readText() })
        val source = original.items.first { it.id == "meja1" }
        val fixtureMap = original.copy(items = original.items + source.copy(id = "fixture_hydrant", detectorClass = "hydrant", name = "Fixture hydrant"))
        val bitmap = instrumentation.context.assets.open("object_depth_smoke.jpg").use { BitmapFactory.decodeStream(it) }
        val profile = RangeProfile("hydrant", "height", .55, .01, .9, .1, 20.0)
        var applied = false
        compose.setContent { MaterialTheme {
            ObjectDepthTestScreen(fixtureMap, listOf(profile), onBack = {}, initialExperimental = true,
                startingImage = TestImage(bitmap, "native-demo-fixture"), initialPhotoHeading = "90", demoMode = true,
                onApplyToHome = { _, frame, result, speech ->
                    applied = frame.boxes.any { it.label == "hydrant" } && result.observation.pose != null &&
                        result.navigation.route != null && speech.contains("Estimasi posisi") && speech.contains("langkah")
                })
        } }
        compose.onNodeWithText("Kiri · −15°").assertExists()
        compose.onNodeWithText("Normal · 0°").assertExists()
        compose.onNodeWithText("Kanan · +15°").assertExists()
        compose.onNodeWithText("Tujuan ruangan: Pilih").performScrollTo().performClick()
        compose.onNodeWithText("A · Lab Komputer Informatika").performClick()
        compose.onNodeWithTag("detect_photo").performScrollTo().performClick()
        compose.waitUntil(30000) { compose.onAllNodes(androidx.compose.ui.test.hasTestTag("apply_photo_home")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("photo_total_steps").performScrollTo().assertExists()
        compose.onNodeWithText("Apply at Home").performScrollTo().assertExists()
        compose.onNodeWithTag("apply_photo_home").performScrollTo().performClick()
        assertTrue("Valid photo result should be handed to the existing Home callback", applied)
    }

    @Test fun demoRequiresAnExplicitPhotoHeadingBeforeYawAdjustment() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val map = MetricMap.parse(context.assets.open("object_depth/map.json").bufferedReader().use { it.readText() })
        compose.setContent { MaterialTheme { ObjectDepthTestScreen(map, emptyList(), onBack = {}, demoMode = true) } }
        compose.onNodeWithText("Arah foto belum diketahui. Pilih arah hanya jika diketahui; jangan menebak.").assertExists()
        compose.onNodeWithText("Normal · 0°").assertIsNotEnabled()
        compose.onNodeWithText("→ Kanan · 0°").performClick()
        compose.onNodeWithText("✓ Normal · 0°").assertIsEnabled()
    }
}
