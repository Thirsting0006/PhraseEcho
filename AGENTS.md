# PhraseEcho Project Guide

PhraseEcho is an offline-first language learning application centered on native audio capture, phrase management, and spaced listening review. This repository maintains the Android implementation, the iOS implementation, and the shared cross-platform behavioral contracts. Ongoing work focuses on targeted, usage-driven refinements rather than restarting completed work due to legacy plans, historical phases, or model upgrades.

## Scope & On-Demand Reading

- Explicit requests regarding copy, spacing, color, or localized interaction directly define the task scope; inspect only the affected locations and necessary call sites instead of reading the full architecture, historical reports, or creating new plans by default.
- Existing boundaries across Kotlin, Compose, ViewModel, Repository, and Room continue to apply; business logic, persistence, and review rules must not enter Composables. Reuse existing `Flow`/`StateFlow`, language management, and write-synchronization mechanisms.
- When modifying any of the behaviors below, read the relevant section of the corresponding authoritative document. Actual configuration and code verify current state, while approved contracts define required behavior. If a conflict is found, investigate the root cause first rather than letting implementation silently override product rules.

| Task | Authoritative Entry Point |
| --- | --- |
| Android architecture, module responsibilities, state, and data flow | [Android Architecture](docs/android-architecture.md) |
| Room fields, indexes, migrations, categories, and persistence | [Android Database Design](docs/android-database-design.md), cross-checked with `app/src/main/java/com/example/phraseecho/data/local/AppDatabase.kt` and `app/schemas/` |
| Grading, opportunity queue, cooldown, review logs, or active-training completion | [EchoFlow v5.4 Protocol](docs/echoflow-v5.4-protocol.md) |
| Languages, speech, CSV, JSON backup, and cross-platform business outcomes | [Cross-Platform Behavior Contract](docs/cross-platform-behavior-contract.md) |
| iOS implementation boundaries and cross-platform comparison | [iOS Architecture & Implementation Design](docs/ios-architecture.md) |
| Dark mode visual tokens, surfaces, and contrast rules | [Dark Mode Visual Specification](docs/dark-mode-visual-spec.md) |

## Learning Data & Review Guarantees

- **Learning language is a strict data isolation boundary.** Capture, deduplication, queries, review, statistics, and CSV exchange must honor the active valid learning language. Full JSON backups cover all languages per the contract; never conflate the two export scopes.
- **UI language, learning language, and translation target are independent.** Unknown non-empty learning language codes must never silently fall back to English or Chinese; operations requiring a valid selection must provide clear, actionable feedback.
- **Translation requests are keyed by source text, learning language, and translation target.** Stale results must never be applied after any of the three changes. Changing the translation target does not re-translate already saved content, and offline translation failures must never automatically invoke paid AI APIs.
- **TTS/STT use the active learning language.** Android TTS allows fallback only from an exact locale to the same-language base locale—never cross-language fallback. Playback failures must never downgrade an already saved record into a save failure.
- **Grading must atomically update `Entry`, formal `ReviewLog`, and active-training completion.** The `lastGrade` used in scoring comes from `Entry`, and `isRevealed` does not participate in the scoring algorithm. Formal log queries required for active-training completion follow EchoFlow v5.4 rules.
- **Queues, statistics, and filters use persisted `Level` and `isMastered`** rather than recomputing an alternate state on the fly. Duplicate capture is distinct from formal grading and must not fabricate formal opportunities or overwrite training-completion facts.
- **Library search, filtering, counts, select-all, and batch operations must use the same database query predicate**, never operating only on the currently loaded paging window.
- **Default category `Category(id=1)` cannot be deleted.** Deleting a non-default category atomically migrates its entries to the default category; deleting an entry synchronously handles its logs without losing unrelated learning data.
- **Schema changes use forward Room migrations**, preserving applied migrations and existing user data without destructive fallback. Versions, fields, and dependencies are governed by build configuration, exported schemas, and active contracts rather than duplicated here.

## Import, Backup & Credentials

