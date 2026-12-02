package com.example.phraseecho.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Material3 Theme Colors
val Purple80 = Color(0xFFD0BCFF)
val PurpleGrey80 = Color(0xFFCCC2DC)
val Pink80 = Color(0xFFEFB8C8)

val Purple40 = Color(0xFF6650a4)
val PurpleGrey40 = Color(0xFF625b71)
val Pink40 = Color(0xFF7D5260)

// ========================================
// Semantic Colors (App-Specific)
// ========================================
// These colors are used for specific UI elements and algorithm states.
// They are defined here to avoid hardcoding hex values throughout the app.

// Brand & Primary Colors
val UnifiedGreen = Color(0xFF66BB6A)  // Primary brand color (success, active state)
val SageGreen = Color(0xFF689F38)     // Secondary green (category, positive actions)

// Review Algorithm Colors (Spaced Repetition System)
val MutedRed = Color(0xFFE57373)      // Forgot/Delete actions
val SoftYellow = Color(0xFFFFF59D)    // Fuzzy/Warning states
val PaleGreen = Color(0xFFA5D6A7)     // Good/Success states
val LightBlue = Color(0xFF90CAF9)     // Easy/Excellent states
val WarningOrange = Color(0xFFFF9800) // Warning/Offline states

// Review Flash Colors (Visual Feedback)
val FlashRed = Color(0xFFFFEBEE)      // Forgot flash
val FlashGray = Color(0xFFE0E6ED)     // Fuzzy flash
val FlashGreen = Color(0xFFF1F8E9)    // Good flash

// Swipe Action Colors (iOS Style Tokens)
val SwipeBlue = Color(0xFF007AFF)     // iOS standard system blue (edit)
val SwipeGreen = Color(0xFF34C759)    // iOS standard system green
val SwipeRed = Color(0xFFFF3B30)      // iOS standard system red (delete)
val SwipeSlotGray = Color(0xFFEFEFF4) // iOS style swipe slot background gray

// Text Colors (Fallback for non-Material3 contexts)
val CharcoalBlack = Color(0xFF333333) // Primary text
val SteelGray = Color(0xFF888888)     // Secondary text
val InactiveGray = Color(0xFFB0BEC5) // Inactive/disabled text
val BorderGray = Color(0xFFBDBDBD)    // Borders and dividers

// Background Colors (Fallback)
val LightGrayBackground = Color(0xFFF5F5F5) // Editing/input backgrounds

// Structure bar colors for review summary
val StructureOnTrack = Color(0xFF5E917F)        // Saturated deep green
val StructureNeedsReview = Color(0xFF9EA7B0)   // Neutral gray
val StructureRelearning = Color(0xFF6789A5)    // Muted blue-gray

/**
 * Android-specific semantic palette.
 *
 * The light palette keeps the existing visual values. Dark mode changes only
 * the adaptive branch and never changes business state or layout metrics.
 */
data class PhraseEchoColorPalette(
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceVariant: Color,
    val controlTrack: Color,
    val selectedControl: Color,
    val selectedSurface: Color,
    val primary: Color,
    val secondary: Color,
    val primaryText: Color,
    val secondaryText: Color,
    val tertiaryText: Color,
    val mutedIcon: Color,
    val divider: Color,
    val border: Color,
    val controlBorder: Color,
    val selectedText: Color,
    val onAccent: Color,
    val error: Color,
    val warning: Color,
    val success: Color,
    val recordingActive: Color,
    val cancellingOverlay: Color,
    val forgotGrade: Color,
    val fuzzyGrade: Color,
    val goodGrade: Color,
    val flashRed: Color,
    val flashGray: Color,
    val flashGreen: Color,
    val swipeSlot: Color,
    val toastBackground: Color,
    val overlayBackground: Color,
    val overlayText: Color
)

val LightPhraseEchoColors = PhraseEchoColorPalette(
    background = Color.White,
    surface = Color.White,
    surfaceElevated = Color.White,
    surfaceVariant = LightGrayBackground,
    controlTrack = Color(0xFFEEF0EE),
    selectedControl = Color.White,
    selectedSurface = UnifiedGreen.copy(alpha = 0.08f),
    primary = UnifiedGreen,
    secondary = SageGreen,
    primaryText = CharcoalBlack,
    secondaryText = Color(0xFF6B7280),
    tertiaryText = Color(0xFF9CA3AF),
    mutedIcon = Color(0xFF9CA3AF),
    divider = Color.LightGray.copy(alpha = 0.3f),
    border = Color.LightGray.copy(alpha = 0.4f),
    controlBorder = Color.LightGray.copy(alpha = 0.4f),
    selectedText = Color(0xFF1B5E20),
    onAccent = Color.White,
    error = MutedRed,
    warning = WarningOrange,
    success = UnifiedGreen,
    recordingActive = Color.Red,
    cancellingOverlay = Color.Red.copy(alpha = 0.92f),
    forgotGrade = MutedRed,
    fuzzyGrade = SteelGray,
    goodGrade = SageGreen,
    flashRed = FlashRed,
    flashGray = FlashGray,
    flashGreen = FlashGreen,
    swipeSlot = SwipeSlotGray,
    toastBackground = Color(0xFF4A4A4A).copy(alpha = 0.9f),
    overlayBackground = Color.Black.copy(alpha = 0.78f),
    overlayText = Color.White
)

val DarkPhraseEchoColors = PhraseEchoColorPalette(
    background = Color(0xFF101010),
    surface = Color(0xFF1C1C1C),
    surfaceElevated = Color(0xFF242424),
    surfaceVariant = Color(0xFF2C2C2C),
    controlTrack = Color(0xFF2C2C2E),
    selectedControl = Color(0xFF3A3A3C),
    selectedSurface = Color(0xFF1F3A24),
    primary = Color(0xFF81C784),
    secondary = Color(0xFFA5D6A7),
    primaryText = Color(0xFFF5F5F5),
    secondaryText = Color(0xFF9E9E9E),
    tertiaryText = Color(0xFF757575),
    mutedIcon = Color(0xFF8E8E93),
    divider = Color(0xFF3A3A3A),
    border = Color(0xFF484848),
    controlBorder = Color(0xFF707075),
    selectedText = Color(0xFFB7E4BA),
    onAccent = Color(0xFF0B1A0F),
    error = Color(0xFFFF8A80),
    warning = Color(0xFFFFB74D),
    success = Color(0xFF81C784),
    recordingActive = Color(0xFFFF8A80),
    cancellingOverlay = Color(0xFF5A1A18),
    forgotGrade = Color(0xFFFF8A80),
    fuzzyGrade = Color(0xFFFFD166),
    goodGrade = Color(0xFF81C784),
    flashRed = Color(0xFF5A1A18),
    flashGray = Color(0xFF2B3135),
    flashGreen = Color(0xFF1F3A24),
    swipeSlot = Color(0xFF2C2C2C),
    toastBackground = Color(0xFF2C2C2E),
    overlayBackground = Color(0xFF2C2C2C),
    overlayText = Color(0xFFF5F5F7)
)

val LocalPhraseEchoColors = staticCompositionLocalOf { LightPhraseEchoColors }

object PhraseEchoColors {
    val current: PhraseEchoColorPalette
        @Composable get() = LocalPhraseEchoColors.current
}
