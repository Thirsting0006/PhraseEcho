# PhraseEcho iOS Architecture & Implementation Design

**Status**: Authoritative iOS implementation design; core features and Supertonic 3 multilingual TTS completed and device-verified  
**Last Updated**: 2026-08-29  
**Minimum OS Version**: iOS 18  
**Shared Outcomes**: Governed by [Cross-Platform Behavior Contract](cross-platform-behavior-contract.md)

## 1. Goals & Boundaries

The initial iOS version is an independent native implementation that produces identical business outcomes to Android for learning data, EchoFlow, language isolation, full backup/restore, and critical failure visibility. The goal is a lean, complete application built with Apple-native capabilities without replicating Android's historical layers or platform workarounds.

Explicitly out of scope for v1: Kotlin Multiplatform, shared Android/iOS runtime code, Hilt equivalents, DI frameworks, one UseCase per operation, generic Repository/Manager base classes, CloudKit sync, Android v8→v15 database migrations, Room Paging parameters, legacy TTS caches, Tags, and a separate iOS database design document. Third-party dependencies are limited to `FluidAudio`, proven necessary by implementation; do not pre-build extension frameworks for speculative future services.

## 2. Technology Choices

| Purpose | iOS v1 Choice |
| --- | --- |
| UI & Navigation | SwiftUI |
| Screen State | Observation (small `@Observable` state objects, created only where needed) |
| Local Persistence | SwiftData |
| Transactions | `ModelContext.transaction` |
| Text-to-Speech (TTS) | FluidAudio 0.15.6 + Supertonic 3 Core ML; `AVSpeechSynthesizer` for Chinese and fallback |
| Speech Recognition (STT) | Apple Speech |
| Translation | Apple Translation |
| Manual AI Enhancement | `URLSession` + OpenRouter-compatible API |
| Charts | Swift Charts |
| Secrets | Keychain |
| File Import/Export | SwiftUI `fileImporter` / `fileExporter` |
| JSON | Dedicated `Codable` wire models |

Apple Translation acceptance must be performed on a physical iOS 18 device and cannot be substituted by simulator results. Speech recognition branches by OS version: on iOS 18–25, use `SFSpeechRecognizer` for the selected learning language, requiring on-device recognition when `supportsOnDeviceRecognition` is true and permitting Apple network recognition otherwise—never silently switching languages or auto-detecting. On iOS 26, prioritize `SpeechTranscriber` with language models downloaded and installed via `AssetInventory` for on-device recognition, falling back to the `SFSpeechRecognizer` path only when the language or device is unsupported. TTS routes by learning language: English, Spanish, French, German, Japanese, and Korean prioritize Supertonic 3, while Chinese uses Apple directly; when Supertonic fails, fall back only to the active learning language's Apple exact/base locale—never another language or English.

## 3. Minimal Code Structure

```text
PhraseEcho-iOS/
├── Models/       Entry, Category, ReviewLog
├── Domain/       ReviewEngine, ReviewQueuePolicy, TextNormalizer, languages
├── Data/         PhraseStore, BackupCodec, backup wire models
├── Services/     TTS, Speech, Translation, AIAnalysis, Keychain
└── Features/     Add, Library, Review, Statistics, Settings
```

The Home screen (`ContentView`) combines Add's capture state with Library's full phrase list state; Library is no longer a separate screen or bottom tab. `LibraryState` owns search, filtering, paging, playback, editing, deletion, and batch management on Home, while `AddState` owns draft input, speech recognition, translation, manual AI assistance, and the save pipeline.

`PhraseStore` is the single entry point for SwiftData operations and critical transactions—no extra DAO, Repository, or UseCase layers. Platform services wrap only Apple APIs, FluidAudio, permissions, cancellation, and errors, holding no learning business rules. Introduce a protocol for a service only when needed to swap implementations or isolate tests; never build a Service Locator or generic DI container upfront.

`AIAnalysisService` handles only user-triggered text correction, translation, and phonetic enrichment via direct `URLSession` calls to the OpenRouter-compatible endpoint, reading the API key exclusively from Keychain. It is never a prerequisite for saving, and its failure must never prevent saving raw user input. v1 STT uses Apple Speech only (no Groq/Whisper backend).

