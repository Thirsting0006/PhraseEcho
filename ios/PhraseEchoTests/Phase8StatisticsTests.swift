import XCTest
import SwiftData
@testable import PhraseEcho

final class Phase8StatisticsTests: XCTestCase {
    private var calendar: Calendar {
        var value = Calendar(identifier: .gregorian)
        value.timeZone = TimeZone(secondsFromGMT: 0)!
        return value
    }

    private var now: Date {
        calendar.date(from: DateComponents(year: 2026, month: 8, day: 20, hour: 12))!
    }

    func testCompletionAccumulatorTreatsNullAsTransparentAndFuzzyAsBreak() {
        let hour: Int64 = 60 * 60 * 1_000
        let first = now.millisecondsSince1970 - 30 * hour
        // Statistics dating uses the 24h minimum evidence; online completion uses 7d.
        var accumulator = ReviewEngine.CompletionAccumulator(minimumSpan: ReviewEngine.completionEvidenceMinimumSpan)
        var online = ReviewEngine.CompletionAccumulator()
        online.add(grade: 3, reviewedAt: first, scheduledDueAt: first - hour)
        online.add(grade: 3, reviewedAt: first + 12 * hour, scheduledDueAt: first + 11 * hour)
        online.add(grade: 3, reviewedAt: first + 25 * hour, scheduledDueAt: first + 24 * hour)
        XCTAssertNil(online.summary().completionAtEnd)
        accumulator.add(grade: 3, reviewedAt: first, scheduledDueAt: first - hour)
        accumulator.add(grade: 1, reviewedAt: first + hour, scheduledDueAt: nil)
        accumulator.add(grade: 3, reviewedAt: first + 12 * hour, scheduledDueAt: first + 11 * hour)
        accumulator.add(grade: 3, reviewedAt: first + 20 * hour, scheduledDueAt: first + 19 * hour)
        XCTAssertNil(accumulator.summary().firstVerifiableCompletionAt)
        accumulator.add(grade: 3, reviewedAt: first + 25 * hour, scheduledDueAt: first + 24 * hour)
        XCTAssertEqual(accumulator.summary().firstVerifiableCompletionAt, first + 25 * hour)

        accumulator.add(grade: 2, reviewedAt: first + 26 * hour, scheduledDueAt: first + 25 * hour)
        XCTAssertEqual(accumulator.summary().trailingGoodCount, 0)
    }

    func testNearlyCompleteIsTrueAtExactlySevenDaysAfterTwoGoodLogs() {
        let hour: Int64 = 60 * 60 * 1_000
        let start = now.millisecondsSince1970 - 7 * 24 * hour
        var accumulator = ReviewEngine.CompletionAccumulator()
        accumulator.add(grade: 3, reviewedAt: start, scheduledDueAt: start - hour)
        accumulator.add(grade: 3, reviewedAt: start + hour, scheduledDueAt: start)
        XCTAssertTrue(ReviewEngine.isTrainingNearlyComplete(
            alreadyMastered: false,
            summary: accumulator.summary(),
            nowMs: now.millisecondsSince1970
        ))
        XCTAssertFalse(ReviewEngine.isTrainingNearlyComplete(
            alreadyMastered: false,
            summary: accumulator.summary(),
            nowMs: now.millisecondsSince1970 - 1
        ))

        // Earlier completion interrupted by retrain/Forgot does not block trailing near-complete run
        var retrained = ReviewEngine.CompletionAccumulator()
        retrained.add(grade: 3, reviewedAt: start - 20 * 24 * hour, scheduledDueAt: start - 20 * 24 * hour)
        retrained.add(grade: 3, reviewedAt: start - 18 * 24 * hour, scheduledDueAt: start - 18 * 24 * hour)
        retrained.add(grade: 3, reviewedAt: start - 10 * 24 * hour, scheduledDueAt: start - 10 * 24 * hour)
        retrained.add(grade: 1, reviewedAt: start - 5 * 24 * hour, scheduledDueAt: start - 5 * 24 * hour)
        retrained.add(grade: 3, reviewedAt: start, scheduledDueAt: start - hour)
        retrained.add(grade: 3, reviewedAt: start + 2 * 24 * hour, scheduledDueAt: start + 2 * 24 * hour)
        XCTAssertTrue(ReviewEngine.isTrainingNearlyComplete(
            alreadyMastered: false,
            summary: retrained.summary(),
            nowMs: now.millisecondsSince1970
        ))
    }

