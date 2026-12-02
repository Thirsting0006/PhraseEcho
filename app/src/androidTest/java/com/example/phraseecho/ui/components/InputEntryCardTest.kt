package com.example.phraseecho.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.focus.FocusRequester
import com.example.phraseecho.domain.UiStrings
import java.util.Locale
import com.example.phraseecho.ui.viewmodel.AddEntryViewModel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class InputEntryCardTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun doneActionDismissesEditingInsteadOfAddingNewline() {
        var sourceText by mutableStateOf("")
        var doneActions = 0
        val strings = UiStrings.forLocale(Locale.US)

        composeRule.setContent {
            MaterialTheme {
                InputEntryCard(
                    recognizedText = sourceText,
                    translatedText = "",
                    duplicateReviewCount = null,
                    aiFeedbackInfo = null,
                    modelStatus = AddEntryViewModel.ModelDownloadStatus.Idle,
                    isTranslating = false,
                    isAiEnabled = false,
                    currentCategory = null,
                    focusRequester = FocusRequester(),
                    onValueChange = { sourceText = it },
                    onClear = {},
                    onTranslationChange = {},
                    onImeDone = { doneActions++ },
                    onManualAnalyze = {},
                    onCategoryClick = {},
                    uiStrings = strings
                )
            }
        }

        val sourceField = composeRule.onNode(hasSetTextAction())
        sourceField.performClick()
        sourceField.performTextInput("hola")
        sourceField.performImeAction()

        assertEquals("hola", sourceText)
        assertEquals(1, doneActions)
    }
}
