package com.example.campusnav.depth

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class YoloDecoderGoldenTest {
    @Test fun `actual TFLite anchors across all 42 images decode like reference Python NMS`() {
        val text=javaClass.getResourceAsStream("/yolo_decoder_cases.json")!!.bufferedReader().use{it.readText()}
        val root=JSONObject(text);val names=root.getJSONArray("classes").let { a->(0 until a.length()).map(a::getString) }
        val manifest=JSONObject(listOf(File("src/main/assets/object_depth/manifest.json"),File("app/src/main/assets/object_depth/manifest.json")).first{it.isFile}.readText())
        assertEquals(manifest.getJSONObject("files").getString("detector.tflite"),root.getString("modelSha256"))
        val cases=root.getJSONArray("cases");assertEquals(42,cases.length())
        for(i in 0 until cases.length()){
            val c=cases.getJSONObject(i);val raw=c.getJSONArray("raw");val values=FloatArray(raw.length()){raw.getDouble(it).toFloat()}
            val actual=YoloBoxDecoder.decode(values,names,640,c.getInt("anchors"),c.getInt("width"),c.getInt("height"),c.getDouble("scale"),c.getInt("padLeft"),c.getInt("padTop"))
            val expected=c.getJSONArray("expected")
            assertEquals(c.getString("id"),expected.length(),actual.size)
            for(j in 0 until expected.length()){
                val e=expected.getJSONObject(j);val box=e.getJSONArray("box")
                val match=actual.find { it.label==names[e.getInt("classId")] && kotlin.math.abs(it.confidence-e.getDouble("confidence"))<1e-5 &&
                    kotlin.math.abs(it.left-box.getDouble(0))<1e-5 && kotlin.math.abs(it.top-box.getDouble(1))<1e-5 &&
                    kotlin.math.abs(it.right-box.getDouble(2))<1e-5 && kotlin.math.abs(it.bottom-box.getDouble(3))<1e-5 }
                assertNotNull("${c.getString("id")} expected box $j",match)
            }
        }
    }
}
