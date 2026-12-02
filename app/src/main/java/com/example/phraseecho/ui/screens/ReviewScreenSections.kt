package com.example.phraseecho.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.phraseecho.data.local.entity.Entry
import com.example.phraseecho.domain.UiStrings
import com.example.phraseecho.domain.constants.TimeConstants
import com.example.phraseecho.domain.model.ContextState
import com.example.phraseecho.ui.theme.FlashGray
import com.example.phraseecho.ui.theme.MutedRed
import com.example.phraseecho.ui.theme.SageGreen
import com.example.phraseecho.ui.theme.SteelGray
import com.example.phraseecho.ui.theme.UnifiedGreen
import com.example.phraseecho.ui.theme.PhraseEchoColors
import com.example.phraseecho.ui.viewmodel.ReviewViewModel

internal val reviewControlsBottomPadding = 120.dp

@Composable
internal fun FinishedState(
    uiStrings: UiStrings,
    viewModel: ReviewViewModel,
    onNavigateToStatistics: () -> Unit,
    onNavigateBack: () -> Unit
) {
    val hasMoreInDb by viewModel.hasMoreInDb.collectAsStateWithLifecycle()
    val colors = PhraseEchoColors.current

    val dynamicTitle = if (hasMoreInDb) uiStrings.reviewRoundComplete else uiStrings.reviewAllDone

    val infiniteTransition = rememberInfiniteTransition(label = "breathing")
    val scale by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.2f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "scale"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.weight(1f))

        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .offset(y = (-16).dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val emojiList = listOf("🎯", "✨", "🌟", "💫", "🎉")
            val randomEmoji = remember { emojiList.random() }

            Box(modifier = Modifier.size(80.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = randomEmoji,
                    fontSize = 48.sp,
                    modifier = Modifier.graphicsLayer(scaleX = scale, scaleY = scale)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = dynamicTitle,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(22.dp))
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                IconButton(
                    onClick = onNavigateToStatistics,
                    modifier = Modifier.size(56.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ShowChart,
                        contentDescription = uiStrings.statsTitle,
                        tint = UnifiedGreen,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.weight(1.5f))

        if (hasMoreInDb) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 120.dp)
                    .height(62.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onNavigateBack,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    shape = RoundedCornerShape(
                        topStart = 100.dp,
                        bottomStart = 100.dp,
                        topEnd = 0.dp,
                        bottomEnd = 0.dp
                    ),
                    border = BorderStroke(1.dp, SteelGray),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = SteelGray)
                ) {
                    Text(
                        text = uiStrings.btnRest,
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = { viewModel.continueReview() },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    shape = RoundedCornerShape(
                        topStart = 0.dp,
                        bottomStart = 0.dp,
                        topEnd = 100.dp,
                        bottomEnd = 100.dp
                    ),
                    border = BorderStroke(1.dp, SageGreen),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = SageGreen)
                ) {
                    Text(
                        text = uiStrings.btnContinue,
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        } else {
            Spacer(modifier = Modifier.height(182.dp))
        }
    }
}

