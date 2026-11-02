package com.example.campusnav.depth

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class MetricNavigationTest {
    private fun suppliedMap():MetricMap {
        val p=listOf(File("src/main/assets/object_depth/map.json"),File("app/src/main/assets/object_depth/map.json")).first { it.isFile }
        return MetricMap.parse(p.readText())
    }
    @Test fun `real map is draft and graph length remains 95 point 5m`() {
        val map=suppliedMap()
        assertFalse(map.ready);assertTrue(map.warnings.isNotEmpty())
        assertEquals(95.5,map.edges.sumOf { it.distanceM },1e-6)
        assertEquals(7.0,map.items.first { it.id=="A" }.position!!.y,1e-6) // final JSON overrides CSV history
    }
    @Test fun `draft is never automatically promoted to valid navigation`() {
        val map=suppliedMap();val goal=map.items.first { it.id=="A" }
        assertNull(map.route(MetricPoint(31.0,2.0),goal))
        val route=map.route(MetricPoint(31.0,2.0),goal,allowDraft=true)!!
        assertTrue(route.previewOnly);assertEquals(5.0,route.distanceM,1e-6)
    }
    @Test fun `origin projected onto edge uses partial distance not nearest node jump`() {
        val map=suppliedMap();val goal=map.items.first { it.id=="A" }
        val route=map.route(MetricPoint(31.0,6.8),goal,allowDraft=true)!!
        assertEquals(.2,route.distanceM,1e-6)
        assertNull(map.route(MetricPoint(100.0,100.0),goal,allowDraft=true))
    }
    @Test fun `off corridor start is included in simulation and rejected for live navigation`() {
        val target=MetricItem("room","Ruangan","room","",MetricPoint(10.0,0.0),"B",true)
        val map=MetricMap("fixture",true,emptyList(),.7,
            listOf(MetricNode("A",MetricPoint(0.0,0.0)),MetricNode("B",MetricPoint(10.0,0.0))),
            listOf(MetricEdge("hall","01","A","B",10.0)),listOf(target))
        val start=MetricPoint(0.0,1.4)
        assertNull(map.route(start,target))
        val route=map.route(start,target,allowDraft=true)!!
        assertEquals(start,route.points.first());assertEquals(11.4,route.distanceM,1e-6)
        assertTrue(route.previewOnly)
        assertTrue(route.firstInstruction(0.0,.7).contains("kanan"))
    }
    @Test fun `real graph route follows corridor around corner and speaks turn from heading`() {
        val map=suppliedMap();val goal=map.items.first { it.id=="E" }
        val route=map.route(MetricPoint(31.0,2.0),goal,allowDraft=true)!!
        assertEquals(17.0,route.distanceM,1e-6)
        assertTrue(route.firstInstruction(0.0,.7).contains("kiri"))
        assertTrue(route.firstInstruction(90.0,.7).contains("Lanjut"))
    }
    @Test fun `voice destination matches actual renamed rooms without generic POI fallback`() {
        val map=suppliedMap()
        assertEquals("A",map.destination("bawa saya ke Ruangan B508")!!.id)
        assertEquals("A",map.destinationForVoice("bawa saya ke Lab Komputer Informatika")!!.id)
        assertEquals("M",map.destination("ke Kantor Informatika")!!.id)
        assertEquals("A",map.destination("ke ruangan A")!!.id)
        assertNull(map.destination("ke ruangan G"))
        assertNull(map.destination("ke informatika"))
    }
    @Test fun `safe session blocks unverified depth semantics even with known heading`() {
        val map=suppliedMap();val session=DepthSession(map,emptyList())
        val result=session.update(emptyList(),"meja1",90.0,60.0,1000,false,width=480,height=640)
        assertNull(result.pose);assertTrue(result.message.contains("DRAFT"))
    }
    @Test fun `single observation without heading cannot produce arbitrary XY`() {
        val map=suppliedMap();val session=DepthSession(map,emptyList())
        val result=session.update(emptyList(),"meja1",null,60.0,1000,true,width=480,height=640)
        assertNull(result.pose);assertTrue(result.message.contains("Kalibrasikan"))
    }
    @Test fun `experimental analytical position requires identity and three fresh stable views`() {
        val session=DepthSession(suppliedMap(),listOf(RangeProfile("meja","height",.8,.1,.5,1.0,8.0)))
        val boxes=listOf(ObjectBox("meja",.9f,.4,.3,.6,.5))
        assertNull(session.update(boxes,null,90.0,60.0,1000,true,width=480,height=640).pose)
        assertNull(session.update(boxes,"meja1",90.0,60.0,1500,true,width=480,height=640).pose)
        assertNull(session.update(boxes,"meja1",90.0,60.0,2000,true,width=480,height=640).pose)
        val pose=session.update(boxes,"meja1",90.0,60.0,2500,true,width=480,height=640).pose!!
        assertEquals(31.0,pose.position.x,1e-6);assertEquals(3.5,pose.position.y,1e-6)
        assertTrue(pose.experimental)
        assertNull(session.update(emptyList(),"meja1",90.0,60.0,3000,true,width=480,height=640).pose)
    }
    @Test fun `duplicate class detection is ambiguous and cannot select highest score as identity`() {
        val session=DepthSession(suppliedMap(),listOf(RangeProfile("meja","height",.8,.1,.5,1.0,8.0)))
        val boxes=listOf(ObjectBox("meja",.9f,.4,.3,.6,.5),ObjectBox("meja",.8f,.1,.3,.3,.5))
        val result=session.update(boxes,"meja1",90.0,60.0,1500,true,width=480,height=640)
        assertNull(result.pose);assertTrue(result.message.contains("ambigu"))
    }
    @Test fun `wrong aspect ratio and missing camera calibration cannot be silently accepted`() {
        val session=DepthSession(suppliedMap(),listOf(RangeProfile("meja","height",.8,.1,.5,1.0,8.0)))
        val result=session.update(emptyList(),"meja1",90.0,60.0,1500,true,width=640,height=480)
        assertNull(result.pose);assertTrue(result.message.contains("Rasio"))
    }
    @Test fun `long frame gap resets three-view confirmation instead of reviving old fix`() {
        val session=DepthSession(suppliedMap(),listOf(RangeProfile("meja","height",.8,.1,.5,1.0,8.0)))
        val boxes=listOf(ObjectBox("meja",.9f,.4,.3,.6,.5))
        for(t in listOf(1000L,1500L))assertNull(session.update(boxes,"meja1",90.0,60.0,t,true,width=480,height=640).pose)
        assertNotNull(session.update(boxes,"meja1",90.0,60.0,2000,true,width=480,height=640).pose)
        assertNull(session.update(boxes,"meja1",90.0,60.0,5001,true,width=480,height=640).pose)
    }
    @Test fun `even confirmed map cannot turn unverified calibration into safe pose`() {
        val original=suppliedMap()
        val map=original.copy(ready=true,warnings=emptyList(),items=original.items.map { it.copy(confirmed=true) })
        val session=DepthSession(map,listOf(RangeProfile("meja","height",.8,.1,.5,1.0,8.0,validated=true)))
        val result=session.update(listOf(ObjectBox("meja",.9f,.4,.3,.6,.5)),"meja1",90.0,60.0,1000,false,width=480,height=640)
        assertNull(result.pose);assertTrue(result.message.contains("Kalibrasi"))
    }
    @Test fun `border clipped landmark cannot produce a short fake distance`() {
        val session=DepthSession(suppliedMap(),listOf(RangeProfile("meja","height",.8,.1,.5,1.0,8.0)))
        val result=session.update(listOf(ObjectBox("meja",.9f,0.0,.3,.6,.5)),"meja1",90.0,60.0,1000,true,width=480,height=640)
        assertNull(result.pose);assertTrue(result.message.contains("terpotong"))
    }
    @Test fun `heading projecting camera off graph is rejected not snapped from across building`() {
        val session=DepthSession(suppliedMap(),listOf(RangeProfile("meja","height",.8,.1,.5,1.0,8.0)))
        val result=session.update(listOf(ObjectBox("meja",.9f,.4,.3,.6,.5)),"meja1",180.0,60.0,1000,true,width=480,height=640)
        assertNull(result.pose);assertTrue(result.message.contains("luar jalur"))
    }
    @Test fun `printer empirical profile requires its 9 by 16 calibration aspect not other classes 3 by 4`() {
        val session=DepthSession(suppliedMap(),listOf(RangeProfile("printer","height",.7,.05,.4,2.0,11.0,sourceAspectRatio=9.0/16)))
        val box=listOf(ObjectBox("printer",.9f,.4,.3,.6,.5))
        val wrong=session.update(box,"printer",0.0,60.0,1000,true,width=480,height=640)
        assertTrue(wrong.message.contains("Rasio"));assertNull(wrong.pose)
        val right=session.update(box,"printer",0.0,60.0,1500,true,width=360,height=640)
        assertFalse(right.message.contains("Rasio"))
    }
}
