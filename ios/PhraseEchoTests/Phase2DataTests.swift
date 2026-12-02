import XCTest
import SwiftData
@testable import PhraseEcho

final class Phase2DataTests: XCTestCase {
    private let categoryGeneral = BackupCategoryDTO(id: 1, name: "General", isDefault: 1, sortOrder: 0, createdAt: 100)
    private let categoryTravel = BackupCategoryDTO(id: 9, name: "Travel", isDefault: 0, sortOrder: 7, createdAt: 101)

    private func entry(
        id: Int64,
        categoryID: Int64 = 1,
        language: String = "en-US",
        text: String? = nil,
        translation: String? = nil,
        tags: String = "[]",
        weight: Int = 50
    ) -> BackupEntryDTO {
        BackupEntryDTO(
            id: id,
            type: text?.contains(" ") == true ? "SENTENCE" : "WORD",
            text: text ?? "text-\(id)",
            translation: translation ?? "translation-\(id)",
            notes: id == 10 ? "note" : nil,
            categoryId: categoryID,
            tags: tags,
            weight: weight,
            level: 2,
            streak: 1,
            nextReviewAt: 2_000,
            lastReviewedAt: 1_000,
            isMastered: false,
            totalReviews: 2,
            correctReviews: 1,
            createdAt: id == Int64.max ? 1 : 10_000 + id,
            updatedAt: id == Int64.max ? 2 : 20_000 + id,
            phonetic: id == 10 ? "/test/" : nil,
            targetLanguageCode: language,
            easinessFactor: 2.5,
            currentInterval: 1_000,
            maxLevelReached: 2,
            lastGrade: 2,
        )
    }

    private func baselinePayload() -> BackupPayload {
        BackupPayload(
            manifest: BackupManifest(formatVersion: 1, appVersion: "1.0", createdAt: 500, categoryCount: 2, entryCount: 2, reviewLogCount: 1),
            categories: [categoryGeneral, categoryTravel],
            entries: [
                entry(id: 10, categoryID: 9, text: "hello world"),
                entry(id: 20, language: "es-ES")
            ],
            reviewLogs: [BackupReviewLogDTO(id: 100, entryId: 10, grade: 2, levelBefore: 2, levelAfter: 2, reviewedAt: 30_000, replayCount: 2, isRevealed: true)]
        )
    }

    private func makeStore() throws -> PhraseStore {
        let configuration = ModelConfiguration(isStoredInMemoryOnly: true, cloudKitDatabase: .none)
        let container = try ModelContainer(for: Category.self, Entry.self, ReviewLog.self, RadioExposure.self, configurations: configuration)
        return PhraseStore(modelContainer: container)
    }

    private func seed(_ store: PhraseStore) async throws {
        try await store.restoreBackup(baselinePayload())
    }

    func testBackgroundPhraseStoreFactoryDoesNotRunPersistenceOnMainThread() async throws {
        let configuration = ModelConfiguration(isStoredInMemoryOnly: true, cloudKitDatabase: .none)
        let container = try ModelContainer(for: Category.self, Entry.self, ReviewLog.self, RadioExposure.self, configurations: configuration)
        let store = try await PhraseStore.makeForBackground(modelContainer: container)

        let runsOnMainThread = await store.persistenceWorkRunsOnMainThread()

        XCTAssertFalse(runsOnMainThread)
    }

    func testModelsPersistRelationshipsAndBusinessIDs() async throws {
        let store = try makeStore()
        try await seed(store)

        let snapshot = try await store.snapshot()
        XCTAssertEqual(snapshot.categories.map(\.id), [1, 9])
        XCTAssertEqual(snapshot.entries.map(\.id), [10, 20])
        XCTAssertEqual(snapshot.reviewLogs.map(\.entryID), [10])
        XCTAssertEqual(snapshot.entries.first(where: { $0.id == 10 })?.categoryID, 9)
    }

    func testEchoFlowV5FactsPersistWithoutDerivedState() throws {
        let configuration = ModelConfiguration(isStoredInMemoryOnly: true, cloudKitDatabase: .none)
        let container = try ModelContainer(for: Category.self, Entry.self, ReviewLog.self, RadioExposure.self, configurations: configuration)
        let context = ModelContext(container)
        let category = Category(id: 1, name: "General", isDefault: 1, createdAt: 1)
        let entry = Entry(
            id: 10,
            type: "SENTENCE",
            text: "fact",
            translation: "hecho",
            createdAt: 10,
            updatedAt: 10,
            category: category,
            directCapturedAt: 9
        )
        let log = ReviewLog(
            id: 100,
            entryId: entry.id,
            grade: 3,
            levelBefore: 1,
            levelAfter: 1,
            reviewedAt: 20,
            entry: entry,
            scheduledDueAt: 15
        )
        context.insert(category)
        context.insert(entry)
        context.insert(log)
        try context.save()

        let fresh = ModelContext(container)
        XCTAssertEqual(try XCTUnwrap(fresh.fetch(FetchDescriptor<Entry>()).first).directCapturedAt, 9)
        XCTAssertEqual(try XCTUnwrap(fresh.fetch(FetchDescriptor<ReviewLog>()).first).scheduledDueAt, 15)
    }

