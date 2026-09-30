package com.example.campusnav.navigation

import kotlin.math.ceil
import com.example.campusnav.vision.VisionLocationLabels

/** Deterministic Indonesian phrases for location-aware navigation. */
object NavigationSpeechTemplates {
    /** Dataset capture convention: one spatially sampled image represents two steps. */
    const val STEPS_PER_SPATIAL_IMAGE = 2

    /** Initial walking-stride estimate; calibrate with real campus measurements before evaluation. */
    const val DEFAULT_STEP_LENGTH_METERS = 0.7

    fun spokenLocation(label: String): String {
        val place = VisionLocationLabels.spokenName(label)
        return if (place.isBlank()) "Lokasi belum dikenali."
        else "Anda sekarang berada di $place."
    }

    /** Convert a route edge length to a rounded-up step count for spoken guidance. */
    fun estimatedSteps(distanceMeters: Double, stepLengthMeters: Double = DEFAULT_STEP_LENGTH_METERS): Int {
        if (!distanceMeters.isFinite() || distanceMeters <= 0.0) return 0
        val safeStep = stepLengthMeters.takeIf { it.isFinite() && it > 0.0 } ?: DEFAULT_STEP_LENGTH_METERS
        return ceil(distanceMeters / safeStep).toInt().coerceAtLeast(1)
    }

    /** Step estimate only applies when each input represents a spatially sampled photo. */
    fun stepsForSpatialImages(imageCount: Int): Int = imageCount.coerceAtLeast(0) * STEPS_PER_SPATIAL_IMAGE

    fun routeStep(
        fromLocation: String,
        toLocation: String,
        direction: String,
        steps: Int,
        landmark: String? = null,
        isLast: Boolean = false,
    ): String {
        val count = steps.coerceAtLeast(1)
        val move = when (direction.trim().lowercase()) {
            "kanan", "belok kanan" -> "berjalan sekitar $count langkah, lalu belok ke kanan menuju ${readable(toLocation)}"
            "kiri", "belok kiri" -> "berjalan sekitar $count langkah, lalu belok ke kiri menuju ${readable(toLocation)}"
            "lurus", "maju" -> "maju sekitar $count langkah menuju ${readable(toLocation)}"
            else -> "berjalan sekitar $count langkah ke arah ${direction.trim().lowercase().ifBlank { "yang ditunjukkan" }} menuju ${readable(toLocation)}"
        }
        val landmarkText = landmark?.takeIf { it.isNotBlank() }?.let { " Perhatikan $it." }.orEmpty()
        val arrivalText = if (isLast) " Setelah itu, tujuan berada di dekat Anda." else ""
        return "Dari ${readable(fromLocation)}, silakan $move.$landmarkText$arrivalText"
    }

    /** Template for a future step/vision progress callback; not a step sensor implementation. */
    fun walkingProgress(
        currentLocation: String,
        steps: Int,
        direction: String = "maju",
        nextLocation: String? = null,
    ): String {
        val count = steps.coerceAtLeast(1)
        val move = when (direction.trim().lowercase()) {
            "kanan", "belok kanan" -> "berjalan sekitar $count langkah, lalu belok ke kanan"
            "kiri", "belok kiri" -> "berjalan sekitar $count langkah, lalu belok ke kiri"
            "maju", "lurus" -> "maju sekitar $count langkah"
            "kembali", "mundur" -> "berjalan kembali sekitar $count langkah"
            else -> "berjalan sekitar $count langkah ke arah ${direction.trim().lowercase()}"
        }
        val target = nextLocation?.takeIf { it.isNotBlank() }?.let { " menuju ${readable(it)}" }.orEmpty()
        return "${spokenLocation(currentLocation)} Silakan $move$target."
    }

    /** Full route overview from the detected current node, with sketch-based turn and step estimates. */
    fun datasetRoute(startLabel: String, destinationLabel: String, route: CampusMapRoute): String {
        val start = readable(startLabel)
        val destination = readable(destinationLabel)
        if (route.traversals.isEmpty()) {
            return "Anda sedang berada di $start. Anda sudah berada di tujuan, $destination."
        }

        val instructions = mutableListOf(
            "Anda sedang berada di $start.",
            "Untuk menuju $destination, ikuti perkiraan jalur pada denah.",
        )
        var index = 0
        while (index < route.traversals.size) {
            val traversal = route.traversals[index]
            val turn = turnBefore(route, index)
            var steps = traversal.estimatedSteps.coerceAtLeast(1)
            var toLabel = traversal.toLabel
            var next = index + 1
            while (next < route.traversals.size && turnBefore(route, next) == CampusMapTurn.STRAIGHT) {
                steps += route.traversals[next].estimatedSteps.coerceAtLeast(1)
                toLabel = route.traversals[next].toLabel
                next++
            }
            val to = readable(toLabel)
            val instruction = when (turn) {
                CampusMapTurn.LEFT -> "Setelah itu, hadap ke kiri, lalu berjalan lurus sekitar $steps langkah menuju $to."
                CampusMapTurn.RIGHT -> "Setelah itu, hadap ke kanan, lalu berjalan lurus sekitar $steps langkah menuju $to."
                CampusMapTurn.U_TURN -> "Setelah itu, putar balik, lalu berjalan lurus sekitar $steps langkah menuju $to."
                CampusMapTurn.STRAIGHT -> "Terus berjalan lurus sekitar $steps langkah menuju $to."
                null -> "Mulai dengan berjalan lurus sekitar $steps langkah menuju $to."
            }
            instructions += instruction
            index = next
        }
        instructions += "Ikuti petunjuk ini sampai Anda berada di depan $destination."
        return instructions.joinToString(" ")
    }

    private fun turnBefore(route: CampusMapRoute, index: Int): CampusMapTurn? {
        if (index <= 0) return null
        val previous = route.traversals[index - 1]
        val current = route.traversals[index]
        return CampusDatasetMap.turnBetween(previous.fromLabel, previous.toLabel, current.toLabel)
    }

    fun arrivedAtRoom(room: String, faceDirection: String = "kanan"): String =
        "Anda sekarang berada di depan pintu ${readable(room)}. Silakan hadap ke ${faceDirection.lowercase()}."

    fun navigationStarted(destination: String): String =
        "Baik, saya akan mengantar Anda menuju ${readable(destination)}."

    private fun readable(value: String): String = VisionLocationLabels.spokenName(value)
        .ifBlank { "lokasi tujuan" }
}
