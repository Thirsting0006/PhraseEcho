# PhraseEcho Algorithm Protocol: EchoFlow v5.4

**Status**: Current Protocol; v5.4 and earlier revisions implemented across Android and iOS in lockstep  
**Protocol Date**: 2026-08-31  
**Current Revision**: v5.4 (2026-10-28) — removes new 30-day Cooling triggers, sets consecutive second `Forgot` to `3d`, removes Level badge from Review screen; v5.3 (2026-10-26) — manual retraining for completed entries (fixed `Forgot`, returns in `1d`, bypasses Cooling) and Radio "Completed Only" scope; v5.2 (2026-10-24) — fixed `×3` Good multiplier, removes EF from calculations, bounds `Fuzzy`/`Forgot` failure intervals to `1–3d`, removes fast-recovery floor; v5.1 (2026-10-22) — extends completion span to `7d` and adds short-term retraining on Cooling return. See Sections 16.3–16.6 for revision summaries; the body reflects the latest revision.  
**Platforms**: Android, iOS

---

## Core Statement

> **EchoFlow v5.0+ selects the next highest-value listening opportunity,**
>
> **rather than chasing historical debt on every phrase.**

PhraseEcho aims to improve overall listening comprehension, not permanently maintain every captured recording:

- Newly captured phrases should receive their first blind-listening opportunities promptly;
- On-time `Fuzzy` phrases are high-value learning opportunities;
- Phrases proven understood by recent behavior should exit active training;
- Severely overdue or ancient content does not earn infinite priority merely from being overdue;
- Under genuine overload, older recovery content is allowed to sink naturally.

> **Phrases are training fuel, not permanent assets that must be maintained forever.**

---

## Table of Contents

1. Protocol Authority & Version Boundaries
2. v5.0 Goals, Non-Goals & Inheritance
3. Core Terminology & Grading Semantics
4. ReviewEngine Grading Rules
5. Formal Review & Duplicate Capture
6. Four-Layer Opportunity Queue
7. Active-Training Completion
8. Database & Backup Contract
9. Atomic Execution Flows
10. UI & Statistics Semantics
11. Parameter Table
12. Failure & Boundary Rules
13. Verification Protocol
14. Release & Compatibility Requirements
15. Engineering Decisions (ADRs)
16. Glossary & Revision History

---

## 1. Protocol Authority & Version Boundaries

### 1.1 Authority

This protocol is the sole authoritative algorithm specification for EchoFlow on Android and iOS:

- Rules explicitly inherited from v4.4 remain active;
- Completion (`isMastered`), queue, logging, and backup behaviors replaced by v5.0+ follow this protocol;
- Implementation plans describe how to build the protocol and never redefine product behavior.

### 1.2 Single Release Unit

v5-A (queue, formal log field, direct-capture field, backup v2) and v5-B (active-training completion semantics) are internal implementation phases only and must ship together. Never release an A-only build that pairs the new queue with the legacy lifetime `isMastered` formula.

### 1.3 Out of Scope (Deferred to Future v5-C)

Deferred pending post-v5.0 log evidence:

- Marginal value of continuing training beyond the 8th, 10th, or 12th formal review;
- Demotion rules for consecutive on-time `Forgot` beyond v5.4;
- Final removal of legacy Cooling detection once all pre-v5.4 Cooling entries have returned;
- Multi-voice verification thresholds;
- Whether re-capturing an existing phrase should start a new `Fresh` window.

Do not opportunistically add these behaviors during implementation.

---

## 2. v5.0 Goals, Non-Goals & Inheritance

### 2.1 User Outcomes

EchoFlow v5.0+ must simultaneously deliver:

1. **Timely delivery**: `Fresh` and on-time `Active Fuzzy` items are no longer blocked indefinitely by stale fragile items;
2. **Timely graduation**: Recent consecutive formal `Good` grades complete active training for that phrase without paying off lifetime accuracy debt.

EchoFlow v5.0+ is a discrete heuristic scheduler oriented toward listening generalization and opportunity value. The four-layer queue is an interpretable opportunity hierarchy rather than a unified utility score or optimality proof; capacity freed by completing active training flows to new phrases, contexts, and voices, without claiming that `Good` on one recording proves transfer to unseen speakers.

### 2.2 Non-Goals

EchoFlow v5.0+ does not guarantee:

- Every old item will eventually resurface;
- Clearing all due counts to zero;
- Permanent memorization of every card;
- Automatic transfer from one recording to unfamiliar sentences, contexts, or speakers;
- That `3` grades, `24h`, or `48h` are universal laws of human memory;
- That CSV-imported entries possess a fresh real-world encounter window;
- Clockwork review when the user does not open the app.

### 2.3 Inherited from v4.4

- Three `Grade` values and their listening semantics;
- Level mapping (starting v5.4, Cooling triggers and Level freezing are removed; only legacy Cooling return handling remains, see Section 4.4);
- Initial due time of `~4 hours` for new entries;
- Default batch size of `20` and 8-hour forward `Sweep`;
- Learning-language isolation, optional category lock, and grading atomicity;
- Neutrality of `isRevealed` in scoring calculations;
- Duplicate capture recorded as a valid `Good` exposure.

*(Note: EF, `Forgot`/`Fuzzy`/`Good` interval formulas, and fast-recovery floors from v4.4 were replaced in v5.2; see Sections 4.2–4.7.)*

### 2.4 Replaced in v5.0+

| v4.4 | v5.0+ |
|---|---|
| Global `Fragile`-first, `Stable`-second | Four-layer opportunity queue (`Protected Fresh`, `Active Fuzzy`, `Ordinary Learning`, `Recovery`) |
| `nextReviewAt ASC` in all buckets | First three layers `ASC`; `Recovery` `DESC` |
| Lifetime `70%` accuracy + Level/EF for `isMastered` | Consecutive formal `Good` run for active-training completion |
| `ReviewLog` without scheduled time | Nullable `scheduledDueAt` added |
| `Entry` without direct-capture timestamp | Nullable `directCapturedAt` added |
| Full backup `v1` | Full backup `v2` (with strict `v1` import compatibility) |

---

## 3. Core Terminology & Grading Semantics

### 3.1 Grade

| Value | Code | Listening Meaning |
|---|---|---|
| `1` | `FORGOT` | Did not understand |
| `2` | `FUZZY` | Partially understood—caught structure, stress, or partial meaning |
| `3` | `GOOD` | Achieved usable comprehension in blind listening |

