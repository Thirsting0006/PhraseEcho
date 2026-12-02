package com.example.phraseecho.domain.usecase

import com.example.phraseecho.domain.manager.AudioRecorderManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class CancelWhisperRecordingUseCaseTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `returns false when no recording file is present`() {
        runBlocking {
            val audioRecorder: AudioRecorderManager = mock()
            val useCase = CancelWhisperRecordingUseCase(audioRecorder)
            whenever(audioRecorder.stopRecording()).thenReturn(null)

            val output = useCase()
            assertEquals(false, output.fileDeleted)
        }
    }

    @Test
    fun `returns true when recording file is deleted`() {
        runBlocking {
            val audioRecorder: AudioRecorderManager = mock()
            val useCase = CancelWhisperRecordingUseCase(audioRecorder)
            val tempFile = temporaryFolder.newFile("recording.m4a")
            tempFile.writeBytes(ByteArray(16) { 1 })

            whenever(audioRecorder.stopRecording()).thenReturn(tempFile)

            val output = useCase()
            assertEquals(true, output.fileDeleted)
        }
    }
}
