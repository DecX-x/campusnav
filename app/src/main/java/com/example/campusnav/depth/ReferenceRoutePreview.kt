package com.example.campusnav.depth

import kotlin.math.ceil

/** Simulation only: reference-image heading is an assumption, not a measured phone heading. */
object ReferenceRoutePreview {
    fun message(route: MetricRoute, strideM: Double, referenceHeading: Double?, stored: Boolean,
        roomSide: String? = null): String {
        val heading = referenceHeading?.takeIf { it.isFinite() }
        val source = if (stored) "posisi tersimpan" else "posisi visual"
        if (heading == null) {
            val steps = ceil(route.distanceM / strideM).toInt()
            return "Perkiraan rute dari $source: ${route.destination.name}, sekitar $steps langkah. Arah hadap belum diketahui."
        }
        val legs = route.walkingLegs(strideM)
        if (legs.isEmpty()) return "Perkiraan rute dari $source, asumsi arah referensi: waypoint ${route.destination.name} sudah dekat."
        val directions = PhotoRouteGuidance.instructions(route, heading, strideM).joinToString(" ")
        return "Perkiraan rute dari $source, asumsi arah referensi: $directions Tujuan ${route.destination.name}." +
            (roomSide?.let { " $it" } ?: "")
    }
}
