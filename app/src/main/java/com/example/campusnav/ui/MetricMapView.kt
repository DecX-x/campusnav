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
import com.example.campusnav.depth.*
import kotlin.math.min

@Composable internal fun MetricMapCanvas(map: MetricMap, pose: PoseEstimate?, route: MetricRoute?, selected: String?) {
    Card { Column(Modifier.padding(12.dp)) {
        Text("Denah metrik · ${if (map.ready) "terkonfirmasi" else "DRAFT"}", style = MaterialTheme.typography.titleMedium)
        Canvas(Modifier.fillMaxWidth().height(260.dp)) {
            val maxX = map.nodes.maxOf { it.point.x } + 2; val minX = map.nodes.minOf { it.point.x } - 2
            val maxY = map.nodes.maxOf { it.point.y } + 2; val minY = map.nodes.minOf { it.point.y } - 2
            val scale = min(size.width / (maxX - minX), size.height / (maxY - minY)).toFloat()
            fun p(v: MetricPoint) = Offset(((v.x - minX) * scale).toFloat(), ((maxY - v.y) * scale).toFloat())
            val nodes = map.nodes.associateBy { it.id }
            map.edges.forEach { drawLine(Color(0xff143b35), p(nodes.getValue(it.from).point), p(nodes.getValue(it.to).point), 5f) }
            route?.points?.zipWithNext()?.forEach { (a, b) -> drawLine(Color(0xffe18a28), p(a), p(b), 8f) }
            val paint = Paint().apply { color = android.graphics.Color.DKGRAY; textSize = 22f; isAntiAlias = true }
            map.items.filter { it.position != null }.forEach { item ->
                val point = p(item.position!!)
                drawCircle(if (item.id == selected) Color(0xffb970cf) else if (item.type == "landmark") Color(0xff167f66) else Color.White, 7f, point)
                drawContext.canvas.nativeCanvas.drawText(item.id, point.x + 8, point.y - 6, paint)
            }
            pose?.let { drawCircle(Color(0xff3286d7), 11f, p(it.position)); drawCircle(Color.White, 4f, p(it.position)) }
        }
        Text("Biru: estimasi kamera · hijau: landmark · oranye: rute · X kanan/Y atas", style = MaterialTheme.typography.bodySmall)
    } }
}
