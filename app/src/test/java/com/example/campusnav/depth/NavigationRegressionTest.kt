package com.example.campusnav.depth

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class NavigationRegressionTest {
    private fun source()=listOf(File("src/main/assets/object_depth/map.json"),File("app/src/main/assets/object_depth/map.json")).first { it.isFile }.readText()
    private fun map()=MetricMap.parse(source())
    private fun profile()=RangeProfile("meja","height",.8,.1,.5,1.0,8.0)
    private fun boxes()=listOf(ObjectBox("meja",.9f,.4,.3,.6,.5))
    private fun pose(time:Long=1000)=PoseEstimate(MetricPoint(31.0,3.5),time,90.0,4.0,"meja1",true)

    @Test fun `single photo plus target supports explicit simulation without inventing three camera frames`() {
        val result=PhotoNavigationTest.evaluate(map(),listOf(profile()),boxes(),480,640,"meja1","A",90.0,60.0,true)
        assertNotNull(result.observation.pose);assertNotNull(result.navigation.route)
        assertEquals(3.5,result.navigation.route!!.distanceM,1e-8)
        assertTrue(result.navigation.message.startsWith("Perkiraan"));assertNull(result.groundTruthPositionErrorM)
    }
    @Test fun `photo known XY ground truth yields numeric error only for that image`() {
        val result=PhotoNavigationTest.evaluate(map(),listOf(profile()),boxes(),480,640,"meja1","A",90.0,60.0,true,MetricPoint(31.0,3.0))
        assertEquals(.5,result.groundTruthPositionErrorM!!,1e-8)
    }
    @Test fun `photo without heading is detection only not guessed camera coordinates`() {
        val result=PhotoNavigationTest.evaluate(map(),listOf(profile()),boxes(),480,640,"meja1","A",null,60.0,true)
        assertNull(result.observation.pose);assertNull(result.navigation.route);assertNull(result.groundTruthPositionErrorM)
    }
    @Test fun `photo empty or duplicate landmarks do not produce route`() {
        for(input in listOf(emptyList(),boxes()+boxes())){
            val result=PhotoNavigationTest.evaluate(map(),listOf(profile()),input,480,640,"meja1","A",90.0,60.0,true)
            assertNull(result.observation.pose);assertNull(result.navigation.route)
        }
    }
    @Test fun `photo refuses invalid FOV unplaced room and missing destination`() {
        assertNull(PhotoNavigationTest.evaluate(map(),listOf(profile()),boxes(),480,640,"meja1","A",90.0,Double.NaN,true).navigation.route)
        for(target in listOf("G","does_not_exist",null)){
            val result=PhotoNavigationTest.evaluate(map(),listOf(profile()),boxes(),480,640,"meja1",target,90.0,60.0,true)
            assertNull(result.navigation.route)
        }
    }
    @Test fun `photo normal mode cannot bypass draft or calibration rejection`() {
        val result=PhotoNavigationTest.evaluate(map(),listOf(profile()),boxes(),480,640,"meja1","A",90.0,60.0,false)
        assertNull(result.navigation.route);assertNull(result.observation.pose)
    }
    @Test fun `photo observation never increments live temporal confirmation buffer`() {
        val session=DepthSession(map(),listOf(profile()))
        repeat(5){assertNotNull(session.evaluateSnapshot(boxes(),"meja1",90.0,60.0,1000,true,width=480,height=640).pose)}
        assertNull(session.update(boxes(),"meja1",90.0,60.0,1000,true,width=480,height=640).pose)
        assertNull(session.update(boxes(),"meja1",90.0,60.0,1500,true,width=480,height=640).pose)
        assertNotNull(session.update(boxes(),"meja1",90.0,60.0,2000,true,width=480,height=640).pose)
    }
    @Test fun `navigation repeat must reject expired or future time even if route was previously available`() {
        val m=map();val target=m.items.first { it.id=="A" }
        assertNotNull(NavigationPlanner.plan(m,pose(),target,1000,90.0,true).route)
        assertNull(NavigationPlanner.plan(m,pose(),target,2801,90.0,true).route)
        assertNull(NavigationPlanner.plan(m,pose(),target,999,90.0,true).route)
    }
    @Test fun `lost or nonfinite heading must never speak forward or turn instruction`() {
        val m=map();val target=m.items.first { it.id=="A" }
        for(heading in listOf(null,Double.NaN,Double.POSITIVE_INFINITY)){
            assertNull(NavigationPlanner.plan(m,pose(),target,1000,heading,true).route)
            val route=m.route(pose().position,target,true)!!
            assertFalse(route.firstInstruction(heading,.7).contains("langkah"))
        }
    }
    @Test fun `experimental pose cannot enter normal navigation even with map ready flag`() {
        val m=map().copy(ready=true)
        assertNull(NavigationPlanner.plan(m,pose(),m.items.first { it.id=="A" },1000,90.0,false).route)
    }
    @Test fun `arbitrary destination injection and NaN snap radius cannot bypass graph gates`() {
        val m=map();val target=m.items.first { it.id=="A" }
        assertNull(m.route(MetricPoint(100.0,100.0),target,true,Double.NaN))
        assertNull(m.route(pose().position,target.copy(id="fake"),true))
        assertNull(m.route(pose().position,target.copy(name="fake room"),true))
    }
    @Test fun `parser rejects duplicate edges zero-length self edges and unsupported POI types`() {
        val duplicate=JSONObject(source());val edges=duplicate.getJSONArray("edges");edges.put(edges.getJSONObject(0))
        assertThrows(IllegalArgumentException::class.java){MetricMap.parse(duplicate.toString())}
        val self=JSONObject(source());val edge=self.getJSONArray("edges").getJSONObject(0)
        edge.put("to",edge.getString("from"));edge.put("distanceM",.005)
        assertThrows(IllegalArgumentException::class.java){MetricMap.parse(self.toString())}
        val type=JSONObject(source());type.getJSONArray("items").getJSONObject(0).put("type","teleport")
        assertThrows(IllegalArgumentException::class.java){MetricMap.parse(type.toString())}
        val weight=JSONObject(source());val changed=weight.getJSONArray("edges").getJSONObject(0)
        changed.put("distanceM",changed.getDouble("distanceM")+.005)
        assertThrows(IllegalArgumentException::class.java){MetricMap.parse(weight.toString())}
        val waypoint=JSONObject(source());val room=waypoint.getJSONArray("items").getJSONObject(0)
        room.put("waypointNodeId","n2")
        assertThrows(IllegalArgumentException::class.java){MetricMap.parse(waypoint.toString())}
        val axes=JSONObject(source());axes.getJSONObject("coordinateSystem").put("yAxis","down on drawing")
        assertThrows(IllegalArgumentException::class.java){MetricMap.parse(axes.toString())}
    }
    @Test fun `blank voice and several room names cannot choose an arbitrary destination`() {
        val m=map();assertNull(m.destination("  "))
        assertNull(m.destination("ke Lab Komputer Informatika atau Lab Ilmu Komunikasi"))
        assertNull(m.destination("jangan bawa saya ke Lab Komputer Informatika"))
    }
    @Test fun `every mapped room pair matches independent Floyd Warshall graph distances`() {
        val m=map();val n=m.nodes.size;val index=m.nodes.mapIndexed { i,v->v.id to i }.toMap()
        val distances=Array(n){DoubleArray(n){Double.POSITIVE_INFINITY}}
        for(i in 0 until n)distances[i][i]=0.0
        for(e in m.edges){val a=index.getValue(e.from);val b=index.getValue(e.to);distances[a][b]=minOf(distances[a][b],e.distanceM);distances[b][a]=distances[a][b]}
        for(k in 0 until n)for(i in 0 until n)for(j in 0 until n)distances[i][j]=minOf(distances[i][j],distances[i][k]+distances[k][j])
        val rooms=m.items.filter { it.type=="room" && it.waypointNodeId!=null }
        for(a in rooms)for(b in rooms){
            val start=m.nodes.first { it.id==a.waypointNodeId }.point
            val route=m.route(start,b,true)!!
            assertEquals("${a.id} to ${b.id}",distances[index.getValue(a.waypointNodeId!!)][index.getValue(b.waypointNodeId!!)],route.distanceM,1e-6)
        }
    }
}
