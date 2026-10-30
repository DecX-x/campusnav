package com.example.campusnav.depth

import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Must run on an actual ARM64 device; compilation alone is NOT a passing device test. */
@RunWith(AndroidJUnit4::class)
class DetectorDeviceTest {
    @Test fun trainedYoloRunsInAndroidAndReturnsOriginalImageBoxes() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val bitmap=instrumentation.context.assets.open("object_depth_smoke.jpg").use { BitmapFactory.decodeStream(it) }
        assertNotNull(bitmap)
        YoloDetector(instrumentation.targetContext).use { detector ->
            val result=detector.detect(bitmap)
            assertEquals(480,result.width);assertEquals(640,result.height)
            val hydrant=result.boxes.filter { it.label=="hydrant" }.maxByOrNull { it.confidence }
            assertNotNull("Expected known hydrant fixture from training set (smoke only)",hydrant)
            assertTrue(hydrant!!.valid())
            assertTrue(hydrant.confidence>=.35f)
        }
        bitmap.recycle()
    }

    @Test fun realSevenMeterPrinterPhotoAndMapResolveToHorizontalRuas03WhenFacingLeft() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        val source=MetricMap.parse(context.assets.open("object_depth/map.json").bufferedReader().use{it.readText()})
        val metric=source.copy(items=source.items.map{if(it.id=="printer")it.copy(detectorClass="printer") else it})
        val profiles=DepthSession.profiles(context.assets.open("object_depth/range_profiles.json").bufferedReader().use{it.readText()})
        val bitmap=instrumentation.context.assets.open("printer_corridor_7m.jpg").use{BitmapFactory.decodeStream(it)}
        try {
            val frame=YoloDetector(context).use{it.detect(bitmap)}
            assertEquals(720,frame.width);assertEquals(1280,frame.height)
            val left=AutomaticCorridorLocalization.evaluate(metric,profiles,frame.boxes,frame.width,frame.height,null,180.0,1000)
            val pose=left.pose
            assertNotNull("printer 7m, camera facing left should locate on corridor: ${left.message}",pose)
            assertEquals("03",metric.segmentIdAt(pose!!.position))
            assertEquals(13.5,pose.position.y,.05)
            val route=metric.route(pose.position,metric.items.first{it.id=="A"},allowDraft=true)!!
            assertTrue(route.walkingLegs(metric.strideM).sumOf{it.steps}>0)
            val up=AutomaticCorridorLocalization.evaluate(metric,profiles,frame.boxes,frame.width,frame.height,null,90.0,2000)
            assertNotNull(up.pose)
            assertEquals("02",metric.segmentIdAt(up.pose!!.position))
        } finally { bitmap.recycle() }
    }

    @Test fun upHeadingOnTheSamePrinterPhotoProjectsToVerticalRuas02NotTheHorizontalCorridor() {
        val instrumentation=InstrumentationRegistry.getInstrumentation();val context=instrumentation.targetContext
        val map=MetricMap.parse(context.assets.open("object_depth/map.json").bufferedReader().use{it.readText()})
        val metric=map.copy(items=map.items.map{if(it.id=="printer")it.copy(detectorClass="printer") else it})
        val profiles=DepthSession.profiles(context.assets.open("object_depth/range_profiles.json").bufferedReader().use{it.readText()})
        val image=instrumentation.context.assets.open("printer_corridor_7m.jpg").use{BitmapFactory.decodeStream(it)}
        try {
            val frame=YoloDetector(context).use{it.detect(image)}
            val result=AutomaticCorridorLocalization.evaluate(metric,profiles,frame.boxes,frame.width,frame.height,null,90.0,1000)
            val pose=result.pose
            assertNotNull("90 degrees means up on the map; this projects to the vertical lower wing: ${result.message}",pose)
            assertEquals("02",metric.segmentIdAt(pose!!.position))
            // The predicted range can change after detector retraining; assert
            // the map geometry, not the previous checkpoint's hard-coded range.
            assertEquals(0.0,pose.position.x,.05)
            assertEquals(13.5-pose.empiricalDistanceM,pose.position.y,.05)
        } finally { image.recycle() }
    }

    @Test fun mappedHydrantPhotoProjectsToUserAddedRuas12Landmark() {
        val instrumentation=InstrumentationRegistry.getInstrumentation();val context=instrumentation.targetContext
        val metric=MetricMap.parse(context.assets.open("object_depth/map.json").bufferedReader().use{it.readText()})
        val hydrant=metric.items.single { it.id=="hydrant" }
        assertEquals(MetricPoint(38.0,26.0),hydrant.position)
        assertEquals("12",metric.segmentIdAt(hydrant.position!!))
        assertFalse("The user has not field-confirmed the new map item",hydrant.confirmed)
        val profiles=DepthSession.profiles(context.assets.open("object_depth/range_profiles.json").bufferedReader().use{it.readText()})
        val bitmap=instrumentation.context.assets.open("hydrant_ruas12.jpg").use{BitmapFactory.decodeStream(it)}
        try {
            val frame=YoloDetector(context).use{it.detect(bitmap)}
            val result=AutomaticCorridorLocalization.evaluate(metric,profiles,frame.boxes,frame.width,frame.height,null,0.0,1000)
            val pose=result.pose
            assertNotNull("Mapped hydration class should resolve with the measured point: ${result.message}",pose)
            assertEquals("hydrant",pose!!.landmarkId)
            assertEquals("12",metric.segmentIdAt(pose.position))
            assertEquals(26.0,pose.position.y,.05)
        } finally { bitmap.recycle() }
    }

}
