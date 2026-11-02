package com.example.campusnav.depth

import java.util.Locale
import kotlin.math.abs

/** Human-readable photo-demo directions; explicitly estimates each leg from map stride. */
object PhotoRouteGuidance {
    fun instructions(route: MetricRoute, initialHeadingDegrees: Double?, strideM: Double): List<String> {
        val legs = route.walkingLegs(strideM)
        if (legs.isEmpty()) return listOf("Anda sudah dekat tujuan ${route.destination.name}; pastikan pintunya secara langsung.")

        var previous = initialHeadingDegrees?.takeIf { it.isFinite() }
        return legs.mapIndexed { index, leg ->
            val turn = previous?.let { DepthMath.normalize(leg.headingDegrees - it) } ?: 0.0
            val action = when {
                abs(turn) > 150 -> "Putar balik, lalu maju"
                turn > 30 -> "Hadap kiri, lalu maju"
                turn < -30 -> "Hadap kanan, lalu maju"
                else -> "Maju"
            }
            previous = leg.headingDegrees
            val lead = if (index == 0) "" else "Setelah itu, "
            "$lead$action sekitar ${leg.steps} langkah."
        }
    }

    fun narration(map: MetricMap, pose: PoseEstimate, route: MetricRoute): String {
        val totalSteps = route.walkingLegs(map.strideM).sumOf { it.steps }
        val steps = if (pose.method == "visual_reference") "Arah kamera tidak terukur; instruksi belok tidak tersedia." else instructions(route, pose.headingDegrees, map.strideM).joinToString(" ")
        val extrapolation = if (pose.rangeExtrapolated) "Jarak diekstrapolasi di luar rentang kalibrasi kelas; hasil lebih tidak pasti. " else ""
        return "Estimasi posisi dari foto: X ${meters(pose.position.x)}, Y ${meters(pose.position.y)}. " +
            "Menuju ${route.destination.name}, sekitar $totalSteps langkah. " +
            "$steps ${extrapolation}Ini simulasi dari satu foto, bukan posisi live atau panduan berjalan tervalidasi."
    }

    private fun meters(value: Double) = "%.2f".format(Locale.US, value)
}
