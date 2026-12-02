package com.example.phraseecho.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.phraseecho.data.local.entity.Category
import com.example.phraseecho.domain.UiStrings
import com.example.phraseecho.ui.components.CategoryFilterMenu
import com.example.phraseecho.ui.theme.PhraseEchoColors
import com.example.phraseecho.ui.viewmodel.ReviewCategoryCountInfo
import com.example.phraseecho.ui.viewmodel.ReviewViewModel
import com.example.phraseecho.ui.viewmodel.ReviewMode

internal fun reviewModeChoices(): List<ReviewMode> =
    listOf(ReviewMode.DAILY, ReviewMode.RADIO)

internal val reviewModeSwitcherMaxWidth = 320.dp
internal val reviewModeSwitcherHeight = 32.dp
internal val reviewModeSwitcherInset = 2.dp
internal val reviewModeSwitcherHitHeight = 48.dp

/** Null means the current mode was tapped and no mode change is required. */
internal fun modeSelection(current: ReviewMode, clicked: ReviewMode): ReviewMode? =
    clicked.takeUnless { it == current }

internal fun ReviewCategoryCountInfo.countFor(mode: ReviewMode): Int =
    if (mode == ReviewMode.RADIO) radioCount else dueCount

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReviewTopBar(
    isNavigating: Boolean,
    onNavigateBack: () -> Unit,
    viewModel: ReviewViewModel,
    selectedCategoryId: Long?,
    categories: List<Category>,
    uiStrings: UiStrings
) {
    val categoryCounts by viewModel.categoryCounts.collectAsStateWithLifecycle()
    val mode by viewModel.mode.collectAsStateWithLifecycle()
    val displayCategoryName = when {
        selectedCategoryId == null -> uiStrings.filterAll
        categories.find { it.id == selectedCategoryId }?.isDefault == 1 -> uiStrings.categoryGeneral
        else -> categories.find { it.id == selectedCategoryId }?.name ?: uiStrings.filterAll
    }

    ReviewTopBarContent(
        isNavigating = isNavigating,
        onNavigateBack = onNavigateBack,
        categoryName = displayCategoryName,
        selectedCategoryId = selectedCategoryId,
        categories = categories,
        categoryCounts = categoryCounts,
        mode = mode,
        uiStrings = uiStrings,
        onCategorySelected = viewModel::setCategory
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReviewTopBarContent(
    isNavigating: Boolean,
    onNavigateBack: () -> Unit,
    categoryName: String,
    selectedCategoryId: Long?,
    categories: List<Category>,
    categoryCounts: Map<Long, ReviewCategoryCountInfo>,
    mode: ReviewMode,
    uiStrings: UiStrings,
    onCategorySelected: (Long?) -> Unit
) {
    CenterAlignedTopAppBar(
        windowInsets = androidx.compose.foundation.layout.WindowInsets(0),
        navigationIcon = {
            Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                IconButton(
                    onClick = onNavigateBack,
                    enabled = !isNavigating
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = uiStrings.permissionCancel
                    )
                }
            }
        },
        title = {},
        actions = {
            val countsForMode = categoryCounts.mapValues { (_, countInfo) -> countInfo.countFor(mode) }
            CategoryFilterMenu(
                categoryName = categoryName,
                selectedCategoryId = selectedCategoryId,
                categories = categories,
                categoryCounts = countsForMode,
                allCount = countsForMode.values.sum(),
                uiStrings = uiStrings,
                onCategorySelected = onCategorySelected,
                showRedDot = mode == ReviewMode.DAILY
            )
        },
        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent
        )
    )
}

@Composable
internal fun ReviewModeSwitcher(
    mode: ReviewMode,
    title: String,
    radioTitle: String,
    onModeSelected: (ReviewMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = PhraseEchoColors.current
    val trackShape = RoundedCornerShape(reviewModeSwitcherHeight / 2)

    Box(
        modifier = modifier
            .widthIn(max = reviewModeSwitcherMaxWidth)
            .height(reviewModeSwitcherHitHeight),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(reviewModeSwitcherHeight)
                .clip(trackShape)
                .background(colors.controlTrack)
                .padding(reviewModeSwitcherInset),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            reviewModeChoices().forEach { choice ->
                val selected = choice == mode
                val itemShape = RoundedCornerShape(14.dp)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clip(itemShape)
                        .background(
                            if (selected) colors.selectedControl
                            else Color.Transparent
                        )
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (choice == ReviewMode.RADIO) radioTitle else title,
                        modifier = Modifier.clearAndSetSemantics {},
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) colors.selectedText
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(reviewModeSwitcherHitHeight)
                .selectableGroup(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            reviewModeChoices().forEach { choice ->
                val selected = choice == mode
                val label = if (choice == ReviewMode.RADIO) radioTitle else title
                val interactionSource = remember(choice) { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .selectable(
                            selected = selected,
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = {
                                modeSelection(mode, choice)?.let(onModeSelected)
                            },
                            role = Role.RadioButton
                        )
                        .semantics {
                            contentDescription = label
                        }
                )
            }
        }
    }
}