`Fuzzy` is a high-value learning zone. `Forgot` is informational state, not punitive reset.

User grading guidance (v5.1, for UI hints and help copy; does not alter algorithm inputs):

| Grade | Criterion | Button Hint |
|---|---|---|
| `GOOD` | Understood the whole phrase quickly within 1–2 listens | Understood in 1–2 listens |
| `FUZZY` | Needed multiple listens, slow recall, or only got the gist | Multiple listens / slow |
| `FORGOT` | Still did not understand after replays, or needed to read text | Still unclear |

When unsure, choose `Fuzzy`; `Fuzzy` never triggers cooling and simply brings the phrase back sooner for practice (v5.4).

### 3.2 Time Fields

All timestamps and intervals use signed 64-bit Unix epoch milliseconds.

| Field | Meaning |
|---|---|
| `reviewedAt` | Actual submission timestamp of this formal grade |
| `scheduledDueAt` | Pre-grade `Entry.nextReviewAt` |
| `directCapturedAt` | Timestamp when the `Entry` was directly created by the user |
| `lastReviewedAt` | Timestamp of the most recent formal grade; untouched by duplicate capture |
| `nextReviewAt` | Earliest timestamp when the entry becomes queue-eligible again (not a delivery guarantee) |

### 3.3 Scope & Due

Fix a single `now` when building a queue:

```text
Scope = targetLanguageCode == activeLockedLanguage
        AND (noLockedCategory OR categoryId == lockedCategory)
        AND isMastered == false

Due = Scope AND nextReviewAt <= now
```

Language, category, and completed-entry exclusions must precede all opportunity classification.

### 3.4 Product Meaning of `isMastered` in v5.0+

`isMastered = true` means:

> This phrase has completed active training; further repetition of the same audio yields diminishing marginal returns.

It does not claim permanent mastery or guarantee the learner will never forget it. The column name is retained for database and backup compatibility; UI copy should express "Completed" rather than permanent mastery.

---

## 4. ReviewEngine Grading Rules

### 4.1 Responsibility Boundary

`ReviewEngine` computes only:

- `nextEf`
- `nextInterval`
- `newLevel`
- `newStreak`
- `newMaxLevelReached`

Starting in v5.4, `isCoolingState` is no longer emitted.  
Starting in v5.2, `nextEf = currentEf`; EF is retained solely for database and backup compatibility.  
`ReviewEngine` does not determine v5.0 `isMastered`; active-training completion is evaluated by the dedicated completion policy (Section 7) inside the formal log transaction.

### 4.2 EF (v5.2)

```text
nextEf = currentEf
```

EF no longer participates in interval calculations and no longer changes on grade or `TrendBonus`; the field remains persisted, exported, and restored for `v1`/`v2` backup and legacy compatibility.

*(v5.0/v5.1 `BaseDelta`, `TrendBonus`, and clamping were removed because real backups showed 87.5%–100% of items with ≥6 reviews saturated at `EF = 3.0`, losing discriminative power, and consecutive `Fuzzy` could even grow EF faster than `Good`.)*

### 4.3 Unified Interval Entry Point

Constants:

```text
hour = 60 × 60 × 1000
day  = 24 × hour
COOLING_INTERVAL = 30d                // used only to recognize legacy Cooling entries
GOOD_MULTIPLIER = 3
FAILURE_MIN_INTERVAL = 24h
FAILURE_MAX_INTERVAL = 3d
entryLevel = entry.level > 0 ? entry.level : mapIntervalToLevel(currentInterval)
```

Evaluation order:

1. `currentInterval == 0` (first formal grade on a new phrase): return `4h` for any `Grade`;
2. Legacy Cooling entry return (Section 4.4): non-`Good` returns `24h`; `Good` returns `24h × 3`;
3. `Forgot` / `Fuzzy` (Sections 4.5, 4.6);
4. `Good`: `currentInterval × 3`.

First formal grade on a new phrase does not use failure intervals: newly captured context is still fresh, backup data showed re-listening within 20h after an initial `Fuzzy` outperformed 20–48h, and the `4h` rhythm keeps the first three opportunities inside the `48h` `Fresh` protection window.

### 4.4 Cooling (No Longer Created as of v5.4)

v5.4 removes Cooling triggers: no grade sends an entry into 30-day Cooling or freezes `Level`.

Rationale (from 2026-10-27 backup analysis):

- After v5.2 reduced failure intervals to `1–3d` (`Level 2–3`), the old condition (`totalReviews >= 12` and `level <= 3`) no longer indicated "long practice without progress"—13 entries entered Cooling within 3 days, 10 of which had reached `Level 4–5` and 8 triggered by `Fuzzy`;
- Waiting 25+ days after consecutive `Forgot` yielded a `71%–93%` next-`Forgot` rate vs. `48%–52%` under continued short-interval practice (where ~half reached `Fuzzy` or `Good`), showing no benefit from a 30-day rest;
- Queue capacity impact of stuck items is instead controlled by the `3d` consecutive-`Forgot` interval (Section 4.5) and `Stale` demotion (Section 6.3).

Legacy Cooling entries (created in v5.3 or earlier, matching `currentInterval >= 30d AND level <= 3`) keep their scheduled due time. When they return and are graded, v5.1 return rules apply:

```text
isCoolingReturn = currentInterval >= 30d AND entryLevel <= 3

grade != GOOD → nextInterval = 24h
grade == GOOD → nextInterval = 24h × 3
newLevel = mapIntervalToLevel(nextInterval)
```

Subsequent reviews follow normal rules and never re-enter Cooling. `30d` is the earliest re-eligibility timestamp, not a guaranteed delivery date.

### 4.5 Forgot (v5.2, Revised v5.4)

```text
lastGrade == FORGOT → nextInterval = 3d    // consecutive second Forgot
otherwise           → nextInterval = 24h
```

No per-Level branching, no preserving prior interval, and no `3d`/`7d` floors. Consecutive `Forgot` stretches to `3d` because backup data showed re-listening 1–3 days after `Forgot` achieved higher `Good` rates than within 24h while cutting stuck-item frequency to ~one-third. Uses existing persisted `lastGrade` without new state.

### 4.6 Fuzzy (v5.2)

```text
nextInterval = clamp(currentInterval, 24h, 3d)
```

