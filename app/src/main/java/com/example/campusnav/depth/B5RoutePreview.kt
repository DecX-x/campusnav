package com.example.campusnav.depth

import java.util.PriorityQueue

/** Static simulation only. No arrival event or live-route activation. */
object B5RoutePreview {
    fun plan(map: MetricMap, pose: PoseEstimate?, destination: MetricItem?, nowMs: Long): MetricRoute? {
        if (pose == null || destination == null || nowMs < pose.timeMs || nowMs - pose.timeMs > 1800) return null
        return planFromPoint(map, pose.position, destination)
    }
    fun planCandidate(map: MetricMap, candidates: CandidatePositions?, destination: MetricItem?, nowMs: Long): MetricRoute? {
        val fresh = candidateForPreview(candidates, nowMs) ?: return null
        return planFromPoint(map, fresh.points.first(), destination ?: return null)
    }
    /** A frozen prior observation for simulation; it is never a live route. */
    fun planSnapshot(map: MetricMap, snapshot: CandidatePositions?, destination: MetricItem?, nowMs: Long): MetricRoute? {
        val saved = candidateForSnapshot(snapshot, nowMs) ?: return null
        return planFromPoint(map, saved.points.first(), destination ?: return null)
    }
    private fun planFromPoint(map: MetricMap, position: MetricPoint, destination: MetricItem): MetricRoute? {
        if (!position.finite() || destination.type != "room" || destination.position == null || destination.waypointNodeId == null || destination !in map.items) return null
        // Localize only against corridor edges, never a guessed door-access segment.
        val corridor = map.copy(edges = map.edges.filterNot { it.segmentId.startsWith("proposed-door-") })
        val projection = corridor.projectToEdge(position) ?: return null
        if (projection.distanceM > .05) return null
        val points = map.nodes.associate { it.id to it.point }.toMutableMap()
        val start = "__preview_start__"
        if (start in points) return null
        points[start] = projection.point
        val e = projection.edge
        val edges = map.edges + listOf(
            MetricEdge("__preview_a__", e.segmentId, start, e.from, projection.point.distance(points.getValue(e.from))),
            MetricEdge("__preview_b__", e.segmentId, start, e.to, projection.point.distance(points.getValue(e.to))))
        val costs = mutableMapOf(start to 0.0); val previous = mutableMapOf<String, String>()
        val queue = PriorityQueue<Pair<String, Double>>(compareBy { it.second }); queue += start to 0.0
        while (queue.isNotEmpty()) {
            val (id, cost) = queue.remove()
            if (cost > costs.getValue(id)) continue
            if (id == destination.waypointNodeId) {
                val path = mutableListOf(id); var current = id
                while (current in previous) { current = previous.getValue(current); path.add(0, current) }
                return MetricRoute(path.map(points::getValue), cost, destination, previewOnly = true)
            }
            for (edge in edges) {
                val next = when (id) { edge.from -> edge.to; edge.to -> edge.from; else -> continue }
                val candidate = cost + edge.distanceM
                if (candidate < (costs[next] ?: Double.POSITIVE_INFINITY)) {
                    costs[next] = candidate; previous[next] = id; queue += next to candidate
                }
            }
        }
        return null
    }
}
