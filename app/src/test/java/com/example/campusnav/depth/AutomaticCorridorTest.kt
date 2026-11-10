package com.example.campusnav.depth

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class AutomaticCorridorTest {
    private fun map()=MetricMap.parse(listOf(File("src/main/assets/object_depth/map.json"),File("app/src/main/assets/object_depth/map.json")).first{it.isFile}.readText())
    private fun profile(label:String="meja", feature:String="height", coefficient:Double=.8)=RangeProfile(label,feature,coefficient,.01,.9,.1,12.0,referenceFocal35mm=25.0)
    private val box=ObjectBox("meja",.89f,.35,.3,.65,.5)

    @Test fun `9 by 16 desk photo plus 90 heading localizes without manual FOV`() {
        val result=PhotoNavigationTest.evaluate(map(),listOf(profile()),listOf(box),720,1280,null,"A",90.0,Double.NaN,true,
            automaticGeometry=true)
        val pose=result.observation.pose!!
        assertEquals("corridor_centerline",pose.method);assertTrue(pose.experimental)
        assertEquals(31.0,pose.position.x,1e-6);assertEquals(3.5,pose.position.y,1e-6)
        assertTrue(pose.assumptions.any{it.contains("center-crop")})
        assertNotNull(result.navigation.route)
    }
    @Test fun `actual shipped desk profile accepts supported 9 by 16 crop in automatic mode`() {
        val text=listOf(File("src/main/assets/object_depth/range_profiles.json"),File("app/src/main/assets/object_depth/range_profiles.json")).first{it.isFile}.readText()
        val profiles=DepthSession.profiles(text)
        val input=ObjectBox("meja",.89f,.3,.4,.6,.54)
        val result=PhotoNavigationTest.evaluate(map(),profiles,listOf(input),720,1280,null,"A",90.0,Double.NaN,true,automaticGeometry=true)
        val fix=result.observation.pose!!
        assertEquals("corridor_centerline",fix.method)
        assertTrue(fix.empiricalDistanceM in 2.0..5.8)
        assertEquals(31.0,fix.position.x,1e-6)
        assertNotNull(result.navigation.route)
    }
    @Test fun `automatic photo keeps a bounded out of calibration estimate visibly marked`() {
        val longRangeBox=box.copy(bottom=.3 + .8/13.0)
        val fixture=MetricMap("fixture",false,emptyList(),.7,
            listOf(MetricNode("near",MetricPoint(0.0,0.0)),MetricNode("far",MetricPoint(0.0,30.0))),
            listOf(MetricEdge("hall","01","near","far",30.0)),
            listOf(MetricItem("landmark","Test landmark","landmark","meja",MetricPoint(0.0,0.0),null,false)))
        val result=AutomaticCorridorLocalization.evaluate(fixture,listOf(profile()),listOf(longRangeBox),720,1280,"landmark",-90.0,0)
        val pose=result.pose!!
        assertEquals(13.0,pose.empiricalDistanceM,1e-6)
        assertTrue(pose.rangeExtrapolated)
        assertTrue(result.message.contains("EKSPERIMEN"))
        assertTrue(pose.assumptions.any { it.contains("diekstrapolasi") })
    }
    @Test fun `photo crop normalization preserves height but scales width to reference canvas`() {
        val adapted=RangeImageNormalization.normalize(box,profile(),720,1280)!!
        assertEquals(.2,adapted.box.height,1e-9)
        assertEquals(.3*.75,adapted.box.width,1e-9)
        assertEquals(.5,adapted.box.centerX,1e-9)
        assertTrue(adapted.assumptions.any{it.contains("diasumsikan")})
    }
    @Test fun `wide crop normalization adjusts height instead of stretching pixels`() {
        val adapted=RangeImageNormalization.normalize(box,profile(),1080,1080)!!
        assertEquals(.2*.75,adapted.box.height,1e-9);assertEquals(.3,adapted.box.width,1e-9)
    }
    @Test fun `known EXIF zoom changes apparent size back to calibration scale`() {
        val zoomed=box.copy(top=.2,bottom=.6)
        val adapted=RangeImageNormalization.normalize(zoomed,profile(),480,640,25.0,2.0)!!
        assertEquals(.2,adapted.box.height,1e-9)
        assertEquals(4.0,profile().estimate(adapted.box)!!,1e-9)
    }
    @Test fun `clipped object cannot be recovered by crop normalization`() {
        assertNull(RangeImageNormalization.normalize(box.copy(left=0.0),profile(),720,1280))
    }
    @Test fun `opposite cardinal heading resolves opposite range-circle intersection`() {
        val up=CorridorRangeSolver.candidates(map(),MetricPoint(31.0,7.5),4.0,90.0)
        val down=CorridorRangeSolver.candidates(map(),MetricPoint(31.0,7.5),4.0,-90.0)
        assertEquals(1,up.size);assertEquals(1,down.size)
        assertEquals(3.5,up.single().y,1e-6);assertEquals(11.5,down.single().y,1e-6)
    }
    @Test fun `printer example selects horizontal Ruas 03 when camera faces left`() {
        val metric=map()
        val printer=metric.items.first { it.id=="printer" }
        val radius=6.66
        val horizontal=CorridorRangeSolver.candidates(metric,printer.position!!,radius,180.0).single()
        val vertical=CorridorRangeSolver.candidates(metric,printer.position!!,radius,90.0).single()
        assertEquals(13.5,horizontal.y,1e-6);assertEquals(radius,horizontal.x,1e-6)
        assertEquals("03",metric.segmentIdAt(horizontal))
        assertEquals(13.5-radius,vertical.y,1e-6);assertEquals("02",metric.segmentIdAt(vertical))
    }
    @Test fun `shared junction intersections are deduplicated rather than mistaken for ambiguity`() {
        val values=CorridorRangeSolver.candidates(map(),MetricPoint(0.0,15.5),2.0,90.0)
        assertEquals(1,values.size);assertEquals(13.5,values.single().y,1e-6)
    }
    @Test fun `multiple forward corridor positions are reported as ambiguous not ranked arbitrarily`() {
        val result=AutomaticCorridorLocalization.evaluate(map(),listOf(profile(coefficient=1.0)),listOf(box),720,1280,null,45.0,0)
        assertNull(result.pose);assertTrue(result.message.contains("sama-sama mungkin"))
        assertTrue(result.candidates.size >= 2)
        assertTrue(result.candidates.all { it.finite() })
    }
    @Test fun `missing heading wrong direction and absent calibration are clear failures`() {
        assertNull(AutomaticCorridorLocalization.evaluate(map(),listOf(profile()),listOf(box),720,1280,null,null,0).pose)
        assertNull(AutomaticCorridorLocalization.evaluate(map(),listOf(profile()),listOf(box),720,1280,null,0.0,0).pose)
        assertNull(AutomaticCorridorLocalization.evaluate(map(),emptyList(),listOf(box),720,1280,"meja1",90.0,0).pose)
    }
    @Test fun `automatic method cannot bypass normal production calibration mode`() {
        val result=PhotoNavigationTest.evaluate(map(),listOf(profile()),listOf(box),720,1280,"meja1","A",90.0,Double.NaN,false,automaticGeometry=true)
        assertNull(result.observation.pose);assertNull(result.navigation.route)
    }
    @Test fun `automatic live positions still require three fresh observations`() {
        val session=DepthSession(map(),listOf(profile()))
        for(time in listOf(1000L,1500L)) assertNull(session.update(listOf(box),"meja1",90.0,Double.NaN,time,true,width=720,height=1280,automaticGeometry=true).pose)
        val fix=session.update(listOf(box),"meja1",90.0,Double.NaN,2000,true,width=720,height=1280,automaticGeometry=true).pose!!
        assertEquals("corridor_centerline",fix.method)
        assertEquals(3.5,fix.position.y,1e-6)
    }
    @Test fun `fast stable frames eventually span the confirmation interval`() {
        val session=DepthSession(map(),listOf(profile()))
        val times=listOf(1000L,1250L,1500L,1750L,2000L)
        val results=times.map { session.update(listOf(box),"meja1",90.0,Double.NaN,it,true,width=720,height=1280,automaticGeometry=true) }
        assertTrue(results.take(4).all { it.pose==null })
        assertNotNull(results.last().pose)
        assertNotNull(session.update(listOf(box),"meja1",90.0,Double.NaN,2250,true,width=720,height=1280,automaticGeometry=true).pose)
    }
    @Test fun `stale ghost of same class does not make a fresh detection ambiguous`() {
        val ghost=box.copy(left=.1,right=.25,fresh=false)
        val result=AutomaticCorridorLocalization.evaluate(map(),listOf(profile()),listOf(box,ghost),720,1280,"meja1",90.0,1000)
        assertNotNull(result.pose)
        val ambiguous=AutomaticCorridorLocalization.evaluate(map(),listOf(profile()),listOf(box,ghost.copy(fresh=true)),720,1280,"meja1",90.0,1000)
        assertNull(ambiguous.pose)
    }
    @Test fun `slower frames can also confirm position without discarding the first sample`() {
        val session=DepthSession(map(),listOf(profile()))
        for(t in listOf(1000L,1700L)) assertNull(session.update(listOf(box),"meja1",90.0,Double.NaN,t,true,width=720,height=1280,automaticGeometry=true).pose)
        assertNotNull(session.update(listOf(box),"meja1",90.0,Double.NaN,2400,true,width=720,height=1280,automaticGeometry=true).pose)
    }
}
