# PhraseEcho Dark Mode Visual Specification

Version: v1.0  
Applies to: Android, iOS  
Status: Initial iOS implementation complete; Android follows the same specification

## 1. Goals & Boundaries

PhraseEcho Dark Mode supports nighttime capture, reading, listening, and review. It is strictly a presentation-layer capability and does not change learning data, review algorithms, language settings, import/export, or sync behavior.

Hard constraints:

- Existing Light / Normal mode remains unchanged, including colors, spacing, typography, layout, motion, interactions, and copy.
- Dark Mode is not a black-and-white inversion of the light UI; it defines a dedicated semantic color mapping built on a dark canvas and neutral dark-gray containers.
- Both platforms share color roles, state semantics, and visual hierarchy; exact pixel parity is not required, and native platform controls may use corresponding dynamic system colors.
- This document combines the cross-platform semantic contract and platform implementation mappings so the two platforms do not maintain separate, drifting visual rules.
- Version 1 addresses appearance adaptation only; it does not add sunset schedules, blue-light filters, or time-based automatic switching.
- Appearance follows the system setting exclusively by default, with no in-app Light/Dark override toggle, preserving a single system source of truth. Theme state is not learning data and is excluded from backups and cross-platform sync.

## 2. Visual Principles

1. Use pure black for the primary canvas on iOS to align with native dark-mode conventions and OLED power efficiency; use layered dark grays for cards, input areas, and sheets so the screen maintains clear visual depth.
2. Differentiate content through surface elevation layers and subtle borders rather than heavy shadows. Soften shadows in dark mode to avoid muddy gray halos.
3. Reserve brand green for actions, focus, and state indicators rather than tinting large backgrounds. Brighten brand green appropriately in dark mode and use dark text on primary buttons to ensure sufficient contrast.
4. Preserve existing review-state semantics for red, yellow, green, and blue; never rely on color alone—pair state colors with text, icons, position, or shape.
5. Use high-contrast primary text for body content and step down contrast progressively for secondary/metadata copy without becoming unreadable gray.

## 3. Shared Dark Palette

The table below defines cross-platform semantic tokens and platform mappings. Implementations must use semantic token names rather than hardcoded hex values inside screens. Both platforms preserve the same hierarchy and state semantics without forcing identical neutral RGB values. Actual iOS system color values may vary by OS version, accessibility settings, and environment; never hardcode Apple documentation reference RGB values.

### 3.1 Neutrals & Surface Hierarchy

| Token | iOS Mapping / Reference | Android Material 3 Reference | Usage |
| --- | --- | --- | --- |
| `peBackground` | `systemBackground` (near pure black in dark mode) | `#101010` | Pages, full-screen content, primary reading canvas |
| `peSurface` | `secondarySystemBackground` | `#1C1C1C` | Cards, list rows, standard containers |
| `peSurfaceElevated` | `tertiarySystemBackground` | `#242424` | Dialogs, bottom sheets, overlays, input fields |
| `peSurfaceVariant` | Adaptive `secondarySystemFill` / app token | `#2C2C2C` | Selected items, subtle emphasis areas, control tracks |
| `peDivider` | `separator` | `#3A3A3A` | Dividers, low-emphasis borders |
| `peBorder` | Adaptive app token | `#484848` | Non-interactive edges such as cards |
| `peControlBorder` | Adaptive app token | `#707075` | Input fields and controls requiring clear visible boundaries |
| `peTextPrimary` | `label` | `#F5F5F5` | Phrase body text, titles, primary metrics |
| `peTextSecondary` | `secondaryLabel` | `#B8B8B8` | Translations, descriptions, secondary metadata |
| `peTextTertiary` | `tertiaryLabel` | `#909090` | Timestamps, chart annotations, auxiliary labels |
| `peTextDisabled` | `quaternaryLabel` / disabled semantic color | `#6B6B6B` | Disabled controls, unavailable hints |

Pure black is recommended only for the iOS page canvas and large reading areas; containers must not all be pure black. Android does not need to mirror iOS's pure-black base layer and may use Material 3 neutral dark surfaces for more consistent elevation hierarchy. The Android values above are v1 references, not business data or sync fields.

