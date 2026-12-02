package com.example.phraseecho.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.phraseecho.data.local.entity.Category
import com.example.phraseecho.domain.UiStrings
import com.example.phraseecho.ui.theme.UnifiedGreen
import com.example.phraseecho.ui.viewmodel.AddEntryViewModel

fun shouldShowInputTranslation(
    isTranslating: Boolean,
    translatedText: String,
    isFocused: Boolean = false
): Boolean = isTranslating || translatedText.isNotBlank() || isFocused

fun normalizeComposerInput(value: String): String = value
    .replace("\r\n", " ")
    .replace('\r', ' ')
    .replace('\n', ' ')

fun resolveInputPlaceholder(
    isRecognizing: Boolean,
    defaultPlaceholder: String,
    processingPlaceholder: String
): String = if (isRecognizing) processingPlaceholder else defaultPlaceholder

fun shouldShowReviewMarker(
    isRecognizing: Boolean,
    reviewCount: Int?,
    hasText: Boolean
): Boolean = !isRecognizing && reviewCount != null && hasText

fun shouldShowEditableInput(isRecognizing: Boolean): Boolean = !isRecognizing

/** Compact Home composer backed by the existing AddEntryViewModel state. */
@Composable
fun InputEntryCard(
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
    var sourceFocused by remember { mutableStateOf(false) }
    var translationFocused by remember { mutableStateOf(false) }
    val isComposerFocused = sourceFocused || translationFocused
    val shape = RoundedCornerShape(16.dp)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        color = MaterialTheme.colorScheme.surface,
        shape = shape,
        border = BorderStroke(
            width = if (isComposerFocused) 1.dp else 0.75.dp,
            color = if (isComposerFocused) {
                UnifiedGreen.copy(alpha = 0.85f)
            } else {
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
            }
        ),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize()
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            if (modelStatus is AddEntryViewModel.ModelDownloadStatus.Downloading) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = uiStrings.inputLoadingTranslation,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 28.dp),
                    contentAlignment = Alignment.TopStart
                ) {
                    if (isRecognizing) {
                        Text(
                            text = resolveInputPlaceholder(
                                isRecognizing = isRecognizing,
                                defaultPlaceholder = uiStrings.inputPlaceholder,
                                processingPlaceholder = uiStrings.processing
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                        )
                    } else if (shouldShowEditableInput(isRecognizing)) {
                        if (recognizedText.isEmpty()) {
                            Text(
                                text = uiStrings.inputPlaceholder,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                            )
                        }

                        BasicTextField(
                            value = recognizedText,
                            onValueChange = { onValueChange(normalizeComposerInput(it)) },
                            minLines = 1,
                            maxLines = 3,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Start
                            ),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { onImeDone() }),
                            cursorBrush = SolidColor(UnifiedGreen),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                                .onFocusChanged { sourceFocused = it.isFocused }
                        )
                    }
                }

                if (!isRecognizing && (recognizedText.isNotBlank() || translatedText.isNotBlank())) {
                    IconButton(
                        onClick = onClear,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Cancel,
                            contentDescription = uiStrings.inputClearHint,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (shouldShowInputTranslation(isTranslating, translatedText, translationFocused)) {
                if (isTranslating) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = uiStrings.inputAiAnalyzing,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    BasicTextField(
                        value = translatedText,
                        onValueChange = { onTranslationChange(normalizeComposerInput(it)) },
                        minLines = 1,
                        maxLines = 2,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Start
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { onImeDone() }),
                        cursorBrush = SolidColor(UnifiedGreen),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { translationFocused = it.isFocused }
                    )
                }
            }

            if (aiFeedbackInfo != null) {
                Text(
                    text = aiFeedbackInfo,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CurrentCategoryChip(
                    category = currentCategory,
                    onClick = onCategoryClick,
                    uiStrings = uiStrings
                )

                Spacer(Modifier.weight(1f))

                if (isAiEnabled) {
                    TextButton(
                        onClick = onManualAnalyze,
                        enabled = !isTranslating,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                alpha = 0.38f
                            )
                        )
                    ) {
                        if (isTranslating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = uiStrings.inputAiTranslate,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                if (shouldShowReviewMarker(
                        isRecognizing = isRecognizing,
                        reviewCount = duplicateReviewCount,
                        hasText = recognizedText.isNotBlank()
                    )
                ) {
                    if (isAiEnabled) {
                        Spacer(Modifier.width(8.dp))
                    }
                    Row(
                        modifier = Modifier.height(36.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Sync,
                            contentDescription = uiStrings.a11yTotalReviews,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = duplicateReviewCount.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}
