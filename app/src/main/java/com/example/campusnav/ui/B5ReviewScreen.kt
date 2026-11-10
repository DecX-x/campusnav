package com.example.campusnav.ui

import android.graphics.Paint
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.campusnav.depth.MetricRoute
import org.json.JSONObject

private data class B5Point(val id: String, val name: String, val kind: String, val x: Double?, val y: Double?)

/** Independent pixel-space display. This data is never passed to the routing engine. */
@Composable
internal fun B5ReviewScreen(onBack: () -> Unit, preview: MetricRoute? = null) {
    val context = LocalContext.current
    val loaded = remember {
        runCatching {
            val sketch = JSONObject(context.assets.open("b5_review/sketch.json").bufferedReader().use { it.readText() })
            val data = JSONObject(context.assets.open("b5_review/destinations.json").bufferedReader().use { it.readText() })
            require(data.getString("schema") == "campusnav.b5.destination-review")
            val arr = data.getJSONArray("destinations")
            val points = (0 until arr.length()).map { i ->
                val p = arr.getJSONObject(i); val image = p.optJSONObject("image")
                B5Point(p.getString("id"), p.getString("name"), p.optString("kind", "destination"), image?.getDouble("x"), image?.getDouble("y"))
            }
            val access = JSONObject(context.assets.open("b5_review/access_proposals.json").bufferedReader().use { it.readText() })
            require(access.getString("schema") == "campusnav.b5.access-proposals")
            Triple(sketch, points, access)
        }
    }
    var selected by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(onClick = onBack) { Text("← Kembali") }
        Text("Denah B5 · tinjauan", style = MaterialTheme.typography.headlineSmall)
        Text("DRAFT — pilihan titik sesuai JSON; posisi, jalur dan kalibrasi belum tervalidasi di lapangan. Bukan panduan berjalan.", color = MaterialTheme.colorScheme.error)
        if (preview != null) Text("SIMULASI STATIS menuju ${preview.destination.name}: dari posisi saat perintah diterima, bukan posisi live. Garis ungu belum diuji di lapangan.", color = MaterialTheme.colorScheme.error)
        loaded.onFailure { Text("Denah tidak dapat dibuka: ${it.message}", color = MaterialTheme.colorScheme.error) }
        loaded.getOrNull()?.let { (sketch, points, access) ->
            val placed = points.count { it.x != null && it.y != null }
            Text("$placed titik ditempatkan · ${points.size - placed} belum ditempatkan. Hijau: tujuan; oranye: objek kunci; biru putus: usulan akses belum diuji. Geser denah ke samping.")
            points.find { it.id == selected }?.let { Text("Dipilih: ${it.name}${if (it.x == null) " · belum ditempatkan" else " · ditandai lingkaran biru"}", style = MaterialTheme.typography.titleSmall) }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                Canvas(Modifier.width(733.dp).height(605.dp)) {
                    val sx = size.width / 733f; val sy = size.height / 605f
                    drawRect(Color(0xfff5f8f5))
                    val features = sketch.getJSONArray("features")
                    val paint = Paint().apply { color = android.graphics.Color.DKGRAY; textSize = 7f * sx; isAntiAlias = true }
                    for (i in 0 until features.length()) {
                        val f = features.getJSONObject(i); val r = f.optJSONObject("rect") ?: continue
                        val x = r.getDouble("x").toFloat() * sx; val y = r.getDouble("y").toFloat() * sy
                        val w = r.getDouble("width").toFloat() * sx; val h = r.getDouble("height").toFloat() * sy
                        drawRect(Color(0xffe4ece6), Offset(x, y), Size(w, h))
                        drawRect(Color(0xff92a898), Offset(x, y), Size(w, h), style = androidx.compose.ui.graphics.drawscope.Stroke(width = sx))
                        drawContext.canvas.nativeCanvas.drawText(f.optString("name").take(24), x + 3 * sx, y + 10 * sy, paint)
                    }
                    val routes = sketch.getJSONArray("routeLines")
                    for (i in 0 until routes.length()) {
                        val line = routes.getJSONObject(i); val a = line.getJSONObject("start"); val b = line.getJSONObject("end")
                        drawLine(Color(0xffc36b18), Offset(a.getDouble("x").toFloat()*sx, a.getDouble("y").toFloat()*sy), Offset(b.getDouble("x").toFloat()*sx, b.getDouble("y").toFloat()*sy), 2.5f*sx)
                    }
                    val accesses = access.getJSONArray("proposals")
                    for (i in 0 until accesses.length()) {
                        val line = accesses.getJSONObject(i); val a = line.getJSONObject("corridor"); val b = line.getJSONObject("door")
                        drawLine(Color(0xff1a5bb7), Offset(a.getDouble("x").toFloat()*sx, a.getDouble("y").toFloat()*sy), Offset(b.getDouble("x").toFloat()*sx, b.getDouble("y").toFloat()*sy), 2f*sx, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f*sx, 2f*sx)))
                    }
                    // Convert map coordinates back to the same 733×605 sketch space.
                    preview?.points?.zipWithNext()?.forEach { (a, b) ->
                        fun point(x: Double, y: Double) = Offset(((x - 31.0) * 209.0 / 26.0 + 524.0).toFloat()*sx, (414.0 - y * 209.0 / 26.0).toFloat()*sy)
                        drawLine(Color.White, point(a.x, a.y), point(b.x, b.y), 6f*sx)
                        drawLine(Color(0xff6a329f), point(a.x, a.y), point(b.x, b.y), 3f*sx)
                    }
                    points.forEach { p ->
                        if (p.x != null && p.y != null) {
                            val center = Offset(p.x.toFloat()*sx, p.y.toFloat()*sy)
                            if (p.id == selected) drawCircle(Color(0xff2358c4), 9f*sx, center)
                            drawCircle(if (p.kind == "landmark") Color(0xffc25b10) else Color(0xff138052), 4.5f*sx, center)
                        }
                    }
                }
            }
            OutlinedTextField(value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Cari nama titik") }, singleLine = true)
            points.filter { it.name.contains(query, ignoreCase = true) || it.id.equals(query, ignoreCase = true) }.forEach { p ->
                OutlinedButton(onClick = { selected = p.id }, modifier = Modifier.fillMaxWidth()) {
                    Text("${p.name} · ${if (p.kind == "landmark") "objek" else "tujuan"} · ${if (p.x == null) "belum ditempatkan" else "sudah ditempatkan"}")
                }
            }
        }
    }
}
