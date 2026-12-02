import XCTest
import SwiftData
import SwiftUI
@testable import PhraseEcho

@MainActor
final class Phase5LibraryStateTests: XCTestCase {
    private let now: Int64 = 10_000

    func testInitialEmptyLibraryIsUnknownUntilQueryCompletes() async throws {
        let state = LibraryState(store: try makeStore())
        state.selectedLanguage = .spanish
        XCTAssertTrue(state.entries.isEmpty)
        XCTAssertFalse(state.hasCompletedInitialLoad)
        await state.load()
        XCTAssertTrue(state.hasCompletedInitialLoad)
        XCTAssertTrue(state.entries.isEmpty)
        XCTAssertNil(state.errorMessage)
    }

    func testUnifiedCategorySheetSelectionWritesBackToAddCategory() throws {
        let store = try makeStore()
        let state = LibraryState(store: store)
        var selectedCategoryID: Int64? = 1
        let view = CategoryManagementView(
            state: state,
            selectedCategoryID: Binding(
                get: { selectedCategoryID },
                set: { selectedCategoryID = $0 }
            )
        )

        view.selectCategory(9)

        XCTAssertEqual(selectedCategoryID, 9)
    }

    func testCategoryCountsRemainCurrentLanguageWhenFiltersAreActive() async throws {
        let store = try makeStore()
        try await store.ensureDefaultCategory(now: now)
        let travel = try await store.createCategory(name: "Travel", now: now)
        _ = try await store.saveEntry(AddEntryInput(language: .english, categoryID: travel.id, text: "alpha", translation: ""), now: 1)
        _ = try await store.saveEntry(AddEntryInput(language: .english, categoryID: travel.id, text: "beta", translation: ""), now: 2)
        _ = try await store.saveEntry(AddEntryInput(language: .spanish, categoryID: travel.id, text: "alpha", translation: ""), now: 3)
        let state = LibraryState(store: store)
        state.selectedLanguage = .english
        state.searchText = "alpha"
        await state.refresh()

        XCTAssertEqual(state.facets.categoryCounts[travel.id], 1)
        XCTAssertEqual(state.languageCategoryCounts[travel.id], 2)
    }

    func testCategoryDeletePreferenceRepairOnlyClearsDeletedSelection() {
        let defaults = UserDefaults(suiteName: "Phase5LibraryStateTests.preferences")!
        defaults.removePersistentDomain(forName: "Phase5LibraryStateTests.preferences")
        let preferences = AppPreferences(userDefaults: defaults)
        preferences.addCategoryID = 9
        preferences.libraryCategoryID = 9
        preferences.reviewCategoryID = 9
        preferences.repairAfterCategoryDeletion(9)
        XCTAssertEqual(preferences.addCategoryID, 1)
        XCTAssertNil(preferences.libraryCategoryID)
        XCTAssertNil(preferences.reviewCategoryID)

        preferences.addCategoryID = 7
        preferences.libraryCategoryID = 7
        preferences.reviewCategoryID = 7
        preferences.repairAfterCategoryDeletion(9)
        XCTAssertEqual(preferences.addCategoryID, 7)
        XCTAssertEqual(preferences.libraryCategoryID, 7)
        XCTAssertEqual(preferences.reviewCategoryID, 7)
    }

    func testLibraryCategoryMutationNotifiesOtherPages() async throws {
        let store = try makeStore()
        try await store.ensureDefaultCategory(now: now)
        let addState = AddState(store: store, speak: { _, _ in })
        try await addState.reload()
        let state = LibraryState(store: store, now: { self.now })
        var mutations: [Int64?] = []
        state.onCategoryMutation = { deletedID in
            mutations.append(deletedID)
            try? await addState.reload()
        }

        let created = await state.createCategory(name: "Travel")
        XCTAssertTrue(created)
        let categories = try await store.categories()
        let category = try XCTUnwrap(categories.first { $0.name == "Travel" })
        let renamed = await state.renameCategory(categoryID: category.id, name: "Trips")
        XCTAssertTrue(renamed)
        XCTAssertEqual(addState.categories.first { $0.id == category.id }?.name, "Trips")
        let deleted = await state.deleteCategory(categoryID: category.id, confirmed: true)
        XCTAssertTrue(deleted)
        XCTAssertFalse(addState.categories.contains { $0.id == category.id })
        XCTAssertEqual(mutations.count, 3)
        XCTAssertNil(mutations[0])
        XCTAssertNil(mutations[1])
        XCTAssertEqual(mutations[2], category.id)
    }

