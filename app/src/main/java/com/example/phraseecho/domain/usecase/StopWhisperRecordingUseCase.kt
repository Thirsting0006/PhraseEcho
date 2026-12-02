package com.example.phraseecho.domain.usecase

import com.example.phraseecho.domain.constants.AudioThresholds
import com.example.phraseecho.domain.SupportedLanguage
import com.example.phraseecho.domain.manager.AudioRecorderManager
import com.example.phraseecho.domain.manager.WhisperManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

class StopWhisperRecordingUseCase @Inject constructor(
    private val audioRecorder: AudioRecorderManager,
    private val whisperManager: WhisperManager
) {

    sealed class Output {
        data class Success(val text: String) : Output()
        data class Failure(val message: String) : Output()
        data object NoInput : Output()
    }

    suspend operator fun invoke(language: SupportedLanguage): Output = withContext(Dispatchers.IO) {
        val recordingFile = audioRecorder.stopRecording()
            ?: return@withContext Output.Failure("停止录音失败")

        if (recordingFile.length() < AudioThresholds.MIN_VALID_RECORDING_BYTES) {
            recordingFile.delete()
            return@withContext Output.NoInput
        }

        val result = whisperManager.transcribeAndCleanup(recordingFile, language)
        if (result.error != null) {
            Output.Failure(result.error)
        } else if (result.text.isBlank()) {
            Output.NoInput
        } else {
            Output.Success(result.text)
        }
    }
}
