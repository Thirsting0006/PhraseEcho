# PhraseEcho Android Application Architecture

**Scope**: PhraseEcho Android implementation. For iOS implementation details, see [iOS Architecture & Implementation Design](ios-architecture.md); for shared cross-platform outcomes, see [Cross-Platform Behavior Contract](cross-platform-behavior-contract.md); for review scoring and queue scheduling, see [EchoFlow v5.4 Protocol](echoflow-v5.4-protocol.md); for Room schema and migrations, see [Android Database Design](android-database-design.md).  
**Database Version**: Room `AppDatabase` v18  
**Tech Stack**: Kotlin 2.0.21, Jetpack Compose (Material 3), Navigation Compose, Hilt, Room (SQLite + Paging 3), DataStore Preferences, `EncryptedSharedPreferences`, Kotlin Coroutines / `Flow` / `StateFlow`, Android `TextToSpeech` & Speech, ML Kit Translation, OkHttp 4.x (OpenRouter / Groq Whisper).

---

## 1. Overview & Design Principles

PhraseEcho is an **offline-first** language learning application centered on voice-first capture, category-organized phrase management, and EchoFlow v5.4 spaced listening review.

Core principles:

1. **Offline First**: Local phrase storage, playback, offline ML Kit translation, and review work without network access. Optional AI/Groq features are strictly user-triggered.
2. **Learning-Language Isolation**: `LanguageManager` holds the single source of truth for the active learning language; all queries, capture, deduplication, review, statistics, and CSV exchange are partitioned by `Entry.targetLanguageCode`.
3. **Unidirectional Data Flow**: `UI (Compose) → ViewModel → UseCase / Repository → DAO → Room`, with reactive updates flowing back via `Flow` / `StateFlow` and `PagingData`.
4. **Strict Layer Boundaries**: Business logic, persistence, and review rules never live in Composables.
5. **Atomic Writes & Concurrency Safety**: Field-level atomic updates for edits (`updateEditableFields`), Room transactions for grading / retraining / category deletion / backup restore, `Mutex` write serialization in repositories, and save-debounce flags in ViewModels.
6. **Fail-Closed Security**: API keys are stored exclusively in `EncryptedSharedPreferences`; missing keys or secure-storage errors produce explicit user feedback with no bundled or `BuildConfig` fallback.

---

## 2. Layered Architecture & Modules

```text
┌───────────────────────────────────────────────────────────┐
│ UI Layer (Jetpack Compose)                                │
│ Screens + Reusable Components                             │
└───────────────────────────┬───────────────────────────────┘
                            │ StateFlow / Events / PagingData
┌───────────────────────────▼───────────────────────────────┐
│ ViewModel Layer (@HiltViewModel)                          │
│ AddEntryViewModel, LibraryViewModel, ReviewViewModel,     │
│ StatisticsViewModel, SettingsViewModel, RadioViewModel    │
└───────────────────────────┬───────────────────────────────┘
                            │ UseCases / Repository Calls
┌───────────────────────────▼───────────────────────────────┐
│ Domain & Orchestration Layer                              │
│ ReviewEngine, ReviewQueuePolicy, TextNormalizer,          │
│ LanguageManager, TtsManager, Thresholds, UseCases         │
└───────────────────────────┬───────────────────────────────┘
                            │ Repository Pattern
┌───────────────────────────▼───────────────────────────────┐
│ Repository Layer                                          │
│ EntryRepository, CategoryRepository, StatisticsRepository,│
│ UserPreferencesRepository, BackupDataManager, CsvManager  │
└───────────────────────────┬───────────────────────────────┘
                            │ DAO / DataStore / EncryptedPrefs
┌───────────────────────────▼───────────────────────────────┐
│ Data Layer                                                │
│ AppDatabase v18 (Room), DataStore, SecurePreferences      │
└───────────────────────────────────────────────────────────┘
```

*(Note: The `domain` package currently hosts both pure Kotlin domain logic—such as `ReviewEngine`, `ReviewQueuePolicy`, and `TextNormalizer`—and Android-aware managers/orchestrators such as `TtsManager` and UseCases.)*