    func testLibrarySpeakEntryPublishesAndClearsStartingID() async throws {
        let store = try makeStore()
        try await store.ensureDefaultCategory(now: now)
        let saved = try await store.saveEntry(
            AddEntryInput(language: .english, categoryID: 1, text: "speak me", translation: ""),
            now: now
        )
        var speakStarted = false
        var speakContinuation: CheckedContinuation<Void, Never>?
        let state = LibraryState(
            store: store,
            speak: { _, _ in
                speakStarted = true
                await withCheckedContinuation { continuation in
                    speakContinuation = continuation
                }
            }
        )

        let speaking = Task { await state.speakEntry(saved.entry) }
        while !speakStarted {
            await Task.yield()
        }
        XCTAssertEqual(state.speechStartingEntryID, saved.entry.id)
        speakContinuation?.resume()
        await speaking.value
        XCTAssertNil(state.speechStartingEntryID)
    }

    func testLibrarySpeakEntryClearsStartingIDAndPublishesWarningOnFailure() async throws {
        let store = try makeStore()
        try await store.ensureDefaultCategory(now: now)
        let saved = try await store.saveEntry(
            AddEntryInput(language: .english, categoryID: 1, text: "fail to speak", translation: ""),
            now: now
        )
        let state = LibraryState(
            store: store,
            speak: { _, _ in
                throw NSError(domain: "Phase5LibraryStateTests", code: 1)
            }
        )

        await state.speakEntry(saved.entry)

        XCTAssertEqual(state.warningMessage, AppStrings.text("朗读失败"))
        XCTAssertNil(state.speechStartingEntryID)
    }

    func testEarlierLibrarySpeechCompletionDoesNotClearLaterStartingID() async throws {
        let store = try makeStore()
        try await store.ensureDefaultCategory(now: now)
        let first = try await store.saveEntry(
            AddEntryInput(language: .english, categoryID: 1, text: "first", translation: ""),
            now: now
        )
        let second = try await store.saveEntry(
            AddEntryInput(language: .english, categoryID: 1, text: "second", translation: ""),
            now: now + 1
        )
        var firstStarted = false
        var secondStarted = false
        var firstContinuation: CheckedContinuation<Void, Never>?
        var secondContinuation: CheckedContinuation<Void, Never>?
        let state = LibraryState(
            store: store,
            speak: { text, _ in
                if text == first.entry.text {
                    firstStarted = true
                    await withCheckedContinuation { continuation in
                        firstContinuation = continuation
                    }
                } else {
                    secondStarted = true
                    await withCheckedContinuation { continuation in
                        secondContinuation = continuation
                    }
                }
            }
        )

        let firstSpeaking = Task { await state.speakEntry(first.entry) }
        while !firstStarted {
            await Task.yield()
        }
        XCTAssertEqual(state.speechStartingEntryID, first.entry.id)

        let secondSpeaking = Task { await state.speakEntry(second.entry) }
        while !secondStarted {
            await Task.yield()
        }
        XCTAssertEqual(state.speechStartingEntryID, second.entry.id)

        firstContinuation?.resume()
        await firstSpeaking.value
        XCTAssertEqual(state.speechStartingEntryID, second.entry.id)

        secondContinuation?.resume()
        await secondSpeaking.value
        XCTAssertNil(state.speechStartingEntryID)
    }

