package com.example.phraseecho.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.down
import androidx.compose.ui.test.up
import androidx.compose.ui.unit.dp
import com.example.phraseecho.domain.UiStrings
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class MainBottomBarTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun microphonePressStartsGroqImmediatelyAndReleaseStopsIt() {
        var systemSpeechClicks = 0
        var recordingStarts = 0
        var recordingStops = 0
        val strings = UiStrings.forLocale(Locale.US)

        composeRule.setContent {
            MaterialTheme {
                MainBottomBar(
                    uiStrings = strings,
                    isTextEmpty = true,
                    isSaving = false,
                    onRecordStart = { recordingStarts++ },
                    onRecordStop = { recordingStops++ },
                    onRecordCancel = {},
                    isRecording = false,
                    groqPressEnabled = true,
                    onCancellingChanged = {},
                    onSystemSpeechClick = { systemSpeechClicks++ },
                    onPlayClick = {},
                    onKeyboardClick = {},
                    onSaveClick = {},
                    onReviewClick = {}
                )
            }
        }

        composeRule.onNodeWithContentDescription(strings.settingsSttGroqHint)
            .performTouchInput {
                down(center)
                up()
            }

        assertEquals(1, recordingStarts)
        assertEquals(1, recordingStops)
        assertEquals(0, systemSpeechClicks)
    }

    @Test
    fun microphoneClickRemainsSystemSpeechActionWhenGroqHoldIsDisabled() {
        var systemSpeechClicks = 0
        val strings = UiStrings.forLocale(Locale.US)

        composeRule.setContent {
            MaterialTheme {
                MainBottomBar(
                    uiStrings = strings,
                    isTextEmpty = true,
                    isSaving = false,
                    onRecordStart = {},
                    onRecordStop = {},
                    onRecordCancel = {},
                    isRecording = false,
                    groqPressEnabled = false,
                    onCancellingChanged = {},
                    onSystemSpeechClick = { systemSpeechClicks++ },
                    onPlayClick = {},
                    onKeyboardClick = {},
                    onSaveClick = {},
                    onReviewClick = {}
                )
            }
        }

        composeRule.onNodeWithContentDescription(strings.systemSpeechClick).performClick()

        assertEquals(1, systemSpeechClicks)
    }

    @Test
    fun microphoneMatchesIosVisualSize() {
        val strings = UiStrings.forLocale(Locale.US)

        composeRule.setContent {
            MaterialTheme {
                MainBottomBar(
                    uiStrings = strings,
                    isTextEmpty = true,
                    isSaving = false,
                    onRecordStart = {},
                    onRecordStop = {},
                    onRecordCancel = {},
                    isRecording = false,
                    groqPressEnabled = false,
                    onCancellingChanged = {},
                    onSystemSpeechClick = {},
                    onPlayClick = {},
                    onKeyboardClick = {},
                    onSaveClick = {},
                    onReviewClick = {}
                )
            }
        }

        composeRule.onNodeWithContentDescription(strings.systemSpeechClick)
            .assertWidthIsEqualTo(60.dp)
            .assertHeightIsEqualTo(60.dp)
    }
}
