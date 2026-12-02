package com.example.phraseecho.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.phraseecho.domain.UiStrings
import com.example.phraseecho.ui.theme.PhraseEchoColors

/**
 * Actions for Library multi-selection.
 *
 * The page owns the dialogs opened by move and delete. This component only
 * exposes the actions and their enabled state, so it can be placed in any
 * page-level Scaffold without owning selection or dialog state.
 */
@Composable
fun LibrarySelectionBottomBar(
    uiStrings: UiStrings,
    onSelectAll: () -> Unit,
    onInvertSelection: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    actionsEnabled: Boolean = true
) {
    val colors = PhraseEchoColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.surfaceElevated.copy(alpha = 0.86f),
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp)
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(
                space = 6.dp,
                alignment = Alignment.CenterHorizontally
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SelectionActionPill(
                title = uiStrings.librarySelectAll,
                onClick = onSelectAll,
                enabled = actionsEnabled,
                modifier = Modifier.weight(1f)
            )
            SelectionActionPill(
                title = uiStrings.libraryInvertSelection,
                onClick = onInvertSelection,
                enabled = actionsEnabled,
                modifier = Modifier.weight(1f)
            )
            SelectionActionPill(
                title = uiStrings.libraryMove,
                onClick = onMove,
                enabled = actionsEnabled,
                modifier = Modifier.weight(1f)
            )
            SelectionActionPill(
                title = uiStrings.categoryDelete,
                onClick = onDelete,
                enabled = actionsEnabled,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SelectionActionPill(
    title: String,
    onClick: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = PhraseEchoColors.current
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(52.dp),
        shape = CircleShape,
        color = colors.surfaceElevated.copy(alpha = 0.92f),
        border = BorderStroke(
            width = 0.75.dp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
        ),
        shadowElevation = 0.dp
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = title,
                modifier = Modifier.padding(horizontal = 4.dp),
                color = MaterialTheme.colorScheme.onSurface.copy(
                    alpha = if (enabled) 1f else 0.38f
                ),
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