    func testStatisticsUsesFormalOpportunitiesFutureExclusionAndDistinctActivity() {
        let today = calendar.startOfDay(for: now).millisecondsSince1970
        let yesterday = today - 24 * 60 * 60 * 1_000
        let entries = [
            StatisticsEntryRaw(id: 1, isMastered: false, nextReviewAt: today - 1, directCapturedAt: today - 2 * 24 * 60 * 60 * 1_000),
            StatisticsEntryRaw(id: 2, isMastered: true, nextReviewAt: today + 1, directCapturedAt: today - 24 * 60 * 60 * 1_000),
            StatisticsEntryRaw(id: 3, isMastered: false, nextReviewAt: today + 1, directCapturedAt: now.millisecondsSince1970 + 1_000),
        ]
        let logs = [
            StatisticsLogRaw(id: 1, entryID: 1, grade: 3, reviewedAt: today + 1_000, scheduledDueAt: today),
            StatisticsLogRaw(id: 2, entryID: 1, grade: 1, reviewedAt: today + 2_000, scheduledDueAt: today + 1_000),
            StatisticsLogRaw(id: 3, entryID: 1, grade: 3, reviewedAt: today + 3_000, scheduledDueAt: nil),
            StatisticsLogRaw(id: 4, entryID: 2, grade: 3, reviewedAt: yesterday + 2_000, scheduledDueAt: yesterday),
            StatisticsLogRaw(id: 5, entryID: 2, grade: 3, reviewedAt: today + 24 * 60 * 60 * 1_000, scheduledDueAt: today),
        ]
        // Production's FetchDescriptor excludes future facts before the raw
        // handoff. Keep this fixture explicit now that the calculator is a
        // release single-pass cursor rather than a defensive sorter/filter.
        let productionLogs = logs.filter { $0.reviewedAt <= now.millisecondsSince1970 }
        let snapshot = StatisticsCalculator.snapshot(
            entries: entries,
            logs: productionLogs,
            formalEvidenceStart: today - 10 * 24 * 60 * 60 * 1_000,
            radioRows: [],
            currentlyTrainable: 1,
            scope: StatisticsScope(language: .english, categoryID: nil),
            categoryCounts: [],
            now: now,
            calendar: calendar
        )
        XCTAssertEqual(snapshot.library.total, 3)
        XCTAssertEqual(snapshot.today.completedOpportunities, 2)
        XCTAssertEqual(snapshot.today.good, 1)
        XCTAssertEqual(snapshot.today.forgot, 1)
        XCTAssertEqual(snapshot.today.currentlyTrainable, 1)
        XCTAssertEqual(snapshot.training30Days.distinctEntries, 2)
        XCTAssertEqual(snapshot.training30Days.daily.count, 30)
        XCTAssertEqual(snapshot.training30Days.daily.last?.count, 1)
        XCTAssertEqual(snapshot.recentPhrases.total, 2)
    }

    func testStoreStatisticsDoesNotUseFutureFormalLogAsEvidenceBoundary() async throws {
        let store = try makeStore()
        let base = now.millisecondsSince1970 - 10 * 24 * 60 * 60 * 1_000
        try await store.ensureDefaultCategory(now: base)
        _ = try await store.saveEntry(
            AddEntryInput(language: .english, categoryID: 1, text: "future boundary", translation: "future boundary"),
            now: base
        )

        let exported = try BackupCodec.decode(try await store.exportBackup(appVersion: "test", createdAt: base))
        let futureAt = now.millisecondsSince1970 + 24 * 60 * 60 * 1_000
        let futureLog = BackupReviewLogDTO(
            id: 900,
            entryId: exported.entries[0].id,
            grade: ReviewGrade.good.rawValue,
            levelBefore: 1,
            levelAfter: 2,
            reviewedAt: futureAt,
            replayCount: 0,
            isRevealed: true,
            scheduledDueAt: futureAt
        )
        let payload = BackupPayload(
            manifest: BackupManifest(
                formatVersion: exported.manifest.formatVersion,
                appVersion: exported.manifest.appVersion,
                createdAt: exported.manifest.createdAt,
                categoryCount: exported.categories.count,
                entryCount: exported.entries.count,
                reviewLogCount: exported.reviewLogs.count + 1
            ),
            categories: exported.categories,
            entries: exported.entries,
            reviewLogs: exported.reviewLogs + [futureLog]
        )
        try await store.restoreBackup(payload)

        let snapshot = try await store.statistics(language: .english, now: now, calendar: calendar)
        XCTAssertEqual(snapshot.today.completedOpportunities, 0)
        XCTAssertEqual(snapshot.training30Days.distinctEntries, 0)
        XCTAssertTrue(snapshot.training30Days.daily.allSatisfy { $0.count == 0 })
        XCTAssertNil(snapshot.addedCompleted.firstCompleteWindowEpochDay)
        XCTAssertTrue(snapshot.addedCompleted.daily.allSatisfy { !$0.isAvailable })
    }