### Feature Modules

| Module | Responsibility | Key Classes |
| --- | --- | --- |
| **Home (Unified Add + Library)** | Full paged phrase library, search/filtering, multi-select batch actions, inline capture composer, voice input | `HomeScreen`, `HomeTopBar`, `HomeComposer`, `LibraryListContent`, `MainBottomBar`, `LibrarySelectionBottomBar`, `LibraryViewModel`, `AddEntryViewModel` |
| **Review** | Blind listening review session, 4-layer opportunity queue, grading, category lock | `ReviewScreen`, `ReviewTopBar`, `ReviewScreenSections`, `ReviewViewModel`, `ReviewEngine` |
| **Radio** | Continuous listening playback across `"All"` or `"Completed Only"` scope, exposure tracking, manual retraining | `RadioViewModel`, Radio UI components |
| **Statistics** | Single-transaction snapshot of library summary, daily activity, 30-day trend, new phrases, sustained practice, Radio exposure | `StatisticsScreen`, `StatisticsViewModel`, `StatisticsRepository` |
| **Category** | Category CRUD, default-category protection, atomic entry reassignment | `CategoryManagementScreen`, `CategoryRepository` |
| **Settings** | Learning language, translation target, API keys, CSV & full JSON v1/v2 backup/restore | `SettingsScreen`, `SettingsViewModel`, `BackupDataManager`, `CsvDataManager` |

---

## 3. Core Components

### 3.1 `LanguageManager`

- `@Singleton` backed by `UserPreferencesRepository` and an application-level `CoroutineScope(SupervisorJob() + Dispatchers.Default)`.
- Exposes `currentLanguage: StateFlow<SupportedLanguage>` via `SharingStarted.Eagerly` so ViewModels read the active language synchronously without DataStore latency.
- UI language follows the Android system locale independently; translation target (`followSystem` or `manual`) is independent of both UI language and learning language.

### 3.2 `TtsManager`

- Pure Android system `TextToSpeech` (no cloud TTS or disk audio cache).
- Guards initialization and shutdown with atomic flags (`AtomicBoolean`).
- Enforces strict language isolation: tries the canonical exact locale first, falls back only to the same-language base locale, and fails explicitly if unavailable—never falling back cross-language.
- Playback failures surface clearly and never downgrade an already saved entry into a save failure.

### 3.3 `ReviewEngine` & Queue Scheduling

- `ReviewEngine` is a pure Kotlin domain engine implementing [EchoFlow v5.4 Protocol](echoflow-v5.4-protocol.md) (`nextEf`, `nextInterval`, `newLevel`, `newStreak`, `newMaxLevelReached`).
- Active-training completion (`isMastered`) is evaluated outside `ReviewEngine` inside the formal review Room transaction using consecutive formal `Good` runs (`scheduledDueAt != null`, `≥3` grades spanning `≥7d`).
- Queue assembly uses bounded Room queries across the four layers (`Protected Fresh`, `Active Fuzzy`, `Ordinary Learning`, `Recovery`), default batch `20`, probe `21` for `hasMore`, and 8-hour forward `Sweep` (excluding legacy Cooling) only when due core items `< 20`.

### 3.4 `TextNormalizer`

Unifies `EntryType` (`WORD` vs. `SENTENCE`) classification across new capture, duplicate updates, and CSV import:

- Contains space, punctuation (`.,!?;:。！？；：、，¡¿`), or `length > 20` → `EntryType.SENTENCE`; otherwise `EntryType.WORD`.

### 3.5 `AddEntry` UseCases & Thresholds

`AddEntryViewModel` delegates discrete operations to testable UseCases:

1. `SaveEntryUseCase`
2. `AnalyzeEntryUseCase`
3. `TranslateTextUseCase`
4. `StartWhisperRecordingUseCase`
5. `StopWhisperRecordingUseCase`
6. `CancelWhisperRecordingUseCase`
7. `PrepareWhisperPreviewUseCase`

