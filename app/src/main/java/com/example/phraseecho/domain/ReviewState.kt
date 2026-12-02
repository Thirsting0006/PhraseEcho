package com.example.phraseecho.domain

/**
 * Review state snapshot used when computing the next review state.
 */
data class ReviewState(
    val level: Int,  // Proficiency level (1-5)
    val streak: Int  // Consecutive formal Good count
)

