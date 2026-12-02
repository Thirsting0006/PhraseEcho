package com.example.phraseecho.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.phraseecho.data.local.entity.Category
import com.example.phraseecho.domain.SupportedLanguage
import com.example.phraseecho.domain.UiStrings
import com.example.phraseecho.ui.components.CategorySelectorSheet
import com.example.phraseecho.ui.theme.PhraseEchoColors
import com.example.phraseecho.ui.viewmodel.CategoryDeletionImpact
import java.util.Locale

@Composable
internal fun HomeFloatingActionBarContainer(
    modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(122.dp)
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0f to MaterialTheme.colorScheme.surface.copy(alpha = 0f),
                        0.34f to MaterialTheme.colorScheme.surface.copy(alpha = 0.22f),
                        0.7f to MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
                        1f to MaterialTheme.colorScheme.surface
                    )
                )
            )
            .navigationBarsPadding()
    ) {
        content(Modifier.align(Alignment.BottomCenter))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeCategorySelectorModal(
    categories: List<Category>,
    categoryCounts: Map<Long, Int>,
    selectedCategoryId: Long?,
    uiStrings: UiStrings,
    onSelect: (Category) -> Unit,
    onCreate: (String) -> Unit,
    onDelete: (Category) -> Unit,
    onUpdate: (Category, String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = PhraseEchoColors.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceElevated,
        scrimColor = Color.Black.copy(alpha = 0.32f),
        dragHandle = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(32.dp)
                        .height(4.dp)
                        .background(
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                            shape = RoundedCornerShape(2.dp)
                        )
                )
            }
        }
    ) {
        CategorySelectorSheet(
            categories = categories,
            categoryCounts = categoryCounts,
            selectedCategoryId = selectedCategoryId,
            onSelect = onSelect,
            onCreate = onCreate,
            onDelete = onDelete,
            onUpdate = onUpdate,
            onDismiss = onDismiss,
            uiStrings = uiStrings
        )
    }
}

@Composable
internal fun HomePermissionRationaleDialog(
    uiStrings: UiStrings,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(uiStrings.permissionTitle) },
        text = { Text(uiStrings.permissionMessage) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                }
                context.startActivity(intent)
            }) {
                Text(uiStrings.permissionGoSettings)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(uiStrings.permissionCancel)
            }
        }
    )
}

@Composable
internal fun HomeCategoryDeletionDialog(
    impact: CategoryDeletionImpact,
    uiLocale: Locale,
    uiStrings: UiStrings,
    onConfirmDelete: (Category, String) -> Unit,
    onDismiss: () -> Unit
) {
    val category = impact.category
    val displayName = if (category.isDefault == 1) {
        uiStrings.categoryGeneral
    } else {
        category.name
    }
    val languageBreakdown = impact.languageCounts.joinToString(" · ") { item ->
        val languageName = SupportedLanguage.fromCode(item.languageCode)
            ?.displayName(uiLocale)
            ?: item.languageCode
        "$languageName ${item.count}"
    }
    val message = if (impact.totalCount == 0) {
        "$displayName\n\n${uiStrings.categoryDeleteEmptyMsg}"
    } else {
        buildString {
            append(displayName)
            append("\n\n")
            append(uiStrings.categoryDeleteImpactFormat.format(impact.totalCount))
            if (impact.languageCounts.size > 1) {
                append("\n")
                append(languageBreakdown)
            }
            append("\n\n")
            append(uiStrings.categoryDeleteMsg)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(uiStrings.dialogDeleteTitle) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = { onConfirmDelete(category, displayName) }) {
                Text(uiStrings.categoryDelete, color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(uiStrings.categoryCancel)
            }
        }
    )
}