    func testCategoryMutationRefreshesReviewAndStatisticsAndRepairsOnlyDeletedScope() async throws {
        let store = try makeStore()
        try await store.ensureDefaultCategory(now: now)
        let current = try await store.createCategory(name: "Current", now: now)
        _ = try await store.saveEntry(
            AddEntryInput(language: .english, categoryID: current.id, text: "review me", translation: ""),
            now: now
        )
        let defaults = UserDefaults(suiteName: "Phase5LibraryStateTests.pageScopes")!
        defaults.removePersistentDomain(forName: "Phase5LibraryStateTests.pageScopes")
        let preferences = AppPreferences(userDefaults: defaults)
        preferences.learningLanguage = .english
        preferences.addCategoryID = current.id
        preferences.libraryCategoryID = current.id
        preferences.reviewCategoryID = current.id
        preferences.statisticsCategoryID = current.id

        let add = AddState(store: store, speak: { _, _ in }, preferences: preferences)
        let review = ReviewState(store: store, speak: { _, _ in }, preferences: preferences, now: { self.now })
        let statistics = StatisticsState(store: store, preferences: preferences, now: { Date(timeIntervalSince1970: 10) })
        let library = LibraryState(store: store, preferences: preferences, now: { self.now })
        library.onCategoryMutation = { deletedID in
            try? await add.reload()
            await review.reloadAfterCategoryMutation(deletedCategoryID: deletedID)
            await statistics.load()
        }
        try await add.reload()
        await review.load()
        await statistics.load()

        let added = await library.createCategory(name: "New")
        XCTAssertTrue(added)
        let categoriesAfterCreate = try await store.categories()
        let newCategory = try XCTUnwrap(categoriesAfterCreate.first { $0.name == "New" })
        XCTAssertTrue(review.categories.contains { $0.id == newCategory.id })
        XCTAssertTrue(statistics.categories.contains { $0.id == newCategory.id })
        XCTAssertEqual(review.selectedCategoryID, current.id)
        XCTAssertEqual(statistics.selectedCategoryID, current.id)

        let renamed = await library.renameCategory(categoryID: newCategory.id, name: "Renamed")
        XCTAssertTrue(renamed)
        XCTAssertEqual(review.categories.first { $0.id == newCategory.id }?.name, "Renamed")
        XCTAssertEqual(statistics.categories.first { $0.id == newCategory.id }?.name, "Renamed")

        review.selectedLanguage = .english
        review.selectedCategoryID = current.id
        await review.start()
        XCTAssertEqual(review.lockedCategoryID, current.id)
        let deletedCurrent = await library.deleteCategory(categoryID: current.id, confirmed: true)
        XCTAssertTrue(deletedCurrent)
        XCTAssertNil(preferences.reviewCategoryID)
        XCTAssertNil(preferences.statisticsCategoryID)
        XCTAssertNil(review.lockedCategoryID)
        XCTAssertNil(review.selectedCategoryID)
        XCTAssertNil(statistics.selectedCategoryID)

        let retained = try await store.createCategory(name: "Retained", now: now)
        let removed = try await store.createCategory(name: "Removed", now: now + 1)
        preferences.addCategoryID = retained.id
        preferences.libraryCategoryID = retained.id
        preferences.reviewCategoryID = retained.id
        preferences.statisticsCategoryID = retained.id
        review.selectedCategoryID = retained.id
        statistics.selectedCategoryID = retained.id
        let deletedRemoved = await library.deleteCategory(categoryID: removed.id, confirmed: true)
        XCTAssertTrue(deletedRemoved)
        XCTAssertEqual(preferences.addCategoryID, retained.id)
        XCTAssertEqual(preferences.libraryCategoryID, retained.id)
        XCTAssertEqual(preferences.reviewCategoryID, retained.id)
        XCTAssertEqual(preferences.statisticsCategoryID, retained.id)
        XCTAssertEqual(review.selectedCategoryID, retained.id)
        XCTAssertEqual(statistics.selectedCategoryID, retained.id)
    }

