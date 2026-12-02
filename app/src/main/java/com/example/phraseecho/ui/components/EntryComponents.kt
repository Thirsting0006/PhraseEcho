package com.example.phraseecho.ui.components

import com.example.phraseecho.domain.UiStrings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntOffset
import com.example.phraseecho.data.local.entity.Entry
import com.example.phraseecho.domain.EntryType
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.graphicsLayer
import com.example.phraseecho.ui.theme.SwipeBlue
import com.example.phraseecho.ui.theme.SwipeGreen
import com.example.phraseecho.ui.theme.SwipeRed
import com.example.phraseecho.ui.theme.SwipeSlotGray
import com.example.phraseecho.ui.theme.PhraseEchoColors
import kotlinx.coroutines.launch  // Phase 149: For suspend callback
import kotlin.math.roundToInt

private val ActionCircleSize = 48.dp
private val ActionGap = 10.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LazyItemScope.SwipeToDismissEntry(
    entry: Entry,
    uiStrings: UiStrings,
    onDelete: () -> Unit,
    onEdit: () -> Unit,
    onPlay: (String) -> Unit,
    modifier: Modifier = Modifier,
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    onLongClick: () -> Unit = {},
    onToggleSelection: () -> Unit = {},
    isRevealed: Boolean = false,
    hasRevealedEntry: Boolean = false,
    onReveal: () -> Unit = {},
    onCloseReveal: () -> Unit = {},
    onRetrain: (() -> Unit)? = null
) {
    val density = LocalDensity.current
    val showRetrain = entry.isMastered && onRetrain != null
    val actionCount = if (showRetrain) 3 else 2
    val revealDistanceDp = ActionCircleSize * actionCount + ActionGap * (actionCount + 1)
    val revealDistancePx = with(density) { revealDistanceDp.toPx() }
    val revealState = remember(revealDistancePx) {
        SwipeRevealState(revealDistancePx)
    }
    val scope = rememberCoroutineScope()

    fun settleReveal() {
        val target = revealState.settleTarget()
        if (target == SwipeRevealValue.Revealed) {
            onReveal()
        } else {
            onCloseReveal()
        }
        scope.launch {
            animateSwipeReveal(revealState, target)
        }
    }

    LaunchedEffect(isRevealed, selectionMode) {
        val target = if (isRevealed && !selectionMode) {
            SwipeRevealValue.Revealed
        } else {
            SwipeRevealValue.Closed
        }
        animateSwipeReveal(revealState, target)
    }

    Box(
        modifier = modifier.fillMaxWidth()
    ) {
        if (!selectionMode) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .padding(end = ActionGap)
            ) {
                Row(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight(),
                    horizontalArrangement = Arrangement.spacedBy(ActionGap),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (showRetrain && onRetrain != null) {
                        SwipeRevealAction(
                            icon = Icons.Default.Refresh,
                            contentDescription = uiStrings.retrainAction,
                            backgroundColor = SwipeGreen,
                            onClick = {
                                onCloseReveal()
                                onRetrain()
                            }
                        )
                    }
                    SwipeRevealAction(
                        icon = Icons.Default.Edit,
                        contentDescription = uiStrings.a11yEdit,
                        backgroundColor = SwipeBlue,
                        onClick = {
                            onCloseReveal()
                            onEdit()
                        }
                    )
                    SwipeRevealAction(
                        icon = Icons.Default.Delete,
                        contentDescription = uiStrings.a11yDelete,
                        backgroundColor = SwipeRed,
                        onClick = {
                            onCloseReveal()
                            onDelete()
                        }
                    )
                }
            }
        }

        LibraryEntryItem(
            entry = entry,
            uiStrings = uiStrings,
            onPlay = onPlay,
            selectionMode = selectionMode,
            isSelected = isSelected,
            isSwiped = isRevealed || revealState.offset < -5f,
            onLongClick = {
                if (hasRevealedEntry) {
                    onCloseReveal()
                } else {
                    onLongClick()
                }
            },
            onToggleSelection = onToggleSelection,
            onClick = {
                if (hasRevealedEntry) {
                    onCloseReveal()
                } else if (selectionMode) {
                    onToggleSelection()
                } else {
                    onPlay(entry.text)
                }
            },
            modifier = Modifier
                .offset { IntOffset(revealState.offset.roundToInt(), 0) }
                .pointerInput(selectionMode) {
                    if (!selectionMode) {
                        detectHorizontalDragGestures(
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                revealState.dragBy(dragAmount)
                            },
                            onDragEnd = ::settleReveal,
                            onDragCancel = {
                                scope.launch {
                                    animateSwipeReveal(revealState, SwipeRevealValue.Closed)
                                }
                            }
                        )
                    }
                }
        )
    }
}