Keeps the current interval clamped to `[24h, 3d]`; no longer multiplies by `1.2`. Backup evidence showed re-listening a few hours after failure did not help, while waiting beyond ~3 days degraded outcomes noticeably.

### 4.7 Good (v5.2)

```text
nextInterval = currentInterval × 3
```

- No longer uses EF, no extra `×1.2` after 10 reviews;
- Fast-recovery floors removed: post-failure recovery is governed by recent consecutive `Good` grades (e.g., `1d` after `Forgot` → `3d` → `9d`, where 3 `Good` grades span `12d` and satisfy Section 7 completion);
- Multiplication saturates at signed 64-bit `Long.MAX_VALUE` and must never overflow to negative.

### 4.8 Level, Streak & `maxLevelReached`

```text
Level 1: interval < 12h
Level 2: 12h <= interval < 3d
Level 3: 3d <= interval < 7d
Level 4: 7d <= interval < 21d
Level 5: interval >= 21d
```

```text
newStreak = grade == GOOD ? currentStreak + 1 : 0
newLevel = mapIntervalToLevel(nextInterval)
newMaxLevelReached = grade == GOOD
                     ? max(maxLevelReached, newLevel)
                     : maxLevelReached
```

---

## 5. Formal Review & Duplicate Capture

### 5.1 Formal Review

A formal review occurs when the user submits a `Grade` after blind listening in the Review player. Starting in v5.3, user-initiated manual retraining of a completed entry (Section 5.5) also writes a formal log without invoking `ReviewEngine`.

```text
scheduledDueAt != null
scheduledDueAt = pre-grade Entry.nextReviewAt
reviewedAt = single fixed now for this transaction
```

Fix `now` exactly once per submission to compute actual interval, post-grade `nextReviewAt`, and `ReviewLog`. Entries pulled early via `Sweep` still store their original future `scheduledDueAt`, so lateness may be negative.

### 5.2 Duplicate Capture

When the user saves text that already exists in the active learning language:

- Insert a `ReviewLog` with `grade = GOOD` and `scheduledDueAt = null`;
- Increment `totalReviews += 1` and `correctReviews += 1`;
- Do **not** modify `nextReviewAt`;
- Do **not** update `directCapturedAt`;
- Do **not** update `lastGrade`, `streak`, `lastReviewedAt`, `level`, `currentInterval`, or `maxLevelReached`;
- Do **not** consume a `Fresh` formal opportunity or end/restart `Fresh`;
- Do **not** count toward active-training completion or break a formal `Good` run;
- Do **not** alter `isMastered`.

Duplicate capture never pulls forward formal blind listening or bypasses `Fresh`, `Active Fuzzy`, or Cooling schedules. `totalReviews` and `correctReviews` remain cumulative valid-exposure counters and do not participate in v5.0+ opportunity classification. Completed entries remain excluded from `Scope`; the sole way to re-enter active training is manual retraining (Section 5.5).

### 5.3 Editing Entry Text

Editing an `Entry`'s text preserves `id`, `ReviewLog`, `easinessFactor`, `currentInterval`, `level`, `directCapturedAt`, exposure counts, and `isMastered`. It never creates a new `Entry`, resets history, or restarts `Fresh`.

### 5.4 Historical Unknown Logs

```text
scheduledDueAt != null → v5.0+ formal review
scheduledDueAt == null → duplicate capture or unknown legacy origin; not formal evidence
```

Pre-upgrade logs and logs restored from `v1` backups have `scheduledDueAt = null`. Never guess or backfill their origin.

### 5.5 Manual Retraining (v5.3)

When a user hears or sees a completed entry in Radio or Library and realizes "the sound is familiar, but I can't recall the meaning," they may explicitly trigger **Retrain** for **that single entry**. It records a real user-reported failure as a formal `Forgot`—never automatic re-testing or bulk re-verification.

Preconditions:

- Must be explicitly triggered by the user for a single `Entry`; never batch, automatic, time-based, or statistics-driven;
- The `Entry` must exist, belong to the active resolved learning language, and currently have `isMastered = true`;
- If preconditions fail (deleted, no longer completed, or wrong language), write nothing and show clear feedback; duplicate taps must never write a second log.

Transaction writes (using a single fixed `now`):

```text
ReviewLog:
  grade          = FORGOT
  levelBefore    = pre-retrain Entry.level
  levelAfter     = mapIntervalToLevel(24h) = 2
  reviewedAt     = now
  scheduledDueAt = pre-retrain Entry.nextReviewAt   // non-null -> formal log
  replayCount    = 0
  isRevealed     = false

Entry:
  isMastered      = false
  currentInterval = 24h
  nextReviewAt    = safeAdd(now, 24h)
  level           = 2
  streak          = 0
  lastGrade       = FORGOT
  lastReviewedAt  = now
  totalReviews   += 1
  correctReviews, easinessFactor, maxLevelReached, directCapturedAt unchanged
```

Rules:

- Values are deterministic and **bypass `ReviewEngine`** (never enters Cooling; subsequent formal grades follow Section 4, where a consecutive `Forgot` yields `3d`);
- This formal `Forgot` breaks any prior `Good` run so a single subsequent `Good` cannot immediately re-complete;
- Subsequent re-completion follows Section 7 normally (typical all-`Good` path: `1d → 3d → 9d`, spanning `~12d` at the 3rd `Good`, satisfying the `7d` span);
- Does not restart `Fresh` or alter `directCapturedAt`;
- Queue placement uses no special layer: once due at `24h`, it sits in `Ordinary Learning` (`lastGrade = FORGOT`, `24h`), demoting to `Recovery` if unreviewed past `staleDeadline` (`due + 24h`);
- Phrase text, category, translation, and all other historical logs remain unchanged;
- Once committed, it is a formal fact with no log-deleting undo; the UI provides a ~5-second pre-commit undo window (Section 10.4) that writes nothing if cancelled.

---

## 6. Four-Layer Opportunity Queue

### 6.1 `FreshIdentity`

```text
FreshIdentity = Scope
                AND directCapturedAt != null
                AND now < directCapturedAt + 48h
```

`48h` is an identity ceiling, not a quota. Formal `Good` does not prematurely end `Fresh`; duplicate capture does not restart or extend `Fresh`.

### 6.2 `ProtectedFresh`

```text
ProtectedFresh = Due
                 AND FreshIdentity
                 AND formalReviewLogCount < 3
```

