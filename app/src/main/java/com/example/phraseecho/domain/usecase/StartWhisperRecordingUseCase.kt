package com.example.phraseecho.domain.usecase

import com.example.phraseecho.domain.manager.AudioRecorderManager
import javax.inject.Inject

class StartWhisperRecordingUseCase @Inject constructor(
    private val audioRecorder: AudioRecorderManager
) {

    sealed class Output {
        data class Success(val fileName: String) : Output()
        data class Failure(val message: String) : Output()
    }

    operator fun invoke(groqEnabled: Boolean): Output {
        if (!groqEnabled) {
            return Output.Failure("请在设置中启用云端识别，或使用本地模式按钮")
        }

        return try {
            val file = audioRecorder.startRecording()
                ?: return Output.Failure("启动录音失败")
            Output.Success(file.name)
        } catch (e: Exception) {
            Output.Failure(e.message ?: "录音失败")
        }
    }
}
