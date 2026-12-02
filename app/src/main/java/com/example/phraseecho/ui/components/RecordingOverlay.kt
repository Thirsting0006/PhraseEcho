package com.example.phraseecho.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.phraseecho.domain.UiStrings
import com.example.phraseecho.domain.model.RecordingState
import com.example.phraseecho.ui.theme.UnifiedGreen
import com.example.phraseecho.ui.theme.PhraseEchoColors

internal object RecordingFeedbackTokens {
    val containerHeight = 300.dp
    val initialRadius = 42.dp
    val finalRadius = 232.dp
    val strokeWidth = 11.dp
    val surfaceHorizontalPadding = 16.dp
    val surfaceMaxWidth = 260.dp
    val surfaceCornerRadius = 28.dp
    const val maxAlpha = 0.24f
    const val durationMillis = 1_500
}

/** Lightweight, non-interactive recording feedback aligned with the iOS treatment. */
@Composable
fun RecordingFeedback(
    recordingState: RecordingState,
    uiStrings: UiStrings,
    modifier: Modifier = Modifier
) {
    val state = recordingState as? RecordingState.Recording ?: return
    val colors = PhraseEchoColors.current
    val cancelling = state.isCancelling
    val ringColor = if (cancelling) colors.recordingActive else colors.primary
    val hintText = if (cancelling) uiStrings.recordingCancel else uiStrings.recordingNormal
    val transition = rememberInfiniteTransition(label = "recordingRings")
    val baseProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = RecordingFeedbackTokens.durationMillis,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "recordingRingProgress"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(RecordingFeedbackTokens.containerHeight)
            .clearAndSetSemantics { contentDescription = hintText }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val centerX = size.width / 2f
            val centerY = size.height - 39.dp.toPx()
            val startRadius = RecordingFeedbackTokens.initialRadius.toPx()
            val radiusRange = RecordingFeedbackTokens.finalRadius.toPx() - startRadius
            val strokeWidth = RecordingFeedbackTokens.strokeWidth.toPx()

            listOf(baseProgress, (baseProgress + 0.5f) % 1f).forEach { progress ->
                drawCircle(
                    color = ringColor.copy(
                        alpha = (1f - progress) * RecordingFeedbackTokens.maxAlpha
                    ),
                    radius = startRadius + radiusRange * progress,
                    center = androidx.compose.ui.geometry.Offset(centerX, centerY),
                    style = Stroke(width = strokeWidth)
                )
            }
        }

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .wrapContentWidth()
                .widthIn(max = RecordingFeedbackTokens.surfaceMaxWidth)
                .padding(horizontal = RecordingFeedbackTokens.surfaceHorizontalPadding)
                .padding(bottom = 170.dp),
            color = if (cancelling) {
                colors.cancellingOverlay
            } else {
                colors.overlayBackground
            },
            shape = RoundedCornerShape(RecordingFeedbackTokens.surfaceCornerRadius),
            shadowElevation = 0.dp,
            tonalElevation = 0.dp
        ) {
            Text(
                text = hintText,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 11.dp),
                color = colors.overlayText,
                textAlign = TextAlign.Center,
                maxLines = 2,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.SemiBold
                )
            )
        }
    }
}
