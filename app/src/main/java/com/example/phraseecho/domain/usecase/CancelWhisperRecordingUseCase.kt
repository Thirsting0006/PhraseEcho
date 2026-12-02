package com.example.phraseecho.domain.usecase

import com.example.phraseecho.domain.manager.AudioRecorderManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

class CancelWhisperRecordingUseCase @Inject constructor(
    private val audioRecorder: AudioRecorderManager
) {
    data class Output(val fileDeleted: Boolean)

    suspend operator fun invoke(): Output = withContext(Dispatchers.IO) {
        val file = audioRecorder.stopRecording() ?: return@withContext Output(fileDeleted = false)
        val deleted = runCatching { file.delete() }.getOrDefault(false)
        Output(fileDeleted = deleted)
    }
}
