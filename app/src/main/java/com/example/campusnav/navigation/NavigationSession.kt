package com.example.campusnav.navigation

import com.example.campusnav.asr.Poi
import com.example.campusnav.asr.VoiceCommandProcessor
import com.example.campusnav.asr.VoiceCommandResult
import com.example.campusnav.speech.TtsEngine

sealed interface NavigationEvent {
    data class Started(val route: Route, val destinationName: String) : NavigationEvent
    data class DatasetRouteStarted(
        val route: CampusMapRoute,
        val startName: String,
        val destinationName: String,
        val instruction: String,
    ) : NavigationEvent
    data class StepSpoken(val index: Int, val total: Int, val instruction: String) : NavigationEvent
    data class Arrived(val destinationName: String) : NavigationEvent
    data class RouteProgressComplete(val instruction: String) : NavigationEvent
    data class Cancelled(val reason: String) : NavigationEvent
    data class Rejected(val message: String) : NavigationEvent
}

class NavigationSession(
    private val graph: NavGraph = CampusData.buildGraph(),
    private val startNodeId: String = "N001"
) {
    private var activeRoute: Route? = null
    private var activeDatasetRoute: CampusMapRoute? = null
    private var activeDestinationName: String? = null
    private var currentStepIndex: Int = -1
    private var lastInstruction: String? = null
    private var datasetEdges: List<CampusMapEdge> = emptyList()
    private var datasetTopologyProvided = false
    private var currentVisualLocation: String? = null
    private var datasetSegments: List<NavigationSpeechTemplates.DatasetSegment> = emptyList()
    private var datasetSegmentIndex = 0
    private var segmentStartSteps = 0L
    private var lastObservedSteps = 0L

    fun syncStepCount(totalSteps: Long) {
        lastObservedSteps = totalSteps
    }

    /** Cumulative session steps; advancing a route emits at most one instruction per update. */
    fun updateSteps(totalSteps: Long, tts: TtsEngine): NavigationEvent? {
        syncStepCount(totalSteps)
        if (activeDatasetRoute == null || datasetSegments.isEmpty()) return null
        val segment = datasetSegments[datasetSegmentIndex]
        if (totalSteps - segmentStartSteps < segment.steps) return null
        segmentStartSteps = totalSteps
        datasetSegmentIndex++
        if (datasetSegmentIndex == datasetSegments.size) {
            val destination = activeDestinationName ?: "tujuan"
            val message = "Perkiraan langkah selesai. Pastikan Anda berada di depan $destination."
            activeDatasetRoute = null
            datasetSegments = emptyList()
            activeDestinationName = null
            lastInstruction = message
            tts.speak(message, interrupt = false)
            return NavigationEvent.RouteProgressComplete(message)
        }
        val instruction = datasetSegments[datasetSegmentIndex].instruction
        lastInstruction = instruction
        tts.speak(instruction, interrupt = false)
        return NavigationEvent.StepSpoken(datasetSegmentIndex, datasetSegments.size, instruction)
    }

    fun updateDatasetTopology(edges: List<CampusMapEdge>) {
        datasetEdges = edges.toList()
        datasetTopologyProvided = true
    }

    /** Keep the latest confirmed visual node as the next voice route's origin. */
    fun updateCurrentLocation(label: String?) {
        val canonical = label?.let(com.example.campusnav.vision.VisionLocationLabels::displayName)
        if (canonical != null && canonical in CampusDatasetMap.nodePositions) currentVisualLocation = canonical
    }

    fun handle(rawTranscript: String, tts: TtsEngine): NavigationEvent {
        return when (val result = VoiceCommandProcessor.process(rawTranscript)) {
            is VoiceCommandResult.RepeatInstruction -> repeat(tts)

            is VoiceCommandResult.CancelNavigation -> {
                val message = InstructionGenerator.navigationCancelled()
                tts.speak(message)
                cancel()
            }

            is VoiceCommandResult.DestinationMatched -> startNavigation(result.poi, tts)

            is VoiceCommandResult.Unknown -> {
                val message = InstructionGenerator.commandNotRecognized()
                tts.speak(message)
                NavigationEvent.Rejected(message)
            }
        }
    }

    fun hasActiveRoute(): Boolean = activeRoute != null || activeDatasetRoute != null

    fun speakNextStep(tts: TtsEngine): NavigationEvent? {
        val route = activeRoute ?: return null
        val nextIndex = currentStepIndex + 1

        if (nextIndex >= route.steps.size) {
            return null
        }

        currentStepIndex = nextIndex
        val step = route.steps[nextIndex]
        val isLast = nextIndex == route.steps.lastIndex
        val instruction = InstructionGenerator.stepInstruction(step, isLast)
        lastInstruction = instruction

        tts.speak(instruction, interrupt = false)
        return NavigationEvent.StepSpoken(nextIndex, route.steps.size, instruction)
    }

    fun markArrived(tts: TtsEngine): NavigationEvent? {
        val route = activeRoute
        val datasetRoute = activeDatasetRoute
        if (route == null && datasetRoute == null) return null
        val destinationName = activeDestinationName ?: route?.destinationNode?.name
            ?: datasetRoute?.nodes?.lastOrNull()?.let(::spokenLocation)
            ?: return null
        val message = InstructionGenerator.arrived(destinationName)
        lastInstruction = message
        tts.speak(message)

        activeRoute = null
        activeDatasetRoute = null
        datasetSegments = emptyList()
        activeDestinationName = null
        currentStepIndex = -1
        return NavigationEvent.Arrived(destinationName)
    }

    private fun startNavigation(poi: Poi, tts: TtsEngine): NavigationEvent {
        val datasetDestination = datasetDestinationLabel(poi)
        if (datasetDestination != null && datasetTopologyProvided) {
            if (datasetEdges.isEmpty()) {
                val message = "Denah rute kampus belum siap. Tunggu sebentar, lalu ucapkan tujuan lagi."
                tts.speak(message)
                return NavigationEvent.Rejected(message)
            }
            val start = currentVisualLocation ?: run {
                val message = "Lokasi awal belum dikenali. Tunggu sampai node saat ini tampil, lalu ucapkan tujuan lagi."
                tts.speak(message)
                return NavigationEvent.Rejected(message)
            }
            val route = CampusDatasetMap.findRoute(start, datasetDestination, datasetEdges) ?: run {
                val message = "Belum ada jalur pada denah dari ${spokenLocation(start)} ke ${spokenLocation(datasetDestination)}."
                tts.speak(message)
                return NavigationEvent.Rejected(message)
            }
            val segments = NavigationSpeechTemplates.datasetSegments(route)
            val instruction = if (segments.isEmpty()) {
                "Anda sudah berada di tujuan, ${spokenLocation(datasetDestination)}."
            } else {
                "Anda sekarang berada di ${spokenLocation(start)}. ${segments.first().instruction}"
            }
            activeRoute = null
            activeDatasetRoute = route.takeIf { segments.isNotEmpty() }
            datasetSegments = segments
            datasetSegmentIndex = 0
            segmentStartSteps = lastObservedSteps
            activeDestinationName = poi.displayName
            currentStepIndex = 0
            lastInstruction = instruction
            tts.speak(instruction, interrupt = true)
            return NavigationEvent.DatasetRouteStarted(
                route = route,
                startName = spokenLocation(start),
                destinationName = poi.displayName,
                instruction = instruction,
            )
        }

        if (poi.id == "laboratorium" && datasetTopologyProvided) {
            val message = "Lab yang mana? Sebutkan nomor ruang atau nama lab, misalnya B lima nol delapan, B lima nol enam, Ilmu Komunikasi, atau Sistem Informasi."
            tts.speak(message)
            return NavigationEvent.Rejected(message)
        }

        val poiNode = resolvePoiNode(poi) ?: run {
            val message = InstructionGenerator.destinationNotFound()
            tts.speak(message)
            return NavigationEvent.Rejected(message)
        }

        val route = RouteFinder.findRoute(graph, startNodeId, poiNode.nodeId)
        if (route == null || route.steps.isEmpty()) {
            val message = InstructionGenerator.destinationNotFound()
            tts.speak(message)
            return NavigationEvent.Rejected(message)
        }

        activeRoute = route
        activeDatasetRoute = null
        datasetSegments = emptyList()
        activeDestinationName = poi.displayName
        currentStepIndex = -1

        tts.speak(InstructionGenerator.startNavigation(poi.displayName), interrupt = true)
        val startEvent = NavigationEvent.Started(route, poi.displayName)
        speakNextStep(tts)

        return startEvent
    }

    private fun resolvePoiNode(poi: Poi): PoiNode? {
        graph.poiById(poi.id)?.let { return it }

        // Current visual-dataset names map to the closest POI nodes in the
        // existing route graph. Keep the spoken destination specific even
        // where the prototype route graph only has a generic room node.
        val fallbackId = when {
            poi.id.startsWith("room_") || poi.id.startsWith("depan_lab_") -> "laboratorium"
            poi.id == "depan_musholla" -> "mushola"
            poi.id == "koridor_toilet" || poi.id == "toilet" -> "toilet"
            poi.id == "lift" -> "lift"
            poi.id.startsWith("koridor_") -> "ruang_kelas"
            else -> null
        }
        fallbackId?.let { graph.poiById(it) }?.let { return it }

        return graph.pois.firstOrNull { poiNode ->
            poiNode.displayName.equals(poi.displayName, ignoreCase = true) ||
                poiNode.aliases.any { it.equals(poi.displayName, ignoreCase = true) }
        }
    }

    private fun datasetDestinationLabel(poi: Poi): String? {
        val label = when {
            poi.id.startsWith("room_") -> "depan_lab_${poi.id.removePrefix("room_")}"
            poi.id == "mushola" -> "depan_musholla"
            else -> poi.id
        }
        return label.takeIf { it in CampusDatasetMap.nodePositions }
    }

    private fun spokenLocation(label: String): String =
        com.example.campusnav.vision.VisionLocationLabels.spokenName(label)

    private fun repeat(tts: TtsEngine): NavigationEvent {
        val instruction = lastInstruction ?: "Belum ada instruksi untuk diulang."
        tts.speak(instruction)
        return NavigationEvent.StepSpoken(
            if (activeDatasetRoute != null) datasetSegmentIndex else currentStepIndex,
            activeRoute?.steps?.size ?: datasetSegments.size,
            instruction,
        )
    }

    private fun cancel(): NavigationEvent {
        val message = InstructionGenerator.navigationCancelled()
        activeRoute = null
        activeDatasetRoute = null
        datasetSegments = emptyList()
        activeDestinationName = null
        currentStepIndex = -1
        return NavigationEvent.Cancelled(message)
    }
}
