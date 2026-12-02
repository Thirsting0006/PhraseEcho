package com.example.phraseecho.data.local.entity

/**
 * Daily memory dynamics projection aggregated from review_logs by Room.
 */
data class DailyDynamics(
    /** Date string in YYYY-MM-DD format (e.g., "2026-01-03"). */
    val date: String,
    
    /**
     * Threshold-crossing net delta:
     * +1: Entry moved from Level < 3 to >= 3
     * -1: Entry moved from Level >= 3 to < 3
     *  0: No threshold crossing
     */
    val delta: Int,
    
    /**
     * Distinct entries reviewed with grade >= 2 (FUZZY or GOOD) on this day.
     * Multiple reviews of the same entry on the same day count once.
     */
    val activatingCount: Int
)