Only formal grades consume these 3 protected opportunities. After completing the 3rd formal review, regardless of grade sequence, the entry simply leaves top-layer protection and continues learning or completes naturally.

### 6.3 Cooling, `ActiveFuzzy` & `StaleNonGood`

No new Cooling entries are created as of v5.4; the predicate below exists solely for pre-v5.4 legacy Cooling entries until all have returned:

```text
CoolingEntry = currentInterval >= COOLING_INTERVAL
               AND level <= 3

CoolingDue = Due AND CoolingEntry
```

`COOLING_INTERVAL = 30d`. Classification must first route `CoolingDue` unconditionally to `Recovery` before evaluating other layers, and `Sweep` must exclude `CoolingEntry`. Both are derived predicates, not persisted flags.

For non-Cooling `Fuzzy`/`Forgot` entries, compute the stale boundary directly from the persisted `nextReviewAt`:

```text
usageGrace = max(currentInterval, SHORT_INTERVAL_USAGE_GRACE)
staleDeadline = safeAdd(nextReviewAt, usageGrace)

SHORT_INTERVAL_USAGE_GRACE = 24h
```

Formal grading updates `nextReviewAt` while duplicate capture leaves it untouched, so `nextReviewAt` is the single source of truth even if legacy records have `lastReviewedAt + currentInterval != nextReviewAt`.

```text
ActiveFuzzy = Due
              AND NOT ProtectedFresh
              AND NOT CoolingEntry
              AND lastGrade == FUZZY
              AND lastReviewedAt > 0
              AND currentInterval > 0
              AND now <= staleDeadline
```

```text
StaleNonGood = Due
               AND NOT CoolingEntry
               AND lastGrade IN (FORGOT, FUZZY)
               AND lastReviewedAt > 0
               AND currentInterval > 0
               AND now > staleDeadline
```

`now == staleDeadline` is still `Active`; strictly greater is `Stale`. A `4h` interval has a boundary ~28h after the last formal review; a `3d` interval has a boundary ~6d after. `SHORT_INTERVAL_USAGE_GRACE` (`24h`) is completely independent of `COMPLETION_MIN_SPAN` (`7d`). All timestamp arithmetic uses overflow-safe signed 64-bit milliseconds so clock rollback never misclassifies entries as `Stale`.

### 6.4 `UnstartedNonFresh` & `OrdinaryLearning`

```text
UnstartedNonFresh = Due
                    AND directCapturedAt == null
                    AND lastReviewedAt == 0
```

Because `lastReviewedAt` updates only on formal review, duplicate capture does not change "never formally started".

Excluding the first two layers, Layer 3 (`OrdinaryLearning`) is defined as:

```text
OrdinaryLearning = Due
                   AND NOT CoolingEntry
                   AND NOT ProtectedFresh
                   AND NOT ActiveFuzzy
                   AND (
                       FreshIdentity
                       OR (
                           NOT StaleNonGood
                           AND NOT UnstartedNonFresh
                           AND (
                               currentInterval < 3d
                               OR lastGrade == FORGOT
                           )
                       )
                   )
```

Entries past 3 `Fresh` reviews (still within 48h), non-stale `Forgot`, and short-interval `Good` remain in `OrdinaryLearning`, while older `Stable`, stale `Fuzzy`/`Forgot`, and `UnstartedNonFresh` flow into `Recovery`. `LegacyFragile` is retired and `totalReviews` never participates in opportunity classification.

### 6.5 Four Layers & Ordering

Route `CoolingDue` to `Recovery` first, then classify remaining `Due` entries by first match (each `Entry` belongs to at most one layer):

1. **Protected Fresh**
2. **Active Fuzzy**
3. **Ordinary Learning** (`OrdinaryLearning`)
4. **Recovery**: All `CoolingDue`, plus all remaining `Due` entries (`Stable`, `Stale Fuzzy`, severely overdue `Forgot`, and `UnstartedNonFresh`).

Ordering within Layers 1–3:

```text
nextReviewAt ASC, id ASC
```

Ordering within Layer 4 (`Recovery`):

```text
nextReviewAt DESC, id ASC
```

`Recovery` therefore prefers recently due items while months- or years-old items sink naturally with no delivery guarantee. No dedicated "Validation" layer exists after `Fresh` protection ends.

### 6.6 Overload Shedding Order

```text
Shed Recovery first
→ then shed Fresh privilege beyond 3 formal opportunities
→ delay Active Fuzzy if necessary
→ never let initial Fresh opportunities expire for theoretical fairness
```

No fixed quotas, no guaranteed minimum per layer per batch, and no global opportunity-loss score.

### 6.7 Batching, Bounded Queries & Deduplication

- Default batch size: `20`;
- Each layer fetches only bounded candidates needed to fill the batch and compute `hasMore`;
- Probe at most `21` valid candidates to determine `hasMore`;
- Never load full phrase bodies for an entire language or category;
- Deduplicate by `Entry.id` when merging layers;
- Android and iOS must yield identical IDs and order for identical candidate facts, `now`, language, and category.

### 6.8 Sweep

Only when the 4-layer due core yields fewer than `20` items does the 8-hour forward `Sweep` execute:

```text
now < nextReviewAt <= now + 8h
AND currentInterval >= 12h
AND NOT CoolingEntry
AND Scope
AND id NOT IN coreSelectedIds
```

`Sweep` orders by `nextReviewAt ASC, id ASC`, tops up only to `20`, never alters core layer order, and never pulls legacy `CoolingEntry` items early.

---

## 7. Active-Training Completion

### 7.1 Input

Inspect only formal v5.0+ logs (`scheduledDueAt != null`), ordered by `reviewedAt ASC, id ASC`. Legacy `null` logs and duplicate-capture logs neither contribute evidence nor break a run.

### 7.2 Good Run

The current submission must be a formal `Good`. Walk backward from the current log to find the complete unbroken consecutive `Good` run.

Completion condition (v5.1):

```text
COMPLETION_MIN_SPAN = 7d

run.count >= 3
AND current.reviewedAt - run.first.reviewedAt >= 7d
```

*(v5.0 used `24h`; v5.1 raised it to `7d` so completion inherently includes ~1-week delayed comprehension evidence without adding a separate post-completion re-check state or revoking already-completed entries.)*

Formal `Fuzzy` or `Forgot` breaks the run; subsequent `Good` grades start a new run. Mere passage of time without review never breaks a `Good` run and has no expiration window—succeeding after a long gap is valid delayed-recall evidence.

