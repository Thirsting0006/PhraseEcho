package com.example.phraseecho.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InputEntryCardBehaviorTest {

    @Test
    fun translationFieldAppearsOnlyWhileLoadingOrAfterTranslationExists() {
        assertFalse(shouldShowInputTranslation(isTranslating = false, translatedText = ""))
        assertTrue(shouldShowInputTranslation(isTranslating = true, translatedText = ""))
        assertTrue(shouldShowInputTranslation(isTranslating = false, translatedText = "阳光"))
    }

    @Test
    fun pastedLineBreaksBecomeSpaces() {
        assertEquals(
            "la luz de sol brilla hoy",
            normalizeComposerInput("la luz de sol\r\nbrilla\nhoy")
        )
    }

    @Test
    fun recognitionUsesProcessingTextOnlyAfterRecordingIsReleased() {
        assertEquals(
            "点击输入",
            resolveInputPlaceholder(
                isRecognizing = false,
                defaultPlaceholder = "点击输入",
                processingPlaceholder = "正在识别中..."
            )
        )
        assertEquals(
            "正在识别中...",
            resolveInputPlaceholder(
                isRecognizing = true,
                defaultPlaceholder = "点击输入",
                processingPlaceholder = "正在识别中..."
            )
        )
        assertFalse(shouldShowEditableInput(isRecognizing = true))
        assertTrue(shouldShowEditableInput(isRecognizing = false))
    }

    @Test
    fun reviewMarkerAppearsOnlyForAnExistingDraftAfterRecognition() {
        assertTrue(shouldShowReviewMarker(isRecognizing = false, reviewCount = 3, hasText = true))
        assertFalse(shouldShowReviewMarker(isRecognizing = true, reviewCount = 3, hasText = true))
        assertFalse(shouldShowReviewMarker(isRecognizing = false, reviewCount = null, hasText = true))
        assertFalse(shouldShowReviewMarker(isRecognizing = false, reviewCount = 3, hasText = false))
    }
}
