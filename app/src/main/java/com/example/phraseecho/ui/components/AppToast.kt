package com.example.phraseecho.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.phraseecho.ui.theme.PhraseEchoColors

internal object AppToastTokens {
    val minWidth: Dp = 200.dp
    val maxWidth: Dp = 340.dp
    val minHeight: Dp = 40.dp
    val horizontalPadding: Dp = 16.dp
    val verticalPadding: Dp = 10.dp
    val actionMinWidth: Dp = 48.dp
    val cornerRadius: Dp = 28.dp
    val containerColor: Color = Color(0xFF4A4A4A).copy(alpha = 0.9f)
    val messageWeight: FontWeight = FontWeight.Medium
    val messageTextAlign: TextAlign = TextAlign.Center
    val actionWeight: FontWeight = FontWeight.Bold
    val cornerShape = RoundedCornerShape(cornerRadius)
    val shadowElevation: Dp = 4.dp
}

/** Renders every transient Android app message with the iOS AppToast geometry. */
@Composable
fun AppToastHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 8.dp
) {
    SnackbarHost(
        hostState = hostState,
        modifier = modifier.padding(bottom = bottomPadding)
    ) { data ->
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppToastTokens.horizontalPadding),
            contentAlignment = Alignment.Center
        ) {
            AppToast(data)
        }
    }
}

@Composable
private fun AppToast(snackbarData: SnackbarData) {
    val colors = PhraseEchoColors.current
    Surface(
        modifier = Modifier
            .widthIn(
                min = AppToastTokens.minWidth,
                max = AppToastTokens.maxWidth
            )
            .defaultMinSize(minHeight = AppToastTokens.minHeight),
        shape = AppToastTokens.cornerShape,
        color = colors.toastBackground,
        shadowElevation = AppToastTokens.shadowElevation
    ) {
        snackbarData.visuals.actionLabel?.let { actionLabel ->
            Row(
                modifier = Modifier
                    .widthIn(
                        min = AppToastTokens.minWidth,
                        max = AppToastTokens.maxWidth
                    )
                    .defaultMinSize(minHeight = AppToastTokens.minHeight)
                    .padding(horizontal = AppToastTokens.horizontalPadding),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = snackbarData.visuals.message,
                    modifier = Modifier
                        .padding(vertical = AppToastTokens.verticalPadding),
                    color = colors.overlayText,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = AppToastTokens.messageWeight
                    ),
                    textAlign = TextAlign.Start
                )

                Box(
                    modifier = Modifier
                        .defaultMinSize(
                            minWidth = AppToastTokens.actionMinWidth,
                            minHeight = AppToastTokens.minHeight
                        )
                        .clickable(
                            role = Role.Button,
                            onClick = snackbarData::performAction
                        )
                        .semantics { role = Role.Button },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = actionLabel,
                        color = colors.overlayText,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = AppToastTokens.actionWeight
                        ),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        } ?: Text(
            text = snackbarData.visuals.message,
            modifier = Modifier.padding(
                horizontal = AppToastTokens.horizontalPadding,
                vertical = AppToastTokens.verticalPadding
            ),
            color = colors.overlayText,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = AppToastTokens.messageWeight
            ),
            textAlign = AppToastTokens.messageTextAlign
        )
    }
}