Screen state, permission prompts, TTS routing, `AVSpeechSynthesizer`, Supertonic synthesis coordination, and audio playback run on the main actor. `PhraseStore` uses a dedicated `ModelActor` owning `ModelContext` to execute queries and transactions serially; screens pass only value-type inputs and business IDs, never passing SwiftData models across actors. Backup reading, strict decoding, and encoding run off the UI actor before entering `PhraseStore`, which then executes the restore transaction. No extra queues, locks, or custom concurrency frameworks are introduced.

### 3.1 TTS Routing & Playback

`PhraseEchoApp` creates a single shared `AppPreferences` and `TextToSpeechService`. Add, Library, Review, and Settings preview all speak through this shared service without instantiating a second engine. Feature screens pass only text and the active `SupportedLanguage`, keeping engine routing at the service boundary:

| Learning Language | Primary Playback Path | Fallback Path |
| --- | --- | --- |
| `en-US`, `es-ES`, `fr-FR`, `de-DE`, `ja-JP`, `ko-KR` | Supertonic 3 (`en/es/fr/de/ja/ko` base codes) | Active language Apple exact locale, then same-language base locale |
| `zh-CN` | Apple `AVSpeechSynthesizer` | Same-language base locale; fail explicitly if still unavailable |

`SupertonicTTSService` runs Core ML models via pinned FluidAudio `0.15.6`. Models and voice assets download on demand to `Application Support/PhraseEcho/Supertonic3`, excluded from iCloud backup; once downloaded, new phrases synthesize fully offline. The current version does not bundle models in the app or provide a download-progress/model-management UI. If the model is not ready, or download, synthesis, WAV conversion, or playback start fails, that request falls back to Apple TTS.

The service maintains a single `Supertonic3Manager` using `.cpuAndNeuralEngine` and FluidAudio's default Vector Estimator. Male and female voices map to built-in `M1` and `F1` styles, loaded and cached lazily for the service lifetime. Output is converted to `44.1 kHz` mono WAV and played via `AVAudioPlayer`. PhraseEcho never mutates user text or inserts punctuation itself, though it accepts Supertonic's internal preprocessing that appends terminal punctuation when missing.

On app launch, if the active learning language uses Supertonic, all required model files for the current FluidAudio variant are present, and the selected `M1`/`F1` voice JSON is cached locally, the service reuses the single manager preparation task, loads the cached voice, and runs one short warm-up inference before discarding samples. This cached-only warm-up never downloads files, never generates WAV, never enters the playback queue, and never activates an audio session; if model or voice files are missing, it silently skips. If the user triggers playback before warm-up completes, playback awaits the same task rather than re-initializing or running concurrent inference. Model completeness is determined solely by `SupertonicTTSService` using FluidAudio's required-files API rather than duplicating file checks.

The global speaking voice is stored in `AppPreferences` (`UserDefaults`), defaulting to male if missing or invalid. Each playback request snapshots the active voice at creation time so changing settings never mutates in-flight or queued requests. `TextToSpeechService` uses a generation token to discard stale synthesis outputs and retains only the single latest replacement request; stopping cancels synthesis, clears pending requests, stops Apple and WAV playback, and releases the Supertonic playback audio session. Upon completion, the previous audio session is restored so subsequent recording is unaffected.

### 3.2 Speech Preparation & Recording Lifecycle

When Home appears or returns to the foreground, silent speech preparation runs for the active learning language if permissions are already granted. Initial data-load completion does not re-trigger it, in-progress preparation tasks are not cancelled and restarted by duplicate calls, and an already-ready state remains stable during background checks. This entry point only checks existing permissions and never pops system authorization dialogs on launch. On iOS 26, `SpeechRecognitionService` maintains a single-flight resource preparation task per language: after verifying or installing the `AssetInventory` model, it creates a temporary `SpeechAnalyzer`, runs `prepareToAnalyze` once with `.lingering` to retain compatible model caches, then awaits `cancelAndFinishNow` and releases the temporary Analyzer. Preparation stores only the language and optimal analysis format, never holding an Analyzer waiting for the next recording. Preparation never activates `AVAudioSession`, never installs a microphone tap, and never starts `AVAudioEngine`.

