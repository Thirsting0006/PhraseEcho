package com.example.phraseecho.domain.model

/**
 * Speech transcription result model.
 */
data class TranscriptionResult(
    val text: String,
    val error: String? = null
)
