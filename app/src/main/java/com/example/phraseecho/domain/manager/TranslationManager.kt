package com.example.phraseecho.domain.manager

import android.util.Log
import com.example.phraseecho.domain.SupportedLanguage
import com.example.phraseecho.domain.TranslationHelper
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 141: Translation Manager
 * 
 * Responsibilities:
 * - Encapsulate ML Kit translation logic
 * - Manage model downloading and switching
 * - Abstract away userPreferencesRepository dependency from ViewModels
 * 
 * Benefits:
 * - ViewModels no longer need to know about ML Kit codes
 * - Centralized translation logic (can be reused by LibraryViewModel, etc.)
 * - Easier to test and maintain
 */
@Singleton
class TranslationManager @Inject constructor(
    private val translationHelper: TranslationHelper
) {
    companion object {
        private const val TAG = "TranslationManager"
    }
    
    /**
     * Translate text from source language to the explicit target selected by the caller.
     * 
     * @param text Text to translate (will be trimmed before translation)
     * @param sourceLanguage Source language (e.g., SupportedLanguage.ENGLISH)
     * @param targetLanguage Translation target; it is never read from UI or preferences here.
     * @return Result<String> Translation result or error
     * 
     * Example:
     * ```
     * translationManager.translate("Hello", SupportedLanguage.ENGLISH, SupportedLanguage.CHINESE)
     *     .onSuccess { translation -> println(translation) } // e.g. translated text
     *     .onFailure { error -> println(error.message) }
     * ```
     */
    suspend fun translate(
        text: String,
        sourceLanguage: SupportedLanguage,
        targetLanguage: SupportedLanguage
    ): Result<String> {
        val trimmedText = text.trim()
        if (trimmedText.isBlank()) {
            return Result.failure(Exception("Text is blank"))
        }
        
        val sourceKitCode = sourceLanguage.mlKitLanguage
        val targetKitCode = targetLanguage.mlKitLanguage

        if (sourceLanguage == targetLanguage) {
            return Result.success(trimmedText)
        }
        
        Log.d(TAG, "Translating from $sourceKitCode to $targetKitCode")
        
        // Check if model is ready
        val isModelReady = translationHelper.switchModel(sourceKitCode, targetKitCode)
        
        return if (isModelReady) {
            // Model ready, perform translation
            translationHelper.translate(trimmedText)
        } else {
            // Model not ready (downloading)
            Result.failure(Exception("Model downloading"))
        }
    }
    
    /**
     * Check if translation model is ready (downloaded and loaded)
     * 
     * @param sourceLanguage Source language
     * @return true if model is ready, false if downloading
     */
    suspend fun isModelReady(
        sourceLanguage: SupportedLanguage,
        targetLanguage: SupportedLanguage
    ): Boolean {
        val sourceKitCode = sourceLanguage.mlKitLanguage
        val targetKitCode = targetLanguage.mlKitLanguage

        if (sourceLanguage == targetLanguage) return true
        
        return translationHelper.switchModel(sourceKitCode, targetKitCode)
    }
    
    /**
     * Download translation model if needed
     * 
     * This is a convenience method that delegates to TranslationHelper.
     * ViewModels can call this during initialization to ensure models are ready.
     */
    suspend fun downloadModelIfNeeded(): Boolean {
        return try {
            translationHelper.downloadModelIfNeeded()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to download model", e)
            false
        }
    }
}
