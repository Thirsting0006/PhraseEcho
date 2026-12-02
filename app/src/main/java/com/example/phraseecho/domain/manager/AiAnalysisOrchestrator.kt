package com.example.phraseecho.domain.manager

import android.util.Log
import com.example.phraseecho.data.repository.EntryRepository
import com.example.phraseecho.domain.LlmTranslationHelper
import com.example.phraseecho.domain.TextNormalizer
import com.example.phraseecho.domain.TranslationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * AI translation & analysis orchestrator.
 * Coordinates LLM requests and background late-update enrichment of existing entries.
 */
@Singleton
class AiAnalysisOrchestrator @Inject constructor(
    private val llmTranslationHelper: LlmTranslationHelper,
    private val entryRepository: EntryRepository,
    private val saveMutex: Mutex // Provided by LogicModule
) {
    private val TAG = "AiAnalysisOrchestrator"

    /**
     * Runs AI analysis and applies a silent background late-update on success.
     */
    suspend fun analyzeAndLateUpdate(
        text: String,
        sourceLang: String,
        targetLang: String,
        langCode: String
    ): Result<TranslationResult> {
        Log.d(TAG, "开始 AI 分析编排: text='$text', lang=$langCode")
        
        val result = llmTranslationHelper.translateAndAnalyze(text, sourceLang, targetLang)
        
        result.onSuccess { translationResult ->
            // Perform background late update on Dispatchers.IO after AI analysis completes
            withContext(Dispatchers.IO) {
                performLateUpdate(translationResult, langCode)
            }
        }
        
        return result
    }

    /**
     * Silently fills missing translation or phonetic data without overwriting user edits.
     */
    private suspend fun performLateUpdate(result: TranslationResult, langCode: String) {
        val originalText = result.original_text.trim()
        val existingEntry = entryRepository.findDuplicateCandidate(originalText, langCode)
        
        if (existingEntry != null) {
            val currentTrans = existingEntry.translation
            val aiTrans = result.translation
            
            val normalizedCurrent = TextNormalizer.normalizeTranslation(currentTrans)
            val normalizedAi = TextNormalizer.normalizeTranslation(aiTrans)
            
            when {
                // Case 1: Blank translation -> fill with AI translation
                currentTrans.isBlank() -> {
                    Log.d(TAG, "Late Update: 补全空翻译")
                    saveMutex.withLock {
                        entryRepository.updateContentOnly(
                            id = existingEntry.id,
                            translation = aiTrans,
                            phonetic = result.phonetic.ifBlank { existingEntry.phonetic }
                        )
                    }
                }
                
                // Case 2: Logically identical translation -> fill missing phonetic
                normalizedCurrent == normalizedAi -> {
                    if (existingEntry.phonetic.isNullOrBlank() && result.phonetic.isNotBlank()) {
                        Log.d(TAG, "Late Update: 补全音标")
                        saveMutex.withLock {
                            entryRepository.updateContentOnly(
                                id = existingEntry.id,
                                translation = existingEntry.translation,
                                phonetic = result.phonetic
                            )
                        }
                    } else {
                        Log.d(TAG, "Late Update: 跳过（音标已存在或 AI 无音标）")
                    }
                }
                
                // Case 3: Different translation -> respect existing user data
                else -> {
                    Log.d(TAG, "Late Update: 跳过（已有翻译不同，尊重用户选择）")
                }
            }
        } else {
            Log.d(TAG, "Late Update: 未找到对应条目，跳过")
        }
    }

    /**
     * Returns whether the AI translation is a minor correction rather than a new meaning.
     */
    fun isCorrectionNotNewMeaning(current: String, ai: String): Boolean {
        val normCurrent = TextNormalizer.normalizeTranslation(current)
        val normAi = TextNormalizer.normalizeTranslation(ai)
        
        if (normCurrent == normAi) return true
        
        val isCJK = normCurrent.any { 
            it in '\u4E00'..'\u9FFF' || // Chinese
            it in '\u3040'..'\u30FF' || // Japanese
            it in '\uAC00'..'\uD7AF'    // Korean
        }
        
        return if (isCJK) {
            normAi.contains(normCurrent) || normCurrent.contains(normAi)
        } else {
            normAi.contains(normCurrent, ignoreCase = true)
        }
    }
}
