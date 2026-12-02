package com.example.phraseecho.ui.viewmodel

import kotlinx.coroutines.flow.SharingStarted

/**
 * Shared ViewModel defaults.
 */
object ViewModelDefaults {
    /**
     * StateFlow subscription timeout in milliseconds for SharingStarted.WhileSubscribed().
     * 5 seconds survives configuration changes and brief background switches while
     * avoiding unnecessary upstream collection when idle.
     */
    const val SUBSCRIPTION_TIMEOUT_MS = 5_000L
    
    /** Pre-configured SharingStarted.WhileSubscribed(5000) strategy for stateIn(). */
    val WhileSubscribed = SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT_MS)
}