### 7.3 Complete Run (Not a 3-Item Sliding Window)

```text
Good 0 → Good 6d → Good 6d+1h → Good 7d
```

Completes at `7d`: even though the last 3 logs span only 1 day, the full unbroken run spans `7d` with `≥3` `Good` grades. Extra consecutive successes must never delay completion.

Other boundaries:

- `Good 0 → Good 8d`: only 2 grades → does **not** complete.
- `Good 0h → Good 10h → Good 30h`: 3 grades but span `< 7d` → does **not** complete; a 4th `Good` at `7d` completes.

### 7.4 Write Semantics

- If `Entry.isMastered` was already `true`: remain `true` (never bulk-revoked or auto-reverified; the sole exception is user-triggered manual retraining in Section 5.5);
- If `Entry.isMastered` was `false`: set `true` once this section's condition is met (applies equally to retrained entries re-completing);
- Never fall back to legacy lifetime `70%` accuracy, EF, or `maxLevelReached`;
- The completing grade still computes and persists full EF, Interval, Level, streak, `nextReviewAt`, and `ReviewLog`; `Scope` excludes the entry via `isMastered = true`;
- Radio playback, alternate voices, or real-world encounters never re-create active review debt unless the user explicitly chooses Retrain.

Because a completed entry receives a new formal log only upon manual retraining (which is `Forgot`), the final formal log of any currently `isMastered = true` entry is always its most recent completion grade.

---

## 8. Database & Backup Contract

### 8.1 `Entry.directCapturedAt`

`directCapturedAt: nullable Int64 epoch milliseconds`

| Write Path | Value |
|---|---|
| Manual, voice, or Add single-entry creation | Fixed `now` of creation transaction |
| CSV insert | `null` |
| CSV update of existing `Entry` | Unchanged |
| Duplicate capture of existing `Entry` | Unchanged |
| Legacy database migration | `null` |
| Full backup `v1` restore | `null` |
| Full backup `v2` restore | Preserved faithfully from file |

Records only the direct-creation fact, never derived `Fresh` state or remaining opportunities. Direct creation also sets `createdAt = now`, `currentInterval = 0`, `lastReviewedAt = 0`, and `nextReviewAt = safeAdd(now, 4h)` in the same transaction.

### 8.2 `ReviewLog.scheduledDueAt`

`scheduledDueAt: nullable Int64 epoch milliseconds`

| Write Path | Value |
|---|---|
| Formal review | Pre-grade `Entry.nextReviewAt` (may be `0` or future) |
| Duplicate capture | `null` |
| Legacy database migration | `null` |
| Full backup `v1` restore | `null` |
| Full backup `v2` restore | Preserved faithfully from file |

Never persist derived lateness, `Fresh`, `ActiveFuzzy`, `Validation`, or `Recovery` flags.

### 8.3 Android & iOS Persistence

- Android Room adds nullable columns to `entries` and `review_logs` via forward migration;
- iOS SwiftData adds matching optional properties on `Entry` and `ReviewLog`;
- Existing rows stay `null`; migrations never recompute EF, Interval, Level, `isMastered`, or `ReviewLog`;
- Destructive database rebuilds are never permitted as an upgrade path.

### 8.4 Full JSON Backup v2

- `v1` schema is frozen; `v2` adds required nullable `Entry.directCapturedAt` and `ReviewLog.scheduledDueAt`;
- Default export is `v2`; import strictly supports both `v1` (mapping both new fields to `null`) and `v2`;
- Strict rejection of unknown fields, missing fields, and wrong types; no lossy `v2 → v1` downgrade export;
- Verified bidirectionally between Android and iOS.

### 8.5 CSV

- Retains its 24-column schema without adding `directCapturedAt` or `ReviewLog` fields;
- CSV-inserted entries have `directCapturedAt = null` and never gain `Fresh` protection;
- Full JSON backup `v2` is the sole lossless format for v5.0+ facts.

---

## 9. Atomic Execution Flows

### 9.1 Formal Grading Transaction

```text
1. Fix now
2. Read pre-grade Entry.nextReviewAt as scheduledDueAt
3. Build ReviewContext from pre-grade Entry
4. Compute EF, Interval, Level, streak, maxLevelReached via ReviewEngine
5. totalReviews += 1; if Good then correctReviews += 1
6. lastReviewedAt = now; lastGrade = grade
7. nextReviewAt = safeAdd(now, nextInterval)
8. Insert ReviewLog(reviewedAt = now, scheduledDueAt = old nextReviewAt)
9. Evaluate isMastered using the formal Good run including this log
10. Atomically commit Entry and ReviewLog
```

Any failure rolls back the entire transaction. Never overwrite `nextReviewAt` before capturing `scheduledDueAt`.

### 9.2 Duplicate Capture Transaction

Duplicate lookup, `Entry` update, and `Good` `ReviewLog` insert run in a single atomic transaction following Section 5.2, without running the formal completion policy.

### 9.3 Time Safety

- All timestamp additions, grace windows, and interval multiplications use overflow protection;
- Deterministic under device clock rollback (never misclassifying future items as `Due` or `Stale`);
- Abnormal negative intervals must not participate in overflowing multiplication;
- `safeAdd` saturates at signed 64-bit bounds rather than wrapping.

### 9.4 Manual Retraining Transaction (v5.3)

```text
1. Fix now
2. Re-read Entry inside transaction; if missing, wrong language, or isMastered == false -> abort with clear feedback
3. Capture pre-retrain Entry.nextReviewAt as scheduledDueAt and Entry.level as levelBefore
4. Insert formal Forgot ReviewLog per Section 5.5
5. Update Entry per Section 5.5 (isMastered = false, currentInterval = 24h, etc.)
6. Atomically commit
```

Any failure rolls back completely. Does not invoke `ReviewEngine` or completion evaluation. Normal formal grading (Section 9.1) keeps its protection that already-completed entries remain completed.

---

## 10. UI & Statistics Semantics

### 10.1 Cooling Copy (Legacy Reference)

Never promise an exact delivery date (such as "returns in 30 days"). Any legacy cooling indicator may express only a minimum rest interval, never a guaranteed resurfacing date.

### 10.2 Due Counts

Category due counts may include `Recovery` items, but represent "currently eligible items" rather than debt to clear to zero. Never add persisted state solely to display an alternate count.

### 10.3 Completion & Statistics

