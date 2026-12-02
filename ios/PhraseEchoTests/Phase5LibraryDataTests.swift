import XCTest
import SwiftData
@testable import PhraseEcho

final class Phase5LibraryDataTests: XCTestCase {
    private let now: Int64 = 10_000

    func testLibrarySearchIgnoresCaseAcrossTextTranslationAndCompleteResultViews() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            makeEntry(id: 1, text: "MiXeD original", translation: "other", categoryID: 1),
            makeEntry(id: 2, text: "other", translation: "mIxEd translation", categoryID: 1),
        ]))

        let query = LibraryQuery(language: .english, search: "MIXED", limit: 100)
        let result = try await store.library(query: query)
        let matchingIDs = try await store.matchingIDs(query)

        XCTAssertEqual(Set(result.page.entries.map(\.id)), Set([1, 2]))
        XCTAssertEqual(result.summary.totalCount, 2)
        XCTAssertEqual(Set(matchingIDs), Set([1, 2]))
    }

    func testLibraryQueryMatrixLiteralSearchLanguageIsolationTieOrderingAndFacets() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            makeEntry(id: 1, language: "en-US", text: "alpha", translation: "%_\\", categoryID: 1, updatedAt: 20, totalReviews: 0),
            makeEntry(id: 2, language: "en-US", text: "beta", translation: "a_b", categoryID: 9, updatedAt: 20, totalReviews: 2),
            makeEntry(id: 3, language: "en-US", text: "sentence here", translation: "slash\\", categoryID: 9, updatedAt: 19, mastered: true, totalReviews: 4),
            makeEntry(id: 4, language: "es-ES", text: "alpha", translation: "otro", categoryID: 1, updatedAt: 99),
        ]))
        let literal = try await store.library(query: LibraryQuery(language: .english, search: "%_\\", limit: 100))
        let literalIDs = try await store.matchingIDs(LibraryQuery(language: .english, search: "%_\\"))
        XCTAssertEqual(literal.page.entries.map(\.id), [1])
        XCTAssertEqual(literal.summary.totalCount, 1)
        XCTAssertEqual(literalIDs, [1])
        let defaultPage = try await store.library(query: LibraryQuery(language: .english, offset: 0, limit: 2))
        XCTAssertEqual(defaultPage.page.entries.map(\.id), [2, 1])
        XCTAssertEqual(defaultPage.summary.facets.categoryCounts[1], 1)
        XCTAssertEqual(defaultPage.summary.facets.categoryCounts[9], 2)
        XCTAssertEqual(defaultPage.summary.facets.typeCounts[.word], 2)
        XCTAssertEqual(defaultPage.summary.facets.typeCounts[.sentence], 1)
        XCTAssertEqual(defaultPage.summary.facets.progressCounts[.new], 1)
        XCTAssertEqual(defaultPage.summary.facets.progressCounts[.learning], 1)
        XCTAssertEqual(defaultPage.summary.facets.progressCounts[.mastered], 1)
        let sentenceMastered = try await store.library(query: LibraryQuery(language: .english, categoryID: 9, type: .sentence, progress: .mastered, offset: 0, limit: 10))
        XCTAssertEqual(sentenceMastered.page.entries.map(\.id), [3])
    }

    func testEditFieldsPreserveAlgorithmAndRollback() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [makeEntry(id: 10, categoryID: 9, mastered: true, totalReviews: 7)]))
        let before = try await store.snapshot().entries[0]
        let current = try await store.entry(entryID: 10, language: .english)
        XCTAssertEqual(current.text, before.text)
        XCTAssertEqual(current.categoryID, 9)
        let edited = try await store.editEntry(entryID: 10, language: .english, text: "changed", translation: "new", phonetic: "/x/", notes: "n", categoryID: 1, updatedAt: 200)
        XCTAssertEqual(edited.text, "changed")
        XCTAssertEqual(edited.translation, "new")
        XCTAssertEqual(edited.categoryID, 1)
        XCTAssertEqual(edited.totalReviews, before.totalReviews)
        XCTAssertEqual(edited.isMastered, before.isMastered)
        let latest = try await store.entry(entryID: 10, language: .english)
        XCTAssertEqual(latest.text, "changed")
        XCTAssertEqual(latest.categoryID, 1)
        do {
            _ = try await store.entry(entryID: 999, language: .english)
            XCTFail("missing entry should fail")
        } catch { XCTAssertEqual(error as? PhraseStoreError, .entryNotFound(999)) }
        do {
            _ = try await store.entry(entryID: 10, language: .spanish)
            XCTFail("language mismatch should fail")
        } catch { XCTAssertEqual(error as? PhraseStoreError, .entryLanguageMismatch(10)) }
        let stable = try await store.snapshot()
        do {
            _ = try await store.editEntry(entryID: 10, language: .english, text: "rollback", updatedAt: 201, failurePoint: .afterEntryEdit)
            XCTFail("injected failure should propagate")
        } catch { }
        let afterFailure = try await store.snapshot()
        XCTAssertEqual(afterFailure, stable)
    }

    func testCategoryLifecycleDuplicateDefaultProtectionAndDeleteMigration() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [makeEntry(id: 10, categoryID: 9)]))
        let created = try await store.createCategory(name: "  Work  ", now: 100)
        XCTAssertEqual(created.name, "Work")
        XCTAssertEqual(created.sortOrder, 2)
        do {
            _ = try await store.createCategory(name: " work ", now: 101)
            XCTFail("duplicate category should fail")
        } catch { XCTAssertEqual(error as? PhraseStoreError, .duplicateCategoryName) }
        let renamed = try await store.renameCategory(categoryID: created.id, name: " Office ")
        XCTAssertEqual(renamed.name, "Office")
        try await store.deleteCategory(categoryID: 9, now: 102)
        let afterCategoryDelete = try await store.snapshot()
        XCTAssertEqual(afterCategoryDelete.entries.first?.categoryID, 1)
        do {
            try await store.deleteCategory(categoryID: 1, now: 103)
            XCTFail("default category should be protected")
        } catch { XCTAssertEqual(error as? PhraseStoreError, .defaultCategoryCannotBeDeleted) }
    }

    func testCategoryDeleteMigratesEveryLanguageAndRollsBackOnFailure() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: [
            makeEntry(id: 10, language: "en-US", categoryID: 9),
            makeEntry(id: 11, language: "es-ES", categoryID: 9),
            makeEntry(id: 12, language: "en-US", categoryID: 1)
        ]))
        let before = try await store.snapshot()
        do {
            try await store.deleteCategory(categoryID: 9, now: 200, failurePoint: .afterCategoryReassignment)
            XCTFail("injected category delete failure should propagate")
        } catch { }
        let afterFailure = try await store.snapshot()
        XCTAssertEqual(afterFailure, before)

        try await store.deleteCategory(categoryID: 9, now: 201)
        let after = try await store.snapshot()
        XCTAssertEqual(Set(after.entries.map(\.categoryID)), Set([1]))
        XCTAssertEqual(Set(after.entries.map(\.targetLanguageCode)), Set(["en-US", "es-ES"]))
        XCTAssertFalse(after.categories.contains { $0.id == 9 })
    }

    func testCategoryDeletionImpactCountsEveryLanguageWithoutChangingData() async throws {
        let store = try makeStore()
        try await store.ensureDefaultCategory(now: now)
        let travel = try await store.createCategory(name: "Travel", now: now)
        _ = try await store.saveEntry(AddEntryInput(language: .english, categoryID: travel.id, text: "one", translation: ""), now: 1)
        _ = try await store.saveEntry(AddEntryInput(language: .english, categoryID: travel.id, text: "two", translation: ""), now: 2)
        _ = try await store.saveEntry(AddEntryInput(language: .spanish, categoryID: travel.id, text: "tres", translation: ""), now: 3)
        let before = try await store.snapshot()

        let impact = try await store.categoryDeletionImpact(categoryID: travel.id)
        let after = try await store.snapshot()

        XCTAssertEqual(impact.totalCount, 3)
        XCTAssertEqual(impact.languageCounts, ["en-US": 2, "es-ES": 1])
        XCTAssertEqual(after, before)
    }

    func testCategoryNullifyRuleCanPreserveAnEntryWithoutItsDeletedRelationship() throws {
        let configuration = ModelConfiguration(isStoredInMemoryOnly: true, cloudKitDatabase: .none)
        let container = try ModelContainer(
            for: Category.self,
            Entry.self,
            ReviewLog.self,
            RadioExposure.self,
            configurations: configuration
        )
        let context = ModelContext(container)
        let category = Category(id: 9, name: "Travel", createdAt: 1)
        let entry = Entry(
            id: 10,
            type: "WORD",
            text: "hello",
            translation: "你好",
            categoryId: category.id,
            createdAt: 1,
            updatedAt: 1,
            category: category
        )
        context.insert(category)
        context.insert(entry)
        try context.save()

        context.delete(category)
        try context.save()

        let savedEntries = try context.fetch(FetchDescriptor<Entry>())
        XCTAssertEqual(savedEntries.map(\.id), [entry.id])
        XCTAssertNil(savedEntries.first?.category)
    }

    func testPagingReturnsCompleteIDsAndBatchLanguageValidationRollbackAndCascade() async throws {
        let store = try makeStore()
        XCTAssertEqual(PhraseStore.libraryDatabaseBatchSize, 256)
        try await store.restoreBackup(payload(entries: [
            makeEntry(id: 1, categoryID: 1), makeEntry(id: 2, categoryID: 1), makeEntry(id: 3, categoryID: 1),
            makeEntry(id: 4, language: "es-ES", categoryID: 1),
        ], logs: [BackupReviewLogDTO(id: 90, entryId: 2, grade: 2, levelBefore: 1, levelAfter: 1, reviewedAt: 1, replayCount: 0, isRevealed: false)]))
        let page = try await store.library(query: LibraryQuery(language: .english, offset: 1, limit: 1))
        let matchingIDs = try await store.matchingIDs(LibraryQuery(language: .english))
        XCTAssertEqual(page.page.entries.count, 1)
        XCTAssertEqual(page.summary.totalCount, 3)
        XCTAssertEqual(Set(matchingIDs), Set([1, 2, 3]))
        do {
            try await store.moveEntries(entryIDs: [1, 4], language: .english, categoryID: 9, now: 300)
            XCTFail("mixed language batch should fail")
        } catch { }
        let afterLanguageFailure = try await store.snapshot()
        XCTAssertEqual(afterLanguageFailure.entries.first(where: { $0.id == 1 })?.categoryID, 1)
        do {
            try await store.moveEntries(entryIDs: [1, 2], language: .english, categoryID: 9, now: 300, failurePoint: .afterBatchMove)
            XCTFail("injected failure should propagate")
        } catch { }
        let afterMoveFailure = try await store.snapshot()
        XCTAssertEqual(afterMoveFailure.entries.filter { [1, 2].contains($0.id) }.map(\.categoryID), [1, 1])
        let beforeDeleteFailure = try await store.snapshot()
        do {
            try await store.deleteEntries(entryIDs: [1, 3], language: .english, failurePoint: .afterBatchDelete)
            XCTFail("injected batch delete failure should propagate")
        } catch { }
        let afterDeleteFailure = try await store.snapshot()
        XCTAssertEqual(afterDeleteFailure, beforeDeleteFailure)
        try await store.deleteEntries(entryIDs: [2], language: .english)
        let afterDelete = try await store.snapshot()
        XCTAssertFalse(afterDelete.entries.contains { $0.id == 2 })
        XCTAssertTrue(afterDelete.reviewLogs.isEmpty)
    }

    func testLibraryPaginationScansAcrossDatabaseBatchBoundary() async throws {
        let store = try makeStore()
        let entries = (1...320).map { value in
            makeEntry(
                id: Int64(value),
                text: value.isMultiple(of: 2) ? "needle-\(value)" : "other-\(value)",
                categoryID: 1,
                updatedAt: Int64(value)
            )
        }
        try await store.restoreBackup(payload(entries: entries))

        let page = try await store.libraryPage(query: LibraryQuery(language: .english, search: "needle", offset: 120, limit: 50))
        let summary = try await store.librarySummary(query: LibraryQuery(language: .english, search: "needle"))
        let matchingIDs = try await store.matchingIDs(LibraryQuery(language: .english, search: "needle"))
        let expectedIDs = stride(from: 320, through: 2, by: -2).map(Int64.init)
        XCTAssertEqual(summary.totalCount, expectedIDs.count)
        XCTAssertEqual(Set(matchingIDs), Set(expectedIDs))
        XCTAssertEqual(page.entries.map(\.id), Array(expectedIDs[120..<expectedIDs.count]))
        XCTAssertLessThanOrEqual(page.entries.count, LibraryQuery.maximumLimit)
    }

    func testLibrarySplitsPageSummaryAndIDsByExplicitPurpose() async throws {
        let store = try makeStore()
        try await store.restoreBackup(payload(entries: (1...3).map { makeEntry(id: Int64($0), updatedAt: Int64($0)) }))

        let initial = try await store.library(query: LibraryQuery(language: .english, offset: 0, limit: 2))
        XCTAssertEqual(initial.page.entries.map(\.id), [3, 2])
        XCTAssertEqual(initial.summary.totalCount, 3)
        XCTAssertEqual(initial.summary.facets.typeCounts[.word], 3)

        let nextPage = try await store.libraryPage(query: LibraryQuery(language: .english, offset: 2, limit: 2))
        XCTAssertEqual(nextPage.entries.map(\.id), [1])

        let summary = try await store.librarySummary(query: LibraryQuery(language: .english))
        XCTAssertEqual(summary.totalCount, 3)

        let ids = try await store.matchingIDs(LibraryQuery(language: .english))
        XCTAssertEqual(Set(ids), Set([3, 2, 1]))
    }

    func testBatchMoveAndDeleteResolveIDsAcrossDatabaseBatches() async throws {
        let store = try makeStore()
        let entries = (1...520).map { value in
            makeEntry(id: Int64(value), categoryID: 1, updatedAt: Int64(value))
        }
        try await store.restoreBackup(payload(entries: entries))

        let ids = entries.map(\.id)
        try await store.moveEntries(entryIDs: ids, language: .english, categoryID: 9, now: 2_000)
        let afterMove = try await store.snapshot()
        XCTAssertEqual(afterMove.entries.count, 520)
        XCTAssertTrue(afterMove.entries.allSatisfy { $0.categoryID == 9 })

        try await store.deleteEntries(entryIDs: ids, language: .english)
        let afterDelete = try await store.snapshot()
        XCTAssertTrue(afterDelete.entries.isEmpty)
    }

    private func makeStore() throws -> PhraseStore {
        let configuration = ModelConfiguration(isStoredInMemoryOnly: true, cloudKitDatabase: .none)
        return PhraseStore(modelContainer: try ModelContainer(for: Category.self, Entry.self, ReviewLog.self, RadioExposure.self, configurations: configuration))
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

    private func makeEntry(id: Int64, language: String = "en-US", text: String? = nil, translation: String? = nil, categoryID: Int64 = 1, updatedAt: Int64 = 1, mastered: Bool = false, totalReviews: Int = 0) -> BackupEntryDTO {
        BackupEntryDTO(id: id, type: text?.contains(" ") == true ? "SENTENCE" : "WORD", text: text ?? "entry-\(id)", translation: translation ?? "translation-\(id)", notes: "note-\(id)", categoryId: categoryID, tags: "[\"tag\"]", weight: 73, level: 3, streak: 2, nextReviewAt: 1, lastReviewedAt: 1, isMastered: mastered, totalReviews: totalReviews, correctReviews: totalReviews, createdAt: id, updatedAt: updatedAt, phonetic: "/p/", targetLanguageCode: language, easinessFactor: 2.1, currentInterval: 33, maxLevelReached: 4, lastGrade: 3)
    }
}
