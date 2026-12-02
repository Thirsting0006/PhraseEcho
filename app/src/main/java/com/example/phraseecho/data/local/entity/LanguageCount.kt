package com.example.phraseecho.data.local.entity

/** Number of entries for one persisted learning-language code. */
data class LanguageCount(
    val languageCode: String,
    val count: Int
)
