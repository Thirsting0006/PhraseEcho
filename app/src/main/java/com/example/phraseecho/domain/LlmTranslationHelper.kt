package com.example.phraseecho.domain

import android.util.Log
import androidx.core.text.HtmlCompat
import com.example.phraseecho.data.repository.UserPreferencesRepository
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.json.JSONArray
import javax.inject.Inject
import javax.inject.Singleton
import java.util.concurrent.TimeUnit

@Singleton
class LlmTranslationHelper @Inject constructor(
    private val userPreferencesRepository: UserPreferencesRepository // Phase 097-4
) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val jsonParser = Json { ignoreUnknownKeys = true; isLenient = true }

    // Phase 096: Restore Multi-Language Support
    suspend fun translateAndAnalyze(
        text: String,
        sourceLang: String, // e.g., "English", "Spanish"
        targetLang: String
    ): Result<TranslationResult> {
        return try {
            // Phase 097-4: Dynamic Config - Read from Settings
            val currentKey = userPreferencesRepository.customApiKey.first()
                ?.takeIf { it.isNotBlank() }
                ?: return Result.failure(Exception("API Key is missing"))
            val currentModel = userPreferencesRepository.aiModel.first()

            // Validate API key format
            when {
                // Local model URL endpoints do not require key format validation
                currentKey.startsWith("http://") || currentKey.startsWith("https://") -> {
                    Log.d("LlmHelper", "Using local model endpoint: $currentKey")
                }
                // Blank key
                currentKey.isBlank() -> {
                    return Result.failure(Exception("API Key is missing"))
                }
                // Warn when a Google key format is used against OpenRouter
                currentKey.startsWith("AIza") -> {
                    Log.w("LlmHelper", "Warning: Using Google Key syntax (AIza...) with OpenRouter client")
                    Log.w("LlmHelper", "If you're using OpenRouter, the key should start with 'sk-or-v1-'")
                }
            }

            val prompt = """
                You are a professional language tutor.
                Source Language: $sourceLang
                Target Language: $targetLang

                Analyze the following text: "$text"
                
                Tasks:
                1. Check for grammar/spelling errors in the Source Language. Provide corrected text.
                2. Translate the text to $targetLang.
                3. Phonetic/Romanization Policy:
                   - If Source is Chinese: ALWAYS provide Pinyin with tone marks (e.g., "nǐ hǎo").
                   - If Source is Japanese: ALWAYS provide Romaji (e.g., "konnichiwa").
                   - If Source is Korean: ALWAYS provide Romanization (e.g., "annyeonghaseyo").
                   - If Source is English: Provide IPA ONLY if the input is a SINGLE WORD (no spaces). RETURN EMPTY STRING for phrases or sentences.
                   - If Source is Spanish/French/German/Italian/Portuguese: RETURN EMPTY STRING (standard pronunciation rules apply).
                   - For other languages: Provide IPA only for single words.
                   - IMPORTANT: Return empty string "" if phonetic is not needed.
                4. Explain grammar issues in $targetLang (if any).
                
                Return ONLY this JSON structure (no markdown, no extra text):
                {
                  "original_text": "$text",
                  "corrected_text": "...",
                  "translation": "...",
                  "phonetic": "",
                  "grammar_notes": "...",
                  "is_correction_needed": true/false
                }
                
                IMPORTANT: Return ONLY raw JSON. No Markdown. No ```json blocks.
            """.trimIndent()

            // Build OpenAI-compatible JSON request body
            val jsonBody = JSONObject()
            jsonBody.put("model", currentModel)
            jsonBody.put("messages", JSONArray().put(
                JSONObject().put("role", "user").put("content", prompt)
            ))
            // Omit response_format: json_object since many small models reject it; rely on prompt constraints.

            val request = Request.Builder()
                .url("https://openrouter.ai/api/v1/chat/completions")
                .addHeader("Authorization", "Bearer $currentKey")
                .addHeader("Content-Type", "application/json")
                // HTTP-Referer required by OpenRouter
                .addHeader("HTTP-Referer", "https://github.com/YourApp")
                .post(jsonBody.toString().toRequestBody("application/json".toMediaType()))
                .build()

            Log.d("LlmTranslationHelper", "Sending request to OpenRouter ($currentModel)...")

            val response = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                client.newCall(request).execute()
            }

            val responseBody = response.body?.string() ?: ""
            
            if (!response.isSuccessful) {
                Log.e("LlmTranslationHelper", "OpenRouter Error: $responseBody")
                return Result.failure(Exception("API Error: ${response.code}"))
            }

            // Parse OpenRouter (OpenAI-compatible) response
            val jsonResponse = JSONObject(responseBody)
            val content = jsonResponse.getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content")

            // Strip optional markdown code fences
            val cleanJson = content.trim()
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()

            Log.d("LlmTranslationHelper", "Clean Content: $cleanJson")

            val result = jsonParser.decodeFromString<TranslationResult>(cleanJson)
            
            // Sanitize AI response fields
            val sanitizedResult = sanitizeAiResponse(result)
            Result.success(sanitizedResult)

        } catch (e: Exception) {
            Log.e("LlmTranslationHelper", "Request failed", e)
            Result.failure(e)
        }
    }
    
    /**
     * Strips HTML/script markup from AI response fields.
     */
    private fun sanitizeAiResponse(result: TranslationResult): TranslationResult {
        return result.copy(
            translation = sanitizeHtml(result.translation),
            phonetic = sanitizeHtml(result.phonetic),
            corrected_text = sanitizeHtml(result.corrected_text),
            grammar_notes = sanitizeHtml(result.grammar_notes)
        )
    }
    
    /** Removes HTML tags from [text]. */
    private fun sanitizeHtml(text: String): String {
        if (text.isBlank()) return text
        
        return try {
            HtmlCompat.fromHtml(text, HtmlCompat.FROM_HTML_MODE_LEGACY).toString().trim()
        } catch (e: Exception) {
            Log.w("LlmTranslationHelper", "Failed to sanitize HTML: ${e.message}")
            // Fallback: strip angle-bracket tags
            text.replace(Regex("<[^>]*>"), "").trim()
        }
    }
}
