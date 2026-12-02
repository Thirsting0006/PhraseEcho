package com.example.phraseecho.domain

import android.util.Log
import com.example.phraseecho.data.local.preferences.SecurePreferencesManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Groq Whisper API client using `whisper-large-v3-turbo` with fixed language
 * and temperature=0 for deterministic speech transcription.
 *
 * API docs: https://console.groq.com/docs/openai
 */
internal fun normalizeTranscriptionText(text: String): String = text.trim()

internal fun extractTranscriptionText(responseBody: String): String =
    normalizeTranscriptionText(JSONObject(responseBody).optString("text", ""))

@Singleton
class WhisperClient @Inject constructor(
    private val securePreferencesManager: SecurePreferencesManager
) {
    companion object {
        private const val TAG = "WhisperClient"
        private const val GROQ_API_URL = "https://api.groq.com/openai/v1/audio/transcriptions"
        private const val MODEL = "whisper-large-v3-turbo"
    }
    
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
    
    /**
     * Transcribes [audioFile] using Groq Whisper locked to [language] with temperature=0.
     *
     * @param audioFile Recorded audio file (.m4a, .mp3, .wav, etc.)
     * @param language Active learning language
     * @return Result containing the trimmed transcription text
     */
    suspend fun transcribe(audioFile: File, language: SupportedLanguage): Result<String> = withContext(Dispatchers.IO) {
        try {
            val apiKey = securePreferencesManager.getGroqApiKey()
            
            Log.d(TAG, "=== Groq Whisper API 调用 ===")
            Log.d(TAG, "文件: ${audioFile.name}, 大小: ${audioFile.length()} bytes")
            
            // Validate audio file
            if (!audioFile.exists()) {
                Log.e(TAG, "❌ 文件不存在: ${audioFile.absolutePath}")
                return@withContext Result.failure(Exception("Audio file not found"))
            }
            
            if (audioFile.length() == 0L) {
                Log.e(TAG, "❌ 文件为空: ${audioFile.name}")
                return@withContext Result.failure(Exception("Audio file is empty"))
            }
            
            if (apiKey.isBlank()) {
                Log.e(TAG, "❌ Groq API Key 未配置")
                return@withContext Result.failure(
                    Exception("请在设置中配置 Groq API Key")
                )
            }
            
            // Map canonical BCP-47 code to base ISO-639-1 language code
            val mappedLanguage = language.code.substringBefore('-').lowercase(Locale.ROOT)
            
            Log.d(TAG, "语言: ${language.code} → $mappedLanguage")
            
            // Build multipart request with locked language and deterministic temperature
            val requestBody = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart(
                    "file",
                    audioFile.name,
                    audioFile.asRequestBody("audio/m4a".toMediaType())
                )
                .addFormDataPart("model", MODEL)
                .addFormDataPart("language", mappedLanguage)    // Always enforce target language
                .addFormDataPart("temperature", "0")            // Deterministic output
                .build()
            
            val request = Request.Builder()
                .url(GROQ_API_URL)
                .addHeader("Authorization", "Bearer $apiKey")
                .post(requestBody)
                .build()
            
            Log.d(TAG, "发送请求 (temperature=0, language=$mappedLanguage)...")
            
            val response = client.newCall(request).execute()
            val responseBody = response.body?.string() ?: ""
            
            if (!response.isSuccessful) {
                Log.e(TAG, "❌ API 错误: ${response.code} - $responseBody")
                return@withContext Result.failure(
                    Exception("Groq API Error: ${response.code}")
                )
            }
            
            // Parse response JSON
            val transcription = extractTranscriptionText(responseBody)
            
            if (transcription.isBlank()) {
                Log.d(TAG, "未检测到有效语音")
            } else {
                Log.d(TAG, "✅ 识别成功: $transcription")
            }
            
            Result.success(transcription)
            
        } catch (e: Exception) {
            Log.e(TAG, "❌ 异常: ${e.message}", e)
            Result.failure(e)
        }
    }
}