    func testManagementReloadLoadsCategoriesWithoutResettingLibraryQueryState() async throws {
        let store = try makeStore()
        try await store.ensureDefaultCategory(now: now)
        _ = try await store.saveEntry(AddEntryInput(language: .english, categoryID: 1, text: "hello", translation: ""), now: now)
        let state = LibraryState(store: store, now: { self.now })
        state.selectedLanguage = .english
        await state.refresh()
        state.selectedIDs = Set(state.entries.map(\.id))
        _ = try await store.createCategory(name: "Travel", now: now)

        await state.reloadCategoriesOnly()

        XCTAssertTrue(state.categories.contains { $0.name == "Travel" })
        XCTAssertEqual(state.selectedIDs, Set([1]))
        XCTAssertEqual(state.entries.map(\.text), ["hello"])
    }

    @MainActor
    func testSelectionModeTogglesRows() throws {
        let state = LibraryState(store: try makeStore())

        state.beginSelectionMode(selecting: 10)
        XCTAssertTrue(state.isSelectionMode)
        XCTAssertEqual(state.selectedIDs, [10])

        state.toggleSelection(11)
        XCTAssertEqual(state.selectedIDs, [10, 11])

        state.toggleSelection(10)
        XCTAssertEqual(state.selectedIDs, [11])

        state.toggleSelection(11)
        XCTAssertFalse(state.isSelectionMode)
        XCTAssertTrue(state.selectedIDs.isEmpty)
    }

    @MainActor
    func testBeginningSelectionModeWithEntrySelectsThatEntryAtomically() throws {
        let state = LibraryState(store: try makeStore())

        state.beginSelectionMode(selecting: 42)

        XCTAssertTrue(state.isSelectionMode)
        XCTAssertEqual(state.selectedIDs, [42])
    }

    @MainActor
    func testBeginningSelectionModeWithEntryPreservesSearchForManagementScope() throws {
        let state = LibraryState(store: try makeStore())
        state.searchText = "hello"

        state.beginSelectionMode(selecting: 42)

        XCTAssertTrue(state.isSelectionMode)
        XCTAssertEqual(state.searchText, "hello")
        XCTAssertEqual(state.selectedIDs, [42])
    }

    func testHomeSelectionIsBlockedDuringRecordingOrRecognition() {
        XCTAssertFalse(ContentView.canBeginHomeSelection(isMicrophonePressed: true, isRecognizing: false))
        XCTAssertFalse(ContentView.canBeginHomeSelection(isMicrophonePressed: false, isRecognizing: true))
        XCTAssertTrue(ContentView.canBeginHomeSelection(isMicrophonePressed: false, isRecognizing: false))
    }

    @MainActor
    func testResettingSelectedFiltersKeepsSearchText() throws {
        let state = LibraryState(store: try makeStore())
        state.searchText = "hello"
        state.selectedCategoryID = 9
        state.selectedType = .sentence
        state.selectedProgress = .learning

        state.resetSelectedFilters()

        XCTAssertEqual(state.searchText, "hello")
        XCTAssertNil(state.selectedCategoryID)
        XCTAssertEqual(state.selectedType, .all)
        XCTAssertEqual(state.selectedProgress, .all)
    }

    @MainActor
    func testEndingSelectionClearsSelectionWithoutChangingFilters() throws {
        let state = LibraryState(store: try makeStore())
        state.selectedCategoryID = 9
        state.selectedType = .sentence
        state.selectedProgress = .learning
        state.beginSelectionMode(selecting: 10)

        state.endSelectionMode()

        XCTAssertFalse(state.isSelectionMode)
        XCTAssertTrue(state.selectedIDs.isEmpty)
        XCTAssertEqual(state.selectedCategoryID, 9)
        XCTAssertEqual(state.selectedType, .sentence)
        XCTAssertEqual(state.selectedProgress, .learning)
    }