Protected learning-language metadata is queried on demand only when installing a model with insufficient reserved slots that requires evicting another language's model—never scanning the whole database on launch or on every recording. Query failures must never evict models; after querying, cancellation state and reserved slots are re-checked. Queries still execute via `PhraseStore` without long-lived protection caches.

`AddState.recognitionReadiness` maps only real service preparation results to `notPrepared`/`preparing`/`ready`/`failed`, separate from `speechPhase` (`idle`/`starting`/`recording`). The bottom model-preparation banner is driven solely by actual install or download wait state for the active language; checking already-installed models and routine warm-ups never show the banner, and switching languages clears stale status from the previous language. Pressing the mic retains local startup feedback. Recording enters `recording` only after the first microphone audio frame arrives. Each press-and-hold recording creates a fresh Analyzer; normal stop, cancellation, or failure holds and awaits a cleanup task, and the next press must wait until the previous Analyzer finishes completely before starting. Rapid re-presses prioritize the second press and cancel trailing results from the prior session so two Analyzers never overlap. On iOS 26, segment `isFinal` updates live text only; `sessionFinal` commits only after the entire Analyzer completes.

Routine recordings neither consume readiness nor re-warm after finishing. When authorized and the model is already installed, pressing before startup preparation finishes seamlessly enters recording once preparation completes (as long as the user keeps holding); only first-time permission prompts or actual model downloads require pressing again. iOS 18–25 is not blocked by the readiness guard and continues using `SFSpeechRecognizer`.

The `SFSpeechRecognizer` path caches language recognizer resources but creates a fresh `AVAudioEngine` for each capture, installing the tap before `prepare`/`start` instead of reusing a stopped input graph after audio-session deactivation. Releasing still stops capture and deactivates the recording session rather than keeping the microphone alive in the background.

On iOS 26 for languages falling back to `SFSpeechRecognizer`, check their shared dictation model first via `DictationTranscriber` and `AssetInventory` within the same preparation task, reusing model-preparation banners, language-slot protection, and cancellation rules. Already-installed models show no download banner; languages without local models retain the network path without hanging indefinitely. Older OS versions such as iOS 18 never invoke these APIs; only explicit network errors surface network-failure hints—generic recognition error `203` must not be treated as downloading or network failure.

Download state within a preparation task cannot be cleared by a later press joining the same task: any press that experienced a download requires pressing again once ready, whereas routine preparation of installed assets may continue the active press. If waiting on an existing system download exceeds ~20 seconds, end the wait and clearly inform the user that preparation is still in progress rather than marking it ready or network-failed; the user may press again to re-check, and the system download itself is not claimed to be cancelled.

Pressing the mic first stops and invalidates any active TTS request before activating the recording audio session; new TTS playback is disallowed during `starting`/`recording`. When the current app process has not yet received its first audio frame, or recognition assets genuinely need re-preparation, display a compact orange capsule with a spinner and "Starting" label above the mic button (no ripple or full-screen dimming during preparation); switch to the existing green recording feedback upon receiving the first audio frame. Subsequent routine recordings omit the preparation capsule.

## 4. Data Models & Relationships

iOS starts directly from the current final logical schema: `Entry`, `Category`, `ReviewLog`—never migrating or emulating Android historical database versions. Each model stores the cross-platform business ID as a unique positive `Int64` rather than substituting SwiftData internal identifiers for wire IDs.

- All timestamps and durations are persisted as epoch milliseconds (`Int64`), never persisted `Date`.
- Every `Entry` must reference a `Category`; `Category(id=1)` is the sole default category.
- Every `ReviewLog` must reference an `Entry` and inherits its learning language via that `Entry`.
- Nullable `Entry.directCapturedAt` records only direct user capture; nullable `ReviewLog.scheduledDueAt` records only pre-grade scheduled due time on formal grades. SwiftData performs lightweight migration with optional properties without startup scans or derived state.
- Deleting an `Entry` produces the equivalent of cascading deletion of its `ReviewLog` rows.
- SwiftData has no built-in "reassign to default category on delete" rule; category deletion must go through `PhraseStore`'s dedicated transaction to reassign entries before deleting the category—never rely on relationship `nullify`.
- `tags` stays `"[]"` and `ttsAudioPath` exists solely for compatibility; v1 does not revive legacy features.