Product Statistics definitions follow [Cross-Platform Behavior Contract](cross-platform-behavior-contract.md) (Section 5.1). Statistics never feed back into EchoFlow scheduling or grading parameters.

Offline research metrics derivable from `Entry`, `ReviewLog`, and full backups (not added as runtime DB tables or UI):

- Total exposures and formal review counts;
- Current active-training completed count;
- First-`Good` rate on `Fresh` items and delayed completion conversion;
- Total span and maximum adjacent gap of completing `Good` runs.

Completion event dates in Statistics are reconstructed per the Cross-Platform Contract (`≥3` consecutive formal `Good`, `≥24h` minimum span satisfied by both v5.0 and v5.1); retrained-and-recompleted entries take their new completion date. "Almost Completed" inspects only the trailing current `Good` run. Never explain uncompleted status using lifetime accuracy.

### 10.4 Radio Patrol & Manual Retraining (v5.3)

Radio playback scope:

- Adds scope selector alongside active learning language and Radio category: `"All"` (default) and `"Completed Only"` (`isMastered = true`);
- `"Completed Only"` lets users patrol previously completed phrases; playback itself alters no learning data beyond device-local Radio exposure;
- Empty scopes show an empty state rather than falling back to `"All"`;
- Scope is a local device preference excluded from backups; changing scope or category regenerates the playback snapshot without mixing played-round state across scopes.

Retrain entry point:

- Shown only for currently `isMastered = true` entries on both the active Radio card and Library items;
- Copy uses "Retrain" / "Add to Practice", never "Mark unmastered" or "Forgot";
- Success hint expresses earliest eligibility (~1 day) without promising an exact delivery date;
- Requires a ~5-second pre-commit undo window to guard against pocket taps; cancelling writes nothing, timeout or screen exit commits, and commit failures must be visible;
- Does not interrupt current audio playback or immediately reorder the active Radio snapshot (excluded on next snapshot rebuild under `"Completed Only"`).

---

## 11. Parameter Table

### 11.1 Core Parameters

| Parameter | Value |
|---|---|
| Default EF for new entries | `2.5` (persisted only as of v5.2; unused in calculation) |
| Initial due / first formal grade interval | `4h` |
| `Good` multiplier (v5.2) | Fixed `×3` |
| `Fuzzy` interval (v5.2) | `clamp(currentInterval, 24h, 3d)` |
| `Forgot` interval (v5.2) | `24h` |
| Consecutive second `Forgot` (v5.4) | `3d` |
| Cooling trigger | Removed in v5.4 |
| Legacy Cooling predicate | `currentInterval >= 30d AND level <= 3` |
| Legacy Cooling return base | `24h` |
| Forward `Sweep` window | `8h` |
| Default batch size | `20` |

### 11.2 v5.0+ Queue & Completion Parameters

| Parameter | Value | Semantics |
|---|---|---|
| Fresh first-delivery target | Within `24h` during active same-scope review | Observation goal; never bypasses `nextReviewAt` |
| Fresh identity ceiling | `48h` | Measured from `directCapturedAt` |
| Fresh protected opportunities | `3` formal reviews | Protection cap, not a learning cap |
| `SHORT_INTERVAL_USAGE_GRACE` | `24h` | Realistic usage grace after short-interval due time; independent of completion span |
| Active Fuzzy / Stale boundary | `nextReviewAt + max(currentInterval, 24h)` | Equal is `Active`; strictly greater is `Stale` |
| Completion `Good` count | `≥3` in unbroken consecutive run | Independent of Fresh's 3-opportunity cap |
| Completion minimum span | `7d` (v5.1; v5.0 was `24h`) | From first to current log in the run |
| Post-retrain initial eligibility (v5.3) | `24h` | Fixed `Forgot` result; bypasses Cooling |
| Layers 1–3 sort order | `nextReviewAt ASC, id ASC` | Earliest due first |
| Layer 4 (`Recovery`) sort order | `nextReviewAt DESC, id ASC` | Most recently due first |

Implementations must not tune these protocol values independently.

---

## 12. Failure & Boundary Rules

- Fresh history query failure: fail queue load and preserve previous usable screen; never silently treat as zero-history `Fresh`.
- Multi-layer match: retain only the first matching layer.
- Legacy `null` logs: never infer as formal `Good`.
- Migration or restore failure: preserve original data; never destructively rebuild.
- Both platforms must ship `v2` before claiming cross-platform v5.0 backup compatibility.
- App not opened: consumes no `Fresh` opportunities and is not a scheduling failure.
- Scheduling starvation approximation applies only when the user is actively reviewing other same-scope items while the target is skipped.
- Sustained `Protected Fresh` saturation may delay `Active Fuzzy` without introducing fixed quotas.
- Unsurfaced `Recovery` items are an accepted overload outcome, never promoted to debt.
- 3rd `Fresh` opportunity graded `Forgot` continues in `Ordinary Learning` without hibernating or deleting.
- Duplicate capture never refreshes `Fresh` or resets completion; completed entries never enter the active queue.
- Retraining a deleted, non-completed, or wrong-language entry writes nothing, shows clear feedback, and never crashes.
- Failed retrain transaction rolls back completely and never displays scheduled-practice confirmation; cancelling during the undo window or terminating before commit writes nothing.

---

## 13. Verification Protocol

### 13.1 `ReviewEngine` Regression

Both Android and iOS must pass identical boundaries:

- New phrase with any `Grade`: `0 → 4h`;
- `Good`: `×3`, no extra boost after 10 reviews, no fast-recovery floor, overflow saturation;
- `Fuzzy`: `4h → 24h`, `2d → 2d`, `20d → 3d`;
- `Forgot`: any non-Cooling interval → `24h`; consecutive second `Forgot` (`lastGrade == FORGOT`) → `3d`; `Forgot` preceded by `Fuzzy`, `Good`, or `null` → `24h`;
- `EF`: returned unchanged for any `Grade`;
- 12th review with `level <= 3` and non-`Good`: no longer enters Cooling; follows normal `Forgot`/`Fuzzy` rules (v5.4);
- Legacy Cooling return (`30d`, `entry.level <= 3`) non-`Good`: `24h`, no Cooling, `Level` mapped from `24h` even if `totalReviews >= 12`; subsequent `Forgot` follows normal rules (`3d` when `lastGrade = FORGOT`) and never re-cools;
- Legacy Cooling return `Good`: `24h × 3 = 3d`, updating `Level` and `maxLevelReached`.

