package com.example.campusnav.depth

import org.junit.Assert.*
import org.junit.Test

class DepthMathTest {
    @Test fun `pinhole Z focal times height divided by pixels`() {
        assertEquals(3.0,DepthMath.opticalDepth(.5,1200.0,200.0)!!,1e-9)
        assertNull(DepthMath.opticalDepth(.5,1200.0,0.0))
        assertNull(DepthMath.opticalDepth(Double.NaN,1200.0,200.0))
    }
    @Test fun `slant distance is corrected for height difference before map XY`() {
        assertEquals(4.0,DepthMath.horizontalRange(5.0,4.0,1.0)!!,1e-9)
        assertNull(DepthMath.horizontalRange(1.0,3.0,1.0))
    }
    @Test fun `center bearing zero and pixel right is clockwise`() {
        assertEquals(0.0,DepthMath.bearingDegrees(.5,60.0)!!,1e-9)
        assertEquals(30.0,DepthMath.bearingDegrees(1.0,60.0)!!,1e-9)
        assertEquals(-30.0,DepthMath.bearingDegrees(0.0,60.0)!!,1e-9)
        assertNull(DepthMath.bearingDegrees(.5,Double.NaN))
    }
    @Test fun `known camera heading and landmark recover analytical camera coordinates`() {
        assertEquals(MetricPoint(2.0,4.0),DepthMath.positionFromLandmark(MetricPoint(5.0,4.0),3.0,0.0,0.0))
        val p=DepthMath.positionFromLandmark(MetricPoint(31.0,7.5),4.0,90.0,0.0)!!
        assertEquals(31.0,p.x,1e-9);assertEquals(3.5,p.y,1e-9)
    }
    @Test fun `right bearing rotates ray toward positive X when camera faces map up`() {
        val p=DepthMath.positionFromLandmark(MetricPoint(4.0,4.0),2.0,90.0,30.0)!!
        assertEquals(3.0,p.x,1e-9);assertEquals(4-Math.sqrt(3.0),p.y,1e-9)
    }
    @Test fun `camera yaw right-positive converts to counter-clockwise map heading`() {
        assertEquals(15.0, DepthMath.headingAfterCameraYaw(0.0, -15.0)!!, 1e-9)
        assertEquals(0.0, DepthMath.headingAfterCameraYaw(0.0, 0.0)!!, 1e-9)
        assertEquals(-15.0, DepthMath.headingAfterCameraYaw(0.0, 15.0)!!, 1e-9)
        assertNull(DepthMath.headingAfterCameraYaw(Double.NaN, 0.0))
    }
    @Test fun `reject nonfinite or negative coordinate inputs`() {
        assertNull(DepthMath.positionFromLandmark(MetricPoint(0.0,0.0),-1.0,0.0,0.0))
        assertNull(DepthMath.positionFromLandmark(MetricPoint(0.0,0.0),1.0,Double.NaN,0.0))
        assertEquals(-179.0,DepthMath.normalize(181.0),1e-9)
    }
    @Test fun `five degree heading error already affects 10m localization`() {
        assertTrue(DepthMath.sensitivityM(10.0,.5,5.0)>1.0)
    }
    @Test fun `empirical range uses normalized original image box without letterbox pixels`() {
        val profile=RangeProfile("printer","height",.6,.05,.4,2.0,11.0)
        assertEquals(3.0,profile.estimate(ObjectBox("printer",.9f,.3,.2,.5,.4))!!,1e-9)
        assertFalse(profile.estimateWithStatus(ObjectBox("printer",.9f,.3,.2,.5,.4))!!.extrapolated)
        assertNull(profile.estimate(ObjectBox("printer",.9f,.3,.2,.5,.21)))
        assertNull(profile.estimate(ObjectBox("meja",.9f,.3,.2,.5,.4)))
        assertNull(profile.estimate(ObjectBox("printer",.9f,0.0,.2,.5,.4)))
    }
    @Test fun `every class supports bounded out of calibration estimates and marks them extrapolated`() {
        for (label in listOf("hydrant", "kursi", "meja", "printer", "trashbin")) {
            val profile=RangeProfile(label,"height",.8,.1,.5,1.0,8.0)
            val outside=ObjectBox(label,.93f,.4,.3,.6,.38)
            val estimate=profile.estimateWithStatus(outside)!!
            assertEquals(label,10.0,estimate.distanceM,1e-9)
            assertTrue("$label extrapolation should be disclosed",estimate.extrapolated)
            assertEquals(estimate.distanceM,profile.estimate(outside)!!,1e-9)

            val beyondSafetyEnvelope=outside.copy(bottom=.34)
            assertNull("$label beyond the 2× bound must still be rejected",profile.estimateWithStatus(beyondSafetyEnvelope))
        }
    }
    @Test fun `decoder undoes padding to original portrait and performs class-aware NMS`() {
        val values=floatArrayOf(320f,320f,320f, 320f,320f,320f, 160f,160f,160f, 320f,320f,320f,
            .9f,.8f,.01f, .01f,.01f,.95f)
        for(i in 0 until 12)values[i]/=640f
        val boxes=YoloBoxDecoder.decode(values,listOf("meja","printer"),640,3,480,640,1.0,80,0)
        assertEquals(2,boxes.size)
        assertEquals(160.0/480,boxes[0].left,1e-9)
        assertEquals(.25,boxes[0].top,1e-9)
        assertEquals("printer",boxes[0].label)
    }
    @Test fun `NMS uses original unclipped box IoU before clipping border detections`() {
        val raw=floatArrayOf(-.4f,0f, .3f,.3f, 1.2f,.4f, .2f,.2f, .9f,.8f)
        val boxes=YoloBoxDecoder.decode(raw,listOf("meja"),640,2,640,640,1.0,0,0)
        assertEquals(2,boxes.size)
        assertTrue(boxes.all { it.valid() && it.clipped() })
    }
}
