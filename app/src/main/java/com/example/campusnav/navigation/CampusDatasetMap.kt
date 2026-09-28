package com.example.campusnav.navigation

import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

data class CampusMapPoint(val x: Float, val y: Float)

/** Replay edge measured from annotation-centre gaps and accelerometer step pairs. */
data class CampusMapEdge(
    val sessionId: String,
    val fromLabel: String,
    val toLabel: String,
    val estimatedSteps: Int,
    val crossesCut: Boolean,
    val accelerometerStepEstimate: Int? = null,
)

data class CampusMapTraversal(
    val fromLabel: String,
    val toLabel: String,
    val estimatedSteps: Int,
    val crossesCut: Boolean,
    val accelerometerStepEstimate: Int? = null,
)

data class CampusMapRoute(
    val nodes: List<String>,
    val traversals: List<CampusMapTraversal>,
    val totalEstimatedSteps: Int,
    val crossesCut: Boolean,
)

enum class CampusMapTurn { STRAIGHT, LEFT, RIGHT, U_TURN }

/** Schematic node layout transcribed from the supplied floor-plan sketch (not to scale). */
object CampusDatasetMap {
    private const val MAP_ASPECT_RATIO = 1672f / 941f

    val nodePositions: Map<String, CampusMapPoint> = mapOf(
        "koridor_g" to CampusMapPoint(0.13f, 0.49f),
        "koridor_f" to CampusMapPoint(0.19f, 0.49f),
        "depan_lab_dkv" to CampusMapPoint(0.246f, 0.49f),
        "depan_lab_psi" to CampusMapPoint(0.296f, 0.49f),
        "koridor_e" to CampusMapPoint(0.378f, 0.49f),
        "koridor_b" to CampusMapPoint(0.566f, 0.444f),
        "depan_lab_b506" to CampusMapPoint(0.566f, 0.33f),
        "koridor_c" to CampusMapPoint(0.566f, 0.24f),
        "koridor_d" to CampusMapPoint(0.568f, 0.145f),
        "depan_lab_sif" to CampusMapPoint(0.75f, 0.128f),
        "depan_lab_ilkom" to CampusMapPoint(0.566f, 0.575f),
        "depan_lab_b508" to CampusMapPoint(0.566f, 0.666f),
        "koridor_a" to CampusMapPoint(0.572f, 0.81f),
        "depan_musholla" to CampusMapPoint(0.378f, 0.57f),
        "koridor_toilet" to CampusMapPoint(0.31f, 0.65f),
        "toilet" to CampusMapPoint(0.252f, 0.76f),
        "lift" to CampusMapPoint(0.13f, 0.62f),
    )

    /** Dijkstra over the sketch topology, weighted with estimated walking steps. */
    fun findRoute(start: String, destination: String, edges: List<CampusMapEdge>): CampusMapRoute? {
        if (start !in nodePositions || destination !in nodePositions) return null
        if (start == destination) return CampusMapRoute(listOf(start), emptyList(), 0, false)

        val distance = mutableMapOf(start to 0)
        val previous = mutableMapOf<String, CampusMapTraversal>()
        val visited = mutableSetOf<String>()
        val queue = PriorityQueue<Pair<String, Int>>(compareBy { it.second })
        queue.add(start to 0)

        while (queue.isNotEmpty()) {
            val state = queue.poll() ?: break
            val (current, cost) = state
            if (!visited.add(current)) continue
            if (current == destination) break
            for (edge in edges) {
                // A source-video cut is not a traversable campus hallway.
                // A separate schematic connector is included for any known
                // physical connection hidden by a cut.
                if (edge.crossesCut) continue
                val next = when (current) {
                    edge.fromLabel -> edge.toLabel
                    edge.toLabel -> edge.fromLabel
                    else -> continue
                }
                if (next in visited) continue
                val nextCost = cost + edge.estimatedSteps.coerceAtLeast(1)
                if (nextCost < (distance[next] ?: Int.MAX_VALUE)) {
                    distance[next] = nextCost
                    previous[next] = CampusMapTraversal(
                        fromLabel = current,
                        toLabel = next,
                        estimatedSteps = edge.estimatedSteps.coerceAtLeast(1),
                        crossesCut = edge.crossesCut,
                        accelerometerStepEstimate = edge.accelerometerStepEstimate,
                    )
                    queue.add(next to nextCost)
                }
            }
        }
        if (destination !in previous) return null

        val reverse = mutableListOf<CampusMapTraversal>()
        var current = destination
        while (current != start) {
            val step = previous[current] ?: return null
            reverse += step
            current = step.fromLabel
        }
        val route = reverse.asReversed()
        return CampusMapRoute(
            nodes = listOf(start) + route.map { it.toLabel },
            traversals = route,
            totalEstimatedSteps = route.sumOf { it.estimatedSteps },
            crossesCut = route.any { it.crossesCut },
        )
    }

    /** Relative turn inferred from three adjacent points in the schematic floor plan. */
    fun turnBetween(from: String, pivot: String, to: String): CampusMapTurn? {
        val a = nodePositions[from] ?: return null
        val b = nodePositions[pivot] ?: return null
        val c = nodePositions[to] ?: return null
        val incomingX = (b.x - a.x) * MAP_ASPECT_RATIO
        val incomingY = a.y - b.y
        val outgoingX = (c.x - b.x) * MAP_ASPECT_RATIO
        val outgoingY = b.y - c.y
        val cross = incomingX * outgoingY - incomingY * outgoingX
        val dot = incomingX * outgoingX + incomingY * outgoingY
        val angle = atan2(cross, dot)
        val degrees = Math.toDegrees(angle.toDouble())
        return when {
            abs(degrees) < 35.0 -> CampusMapTurn.STRAIGHT
            abs(degrees) > 145.0 -> CampusMapTurn.U_TURN
            sin(angle) > 0f -> CampusMapTurn.LEFT
            cos(angle) < 0f -> CampusMapTurn.U_TURN
            else -> CampusMapTurn.RIGHT
        }
    }
}