### 3.2 Brand & Actions

| Token | Dark Value | Usage |
| --- | --- | --- |
| `pePrimary` | `#81C784` | Primary actions, active selection, focus borders, links |
| `pePrimaryPressed` | `#A5D6A7` | Pressed or highlighted brand state |
| `peOnPrimary` | `#0B1A0F` | Text and icons placed on `pePrimary` |
| `pePrimaryContainer` | `#1F3A24` | Soft fill for selected cards and primary state badges |
| `peOnPrimaryContainer` | `#B7E4BA` | Text and icons placed on `pePrimaryContainer` |

Light mode continues using the existing `UnifiedGreen`, `SageGreen`, and related values; never modify light-mode values to share dark tokens.

### 3.3 Review States, Warnings & Errors

| Semantic Role | Foreground | Container / Feedback Fill | Usage |
| --- | --- | --- | --- |
| Forgot / Delete | `#FF8A80` | `#5A1A18` | Forgot grade, deletion, irreversible actions |
| Fuzzy / Caution | `#FFD166` | `#4A3A08` | Fuzzy grade, pending confirmation, cautions |
| Good / Positive | `#81C784` | `#1F3A24` | Good grade, completion, positive feedback |
| Easy / Info | `#90CAF9` | `#173B5A` | Easy/excellent indicator, informational hints |
| Offline / Warning | `#FFB74D` | `#4A2A07` | Offline state, configuration reminders, recoverable warnings |
| Neutral Feedback | `#C7D0D5` | `#2B3135` | Neutral or fuzzy non-warning feedback |

Review feedback regions use only low-saturation container fills—never flood the entire screen with bright colors. Existing state names and grading semantics remain unchanged.

## 4. Component Rules

### Pages & Navigation

- Page backgrounds use `peBackground`.
- Standard cards and list containers use `peSurface`; overlays, dialogs, and sheets use `peSurfaceElevated`.
- Top bars, bottom bars, and safe areas must not show leftover white bands from Light Mode.
- Status bar and navigation bar icons switch to light icons in dark mode; do not force pure-black system bars on every screen.

### Text & Icons

- Phrase text uses `peTextPrimary`, translations and explanations use `peTextSecondary`, and metadata uses `peTextTertiary`.
- Disabled text uses `peTextDisabled`; do not reduce primary text opacity to produce dimmer text than `peTextDisabled`.
- Standard icons follow adjacent text semantic colors; decorative icons do not use extra bright accents.
- Minimum contrast targets: at least `4.5:1` for normal body text against its background, at least `3:1` for large text, and at least `3:1` for key icons and control borders. Standard dividers may use `peDivider`, while interactive control borders requiring clear visibility use `peControlBorder`.

### Buttons, Pills & Selectors

- Primary button: `pePrimary` background + `peOnPrimary` text/icon.
- Secondary button: transparent or `peSurfaceElevated` background + `pePrimary` border/text.
- Unselected chip/pill: `peSurfaceElevated`; selected chip/pill: `pePrimaryContainer` + `peOnPrimaryContainer`.
- Delete buttons use error semantics; never style destructive actions with brand green relying solely on label copy.
- Focus states use a `pePrimary` border or ring rather than relying solely on darkening the background.

### Input Fields

- Input areas use `peSurfaceElevated`.
- Unfocused borders use `peControlBorder` and focused borders use `pePrimary`; use `peBorder` only for non-interactive edges like cards.
- Placeholder text uses `peTextTertiary`; entered text uses `peTextPrimary`.
- Never leave pure-white Light Mode input backgrounds.

### Review Screen

- Phrase, translation, phonetics, and notes retain their existing information hierarchy, replacing colors only.
- Grading button colors and meanings remain unchanged; selected, pressed, and disabled states must include luminance or border changes.
- Secondary buttons such as "Next" use dark surface + brand border rather than a white fill.
- Playback controls may use the brand color as the primary visual focal point, but playback failures only display an error hint and never alter saved data state.
- Review flash feedback uses the container colors from Section 3.3 and restores the page background after the brief feedback ends.