@Composable
internal fun ReviewCard(
    entry: Entry,
    isRevealed: Boolean,
    contextState: ContextState,
    index: Int,
    total: Int,
    onReveal: () -> Unit,
    onForgot: () -> Unit,
    onFuzzy: () -> Unit,
    onGood: () -> Unit,
    onNext: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onStatistics: () -> Unit,
    onExpandContext: () -> Unit,
    onTriggerFlash: (Color) -> Unit,
    flashAlphaValue: Float,
    uiStrings: UiStrings
) {
    val colors = PhraseEchoColors.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onTriggerFlash(colors.flashGray) }
            )
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                contentAlignment = Alignment.Center
            ) {
                if (total > 0) {
                    val animatedProgress by animateFloatAsState(
                        targetValue = (index + 1) / total.toFloat(),
                        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
                        label = "progress"
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "${index + 1} / $total",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.9f)
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(animatedProgress)
                                    .fillMaxHeight()
                                    .background(UnifiedGreen)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onStatistics,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ShowChart,
                            contentDescription = uiStrings.a11yStatistics,
                            tint = colors.mutedIcon,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    if (entry.totalReviews > 0) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.height(32.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Repeat,
                                contentDescription = uiStrings.a11yTotalReviews,
                                modifier = Modifier.size(12.dp),
                                tint = colors.mutedIcon
                            )
                            Text(
                                text = "${entry.totalReviews}",
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 12.sp,
                                color = colors.secondaryText.copy(alpha = 0.6f)
                            )
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isRevealed) {
                        val intervalMs = entry.currentInterval
                        val hours = intervalMs / TimeConstants.HOUR_MS
                        val days = hours / 24

                        val (targetIcon, targetLabel) = when {
                            hours < 4 -> Icons.Default.Sync to uiStrings.timeLaterToday
                            hours < 12 -> Icons.Default.Sync to uiStrings.timeInHours.format(hours.toInt())
                            hours < 24 -> Icons.Default.Sync to uiStrings.timeTomorrow
                            days < 7 -> Icons.Default.Schedule to uiStrings.timeInDays.format(days.toInt())
                            days < 14 -> Icons.Default.CalendarToday to uiStrings.timeInWeeks.format(1)
                            days < 21 -> Icons.Default.CalendarToday to uiStrings.timeInWeeks.format(2)
                            days < 28 -> Icons.Default.CalendarToday to uiStrings.timeInWeeks.format(3)
                            else -> Icons.Default.CalendarToday to uiStrings.timeInDays.format(days.toInt())
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.height(32.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = targetIcon,
                                contentDescription = null,
                                tint = colors.mutedIcon,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = targetLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 12.sp,
                                color = colors.secondaryText.copy(alpha = 0.6f)
                            )
                        }
                    }

                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = uiStrings.a11yEdit,
                            tint = colors.mutedIcon,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Delete,
                            contentDescription = uiStrings.a11yDelete,
                            tint = colors.mutedIcon,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                if (isRevealed) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (contextState is ContextState.Expanded) {
                            contextState.satellitesBefore.forEach { satellite ->
                                Text(
                                    text = satellite.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(bottom = 8.dp)
                                )
                            }
                        }

                        Text(
                            text = entry.text,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )

                        if (!entry.phonetic.isNullOrBlank()) {
                            Text(
                                text = "[ ${entry.phonetic} ]",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = TextAlign.Center
                            )
                        }

                        if (entry.translation.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = entry.translation,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                textAlign = TextAlign.Center
                            )
                        }

                        if (!entry.notes.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = entry.notes,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                textAlign = TextAlign.Center
                            )
                        }

                        if (contextState is ContextState.Expanded) {
                            contextState.satellitesAfter.forEach { satellite ->
                                Text(
                                    text = satellite.text,
                                    style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(top = 8.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(24.dp))
                        ContextToggle(
                            contextState = contextState,
                            onExpandContext = onExpandContext,
                            uiStrings = uiStrings
                        )
                    }

                    Spacer(modifier = Modifier.height(40.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = colors.mutedIcon.copy(alpha = 0.05f)
                    )
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = uiStrings.a11yPlay,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(200.dp))
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = reviewControlsBottomPadding)
                .height(62.dp)
                .align(Alignment.BottomCenter)
        ) {
            if (!isRevealed) {
                // Large font scales keep only the grade name so the fixed-height bar does not clip.
                val showGradeHints = LocalDensity.current.fontScale <= 1.3f
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onForgot,
                        modifier = Modifier
                            .weight(1.2f)
                            .fillMaxHeight(),
                        shape = RoundedCornerShape(
                            topStart = 100.dp,
                            bottomStart = 100.dp,
                            topEnd = 0.dp,
                            bottomEnd = 0.dp
                        ),
                        border = BorderStroke(1.dp, colors.forgotGrade),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color.Transparent,
                            contentColor = colors.forgotGrade
                        ),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        GradeButtonLabel(
                            label = uiStrings.reviewForgot,
                            hint = uiStrings.reviewForgotHint,
                            showHint = showGradeHints
                        )
                    }

                    OutlinedButton(
                        onClick = onFuzzy,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        shape = androidx.compose.ui.graphics.RectangleShape,
                        border = BorderStroke(1.dp, colors.fuzzyGrade),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color.Transparent,
                            contentColor = colors.fuzzyGrade
                        ),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        GradeButtonLabel(
                            label = uiStrings.reviewFuzzy,
                            hint = uiStrings.reviewFuzzyHint,
                            showHint = showGradeHints
                        )
                    }

                    OutlinedButton(
                        onClick = onGood,
                        modifier = Modifier
                            .weight(1.2f)
                            .fillMaxHeight(),
                        shape = RoundedCornerShape(
                            topStart = 0.dp,
                            bottomStart = 0.dp,
                            topEnd = 100.dp,
                            bottomEnd = 100.dp
                        ),
                        border = BorderStroke(1.dp, colors.goodGrade),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color.Transparent,
                            contentColor = colors.goodGrade
                        ),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        GradeButtonLabel(
                            label = uiStrings.reviewGotIt,
                            hint = uiStrings.reviewGotItHint,
                            showHint = showGradeHints
                        )
                    }
                }
            } else {
                OutlinedButton(
                    onClick = onNext,
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight()
                        .align(Alignment.Center),
                    shape = RoundedCornerShape(100.dp),
                    border = BorderStroke(1.dp, colors.goodGrade),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Color.Transparent,
                        contentColor = colors.goodGrade
                    )
                ) {
                    Text(
                        text = uiStrings.reviewNext,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
internal fun ContextToggle(
    contextState: ContextState,
    onExpandContext: () -> Unit,
    uiStrings: UiStrings
) {
    when (contextState) {
        ContextState.Collapsed -> {
            Text(
                text = uiStrings.reviewContext,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                modifier = Modifier
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onExpandContext() }
                    .padding(vertical = 4.dp)
            )
        }
        ContextState.Loading -> {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
            )
        }
        is ContextState.Expanded -> Unit
    }
}

/** Grade name plus a one-line judging hint inside the rating button. */
@Composable
private fun GradeButtonLabel(label: String, hint: String, showHint: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = if (showHint) 1 else 2,
            overflow = TextOverflow.Ellipsis
        )
        if (showHint) {
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = hint,
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .alpha(0.75f)
            )
        }
    }
}
