# PhraseEcho Android Database Design

**Database Name**: `vocab_database`  
**Current Version**: `18` (`AppDatabase.kt`, exported schemas in `app/schemas/`)  
**Scope**: Android Room persistence schema, indexes, foreign keys, forward migrations, compatibility fields, and backup constraints. Cross-platform business outcomes are governed by [Cross-Platform Behavior Contract](cross-platform-behavior-contract.md); EchoFlow scheduling rules are governed by [EchoFlow v5.4 Protocol](echoflow-v5.4-protocol.md).

---

## 1. Overview & Topology

- **Tables (4)**: `entries` (26 columns), `categories` (5 columns), `review_logs` (9 columns), `radio_exposures` (2 columns) — `42` columns total.
- **Indexes (16)**: `entries` (12), `review_logs` (3), `categories` (0), `radio_exposures` (1).
- **Foreign Keys (3)**:
  - `entries.categoryId → categories.id` (`ON DELETE SET DEFAULT`)
  - `review_logs.entryId → entries.id` (`ON DELETE CASCADE`)
  - `radio_exposures.entryId → entries.id` (`ON DELETE CASCADE`)
- **Design Principles**: Wide-table `entries` schema to minimize joins on hot review/library paths; relational `categories` with protected default `Category(id=1)`; strict learning-language partitioning via `targetLanguageCode`; forward-only Room migrations with zero destructive fallback.

```text
categories (id)
    ▲
    │ FK: ON DELETE SET DEFAULT
entries (id, categoryId)
    ├──▶ review_logs (entryId)      FK: ON DELETE CASCADE
    └──▶ radio_exposures (entryId)  FK: ON DELETE CASCADE (device-local; excluded from full backup)
```

---

## 2. Table Schemas

### 2.1 `entries` (26 Columns)

Primary key: `id` (`INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL`).

| Column | SQLite Type | Nullable | Default | Constraints / Notes |
| --- | --- | --- | --- | --- |
| `id` | `INTEGER` | No | Auto | Primary key |
| `type` | `TEXT` | No | — | `WORD` or `SENTENCE` (auto-derived via `TextNormalizer`) |
| `text` | `TEXT` | No | — | Phrase text (deduplication key with `targetLanguageCode`) |
| `translation` | `TEXT` | No | — | Translation text |
| `notes` | `TEXT` | Yes | `NULL` | Optional user notes |
| `userAudioPath` | `TEXT` | Yes | `NULL` | Reserved; excluded from JSON backup |
| `ttsAudioPath` | `TEXT` | Yes | `NULL` | Deprecated; kept `NULL` for schema/CSV compatibility |
| `categoryId` | `INTEGER` | No | `1` | FK → `categories.id` (`ON DELETE SET DEFAULT`) |
| `tags` | `TEXT` | No | `"[]"` | Frozen to `"[]"` for schema/CSV compatibility |
| `weight` | `INTEGER` | No | `50` | Phrase weight (`1–100`) |
| `level` | `INTEGER` | No | `1` | Persisted review level (`1–5`) |
| `streak` | `INTEGER` | No | `0` | Consecutive formal `Good` streak (`≥0`) |
| `isMastered` | `INTEGER` | No | `0` | `0`/`1`; active-training completion flag |
| `nextReviewAt` | `INTEGER` | No | `0` | Earliest next-eligible Unix epoch ms |
| `lastReviewedAt` | `INTEGER` | No | `0` | Last formal review Unix epoch ms (untouched by duplicate capture) |
| `totalReviews` | `INTEGER` | No | `0` | Cumulative review + duplicate exposure count |
| `correctReviews` | `INTEGER` | No | `0` | Cumulative `Good` count |
| `createdAt` | `INTEGER` | No | — | Creation Unix epoch ms |
| `updatedAt` | `INTEGER` | No | — | Last update Unix epoch ms |
| `phonetic` | `TEXT` | Yes | `NULL` | Optional phonetic transcription |
| `targetLanguageCode` | `TEXT` | No | `'en-US'` | Canonical BCP-47 learning-language partition key |
| `easinessFactor` | `REAL` | No | `2.5` | Legacy EF (`1.3–3.0`); persisted unchanged as of EchoFlow v5.2 |
| `currentInterval` | `INTEGER` | No | `0` | Current review interval in milliseconds |
| `maxLevelReached` | `INTEGER` | No | `1` | Highest level reached (`1–5`) |
| `lastGrade` | `INTEGER` | Yes | `NULL` | Last formal grade (`1=Forgot`, `2=Fuzzy`, `3=Good`) |
| `directCapturedAt` | `INTEGER` | Yes | `NULL` | Direct user capture Unix epoch ms (`NULL` for CSV, v1 restore, legacy rows) |