    func testNewLibraryVisitDoesNotRestorePersistedFilterValues() async throws {
        let defaults = UserDefaults(suiteName: "Phase5LibraryStateTests.transientFilters")!
        defaults.removePersistentDomain(forName: "Phase5LibraryStateTests.transientFilters")
        let preferences = AppPreferences(userDefaults: defaults)
        preferences.learningLanguage = .english
        preferences.libraryCategoryID = 9
        preferences.libraryType = .sentence
        preferences.libraryProgress = .learning

        let state = LibraryState(store: try makeStore(), preferences: preferences)
        await state.load()

        XCTAssertNil(state.selectedCategoryID)
        XCTAssertEqual(state.selectedType, .all)
        XCTAssertEqual(state.selectedProgress, .all)
        XCTAssertEqual(state.searchText, "")
    }

    func testLanguageAndQueryChangesClearSelectionImmediately() async throws {
        let store = try makeStore()
        let state = LibraryState(store: store, now: { self.now })
        state.selectedLanguage = .english
        state.selectedIDs = [1, 2]
        state.searchText = "hello"
        XCTAssertTrue(state.selectedIDs.isEmpty)
        state.selectedIDs = [1]
        state.selectedType = .sentence
        XCTAssertTrue(state.selectedIDs.isEmpty)
        state.selectedIDs = [1]
        await state.languageChanged(.spanish)
        XCTAssertTrue(state.selectedIDs.isEmpty)
    }

    func testPagingIsCappedAndDeduplicated() async throws {
        let store = try makeStore()
        try await store.ensureDefaultCategory(now: now)
        for id in 1...301 {
            _ = try await store.saveEntry(AddEntryInput(language: .english, categoryID: 1, text: "entry-\(id)", translation: ""), now: Int64(id))
        }
        let state = LibraryState(store: store, now: { self.now })
        state.selectedLanguage = .english
        await state.refresh()
        for _ in 0..<10 { await state.loadMore() }
        XCTAssertLessThanOrEqual(state.entries.count, 300)
        XCTAssertEqual(state.entries.map(\.id).count, Set(state.entries.map(\.id)).count)
        XCTAssertTrue(state.entries.contains { $0.id == 1 })
    }

    func testSelectAllAndInvertUseCompleteMatchingIDs() async throws {
        let store = try makeStore()
        try await store.ensureDefaultCategory(now: now)
        for id in 1...3 {
            _ = try await store.saveEntry(AddEntryInput(language: .english, categoryID: 1, text: "entry-\(id)", translation: ""), now: Int64(id))
        }
        let state = LibraryState(store: store, now: { self.now })
        state.selectedLanguage = .english
        await state.refresh()
        XCTAssertEqual(state.entries.count, 3)
        await state.selectAll()
        XCTAssertEqual(state.selectedIDs, Set([1, 2, 3]))
        await state.invertSelection()
        XCTAssertTrue(state.selectedIDs.isEmpty)
    }

    func testPagingUses100Then50AndPrefetchesNearLoadedTail() async throws {
        let store = try makeStore()
        try await store.ensureDefaultCategory(now: now)
        for id in 1...151 {
            _ = try await store.saveEntry(
                AddEntryInput(language: .english, categoryID: 1, text: "entry-\(id)", translation: ""),
                now: Int64(id)
            )
        }
        let state = LibraryState(store: store, now: { self.now })
        state.selectedLanguage = .english
        await state.refresh()

        XCTAssertEqual(state.entries.count, 100)
        XCTAssertTrue(state.shouldPrefetch(at: 70))
        XCTAssertFalse(state.shouldPrefetch(at: 69))
        await state.loadMoreIfNeeded(at: 70)
        XCTAssertEqual(state.entries.count, 150)
        XCTAssertTrue(state.hasMore)
        await state.loadMoreIfNeeded(at: 120)
        XCTAssertEqual(state.entries.count, 151)
        XCTAssertFalse(state.hasMore)
    }