    func testBackupV2RequiresAndPreservesEchoFlowFactsWhileV1MapsThemToNil() throws {
        let source = baselinePayload()
        let v2Entry = BackupEntryDTO(
            id: 10, type: "SENTENCE", text: "hello world", translation: "translation-10", notes: "note",
            categoryId: 9, tags: "[]", weight: 50, level: 2, streak: 1, nextReviewAt: 2_000,
            lastReviewedAt: 1_000, isMastered: false, totalReviews: 2, correctReviews: 1,
            createdAt: 10_010, updatedAt: 20_010, phonetic: "/test/", targetLanguageCode: "en-US",
            easinessFactor: 2.5, currentInterval: 1_000, maxLevelReached: 2, lastGrade: 2,
            directCapturedAt: 9_000
        )
        let v2 = BackupPayload(
            manifest: BackupManifest(formatVersion: 2, appVersion: "2.0", createdAt: 500, categoryCount: 2, entryCount: 2, reviewLogCount: 1),
            categories: source.categories,
            entries: [v2Entry, source.entries[1]],
            reviewLogs: [BackupReviewLogDTO(id: 100, entryId: 10, grade: 2, levelBefore: 2, levelAfter: 2, reviewedAt: 30_000, replayCount: 2, isRevealed: true, scheduledDueAt: 25_000)]
        )

        let encodedV2 = try BackupCodec.encode(v2)
        let decodedV2 = try BackupCodec.decode(encodedV2)
        XCTAssertEqual(decodedV2.entries[0].directCapturedAt, 9_000)
        XCTAssertEqual(decodedV2.reviewLogs[0].scheduledDueAt, 25_000)
        let missingFact = String(decoding: encodedV2, as: UTF8.self)
            .replacingOccurrences(of: ",\"directCapturedAt\":9000", with: "")
        XCTAssertThrowsError(try BackupCodec.decode(Data(missingFact.utf8)))
        let missingLogFact = String(decoding: encodedV2, as: UTF8.self)
            .replacingOccurrences(of: ",\"scheduledDueAt\":25000", with: "")
        XCTAssertThrowsError(try BackupCodec.decode(Data(missingLogFact.utf8)))
        let invalidV1Export = BackupPayload(
            manifest: BackupManifest(formatVersion: 1, appVersion: "1.0", createdAt: 500, categoryCount: 2, entryCount: 2, reviewLogCount: 1),
            categories: v2.categories, entries: v2.entries, reviewLogs: v2.reviewLogs
        )
        XCTAssertThrowsError(try BackupCodec.encode(invalidV1Export))

        let decodedV1 = try BackupCodec.decode(BackupCodec.encode(source))
        XCTAssertTrue(decodedV1.entries.allSatisfy { $0.directCapturedAt == nil })
        XCTAssertTrue(decodedV1.reviewLogs.allSatisfy { $0.scheduledDueAt == nil })
    }

    func testSharedV2FixtureRoundTripsWithEchoFlowFacts() throws {
        let repositoryRoot = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent()
            .deletingLastPathComponent()
            .deletingLastPathComponent()
        let source = try Data(contentsOf: repositoryRoot.appendingPathComponent("test-fixtures/backup-v2/echoflow-v5-synthetic.json"))
        let decoded = try BackupCodec.decode(source)

        XCTAssertEqual(decoded.manifest.formatVersion, 2)
        XCTAssertEqual(decoded.entries.first?.directCapturedAt, 1_700_000_000_000)
        XCTAssertEqual(decoded.reviewLogs.first?.scheduledDueAt, 1_700_000_400_000)
        XCTAssertEqual(try BackupCodec.decode(BackupCodec.encode(decoded)), decoded)
    }

    func testExportRebuildsManifestAndSortsBusinessRows() async throws {
        let store = try makeStore()
        let payload = baselinePayload()
        let unsorted = BackupPayload(
            manifest: payload.manifest,
            categories: payload.categories.reversed(),
            entries: payload.entries.reversed(),
            reviewLogs: payload.reviewLogs
        )
        try await store.restoreBackup(unsorted)

        let exported = try await store.exportBackup(appVersion: "2.0", createdAt: 90_000)
        let decoded = try BackupCodec.decode(exported)
        XCTAssertEqual(decoded.manifest.formatVersion, 2)
        XCTAssertEqual(decoded.manifest.appVersion, "2.0")
        XCTAssertEqual(decoded.manifest.createdAt, 90_000)
        XCTAssertEqual(decoded.manifest.categoryCount, 2)
        XCTAssertEqual(decoded.manifest.entryCount, 2)
        XCTAssertEqual(decoded.manifest.reviewLogCount, 1)
        XCTAssertEqual(decoded.categories.map(\.id), [1, 9])
        XCTAssertEqual(decoded.entries.map(\.id), [10, 20])
        XCTAssertEqual(decoded.reviewLogs.map(\.id), [100])
    }

