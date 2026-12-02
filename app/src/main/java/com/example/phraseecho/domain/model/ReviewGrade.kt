package com.example.phraseecho.domain.model

/**
 * Three-level blind-listening review grade.
 *
 * @param code Integer code persisted in SQLite
 */
enum class ReviewGrade(val code: Int) {
    /** Did not understand. */
    FORGOT(1),
    
    /** Partially understood; needs more practice. */
    FUZZY(2),
    
    /** Achieved usable comprehension in blind listening. */
    GOOD(3);
    
    companion object {
        /**
         * Converts a persisted integer code (1, 2, 3) to [ReviewGrade], or null if invalid.
         */
        fun fromCode(code: Int): ReviewGrade? {
            return values().firstOrNull { it.code == code }
        }
    }
}
