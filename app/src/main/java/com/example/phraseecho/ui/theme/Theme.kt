package com.example.phraseecho.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.WindowCompat

private val DarkColorScheme = darkColorScheme(
    primary = DarkPhraseEchoColors.primary,
    onPrimary = DarkPhraseEchoColors.onAccent,
    primaryContainer = DarkPhraseEchoColors.selectedSurface,
    onPrimaryContainer = DarkPhraseEchoColors.selectedText,
    secondary = DarkPhraseEchoColors.secondary,
    onSecondary = DarkPhraseEchoColors.onAccent,
    secondaryContainer = DarkPhraseEchoColors.surfaceVariant,
    onSecondaryContainer = DarkPhraseEchoColors.primaryText,
    tertiary = DarkPhraseEchoColors.fuzzyGrade,
    onTertiary = Color(0xFF2B2100),
    error = DarkPhraseEchoColors.error,
    onError = Color(0xFF2B0D0B),
    errorContainer = DarkPhraseEchoColors.flashRed,
    onErrorContainer = DarkPhraseEchoColors.error,
    background = DarkPhraseEchoColors.background,
    onBackground = DarkPhraseEchoColors.primaryText,
    surface = DarkPhraseEchoColors.surface,
    onSurface = DarkPhraseEchoColors.primaryText,
    surfaceVariant = DarkPhraseEchoColors.surfaceVariant,
    onSurfaceVariant = DarkPhraseEchoColors.secondaryText,
    outline = DarkPhraseEchoColors.controlBorder,
    outlineVariant = DarkPhraseEchoColors.border
)

private val LightColorScheme = lightColorScheme(
    primary = UnifiedGreen,
    secondary = SageGreen,
    tertiary = Pink40,
    error = MutedRed,
    background = androidx.compose.ui.graphics.Color(0xFFFFFBFE),
    surface = androidx.compose.ui.graphics.Color(0xFFFFFBFE),
    onPrimary = androidx.compose.ui.graphics.Color.White,
    onSecondary = androidx.compose.ui.graphics.Color.White,
    onBackground = CharcoalBlack,
    onSurface = CharcoalBlack,
    onSurfaceVariant = SteelGray,
    surfaceVariant = LightGrayBackground
)

@Composable
fun PhraseEchoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Disable dynamic color by default to maintain brand consistency (UnifiedGreen)
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    val phraseEchoColors = if (darkTheme) DarkPhraseEchoColors else LightPhraseEchoColors
    val view = LocalView.current

    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            window.statusBarColor = phraseEchoColors.background.toArgb()
            window.navigationBarColor = phraseEchoColors.background.toArgb()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(LocalPhraseEchoColors provides phraseEchoColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