private suspend fun animateSwipeReveal(
    state: SwipeRevealState,
    target: SwipeRevealValue
) {
    val animation = Animatable(state.offset)
    animation.animateTo(
        targetValue = state.targetOffset(target),
        animationSpec = tween(durationMillis = 180)
    ) {
        state.updateOffset(value)
    }
}

@Composable
private fun SwipeRevealAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    backgroundColor: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = backgroundColor,
        modifier = Modifier.size(ActionCircleSize)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxSize()
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = PhraseEchoColors.current.onAccent,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryEntryItem(
    entry: Entry,
    uiStrings: UiStrings,
    onPlay: (String) -> Unit,
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    isSwiped: Boolean = false,
    onLongClick: () -> Unit = {},
    onToggleSelection: () -> Unit = {},
    onClick: () -> Unit = {
        if (selectionMode) onToggleSelection() else onPlay(entry.text)
    },
    modifier: Modifier = Modifier
) {
    val colors = PhraseEchoColors.current
    val ghostIconColor = colors.mutedIcon

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = when {
            isSelected -> colors.selectedSurface
            isSwiped -> colors.swipeSlot
            else -> colors.surface
        },
        shape = RoundedCornerShape(24.dp),
        // Phase 132 Task 5: Remove border (background tint is sufficient)
        border = null
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f),
                        bounded = true
                    ),
                    onClick = onClick,
                    onLongClick = {
                        if (!selectionMode) {
                            onLongClick()
                        }
                    }
                )
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Phase 132 Task 5: Fixed-width icon container to prevent layout shift
            Box(
                modifier = Modifier
                    .width(20.dp)  // Fixed width container
                    .height(20.dp),  // Fixed height container
                contentAlignment = Alignment.Center
            ) {
                if (selectionMode) {
                    val icon = if (isSelected) {
                        Icons.Filled.CheckCircle  // Filled circle with checkmark
                    } else {
                        Icons.Outlined.RadioButtonUnchecked  // Empty circle outline
                    }
                    val tint = if (isSelected) {
                        MaterialTheme.colorScheme.primary  // Brand color when selected
                    } else {
                        colors.mutedIcon  // Subtle gray when unselected
                    }
                    
                    Icon(
                        imageVector = icon,
                        contentDescription = if (isSelected) uiStrings.a11ySelected else uiStrings.a11yUnselected,
                        tint = tint,
                        modifier = Modifier.size(14.dp)  // Unified size: 14.dp
                    )
                } else {
                    val iconSize = if (entry.totalReviews == 0) 8.dp else 14.dp
                    Icon(
                        imageVector = when {
                            entry.isMastered -> Icons.Filled.Star
                            entry.totalReviews == 0 -> Icons.Filled.Circle
                            else -> Icons.Default.SignalCellularAlt
                        },
                        contentDescription = null,
                        tint = ghostIconColor,
                        modifier = Modifier.size(iconSize)
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.text,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (!entry.phonetic.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = entry.phonetic,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (entry.translation.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = entry.translation,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Normal,
                        color = colors.secondaryText
                    )
                }
                if (!entry.notes.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = entry.notes!!.replace("\n", " "),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (!selectionMode) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = null,
                    tint = ghostIconColor,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun EditEntryBottomSheet(
    entry: Entry,
    categories: List<com.example.phraseecho.data.local.entity.Category>,
    onSave: suspend (Entry) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    uiStrings: UiStrings,
    onRetrain: (() -> Unit)? = null
) {
    var text by remember { mutableStateOf(entry.text) }
    var translation by remember { mutableStateOf(entry.translation) }
    var phonetic by remember { mutableStateOf(entry.phonetic ?: "") }
    var selectedCategoryId by remember { mutableLongStateOf(entry.categoryId) }
    var showCategoryMenu by remember { mutableStateOf(false) }

    var note by remember { mutableStateOf(entry.notes ?: "") }
    
    // Saving in-progress state
    var isSaving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val showPhonetic = entry.type == EntryType.WORD || phonetic.isNotBlank()
    
    // Find current category name
    val currentCategoryName = remember(selectedCategoryId, categories) {
        categories.find { it.id == selectedCategoryId }?.name ?: uiStrings.categoryGeneral
    }
    val colors = PhraseEchoColors.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surfaceElevated)
            .padding(start = 24.dp, end = 24.dp, bottom = 16.dp, top = 0.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = uiStrings.editTitle,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center
        )

        // Text Input Section
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.Start
            ) {
                Box(
                    modifier = Modifier.width(IntrinsicSize.Min)
                ) {
                    if (text.isEmpty()) {
                        Text(uiStrings.editTextPlaceholder, style = MaterialTheme.typography.titleLarge, color = Color.LightGray)
                    }
                    androidx.compose.foundation.text.BasicTextField(
                        value = text,
                        onValueChange = { text = it },
                        textStyle = MaterialTheme.typography.titleLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Medium
                        ),
                    )
                }

                if (showPhonetic) {
                    Spacer(modifier = Modifier.width(8.dp))

                    Box(
                        modifier = Modifier
                            .widthIn(min = 10.dp, max = 150.dp)
                    ) {
                        if (phonetic.isEmpty()) {
                            Text("...", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
                        }
                        androidx.compose.foundation.text.BasicTextField(
                            value = phonetic,
                            onValueChange = { phonetic = it },
                            textStyle = MaterialTheme.typography.titleLarge.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Normal
                            ),
                            singleLine = true
                        )
                    }
                }
            }

            Box(modifier = Modifier.fillMaxWidth()) {
                if (translation.isEmpty()) {
                    Text(uiStrings.editTranslationPlaceholder, style = MaterialTheme.typography.bodyLarge, color = Color.LightGray)
                }
                androidx.compose.foundation.text.BasicTextField(
                    value = translation,
                    onValueChange = { translation = it },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Normal
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        HorizontalDivider(thickness = 0.5.dp, color = colors.divider)

        // Category Selector - Airy Single Row Style
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showCategoryMenu = true }
                .padding(vertical = 20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = uiStrings.categoryLabel,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            
            Box(
                modifier = Modifier.wrapContentSize(Alignment.CenterEnd)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = currentCategoryName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.secondaryText
                    )
                    Icon(
                        imageVector = Icons.Default.ArrowDropDown,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
                
                DropdownMenu(
                    expanded = showCategoryMenu,
                    onDismissRequest = { showCategoryMenu = false },
                    containerColor = colors.surfaceElevated
                ) {
                    categories.forEach { category ->
                        DropdownMenuItem(
                            text = { 
                                Text(
                                    text = category.name,
                                    style = MaterialTheme.typography.bodyMedium
                                ) 
                            },
                            onClick = {
                                selectedCategoryId = category.id
                                showCategoryMenu = false
                            },
                            trailingIcon = {
                                if (selectedCategoryId == category.id) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = uiStrings.a11ySelected,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }

        // Note - Integrated Single Row Style
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = uiStrings.editNoteLabel,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(60.dp) // Fixed width for label
            )
            
            Box(
                modifier = Modifier.weight(1f).padding(start = 16.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (note.isEmpty()) {
                    Text(
                        text = uiStrings.editNotePlaceholder,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.LightGray,
                        textAlign = TextAlign.Start,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                androidx.compose.foundation.text.BasicTextField(
                    value = note,
                    onValueChange = { note = it },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Start
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        HorizontalDivider(thickness = 0.5.dp, color = colors.divider)

        // Action Buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                    contentPadding = PaddingValues(horizontal = 0.dp)
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(uiStrings.categoryDelete, style = MaterialTheme.typography.labelLarge)
                }

                if (entry.isMastered && onRetrain != null) {
                    TextButton(
                        onClick = {
                            onRetrain()
                            onDismiss()
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                        contentPadding = PaddingValues(horizontal = 0.dp)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(uiStrings.retrainAction, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onDismiss,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
                ) {
                    Text(
                        text = uiStrings.categoryCancel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium
                    )
                }

                TextButton(
                    onClick = {
                        if (text.isNotBlank() && !isSaving) {
                            isSaving = true
                            scope.launch {
                                try {
                                    val updatedEntry = entry.copy(
                                        text = text.trim(),
                                        translation = translation.trim(),
                                        phonetic = phonetic.trim().ifBlank { null },
                                        categoryId = selectedCategoryId,
                                        notes = note.trim().ifBlank { null },
                                        tags = "[]",
                                        updatedAt = System.currentTimeMillis()
                                    )
                                    onSave(updatedEntry)
                                } finally {
                                    isSaving = false
                                    onDismiss()  // Dismiss after save completes
                                }
                            }
                        }
                    },
                    enabled = !isSaving,  // Disable while saving
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text(
                        text = uiStrings.categorySave,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