    func testStoreStatisticsKeepsOnlyRelevantLegacyActivityAroundFormalBoundary() async throws {
        let store = try makeStore()
        let day: Int64 = 24 * 60 * 60 * 1_000
        let nowMs = now.millisecondsSince1970
        try await store.ensureDefaultCategory(now: nowMs - 20 * day)
        let formal = try await store.saveEntry(
            AddEntryInput(language: .english, categoryID: 1, text: "formal", translation: "formal"),
            now: nowMs - 20 * day
        )
        let legacyBefore = try await store.saveEntry(
            AddEntryInput(language: .english, categoryID: 1, text: "before", translation: "before"),
            now: nowMs - 20 * day + 1
        )
        let legacyAfter = try await store.saveEntry(
            AddEntryInput(language: .english, categoryID: 1, text: "after", translation: "after"),
            now: nowMs - 20 * day + 2
        )
        let exported = try BackupCodec.decode(try await store.exportBackup(appVersion: "test", createdAt: nowMs))
        let formalAt = nowMs - 10 * day
        let logs = [
            BackupReviewLogDTO(
                id: 901, entryId: formal.entry.id, grade: ReviewGrade.good.rawValue,
                levelBefore: 1, levelAfter: 2, reviewedAt: formalAt,
                replayCount: 0, isRevealed: false, scheduledDueAt: formalAt - 1
            ),
            BackupReviewLogDTO(
                id: 902, entryId: legacyBefore.entry.id, grade: ReviewGrade.fuzzy.rawValue,
                levelBefore: 1, levelAfter: 1, reviewedAt: nowMs - 15 * day,
                replayCount: 0, isRevealed: false, scheduledDueAt: nil
            ),
            BackupReviewLogDTO(
                id: 903, entryId: legacyAfter.entry.id, grade: ReviewGrade.fuzzy.rawValue,
                levelBefore: 1, levelAfter: 1, reviewedAt: nowMs - 5 * day,
                replayCount: 0, isRevealed: false, scheduledDueAt: nil
            ),
        ]
        let payload = BackupPayload(
            manifest: BackupManifest(
                formatVersion: exported.manifest.formatVersion,
                appVersion: exported.manifest.appVersion,
                createdAt: exported.manifest.createdAt,
                categoryCount: exported.categories.count,
                entryCount: exported.entries.count,
                reviewLogCount: logs.count
            ),
            categories: exported.categories,
            entries: exported.entries,
            reviewLogs: logs
        )
        try await store.restoreBackup(payload)

        let snapshot = try await store.statistics(language: .english, now: now, calendar: calendar)
        XCTAssertEqual(snapshot.training30Days.distinctEntries, 2)
        XCTAssertEqual(snapshot.training30Days.distinctEntriesLast7Days, 0)
        XCTAssertEqual(snapshot.training30Days.daily.reduce(0) { $0 + $1.count }, 2)
    }

    func testAddedCompletedHas56PointsAndUnavailableHistoryIsNotZeroEvidence() {
        let today = calendar.startOfDay(for: now).millisecondsSince1970
        let snapshot = StatisticsCalculator.snapshot(
            entries: [StatisticsEntryRaw(id: 1, isMastered: false, nextReviewAt: 0, directCapturedAt: today)],
            logs: [],
            formalEvidenceStart: nil,
            radioRows: [],
            currentlyTrainable: 1,
            scope: StatisticsScope(language: .english, categoryID: nil),
            categoryCounts: [],
            now: now,
            calendar: calendar
        )
        XCTAssertEqual(snapshot.addedCompleted.daily.count, 56)
        XCTAssertTrue(snapshot.addedCompleted.daily.allSatisfy { !$0.isAvailable })
    }

    func testStatisticsPreferenceIsIndependentFromReviewAndRestoreResetsIt() {
        let suite = "PhraseEcho-Stats-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let preferences = AppPreferences(userDefaults: defaults)
        preferences.reviewCategoryID = 9
        preferences.statisticsCategoryID = 4
        preferences.statisticsTrendPeriod = 30
        XCTAssertEqual(preferences.reviewCategoryID, 9)
        XCTAssertEqual(preferences.statisticsCategoryID, 4)
        XCTAssertEqual(preferences.statisticsTrendPeriod, 30)
        preferences.resetDataFiltersAfterRestore()
        XCTAssertNil(preferences.statisticsCategoryID)
        XCTAssertEqual(preferences.statisticsTrendPeriod, 7)
        XCTAssertNil(preferences.reviewCategoryID)
    }