### 13.2 Queue Policy

- At `0`, `1`, or `2` formal reviews within `48h`, next due opportunity is Layer 1; `Good` does not end protection early; 3rd formal grade exits Layer 1;
- CSV, `v1`, and legacy migrations do not receive `Fresh`;
- `UnstartedNonFresh` checks only `directCapturedAt == null` and `lastReviewedAt == 0` (stays in `Recovery` after duplicate capture);
- `CoolingDue` unconditionally enters `Recovery`, even if `lastGrade == FUZZY`;
- `4h` interval at exact `28h` boundary is `Active`, strictly past is `Stale`; `3d` interval at exact `6d` boundary is `Active`, strictly past is `Stale`;
- Duplicate capture leaves `nextReviewAt` unchanged;
- On-time `Forgot` with `3d` interval belongs to `Ordinary Learning`, not `Recovery`; `Stable Good` and `Stale Fuzzy`/`Forgot` belong to `Recovery`;
- `Sweep` excludes `CoolingEntry` (e.g., `29d 16h` Cooling is not pulled by `8h` Sweep);
- Four-layer first-match, sorting, dedup, batch `20`, probe `21`, and `Sweep` match across platforms;
- `Recovery` sorts `DESC` with no oldest-item delivery guarantee; language, category, and `isMastered` filter before classification.

### 13.3 Completion & Retraining Policy

- `Good` at `0h, 10h, 30h`: span `< 7d` → incomplete; another `Good` at `7d` → completes;
- `Good` at `0, 8d`: only 2 grades → incomplete;
- `Good` at `0, 6d, 6d+1h, 7d`: completes at `7d` (full run, not 3-item sliding window);
- "Almost Completed": trailing 2 consecutive `Good` grades with run start `≥7d` before `now`;
- Statistics completion event dates preserve v5.0 `24h`-span completions using the final formal log;
- Long gaps between formal `Good` grades still complete (time alone never invalidates a run);
- Intervening formal `Fuzzy`/`Forgot` resets the run; duplicate capture and `null` logs neither count nor break;
- Editing text preserves full history and completion; existing `isMastered` stays `true`; completing grade saves all algorithm fields and log;
- Retraining (v5.3): writes formal `Forgot` (`scheduledDueAt = old nextReviewAt`), sets `isMastered = false`, `24h`, `Level 2`, `streak = 0`, `lastGrade = FORGOT`, `totalReviews + 1`, preserving `correctReviews`, `easinessFactor`, `maxLevelReached`, `directCapturedAt`; bypasses Cooling even if `totalReviews >= 11` and `level <= 3`; first subsequent `Good` does not immediately re-complete; `Good` at `+1d, +4d, +13d` re-completes on 3rd `Good`; subsequent `Forgot` yields `3d`, `Fuzzy` follows Section 4.6; rejects invalid/non-completed/wrong-language targets and deduplicates double triggers; normal formal grading keeps completed entries completed; Statistics counts retrain as formal opportunity + `Forgot`, takes new date on re-completion, and allows "Almost Completed" on new trailing run.

### 13.4 Data & Backup

- Android migration preserves `Entry`, `ReviewLog`, and `Category` counts and foreign keys; iOS model upgrade loses no data;
- Legacy rows default new fields to `null`; formal reviews save old `nextReviewAt`, duplicate captures save `null`;
- `v1` restores on both platforms; `v2` round-trips `Android → iOS → Android` and `iOS → Android → iOS` losslessly;
- Strict rejection of unknown/missing/wrong-type fields in `v1`/`v2`; CSV stays 24 columns and never grants `Fresh`;
- No localized copy promises exact 30-day delivery.

### 13.5 Offline Observational Metrics

Derived offline from backups/logs for future protocol calibration (not runtime product stats and never auto-tuning parameters):

