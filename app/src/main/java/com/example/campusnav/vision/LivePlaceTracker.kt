package com.example.campusnav.vision

import com.example.campusnav.navigation.CampusMapEdge
import kotlin.math.abs
import kotlin.math.exp

/** Probabilities for all classes, including the weak alternatives that top-1 discards. */
data class LocationScores(val labels: List<String>, val probabilities: FloatArray) {
    companion object {
        /** Stable softmax; preserve the classifier's label order when exposing all scores. */
        fun fromLogits(labels: List<String>, logits: FloatArray): LocationScores? {
            if (labels.isEmpty() || labels.size != logits.size || logits.any { !it.isFinite() }) return null
            val maximum = logits.maxOrNull() ?: return null
            val exps = DoubleArray(logits.size) { exp((logits[it] - maximum).toDouble()) }
            val sum = exps.sum().takeIf { it.isFinite() && it > 0.0 } ?: return null
            return LocationScores(labels.toList(), FloatArray(logits.size) { (exps[it] / sum).toFloat() })
        }
    }

    fun bestPrediction(threshold: Float = 0f): LocationPrediction? {
        if (labels.size != probabilities.size || labels.isEmpty()) return null
        val best = probabilities.indices.maxByOrNull { probabilities[it] } ?: return null
        return probabilities[best].takeIf { it.isFinite() && it >= threshold }
            ?.let { LocationPrediction(labels[best], it) }
    }
}

/** Combines distinct camera headings over time and constrains confirmed jumps to map neighbors. */
class LivePlaceTracker(
    edges: List<CampusMapEdge>,
    private val windowMs: Long = 8_000L,
    private val minViews: Int = 3,
) {
    private data class View(val timeMs: Long, val heading: Float?, val scores: FloatArray)
    private val neighbors = mutableMapOf<String, MutableSet<String>>()
    private val views = ArrayDeque<View>()
    private var labels: List<String> = emptyList()
    private var confirmed: String? = null
    private var lastConfirmationMs = 0L

    init {
        for (edge in edges) {
            if (edge.crossesCut) continue
            neighbors.getOrPut(edge.fromLabel) { mutableSetOf() }.add(edge.toLabel)
            neighbors.getOrPut(edge.toLabel) { mutableSetOf() }.add(edge.fromLabel)
        }
    }

    fun add(scores: LocationScores, timeMs: Long, headingDegrees: Float?): LocationPrediction? {
        if (scores.labels.size != scores.probabilities.size || scores.labels.isEmpty()) return null
        if (scores.labels != labels || views.lastOrNull()?.timeMs?.let { timeMs < it } == true) {
            reset()
            labels = scores.labels.toList()
        }
        while (views.isNotEmpty() && timeMs - views.first().timeMs > windowMs) views.removeFirst()
        val heading = headingDegrees?.takeIf { it.isFinite() }?.let { ((it % 360f) + 360f) % 360f }
        val previous = views.lastOrNull()
        // Do not count adjacent near-duplicate video frames as independent views.
        val independent = if (heading != null && previous?.heading != null) {
            val difference = abs(heading - previous.heading)
            minOf(difference, 360f - difference) >= 25f
        } else {
            previous == null || timeMs - previous.timeMs >= 1_500L
        }
        if (independent) views.addLast(View(timeMs, heading, scores.probabilities.copyOf()))
        if (views.size < minViews) return null

        val average = FloatArray(labels.size)
        for (view in views) for (i in average.indices) average[i] += view.scores[i] / views.size
        val ranked = average.indices.sortedByDescending { average[it] }
        val top = ranked.first()
        val confidence = average[top]
        if (!confidence.isFinite() || confidence < 0.40f ||
            confidence - average[ranked.getOrElse(1) { top }] < 0.12f) return null

        val candidate = labels[top]
        val current = confirmed
        if (current != null && candidate != current &&
            // A cut is not traversable. Unknown topology cannot justify a jump.
            candidate !in neighbors[current].orEmpty()) {
            if (timeMs - lastConfirmationMs <= 15_000L) return null
            reset()
            return null
        }
        confirmed = candidate
        lastConfirmationMs = timeMs
        return LocationPrediction(candidate, confidence)
    }

    fun reset() {
        views.clear()
        labels = emptyList()
        confirmed = null
        lastConfirmationMs = 0L
    }
}
