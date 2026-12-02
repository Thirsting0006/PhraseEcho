package com.example.phraseecho.ui.components

import androidx.compose.ui.unit.dp
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingFeedbackTokensTest {

    @Test
    fun matchesIosLightweightRingTreatment() {
        assertEquals(300.dp, RecordingFeedbackTokens.containerHeight)
        assertEquals(42.dp, RecordingFeedbackTokens.initialRadius)
        assertEquals(232.dp, RecordingFeedbackTokens.finalRadius)
        assertEquals(11.dp, RecordingFeedbackTokens.strokeWidth)
        assertEquals(0.24f, RecordingFeedbackTokens.maxAlpha)
        assertEquals(1_500, RecordingFeedbackTokens.durationMillis)
    }

    @Test
    fun keepsRecordingHintWithinSafeWidthAndUsesLargeCorners() {
        assertEquals(16.dp, RecordingFeedbackTokens.surfaceHorizontalPadding)
        assertEquals(260.dp, RecordingFeedbackTokens.surfaceMaxWidth)
        assertEquals(28.dp, RecordingFeedbackTokens.surfaceCornerRadius)
    }

    @Test
    fun shortRecordingHintWrapsItsContent() {
        val source = File(
            "src/main/java/com/example/phraseecho/ui/components/RecordingOverlay.kt"
        ).readText()

        assertTrue(source.contains(".wrapContentWidth()"))
    }
}