Indexes, paging batches, and SwiftData's underlying SQLite schema are iOS internal details. Add indexes only when device data proves them necessary; do not copy Android v15's index list.

## 5. Mandatory Atomic Operations

`PhraseStore` must provide explicit transaction boundaries for at least these four outcomes:

1. `submitReview`: Fix `now` once, update all `Entry` algorithm fields, insert the formal `ReviewLog` with `scheduledDueAt`, and persist active-training completion; any failure aborts the entire transaction.
2. `deleteCategory`: Reassign all entries in that category to `Category(id=1)` and delete the category; any failure rolls back completely.
3. `deleteEntry`: Delete the `Entry` and its `ReviewLog` rows; failures must never leave partial deletions.
4. `restoreBackup`: After user confirmation and full validation, replace all three business entity sets atomically; any failure preserves the pre-restore database.

Transaction methods never accept transient screen state as truth. After critical writes succeed, screens refresh from persisted results rather than using success animations to mask unsaved data.

## 6. Full JSON v1/v2

Backup DTOs are separate from SwiftData models and follow the cross-platform contract strictly. Import strictly supports frozen `v1` and current `v2`; default export is fixed to `v2`, mapping the two missing `v5` fields in `v1` imports to `null`. Because synthesized `Codable` does not reject unknown keys by default, the iOS decoder must validate the exact key set at every object level before or during decoding. Every field defined by the declared version must be present, using explicit JSON `null` for nullable fields.

Export fetches all three entity sets in a single consistent read transaction, sorts each by business `id` ascending, and generates a fresh `manifest`. Restore validates the `64 MiB` limit, UTF-8 encoding, exact field sets, types, IDs, foreign keys, default category, and finite numbers before requesting user confirmation. Transaction inserts preserve wire IDs; newly generated IDs after restore must be non-conflicting positive integers.

Full Restore is a dedicated snapshot-restoration path. It maps DTOs directly to models without running Add/Edit normalizers, type re-inference, weight calculation, default recomputation, current-time overwrites, `nextReviewAt` initialization, or algorithm adjustments. Historical out-of-range values that pass structural and safety validation must be restored faithfully.

Cross-platform acceptance compares the business snapshots of `Category`, `Entry`, and `ReviewLog`, not raw JSON text. Re-exported manifests use the current iOS app version and export timestamp with counts matching the exported arrays.

### iCloud Drive Automatic Backup

`ICloudBackupService` saves the exact cross-platform `v2` JSON produced by `PhraseStore.exportBackup`—adding no wire fields, preserving Android restore compatibility, excluding CSV, and not enabling CloudKit database sync. Files live in `Documents/AutomaticBackups` inside the app's iCloud Drive container `iCloud.com.thirsting0006.phraseecho`.

After 3 continuous minutes in the foreground, it checks at most once per process launch; on entering background, it requests brief system execution time to attempt a check. No background scheduled tasks are registered. Automatic saving triggers only when more than `24 hours` have elapsed since the last successful iCloud file write (no time restriction if never succeeded) AND the content has changed. "Back Up Now" bypasses both checks and updates the interval timestamp on success.

Change detection computes SHA-256 over the full snapshot normalized solely by excluding `manifest.createdAt` and `manifest.appVersion`; normalized bytes are used only for local comparison, while the saved file contains raw export bytes. The fingerprint and last-success timestamp are stored only in local `UserDefaults`, never in JSON or SwiftData. All learning languages, categories, entries, and review logs participate in change comparison; preferences and API keys do not.

Container access, fingerprinting, coordinated writes, and pruning run in a low-priority task while database snapshots use the existing serial actor. Success is recorded only after passing validation and atomic write, after which older auto-generated files are pruned to keep the latest `7` (manual files are never pruned). Pruning failures retain the new backup and surface a warning. Empty databases continue following the existing protocol and never emit unrestorable files. The Settings "iCloud Backup" collapsible section displays auto-backup status, "Back Up Now", and the latest `7` files; tapping a file reads it directly into the existing Full Restore confirmation flow. "File Exchange" below remains for manual JSON/CSV file selection. Unavailability, validation failures, write failures, or cancellation never advance the success record, allow future retries, and never block learning. "Success" means written to the local iCloud Drive container (system upload may still be pending), and the UI states this distinction clearly.

