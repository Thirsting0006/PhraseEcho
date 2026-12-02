package com.example.phraseecho.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.phraseecho.data.local.entity.Category
import com.example.phraseecho.domain.EntryType
import com.example.phraseecho.domain.UiStrings
import com.example.phraseecho.domain.model.LibraryFilter
import com.example.phraseecho.ui.theme.SageGreen
import com.example.phraseecho.ui.theme.PhraseEchoColors
import com.example.phraseecho.ui.viewmodel.CategoryCountInfo

/** Category, type, and progress filter controls shown in the Home top bar. */
@Composable
fun LibraryFilterRow(
    categories: List<Category>,
    selectedCategoryId: Long?,
    categoryCounts: Map<Long, CategoryCountInfo>,
    currentFilter: LibraryFilter,
    progressCounts: Map<LibraryFilter, Int>,
    onFilterSelected: (LibraryFilter) -> Unit,
    selectedType: EntryType?,
    typeCounts: Map<EntryType, Int>,
    onTypeSelected: (EntryType?) -> Unit,
    onCategorySelected: (Long?) -> Unit,
    currentCategoryName: String,
    onReset: () -> Unit,
    uiStrings: UiStrings,
    modifier: Modifier = Modifier
) {
    val filtersApplied = hasActiveLibraryFilters(
        selectedCategoryId = selectedCategoryId,
        selectedType = selectedType,
        currentFilter = currentFilter
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Calculate totals for "All" display within each dimension
        val categoryAllCount = categoryCounts.values.sumOf { it.currentCount }
        val typeAllCount = typeCounts.values.sum()
        val progressAllCount = progressCounts.values.sum()

        FilterDropdownButton(
            name = { 
                Text(
                    text = if (selectedCategoryId == null) {
                        uiStrings.categoryLabel
                    } else {
                        currentCategoryName
                    },
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            },
            isSelected = selectedCategoryId != null,
            modifier = Modifier.weight(1f)
        ) { dismiss ->
            DropdownMenuItem(
                text = { 
                    FilterDropDownItemContent(
                        name = uiStrings.filterAll,
                        count = categoryAllCount
                    )
                },
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                onClick = { 
                    onCategorySelected(null)
                    dismiss()
                }
            )
            categories.forEach { category ->
                val countInfo = categoryCounts[category.id] ?: CategoryCountInfo(0, 0)
                val name = if (category.isDefault == 1) uiStrings.categoryGeneral else category.name
                
                DropdownMenuItem(
                    text = {
                        FilterDropDownItemContent(
                            name = name,
                            count = countInfo.currentCount
                        )
                    },
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    onClick = { 
                        onCategorySelected(category.id)
                        dismiss()
                    }
                )
            }
        }

        // 2. Type Dropdown
        FilterDropdownButton(
            name = {
                Text(
                    text = when (selectedType) {
                        null -> uiStrings.filterTypeTitle
                        EntryType.WORD -> uiStrings.typeWord
                        EntryType.SENTENCE -> uiStrings.typeSentence
                    },
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            },
            isSelected = selectedType != null,
            modifier = Modifier.weight(1f)
        ) { dismiss ->
            DropdownMenuItem(
                text = { 
                    FilterDropDownItemContent(
                        name = uiStrings.filterAll,
                        count = typeAllCount
                    )
                },
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                onClick = { 
                    onTypeSelected(null)
                    dismiss()
                }
            )
            DropdownMenuItem(
                text = { 
                    FilterDropDownItemContent(
                        name = uiStrings.typeWord,
                        count = typeCounts[EntryType.WORD] ?: 0
                    )
                },
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                onClick = { 
                    onTypeSelected(EntryType.WORD)
                    dismiss()
                }
            )
            DropdownMenuItem(
                text = { 
                    FilterDropDownItemContent(
                        name = uiStrings.typeSentence,
                        count = typeCounts[EntryType.SENTENCE] ?: 0
                    )
                },
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                onClick = { 
                    onTypeSelected(EntryType.SENTENCE)
                    dismiss()
                }
            )
        }

        // 3. Progress Dropdown
        FilterDropdownButton(
            name = {
                Text(
                    text = when (currentFilter) {
                        LibraryFilter.ALL -> uiStrings.filterProgressLabel
                        LibraryFilter.NEW -> uiStrings.filterNew
                        LibraryFilter.LEARNING -> uiStrings.filterLearning
                        LibraryFilter.MASTERED -> uiStrings.filterMastered
                    },
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            },
            isSelected = currentFilter != LibraryFilter.ALL,
            modifier = Modifier.weight(1f)
        ) { dismiss ->
            DropdownMenuItem(
                text = { 
                    FilterDropDownItemContent(
                        name = uiStrings.filterAll,
                        count = progressAllCount
                    )
                },
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                onClick = { 
                    onFilterSelected(LibraryFilter.ALL)
                    dismiss()
                }
            )
            DropdownMenuItem(
                text = { 
                    FilterDropDownItemContent(
                        name = uiStrings.filterNew,
                        count = progressCounts[LibraryFilter.NEW] ?: 0
                    )
                },
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                onClick = { 
                    onFilterSelected(LibraryFilter.NEW)
                    dismiss()
                }
            )
            DropdownMenuItem(
                text = { 
                    FilterDropDownItemContent(
                        name = uiStrings.filterLearning,
                        count = progressCounts[LibraryFilter.LEARNING] ?: 0
                    )
                },
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                onClick = { 
                    onFilterSelected(LibraryFilter.LEARNING)
                    dismiss()
                }
            )
            DropdownMenuItem(
                text = { 
                    FilterDropDownItemContent(
                        name = uiStrings.filterMastered,
                        count = progressCounts[LibraryFilter.MASTERED] ?: 0
                    )
                },
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                onClick = { 
                    onFilterSelected(LibraryFilter.MASTERED)
                    dismiss()
                }
            )
        }

        // Reserve the same slot as iOS so the three pills do not resize when
        // reset appears, while exposing the action only for active filters.
        Box(modifier = Modifier.size(36.dp), contentAlignment = Alignment.Center) {
            if (filtersApplied) {
                IconButton(
                    onClick = onReset,
                    modifier = Modifier
                        .size(36.dp)
                        .semantics { contentDescription = uiStrings.filterReset }
                ) {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

fun hasActiveLibraryFilters(
    selectedCategoryId: Long?,
    selectedType: EntryType?,
    currentFilter: LibraryFilter
): Boolean = selectedCategoryId != null ||
    selectedType != null ||
    currentFilter != LibraryFilter.ALL

@Composable
fun FilterDropdownButton(
    name: @Composable RowScope.() -> Unit,
    counts: (@Composable RowScope.() -> Unit)? = null,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.(onDismiss: () -> Unit) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val colors = PhraseEchoColors.current

    Box(modifier = modifier) {
        val backgroundColor = colors.surfaceElevated
        val borderColor = if (isSelected) {
            colors.secondary.copy(alpha = 0.7f)
        } else {
            colors.primaryText.copy(alpha = 0.14f)
        }
        val textColor = if (isSelected) colors.selectedText else colors.primaryText

        Row(
            modifier = Modifier
                .height(36.dp)
                .fillMaxWidth()
                .clip(CircleShape)
                .background(backgroundColor)
                .border(0.75.dp, borderColor, CircleShape)
                .clickable { expanded = true }
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Row(
                modifier = Modifier.weight(1f, fill = false),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Name part
                CompositionLocalProvider(
                    LocalTextStyle provides TextStyle(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = textColor
                    )
                ) {
                    name()
                }
                
                // Counts part (If present)
                if (counts != null) {
                    Spacer(Modifier.width(4.dp))
                    counts()
                }
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .width(180.dp)
                .background(colors.surfaceElevated)
        ) {
            content { expanded = false }
        }
    }
}
