package com.example.phraseecho.domain.usecase

import com.example.phraseecho.domain.manager.AudioRecorderManager
import com.example.phraseecho.domain.manager.WhisperManager
import com.example.phraseecho.domain.model.TranscriptionResult
import com.example.phraseecho.domain.SupportedLanguage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.io.File

class StopWhisperRecordingUseCaseTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `returns failure when stop recording fails`() {
        runBlocking {
            val audioRecorder: AudioRecorderManager = mock()
            val whisperManager: WhisperManager = mock()
            val useCase = StopWhisperRecordingUseCase(audioRecorder, whisperManager)

            whenever(audioRecorder.stopRecording()).thenReturn(null)

            val output = useCase(SupportedLanguage.ENGLISH)
            val failure = output as StopWhisperRecordingUseCase.Output.Failure
            assertEquals("停止录音失败", failure.message)
        }
    }

    @Test
    fun `returns no input and deletes file when recording is too short`() {
        runBlocking {
            val audioRecorder: AudioRecorderManager = mock()
            val whisperManager: WhisperManager = mock()
            val useCase = StopWhisperRecordingUseCase(audioRecorder, whisperManager)
            val tempFile = createTempRecordingFile(size = 32)

            whenever(audioRecorder.stopRecording()).thenReturn(tempFile)

            val output = useCase(SupportedLanguage.ENGLISH)
            assertEquals(StopWhisperRecordingUseCase.Output.NoInput, output)
            assertFalse(tempFile.exists())
        }
    }

    @Test
    fun `returns no input when transcription is blank`() {
        runBlocking {
            val audioRecorder: AudioRecorderManager = mock()
            val whisperManager: WhisperManager = mock()
            val useCase = StopWhisperRecordingUseCase(audioRecorder, whisperManager)
            val tempFile = createTempRecordingFile(size = 2048)

            whenever(audioRecorder.stopRecording()).thenReturn(tempFile)
            whenever(whisperManager.transcribeAndCleanup(tempFile, SupportedLanguage.ENGLISH))
                .thenReturn(TranscriptionResult(text = ""))

            val output = useCase(SupportedLanguage.ENGLISH)

            assertEquals(StopWhisperRecordingUseCase.Output.NoInput, output)
        }
    }

    @Test
    fun `returns failure when transcription result contains error`() {
        runBlocking {
            val audioRecorder: AudioRecorderManager = mock()
            val whisperManager: WhisperManager = mock()
            val useCase = StopWhisperRecordingUseCase(audioRecorder, whisperManager)
            val tempFile = createTempRecordingFile(size = 2048)

            whenever(audioRecorder.stopRecording()).thenReturn(tempFile)
            whenever(whisperManager.transcribeAndCleanup(tempFile, SupportedLanguage.ENGLISH))
                .thenReturn(TranscriptionResult(text = "", error = "识别失败"))

            val output = useCase(SupportedLanguage.ENGLISH)
            val failure = output as StopWhisperRecordingUseCase.Output.Failure
            assertEquals("识别失败", failure.message)
        }
    }

    @Test
    fun `returns success when transcription succeeds`() {
        runBlocking {
            val audioRecorder: AudioRecorderManager = mock()
            val whisperManager: WhisperManager = mock()
            val useCase = StopWhisperRecordingUseCase(audioRecorder, whisperManager)
            val tempFile = createTempRecordingFile(size = 2048)

            whenever(audioRecorder.stopRecording()).thenReturn(tempFile)
            whenever(whisperManager.transcribeAndCleanup(tempFile, SupportedLanguage.ENGLISH))
                .thenReturn(TranscriptionResult(text = "hello world"))

            val output = useCase(SupportedLanguage.ENGLISH)
            val success = output as StopWhisperRecordingUseCase.Output.Success
            assertEquals("hello world", success.text)
            verify(whisperManager).transcribeAndCleanup(tempFile, SupportedLanguage.ENGLISH)
        }
    }

    private fun createTempRecordingFile(size: Int): File {
        val file = temporaryFolder.newFile("recording.m4a")
        file.writeBytes(ByteArray(size) { 1 })
        return file
    }
}