### 2.2 `categories` (5 Columns)

Primary key: `id` (`INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL`).

| Column | SQLite Type | Nullable | Default | Notes |
| --- | --- | --- | --- | --- |
| `id` | `INTEGER` | No | Auto | Primary key |
| `name` | `TEXT` | No | — | Category display name |
| `isDefault` | `INTEGER` | No | `0` | `1` exclusively for `Category(id=1)` |
| `sortOrder` | `INTEGER` | No | `0` | User sort order |
| `createdAt` | `INTEGER` | No | — | Creation Unix epoch ms |

- **Default Category Invariant**: `Category(id=1, name='General', isDefault=1, sortOrder=0)` is created synchronously on fresh installs via `AppDatabase.DEFAULT_CATEGORY_CALLBACK` (`INSERT OR IGNORE`). It cannot be deleted.
- Renaming uses `UPDATE` (never `REPLACE`, which would trigger foreign-key actions).
- Deleting a non-default category explicitly reassigns all its `entries` to `categoryId = 1` and deletes the category inside a single Room transaction, with `ON DELETE SET DEFAULT` serving as the database-level safety net.

### 2.3 `review_logs` (9 Columns)

Primary key: `id` (`INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL`). Foreign key: `entryId → entries.id` (`ON DELETE CASCADE`).

| Column | SQLite Type | Nullable | Default | Notes |
| --- | --- | --- | --- | --- |
| `id` | `INTEGER` | No | Auto | Primary key |
| `entryId` | `INTEGER` | No | — | FK → `entries.id` (`ON DELETE CASCADE`) |
| `grade` | `INTEGER` | No | — | `1=Forgot`, `2=Fuzzy`, `3=Good` |
| `levelBefore` | `INTEGER` | No | — | Level before grading |
| `levelAfter` | `INTEGER` | No | — | Level after grading |
| `reviewedAt` | `INTEGER` | No | — | Submission Unix epoch ms |
| `replayCount` | `INTEGER` | No | `0` | Audio replay count |
| `isRevealed` | `INTEGER` | No | `0` | `0`/`1`; neutral to scoring algorithm |
| `scheduledDueAt` | `INTEGER` | Yes | `NULL` | Pre-grade `Entry.nextReviewAt` for formal reviews; `NULL` for duplicate captures and legacy/v1 logs |

### 2.4 `radio_exposures` (2 Columns, Device-Local)

Primary key & foreign key: `entryId → entries.id` (`ON DELETE CASCADE`).

| Column | SQLite Type | Nullable | Notes |
| --- | --- | --- | --- |
| `entryId` | `INTEGER` | No | Primary key; at most 1 row per current `Entry` |
| `lastHeardAt` | `INTEGER` | No | Unix epoch ms when first Radio playback pass actually started |

- Replays overwrite via `INSERT OR REPLACE`; automatic second passes do not write.
- Does not touch `Entry.updatedAt` and is excluded from full JSON backups. Cascading delete ensures restored entries never inherit stale exposure rows.

---

## 3. Index Strategy (16 Indexes)

### `entries` (12 Indexes)

| Index Name | Columns | Purpose |
| --- | --- | --- |
| `idx_text_lang` | `(text, targetLanguageCode)` | Language-scoped deduplication |
| `idx_category` | `(categoryId)` | Category filtering |
| `idx_next_review` | `(nextReviewAt)` | Due review queue lookups |
| `idx_created` | `(createdAt)` | Chronological ordering |
| `idx_type` | `(type)` | Word/sentence filtering |
| `idx_language` | `(targetLanguageCode)` | Learning-language isolation |
| `idx_entries_lang_time` | `(targetLanguageCode, createdAt)` | Language-scoped timeline queries |
| `idx_lastgrade` | `(lastGrade)` | Active Fuzzy / Forgot queue predicates |
| `idx_current_interval` | `(currentInterval)` | Interval/cooling predicates |
| `idx_nextreview_mastered` | `(nextReviewAt, isMastered)` | Core due & 8h sweep queries |
| `idx_entries_library_lang_updated` | `(targetLanguageCode, updatedAt DESC, id DESC)` | Stable Library Paging ordering by language |
| `idx_entries_library_lang_category_updated` | `(targetLanguageCode, categoryId, updatedAt DESC, id DESC)` | Stable Library Paging ordering by language + category |

