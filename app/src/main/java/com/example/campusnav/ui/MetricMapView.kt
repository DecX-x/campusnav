package com.example.campusnav.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import com.example.campusnav.depth.*
import kotlin.math.min

@Composable internal fun MetricMapCanvas(map: MetricMap, pose: PoseEstimate?, route: MetricRoute?, selected: String?, compact: Boolean = false) {
    Card { Column(Modifier.padding(12.dp)) {
        Text("Denah metrik · ${if (map.ready) "terkonfirmasi" else "DRAFT"}", style = MaterialTheme.typography.titleMedium)
        Canvas(Modifier.fillMaxWidth().height(if (compact) 130.dp else 260.dp).testTag(if (compact) "home_position_map" else "metric_position_map")) {
            val maxX = map.nodes.maxOf { it.point.x } + 2; val minX = map.nodes.minOf { it.point.x } - 2
            val maxY = map.nodes.maxOf { it.point.y } + 2; val minY = map.nodes.minOf { it.point.y } - 2
            val scale = min(size.width / (maxX - minX), size.height / (maxY - minY)).toFloat()
            fun p(v: MetricPoint) = Offset(((v.x - minX) * scale).toFloat(), ((maxY - v.y) * scale).toFloat())
            val nodes = map.nodes.associateBy { it.id }
            map.edges.forEach { drawLine(Color(0xff143b35), p(nodes.getValue(it.from).point), p(nodes.getValue(it.to).point), 5f) }
            route?.points?.zipWithNext()?.forEach { (a, b) -> drawLine(Color(0xffe18a28), p(a), p(b), 8f) }
            val paint = Paint().apply { color = android.graphics.Color.DKGRAY; textSize = if (compact) 14f else 22f; isAntiAlias = true }
            map.items.filter { it.position != null }.forEach { item ->
                val point = p(item.position!!)
                drawCircle(if (item.id == selected) Color(0xffb970cf) else if (item.type == "landmark") Color(0xff167f66) else Color.White, 7f, point)
                drawContext.canvas.nativeCanvas.drawText(item.id, point.x + 8, point.y - 6, paint)
            }
            pose?.let {
                val camera = p(it.position)
                drawCircle(Color(0xff3286d7), 11f, camera); drawCircle(Color.White, 4f, camera)
                if (it.method != "visual_reference") {
                    val theta = Math.toRadians(it.headingDegrees)
                    drawLine(Color(0xff3286d7), camera, Offset(camera.x + kotlin.math.cos(theta).toFloat() * 24, camera.y - kotlin.math.sin(theta).toFloat() * 24), 4f)
                }
                paint.color = android.graphics.Color.rgb(30, 100, 190)
                drawContext.canvas.nativeCanvas.drawText("Kamera", camera.x + 12, camera.y + 25, paint)
            }
        }
        Text(if (pose == null) "Belum ada posisi kamera yang valid. Titik ruangan/landmark bukan posisi Anda." else if (pose.method == "visual_reference") "Biru: hipotesis kamera · oranye: simulasi · arah kamera tidak terukur" else "Biru: kamera · hijau: landmark · oranye: rute · X kanan/Y atas", style = MaterialTheme.typography.bodySmall)
    } }
}