    func testStoreStatisticsReadsRawModelsAndScopedRadioExposure() async throws {
        let store = try makeStore()
        try await store.ensureDefaultCategory(now: now.millisecondsSince1970 - 10_000)
        let saved = try await store.saveEntry(
            AddEntryInput(language: .english, categoryID: 1, text: "radio", translation: "radio"),
            now: now.millisecondsSince1970 - 10_000
        )
        try await store.recordRadioExposure(entryID: saved.entry.id, at: now.millisecondsSince1970)

        let snapshot = try await store.statistics(
            language: .english,
            now: now,
            calendar: calendar
        )
        XCTAssertEqual(snapshot.library.total, 1)
        XCTAssertEqual(snapshot.today.radioCount, 1)
        XCTAssertEqual(snapshot.training30Days.radioDistinctLast7Days, 1)
    }

    func testRadioExposureRequiresEntryRefreshesAndDoesNotSurviveDeleteUndoOrRestore() async throws {
        let store = try makeStore()
        let base = now.millisecondsSince1970 - 10_000
        try await store.ensureDefaultCategory(now: base)
        let first = try await store.saveEntry(
            AddEntryInput(language: .english, categoryID: 1, text: "first", translation: "first"),
            now: base
        )
        let second = try await store.saveEntry(
            AddEntryInput(language: .english, categoryID: 1, text: "second", translation: "second"),
            now: base + 1
        )

        try await store.recordRadioExposure(entryID: 999, at: base + 1)
        let missingExposure = try await store.radioExposure(entryID: 999)
        XCTAssertNil(missingExposure)
        try await store.recordRadioExposure(entryID: first.entry.id, at: base + 2)
        try await store.recordRadioExposure(entryID: first.entry.id, at: base + 3)
        let refreshedExposure = try await store.radioExposure(entryID: first.entry.id)
        XCTAssertEqual(refreshedExposure, base + 3)

        let deleted = try await store.deletedEntrySnapshot(entryID: first.entry.id)
        try await store.deleteEntry(entryID: first.entry.id)
        let deletedExposure = try await store.radioExposure(entryID: first.entry.id)
        XCTAssertNil(deletedExposure)
        // A late playback callback must not recreate an exposure for a deleted ID.
        try await store.recordRadioExposure(entryID: first.entry.id, at: base + 4)
        let staleCallbackExposure = try await store.radioExposure(entryID: first.entry.id)
        XCTAssertNil(staleCallbackExposure)
        try await store.restoreDeletedEntry(deleted)
        let undoExposure = try await store.radioExposure(entryID: first.entry.id)
        XCTAssertNil(undoExposure)

        try await store.recordRadioExposure(entryID: first.entry.id, at: base + 5)
        try await store.recordRadioExposure(entryID: second.entry.id, at: base + 5)
        try await store.deleteEntries(entryIDs: [first.entry.id, second.entry.id], language: .english)
        let batchFirstExposure = try await store.radioExposure(entryID: first.entry.id)
        let batchSecondExposure = try await store.radioExposure(entryID: second.entry.id)
        XCTAssertNil(batchFirstExposure)
        XCTAssertNil(batchSecondExposure)

        let replacement = try await store.saveEntry(
            AddEntryInput(language: .english, categoryID: 1, text: "replacement", translation: "replacement"),
            now: base + 6
        )
        try await store.recordRadioExposure(entryID: replacement.entry.id, at: base + 7)
        let backup = try BackupCodec.decode(try await store.exportBackup(appVersion: "test", createdAt: base + 8))
        try await store.restoreBackup(backup)
        let restoredExposure = try await store.radioExposure(entryID: replacement.entry.id)
        XCTAssertNil(restoredExposure)
    }

    private func makeStore() throws -> PhraseStore {
        let configuration = ModelConfiguration(isStoredInMemoryOnly: true, cloudKitDatabase: .none)
        return PhraseStore(modelContainer: try ModelContainer(
            for: Category.self, Entry.self, ReviewLog.self, RadioExposure.self,
            configurations: configuration
        ))
    }
}

private extension Date {
    var millisecondsSince1970: Int64 { Int64((timeIntervalSince1970 * 1_000).rounded()) }
}
