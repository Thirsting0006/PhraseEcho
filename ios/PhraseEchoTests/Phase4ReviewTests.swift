import XCTest
import SwiftData
@testable import PhraseEcho

final class Phase4ReviewTests: XCTestCase {
    private let now: Int64 = 1_000_000_000_000

    func testReviewModePickerHasFixedDailyThenRadioChoicesAndMaxWidth() {
        XCTAssertEqual(ReviewMode.menuChoices, [.daily, .radio])
        XCTAssertEqual(ReviewView.modeSwitcherMaxWidth, 320)
        XCTAssertEqual(ReviewView.radioControlHitSize, 56)
        XCTAssertEqual(ReviewView.radioPlayButtonSize, 60)
        XCTAssertEqual(ReviewView.radioPlayIconSize, 24)
        XCTAssertEqual(ReviewView.radioControlBarHeight, 78)
        XCTAssertEqual(reviewCategoryDisplayCount(mode: .daily, due: 3, radio: 100), 3)
        XCTAssertEqual(reviewCategoryDisplayCount(mode: .radio, due: 3, radio: 100), 100)
    }

    @MainActor
    func testReviewRestoresRadioModePausedAcrossStateInstances() async throws {
        let defaults = UserDefaults(suiteName: "PhraseEcho-ReviewMode-\(UUID().uuidString)")!
        let preferences = AppPreferences(userDefaults: defaults)
        preferences.reviewRadioModeEnabled = true
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [entry(id: 1, nextReviewAt: now - 1)]))

        let state = ReviewState(store: store, speak: { _, _ in }, preferences: preferences, now: { self.now })
        state.selectedLanguage = .english
        await state.start()

        XCTAssertEqual(state.mode, .radio)
        XCTAssertEqual(state.radioCurrentEntry?.id, 1)
        XCTAssertFalse(state.radioIsPlaying)

        state.endSession()
        XCTAssertEqual(state.mode, .radio)
        let restored = ReviewState(store: store, speak: { _, _ in }, preferences: preferences, now: { self.now })
        XCTAssertEqual(restored.mode, .radio)

        await restored.setMode(.daily)
        XCTAssertFalse(preferences.reviewRadioModeEnabled)
        await restored.setMode(.radio)
        XCTAssertTrue(preferences.reviewRadioModeEnabled)
    }

    func testRadioHeardIDsPersistIndependentlyByLanguageAndCategory() {
        let defaults = UserDefaults(suiteName: "PhraseEcho-Radio-\(UUID().uuidString)")!
        let preferences = AppPreferences(userDefaults: defaults)
        preferences.markRadioEntryHeard(1, language: .english, categoryID: nil)
        preferences.markRadioEntryHeard(2, language: .english, categoryID: 7)
        preferences.markRadioEntryHeard(3, language: .spanish, categoryID: nil)

        XCTAssertEqual(preferences.radioHeardEntryIDs(language: .english, categoryID: nil), Set([1]))
        XCTAssertEqual(preferences.radioHeardEntryIDs(language: .english, categoryID: 7), Set([2]))
        XCTAssertEqual(preferences.radioHeardEntryIDs(language: .spanish, categoryID: nil), Set([3]))
    }

    func testReviewQueueAppliesScopeAndDoesNotSweepWhenDueBatchIsFull() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, language: "en-US", categoryID: 1, nextReviewAt: now - 10, currentInterval: 0),
            entry(id: 8, language: "en-US", categoryID: 1, nextReviewAt: now - 100, currentInterval: 4 * 24 * 60 * 60 * 1000,
                  totalReviews: 10, correctReviews: 8, maxLevelReached: 4, lastGrade: 3, lastReviewedAt: now - 2 * 24 * 60 * 60 * 1000),
            entry(id: 2, language: "en-US", categoryID: 9, nextReviewAt: now - 20, currentInterval: 0),
            entry(id: 3, language: "es-ES", categoryID: 1, nextReviewAt: now - 30, currentInterval: 0),
            entry(id: 4, language: "en-US", categoryID: 1, nextReviewAt: now - 40, currentInterval: 0, mastered: true),
            entry(id: 7, language: "en-US", categoryID: 1, nextReviewAt: now + 7 * 60 * 60 * 1000, currentInterval: 12 * 60 * 60 * 1000),
            entry(id: 5, language: "en-US", categoryID: 1, nextReviewAt: now + 8 * 60 * 60 * 1000, currentInterval: 12 * 60 * 60 * 1000),
            entry(id: 6, language: "en-US", categoryID: 1, nextReviewAt: now + 8 * 60 * 60 * 1000 + 1, currentInterval: 12 * 60 * 60 * 1000),
        ]))

        let batch = try await store.reviewQueue(language: .english, categoryID: 1, now: now, limit: 2)
        XCTAssertEqual(batch.entries.map(\.id), [1, 8])
        XCTAssertFalse(batch.hasMore)
        XCTAssertTrue(batch.entries.allSatisfy { $0.targetLanguageCode == "en-US" && !$0.isMastered && $0.categoryID == 1 })
    }

    func testReviewQueueUsesFourOpportunityLayersAndRecoveryNewestFirst() async throws {
        let store = try makeStore()
        let hour: Int64 = 60 * 60 * 1000
        let day: Int64 = 24 * hour
        let testNow = now
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, nextReviewAt: testNow - 10, currentInterval: 0, directCapturedAt: testNow - hour),
            entry(id: 2, nextReviewAt: testNow - 20, currentInterval: 2 * day, lastGrade: 2, lastReviewedAt: testNow - hour),
            entry(id: 3, nextReviewAt: testNow - 30, currentInterval: 3 * day, lastGrade: 1, lastReviewedAt: testNow - hour),
            entry(id: 4, nextReviewAt: testNow - 10 * day, currentInterval: day, lastGrade: 2, lastReviewedAt: testNow - 10 * day),
            entry(id: 5, nextReviewAt: testNow - day, currentInterval: 30 * day, lastGrade: 2, lastReviewedAt: testNow - 31 * day)
        ]))

        let batch = try await store.reviewQueue(language: .english, now: testNow, limit: 5)

        XCTAssertEqual(batch.entries.map(\.id), [1, 2, 3, 5, 4])
    }

    func testReviewQueueSweepDoesNotSelectCoolingEntry() async throws {
        let store = try makeStore()
        let hour: Int64 = 60 * 60 * 1000
        let day: Int64 = 24 * hour
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, nextReviewAt: now + 7 * hour, currentInterval: 30 * day, lastGrade: 2)
        ]))

        let batch = try await store.reviewQueue(language: .english, now: now, limit: 20)

        XCTAssertTrue(batch.entries.isEmpty)
        XCTAssertFalse(batch.hasMore)
    }

    func testDuplicateCapturePreservesScheduleAndWritesUnknownDueLog() async throws {
        let store = try makeStore()
        let day: Int64 = 24 * 60 * 60 * 1000
        let beforeDue = now + 2 * day
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, nextReviewAt: beforeDue, currentInterval: 5 * day, mastered: false,
                  totalReviews: 2, correctReviews: 1, maxLevelReached: 4, lastGrade: 2,
                  lastReviewedAt: now - day, directCapturedAt: now - 10 * day)
        ]))

        let result = try await store.saveEntry(
            AddEntryInput(language: .english, categoryID: 1, text: "entry-1", translation: "updated"),
            now: now
        )
        let snapshot = try await store.snapshot()
        let updated = try XCTUnwrap(snapshot.entries.first(where: { $0.id == 1 }))
        let log = try XCTUnwrap(snapshot.reviewLogs.last)

        XCTAssertTrue(result.updatedExisting)
        XCTAssertEqual(updated.nextReviewAt, beforeDue)
        XCTAssertEqual(updated.directCapturedAt, now - 10 * day)
        XCTAssertEqual(updated.lastReviewedAt, now - day)
        XCTAssertEqual(updated.lastGrade, 2)
        XCTAssertEqual(updated.totalReviews, 3)
        XCTAssertEqual(updated.correctReviews, 2)
        XCTAssertFalse(updated.isMastered)
        XCTAssertNil(log.scheduledDueAt)
        XCTAssertEqual(log.grade, ReviewGrade.good.rawValue)
    }

    @MainActor
    func testReviewSessionLocksLanguageAndCategory() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [entry(id: 1, language: "en-US", categoryID: 1, nextReviewAt: now - 1), entry(id: 2, language: "es-ES", categoryID: 1, nextReviewAt: now - 1)]))
        let state = ReviewState(store: store, speak: { _, _ in }, now: { self.now })
        state.selectedLanguage = .english
        state.selectedCategoryID = 1
        await state.start()
        XCTAssertEqual(state.lockedLanguage, .english)
        XCTAssertEqual(state.lockedCategoryID, 1)
        state.selectedLanguage = .spanish
        state.selectedCategoryID = nil
        XCTAssertEqual(state.currentEntry?.targetLanguageCode, "en-US")
        XCTAssertEqual(state.lockedLanguage, .english)
    }

    @MainActor
    func testReviewEntryLanguageRestartsAnExistingDifferentLanguageSession() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, language: "en-US", nextReviewAt: now - 1),
            entry(id: 2, language: "es-ES", nextReviewAt: now - 2)
        ]))
        let state = ReviewState(store: store, speak: { _, _ in }, now: { self.now })

        await prepareReviewSession(state: state, entryLanguage: .english, categoryID: nil)
        XCTAssertEqual(state.lockedLanguage, .english)
        XCTAssertEqual(state.currentEntry?.targetLanguageCode, "en-US")

        await prepareReviewSession(state: state, entryLanguage: .spanish, categoryID: nil)
        XCTAssertEqual(state.lockedLanguage, .spanish)
        XCTAssertEqual(state.currentEntry?.targetLanguageCode, "es-ES")
    }

    @MainActor
    func testReviewCategoryChangeLoadsNewQueueBeforeReplacingLockedSession() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, language: "en-US", categoryID: 1, nextReviewAt: now - 2,
                  currentInterval: 24 * 60 * 60 * 1000, lastGrade: 1, lastReviewedAt: now - 1),
            entry(id: 2, language: "en-US", categoryID: 9, nextReviewAt: now - 1)
        ]))
        let state = ReviewState(store: store, speak: { _, _ in }, now: { self.now })

        await prepareReviewSession(state: state, entryLanguage: .english, categoryID: nil)
        XCTAssertEqual(state.currentEntry?.id, 1)

        let request = try XCTUnwrap(state.registerCategorySelection(9))
        await state.loadCategory(request)
        XCTAssertEqual(state.lockedLanguage, .english)
        XCTAssertEqual(state.lockedCategoryID, 9)
        XCTAssertEqual(state.selectedCategoryID, 9)
        XCTAssertEqual(state.currentEntry?.id, 2)
        XCTAssertEqual(state.queue.map(\.id), [2])
    }

    @MainActor
    func testReviewCategorySelectionIsIndependentFromQueueReplacement() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, language: "en-US", categoryID: 1, nextReviewAt: now - 2),
            entry(id: 2, language: "en-US", categoryID: 9, nextReviewAt: now - 1)
        ]))
        let state = ReviewState(store: store, speak: { _, _ in }, now: { self.now })
        await prepareReviewSession(state: state, entryLanguage: .english, categoryID: 1)

        let request = try XCTUnwrap(state.registerCategorySelection(9))

        XCTAssertEqual(state.selectedCategoryID, 9)
        XCTAssertEqual(state.lockedCategoryID, 1)
        XCTAssertEqual(state.currentEntry?.id, 1)

        await state.loadCategory(request)
        XCTAssertEqual(state.selectedCategoryID, 9)
        XCTAssertEqual(state.lockedCategoryID, 9)
        XCTAssertEqual(state.currentEntry?.id, 2)
    }

    @MainActor
    func testReviewCategorySelectionKeepsLatestClickWhenOlderResultReturnsLater() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, language: "en-US", categoryID: 1, nextReviewAt: now - 2),
            entry(id: 2, language: "en-US", categoryID: 9, nextReviewAt: now - 1)
        ]))
        let state = ReviewState(store: store, speak: { _, _ in }, now: { self.now })
        await prepareReviewSession(state: state, entryLanguage: .english, categoryID: 1)

        let entries = try await store.snapshot().entries
        let categoryEntry = try XCTUnwrap(entries.first(where: { $0.id == 2 }))
        let olderRequest = try XCTUnwrap(state.registerCategorySelection(9))
        let latestRequest = state.registerCategorySelection(1)

        XCTAssertNil(latestRequest)
        state.receiveCategoryResult(
            ReviewQueueBatch(entries: [categoryEntry], hasMore: false),
            for: olderRequest
        )

        XCTAssertEqual(state.selectedCategoryID, 1)
        XCTAssertEqual(state.lockedCategoryID, 1)
        XCTAssertEqual(state.currentEntry?.id, 1)
    }

    @MainActor
    func testDirectCategoryChangeCannotMutateLockedSession() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, language: "en-US", categoryID: 1, nextReviewAt: now - 2),
            entry(id: 2, language: "en-US", categoryID: 9, nextReviewAt: now - 1)
        ]))
        let state = ReviewState(store: store, speak: { _, _ in }, now: { self.now })
        state.selectedLanguage = .english
        state.selectedCategoryID = 1
        await state.start()
        let currentID = try XCTUnwrap(state.currentEntry?.id)

        state.categoryChanged(9)

        XCTAssertEqual(state.lockedLanguage, .english)
        XCTAssertEqual(state.lockedCategoryID, 1)
        XCTAssertEqual(state.selectedCategoryID, 1)
        XCTAssertEqual(state.currentEntry?.id, currentID)
    }

    @MainActor
    func testReviewEntrySameLanguageAndCategoryKeepsCurrentSession() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, language: "en-US", categoryID: 1, nextReviewAt: now - 2),
            entry(id: 2, language: "en-US", categoryID: 1, nextReviewAt: now - 1)
        ]))
        let state = ReviewState(store: store, speak: { _, _ in }, now: { self.now })

        await prepareReviewSession(state: state, entryLanguage: .english, categoryID: 1)
        await state.grade(.good)
        let index = state.currentIndex
        let entryID = state.currentEntry?.id

        await prepareReviewSession(state: state, entryLanguage: .english, categoryID: 1)
        XCTAssertEqual(state.currentIndex, index)
        XCTAssertEqual(state.currentEntry?.id, entryID)
    }

    @MainActor
    func testBlindRevealAndReplayCountOnlySuccessfulPlayback() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [entry(id: 1, nextReviewAt: now - 1)]))
        var calls = 0
        var capturedLanguage: SupportedLanguage?
        let state = ReviewState(store: store, speak: { _, language in
            calls += 1
            capturedLanguage = language
        }, now: { self.now })
        state.selectedLanguage = .english
        await state.start()
        XCTAssertFalse(state.isRevealed)
        XCTAssertEqual(state.replayCount, 0)
        state.selectedLanguage = .spanish
        await state.playCurrent()
        XCTAssertEqual(state.replayCount, 0)
        await state.playCurrent()
        XCTAssertEqual(state.replayCount, 1)
        await state.playCurrent()
        XCTAssertEqual(state.replayCount, 2)
        XCTAssertEqual(capturedLanguage, .english)
        state.reveal()
        XCTAssertTrue(state.isRevealed)
        await state.grade(.good)
        let replayCount = try await store.snapshot().reviewLogs.last?.replayCount
        XCTAssertEqual(replayCount, 2)
    }

    @MainActor
    func testTTSFailureDoesNotIncrementReplayCount() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [entry(id: 1, nextReviewAt: now - 1)]))
        let state = ReviewState(store: store, speak: { _, _ in throw TestError.failure }, now: { self.now })
        state.selectedLanguage = .english
        await state.start()
        await state.playCurrent()
        XCTAssertEqual(state.replayCount, 0)
        XCTAssertEqual(state.warningMessage, AppStrings.text("朗读失败"))
    }

    @MainActor
    func testForgotAutoPlaysAfterAtomicSaveWithoutCountingAsReplay() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, nextReviewAt: now - 1),
            entry(id: 2, nextReviewAt: now - 2),
        ]))
        var playback: [String] = []
        var logCountsAtPlayback: [Int] = []
        let state = ReviewState(store: store, speak: { text, _ in
            playback.append(text)
            logCountsAtPlayback.append(try await store.snapshot().reviewLogs.count)
        }, now: { self.now })
        state.selectedLanguage = .english
        await state.start()
        let firstID = try XCTUnwrap(state.currentEntry?.id)

        await state.grade(.forgot)

        XCTAssertEqual(playback, ["entry-\(firstID)"])
        XCTAssertEqual(logCountsAtPlayback, [1])
        XCTAssertTrue(state.isRevealed)
        XCTAssertEqual(state.replayCount, 0)
    }

    @MainActor
    func testGoodAutoAdvancesAndPlaysNextEntryWithoutCountingAsReplay() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, nextReviewAt: now - 1),
            entry(id: 2, nextReviewAt: now - 2),
        ]))
        var playback: [String] = []
        let state = ReviewState(store: store, speak: { text, _ in
            playback.append(text)
        }, now: { self.now })
        state.selectedLanguage = .english
        await state.start()
        let firstID = try XCTUnwrap(state.currentEntry?.id)

        await state.grade(.good)

        let nextID = try XCTUnwrap(state.currentEntry?.id)
        XCTAssertNotEqual(nextID, firstID)
        XCTAssertEqual(playback, ["entry-\(nextID)"])
        XCTAssertEqual(state.replayCount, 0)
        let snapshot = try await store.snapshot()
        XCTAssertEqual(snapshot.reviewLogs.count, 1)
    }

    @MainActor
    func testGoodSetsNextReviewToastMessage() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, nextReviewAt: now - 1),
            entry(id: 2, nextReviewAt: now - 2),
        ]))
        let state = ReviewState(store: store, speak: { _, _ in }, now: { self.now })
        state.selectedLanguage = .english
        await state.start()

        await state.grade(.good)
        let firstRevision = state.statusMessageRevision
        await state.grade(.good)

        XCTAssertEqual(state.statusMessage, String(localized: "\(4)小时后再见"))
        XCTAssertEqual(state.statusMessageRevision, firstRevision + 1)
    }

    @MainActor
    func testAutomaticPlaybackFailureDoesNotRollbackSavedReviewOrAdvance() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, nextReviewAt: now - 1),
            entry(id: 2, nextReviewAt: now - 2),
        ]))
        let state = ReviewState(store: store, speak: { _, _ in throw TestError.failure }, now: { self.now })
        state.selectedLanguage = .english
        await state.start()
        let firstID = try XCTUnwrap(state.currentEntry?.id)

        await state.grade(.good)

        XCTAssertNotEqual(state.currentEntry?.id, firstID)
        let snapshot = try await store.snapshot()
        XCTAssertEqual(snapshot.reviewLogs.count, 1)
        XCTAssertEqual(state.warningMessage, AppStrings.text("朗读失败"))
    }

    func testReviewQueueHasMoreExcludesAnAdditionalEightHourSweepEntryWhenCoreIsFull() async throws {
        let store = try makeStore()
        let hour: Int64 = 60 * 60 * 1000
        let due = (1...20).map { entry(id: Int64($0), nextReviewAt: now - Int64($0)) }
        let sweep = entry(id: 21, nextReviewAt: now + 7 * hour, currentInterval: 12 * hour)
        try await store.restoreBackup(payload(entries: due + [sweep]))

        let batch = try await store.reviewQueue(language: .english, now: now, limit: 20)

        XCTAssertEqual(batch.entries.count, 20)
        XCTAssertFalse(batch.hasMore)
        XCTAssertTrue(batch.entries.contains(where: { $0.id == 20 }))
        XCTAssertFalse(batch.entries.contains(where: { $0.id == 21 }))
    }

    func testDuplicateReinforcementKeepsCompletionDerivedFromFormalReviews() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, nextReviewAt: now - 1, currentInterval: 7 * 24 * 60 * 60 * 1000,
                  totalReviews: 9, correctReviews: 6, maxLevelReached: 4)
        ]))

        _ = try await store.saveEntry(
            AddEntryInput(language: .english, categoryID: 1, text: "entry-1", translation: "updated"),
            now: now
        )

        let updated = try await store.snapshot().entries.first(where: { $0.id == 1 })
        XCTAssertFalse(updated?.isMastered == true)
    }

    func testFiniteOrdinaryReviewQueueMatchesPolicyBeyondProbeLimit() async throws {
        let store = try makeStore()
        let day: Int64 = 24 * 60 * 60 * 1000
        var entries: [BackupEntryDTO] = []
        for id in 1...21 {
            entries.append(entry(
                id: Int64(id),
                nextReviewAt: now - Int64(id),
                currentInterval: id == 1 ? 0 : day,
                totalReviews: id == 1 ? 0 : 2,
                lastGrade: id == 1 ? nil : 1,
                lastReviewedAt: now - 1
            ))
        }
        entries.append(entry(
            id: 22,
            nextReviewAt: now - 22,
            currentInterval: 3 * day,
            totalReviews: 3,
            correctReviews: 3,
            lastGrade: 1,
            lastReviewedAt: now + 1
        ))
        entries.append(contentsOf: [
            entry(id: 23, nextReviewAt: now - 23, mastered: true),
            entry(id: 24, language: "es-ES", nextReviewAt: now - 24),
            entry(id: 25, categoryID: 9, nextReviewAt: now - 25)
        ])
        try await store.restoreBackup(payload(entries: entries))

        let snapshot = try await store.snapshot()
        let expected = ReviewQueuePolicy.buildQueue(
            candidates: snapshot.entries.map(candidate),
            language: .english,
            categoryID: 1,
            now: now,
            batchSize: 21
        )
        let batch = try await store.reviewQueue(language: .english, categoryID: 1, now: now, limit: 20)

        XCTAssertEqual(expected.count, 21)
        XCTAssertEqual(batch.entries.map(\.id), expected.prefix(20).map(\.id))
        XCTAssertTrue(batch.hasMore)
        XCTAssertEqual(batch.entries.count, Set(batch.entries.map(\.id)).count)
        let excludedIDs: Set<Int64> = [23, 24, 25]
        XCTAssertTrue(batch.entries.allSatisfy { !excludedIDs.contains($0.id) })
    }

    func testFiniteRecoveryReviewQueueMatchesPolicyBeyondProbeLimit() async throws {
        let store = try makeStore()
        let day: Int64 = 24 * 60 * 60 * 1000
        var entries: [BackupEntryDTO] = []
        for id in 1...22 {
            entries.append(entry(
                id: Int64(id),
                nextReviewAt: now - Int64(id),
                currentInterval: 3 * day,
                totalReviews: 3,
                correctReviews: 3,
                lastGrade: 3,
                lastReviewedAt: id == 22 ? 0 : now - day
            ))
        }
        try await store.restoreBackup(payload(entries: entries))

        let snapshot = try await store.snapshot()
        let expected = ReviewQueuePolicy.buildQueue(
            candidates: snapshot.entries.map(candidate),
            language: .english,
            categoryID: 1,
            now: now,
            batchSize: 21
        )
        let batch = try await store.reviewQueue(language: .english, categoryID: 1, now: now, limit: 20)

        XCTAssertEqual(expected.count, 21)
        XCTAssertEqual(batch.entries.map(\.id), expected.prefix(20).map(\.id))
        XCTAssertTrue(batch.hasMore)
        XCTAssertEqual(batch.entries.count, 20)
        XCTAssertEqual(batch.entries.count, Set(batch.entries.map(\.id)).count)
        XCTAssertEqual(batch.entries.first?.id, 1)
        XCTAssertFalse(batch.entries.contains(where: { $0.id == 22 }))
    }

    func testReviewDueCountsUseDatabaseScopeWithoutSweepEntries() async throws {
        let store = try makeStore()
        let hour: Int64 = 60 * 60 * 1000
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, categoryID: 1, nextReviewAt: now - 1),
            entry(id: 2, categoryID: 9, nextReviewAt: now - 2),
            entry(id: 3, categoryID: 1, nextReviewAt: now - 3, mastered: true),
            entry(id: 4, categoryID: 1, nextReviewAt: now + hour),
            entry(id: 5, language: "es-ES", categoryID: 1, nextReviewAt: now - 5)
        ]))

        let counts = try await store.reviewDueCounts(language: .english, now: now)

        XCTAssertEqual(counts.all, 2)
        XCTAssertEqual(counts.byCategory[1], 1)
        XCTAssertEqual(counts.byCategory[9], 1)
    }

    @MainActor
    func testReviewStateLoadsAndRefreshesDatabaseDueCounts() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, categoryID: 1, nextReviewAt: now - 1),
            entry(id: 2, categoryID: 9, nextReviewAt: now - 2)
        ]))
        let state = ReviewState(store: store, speak: { _, _ in }, now: { self.now })
        state.selectedLanguage = .english

        await state.start()

        XCTAssertEqual(state.dueCount, 2)
        XCTAssertEqual(state.categoryDueCounts[1], 1)
        await state.grade(.good)
        XCTAssertEqual(state.dueCount, 1)
    }

    @MainActor
    func testForgotAndFuzzyStayRevealedGoodAdvancesAndLogCarriesRevealReplay() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, nextReviewAt: now - 1),
            entry(id: 2, nextReviewAt: now - 2),
            entry(id: 3, nextReviewAt: now - 3),
        ]))
        let state = ReviewState(store: store, speak: { _, _ in }, now: { self.now })
        state.selectedLanguage = .english
        await state.start()
        let firstID = try XCTUnwrap(state.currentEntry?.id)
        state.reveal()
        await state.grade(.forgot)
        XCTAssertEqual(state.currentEntry?.id, firstID)
        XCTAssertTrue(state.isRevealed)
        XCTAssertNotNil(state.lastReviewResult)
        await state.next()
        let secondID = try XCTUnwrap(state.currentEntry?.id)
        XCTAssertNotEqual(secondID, firstID)
        await state.grade(.fuzzy)
        XCTAssertEqual(state.currentEntry?.id, secondID)
        await state.grade(.fuzzy)
        let duplicateGradeLogs = try await store.snapshot().reviewLogs.count
        XCTAssertEqual(duplicateGradeLogs, 2)
        await state.next()
        XCTAssertNotEqual(state.currentEntry?.id, secondID)
        await state.grade(.good)
        XCTAssertNotEqual(state.currentEntry?.id, secondID)
        XCTAssertNotNil(state.lastReviewResult)
        let logs = try await store.snapshot().reviewLogs
        XCTAssertEqual(logs.count, 3)
        XCTAssertEqual(logs.map(\.isRevealed), [true, false, false])
    }

    @MainActor
    func testSubmitFailurePreservesCardAndRetryWritesOneLog() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [entry(id: 1, nextReviewAt: now - 1)]))
        let state = ReviewState(store: store, speak: { _, _ in }, now: { self.now })
        state.selectedLanguage = .english
        await state.start()
        let id = try XCTUnwrap(state.currentEntry?.id)
        state.failurePoint = .afterEntryUpdate
        await state.grade(.good)
        XCTAssertEqual(state.currentEntry?.id, id)
        XCTAssertNotNil(state.errorMessage)
        let failedLogs = try await store.snapshot().reviewLogs.count
        XCTAssertEqual(failedLogs, 0)
        state.failurePoint = nil
        await state.grade(.good)
        let retriedLogs = try await store.snapshot().reviewLogs.count
        XCTAssertEqual(retriedLogs, 1)
    }

    @MainActor
    func testEditCurrentAllowsCategoryButPreservesAlgorithmFieldsAndQueuePosition() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, nextReviewAt: now - 1, currentInterval: 2 * 60 * 60 * 1000,
                  mastered: false, totalReviews: 4, correctReviews: 2, maxLevelReached: 3, lastGrade: 2,
                  lastReviewedAt: now - 100),
            entry(id: 2, nextReviewAt: now - 2)
        ]))
        let state = ReviewState(store: store, speak: { _, _ in }, now: { self.now })
        state.selectedLanguage = .english
        await state.start()
        let before = try XCTUnwrap(state.currentEntry)

        let saved = await state.editCurrent(
            text: "edited text",
            translation: "edited translation",
            phonetic: "edited phonetic",
            notes: "edited notes",
            categoryID: 9
        )

        XCTAssertTrue(saved)
        XCTAssertEqual(state.currentIndex, 0)
        XCTAssertEqual(state.currentEntry?.id, before.id)
        XCTAssertEqual(state.currentEntry?.categoryID, 9)
        XCTAssertEqual(state.currentEntry?.text, "edited text")
        XCTAssertEqual(state.currentEntry?.currentInterval, before.currentInterval)
        XCTAssertEqual(state.currentEntry?.totalReviews, before.totalReviews)
        XCTAssertEqual(state.currentEntry?.isMastered, before.isMastered)
        let stored = try await store.snapshot().entries.first(where: { $0.id == before.id })
        XCTAssertEqual(stored?.categoryID, 9)
        XCTAssertEqual(stored?.currentInterval, before.currentInterval)
        XCTAssertEqual(stored?.maxLevelReached, before.maxLevelReached)
    }

    @MainActor
    func testEditCurrentClearsNotesAndPhonetic() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [entry(id: 1, nextReviewAt: now - 1)]))
        let state = ReviewState(store: store, speak: { _, _ in }, now: { self.now })
        state.selectedLanguage = .english
        await state.start()

        let populated = await state.editCurrent(
            text: "entry-1",
            translation: "translation-1",
            phonetic: "/entry/",
            notes: "saved note",
            categoryID: 1
        )
        XCTAssertTrue(populated)

        let cleared = await state.editCurrent(
            text: "entry-1",
            translation: "translation-1",
            phonetic: "",
            notes: "",
            categoryID: 1
        )

        XCTAssertTrue(cleared)
        XCTAssertEqual(state.currentEntry?.phonetic, "")
        XCTAssertEqual(state.currentEntry?.notes, "")
        let stored = try await store.snapshot().entries.first(where: { $0.id == 1 })
        XCTAssertEqual(stored?.phonetic, "")
        XCTAssertEqual(stored?.notes, "")
    }

    @MainActor
    func testEditFailureKeepsCurrentEntryAndShowsError() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [entry(id: 1, nextReviewAt: now - 1)]))
        let state = ReviewState(store: store, speak: { _, _ in }, now: { self.now })
        state.selectedLanguage = .english
        await state.start()
        state.failurePoint = .afterEntryEdit

        let saved = await state.editCurrent(text: "draft", translation: "translation", phonetic: "", notes: "", categoryID: 1)

        XCTAssertFalse(saved)
        XCTAssertEqual(state.currentEntry?.text, "entry-1")
        XCTAssertNotNil(state.errorMessage)
    }

    @MainActor
    func testDeleteCurrentAtomicallyRemovesLogsAndAdjustsQueue() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, nextReviewAt: now - 1),
            entry(id: 2, nextReviewAt: now - 2)
        ]))
        let state = ReviewState(store: store, speak: { _, _ in }, now: { self.now })
        state.selectedLanguage = .english
        await state.start()
        let firstID = try XCTUnwrap(state.currentEntry?.id)
        await state.grade(.forgot)
        await state.next()
        let secondID = try XCTUnwrap(state.currentEntry?.id)
        XCTAssertNotEqual(secondID, firstID)
        state.failurePoint = .afterEntryDelete

        let failedDelete = await state.deleteCurrent()
        XCTAssertFalse(failedDelete)
        XCTAssertEqual(state.currentEntry?.id, secondID)
        XCTAssertEqual(state.queue.count, 2)
        XCTAssertNotNil(state.errorMessage)

        state.failurePoint = nil
        let successfulDelete = await state.deleteCurrent()
        XCTAssertTrue(successfulDelete)
        XCTAssertEqual(state.queue.map(\.id), [firstID])
        XCTAssertEqual(state.currentIndex, 1)
        XCTAssertNil(state.currentEntry)
        XCTAssertEqual(state.completion, .allComplete)
        let snapshot = try await store.snapshot()
        XCTAssertEqual(snapshot.entries.map(\.id), [firstID])
        XCTAssertEqual(snapshot.reviewLogs.count, 1)
    }

    @MainActor
    func testDeletedReviewEntryCanBeUndoneIntoCurrentQueue() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [entry(id: 1, nextReviewAt: now - 1)]))
        let state = ReviewState(store: store, speak: { _, _ in }, now: { self.now })
        state.selectedLanguage = .english
        await state.start()

        let deletion = await state.deleteCurrentForUndo()
        XCTAssertNotNil(deletion)
        XCTAssertNil(state.currentEntry)

        let restored = await state.undoDelete(try XCTUnwrap(deletion))
        XCTAssertTrue(restored)
        XCTAssertEqual(state.currentEntry?.id, 1)
        XCTAssertEqual(state.queue.map(\.id), [1])
        let afterUndo = try await store.snapshot()
        XCTAssertEqual(afterUndo.entries.map(\.id), [1])
    }

    @MainActor
    func testEndingSessionClearsInMemoryQueueButKeepsSavedReview() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [entry(id: 1, nextReviewAt: now - 1)]))
        let state = ReviewState(store: store, speak: { _, _ in }, now: { self.now })
        state.selectedLanguage = .english
        await state.start()
        await state.grade(.good)

        state.endSession()

        XCTAssertNil(state.lockedLanguage)
        XCTAssertTrue(state.queue.isEmpty)
        XCTAssertNil(state.currentEntry)
        XCTAssertEqual(state.completion, .notStarted)
        let snapshot = try await store.snapshot()
        XCTAssertEqual(snapshot.reviewLogs.count, 1)
    }

    @MainActor
    func testEmptyRoundCompletionAndContinueLockedDistinguishHasMore() async throws {
        let emptyStore = try makeStore()
        try await emptyStore.restoreBackup(payload(entries: [entry(id: 99, nextReviewAt: now - 1, mastered: true)]))
        let empty = ReviewState(store: emptyStore, speak: { _, _ in }, now: { self.now })
        empty.selectedLanguage = .english
        await empty.start()
        XCTAssertEqual(empty.completion, .initialEmpty)
        empty.endSession()
        XCTAssertEqual(empty.completion, .notStarted)
        XCTAssertNil(empty.lockedLanguage)
        XCTAssertNil(empty.selectedLanguage)

        let store = try makeStore()
        try await store.restoreBackup(payload(entries: (1...21).map { entry(id: Int64($0), nextReviewAt: now - Int64($0)) }))
        let state = ReviewState(store: store, speak: { _, _ in }, now: { self.now }, batchSize: 20)
        state.selectedLanguage = .english
        await state.start()
        for _ in 0..<20 {
            await state.grade(.good)
        }
        XCTAssertEqual(state.completion, .roundCompleteHasMore)
        state.selectedLanguage = .spanish
        state.selectedCategoryID = 9
        await state.continueLocked()
        XCTAssertEqual(state.lockedLanguage, .english)
        XCTAssertNil(state.lockedCategoryID)
        XCTAssertEqual(state.currentEntry?.id, 21)
        state.endSession()
        XCTAssertEqual(state.completion, .notStarted)
        XCTAssertNil(state.lockedLanguage)
    }

    @MainActor
    func testRadioUsesLanguageAndCategoryScopeIncludesFutureAndMasteredWithoutWrites() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, language: "en-US", categoryID: 1, nextReviewAt: now - 1),
            entry(id: 2, language: "en-US", categoryID: 1, nextReviewAt: now + 86_400_000, mastered: true),
            entry(id: 3, language: "en-US", categoryID: 9, nextReviewAt: now - 1),
            entry(id: 4, language: "es-ES", categoryID: 1, nextReviewAt: now - 1)
        ]))
        let before = try await store.snapshot()
        let state = ReviewState(store: store, speak: { _, _ in }, now: { self.now })
        state.selectedLanguage = .english
        state.selectedCategoryID = 1
        await state.start()
        let dailyID = try XCTUnwrap(state.currentEntry?.id)
        state.reveal()
        let dailyIndex = state.currentIndex

        await state.setMode(.radio)

        XCTAssertEqual(state.mode, .radio)
        XCTAssertEqual(Set(state.radioQueue.map(\.id)), Set<Int64>([1, 2]))
        XCTAssertTrue(state.radioQueue.contains(where: { $0.isMastered }))
        XCTAssertTrue(state.radioQueue.contains(where: { $0.nextReviewAt > now }))
        XCTAssertEqual(state.radioAllCount, 3)
        XCTAssertEqual(state.radioCategoryCounts[1], 2)
        XCTAssertEqual(state.radioCategoryCounts[9], 1)
        let after = try await store.snapshot()
        XCTAssertEqual(before, after)

        await state.setMode(.daily)
        XCTAssertEqual(state.mode, .daily)
        XCTAssertEqual(state.currentEntry?.id, dailyID)
        XCTAssertEqual(state.currentIndex, dailyIndex)
        XCTAssertTrue(state.isRevealed)
    }

    @MainActor
    func testRadioAllCategoryPassesNilAndStillFiltersToLockedLanguage() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, language: "en-US", categoryID: 1, nextReviewAt: now - 1),
            entry(id: 2, language: "en-US", categoryID: 9, nextReviewAt: now + 1),
            entry(id: 3, language: "es-ES", categoryID: 1, nextReviewAt: now - 1)
        ]))
        let before = try await store.snapshot()
        let state = ReviewState(store: store, speak: { _, _ in }, now: { self.now })
        state.selectedLanguage = .english
        state.selectedCategoryID = 1
        await state.start()
        await state.setMode(.radio)
        await state.setRadioCategory(nil)

        XCTAssertEqual(Set(state.radioQueue.map(\.id)), Set<Int64>([1, 2]))
        XCTAssertTrue(state.radioQueue.allSatisfy { $0.targetLanguageCode == SupportedLanguage.english.code })
        let after = try await store.snapshot()
        XCTAssertEqual(after, before)
    }

    @MainActor
    func testRadioCategoryChangeKeepsDailyScopeAndRadioScopeConsistent() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, categoryID: 1, nextReviewAt: now - 1),
            entry(id: 2, categoryID: 9, nextReviewAt: now - 2)
        ]))
        let state = ReviewState(store: store, speak: { _, _ in }, now: { self.now })
        state.selectedLanguage = .english
        state.selectedCategoryID = 1
        await state.start()
        await state.setMode(.radio)
        await state.setRadioCategory(9)

        XCTAssertEqual(state.selectedCategoryID, 9)
        XCTAssertEqual(state.lockedCategoryID, 9)
        XCTAssertEqual(state.queue.map(\.id), [2])
        XCTAssertEqual(state.radioQueue.map(\.categoryID), [9])
    }

    @MainActor
    func testRadioPersistsHeardIDsAcrossStateInstancesWithoutCrossScopeMixing() async throws {
        let defaults = UserDefaults(suiteName: "PhraseEcho-Radio-\(UUID().uuidString)")!
        let preferences = AppPreferences(userDefaults: defaults)
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, categoryID: 1, nextReviewAt: now - 1),
            entry(id: 2, categoryID: 1, nextReviewAt: now - 2),
            entry(id: 3, categoryID: 9, nextReviewAt: now - 3)
        ]))
        var starts: [SpeechPlaybackStartCompletion] = []
        var completions: [CheckedContinuation<Void, Never>] = []
        let state = ReviewState(
            store: store,
            speak: { _, _ in },
            speakAndWait: { _, _, playbackStart in
                starts.append(playbackStart)
                await withCheckedContinuation { continuation in completions.append(continuation) }
            },
            radioDelay: { _ in },
            preferences: preferences,
            now: { self.now }
        )
        state.selectedLanguage = .english
        state.selectedCategoryID = 1
        await state.start()
        await state.setMode(.radio)
        let heardID = try XCTUnwrap(state.radioCurrentEntry?.id)
        state.startRadio()
        await Task.yield()
        XCTAssertTrue(preferences.radioHeardEntryIDs(language: .english, categoryID: 1).isEmpty)
        starts.removeFirst().succeed()
        await Task.yield()
        XCTAssertEqual(preferences.radioHeardEntryIDs(language: .english, categoryID: 1), Set([heardID]))
        state.stopRadio()
        completions.forEach { $0.resume() }

        let restored = ReviewState(store: store, speak: { _, _ in }, preferences: preferences, now: { self.now })
        restored.selectedLanguage = .english
        restored.selectedCategoryID = 1
        await restored.start()
        await restored.setMode(.radio)
        XCTAssertNotEqual(restored.radioCurrentEntry?.id, heardID)

        let otherCategory = ReviewState(store: store, speak: { _, _ in }, preferences: preferences, now: { self.now })
        otherCategory.selectedLanguage = .english
        otherCategory.selectedCategoryID = 9
        await otherCategory.start()
        await otherCategory.setMode(.radio)
        XCTAssertEqual(otherCategory.radioCurrentEntry?.id, 3)
    }

    @MainActor
    func testRadioResetsAnExhaustedRoundAndIgnoresDeletedIDs() async throws {
        let defaults = UserDefaults(suiteName: "PhraseEcho-Radio-\(UUID().uuidString)")!
        let preferences = AppPreferences(userDefaults: defaults)
        preferences.setRadioHeardEntryIDs([1, 999], language: .english, categoryID: nil)
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [entry(id: 1, nextReviewAt: now - 1), entry(id: 2, nextReviewAt: now - 2)]))
        let state = ReviewState(store: store, speak: { _, _ in }, preferences: preferences, now: { self.now })
        state.selectedLanguage = .english
        await state.start()
        await state.setMode(.radio)

        XCTAssertEqual(preferences.radioHeardEntryIDs(language: .english, categoryID: nil), Set<Int64>([1]))
        XCTAssertEqual(state.radioCurrentEntry?.id, 2)

        preferences.setRadioHeardEntryIDs([1, 2], language: .english, categoryID: nil)
        let nextState = ReviewState(store: store, speak: { _, _ in }, preferences: preferences, now: { self.now })
        nextState.selectedLanguage = .english
        await nextState.start()
        await nextState.setMode(.radio)
        XCTAssertTrue([1, 2].contains(nextState.radioCurrentEntry?.id ?? 0))
        XCTAssertTrue(preferences.radioHeardEntryIDs(language: .english, categoryID: nil).isEmpty)
    }

    @MainActor
    func testRadioNewRoundDoesNotImmediatelyRepeatPreviousEntry() async throws {
        let defaults = UserDefaults(suiteName: "PhraseEcho-Radio-\(UUID().uuidString)")!
        let preferences = AppPreferences(userDefaults: defaults)
        preferences.setRadioHeardEntryIDs([1], language: .english, categoryID: nil)
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, nextReviewAt: now - 1),
            entry(id: 2, nextReviewAt: now - 2),
        ]))
        var completions: [CheckedContinuation<Void, Never>] = []
        let state = ReviewState(
            store: store,
            speak: { _, _ in },
            speakAndWait: { _, _, playbackStart in
                playbackStart.succeed()
                await withCheckedContinuation { continuation in
                    completions.append(continuation)
                }
            },
            radioDelay: { _ in },
            preferences: preferences,
            now: { self.now }
        )
        state.selectedLanguage = .english
        await state.start()
        await state.setMode(.radio)
        XCTAssertEqual(state.radioCurrentEntry?.id, 2)

        state.startRadio()
        await Task.yield()
        completions.removeFirst().resume()
        for _ in 0..<3 { await Task.yield() }
        completions.removeFirst().resume()
        for _ in 0..<3 { await Task.yield() }

        XCTAssertEqual(state.radioCurrentEntry?.id, 1)
        state.stopRadio()
        completions.forEach { $0.resume() }
    }

    @MainActor
    func testRadioFailureDoesNotPersistHeardID() async throws {
        let defaults = UserDefaults(suiteName: "PhraseEcho-Radio-\(UUID().uuidString)")!
        let preferences = AppPreferences(userDefaults: defaults)
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [entry(id: 7, nextReviewAt: now - 1)]))
        let state = ReviewState(
            store: store,
            speak: { _, _ in },
            speakAndWait: { _, _, _ in throw TestError.failure },
            radioDelay: { _ in },
            preferences: preferences,
            now: { self.now }
        )
        state.selectedLanguage = .english
        await state.start()
        await state.setMode(.radio)
        state.startRadio()
        for _ in 0..<4 { await Task.yield() }

        XCTAssertFalse(state.radioIsPlaying)
        XCTAssertTrue(preferences.radioHeardEntryIDs(language: .english, categoryID: nil).isEmpty)
    }

    @MainActor
    func testRadioStopsAfterEveryEntryFails() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [entry(id: 1, nextReviewAt: now - 1)]))
        let state = ReviewState(
            store: store,
            speak: { _, _ in },
            speakAndWait: { _, _, _ in throw TestError.failure },
            radioDelay: { _ in },
            now: { self.now }
        )
        state.selectedLanguage = .english
        await state.start()
        await state.setMode(.radio)
        state.startRadio()
        for _ in 0..<4 { await Task.yield() }

        XCTAssertFalse(state.radioIsPlaying)
        XCTAssertEqual(state.radioError, AppStrings.text("没有可播放的内容，连续听已停止"))
    }

    @MainActor
    func testRadioIgnoresOldCompletionAfterNextStopAndModeSwitch() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, nextReviewAt: now - 1), entry(id: 2, nextReviewAt: now - 2)
        ]))
        var completions: [CheckedContinuation<Void, Never>] = []
        let state = ReviewState(
            store: store,
            speak: { _, _ in },
            speakAndWait: { _, _, playbackStart in
                playbackStart.succeed()
                await withCheckedContinuation { continuation in completions.append(continuation) }
            },
            radioDelay: { _ in },
            now: { self.now }
        )
        state.selectedLanguage = .english
        await state.start()
        await state.setMode(.radio)
        state.startRadio()
        await Task.yield()
        XCTAssertEqual(completions.count, 1)

        state.radioNext()
        let nextIndex = state.radioIndex
        await Task.yield()
        XCTAssertEqual(completions.count, 2)
        completions.removeFirst().resume()
        await Task.yield()
        XCTAssertEqual(state.radioIndex, nextIndex)
        XCTAssertTrue(state.radioIsPlaying)

        await state.setMode(.daily)
        completions.removeFirst().resume()
        await Task.yield()
        XCTAssertEqual(state.mode, .daily)
        XCTAssertFalse(state.radioIsPlaying)
        XCTAssertEqual(state.radioIndex, nextIndex)
    }

    @MainActor
    func testRadioSpeaksEachEntryTwiceBeforeAdvancing() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [entry(id: 1, nextReviewAt: now - 1), entry(id: 2, nextReviewAt: now - 1)]))
        var calls: [String] = []
        var completions: [CheckedContinuation<Void, Never>] = []
        let state = ReviewState(
            store: store,
            speak: { _, _ in },
            speakAndWait: { text, _, playbackStart in
                calls.append(text)
                playbackStart.succeed()
                await withCheckedContinuation { continuation in
                    completions.append(continuation)
                }
            },
            radioDelay: { _ in },
            now: { self.now }
        )
        state.selectedLanguage = .english
        await state.start()
        await state.setMode(.radio)
        state.startRadio()
        await Task.yield()
        XCTAssertEqual(calls.count, 1)
        let firstID = state.radioIndex
        completions.removeFirst().resume()
        await Task.yield()
        XCTAssertEqual(calls.count, 2)
        XCTAssertEqual(state.radioIndex, firstID)
        completions.removeFirst().resume()
        await Task.yield()
        XCTAssertNotEqual(state.radioIndex, firstID)
        state.stopRadio()
        completions.forEach { $0.resume() }
    }

    @MainActor
    func testOldPlaybackCannotChangeNextCardOnSuccessOrFailure() async throws {
        for fails in [false, true] {
            let store = try makeStore()
            try await store.restoreBackup(payload(entries: [
                entry(id: 1, nextReviewAt: now - 2), entry(id: 2, nextReviewAt: now - 1)
            ]))
            var pending: CheckedContinuation<Void, Error>?
            let playbackStarted = expectation(description: "old playback started")
            var delayNextPlayback = true
            let state = ReviewState(store: store, speak: { _, _ in
                if delayNextPlayback {
                    delayNextPlayback = false
                    try await withCheckedThrowingContinuation {
                        pending = $0
                        playbackStarted.fulfill()
                    }
                }
            }, now: { self.now })
            state.selectedLanguage = .english
            await state.start()
            let firstID = state.currentEntry?.id
            let playback = Task { await state.playCurrent() }
            await fulfillment(of: [playbackStarted], timeout: 2)
            guard let completion = pending else { playback.cancel(); return }
            await state.grade(.good)
            XCTAssertNotEqual(state.currentEntry?.id, firstID)
            if fails { completion.resume(throwing: TestError.failure) }
            else { completion.resume() }
            await playback.value
            XCTAssertFalse(state.hasPlayedSuccessfully)
            XCTAssertEqual(state.replayCount, 0)
            XCTAssertNil(state.warningMessage)
            await state.playCurrent()
            XCTAssertTrue(state.hasPlayedSuccessfully)
            XCTAssertEqual(state.replayCount, 0)
        }
    }

    @MainActor
    func testOldPlaybackCannotChangeSameCardAfterExitAndRestart() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [entry(id: 1, nextReviewAt: now - 1)]))
        var pending: CheckedContinuation<Void, Never>?
        let playbackStarted = expectation(description: "playback before exit started")
        let state = ReviewState(store: store, speak: { _, _ in
            await withCheckedContinuation {
                pending = $0
                playbackStarted.fulfill()
            }
        }, now: { self.now })
        state.selectedLanguage = .english
        await state.start()
        let playback = Task { await state.playCurrent() }
        await fulfillment(of: [playbackStarted], timeout: 2)
        guard let completion = pending else { playback.cancel(); return }
        state.endSession()
        state.selectedLanguage = .english
        await state.start()
        completion.resume()
        await playback.value
        XCTAssertEqual(state.currentEntry?.id, 1)
        XCTAssertFalse(state.hasPlayedSuccessfully)
        XCTAssertEqual(state.replayCount, 0)
    }

    @MainActor
    func testOldDailyPlaybackIsIgnoredAfterModeSwitchAndReturn() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [entry(id: 1, nextReviewAt: now - 1)]))
        var pending: CheckedContinuation<Void, Never>?
        let playbackStarted = expectation(description: "daily playback started")
        let state = ReviewState(store: store, speak: { _, _ in
            await withCheckedContinuation {
                pending = $0
                playbackStarted.fulfill()
            }
        }, now: { self.now })
        state.selectedLanguage = .english
        await state.start()
        let playback = Task { await state.playCurrent() }
        await fulfillment(of: [playbackStarted], timeout: 2)
        guard let completion = pending else { playback.cancel(); return }
        await state.setMode(.radio)
        await state.setMode(.daily)
        completion.resume()
        await playback.value
        XCTAssertEqual(state.currentEntry?.id, 1)
        XCTAssertFalse(state.hasPlayedSuccessfully)
        XCTAssertEqual(state.replayCount, 0)
        XCTAssertNil(state.warningMessage)
    }

    @MainActor
    func testExitRequestedDuringSubmitClearsSessionOnSuccessAndFailure() async throws {
        for fails in [false, true] {
            let store = try makeStore()
            try await store.restoreBackup(payload(entries: [entry(id: 1, nextReviewAt: now - 1)]))
            var onNow: (() -> Void)?
            var spoken = 0
            let state = ReviewState(store: store, speak: { _, _ in spoken += 1 }, now: {
                let action = onNow
                onNow = nil
                action?()
                return self.now
            })
            state.selectedLanguage = .english
            await state.start()
            if fails { state.failurePoint = .afterEntryUpdate }
            // now is evaluated after the submission lock is acquired, before
            // the actor transaction starts: the exit overlaps the write.
            onNow = {
                XCTAssertTrue(state.isSubmitting)
                XCTAssertNil(state.registerCategorySelection(9))
                XCTAssertNil(state.selectedCategoryID)
                state.endSession()
            }
            await state.grade(.good)
            XCTAssertFalse(state.isSubmitting)
            XCTAssertNil(state.lockedLanguage)
            XCTAssertNil(state.currentEntry)
            XCTAssertTrue(state.queue.isEmpty)
            XCTAssertEqual(state.completion, .notStarted)
            XCTAssertNil(state.errorMessage)
            XCTAssertEqual(spoken, 0)
            let snapshot = try await store.snapshot()
            XCTAssertEqual(snapshot.reviewLogs.count, fails ? 0 : 1)
            XCTAssertEqual(snapshot.entries.first?.totalReviews, fails ? 0 : 1)
        }
    }

    @MainActor
    func testPendingCategoryBlocksSubmitDeleteAndModeUntilQueueIsApplied() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, nextReviewAt: now - 2), entry(id: 2, categoryID: 9, nextReviewAt: now - 1)
        ]))
        let state = ReviewState(store: store, speak: { _, _ in }, now: { self.now })
        state.selectedLanguage = .english
        await state.start()
        let originalID = state.currentEntry?.id
        let request = try XCTUnwrap(state.registerCategorySelection(9))
        XCTAssertTrue(state.isChangingQueue)
        await state.grade(.good)
        let deleted = await state.deleteCurrentForUndo()
        XCTAssertNil(deleted)
        await state.setMode(.radio)
        XCTAssertEqual(state.mode, .daily)
        XCTAssertEqual(state.currentEntry?.id, originalID)
        let before = try await store.snapshot()
        XCTAssertTrue(before.reviewLogs.isEmpty)
        XCTAssertEqual(before.entries.count, 2)
        let loaded = await state.loadCategory(request)
        XCTAssertTrue(loaded)
        XCTAssertFalse(state.isChangingQueue)
        XCTAssertEqual(state.currentEntry?.id, 2)
        await state.grade(.good)
        let after = try await store.snapshot()
        XCTAssertEqual(after.reviewLogs.count, 1)
    }

    @MainActor
    func testQueueResultAfterExitIsIgnoredAndNextStartCanLoad() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [entry(id: 1, nextReviewAt: now - 1)]))
        var onNow: (() -> Void)?
        let state = ReviewState(store: store, speak: { _, _ in }, now: {
            let action = onNow
            onNow = nil
            action?()
            return self.now
        })
        state.selectedLanguage = .english
        onNow = { state.endSession() }
        await state.start()
        XCTAssertNil(state.currentEntry)
        XCTAssertTrue(state.queue.isEmpty)
        XCTAssertFalse(state.isLoadingQueue)
        XCTAssertEqual(state.dueCount, 0)
        state.selectedLanguage = .english
        await state.start()
        XCTAssertEqual(state.currentEntry?.id, 1)
        XCTAssertFalse(state.isLoadingQueue)
    }

    @MainActor
    func testRetrainCompletedEntryResetsTo24hLevel2WithoutCoolingAndRequiresThreeGoodsToRecomplete() async throws {
        let store = try makeStore()
        let dayMs: Int64 = 24 * 60 * 60 * 1_000
        let baseNow = 100 * dayMs
        let completedDTO = BackupEntryDTO(
            id: 77,
            type: "SENTENCE",
            text: "Break a leg",
            translation: "祝你好运",
            notes: nil,
            categoryId: 1,
            tags: "[]",
            weight: 60,
            level: 3,
            streak: 4,
            nextReviewAt: 130 * dayMs,
            lastReviewedAt: 90 * dayMs,
            isMastered: true,
            totalReviews: 15,
            correctReviews: 11,
            createdAt: 10 * dayMs,
            updatedAt: 90 * dayMs,
            phonetic: nil,
            targetLanguageCode: "en-US",
            easinessFactor: 2.65,
            currentInterval: 30 * dayMs,
            maxLevelReached: 6,
            lastGrade: ReviewGrade.good.rawValue,
            directCapturedAt: 10 * dayMs
        )
        let priorLogs = [
            BackupReviewLogDTO(id: 1, entryId: 77, grade: 3, levelBefore: 1, levelAfter: 2, reviewedAt: 80 * dayMs, replayCount: 0, isRevealed: false, scheduledDueAt: 80 * dayMs),
            BackupReviewLogDTO(id: 2, entryId: 77, grade: 3, levelBefore: 2, levelAfter: 3, reviewedAt: 82 * dayMs, replayCount: 0, isRevealed: false, scheduledDueAt: 82 * dayMs),
            BackupReviewLogDTO(id: 3, entryId: 77, grade: 3, levelBefore: 3, levelAfter: 3, reviewedAt: 90 * dayMs, replayCount: 0, isRevealed: false, scheduledDueAt: 90 * dayMs)
        ]
        try await store.restoreBackup(payload(entries: [completedDTO], logs: priorLogs))

        // Wrong language, non-mastered, and missing entries reject without writing
        do {
            _ = try await store.retrainCompletedEntry(entryID: 77, language: .spanish, now: baseNow)
            XCTFail("Expected language mismatch")
        } catch let error as PhraseStoreError {
            XCTAssertEqual(error, .entryLanguageMismatch(77))
        }
        do {
            _ = try await store.retrainCompletedEntry(entryID: 999, language: .english, now: baseNow)
            XCTFail("Expected entryNotFound")
        } catch let error as PhraseStoreError {
            XCTAssertEqual(error, .entryNotFound(999))
        }

        // Retrain completed entry -> 24h, Level 2, no 30d cooling even with totalReviews=15 & level=3
        let retrained = try await store.retrainCompletedEntry(entryID: 77, language: .english, now: baseNow)
        XCTAssertFalse(retrained.isMastered)
        XCTAssertEqual(retrained.currentInterval, dayMs)
        XCTAssertEqual(retrained.nextReviewAt, baseNow + dayMs)
        XCTAssertEqual(retrained.level, 2)
        XCTAssertEqual(retrained.streak, 0)
        XCTAssertEqual(retrained.lastGrade, ReviewGrade.forgot.rawValue)
        XCTAssertEqual(retrained.lastReviewedAt, baseNow)
        XCTAssertEqual(retrained.totalReviews, 16)
        XCTAssertEqual(retrained.correctReviews, 11)
        XCTAssertEqual(retrained.easinessFactor, 2.65, accuracy: 0.0001)
        XCTAssertEqual(retrained.maxLevelReached, 6)
        XCTAssertEqual(retrained.directCapturedAt, 10 * dayMs)

        // Second retrain on now-unmastered entry rejects without writing a second log
        do {
            _ = try await store.retrainCompletedEntry(entryID: 77, language: .english, now: baseNow + 1_000)
            XCTFail("Expected entryNotMastered")
        } catch let error as PhraseStoreError {
            XCTAssertEqual(error, .entryNotMastered(77))
        }
        let snapshotAfterRetrain = try await store.snapshot()
        XCTAssertEqual(snapshotAfterRetrain.reviewLogs.count, 4)

        // +1d first Good does not complete; +4d second Good does not complete; +13d third Good completes
        let firstGood = try await store.submitReview(entryID: 77, grade: .good, now: baseNow + dayMs)
        XCTAssertFalse(firstGood.isMastered)
        XCTAssertEqual(firstGood.currentInterval, 3 * dayMs)

        let secondGood = try await store.submitReview(entryID: 77, grade: .good, now: baseNow + 4 * dayMs)
        XCTAssertFalse(secondGood.isMastered)
        XCTAssertEqual(secondGood.currentInterval, 9 * dayMs)

        let thirdGood = try await store.submitReview(entryID: 77, grade: .good, now: baseNow + 13 * dayMs)
        XCTAssertTrue(thirdGood.isMastered)
        XCTAssertEqual(thirdGood.currentInterval, 27 * dayMs)
    }

    @MainActor
    func testRadioPlayScopeAndRetrainUndoWindow() async throws {
        let defaults = UserDefaults(suiteName: "PhraseEcho-RadioScope-\(UUID().uuidString)")!
        let preferences = AppPreferences(userDefaults: defaults)
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            entry(id: 1, nextReviewAt: now - 1, mastered: false),
            entry(id: 2, nextReviewAt: now - 2, mastered: true),
        ]))

        let state = ReviewState(
            store: store,
            speak: { _, _ in },
            radioDelay: { _ in },
            preferences: preferences,
            now: { self.now }
        )
        state.selectedLanguage = .english
        await state.start()
        await state.setMode(.radio)
        XCTAssertEqual(state.radioScope, .all)
        XCTAssertEqual(state.radioTotal, 2)

        await state.setRadioScope(.completedOnly)
        XCTAssertEqual(preferences.reviewRadioScope, .completedOnly)
        XCTAssertEqual(state.radioTotal, 1)
        XCTAssertEqual(state.radioCurrentEntry?.id, 2)

        // Heard IDs in completedOnly do not pollute .all
        preferences.markRadioEntryHeard(2, language: .english, categoryID: nil, scope: .completedOnly)
        XCTAssertTrue(preferences.radioHeardEntryIDs(language: .english, categoryID: nil, scope: .all).isEmpty)
        XCTAssertEqual(preferences.radioHeardEntryIDs(language: .english, categoryID: nil, scope: .completedOnly), Set([2]))

        // Undo before flush writes nothing
        var holdUndo: CheckedContinuation<Void, Never>?
        let undoState = ReviewState(
            store: store,
            speak: { _, _ in },
            radioDelay: { _ in
                await withCheckedContinuation { continuation in
                    holdUndo = continuation
                }
            },
            preferences: preferences,
            now: { self.now }
        )
        undoState.selectedLanguage = .english
        await undoState.start()
        await undoState.setMode(.radio)
        XCTAssertEqual(undoState.radioCurrentEntry?.id, 2)

        undoState.requestRadioRetrain()
        XCTAssertEqual(undoState.pendingRetrainEntryID, 2)
        undoState.undoRadioRetrain()
        holdUndo?.resume()
        await Task.yield()
        XCTAssertNil(undoState.pendingRetrainEntryID)
        let unchanged = try await store.entry(entryID: 2, language: .english)
        XCTAssertTrue(unchanged.isMastered)

        // Flush commits retrain; switching to completedOnly afterwards shows empty state without fallback
        undoState.requestRadioRetrain()
        await undoState.flushPendingRetrain()
        let updated = try await store.entry(entryID: 2, language: .english)
        XCTAssertFalse(updated.isMastered)

        await undoState.setRadioScope(.all)
        await undoState.setRadioScope(.completedOnly)
        XCTAssertEqual(undoState.radioTotal, 0)
        XCTAssertNil(undoState.radioCurrentEntry)
    }

    private func makeStore() throws -> PhraseStore {
        let configuration = ModelConfiguration(isStoredInMemoryOnly: true, cloudKitDatabase: .none)
        let container = try ModelContainer(for: Category.self, Entry.self, ReviewLog.self, RadioExposure.self, configurations: configuration)
        return PhraseStore(modelContainer: container)
    }

    private func payload(entries: [BackupEntryDTO], logs: [BackupReviewLogDTO] = []) -> BackupPayload {
        BackupPayload(
            manifest: BackupManifest(formatVersion: 1, appVersion: "", createdAt: 1, categoryCount: 2, entryCount: entries.count, reviewLogCount: logs.count),
            categories: [
                BackupCategoryDTO(id: 1, name: "General", isDefault: 1, sortOrder: 0, createdAt: 1),
                BackupCategoryDTO(id: 9, name: "Travel", isDefault: 0, sortOrder: 1, createdAt: 1),
            ], entries: entries, reviewLogs: logs
        )
    }

    private func candidate(_ entry: EntrySnapshot) -> ReviewQueueCandidate {
        ReviewQueueCandidate(
            id: entry.id,
            languageCode: entry.targetLanguageCode,
            categoryID: entry.categoryID,
            nextReviewAt: entry.nextReviewAt,
            isMastered: entry.isMastered,
            totalReviews: entry.totalReviews,
            currentInterval: entry.currentInterval,
            lastGrade: entry.lastGrade.flatMap(ReviewGrade.init(rawValue:)),
            lastReviewedAt: entry.lastReviewedAt,
            maxLevelReached: entry.maxLevelReached,
            correctReviews: entry.correctReviews,
            easinessFactor: entry.easinessFactor,
            level: entry.level,
            directCapturedAt: entry.directCapturedAt
        )
    }

    private func entry(
        id: Int64,
        language: String = "en-US",
        categoryID: Int64 = 1,
        nextReviewAt: Int64,
        currentInterval: Int64 = 0,
        mastered: Bool = false,
        totalReviews: Int = 0,
        correctReviews: Int = 0,
        maxLevelReached: Int = 1,
        lastGrade: Int? = nil,
        lastReviewedAt: Int64 = 0,
        directCapturedAt: Int64? = nil
    ) -> BackupEntryDTO {
        BackupEntryDTO(id: id, type: "WORD", text: "entry-\(id)", translation: "translation-\(id)", notes: nil,
                       categoryId: categoryID, tags: "[]", weight: 50, level: 1, streak: 0,
                       nextReviewAt: nextReviewAt, lastReviewedAt: lastReviewedAt, isMastered: mastered,
                       totalReviews: totalReviews, correctReviews: correctReviews, createdAt: id, updatedAt: id, phonetic: nil,
                       targetLanguageCode: language, easinessFactor: 2.5, currentInterval: currentInterval,
                       maxLevelReached: maxLevelReached, lastGrade: lastGrade, directCapturedAt: directCapturedAt)
    }

    private enum TestError: Error { case failure }
}
