# PhraseEcho

**PhraseEcho** is an offline-first language learning application built around native audio capture, phrase management, and spaced listening review. The repository maintains independent native **Android** and **iOS** implementations unified by a shared cross-platform behavioral contract and the **EchoFlow v5.4** scheduling protocol.

---

## Core Philosophy & Workflow

> **Phrases are training fuel, not permanent debt.**

Instead of forcing learners to clear an ever-growing backlog of overdue flashcards, **EchoFlow** prioritizes the next highest-value listening opportunity:

1. **Capture**: Record or type native phrases in real time with voice-first input, automatic deduplication, and strict per-language isolation.
2. **Blind Listening Review**: Practice via a 4-layer opportunity queue (`Protected Fresh`, `Active Fuzzy`, `Normal Learning`, `Recovery`) using 3 grades (`Forgot`, `Fuzzy`, `Good`).
3. **Graduate & Listen**: Phrases with `3+` consecutive formal `Good` ratings spanning at least `7` days complete active training (with manual retraining available anytime) and can be revisited in **Radio** continuous listening mode.

---

## Key Features

- **Voice-First Capture & Unified Library Home**
  - Press-to-record speech capture and direct text entry with automatic duplicate detection and category organization.
  - Strict **learning-language isolation**: capture, search, filtering, review queues, statistics, and CSV exchange are scoped to the active learning language (`18` canonical BCP-47 languages supported).
- **EchoFlow v5.4 Spaced Listening**
  - Opportunity-driven **4-layer review queue** with atomic updates to `Entry`, `ReviewLog`, and active-training completion.
  - Supports **manual retraining** of completed phrases and **Radio** continuous listening mode with configurable scope tabs.
- **Offline-First Translation & Optional AI**
  - On-device translation via **ML Kit** (Android) and **Apple Translation** (iOS).
  - Optional user-triggered AI translation/enhancement using user-supplied API keys stored securely in `EncryptedSharedPreferences` (Android) or **Keychain** (iOS) — no bundled keys, no automatic cloud uploads.
- **Natural Speech Playback (TTS)**
  - Language-isolated playback with strict same-language locale fallback.
  - **iOS**: Offline **Supertonic 3** Core ML voices (via FluidAudio) for supported languages, with `AVSpeechSynthesizer` fallback.
  - **Android**: System `TextToSpeech` lifecycle management.
- **Statistics & Data Portability**
  - EchoFlow v5 statistics covering review trends, completion flow, and Radio exposure.
  - **CSV** import/export scoped to the active learning language.
  - Transactional **JSON full backup/restore** (v1/v2) across all learning languages, plus optional **iCloud Drive** JSON backup on iOS.
- **Multilingual & Adaptive UI**
  - System-following UI localization across 7 languages (`zh-Hans`, `en`, `es`, `fr`, `de`, `ja`, `ko`) and adaptive Light/Dark themes.

---

## Tech Stack

| Layer | Android (`app/`) | iOS (`ios/`) |
| --- | --- | --- |
| **UI & Navigation** | Jetpack Compose (Material 3), Navigation Compose | SwiftUI, Swift Charts |
| **State & DI** | ViewModel + StateFlow, Hilt | Observation (`@Observable`) |
| **Persistence** | Room (SQLite, Paging 3, forward migrations), DataStore | SwiftData (`ModelContext.transaction`) |
| **Secrets** | `EncryptedSharedPreferences` | Keychain |
| **Speech & Translation** | Android `TextToSpeech`, Speech / Groq Whisper, ML Kit Translate | FluidAudio + Supertonic 3 Core ML, `AVSpeechSynthesizer`, Apple Speech / `SpeechTranscriber`, Apple Translation |
| **Minimum Target** | Android 8.0 (`minSdk 26`, `targetSdk 34`, JVM 17) | iOS 18.0 (`IPHONEOS_DEPLOYMENT_TARGET = 18.0`) |

---

## Repository Structure

```text
PhraseEcho/
├── app/                     # Android application (Kotlin, Compose, Room, Hilt)
├── ios/                     # iOS application (SwiftUI, SwiftData, Xcode project)
├── docs/                    # Architecture, database, EchoFlow protocol, and contracts
├── test-fixtures/           # Shared test fixtures and backup samples
├── tools/                   # Utility and analysis scripts
├── AGENTS.md                # Repository engineering and contract guidelines
├── build.gradle.kts         # Root Gradle build configuration
└── settings.gradle.kts      # Gradle module settings
```

---

## Building & Testing

### Prerequisites & Configuration

- **Android**: **JDK 17** and Android SDK (API 34).
- **iOS**: **Xcode** with **iOS 18.0+ SDK** (Swift Package dependencies such as FluidAudio are resolved by Xcode).
- **API Keys (Optional)**: Core offline capture, translation, TTS, and review work out of the box without any API keys or `local.properties` secrets. Optional LLM / Groq Whisper keys are configured in-app by the user at runtime.

### Android

```sh
# Compile debug Kotlin sources
./gradlew :app:compileDebugKotlin

# Run JVM unit tests
./gradlew :app:testDebugUnitTest

# Run lint checks
./gradlew :app:lintDebug

# Build debug / release APKs
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

### iOS

Open `ios/PhraseEcho.xcodeproj` in Xcode (targeting **iOS 18.0+**) and build/run the `PhraseEcho` scheme on a simulator or physical device.

---

## Documentation

Authoritative specifications and design documents live in [`docs/`](docs/):

- [EchoFlow v5.4 Algorithm Protocol](docs/echoflow-v5.4-protocol.md)
- [Cross-Platform Behavior Contract](docs/cross-platform-behavior-contract.md)
- [Android Application Architecture](docs/android-architecture.md)
- [Android Database Design](docs/android-database-design.md)
- [iOS Architecture & Implementation Design](docs/ios-architecture.md)
- [Dark Mode Visual Specification](docs/dark-mode-visual-spec.md)
