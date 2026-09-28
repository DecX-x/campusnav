package com.example.campusnav.vision

data class LocationPrediction(
    val label: String,
    val confidence: Float
)

interface LocationRecognizer {
    fun init(onReady: (Boolean) -> Unit)
    fun recognize(rgb: IntArray, width: Int, height: Int): LocationPrediction?
    fun release()
}
