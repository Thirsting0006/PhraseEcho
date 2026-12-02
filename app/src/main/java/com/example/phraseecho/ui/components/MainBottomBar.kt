package com.example.phraseecho.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.dp
import com.example.phraseecho.ui.theme.UnifiedGreen
import com.example.phraseecho.ui.theme.PhraseEchoColors
import com.example.phraseecho.domain.UiStrings

/**
 * Phase 125 - Task 2: Extracted Bottom Action Bar Component
 * Phase 138 - Task 1-2: Upgraded to Whisper Recording with Gesture Control
 * 
 * This component encapsulates the bottom dock bar logic including:
 * - Left button: Play (when text exists) / Keyboard (when empty)
 * - Center button: Microphone - Tap for system speech or press-to-record with Groq
 * - Right button: Save (when text exists) / Review (when empty)
 * 
 * Recording Interaction:
 * - Groq unavailable: Tap to start system speech recognition
 * - Groq available: Press down to start recording immediately
 * - Slide up 100px: Cancel recording
 * - Release: Stop and send recording (if not cancelled)
 */
@Composable
fun MainBottomBar(
    uiStrings: UiStrings,
    isTextEmpty: Boolean,
    isSaving: Boolean,
    onRecordStart: () -> Unit,
    onRecordStop: () -> Unit,
    onRecordCancel: () -> Unit,
    isRecording: Boolean,
    groqPressEnabled: Boolean,
    modifier: Modifier = Modifier,
    isCancelling: Boolean = false,
    onCancellingChanged: (Boolean) -> Unit,
    onSystemSpeechClick: () -> Unit,
    onPlayClick: () -> Unit,
    onKeyboardClick: () -> Unit,
    onSaveClick: () -> Unit,
    onReviewClick: () -> Unit,
    showScrollToTop: Boolean = false,
    onScrollToTop: () -> Unit = {}
) {
    val colors = PhraseEchoColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(78.dp)
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.Center
        ) {
            // Left: speak draft when present; otherwise open compact text composer.
            FloatingSideActionButton(
                onClick = if (isTextEmpty) onKeyboardClick else onPlayClick
            ) {
                Icon(
                    imageVector = if (isTextEmpty) {
                        Icons.Default.Keyboard
                    } else {
                        Icons.AutoMirrored.Filled.VolumeUp
                    },
                    contentDescription = if (isTextEmpty) uiStrings.a11yKeyboard else uiStrings.a11yPlay,
                    tint = if (isTextEmpty) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        colors.primary
                    },
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // Center: press-and-hold Groq recording when available; otherwise tap for system speech.
        val currentOnRecordStart by rememberUpdatedState(onRecordStart)
        val currentOnRecordStop by rememberUpdatedState(onRecordStop)
        val currentOnRecordCancel by rememberUpdatedState(onRecordCancel)
        val currentOnCancellingChanged by rememberUpdatedState(onCancellingChanged)
        val scale by animateFloatAsState(
            targetValue = if (isRecording) 1.15f else 1.0f,
            animationSpec = tween(durationMillis = 200),
            label = "micScale"
        )
        val micButtonColor = when {
            isRecording -> colors.recordingActive
            else -> colors.primary
        }

        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.Center
        ) {
            FilledIconButton(
                onClick = {
                    if (!groqPressEnabled && !isRecording) onSystemSpeechClick()
                },
                modifier = Modifier
                    .size(60.dp)
                    .shadow(5.dp, CircleShape, clip = false)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .then(
                        if (groqPressEnabled) {
                            Modifier.pointerInput(Unit) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val interaction = MicrophonePressInteraction(
                                        cancelThresholdPx = 100.dp.toPx()
                                    )
                                    if (interaction.press() == MicrophonePressAction.START) {
                                        currentOnRecordStart()
                                    }
                                    down.consume()
                                    val startY = down.position.y
                                    var isGestureActive = true
                                    while (isGestureActive) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull() ?: break
                                        if (change.pressed) {
                                            interaction.move(startY - change.position.y)?.let {
                                                currentOnCancellingChanged(it)
                                            }
                                            event.changes.forEach { it.consume() }
                                        } else {
                                            isGestureActive = false
                                            change.consume()
                                            when (interaction.release()) {
                                                MicrophonePressAction.STOP -> currentOnRecordStop()
                                                MicrophonePressAction.CANCEL -> {
                                                    currentOnRecordCancel()
                                                    currentOnCancellingChanged(false)
                                                }
                                                else -> Unit
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            Modifier
                        }
                    ),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = micButtonColor
                )
            ) {
                Icon(
                    imageVector = when {
                        isCancelling -> Icons.Filled.Close
                        isRecording -> Icons.Filled.Stop
                        else -> Icons.Filled.Mic
                    },
                    contentDescription = if (isCancelling) {
                        uiStrings.recordingCancel
                    } else if (isRecording) {
                        uiStrings.recordingNormal
                    } else if (groqPressEnabled) {
                        uiStrings.settingsSttGroqHint
                    } else {
                        uiStrings.systemSpeechClick
                    },
                    tint = colors.onAccent,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.Center
        ) {
            Crossfade(
                targetState = Triple(isTextEmpty, isSaving, showScrollToTop),
                animationSpec = tween(durationMillis = 180),
                label = "homeTrailingAction"
            ) { (empty, saving, scrollToTop) ->
                if (!empty) {
                    FloatingSideActionButton(
                        onClick = onSaveClick,
                        enabled = !saving
                    ) {
                        if (saving) {
                            CircularProgressIndicator(
                                color = colors.primary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp)
                            )
                        } else {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = uiStrings.a11ySave,
                                tint = colors.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                } else {
                    FloatingSideActionButton(
                        onClick = if (scrollToTop) onScrollToTop else onReviewClick
                    ) {
                        Icon(
                            imageVector = if (scrollToTop) {
                                Icons.Default.ArrowUpward
                            } else {
                                Icons.Filled.Headphones
                            },
                            contentDescription = if (scrollToTop) uiStrings.a11yBackToTop else uiStrings.a11yReview,
                            tint = if (scrollToTop) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingSideActionButton(
    onClick: () -> Unit,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(48.dp)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .background(PhraseEchoColors.current.surface, CircleShape)
                .border(
                    BorderStroke(
                        width = 0.75.dp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
                    ),
                    CircleShape
                )
                .graphicsLayer { alpha = if (enabled) 1f else 0.38f },
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    }
}
