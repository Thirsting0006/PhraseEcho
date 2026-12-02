package com.example.phraseecho.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.phraseecho.data.local.entity.Category
import com.example.phraseecho.ui.theme.SageGreen
import com.example.phraseecho.ui.theme.CharcoalBlack
import com.example.phraseecho.ui.theme.LightGrayBackground
import com.example.phraseecho.ui.theme.PhraseEchoColors
import com.example.phraseecho.domain.UiStrings

/**
 * Current Category Chip Component
 * 
 * Phase 123 Fix10.2: Matches Fix10 TextButton style exactly.
 * Displays the current category with folder icon and dropdown arrow.
 */
@Composable
fun CurrentCategoryChip(
    category: Category?,
    onClick: () -> Unit,
    uiStrings: UiStrings,
    modifier: Modifier = Modifier
) {
    val colors = PhraseEchoColors.current
    TextButton(
        onClick = onClick,
        modifier = modifier,
        contentPadding = PaddingValues(0.dp),
        colors = ButtonDefaults.textButtonColors(
            contentColor = colors.mutedIcon
        )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Folder,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = colors.mutedIcon
            )
            val displayName = if (category?.isDefault == 1 || category == null) uiStrings.categoryGeneral else category.name
            Text(
                text = displayName,
                style = MaterialTheme.typography.labelSmall,
                color = colors.mutedIcon
            )
            Spacer(Modifier.width(2.dp))
            Icon(
                imageVector = Icons.Default.ArrowDropDown,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = colors.mutedIcon
            )
        }
    }
}