    func testLibraryEditUsesLatestIDValueAndPreservesDraftOnFailure() async throws {
        let store = try makeStore()
        try await store.ensureDefaultCategory(now: now)
        let travel = try await store.createCategory(name: "Travel", now: now)
        _ = try await store.saveEntry(AddEntryInput(language: .english, categoryID: 1, text: "entry", translation: "old"), now: now)
        let state = LibraryState(store: store, now: { self.now })
        state.selectedLanguage = .english
        await state.refresh()
        guard let entry = state.entries.first else { return XCTFail("entry missing") }

        _ = try await store.editEntry(entryID: entry.id, language: .english, text: "newest", categoryID: travel.id, updatedAt: now + 1)
        state.errorMessage = "旧错误"
        let opening = Task { await state.beginEditing(entryID: entry.id) }
        await Task.yield()
        XCTAssertNil(state.errorMessage)
        await opening.value
        await state.beginEditing(entryID: entry.id)
        XCTAssertEqual(state.editingEntryID, entry.id)
        XCTAssertEqual(state.draftText, "newest")
        XCTAssertEqual(state.draftCategoryID, travel.id)

        state.cancelEditing()
        await state.beginEditing(entryID: entry.id)
        XCTAssertEqual(state.draftCategoryID, travel.id)

        state.draftText = "changed"
        state.failurePoint = .afterEntryEdit
        let editSucceeded = await state.saveEdit()
        XCTAssertFalse(editSucceeded)
        XCTAssertEqual(state.editingEntryID, entry.id)
        XCTAssertEqual(state.draftText, "changed")
        XCTAssertNotNil(state.errorMessage)
        XCTAssertFalse(state.isSavingEdit)

        state.failurePoint = nil
        let retrySucceeded = await state.saveEdit()
        XCTAssertTrue(retrySucceeded)
        XCTAssertNil(state.editingEntryID)
        XCTAssertFalse(state.isSavingEdit)

        await state.beginEditing(entryID: entry.id)
        XCTAssertEqual(state.draftText, "changed")
        XCTAssertEqual(state.draftCategoryID, travel.id)
        state.cancelEditing()
        await state.beginEditing(entryID: 999)
        XCTAssertNil(state.editingEntryID)
        XCTAssertNotNil(state.errorMessage)

        state.selectedIDs = [entry.id]
        state.failurePoint = .afterBatchDelete
        let deleteSucceeded = await state.deleteSelected()
        XCTAssertFalse(deleteSucceeded)
        XCTAssertEqual(state.selectedIDs, Set([entry.id]))
        XCTAssertNotNil(state.errorMessage)
    }

    func testSuccessfulBatchDeletePublishesStatusMessage() async throws {
        let store = try makeStore()
        try await store.ensureDefaultCategory(now: now)
        _ = try await store.saveEntry(
            AddEntryInput(language: .english, categoryID: 1, text: "entry", translation: ""),
            now: now
        )
        let state = LibraryState(store: store, now: { self.now })
        state.selectedLanguage = .english
        await state.refresh()
        guard let entry = state.entries.first else { return XCTFail("entry missing") }

        let deleted = await state.deleteEntries([entry.id])
        XCTAssertTrue(deleted)
        XCTAssertEqual(state.statusMessage, AppStrings.text("已删除 1 条"))
    }

    func testSingleDeleteCanBeUndone() async throws {
        let store = try makeStore()
        try await store.ensureDefaultCategory(now: now)
        let saved = try await store.saveEntry(
            AddEntryInput(language: .english, categoryID: 1, text: "entry", translation: ""),
            now: now
        )
        let state = LibraryState(store: store, now: { self.now })
        state.selectedLanguage = .english
        await state.refresh()

        let deletion = await state.deleteEntryForUndo(saved.entry.id)
        XCTAssertNotNil(deletion)
        let afterDelete = try await store.snapshot()
        XCTAssertTrue(afterDelete.entries.isEmpty)

        let restored = await state.undoDelete(try XCTUnwrap(deletion))
        XCTAssertTrue(restored)
        let afterUndo = try await store.snapshot()
        XCTAssertEqual(afterUndo.entries.map(\.id), [saved.entry.id])
        XCTAssertEqual(state.entries.map(\.id), [saved.entry.id])
    }