    func testNativeRollbackOnDiskPreservesFreshAndFixedContexts() throws {
        let url = FileManager.default.temporaryDirectory
            .appendingPathComponent("phraseecho-phase2-\(UUID().uuidString)")
            .appendingPathExtension("store")
        let configuration = ModelConfiguration(
            "Phase2Rollback",
            schema: Schema([Category.self, Entry.self, ReviewLog.self]),
            url: url,
            allowsSave: true,
            cloudKitDatabase: .none
        )
        defer {
            try? FileManager.default.removeItem(at: url)
            try? FileManager.default.removeItem(at: url.appendingPathExtension("shm"))
            try? FileManager.default.removeItem(at: url.appendingPathExtension("wal"))
        }

        let container = try ModelContainer(for: Category.self, Entry.self, ReviewLog.self, RadioExposure.self, configurations: configuration)
        let context = ModelContext(container)
        let category = Category(id: 1, name: "General", isDefault: 1, createdAt: 1)
        let entry = Entry(id: 10, type: "WORD", text: "before", translation: "before", createdAt: 1, updatedAt: 1, category: category)
        let log = ReviewLog(id: 100, entryId: entry.id, grade: 2, levelBefore: 1, levelAfter: 1, reviewedAt: 1, entry: entry)
        context.insert(category)
        context.insert(entry)
        context.insert(log)
        try context.save()

        do {
            try context.transaction {
                entry.text = "pending"
                context.delete(log)
                context.insert(ReviewLog(id: 101, entryId: entry.id, grade: 3, levelBefore: 1, levelAfter: 2, reviewedAt: 2, entry: entry))
                throw PhraseStoreError.injectedFailure
            }
            XCTFail("transaction should propagate the injected failure")
        } catch {
            // Expected injected failure.
        }
        let freshBeforeRollback = ModelContext(container)
        XCTAssertEqual(try XCTUnwrap(freshBeforeRollback.fetch(FetchDescriptor<Entry>()).first).text, "before")
        XCTAssertEqual(try freshBeforeRollback.fetch(FetchDescriptor<ReviewLog>()).map(\.id), [100])
        XCTAssertEqual(try XCTUnwrap(context.fetch(FetchDescriptor<Entry>()).first).text, "pending")
        XCTAssertEqual(try context.fetch(FetchDescriptor<ReviewLog>()).map(\.id), [101])

        context.rollback()
        XCTAssertEqual(try XCTUnwrap(context.fetch(FetchDescriptor<Entry>()).first).text, "before")
        XCTAssertEqual(try context.fetch(FetchDescriptor<ReviewLog>()).map(\.id), [100])
        try context.save()
        let freshAfterRollback = ModelContext(container)
        XCTAssertEqual(try XCTUnwrap(freshAfterRollback.fetch(FetchDescriptor<Entry>()).first).text, "before")
        XCTAssertEqual(try freshAfterRollback.fetch(FetchDescriptor<ReviewLog>()).map(\.id), [100])
    }

    func testSubmitReviewUpdatesAllAlgorithmFieldsAndInsertsLogAtomically() async throws {
        let store = try makeStore()
        try await seed(store)
        let now: Int64 = 40_000
        let before = try await store.snapshot().entries.first(where: { $0.id == 10 })!
        let expected = ReviewEngine.calculate(context: ReviewContext(
            currentInterval: before.currentInterval,
            currentEf: before.easinessFactor,
            maxLevelReached: before.maxLevelReached,
            grade: .good,
            currentStreak: before.streak,
            lastGrade: .fuzzy,
            totalReviews: before.totalReviews,
            entryLevel: before.level
        ))

        let result = try await store.submitReview(entryID: 10, grade: .good, now: now, replayCount: 3, isRevealed: false)
        XCTAssertEqual(result.id, 10)
        XCTAssertEqual(result.easinessFactor, expected.nextEf, accuracy: 0.0001)
        XCTAssertEqual(result.currentInterval, expected.nextInterval)
        XCTAssertEqual(result.nextReviewAt, now + expected.nextInterval)
        XCTAssertEqual(result.level, expected.newLevel)
        XCTAssertEqual(result.maxLevelReached, expected.newMaxLevelReached)
        XCTAssertEqual(result.streak, expected.newStreak)
        XCTAssertEqual(result.totalReviews, before.totalReviews + 1)
        XCTAssertEqual(result.correctReviews, before.correctReviews + 1)
        XCTAssertEqual(result.lastReviewedAt, now)
        XCTAssertEqual(result.lastGrade, 3)
        let afterReview = try await store.snapshot()
        XCTAssertEqual(afterReview.reviewLogs.map(\.id), [100, 101])
        let log = try XCTUnwrap(afterReview.reviewLogs.last)
        XCTAssertEqual(log.entryID, 10)
        XCTAssertEqual(log.replayCount, 3)
        XCTAssertFalse(log.isRevealed)
        XCTAssertEqual(log.scheduledDueAt, before.nextReviewAt)
    }