/**
 * Category Selection Bottom Sheet (Refactored)
 * 
 * Displays a list of categories and allows the user to select one or create/edit categories.
 * Phase 123 Task 16: Refactored into a standalone reusable component.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategorySelectorSheet(
    categories: List<Category>,
    categoryCounts: Map<Long, Int>,
    selectedCategoryId: Long?,
    onSelect: (Category) -> Unit,
    onCreate: (String) -> Unit,
    onDelete: (Category) -> Unit,
    onUpdate: (Category, String) -> Unit,
    onDismiss: () -> Unit,
    uiStrings: UiStrings,
    modifier: Modifier = Modifier
) {
    val colors = PhraseEchoColors.current
    // Exclusive Edit Logic: Only one category can be edited at a time
    var editingCategoryId by remember { mutableStateOf<Long?>(null) }

    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.surfaceElevated)
            .imePadding(),
        state = rememberLazyListState(),
        contentPadding = PaddingValues(
            start = 20.dp,
            top = 0.dp,
            end = 20.dp,
            bottom = 24.dp
        )
    ) {
        item {
            Text(
                text = uiStrings.categorySaveToTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 2.dp)
            )
        }

        // 1. Add new category (Header)
        item {
            AddCategoryRow(
                onSave = { newName ->
                    onCreate(newName)
                },
                uiStrings = uiStrings
            )
            
            HorizontalDivider(
                thickness = 0.5.dp,
                color = colors.mutedIcon.copy(alpha = 0.15f)
            )
        }

        // 2. Category list
        items(
            categories,
            key = { it.id }
        ) { category ->
            CategoryInlineRow(
                category = category,
                isSelected = selectedCategoryId == category.id,
                isEditing = editingCategoryId == category.id,
                entryCount = categoryCounts[category.id] ?: 0,
                onStartEdit = { editingCategoryId = category.id },
                onCancelEdit = { editingCategoryId = null },
                onSelect = { onSelect(category) },
                onDismiss = onDismiss,
                onUpdate = { cat, name -> 
                    onUpdate(cat, name)
                    editingCategoryId = null
                },
                onDelete = { cat ->
                    onDelete(cat)
                    editingCategoryId = null
                },
                uiStrings = uiStrings
            )
        }
    }
}

@Composable
private fun AddCategoryRow(onSave: (String) -> Unit, uiStrings: UiStrings) {
    var name by remember { mutableStateOf("") }
    var isFocused by remember { mutableStateOf(false) }
    
    val sageGreen = SageGreen
    val charcoalBlack = MaterialTheme.colorScheme.onSurface
    val ghostGray = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    
    val animatedLineColor by animateColorAsState(
        targetValue = if (isFocused) sageGreen else PhraseEchoColors.current.mutedIcon.copy(alpha = 0.15f),
        animationSpec = tween(300),
        label = "headerLineColor"
    )

    val plusIconColor by animateColorAsState(
        targetValue = if (isFocused) sageGreen else ghostGray,
        label = "plusIconColor"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { isFocused = it.isFocused }
            .drawBehind {
                val strokeWidth = if (isFocused) 1.5.dp.toPx() else 0.5.dp.toPx()
                drawLine(
                    color = animatedLineColor,
                    start = Offset(0f, size.height),
                    end = Offset(size.width, size.height),
                    strokeWidth = strokeWidth
                )
            }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.Add,
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            tint = plusIconColor
        )
        
        Spacer(modifier = Modifier.width(16.dp))
        
        Box(modifier = Modifier.weight(1f)) {
            if (name.isEmpty()) {
                Text(
                    text = uiStrings.categoryCreatePlaceholder,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = ghostGray
                )
            }
            
            BasicTextField(
                value = name,
                onValueChange = { name = it },
                textStyle = TextStyle(
                    color = charcoalBlack,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium
                ),
                singleLine = true,
                cursorBrush = SolidColor(sageGreen),
                modifier = Modifier.fillMaxWidth()
            )
        }
        
        if (name.isNotBlank()) {
            IconButton(
                onClick = { 
                    onSave(name)
                    name = ""
                    isFocused = false
                },
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = uiStrings.categorySave,
                    tint = sageGreen,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun CategoryInlineRow(
    category: Category,
    isSelected: Boolean,
    isEditing: Boolean,
    entryCount: Int,
    onStartEdit: () -> Unit,
    onCancelEdit: () -> Unit,
    onSelect: () -> Unit,
    onDismiss: () -> Unit,
    onUpdate: (Category, String) -> Unit,
    onDelete: (Category) -> Unit,
    uiStrings: UiStrings
) {
    var editName by remember(isEditing) { mutableStateOf(category.name) }

    val colors = PhraseEchoColors.current
    val sageGreen = colors.secondary
    val charcoalBlack = colors.primaryText
    val ghostIconColor = colors.mutedIcon
    val dividerColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.15f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.surface)
            .clickable { if (!isEditing) { onSelect(); onDismiss() } }
            .drawBehind {
                drawLine(
                    color = dividerColor,
                    start = Offset(0f, size.height),
                    end = Offset(size.width, size.height),
                    strokeWidth = 0.5.dp.toPx()
                )
            }
            .padding(vertical = 12.dp, horizontal = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Folder,
                contentDescription = null,
                tint = ghostIconColor,
                modifier = Modifier.size(26.dp)
            )
            
            // Spacing tuned to 12.dp
            Spacer(modifier = Modifier.width(12.dp))
            
            Column(modifier = Modifier.weight(1f)) {
                AnimatedVisibility(
                    visible = !isEditing,
                    enter = expandVertically(animationSpec = spring()),
                    exit = shrinkVertically(animationSpec = spring())
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 34.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Left: category name + selected indicator
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            val displayName = if (category.isDefault == 1) uiStrings.categoryGeneral else category.name
                            Text(
                                text = displayName,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                                color = charcoalBlack,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            
                            if (isSelected) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Default.Done,
                                    contentDescription = uiStrings.a11ySelected,
                                    tint = sageGreen,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        
                        // Right: entry count for the active learning language
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.End,
                            modifier = Modifier.widthIn(min = 40.dp)
                        ) {
                            Text(
                                text = "$entryCount",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = charcoalBlack
                            )
                        }
    
                            Spacer(modifier = Modifier.width(8.dp))
                                                       // Edit button (default category cannot be edited)
                            if (category.isDefault == 0) {
                                IconButton(
                                    onClick = onStartEdit,
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Edit,
                                        contentDescription = uiStrings.a11yEdit,
                                        tint = colors.mutedIcon,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                
                AnimatedVisibility(
                    visible = isEditing,
                    enter = expandVertically(animationSpec = spring()),
                    exit = shrinkVertically(animationSpec = spring())
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                    ) {
                        var fieldFocused by remember { mutableStateOf(false) }
                        val focusColor by animateColorAsState(
                            targetValue = if (fieldFocused) sageGreen else colors.mutedIcon.copy(alpha = 0.3f),
                            animationSpec = tween(300),
                            label = "fieldFocusColor"
                        )
                        
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 30.dp)
                                .onFocusChanged { fieldFocused = it.isFocused }
                                .drawBehind {
                                    val strokeWidth = if (fieldFocused) 1.5.dp.toPx() else 0.5.dp.toPx()
                                    drawLine(
                                        color = focusColor,
                                        start = Offset(0f, size.height),
                                        end = Offset(size.width, size.height),
                                        strokeWidth = strokeWidth
                                    )
                                }
                                .padding(bottom = 4.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (editName.isEmpty()) {
                                Text(
                                    text = uiStrings.categoryNamePlaceholder,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.tertiaryText,
                                )
                            }
                            BasicTextField(
                                value = editName,
                                onValueChange = { editName = it },
                                textStyle = TextStyle(
                                    color = charcoalBlack,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Medium
                                ),
                                singleLine = true,
                                cursorBrush = SolidColor(sageGreen),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        
                        Spacer(modifier = Modifier.height(12.dp))
                        
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (category.isDefault == 0) {
                                Text(
                                    text = uiStrings.categoryDelete,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.error.copy(alpha = 0.8f),
                                    modifier = Modifier
                                        .clickable { onDelete(category) }
                                        .padding(vertical = 8.dp)
                                )
                            } else {
                                Spacer(Modifier.width(8.dp))
                            }
                            
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = uiStrings.categoryCancel,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.secondaryText,
                                    modifier = Modifier.clickable { onCancelEdit() }
                                )
                                Button(
                                    onClick = { onUpdate(category, editName) },
                                    enabled = editName.isNotBlank() && editName != category.name,
                                    colors = ButtonDefaults.buttonColors(containerColor = sageGreen),
                                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 0.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.height(32.dp)
                                ) {
                                    Text(uiStrings.categorySave, color = colors.onAccent, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
