package com.example.phraseecho.domain

/** Complete identity of an async translation or AI request. */
data class TranslationRequestIdentity(
    val text: String,
    val sourceLanguageCode: String,
    val targetLanguageCode: String
)