    func testFormalGoodRunCompletesWithoutLifetimeMasteryFallback() async throws {
        let store = try makeStore()
        let day: Int64 = 24 * 60 * 60 * 1000
        let hour: Int64 = 60 * 60 * 1000
        let entry = BackupEntryDTO(
            id: 10, type: "SENTENCE", text: "hello world", translation: "translation-10", notes: "note",
            categoryId: 9, tags: "[]", weight: 50, level: 1, streak: 1,
            nextReviewAt: 23 * hour, lastReviewedAt: 10 * hour,
            isMastered: false, totalReviews: 2, correctReviews: 0, createdAt: 10_010, updatedAt: 20_010,
            phonetic: "/test/", targetLanguageCode: "en-US", easinessFactor: 1.3,
            currentInterval: day, maxLevelReached: 1, lastGrade: 3
        )
        let payload = BackupPayload(
            manifest: BackupManifest(formatVersion: 2, appVersion: "", createdAt: 0, categoryCount: 2, entryCount: 2, reviewLogCount: 3),
            categories: [categoryGeneral, categoryTravel],
            entries: [entry, self.entry(id: 20, language: "es-ES")],
            reviewLogs: [
                BackupReviewLogDTO(id: 101, entryId: 10, grade: 3, levelBefore: 1, levelAfter: 1, reviewedAt: 0, replayCount: 0, isRevealed: false, scheduledDueAt: 0),
                BackupReviewLogDTO(id: 102, entryId: 10, grade: 3, levelBefore: 1, levelAfter: 1, reviewedAt: 10 * hour, replayCount: 0, isRevealed: false, scheduledDueAt: 9 * hour),
                BackupReviewLogDTO(id: 103, entryId: 20, grade: 2, levelBefore: 2, levelAfter: 2, reviewedAt: 30 * hour, replayCount: 0, isRevealed: false, scheduledDueAt: 29 * hour)
            ]
        )
        try await store.restoreBackup(payload)

        // v5.1: the full Good run must span at least 7 days.
        let early = try await store.submitReview(entryID: 10, grade: .good, now: 24 * hour)
        XCTAssertFalse(early.isMastered)
        let result = try await store.submitReview(entryID: 10, grade: .good, now: 7 * day)

        XCTAssertTrue(result.isMastered)
        let snapshot = try await store.snapshot()
        XCTAssertEqual(snapshot.reviewLogs.filter { $0.entryID == 10 }.count, 4)
    }

    func testUpdatedMaximumLevelAloneDoesNotCompleteActiveTraining() async throws {
        let store = try makeStore()
        let original = baselinePayload()
        let masteryCandidate = BackupEntryDTO(
            id: 10, type: "SENTENCE", text: "hello world", translation: "translation-10", notes: "note",
            categoryId: 9, tags: "[]", weight: 50, level: 3, streak: 3,
            nextReviewAt: 10 * 24 * 60 * 60 * 1000, lastReviewedAt: 1_000,
            isMastered: false, totalReviews: 3, correctReviews: 3, createdAt: 10_010, updatedAt: 20_010,
            phonetic: "/test/", targetLanguageCode: "en-US", easinessFactor: 2.5,
            currentInterval: 10 * 24 * 60 * 60 * 1000, maxLevelReached: 3, lastGrade: 3
        )
        let payload = BackupPayload(
            manifest: BackupManifest(formatVersion: 1, appVersion: "", createdAt: 0, categoryCount: 2, entryCount: 2, reviewLogCount: 1),
            categories: original.categories,
            entries: [masteryCandidate, original.entries[1]],
            reviewLogs: original.reviewLogs
        )
        try await store.restoreBackup(payload)

        let result = try await store.submitReview(entryID: 10, grade: .good, now: 30 * 24 * 60 * 60 * 1000)
        XCTAssertGreaterThanOrEqual(result.maxLevelReached, 4)
        XCTAssertFalse(result.isMastered)
    }

    func testSubmitReviewFailureRollsBackEntryAndLog() async throws {
        let store = try makeStore()
        try await seed(store)
        let before = try await store.snapshot()

        do {
            _ = try await store.submitReview(entryID: 10, grade: .good, now: 40_000, replayCount: 0, isRevealed: false, failurePoint: .afterEntryUpdate)
            XCTFail("injected failure should be propagated")
        } catch {
            // Expected injected failure.
        }
        let afterFailure = try await store.snapshot()
        XCTAssertEqual(afterFailure, before)
    }

