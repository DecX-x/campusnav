package com.example.campusnav.depth

/** Straight coordinate difference, not a corridor path or walking instruction. */
fun coordinateTranslation(origin: MetricPoint?, destination: MetricPoint?): MetricPoint? {
    if (origin == null || destination == null || !origin.finite() || !destination.finite()) return null
    return MetricPoint(destination.x - origin.x, destination.y - origin.y).takeIf { it.finite() }
}
