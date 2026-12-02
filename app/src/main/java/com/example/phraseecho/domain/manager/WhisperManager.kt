package com.example.phraseecho.domain.manager

import android.util.Log
import com.example.phraseecho.domain.SupportedLanguage
import com.example.phraseecho.domain.WhisperClient
import com.example.phraseecho.domain.model.TranscriptionResult
import java.io.File
import javax.inject.Inject

/**
 * Speech transcription helper wrapping WhisperClient calls and temporary audio cleanup.
 */
class WhisperManager @Inject constructor(
    private val whisperClient: WhisperClient
) {
    private val TAG = "WhisperManager"

    /**
     * Transcribes [file] for [language] and deletes the temporary audio file afterward.
     */
    suspend fun transcribeAndCleanup(file: File, language: SupportedLanguage): TranscriptionResult {
        return try {
            Log.d(TAG, "开始语音识别: file=${file.name}, lang=${language.code}")
            
            // 1. Call Whisper API
            val response = whisperClient.transcribe(file, language)
            
            // 2. Map result
            response.fold(
                onSuccess = { transcription ->
                    val sanitizedText = transcription.trim()
                    Log.d(TAG, "识别成功: '$sanitizedText'")
                    TranscriptionResult(text = sanitizedText)
                },
                onFailure = { error ->
                    Log.e(TAG, "识别失败", error)
                    TranscriptionResult(text = "", error = error.message ?: "识别失败")
                }
            )
        } catch (e: Exception) {
            Log.e(TAG, "识别过程中发生异常", e)
            TranscriptionResult(text = "", error = e.message ?: "未知识别异常")
        } finally {
            // 3. Always delete temporary recording file
            try {
                if (file.exists()) {
                    val deleted = file.delete()
                    Log.d(TAG, "临时录音文件清理: $deleted (path=${file.absolutePath})")
                }
            } catch (e: Exception) {
                Log.e(TAG, "清理临时文件失败", e)
            }
        }
    }
}