- **CSV and full JSON formats, fields, compatibility versions, and validation rules** follow the Cross-Platform Behavior Contract. Full backups default to exporting `v2` and support restoring both `v1` and `v2`; never drop `v2` fields or downgrade exports because of legacy `v1` entry points.
- **Full JSON export** takes a single-transaction snapshot, validates it strictly, enforces the 64 MiB limit, and only then triggers file creation. Failed exports must never report success and must make a best effort to clean up the failed target URI.
- **Full JSON restore** performs size-bounded reading, strict validation, and previews backup version, timestamp, and entity counts. Only after the user explicitly confirms replacing all learning data does it perform a single-transaction full replacement (rolling back completely on failure). Never silently recompute or alter business fields in the backup.
- After a successful database restore, reset relevant category preferences; if preference persistence fails, report restore succeeded with a warning rather than misreporting a database failure.
- **User API keys** are stored exclusively in `EncryptedSharedPreferences` and read at runtime via `UserPreferencesRepository`. Legacy DataStore keys are deleted only after successful encrypted write; if migration fails, keep the migration source intact without using it as runtime credentials.
- **Missing keys or secure-storage failures** must produce explicit user-visible feedback; never fall back to `local.properties`, `BuildConfig`, or bundled keys. Never commit or expose credentials.
- **No automatic cloud upload, telemetry, or unauthorized data use.** User-initiated AI/network features process only their authorized input scope; core offline workflows must never depend on the network. Export scopes must be clearly communicated to the user.
- **Recoverable invalid user input and missing context** must surface as understandable failures rather than crashing via blanket `require`/`check` calls; internal invariants and strict backup validation remain enforced.

## Routine Verification

Select checks proportional to the change rather than treating the list below as mandatory for every edit:

| Change Type | Minimum Applicable Check |
| --- | --- |
| Documentation | Content accuracy, link paths, and `git diff --check`; do not build the app |
| Copy, styling, or localized UI | Compile or preview check covering affected resources/code; check relevant user path if interactive |
| Kotlin compilation | `./gradlew :app:compileDebugKotlin` |
| Focused JVM tests | `./gradlew :app:testDebugUnitTest --tests '<ActualTestClassName>'` |
| Package or resource integration | `./gradlew :app:assembleDebug` |
| Room migrations, lifecycle, speech, or device permissions | Corresponding focused tests plus emulator/device verification where needed; JVM tests do not substitute for device evidence |

- Changes to algorithms, grading, queues, learning-language isolation, credentials, migrations, and restore require contract and failure-path verification. Preserve the 100% coverage requirement for `ReviewEngine`; do not equate passing tests with measured coverage, and do not add coverage tooling for unrelated minor edits.
- Tests follow the existing organization and dependencies under `app/src/test/java/com/example/phraseecho/` and `app/src/androidTest/java/com/example/phraseecho/`. Follow configured formatting tools without introducing unconfigured tools.
- Reuse valid recent verification results; re-run only after relevant code, configuration, or environment changes. State the actual verification scope honestly—never report compilation, device connection, or APK generation as full acceptance, signing, or release success.

## Full Acceptance & Release

When the user requests full acceptance or prepares a formal release, run in this exact order:

```sh
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

Release builds retain R8 and resource shrinking verification and may be unsigned; formal releases still require version increments, signing verification, and full regression testing. Routine small fixes do not automatically trigger version bumps, releases, or full acceptance runs.

Device acceptance checks language restoration, repeated playback, configuration recreation, background resume, language switching, unavailable speech feedback, and visible failure on missing API keys, recording device model, build type, and results. Agents perform safe verifications directly rather than offloading routine checks to the user.

SQLite inspection applies only to explicitly specified databases and must never write to, repair, or delete user databases. First inspect the source file and WAL/SHM locks; run integrity queries only on a consistent copy outside the repository using `sqlite3 -readonly` and `PRAGMA query_only = ON`, and never copy an actively written main database file as a complete backup.

## Maintenance Rules

This file is the sole authoritative project instruction body; `CLAUDE.md` is a compatibility entry point only. Update the corresponding authoritative documents for long-term rule changes. Do not create phase plans, one-off reports, or duplicate rules for routine small changes, and do not store release status, test counts, historical phases, or full algorithm code samples in this entry document.