    func testDeleteCategoryReassignsEntriesAndProtectsDefault() async throws {
        let store = try makeStore()
        try await seed(store)
        try await store.deleteCategory(categoryID: 9, now: 50_000)
        let snapshot = try await store.snapshot()
        XCTAssertEqual(snapshot.categories.map(\.id), [1])
        XCTAssertTrue(snapshot.entries.allSatisfy { $0.categoryID == 1 })
        XCTAssertEqual(snapshot.reviewLogs.map(\.entryID), [10])

        do {
            try await store.deleteCategory(categoryID: 1, now: 50_001)
            XCTFail("default category must be protected")
        } catch {
            XCTAssertEqual(error as? PhraseStoreError, .defaultCategoryCannotBeDeleted)
        }
    }

    func testDeleteCategoryFailureRollsBackReassignmentAndDelete() async throws {
        let store = try makeStore()
        try await seed(store)
        let before = try await store.snapshot()
        do {
            try await store.deleteCategory(categoryID: 9, now: 50_000, failurePoint: .afterCategoryReassignment)
            XCTFail("injected failure should be propagated")
        } catch {
            // Expected injected failure.
        }
        let afterFailure = try await store.snapshot()
        XCTAssertEqual(afterFailure, before)
    }

    func testDeleteEntryRemovesItsReviewLogsAtomically() async throws {
        let store = try makeStore()
        try await seed(store)
        try await store.deleteEntry(entryID: 10)
        let snapshot = try await store.snapshot()
        XCTAssertEqual(snapshot.entries.map(\.id), [20])
        XCTAssertTrue(snapshot.reviewLogs.isEmpty)
    }

    func testDeleteEntryFailureRollsBackEntryAndLogs() async throws {
        let store = try makeStore()
        try await seed(store)
        let before = try await store.snapshot()
        do {
            try await store.deleteEntry(entryID: 10, failurePoint: .afterEntryDelete)
            XCTFail("injected failure should be propagated")
        } catch {
            // Expected injected failure.
        }
        let afterFailure = try await store.snapshot()
        XCTAssertEqual(afterFailure, before)
    }

    func testRestoreReplacesRowsPreservesIDsAndDropsAudioPaths() async throws {
        let store = try makeStore()
        try await seed(store)
        var replacement = baselinePayload()
        replacement = BackupPayload(
            manifest: replacement.manifest,
            categories: [categoryGeneral, BackupCategoryDTO(id: 20, name: "Trabajo", isDefault: 0, sortOrder: 8, createdAt: 102)],
            entries: [entry(id: 101, categoryID: 20, language: "en-US"), entry(id: 205, language: "ja-JP")],
            reviewLogs: [BackupReviewLogDTO(id: 9001, entryId: 101, grade: 3, levelBefore: 4, levelAfter: 5, reviewedAt: 30_001, replayCount: 2, isRevealed: true)]
        )
        replacement = BackupPayload(
            manifest: BackupManifest(formatVersion: 1, appVersion: "2.0", createdAt: 600, categoryCount: replacement.categories.count, entryCount: replacement.entries.count, reviewLogCount: replacement.reviewLogs.count),
            categories: replacement.categories,
            entries: replacement.entries,
            reviewLogs: replacement.reviewLogs
        )

        try await store.restoreBackup(replacement)
        let snapshot = try await store.snapshot()
        XCTAssertEqual(snapshot.categories.map(\.id), [1, 20])
        XCTAssertEqual(snapshot.entries.map(\.id), [101, 205])
        XCTAssertEqual(snapshot.entries.first(where: { $0.id == 101 })?.userAudioPath, nil)
        XCTAssertEqual(snapshot.entries.first(where: { $0.id == 101 })?.ttsAudioPath, nil)
        XCTAssertEqual(snapshot.reviewLogs.map(\.id), [9001])
    }

    func testRestoreFailureRollsBackWholeReplacement() async throws {
        let store = try makeStore()
        try await seed(store)
        let before = try await store.snapshot()
        do {
            try await store.restoreBackup(baselinePayload(), failurePoint: .afterRestoreDeletes)
            XCTFail("injected failure should be propagated")
        } catch {
            // Expected injected failure.
        }
        let afterFailure = try await store.snapshot()
        XCTAssertEqual(afterFailure, before)
    }