- Share of `Fresh` items receiving first review within `12h`/`24h`/`48h`, skipped due `Fresh` counts, and 1st/2nd/3rd `Fresh` outcomes;
- `Active Fuzzy` delivery lateness, grace utilization, and next-grade outcomes; `Stale` demotion counts;
- 4th+ review improvement after 3rd `Fresh` `Forgot`; `Recovery` size and sampling rate;
- Consecutive-3-`Good` completion volume, average formal reviews to completion, run total span, and max adjacent gap;
- Legacy Cooling return outcomes and impact of `Fresh` protection on `Active Fuzzy`;
- Retraining rate among completed items, completion-to-retrain interval, and post-retrain re-completion/failure rates (split by v5.0 `24h` vs. v5.1+ `7d` cohorts; offline identification: first formal log appearing after an entry's prior logs already formed completion evidence).

---

## 14. Release & Compatibility Requirements

### 14.1 Internal Implementation Order

1. Data fields, migrations, and backup `v2`;
2. Formal vs. duplicate log semantics;
3. Four-layer queue;
4. Active-training completion policy;
5. Copy and offline observation verification;
6. Joint Android/iOS cross-platform verification.

### 14.2 Release Gate

- Android and iOS enable new queue and completion rules simultaneously (no A-only state);
- Legacy lifetime `70%` no longer participates in graduation;
- Both platforms produce identical formal logs, `Good` runs, and queue ordering;
- Zero-loss migrations; `v1` import and `v2` bidirectional round-trip verified;
- All focused verification suites pass.

### 14.3 Rollback Boundaries

- Pre-release verification failure blocks release;
- Runtime transaction failure rolls back only that operation;
- Migration failure preserves the existing database and reports the error without destructive rebuild;
- Exported `v2` data is never downgraded to `v1`.

---

## 15. Engineering Decisions (ADRs)

- **ADR-019 (Opportunity Layers vs. Debt)**: Replaced `Fragile`-first global debt with the 4-layer opportunity queue and retired `LegacyFragile`. `Recovery` no longer guarantees delivery. *(Accepted v5.0)*
- **ADR-020 (Dual Cap on `Fresh`)**: Direct captures get top protection for at most `48h` and at most `3` formal opportunities—leveraging fresh context without letting hard phrases monopolize the queue. *(Accepted v5.0)*
- **ADR-021 (`scheduledDueAt` on Formal Logs)**: Added nullable `scheduledDueAt` to distinguish formal review, duplicate capture, on-time failure, and severe overdue without guessing legacy origins. *(Accepted v5.0)*
- **ADR-022 (`directCapturedAt` & CSV Exclusion)**: Added nullable `directCapturedAt` because `createdAt` cannot distinguish real-world capture from CSV import. CSV does not grant `Fresh`; duplicate capture never restarts `Fresh` or advances `nextReviewAt`. *(Accepted v5.0)*
- **ADR-023 (Active-Training Completion)**: Replaced lifetime `70%` `isMastered` with `≥3` consecutive formal `Good` grades spanning at least `24h` (span superseded to `7d` by ADR-027). *(Accepted v5.0)*
- **ADR-024 (Most-Recent-First `Recovery`)**: Ordered `Recovery` by `nextReviewAt DESC` with no delivery guarantee to prevent ancient backlog from creating infinite debt. *(Accepted v5.0)*
- **ADR-025 (Lockstep A/B Release)**: Develop A then B, but enable both in the same release to prevent legacy `isMastered` from blocking exits. *(Accepted v5.0)*
- **ADR-026 (Cooling Classification & Short-Interval Usage Grace)**: Derived `CoolingEntry` (`currentInterval >= 30d AND level <= 3`) routes unconditionally to `Recovery` and is excluded from `Sweep`; non-Cooling `Fuzzy`/`Forgot` gets `max(currentInterval, 24h)` usage grace. *(Accepted v5.0)*
- **ADR-027 (7-Day Completion Span)**: Extended `COMPLETION_MIN_SPAN` from `24h` to `7d` so completion includes ~1-week delayed verification without extra state or revoking prior completions. *(Accepted v5.1)*
- **ADR-028 (Short-Term Retraining on Cooling Return)**: Legacy Cooling returns get `24h` on non-`Good` (no immediate re-cooling) and `24h × 3` on `Good`. *(Accepted v5.1)*
- **ADR-029 (Fixed `×3` Good & Bounded Failure Intervals)**: Fixed `Good` at `×3`, removed EF from calculation, set `Forgot = 24h`, `Fuzzy = clamp(currentInterval, 24h, 3d)`, removed fast-recovery floors and 10-review `×1.2` boost; kept `4h` initial grade. *(Accepted v5.2)*
- **ADR-030 (Manual Retraining & Radio Completed Patrol)**: Enabled single-entry user-triggered retraining (fixed formal `Forgot`, `24h` return, bypasses Cooling) and Radio `"Completed Only"` scope without new DB fields or backup changes. *(Accepted v5.3, 2026-10-26)*
- **ADR-031 (Remove New 30-Day Cooling & 3-Day Consecutive `Forgot`)**: Removed Cooling triggers, Level freezing, and `isCoolingState`; consecutive `Forgot` (`lastGrade == FORGOT`) schedules `3d`, otherwise `24h`; removed Level badge from Review screen while preserving field and legacy Cooling return handling. *(Accepted v5.4, 2026-10-28)*

---

## 16. Glossary & Revision History

### 16.1 Glossary

| Term | Definition |
|---|---|
| `Fresh` | Temporary identity within `48h` of `directCapturedAt`; not ended early by formal `Good` |
| `Protected Fresh` | First `3` due formal opportunities of a `Fresh` entry |
| `CoolingEntry` | Derived predicate `currentInterval >= 30d AND level <= 3` (legacy only as of v5.4) |
| `CoolingDue` | Due `CoolingEntry` |
| `Active Fuzzy` | Non-Cooling due `Fuzzy` at or before `staleDeadline` |
| `StaleNonGood` | Non-Cooling due `Forgot`/`Fuzzy` strictly past `staleDeadline` |
| `UnstartedNonFresh` | `directCapturedAt == null AND lastReviewedAt == 0` |
| `Ordinary Learning` | Layer 3: post-3 `Fresh`, non-stale `Forgot`, short-interval `Good` |
| `Recovery` | Layer 4: `Stable`, severely overdue, `UnstartedNonFresh`, and `CoolingDue` |
| Formal Review | Blind-listening grade in Review player, or manual retraining (`Forgot`); `scheduledDueAt != null` |
| Duplicate Capture | Re-saving existing same-language text; valid `Good` exposure, not formal evidence |
| Active-Training Completion | Exiting the active review queue (`isMastered = true`); does not claim permanent mastery |
| Manual Retraining | User reporting failure on a single completed entry, writing formal `Forgot` and clearing `isMastered` (Section 5.5) |
| `Good` Run | Complete unbroken sequence of formal `Good` logs; never invalidated by time alone |

### 16.2 v5.0 Summary

Replaced global `Fragile`/`Stable` debt ordering with the 4-layer opportunity queue; retired `LegacyFragile`; added `48h`/`3`-opportunity `Fresh` protection, `CoolingDue` routing to `Recovery`, `nextReviewAt + max(currentInterval, 24h)` Active/Stale boundary, `Recovery` `DESC` ordering, `scheduledDueAt`, `directCapturedAt`, backup `v2`, and consecutive-3-`Good` (`≥24h`) active-training completion shipped atomically with the queue.

### 16.3 v5.1 Summary (2026-10-22)

Raised completion span from `24h` to `7d` (ADR-027); added `24h` short-term retraining on Cooling return (ADR-028); anchored Statistics completion event dates to final formal log with `24h` minimum evidence; added user grading hints in Section 3.1.

### 16.4 v5.2 Summary (2026-10-24)

Fixed `Good` at `×3`, removed EF from calculations (persisted for compatibility), set non-Cooling `Forgot = 24h` and `Fuzzy = clamp(currentInterval, 24h, 3d)`, removed fast-recovery floors and 10-review boost (ADR-029).

### 16.5 v5.3 Summary (2026-10-26)

Added single-entry manual retraining (formal `Forgot`, `24h`, bypasses Cooling) with ~5-second pre-commit undo window, Radio `"Completed Only"` scope, and corresponding Statistics updates (ADR-030).

### 16.6 v5.4 Summary (2026-10-28)

Removed new 30-day Cooling triggers, Level freezing, and `isCoolingState`; set consecutive `Forgot` to `3d` (otherwise `24h`); preserved legacy Cooling return handling; removed Level display from Review screen while preserving the persisted field (ADR-031).

---

## Closing Principle

> **EchoFlow v5.0+ does not guarantee that every phrase will be maintained forever;**
>
> **it guarantees that finite active-training opportunities flow first to the phrases most worth listening to right now.**

**PhraseEcho Algorithm Protocol EchoFlow v5.4 — Current Protocol**
