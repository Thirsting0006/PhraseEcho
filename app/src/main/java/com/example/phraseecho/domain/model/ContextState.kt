package com.example.phraseecho.domain.model

import com.example.phraseecho.data.local.entity.Entry

/**
 * On-demand surrounding context expansion state for the Review screen.
 */
sealed class ContextState {
    /** Collapsed (default state). */
    object Collapsed : ContextState()
    
    /** Loading surrounding entries. */
    object Loading : ContextState()
    
    /**
     * Expanded with surrounding entries captured near the anchor entry.
     *
     * @param satellitesBefore Entries captured before the anchor entry
     * @param satellitesAfter Entries captured after the anchor entry
     * @param timeRange Time window bounds for UI display
     */
    data class Expanded(
        val satellitesBefore: List<Entry>,
        val satellitesAfter: List<Entry>,
        val timeRange: Pair<Long, Long>
    ) : ContextState()
}
