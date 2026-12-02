package com.example.phraseecho.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.phraseecho.ui.theme.PhraseEchoColors

/**
 * Reusable dropdown menu item row displaying a left-aligned label, right-aligned count,
 * and an optional status indicator dot (with a muted placeholder when count == 0 for alignment).
 */
@Composable
fun FilterDropDownItemContent(
    name: String,
    count: Int,
    showRedDot: Boolean = false
) {
    val colors = PhraseEchoColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        // Left: label
        Text(
            text = name,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        
        Spacer(Modifier.width(12.dp))
        
        // Right: count + optional indicator dot
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End
        ) {
            // Count
            Text(
                text = "$count",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = colors.secondaryText
            )
            
            // Indicator dot / placeholder for consistent vertical alignment
            if (showRedDot) {
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(
                            if (count > 0) {
                                Color(0xFFE53935)  // Material Red 600
                            } else {
                                Color.Gray.copy(alpha = 0.2f)  // Muted placeholder dot
                            }
                        )
                )
            }
        }
    }
}