### Library, Statistics, Settings

- Search, filter, category, and settings rows use standard surface hierarchy; active filters use brand container fill or brand border.
- Charts retain existing data semantics and color order; where colors are close, pair with legends, labels, line styles, or shapes.
- Empty, loading, error, and success states use semantic colors rather than white cards as default backdrops.
- Warning, error, and delete confirmation dialogs use `peSurfaceElevated` with a black scrim at `55%–68%` opacity.

## 5. Platform Mappings

### Android

- Map tokens through Material 3 `ColorScheme`: `background` → `peBackground`, `surface` → `peSurface`, `surfaceVariant` → `peSurfaceVariant`, and `on*` roles → text/icon tokens. Dialogs, inputs, and elevated containers use Material 3 container/elevation roles visually aligned with `peSurfaceElevated`.
- Keep system dark mode as the sole source of truth without adding an in-app override; Composables must not store or derive business state.
- Android 12+ dynamic color is optional and not a prerequisite for Dark Mode. PhraseEcho v1 keeps dynamic color disabled by default to preserve brand green and cross-platform state semantics; if enabled later, it requires dedicated regression testing for light/dark contrast and brand fidelity without replacing review-state colors.
- Prefer Material component defaults for pressed, disabled, and elevation states rather than porting iOS system color names or UIKit dimensions.
- Audit every hardcoded `Color.White`, `Color.Black`, `Color.LightGray`, `Color.DarkGray`, and fixed light background individually to decide whether it is a content color, semantic color, or theme token. White icons on brand buttons may remain as the semantic equivalent of `peOnPrimary`, but white must never be used as a page backdrop.

### iOS

- Use SwiftUI `colorScheme` and adaptive colors. Prefer `systemBackground`, `secondarySystemBackground`, `tertiarySystemBackground`, and their SwiftUI equivalents for neutral surfaces to get standard base/elevated layering. Where existing Light Mode uses pure white and must not change, use an adaptive app token that preserves pure white in light mode and maps to this specification in dark mode.
- Prefer dynamic system colors (`.primary`, `.secondary`, `UIColor.label`, `UIColor.separator`) for text and dividers; use PhraseEcho adaptive semantic tokens with light/dark variants for brand colors, review-state colors, and feedback containers.
- Audit `NavigationBar`, `Sheet`, `Alert`, `List`, `TextField`, `Toolbar`, and safe areas in dark mode rather than switching only root backgrounds.
- Do not force `.preferredColorScheme(.dark)` globally; allow system appearance to drive the app naturally with no in-app override in v1.

## 6. Light-Mode Preservation Acceptance Criteria

- Light-mode screenshots of key screens show no visible changes before and after dark-mode adaptation; whenever hardcoded colors are replaced, the light branch must explicitly retain the original value.
- Switching system Light/Dark appearance updates the app immediately without restart and without disrupting the active screen, review progress, or typed input.
- No white flashes or light-mode artifacts appear on cold start, navigation transitions, dialogs, sheets, keyboard presentation, or back navigation.
- Dark mode is verified across long phrases, empty states, loading, errors, delete confirmations, review completion, and statistics charts.
- Color is never the sole carrier of meaning; state meanings remain clear via VoiceOver/TalkBack and auxiliary text.

## 7. Implementation Order

Initial rollout targets iOS first in this fixed order:

1. Build shared semantic token Color Assets / SwiftUI wrappers on iOS without changing business logic.
2. Adapt global backgrounds, navigation, lists, dialogs, and inputs first, followed by Review, Library, Statistics, and Settings screen details.
3. Audit and replace dark-sensitive hardcoded `Color.white`, fixed gray, and black backgrounds on iOS while keeping Light Mode output identical.
4. Run visual regression across system Light, system Dark, app relaunch, navigation transitions, and review interactions.
5. Once iOS is stable, map the same token table to Android and resolve any remaining hardcoded light areas in Android's Material 3 dark theme.