Shared timing and audio thresholds live in `domain/constants/Thresholds.kt` (`INITIAL_REVIEW_INTERVAL_MS = 4h`, `RELEARNING_THRESHOLD_MS = 12h`, `COOLING_INTERVAL_MS = 30d`, `MIN_VALID_RECORDING_BYTES = 1_000L`) to prevent cross-layer constant drift.

---

## 4. UI & Navigation Architecture

### 4.1 Navigation Graph

```text
home
├── review
│   └── statistics
└── settings
```

- `home` is the sole root destination (no global bottom navigation bar). Search, filtering, capture composer, category management, and multi-select batch actions are internal UI states/sheets within `HomeScreen`.
- `review`, `statistics`, and `settings` use standard Navigation Compose back stack (`launchSingleTop = true` where appropriate, `popBackStack()` to return).

### 4.2 `HomeScreen` (Unified Home)

- Composes `LibraryViewModel` (paged list, search, filter, selection, batch actions) and `AddEntryViewModel` (draft, translation, category, save, voice recording) in a single `Scaffold`.
- `LibraryListContent` is a single normal-order `LazyColumn` backed by Room `PagingSource` / `LazyPagingItems`. Saving relies on Room invalidating `PagingSource` automatically—no second in-memory recent-entry cache.
- `HomeTopBar` floats over the list with a left search/filter pill and right settings button (`60dp` translucent fade, no opaque full-width `TopAppBar`).
- `HomeComposer` sits docked at the bottom with a thin borderless-shadow style; translation input expands automatically once translation is generated.
- Default bottom actions show keyboard, microphone (system speech or Groq Whisper press-and-hold), and review/scroll-to-top; multi-select replaces them with `LibrarySelectionBottomBar`.
- A single root `BackHandler` dismisses states in priority order: IME → multi-select → search → filter → draft.
- Search uses `300ms` debounce; edit dialogs anchor only `selectedEntryId` and observe the entry directly from Room by ID; select-all / invert-selection / batch operations execute against the full database query predicate, never just the loaded paging window.
- Voice input: when Groq is disabled or unavailable (missing key/network), tapping the mic launches Android system speech recognition after checking Activity availability; when Groq is enabled with a valid key and network, press-and-hold records immediately with a local dual-stroke ripple (no full-screen scrim), release transcribes, and slide-up cancels.

### 4.3 `ReviewScreen`

- Split into `ReviewScreen.kt` (state collection, navigation lock, flash animation), `ReviewTopBar.kt` (top bar and `48dp` fixed-height category dropdown), and `ReviewScreenSections.kt` (`FinishedState`, `ReviewCard`, `ContextToggle`).
- Locks the active learning language on entry to prevent mid-session language switching.
- Displays factual scheduling feedback (`Later · ≥3d`, `Soon · ≤3d`, `Again · Today`) and next-review receipt after each grade. Level badges are hidden on the Review screen as of EchoFlow v5.4.

### 4.4 `StatisticsScreen`

- Driven by `StatisticsRepository` building a single `StatisticsSnapshot` inside one Room transaction with a fixed `now`, active learning language, and independent `statisticsCategoryId` filter (does not affect Review or Radio category).
- ViewModel exposes `Loading` / `Content` / `Empty` / `Error`; category changes cancel in-flight loads, and foreground resume refreshes.
- Conforms strictly to Section 5.1 of [Cross-Platform Behavior Contract](cross-platform-behavior-contract.md).

---

## 5. Repository, Concurrency & Security

### 5.1 Write Synchronization & Atomic Updates

- **Repository `saveMutex`**: Serializes write operations (`saveOrUpdateEntry`, `updateEditableFields`, etc.) on `Dispatchers.IO`.
- **ViewModel `_isSaving` flag**: Debounces duplicate user taps.
- **Scalpel Edit Path (`updateEditableFields`)**: Updates only user-editable fields (`text`, `translation`, `phonetic`, `categoryId`, `notes`, `updatedAt`) without touching review algorithm fields.
- **Room Transactions**: Grading (`submitReview`), manual retraining, non-default category deletion (atomic reassignment to `Category(id=1)` then delete), entry deletion (cascading logs and exposures), and full JSON restore each execute inside a single Room transaction.
- **Deduplication**: Two-step language-isolated lookup—SQL keyword pre-filter (`findCandidatesByTextKeyword`) followed by in-memory normalized exact matching (`findDuplicateCandidate`).

