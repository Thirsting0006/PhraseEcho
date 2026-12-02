import SwiftUI
import UIKit

/// Semantic colors shared by the iOS views.
///
/// The light branch intentionally keeps the existing visual values. Dark mode
/// only changes the adaptive branch, so switching appearance does not alter
/// the normal interface or any product behavior.
enum PhraseEchoColors {
    static let background = Color(uiColor: .systemBackground)

    // Existing cards and controls are white in light mode. In dark mode they
    // become the iOS-style elevated neutral surfaces instead of white panels.
    static let surface = adaptive(
        light: .white,
        dark: rgb(0x1C, 0x1C, 0x1E)
    )
    static let surfaceElevated = adaptive(
        light: .white,
        dark: rgb(0x2C, 0x2C, 0x2E)
    )
    static let surfaceVariant = adaptive(
        light: UIColor.systemGray6,
        dark: rgb(0x2C, 0x2C, 0x2E)
    )

    static let primaryText = Color(uiColor: .label)
    static let secondaryText = Color(uiColor: .secondaryLabel)
    static let tertiaryText = Color(uiColor: .tertiaryLabel)
    static let divider = Color(uiColor: .separator)

    // The light values match the existing fixed colors used by PhraseEcho.
    static let controlBorder = adaptive(
        light: UIColor.gray.withAlphaComponent(0.35),
        dark: rgb(0x70, 0x70, 0x75)
    )
    static let border = adaptive(
        light: UIColor.white.withAlphaComponent(0.98),
        dark: rgb(0x48, 0x48, 0x4A)
    )

    static let primary = adaptive(
        light: rgb(0x66, 0xBB, 0x6A),
        dark: rgb(0x81, 0xC7, 0x84)
    )
    static let secondaryBrand = adaptive(
        light: rgb(0x68, 0x9F, 0x38),
        dark: rgb(0xA5, 0xD6, 0xA7)
    )
    static let onPrimary = adaptive(
        light: .white,
        dark: rgb(0x0B, 0x1A, 0x0F)
    )
    static let onError = adaptive(
        light: .white,
        dark: rgb(0x2B, 0x0D, 0x0B)
    )
    static let selectedText = adaptive(
        light: rgb(0x1B, 0x5E, 0x20),
        dark: rgb(0xB7, 0xE4, 0xBA)
    )
    static let selectionActionText = adaptive(
        light: .black,
        dark: rgb(0xF5, 0xF5, 0xF7)
    )
    static let voicePreviewIcon = adaptive(
        light: .black,
        dark: rgb(0xF5, 0xF5, 0xF7)
    )
    static let voicePreviewProgress = adaptive(
        light: .gray,
        dark: rgb(0xAE, 0xAE, 0xB2)
    )

    static let error = adaptive(
        light: .red,
        dark: rgb(0xFF, 0x8A, 0x80)
    )
    static let errorContainer = adaptive(
        light: UIColor.red.withAlphaComponent(0.10),
        dark: rgb(0x5A, 0x1A, 0x18)
    )
    static let warning = adaptive(
        light: .orange,
        dark: rgb(0xFF, 0xB7, 0x4D)
    )
    static let success = adaptive(
        light: .green,
        dark: rgb(0x81, 0xC7, 0x84)
    )
    static let warningContainer = adaptive(
        light: UIColor.orange.withAlphaComponent(0.12),
        dark: rgb(0x4A, 0x2A, 0x07)
    )

    static let forgotGrade = adaptive(
        light: rgb(0xE5, 0x73, 0x73),
        dark: rgb(0xFF, 0x8A, 0x80)
    )
    static let fuzzyGrade = adaptive(
        light: rgb(0x88, 0x88, 0x88),
        dark: rgb(0xFF, 0xD1, 0x66)
    )
    static let goodGrade = adaptive(
        light: rgb(0x68, 0x9F, 0x38),
        dark: rgb(0x81, 0xC7, 0x84)
    )

    static let reviewDecorativeIconFaint = adaptive(
        light: UIColor.gray.withAlphaComponent(0.08),
        dark: rgb(0x48, 0x48, 0x4A)
    )
    static let reviewDecorativeIcon = adaptive(
        light: UIColor.gray.withAlphaComponent(0.18),
        dark: rgb(0x8E, 0x8E, 0x93)
    )
    static let reviewMetaText = adaptive(
        light: UIColor.gray.withAlphaComponent(0.72),
        dark: rgb(0xAE, 0xAE, 0xB2)
    )
    static let reviewMetaBorder = controlBorder
    static let reviewSubtleText = adaptive(
        light: UIColor.gray.withAlphaComponent(0.50),
        dark: rgb(0x8E, 0x8E, 0x93)
    )
    static let reviewSecondaryText = adaptive(
        light: UIColor.gray.withAlphaComponent(0.60),
        dark: rgb(0xAE, 0xAE, 0xB2)
    )

    static let toastBackground = adaptive(
        light: rgb(0x4A, 0x4A, 0x4A).withAlphaComponent(0.90),
        dark: rgb(0x2C, 0x2C, 0x2E)
    )
    static let toastText = adaptive(
        light: .white,
        dark: rgb(0xF5, 0xF5, 0xF7)
    )
    static let selectionControlSurface = adaptive(
        light: UIColor.white.withAlphaComponent(0.92),
        dark: rgb(0x2C, 0x2C, 0x2E)
    )
    static let feedbackBackground = adaptive(
        light: UIColor.black.withAlphaComponent(0.68),
        dark: rgb(0x2C, 0x2C, 0x2E)
    )
    static let feedbackBorder = adaptive(
        light: UIColor.white.withAlphaComponent(0.14),
        dark: rgb(0x48, 0x48, 0x4A)
    )

    static let recordingOverlayText = adaptive(
        light: .white,
        dark: rgb(0xF5, 0xF5, 0xF7)
    )
    static let recordingOverlayBackground = adaptive(
        light: UIColor.black.withAlphaComponent(0.78),
        dark: rgb(0x2C, 0x2C, 0x2E)
    )
    static let startingOverlayBackground = adaptive(
        light: UIColor.orange.withAlphaComponent(0.94),
        dark: rgb(0x4A, 0x2A, 0x07)
    )
    static let cancellingOverlayBackground = adaptive(
        light: UIColor.red.withAlphaComponent(0.92),
        dark: rgb(0x5A, 0x1A, 0x18)
    )

    private static func adaptive(light: UIColor, dark: UIColor) -> Color {
        Color(uiColor: UIColor { traits in
            traits.userInterfaceStyle == .dark ? dark : light
        })
    }

    private static func rgb(_ red: Int, _ green: Int, _ blue: Int) -> UIColor {
        UIColor(
            red: CGFloat(red) / 255,
            green: CGFloat(green) / 255,
            blue: CGFloat(blue) / 255,
            alpha: 1
        )
    }
}