### `review_logs` (3 Indexes)

| Index Name | Columns | Purpose |
| --- | --- | --- |
| `idx_entry` | `(entryId)` | Per-entry formal log lookups & completion run checks |
| `idx_reviewed` | `(reviewedAt)` | Time-window statistics queries |
| `idx_reviewlogs_entry_time` | `(entryId, reviewedAt)` | Ordered per-entry log scans |

### `radio_exposures` (1 Index)

| Index Name | Columns | Purpose |
| --- | --- | --- |
| `idx_radio_exposures_last_heard` | `(lastHeardAt)` | Today / 7-day / 30-day Radio exposure windows |

---

## 4. Forward Migration History (v8 → v18)

All migrations are forward-only (`AppDatabase.kt`) with no destructive fallback:

| Migration | Summary |
| --- | --- |
| `MIGRATION_8_9` | Migrated `review_logs.isCorrect` (Boolean) → `grade` (`0 → 1`, `1 → 3`). |
| `MIGRATION_9_10` | Created `categories`, added `categoryId` + SRS fields (`easinessFactor`, `currentInterval`, `maxLevelReached`), mapped legacy `sceneId → categoryId`, added `replayCount` & `isRevealed` to `review_logs`. |
| `MIGRATION_10_11` | Fixed `maxLevelReached` defaults (`0 → level`), changed `entries.categoryId` FK from `CASCADE` to `SET DEFAULT`, added `idx_language` and `idx_entries_lang_time`. |
| `MIGRATION_11_12` | Added nullable `entries.lastGrade`, backfilled from latest `review_logs`, added `idx_lastgrade`, `idx_current_interval`, and `idx_nextreview_mastered`. |
| `MIGRATION_12_13` | Added composite index `idx_reviewlogs_entry_time(entryId, reviewedAt)`. |
| `MIGRATION_13_14` | Data-preserving rebuild of `entries` and `review_logs` to enforce `categoryId → categories.id (ON DELETE SET DEFAULT)` and `Category(id=1, isDefault=1)`, preserving `sqlite_sequence` and verifying row counts, zero orphans, and `PRAGMA foreign_key_check` inside the Room transaction. |
| `MIGRATION_14_15` | Added `idx_entries_library_lang_updated` and `idx_entries_library_lang_category_updated` without altering rows or columns. |
| `MIGRATION_15_16` | In-place backfill of `entries.isMastered` using historical v4.4 mastery criteria without schema changes. |
| `MIGRATION_16_17` | Added nullable `entries.directCapturedAt` and `review_logs.scheduledDueAt`; existing rows stay `NULL` with no backfill or recomputation. |
| `MIGRATION_17_18` | Created device-local `radio_exposures(entryId, lastHeardAt)` with `ON DELETE CASCADE` and `idx_radio_exposures_last_heard`; learning tables untouched. |

---

## 5. Compatibility Fields & Data Integrity

### Deprecated / Frozen Columns

- **`ttsAudioPath`**: Retained as nullable `NULL` to avoid destructive column-drop migrations and preserve 20–24 column CSV import compatibility.
- **`tags`**: Frozen to `"[]"` (replaced by `notes`); retained for schema and CSV compatibility.

### Transaction Boundaries

- **Formal Review & Manual Retraining**: Atomically updates `entries` and inserts `review_logs` inside `withTransaction`.
- **Edit Entry**: Uses scalpel query `EntryDao.updateEditableFields(...)` serialized under `saveMutex`, touching only user-editable columns and `updatedAt`.
- **Delete Category**: Atomically reassigns entries to `categoryId = 1` then deletes the non-default category.
- **Full JSON Restore (v1/v2)**: Not a database migration and does not alter `AppDatabase` version. Deletes in FK-safe order (`review_logs → entries → categories`), batch-inserts with `OnConflictStrategy.ABORT` in reverse order (`categories → entries → review_logs`), preserves original positive IDs and foreign keys, verifies table counts inside the transaction, and rolls back completely on any error. Cascading delete automatically clears device-local `radio_exposures`. Enforces the unique default category `Category(id=1, isDefault=1)` while preserving historical category names.