### 5.2 Dependency Injection (Hilt)

- `SingletonComponent` modules provide `AppDatabase` (with all forward migrations `MIGRATION_8_9` through `MIGRATION_17_18` and `DEFAULT_CATEGORY_CALLBACK`), DAOs (`EntryDao`, `ReviewLogDao`, `CategoryDao`, `RadioExposureDao`), repositories, `LanguageManager`, `TtsManager`, and `OkHttpClient` (`30s` connect/read/write timeouts).
- ViewModels use `@HiltViewModel` and `viewModelScope` (never `GlobalScope`).

### 5.3 Secure Storage & Credentials

- User API keys (OpenRouter LLM, Groq Whisper) are persisted exclusively in `EncryptedSharedPreferences` (`AES256_SIV` keys, `AES256_GCM` values) via `SecurePreferencesManager` and read through `UserPreferencesRepository`.
- Legacy DataStore keys are removed only after verified encrypted write; migration failure preserves the source without using it at runtime.
- `SecurePreferencesManager` fails closed; `UserPreferencesRepository` catches storage exceptions, logs them, and exposes `isSecureStorageAvailable` so the UI surfaces clear degradation feedback instead of crashing.
- No bundled keys, `local.properties` secrets, or `BuildConfig` key fallbacks.

### 5.4 Import, Export & Full Backup

- **CSV (`CsvDataManager`)**: Scoped to the active learning language; 24-column RFC 4180 UTF-8 format; re-derives `EntryType` via `TextNormalizer`, freezes `tags = "[]"`, and sets `directCapturedAt = null` on newly inserted rows.
- **Full JSON Backup (`BackupDataManager`)**: Independent of CSV; covers all languages (`categories`, `entries`, `reviewLogs`). Export takes a single-transaction ID-ascending snapshot, validates strictly, enforces the `64 MiB` limit, and then opens SAF `CreateDocument` (cleaning up failed URIs on error). Restore performs size-bounded reading, strict validation, and preview; only after explicit user confirmation does it replace all three tables in a single Room transaction using `ABORT` batch inserts, then resets Add category to `Category(id=1)`, clears Review/Statistics category filters, and resets Statistics period to 7 days in a single DataStore edit (reporting a warning rather than DB failure if preference persistence fails).

---

## 6. Key File Paths

- **Data Layer**: `data/local/AppDatabase.kt`, `data/local/entity/Entry.kt`, `data/local/dao/EntryDao.kt`, `data/repository/EntryRepository.kt`, `data/repository/StatisticsRepository.kt`, `data/repository/UserPreferencesRepository.kt`
- **Domain Layer**: `domain/logic/ReviewEngine.kt`, `domain/logic/ReviewQueuePolicy.kt`, `domain/manager/LanguageManager.kt`, `domain/manager/TtsManager.kt`, `domain/TextNormalizer.kt`, `domain/constants/Thresholds.kt`, `domain/usecase/BackupDataManager.kt`, `domain/usecase/CsvDataManager.kt`, `domain/usecase/SaveEntryUseCase.kt`
- **ViewModel Layer**: `ui/viewmodel/AddEntryViewModel.kt`, `ui/viewmodel/LibraryViewModel.kt`, `ui/viewmodel/ReviewViewModel.kt`, `ui/viewmodel/StatisticsViewModel.kt`, `ui/viewmodel/SettingsViewModel.kt`
- **UI Layer**: `ui/screens/HomeScreen.kt`, `ui/components/HomeTopBar.kt`, `ui/components/HomeComposer.kt`, `ui/components/LibraryListContent.kt`, `ui/components/MainBottomBar.kt`, `ui/components/LibrarySelectionBottomBar.kt`, `ui/screens/ReviewScreen.kt`, `ui/screens/ReviewTopBar.kt`, `ui/screens/ReviewScreenSections.kt`, `ui/screens/StatisticsScreen.kt`, `ui/screens/SettingsScreen.kt`
