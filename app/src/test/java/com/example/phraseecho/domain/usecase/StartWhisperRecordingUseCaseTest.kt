package com.example.phraseecho.domain.usecase

import com.example.phraseecho.domain.manager.AudioRecorderManager
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class StartWhisperRecordingUseCaseTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `returns disabled failure when groq is off`() {
        val audioRecorder: AudioRecorderManager = mock()
        val useCase = StartWhisperRecordingUseCase(audioRecorder)

        val output = useCase(groqEnabled = false)
        val failure = output as StartWhisperRecordingUseCase.Output.Failure

        assertEquals("请在设置中启用云端识别，或使用本地模式按钮", failure.message)
        verify(audioRecorder, never()).startRecording()
    }

    @Test
    fun `returns failure when recorder returns null`() {
        val audioRecorder: AudioRecorderManager = mock()
        val useCase = StartWhisperRecordingUseCase(audioRecorder)
        whenever(audioRecorder.startRecording()).thenReturn(null)

        val output = useCase(groqEnabled = true)
        val failure = output as StartWhisperRecordingUseCase.Output.Failure

        assertEquals("启动录音失败", failure.message)
    }

    @Test
    fun `returns success with file name when recording starts`() {
        val audioRecorder: AudioRecorderManager = mock()
        val useCase = StartWhisperRecordingUseCase(audioRecorder)
        val tempFile = temporaryFolder.newFile("recording.m4a")
        whenever(audioRecorder.startRecording()).thenReturn(tempFile)

        val output = useCase(groqEnabled = true)
        val success = output as StartWhisperRecordingUseCase.Output.Success

        assertEquals(tempFile.name, success.fileName)
    }
}
