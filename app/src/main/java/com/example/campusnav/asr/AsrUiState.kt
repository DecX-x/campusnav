package com.example.campusnav.asr

data class AsrUiState(
    val transcript: String = "Ucapkan tujuan",
    val instruction: String = "Sistem siap mendengarkan perintah tujuan kampus.",
    val isListening: Boolean = false,
    val matchedPoi: Poi? = null,
    val errorMessage: String? = null
)