Code signing must include the iCloud Drive container and CloudDocuments entitlements; real upload and Files app visibility must be verified on a signed physical device logged into iCloud—simulator tests do not substitute for this evidence.

## 7. Five Feature Boundaries

- **Add**: Voice-first entry with a prominent microphone button beneath compact category selection—press to start, release to finish, slide up to cancel, with live transcription flowing into an editable phrase field. Manual text entry is always available. Recognition uses only the selected learning language's base locale via Apple Speech without auto-detection or language switching; iOS 26 downloads and runs on-device models for supported languages, while iOS 18–25 uses on-device or Apple network recognition per OS capability. Recognition failures preserve pre-recording text and show clear feedback. Add also handles optional translation, manual AI enhancement, duplicate handling, saving, and post-save playback; AI, recognition, or playback failures never roll back a completed save.
- **Library**: Unified full phrase list on Home, searching and filtering by active learning language with on-demand loading, plus playback, edit, delete, and batch management; filter counts, select-all, invert-selection, and batch operations cover the entire matching set. Never replicate Android's Paging state machine or parameters. Keep the list area blank until the initial query completes; show the empty-library hint only when the query finishes with zero rows, and show error feedback on query failure.
- **Review**: Locks the session's learning language and optional category, builds queues via `ReviewQueuePolicy`, grades via `ReviewEngine`, and persists via `submitReview`.
- **Statistics**: Reads only the active learning language and Statistics' independent category filter using persisted `isMastered`, `nextReviewAt`, and local calendar-day semantics. `PhraseStore` fetches `Sendable` raw rows via `propertiesToFetch` inside its serial `ModelActor`, and `StatisticsCalculator` produces a `StatisticsSnapshot` in a single ordered scan matching the [Cross-Platform Behavior Contract](cross-platform-behavior-contract.md). SwiftUI + Swift Charts handle presentation only—never copying Compose chart code or legacy activation/purity models. Radio's latest exposure is a separate device-local entity excluded from JSON backups.
- **Settings**: Persists learning language, native/translation language, global speaking voice, and screen filter preferences; API keys are stored exclusively in Keychain; hosts CSV and full JSON import/export entry points. The Language section orders controls as "Learning Language → Speaking Voice → Native Language"; Speaking Voice uses an inline `M1` Male / `F1` Female menu and lightweight preview button without a separate screen. Preview reuses the shared TTS pipeline without saving records; Supertonic preview is disabled for Chinese or unselected learning languages. Restore preview, confirmation, success, warnings, and failures must be clearly distinguished.

Screens may use idiomatic iOS navigation, gestures, permissions, and feedback. Features must not access another feature's screen state directly; shared rules live only in the minimal existing Domain, Data, or Services layers.

## 8. Development Order & Acceptance

The overall roadmap is fixed, with each stage delivering an independently runnable, verifiable, committable milestone:

1. **Pure Swift Domain**: Implement `SupportedLanguage`, `TextNormalizer`, `ReviewEngine`, and `ReviewQueuePolicy` with XCTest cases matching Android's fixed inputs (no SwiftData).
2. **Data Layer Go/No-Go**: Implement the three SwiftData models, `PhraseStore`, strict JSON v1/v2, platform-neutral synthetic fixtures, and full transaction + rollback tests for `submitReview`, `deleteCategory`, `deleteEntry`, and `restoreBackup`. Business IDs are generated per entity inside the single serial `ModelActor` write boundary (`max positive ID + 1`, starting at `1` for empty tables, preserving sparse IDs without gap-filling, failing explicitly on overflow). Android focused restore tests must read actual iOS exports.
3. **Add → Save → TTS**: Complete the first persistent capture-to-playback loop (initially Apple TTS, extended at the same service boundary to 6-language Supertonic + Chinese Apple routing).
4. **Review**: Complete queue, blind listening, replay, reveal, grading, and the full UI → `ReviewEngine` → `submitReview` loop.
4.5. **Add Voice Input**: Integrate Apple Speech on top of the Add loop with speech/mic permissions, base-locale restriction, iOS 26 on-device models, iOS 18–25 fallback, live editable transcription, explicit errors, and stop/cancel cleanup.
5. **Library & Category**: Complete search, filtering, edit, delete, categories, and full-match batch operations, verifying large datasets do not hold all entries resident in screen state.
6. **Settings & File Exchange**: Complete preferences, Keychain, CSV, and full JSON import/export UI and feedback.
7. **Remaining Platform Capabilities**: Integrate and verify Apple Translation and manual OpenRouter AI sequentially.
8. **Statistics & Final Acceptance**: Complete statistics and Swift Charts, physical iOS 18 device capability acceptance, and full `Android → iOS → Android` cross-platform regression.