    func testRestoreFailureAfterInsertionsRollsBackWholeReplacement() async throws {
        let store = try makeStore()
        try await seed(store)
        let before = try await store.snapshot()
        let replacement = BackupPayload(
            manifest: BackupManifest(formatVersion: 1, appVersion: "replacement", createdAt: 700, categoryCount: 2, entryCount: 2, reviewLogCount: 1),
            categories: [
                BackupCategoryDTO(id: 1, name: "Replacement General", isDefault: 1, sortOrder: 4, createdAt: 701),
                BackupCategoryDTO(id: 77, name: "Replacement", isDefault: 0, sortOrder: 8, createdAt: 702)
            ],
            entries: [
                entry(id: 501, categoryID: 77, language: "de-DE", text: "neue Daten"),
                entry(id: 909, categoryID: 1, language: "ko-KR", text: "새 항목")
            ],
            reviewLogs: [BackupReviewLogDTO(id: 8001, entryId: 501, grade: 3, levelBefore: 3, levelAfter: 4, reviewedAt: 703, replayCount: 4, isRevealed: true)]
        )
        do {
            try await store.restoreBackup(replacement, failurePoint: .afterRestoreInsertions)
            XCTFail("injected failure after insertions should be propagated")
        } catch {
            // Expected injected failure.
        }
        let afterFailure = try await store.snapshot()
        XCTAssertEqual(afterFailure, before)
        XCTAssertEqual(afterFailure.categories.map(\.id), [1, 9])
        XCTAssertEqual(afterFailure.entries.map(\.id), [10, 20])
        XCTAssertEqual(afterFailure.reviewLogs.map(\.id), [100])
        XCTAssertFalse(afterFailure.categories.contains { $0.id == 77 })
        XCTAssertFalse(afterFailure.entries.contains { $0.id == 501 || $0.id == 909 })
        XCTAssertFalse(afterFailure.reviewLogs.contains { $0.id == 8001 })
    }

    func testIDAllocationUsesSparseMaxPlusOneAndRejectsOverflow() async throws {
        let store = try makeStore()
        try await seed(store)
        let nextCategoryID = try await store.allocateCategoryID()
        XCTAssertEqual(nextCategoryID, 10)
        let nextEntryID = try await store.allocateEntryID()
        XCTAssertEqual(nextEntryID, 21)
        let nextReviewLogID = try await store.allocateReviewLogID()
        XCTAssertEqual(nextReviewLogID, 101)

        let overflowStore = try makeStore()
        let overflowEntry = entry(id: Int64.max)
        let payload = BackupPayload(
            manifest: BackupManifest(formatVersion: 1, appVersion: "", createdAt: 0, categoryCount: 1, entryCount: 1, reviewLogCount: 0),
            categories: [categoryGeneral], entries: [overflowEntry], reviewLogs: []
        )
        try await overflowStore.restoreBackup(payload)
        do {
            _ = try await overflowStore.allocateEntryID()
            XCTFail("Int64.max cannot allocate a successor")
        } catch {
            XCTAssertEqual(error as? PhraseStoreError, .idOverflow)
        }
    }

    func testCodecRoundTripSortsArraysAndKeepsExplicitNulls() throws {
        let payload = baselinePayload()
        let unsorted = BackupPayload(manifest: payload.manifest, categories: payload.categories.reversed(), entries: payload.entries.reversed(), reviewLogs: payload.reviewLogs)
        let data = try BackupCodec.encode(unsorted)
        let decoded = try BackupCodec.decode(data)
        XCTAssertEqual(decoded.categories.map(\.id), [1, 9])
        XCTAssertEqual(decoded.entries.map(\.id), [10, 20])
        XCTAssertTrue(String(decoding: data, as: UTF8.self).contains("\"notes\":null"))
        XCTAssertEqual(decoded.entries.first?.notes, "note")
        XCTAssertNil(decoded.entries.last?.notes)
    }

    func testSyntheticFixturePassesStrictCodecAndBusinessRoundTrip() async throws {
        let repositoryRoot = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent()
            .deletingLastPathComponent()
            .deletingLastPathComponent()
        let fixtureURL = repositoryRoot.appendingPathComponent("test-fixtures/backup-v1/phase2-synthetic.json")
        let source = try Data(contentsOf: fixtureURL)
        let decoded = try BackupCodec.decode(source)
        let store = try makeStore()
        try await store.restoreBackup(decoded)
        let reexported = try BackupCodec.decode(
            try await store.exportBackup(appVersion: "fixture-reexport", createdAt: 1_800_000_000_000)
        )
        XCTAssertEqual(reexported.categories, decoded.categories)
        XCTAssertEqual(reexported.entries, decoded.entries)
        XCTAssertEqual(reexported.reviewLogs, decoded.reviewLogs)
        XCTAssertEqual(reexported.manifest.formatVersion, 2)
        XCTAssertEqual(reexported.manifest.appVersion, "fixture-reexport")
        XCTAssertEqual(reexported.manifest.createdAt, 1_800_000_000_000)
        XCTAssertEqual(reexported.manifest.categoryCount, decoded.categories.count)
        XCTAssertEqual(reexported.manifest.entryCount, decoded.entries.count)
        XCTAssertEqual(reexported.manifest.reviewLogCount, decoded.reviewLogs.count)
    }

