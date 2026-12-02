package com.example.phraseecho.domain

/**
 * Heuristic initial weight calculator (no external word-frequency API required).
 *
 * Rules:
 * - WORD:
 *   - length <= 5  -> weight 70 (short, typically high-frequency words)
 *   - length 6-10  -> weight 50 (medium-length words)
 *   - length > 10  -> weight 30 (long, typically lower-frequency words)
 * - SENTENCE:
 *   - fixed weight 60
 *
 * Weight range: 1-100. Always computed in Repository.insert().
 */
object WeightCalculator {
    private const val SHORT_WORD_LENGTH = 5
    private const val MEDIUM_WORD_LENGTH = 10
    private const val SHORT_WORD_WEIGHT = 70
    private const val MEDIUM_WORD_WEIGHT = 50
    private const val LONG_WORD_WEIGHT = 30
    private const val SENTENCE_WEIGHT = 60

    /**
     * Computes initial weight (1-100) for [text] and [type].
     */
    fun calculate(text: String, type: EntryType): Int {
        return when (type) {
            EntryType.WORD -> calculateWordWeight(text)
            EntryType.SENTENCE -> SENTENCE_WEIGHT
        }
    }

    /** Computes weight for a single word based on trimmed character length. */
    private fun calculateWordWeight(text: String): Int {
        val length = text.trim().length

        return when {
            length <= SHORT_WORD_LENGTH -> SHORT_WORD_WEIGHT
            length <= MEDIUM_WORD_LENGTH -> MEDIUM_WORD_WEIGHT
            else -> LONG_WORD_WEIGHT
        }
    }
}