    func testFilterChangeAutomaticallyRefreshesAndClearsSelection() async throws {
        let store = try makeStore()
        try await store.ensureDefaultCategory(now: now)
        _ = try await store.saveEntry(AddEntryInput(language: .english, categoryID: 1, text: "word", translation: ""), now: 1)
        _ = try await store.saveEntry(AddEntryInput(language: .english, categoryID: 1, text: "a sentence here", translation: ""), now: 2)
        let state = LibraryState(store: store, now: { self.now })
        state.selectedLanguage = .english
        await state.refresh()
        XCTAssertEqual(state.entries.count, 2)
        state.selectedIDs = Set(state.entries.map(\.id))
        state.selectedType = .sentence
        try await Task.sleep(for: .milliseconds(30))
        XCTAssertTrue(state.selectedIDs.isEmpty)
        XCTAssertEqual(state.entries.map(\.type), ["SENTENCE"])
    }

    func testLibraryRetrainSupportsUndoAndCommitsOnFlush() async throws {
        let store = try makeStore()
        try await store.ensureDefaultCategory(now: now)
        let payload = BackupPayload(
            manifest: BackupManifest(formatVersion: 2, appVersion: "test", createdAt: now, categoryCount: 1, entryCount: 1, reviewLogCount: 0),
            categories: [BackupCategoryDTO(id: 1, name: "General", isDefault: 1, sortOrder: 0, createdAt: 1)],
            entries: [
                BackupEntryDTO(
                    id: 10, type: "SENTENCE", text: "Completed phrase", translation: "已完成短语", notes: nil,
                    categoryId: 1, tags: "[]", weight: 50, level: 4, streak: 3,
                    nextReviewAt: now + 86_400_000, lastReviewedAt: now - 86_400_000, isMastered: true,
                    totalReviews: 5, correctReviews: 4, createdAt: 1, updatedAt: 1, phonetic: nil,
                    targetLanguageCode: "en-US", easinessFactor: 2.5, currentInterval: 10 * 86_400_000,
                    maxLevelReached: 4, lastGrade: 3, directCapturedAt: 1
                )
            ],
            reviewLogs: []
        )
        try await store.restoreBackup(payload)

        let state = LibraryState(store: store, now: { self.now })
        state.selectedLanguage = .english
        await state.refresh()
        XCTAssertEqual(state.entries.first?.isMastered, true)

        state.requestRetrain(entryID: 10)
        XCTAssertEqual(state.pendingRetrainEntryID, 10)
        state.undoRetrain()
        XCTAssertNil(state.pendingRetrainEntryID)
        let afterUndo = try await store.entry(entryID: 10, language: .english)
        XCTAssertTrue(afterUndo.isMastered)

        state.requestRetrain(entryID: 10)
        await state.flushPendingRetrain()
        XCTAssertNil(state.pendingRetrainEntryID)
        let afterFlush = try await store.entry(entryID: 10, language: .english)
        XCTAssertFalse(afterFlush.isMastered)
        XCTAssertEqual(afterFlush.level, 2)
        XCTAssertEqual(afterFlush.currentInterval, 86_400_000)
    }

    private func makeStore() throws -> PhraseStore {
        let configuration = ModelConfiguration(isStoredInMemoryOnly: true, cloudKitDatabase: .none)
        return PhraseStore(modelContainer: try ModelContainer(for: Category.self, Entry.self, ReviewLog.self, RadioExposure.self, configurations: configuration))
    }
}