    func testCodecRestoreAndExportPreserveHistoricalEmptyStringsAndTags() async throws {
        let historicalCategory = BackupCategoryDTO(id: 1, name: "", isDefault: 1, sortOrder: 0, createdAt: 100)
        let historicalEntry = entry(
            id: 10,
            categoryID: 9,
            text: "",
            translation: "",
            tags: "[\"travel\"]"
        )
        let payload = BackupPayload(
            manifest: BackupManifest(formatVersion: 1, appVersion: "history", createdAt: 500, categoryCount: 2, entryCount: 2, reviewLogCount: 1),
            categories: [historicalCategory, categoryTravel],
            entries: [historicalEntry, entry(id: 20, language: "es-ES")],
            reviewLogs: baselinePayload().reviewLogs
        )

        let encoded = try BackupCodec.encode(payload)
        let decoded = try BackupCodec.decode(encoded)
        XCTAssertEqual(decoded.categories.first?.name, "")
        XCTAssertEqual(decoded.entries.first?.text, "")
        XCTAssertEqual(decoded.entries.first?.translation, "")
        XCTAssertEqual(decoded.entries.first?.tags, "[\"travel\"]")

        let store = try makeStore()
        try await store.restoreBackup(decoded)
        let restored = try await store.snapshot()
        XCTAssertEqual(restored.categories.first?.name, "")
        XCTAssertEqual(restored.entries.first?.text, "")
        XCTAssertEqual(restored.entries.first?.translation, "")
        XCTAssertEqual(restored.entries.first?.tags, "[\"travel\"]")

        let exported = try await store.exportBackup(appVersion: "history-reexport", createdAt: 600)
        let reexported = try BackupCodec.decode(exported)
        XCTAssertEqual(reexported.categories.first?.name, "")
        XCTAssertEqual(reexported.entries.first?.text, "")
        XCTAssertEqual(reexported.entries.first?.translation, "")
        XCTAssertEqual(reexported.entries.first?.tags, "[\"travel\"]")
    }

    func testCodecRejectsUnknownMissingAndWrongTypeFields() throws {
        let text = String(decoding: try BackupCodec.encode(baselinePayload()), as: UTF8.self)
        let unknown = text.replacingOccurrences(of: "\"manifest\":", with: "\"unknown\":0,\"manifest\":")
        XCTAssertThrowsError(try BackupCodec.decode(Data(unknown.utf8)))
        let missing = text.replacingOccurrences(of: "\"reviewLogs\":", with: "\"reviewLogsMissing\":")
        XCTAssertThrowsError(try BackupCodec.decode(Data(missing.utf8)))
        let wrongType = text.replacingOccurrences(of: "\"isMastered\":false", with: "\"isMastered\":0")
        XCTAssertThrowsError(try BackupCodec.decode(Data(wrongType.utf8)))
        let invalidID = text.replacingOccurrences(of: "\"id\":10", with: "\"id\":0")
        XCTAssertThrowsError(try BackupCodec.decode(Data(invalidID.utf8)))
    }

