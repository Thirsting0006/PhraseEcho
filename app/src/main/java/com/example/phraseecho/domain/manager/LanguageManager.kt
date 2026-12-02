package com.example.phraseecho.domain.manager

import android.util.Log
import com.example.phraseecho.data.repository.UserPreferencesRepository
import com.example.phraseecho.domain.SupportedLanguage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 140: Global Language Manager
 * 
 * Single Source of Truth for language selection across the entire app.
 * 
 * Architecture:
 * - Application-scoped singleton (lives as long as the app)
 * - Eagerly started (loads immediately on app launch)
 * - All ViewModels inject this instead of subscribing to DataStore independently
 * 
 * Benefits:
 * - Zero time lag (all components read from the same cached value)
 * - No race conditions (single source of truth)
 * - No language leakage (ReviewScreen won't suddenly switch languages)
 */
@Singleton
class LanguageManager @Inject constructor(
    private val userPreferencesRepository: UserPreferencesRepository
) {
    // Application-scoped coroutine (survives ViewModel lifecycle)
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    
    /**
     * Global language state - shared by ALL ViewModels
     * 
     * Critical: Uses Eagerly to start immediately, not WhileSubscribed
     */
    val currentLanguage: StateFlow<SupportedLanguage?> =
        userPreferencesRepository.currentLanguage
            .stateIn(
                scope = applicationScope,
                started = SharingStarted.Eagerly,  // ✅ Start immediately, don't wait
                initialValue = SupportedLanguage.ENGLISH
            )

    /**
     * Update global language - propagates to all screens instantly
     */
    suspend fun setLanguage(language: SupportedLanguage) {
        Log.d("LanguageManager", "Setting global language to: ${language.code}")
        userPreferencesRepository.setLanguage(language)
    }

    init {
        Log.d("LanguageManager", "LanguageManager initialized (singleton)")
    }
}
