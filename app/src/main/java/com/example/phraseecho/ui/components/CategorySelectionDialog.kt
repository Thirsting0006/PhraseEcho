package com.example.phraseecho.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.phraseecho.data.local.entity.Category
import com.example.phraseecho.domain.UiStrings
import com.example.phraseecho.ui.theme.SageGreen
import com.example.phraseecho.ui.theme.CharcoalBlack
import com.example.phraseecho.ui.theme.PhraseEchoColors
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color

/**
 * Category Selection Dialog
 * 
 * Created for Phase 132 multi-selection feature.
 * Displays a list of categories for batch move operation.
 * User selects target category, then all selected entries are moved.
 */
@Composable
fun CategorySelectionDialog(
    categories: List<Category>,
    categoryCounts: Map<Long, Int>,
    uiStrings: UiStrings,
    onCategorySelected: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = PhraseEchoColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = uiStrings.categoryMoveToTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 400.dp),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                items(categories) { category ->
                    val current = categoryCounts[category.id] ?: 0
                    val displayName = if (category.isDefault == 1) uiStrings.categoryGeneral else category.name

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                onCategorySelected(category.id)
                                onDismiss()
                            }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Folder,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = colors.mutedIcon
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = displayName,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            
                            Text(
                                text = "$current",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.primaryText
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(uiStrings.categoryCancel, color = colors.secondaryText)
            }
        },
        containerColor = colors.surfaceElevated,
        shape = RoundedCornerShape(16.dp)
    )
}
