package com.example.phraseecho.domain

import kotlinx.serialization.Serializable

@Serializable
data class TranslationResult(
    val original_text: String = "",
    val corrected_text: String = "",
    val translation: String = "",
    val phonetic: String = "",
    val grammar_notes: String = "",
    val is_correction_needed: Boolean = false
)