Cross-platform fixtures live in platform-neutral root directories (`test-fixtures/backup-v1/`, `test-fixtures/backup-v2/`) containing only small sanitized synthetic datasets—never personal backups. Pure iOS edits do not run full Android builds; changes touching EchoFlow fixtures, JSON schemas, or contract outcomes run focused Android tests, reserving full cross-platform regression for final milestones.

Minimum acceptance criteria:

- Fixed inputs from Android `ReviewEngineTest` yield identical interval, EF, Level, streak, and cooling outcomes in XCTest.
- Fixed Queue Policy samples (4-layer queue, 20-item batch, category filtering, 8-hour sweep) match across both platforms.
- `Android JSON → iOS restore → iOS JSON → Android restore` preserves identical `Category`, `Entry`, and `ReviewLog` business snapshots (excluding refreshed `manifest`), covering nullable fields, sparse IDs, historical out-of-range values, and complete review logs.
- Fault-injection tests prove rollback for grading, category deletion, entry deletion, and full restore.
- Large Library datasets do not retain all entries in screen state; full filter counts and select-all are unaffected by the loaded window.
- Language isolation and speech-recognition failure semantics verified per language; TTS verified for Supertonic base-language mapping, Chinese Apple routing, `M1`/`F1`, Apple same-language fallback, stop, and rapid phrase switching. Translation and Speech must be verified on a physical device rather than build/simulator alone.

Supertonic 3 has been verified on a connected iPhone 12 mini (iOS 26) across initial download, offline synthesis, punctuated and unpunctuated Spanish, continuous playback, stop, rapid switching, recording handoff, and `M1`/`F1` voices across 6 languages. Unpunctuated phrases may run together and long sentences may pause between internal chunks—accepted model limitations not masked by injecting punctuation or altering Apple speech rate.

Cached-only cold start re-verified on the same iPhone 12 mini (2026-08-27): first Supertonic playback is near-instant; the first recording hardware startup per process may take ~3 seconds with the orange "Starting" capsule + spinner appearing immediately (no ripple or full-screen dimming), and subsequent recordings after the first frame are near-instant without the capsule. In a ~16-second Activity Monitor sample, physical memory remained ~40 MiB, idle CPU near 0%, and thermal state Nominal (confirming healthy startup/idle baseline, not substituting for long-session stress testing).

If SwiftData ever proves unable to support transactions, strict restore, or large Library performance cleanly, confirm the limit with a focused prototype before switching to a more direct native local persistence layer—never compromise cross-platform outcomes, data safety, or replicate Android architecture to keep SwiftData.

## 9. Apple Platform References

- [ModelContext & transaction](https://developer.apple.com/documentation/swiftdata/modelcontext)
- [SwiftData relationship delete rules](https://developer.apple.com/documentation/swiftdata/schema/relationship/deleterule-swift.enum)
- [Translation API & iOS 18 physical device requirement](https://developer.apple.com/documentation/translation/translating-text-within-your-app)
- [SFSpeechRecognizer on-device recognition](https://developer.apple.com/documentation/speech/sfspeechrecognizer/supportsondevicerecognition)
- [SpeechAnalyzer](https://developer.apple.com/documentation/speech/speechanalyzer)
- [SpeechTranscriber](https://developer.apple.com/documentation/speech/speechtranscriber)
- [AssetInventory](https://developer.apple.com/documentation/speech/assetinventory)
- [FluidAudio](https://github.com/FluidInference/FluidAudio)
- [Supertonic](https://github.com/supertone-inc/supertonic)
- [Supertonic 3 Core ML models](https://huggingface.co/FluidInference/supertonic-3-coreml)
