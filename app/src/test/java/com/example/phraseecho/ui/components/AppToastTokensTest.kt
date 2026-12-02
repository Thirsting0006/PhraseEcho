package com.example.phraseecho.ui.components

import java.io.File
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppToastTokensTest {

    @Test
    fun matchesIosToastVisualContract() {
        assertEquals(200.dp, AppToastTokens.minWidth)
        assertEquals(340.dp, AppToastTokens.maxWidth)
        assertEquals(40.dp, AppToastTokens.minHeight)
        assertEquals(16.dp, AppToastTokens.horizontalPadding)
        assertEquals(10.dp, AppToastTokens.verticalPadding)
        assertEquals(28.dp, AppToastTokens.cornerRadius)
        assertEquals(Color(0xE64A4A4A), AppToastTokens.containerColor)
        assertEquals(FontWeight.Medium, AppToastTokens.messageWeight)
        assertEquals(FontWeight.Bold, AppToastTokens.actionWeight)
        assertEquals(TextAlign.Center, AppToastTokens.messageTextAlign)
    }

    @Test
    fun actionDoesNotIncreaseTheToastCapsuleHeight() {
        val source = File(
            "src/main/java/com/example/phraseecho/ui/components/AppToast.kt"
        ).readText()

        assertFalse(source.contains(".padding(vertical = 8.dp)"))
        assertTrue(source.contains("minWidth = AppToastTokens.actionMinWidth"))
        assertTrue(source.contains("minHeight = AppToastTokens.minHeight"))
    }
}
