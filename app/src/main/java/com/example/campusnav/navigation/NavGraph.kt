package com.example.campusnav.navigation

enum class NodeType {
    START_POINT,
    PATH,
    DECISION_POINT,
    POINT_OF_INTEREST
}

data class NavNode(
    val id: String,
    val name: String,
    val type: NodeType,
    val poiId: String? = null
)

data class NavEdge(
    val id: String,
    val from: String,
    val to: String,
    val direction: String,
    val distanceMeters: Double,
    val instruction: String,
    val landmark: String? = null
)

data class PoiNode(
    val id: String,
    val displayName: String,
    val nodeId: String,
    val aliases: List<String> = emptyList()
)

data class NavGraph(
    val nodes: List<NavNode>,
    val edges: List<NavEdge>,
    val pois: List<PoiNode>
) {
    private val adjacency: Map<String, List<NavEdge>> by lazy {
        buildMap {
            edges.forEach { edge ->
                put(edge.from, (get(edge.from) ?: emptyList()) + edge)
            }
        }
    }

    private val nodeById: Map<String, NavNode> by lazy {
        nodes.associateBy { it.id }
    }

    fun node(id: String): NavNode? = nodeById[id]

    fun neighborsOf(nodeId: String): List<NavEdge> = adjacency[nodeId] ?: emptyList()

    fun poiByAlias(alias: String): PoiNode? {
        val normalized = alias.lowercase().trim()
        return pois.firstOrNull { poi ->
            poi.id == normalized ||
                poi.displayName.equals(normalized, ignoreCase = true) ||
                poi.aliases.any { it.equals(normalized, ignoreCase = true) }
        }
    }

    fun poiById(id: String): PoiNode? = pois.firstOrNull { it.id == id }
}
