package com.example.phraseecho.domain

import android.util.Log
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TranslationHelper @Inject constructor() {

    private var translator = Translation.getClient(
        TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.ENGLISH)
            .setTargetLanguage(TranslateLanguage.CHINESE)
            .build()
    )

    private var currentSourceLanguage: String = TranslateLanguage.ENGLISH
    private var currentTargetLanguage: String = TranslateLanguage.CHINESE
    private var isModelDownloaded = false

    suspend fun downloadModelIfNeeded(): Boolean {
        return try {
            Log.d("TranslationHelper", "Starting model download...")
            val conditions = DownloadConditions.Builder()
                .requireWifi()
                .build()

            translator.downloadModelIfNeeded(conditions).await()
            isModelDownloaded = true
            Log.d("TranslationHelper", "Model download completed successfully")
            true
        } catch (e: Exception) {
            Log.e("TranslationHelper", "Model download failed", e)
            false
        }
    }

    suspend fun translate(text: String, retryCount: Int = 3): Result<String> {
        Log.d("TranslationHelper", "Translating: '$text'")

        if (text.isBlank()) {
            Log.w("TranslationHelper", "Empty text provided")
            return Result.failure(Exception("Empty text"))
        }

        // Ensure model is downloaded
        if (!isModelDownloaded) {
            Log.d("TranslationHelper", "Model not downloaded, downloading now...")
            val success = downloadModelIfNeeded()
            if (!success) {
                Log.e("TranslationHelper", "Model download failed, cannot translate")
                return Result.failure(Exception("Model not available"))
            }
            delay(1000) // Wait for model to be ready
        }

        var lastException: Exception? = null

        repeat(retryCount) { attempt ->
            try {
                Log.d("TranslationHelper", "Translation attempt ${attempt + 1}/$retryCount")
                val translatedText = translator.translate(text).await()
                Log.d("TranslationHelper", "Translation success: '$translatedText'")
                return Result.success(translatedText)
            } catch (e: Exception) {
                lastException = e
                Log.w("TranslationHelper", "Translation attempt ${attempt + 1} failed: ${e.message}", e)
                if (attempt < retryCount - 1) {
                    delay(1000) // Increased delay between retries
                }
            }
        }

        Log.e("TranslationHelper", "All translation attempts failed", lastException)
        return Result.failure(lastException ?: Exception("Translation failed after $retryCount attempts"))
    }

    /**
     * Switches the ML Kit translation model language pair.
     *
     * @param sourceLanguageCode ML Kit source language code
     * @param targetLanguageCode ML Kit target language code (defaults to Chinese)
     */
    suspend fun switchModel(sourceLanguageCode: String, targetLanguageCode: String = TranslateLanguage.CHINESE): Boolean {
        return try {
            // Skip switch when the language pair is unchanged
            if (currentSourceLanguage == sourceLanguageCode && currentTargetLanguage == targetLanguageCode) {
                Log.d("TranslationHelper", "Language pair unchanged, skipping switch")
                return true
            }

            Log.d("TranslationHelper", "Switching translation model: $sourceLanguageCode -> $targetLanguageCode")
            
            // Close the previous translator instance
            translator.close()
            
            // Create a new translator for the requested pair
            translator = Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(sourceLanguageCode)
                    .setTargetLanguage(targetLanguageCode)
                    .build()
            )
            
            currentSourceLanguage = sourceLanguageCode
            currentTargetLanguage = targetLanguageCode
            isModelDownloaded = false // Reset download flag for the new language pair
            
            // Download the new model if needed
            val success = downloadModelIfNeeded()
            if (success) {
                Log.d("TranslationHelper", "Model switch completed successfully")
            } else {
                Log.e("TranslationHelper", "Model switch failed")
            }
            success
        } catch (e: Exception) {
            Log.e("TranslationHelper", "Error switching translation model", e)
            false
        }
    }

    // TranslationHelper is a Singleton and should live for the entire app lifecycle
    // The translator should only be closed when the app process is killed
    // Do not call this method - it will cause "Translator has been closed" errors
    private fun close() {
        translator.close()
    }
}
