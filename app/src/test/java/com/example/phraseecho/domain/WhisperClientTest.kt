package com.example.phraseecho.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

class WhisperClientTest {

    @Test
    fun blankTranscriptionIsReturnedAsAnEmptyResult() {
        assertEquals(
            "",
            normalizeTranscriptionText("   ")
        )
    }

    @Test
    fun recognizedTranscriptionIsTrimmed() {
        assertEquals(
            "hello world",
            normalizeTranscriptionText(" hello world ")
        )
    }

    @Test
    fun transcriptionRequestDoesNotIncludeAnInstructionPrompt() {
        val source = File(
            "src/main/java/com/example/phraseecho/domain/WhisperClient.kt"
        ).readText()

        assertFalse(source.contains("addFormDataPart(\"prompt\""))
    }
}
