package com.example.campusnav.navigation

import java.util.PriorityQueue

data class RouteStep(
    val edge: NavEdge,
    val fromNode: NavNode,
    val toNode: NavNode,
    val cumulativeDistanceMeters: Double
)

data class Route(
    val startNode: NavNode,
    val destinationNode: NavNode,
    val steps: List<RouteStep>
) {
    val totalDistanceMeters: Double
        get() = steps.lastOrNull()?.cumulativeDistanceMeters ?: 0.0
}

object RouteFinder {
    fun findRoute(graph: NavGraph, startNodeId: String, destinationNodeId: String): Route? {
        val start = graph.node(startNodeId) ?: return null
        val destination = graph.node(destinationNodeId) ?: return null

        if (startNodeId == destinationNodeId) {
            return Route(start, destination, emptyList())
        }

        val distances = mutableMapOf(startNodeId to 0.0)
        val previous = mutableMapOf<String, NavEdge>()
        val visited = mutableSetOf<String>()
        val queue = PriorityQueue<Pair<String, Double>>(compareBy { it.second })

        queue.add(startNodeId to 0.0)

        while (queue.isNotEmpty()) {
            val current = queue.poll() ?: break
            val currentId = current.first
            val currentDistance = current.second

            if (currentId in visited) continue
            visited.add(currentId)

            if (currentId == destinationNodeId) break

            for (edge in graph.neighborsOf(currentId)) {
                val neighborId = edge.to
                if (neighborId in visited) continue

                val newDistance = currentDistance + edge.distanceMeters
                val existing = distances[neighborId]
                if (existing == null || newDistance < existing) {
                    distances[neighborId] = newDistance
                    previous[neighborId] = edge
                    queue.add(neighborId to newDistance)
                }
            }
        }

        if (destinationNodeId !in previous && startNodeId != destinationNodeId) {
            return null
        }

        val edgePath = mutableListOf<NavEdge>()
        var current = destinationNodeId
        while (current != startNodeId) {
            val edge = previous[current] ?: return null
            edgePath.add(edge)
            current = edge.from
        }
        edgePath.reverse()

        val steps = mutableListOf<RouteStep>()
        var cumulative = 0.0
        for (edge in edgePath) {
            cumulative += edge.distanceMeters
            val fromNode = graph.node(edge.from) ?: return null
            val toNode = graph.node(edge.to) ?: return null
            steps.add(RouteStep(edge, fromNode, toNode, cumulative))
        }

        return Route(start, destination, steps)
    }
}