    func testValidatorRejectsDuplicateIDsForeignKeysDefaultsAndNonFiniteValues() throws {
        let payload = baselinePayload()
        let duplicateCategories = BackupPayload(
            manifest: BackupManifest(formatVersion: 1, appVersion: "", createdAt: 0, categoryCount: 2, entryCount: 2, reviewLogCount: 1),
            categories: [categoryGeneral, categoryGeneral], entries: payload.entries, reviewLogs: payload.reviewLogs
        )
        XCTAssertThrowsError(try BackupValidator.validate(duplicateCategories))

        let duplicateEntries = BackupPayload(
            manifest: BackupManifest(formatVersion: 1, appVersion: "", createdAt: 0, categoryCount: 2, entryCount: 2, reviewLogCount: 1),
            categories: payload.categories, entries: [payload.entries[0], payload.entries[0]], reviewLogs: payload.reviewLogs
        )
        XCTAssertThrowsError(try BackupValidator.validate(duplicateEntries))

        let duplicateLogs = BackupPayload(
            manifest: BackupManifest(formatVersion: 1, appVersion: "", createdAt: 0, categoryCount: 2, entryCount: 2, reviewLogCount: 2),
            categories: payload.categories, entries: payload.entries, reviewLogs: [payload.reviewLogs[0], payload.reviewLogs[0]]
        )
        XCTAssertThrowsError(try BackupValidator.validate(duplicateLogs))

        let missingForeignKey = BackupEntryDTO(
            id: 10, type: "SENTENCE", text: "hello world", translation: "translation-10", notes: "note",
            categoryId: 404, tags: "[]", weight: 50, level: 2, streak: 1, nextReviewAt: 2_000,
            lastReviewedAt: 1_000, isMastered: false, totalReviews: 2, correctReviews: 1,
            createdAt: 10_010, updatedAt: 20_010, phonetic: "/test/", targetLanguageCode: "en-US",
            easinessFactor: 2.5, currentInterval: 1_000, maxLevelReached: 2, lastGrade: 2
        )
        let missingCategory = BackupPayload(
            manifest: payload.manifest, categories: payload.categories,
            entries: [missingForeignKey, payload.entries[1]], reviewLogs: payload.reviewLogs
        )
        XCTAssertThrowsError(try BackupValidator.validate(missingCategory))

        let invalidDefault = BackupPayload(
            manifest: payload.manifest,
            categories: [BackupCategoryDTO(id: 1, name: "General", isDefault: 0, sortOrder: 0, createdAt: 100), categoryTravel],
            entries: payload.entries, reviewLogs: payload.reviewLogs
        )
        XCTAssertThrowsError(try BackupValidator.validate(invalidDefault))

        let text = String(decoding: try BackupCodec.encode(payload), as: UTF8.self)
        let invalidType = text.replacingOccurrences(of: "\"type\":\"SENTENCE\"", with: "\"type\":\"BAD\"")
        XCTAssertThrowsError(try BackupCodec.decode(Data(invalidType.utf8)))
        let invalidFormat = text.replacingOccurrences(of: "\"formatVersion\":1", with: "\"formatVersion\":2")
        XCTAssertThrowsError(try BackupCodec.decode(Data(invalidFormat.utf8)))
        let missingNullable = text.replacingOccurrences(of: "\"notes\":\"note\",", with: "")
        XCTAssertThrowsError(try BackupCodec.decode(Data(missingNullable.utf8)))
        let nonFinite = text.replacingOccurrences(of: "\"easinessFactor\":2.5", with: "\"easinessFactor\":NaN")
        XCTAssertThrowsError(try BackupCodec.decode(Data(nonFinite.utf8)))
    }

    func testValidatorRejectsWireIntegersOutsideAndroidInt32Width() throws {
        let payload = baselinePayload()
        let entryOverflow = BackupPayload(
            manifest: payload.manifest,
            categories: payload.categories,
            entries: [entry(id: 10, categoryID: 9, text: "hello world", weight: Int(Int32.max) + 1), payload.entries[1]],
            reviewLogs: payload.reviewLogs
        )
        XCTAssertThrowsError(try BackupValidator.validate(entryOverflow))

        let logOverflow = BackupReviewLogDTO(
            id: 100, entryId: 10, grade: Int(Int32.max) + 1,
            levelBefore: 2, levelAfter: 2, reviewedAt: 30_000, replayCount: 2, isRevealed: true
        )
        let reviewLogOverflow = BackupPayload(
            manifest: payload.manifest,
            categories: payload.categories,
            entries: payload.entries,
            reviewLogs: [logOverflow]
        )
        XCTAssertThrowsError(try BackupValidator.validate(reviewLogOverflow))
    }

    func testCodecRejectsOversizedInputAt64MiBBoundary() throws {
        let oversized = Data(repeating: 0x20, count: BackupCodec.maximumBytes + 1)
        XCTAssertThrowsError(try BackupCodec.decode(oversized)) { error in
            XCTAssertEqual(error as? BackupCodecError, .sizeLimitExceeded)
        }
    }

    func testCodecAcceptsValidPayloadExactlyAt64MiB() throws {
        let emptyVersion = BackupPayload(
            manifest: BackupManifest(formatVersion: 1, appVersion: "", createdAt: 500, categoryCount: 2, entryCount: 2, reviewLogCount: 1),
            categories: baselinePayload().categories,
            entries: baselinePayload().entries,
            reviewLogs: baselinePayload().reviewLogs
        )
        let emptyData = try BackupCodec.encode(emptyVersion)
        let exactVersion = String(repeating: "x", count: BackupCodec.maximumBytes - emptyData.count)
        let candidate = BackupPayload(
            manifest: BackupManifest(formatVersion: 1, appVersion: exactVersion, createdAt: 500, categoryCount: 2, entryCount: 2, reviewLogCount: 1),
            categories: emptyVersion.categories,
            entries: emptyVersion.entries,
            reviewLogs: emptyVersion.reviewLogs
        )
        let encoded = try BackupCodec.encode(candidate)
        XCTAssertEqual(encoded.count, BackupCodec.maximumBytes)
        let decoded = try BackupCodec.decode(encoded)
        XCTAssertEqual(decoded.entries, candidate.entries)
        XCTAssertEqual(decoded.categories, candidate.categories)
        XCTAssertEqual(decoded.reviewLogs, candidate.reviewLogs)
    }
}
