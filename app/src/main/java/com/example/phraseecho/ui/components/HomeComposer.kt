package com.example.phraseecho.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import com.example.phraseecho.data.local.entity.Category
import com.example.phraseecho.domain.UiStrings
import com.example.phraseecho.ui.viewmodel.AddEntryViewModel

/**
 * The Add editor when it is docked above Home's action bar.
 *
 * Input state and translation remain owned by AddEntryViewModel; this
 * component only gives the existing editor its page-level placement.
 */
@Composable
fun HomeComposer(
    recognizedText: String,
    translatedText: String,
    duplicateReviewCount: Int?,
    aiFeedbackInfo: String?,
    modelStatus: AddEntryViewModel.ModelDownloadStatus,
    isTranslating: Boolean,
    isAiEnabled: Boolean,
    currentCategory: Category?,
    focusRequester: FocusRequester,
    onValueChange: (String) -> Unit,
    onClear: () -> Unit,
    onTranslationChange: (String) -> Unit,
    onImeDone: () -> Unit,
    onManualAnalyze: () -> Unit,
    onCategoryClick: () -> Unit,
    uiStrings: UiStrings,
    isRecognizing: Boolean = false,
    modifier: Modifier = Modifier
) {
    InputEntryCard(
        recognizedText = recognizedText,
        translatedText = translatedText,
        duplicateReviewCount = duplicateReviewCount,
        aiFeedbackInfo = aiFeedbackInfo,
        modelStatus = modelStatus,
        isTranslating = isTranslating,
        isAiEnabled = isAiEnabled,
        currentCategory = currentCategory,
        focusRequester = focusRequester,
        onValueChange = onValueChange,
        onClear = onClear,
        onTranslationChange = onTranslationChange,
        onImeDone = onImeDone,
        onManualAnalyze = onManualAnalyze,
        onCategoryClick = onCategoryClick,
        uiStrings = uiStrings,
        isRecognizing = isRecognizing,
        modifier = modifier.fillMaxWidth()
    )
}
