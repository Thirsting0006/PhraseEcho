package com.example.phraseecho.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.phraseecho.data.local.entity.Category
import com.example.phraseecho.domain.UiStrings
import com.example.phraseecho.ui.theme.PhraseEchoColors

/** Shared category capsule and menu used by the review and statistics headers. */
@Composable
internal fun CategoryFilterMenu(
    categoryName: String,
    selectedCategoryId: Long?,
    categories: List<Category>,
    categoryCounts: Map<Long, Int>,
    allCount: Int,
    uiStrings: UiStrings,
    onCategorySelected: (Long?) -> Unit,
    showRedDot: Boolean = false
) {
    var showCategoryMenu by remember { mutableStateOf(false) }
    val colors = PhraseEchoColors.current

    Box(modifier = Modifier.padding(end = 8.dp)) {
        val isSelected = selectedCategoryId != null
        val backgroundColor = colors.surfaceElevated
        val borderColor = if (isSelected) {
            colors.secondary.copy(alpha = 0.6f)
        } else {
            colors.controlBorder.copy(alpha = 0.4f)
        }
        val textColor = if (isSelected) colors.selectedText else colors.secondaryText

        Row(
            modifier = Modifier
                .widthIn(min = 80.dp, max = 140.dp)
                .height(32.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(backgroundColor, RoundedCornerShape(16.dp))
                .border(0.5.dp, borderColor, RoundedCornerShape(16.dp))
                .clickable { showCategoryMenu = true }
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = categoryName,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Start
            )
            Icon(
                imageVector = Icons.Default.ArrowDropDown,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = textColor.copy(alpha = 0.6f)
            )
        }

        DropdownMenu(
            expanded = showCategoryMenu,
            onDismissRequest = { showCategoryMenu = false },
            modifier = Modifier
                .width(180.dp)
                .background(colors.surfaceElevated)
        ) {
            DropdownMenuItem(
                text = {
                    FilterDropDownItemContent(
                        name = uiStrings.filterAll,
                        count = allCount,
                        showRedDot = showRedDot
                    )
                },
                onClick = {
                    onCategorySelected(null)
                    showCategoryMenu = false
                }
            )

            categories.forEach { category ->
                val categoryDisplayName = if (category.isDefault == 1) {
                    uiStrings.categoryGeneral
                } else {
                    category.name
                }
                DropdownMenuItem(
                    text = {
                        FilterDropDownItemContent(
                            name = categoryDisplayName,
                            count = categoryCounts[category.id] ?: 0,
                            showRedDot = showRedDot
                        )
                    },
                    onClick = {
                        onCategorySelected(category.id)
                        showCategoryMenu = false
                    }
                )
            }
        }
    }
}
