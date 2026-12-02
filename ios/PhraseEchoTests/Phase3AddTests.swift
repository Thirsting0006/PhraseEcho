import XCTest
import SwiftData
import SwiftUI
import UIKit
@testable import PhraseEcho

final class Phase3AddTests: XCTestCase {
    private func makeStore() throws -> PhraseStore {
        let configuration = ModelConfiguration(isStoredInMemoryOnly: true, cloudKitDatabase: .none)
        let container = try ModelContainer(for: Category.self, Entry.self, ReviewLog.self, RadioExposure.self, configurations: configuration)
        return PhraseStore(modelContainer: container)
    }

    private func bootstrap(_ store: PhraseStore) async throws {
        try await store.ensureDefaultCategory(now: 1_000)
    }

    func testFreshBootstrapIsIdempotentAndPersistsAcrossDiskReopen() async throws {
        let url = FileManager.default.temporaryDirectory
            .appendingPathComponent("phase3-bootstrap-\(UUID().uuidString)")
            .appendingPathExtension("store")
        defer {
            try? FileManager.default.removeItem(at: url)
            try? FileManager.default.removeItem(at: URL(fileURLWithPath: url.path + "-shm"))
            try? FileManager.default.removeItem(at: URL(fileURLWithPath: url.path + "-wal"))
            try? FileManager.default.removeItem(at: url.appendingPathExtension("shm"))
            try? FileManager.default.removeItem(at: url.appendingPathExtension("wal"))
        }
        let configuration = ModelConfiguration("Phase3Bootstrap", schema: Schema([Category.self, Entry.self, ReviewLog.self]), url: url, allowsSave: true, cloudKitDatabase: .none)
        do {
            let first = PhraseStore(modelContainer: try ModelContainer(for: Category.self, Entry.self, ReviewLog.self, RadioExposure.self, configurations: configuration))
            try await bootstrap(first)
            try await bootstrap(first)
            let firstCategories = try await first.snapshot().categories
            XCTAssertEqual(firstCategories.map(\.id), [1])
        }

        let reopened = PhraseStore(modelContainer: try ModelContainer(for: Category.self, Entry.self, ReviewLog.self, RadioExposure.self, configurations: configuration))
        try await bootstrap(reopened)
        let categories = try await reopened.snapshot().categories
        XCTAssertEqual(categories.map(\.id), [1])
        XCTAssertEqual(categories.first?.name, "General")
        XCTAssertEqual(categories.first?.isDefault, 1)
    }

    func testNewEntryPersistsCanonicalFieldsAndWeight() async throws {
        let store = try makeStore()
        try await bootstrap(store)
        let result = try await store.saveEntry(AddEntryInput(language: .english, categoryID: 1, text: "  hello  ", translation: "  hola  "), now: 10_000)
        XCTAssertFalse(result.updatedExisting)
        XCTAssertEqual(result.entry.text, "hello")
        XCTAssertEqual(result.entry.translation, "hola")
        XCTAssertEqual(result.entry.targetLanguageCode, "en-US")
        XCTAssertEqual(result.entry.type, "WORD")
        XCTAssertEqual(result.entry.weight, 70)
        XCTAssertEqual(result.entry.tags, "[]")
        XCTAssertEqual(result.entry.level, 1)
        XCTAssertEqual(result.entry.streak, 0)
        XCTAssertEqual(result.entry.totalReviews, 0)
        XCTAssertEqual(result.entry.correctReviews, 0)
        XCTAssertEqual(result.entry.directCapturedAt, 10_000)
        XCTAssertEqual(result.entry.nextReviewAt, 10_000 + 4 * 60 * 60 * 1000)
        XCTAssertEqual(result.entry.createdAt, 10_000)
        XCTAssertEqual(result.entry.updatedAt, 10_000)
    }

    func testDuplicateSameLanguageMergesAndWritesGoodLogAtomically() async throws {
        let configuration = ModelConfiguration(isStoredInMemoryOnly: true, cloudKitDatabase: .none)
        let container = try ModelContainer(for: Category.self, Entry.self, ReviewLog.self, RadioExposure.self, configurations: configuration)
        let context = ModelContext(container)
        context.insert(Category(id: 1, name: "General", isDefault: 1, createdAt: 1))
        context.insert(Category(id: 2, name: "Travel", isDefault: 0, createdAt: 2))
        try context.save()
        let store = PhraseStore(modelContainer: container)
        let first = try await store.saveEntry(AddEntryInput(language: .english, categoryID: 1, text: "Hello", translation: "你好"), now: 10_000).entry
        let reviewed = try await store.submitReview(entryID: first.id, grade: .fuzzy, now: 15_000)
        let updated = try await store.saveEntry(AddEntryInput(language: .english, categoryID: 2, text: "  hello ", translation: "世界"), now: 20_000).entry
        XCTAssertTrue(updated.id == first.id)
        XCTAssertEqual(updated.text, first.text)
        XCTAssertEqual(updated.categoryID, first.categoryID)
        XCTAssertEqual(updated.createdAt, first.createdAt)
        XCTAssertEqual(updated.weight, first.weight)
        XCTAssertEqual(updated.type, "WORD")
        XCTAssertEqual(updated.translation, "你好 // 世界")
        XCTAssertEqual(updated.updatedAt, 20_000)
        XCTAssertEqual(updated.nextReviewAt, reviewed.nextReviewAt)
        XCTAssertEqual(updated.totalReviews, reviewed.totalReviews + 1)
        XCTAssertEqual(updated.correctReviews, reviewed.correctReviews + 1)
        XCTAssertEqual(updated.level, reviewed.level)
        XCTAssertEqual(updated.streak, reviewed.streak)
        XCTAssertEqual(updated.isMastered, reviewed.isMastered)
        XCTAssertEqual(updated.lastReviewedAt, reviewed.lastReviewedAt)
        XCTAssertEqual(updated.easinessFactor, reviewed.easinessFactor, accuracy: 0.0001)
        XCTAssertEqual(updated.currentInterval, reviewed.currentInterval)
        XCTAssertEqual(updated.maxLevelReached, reviewed.maxLevelReached)
        XCTAssertEqual(updated.lastGrade, reviewed.lastGrade)
        let snapshot = try await store.snapshot()
        XCTAssertEqual(snapshot.reviewLogs.count, 2)
        XCTAssertEqual(snapshot.reviewLogs.first?.grade, ReviewGrade.fuzzy.rawValue)
        XCTAssertEqual(snapshot.reviewLogs.last?.grade, ReviewGrade.good.rawValue)
        XCTAssertEqual(snapshot.reviewLogs.last?.levelBefore, reviewed.level)
        XCTAssertEqual(snapshot.reviewLogs.last?.levelAfter, reviewed.level)
    }

    func testDuplicateWithEmptyTranslationPreservesExistingTranslation() async throws {
        let store = try makeStore()
        try await bootstrap(store)
        _ = try await store.saveEntry(AddEntryInput(language: .english, categoryID: 1, text: "keep", translation: "existing"), now: 1_000)
        let result = try await store.saveEntry(AddEntryInput(language: .english, categoryID: 1, text: "keep", translation: "   "), now: 2_000)
        XCTAssertEqual(result.entry.translation, "existing")
    }

    func testDuplicateIsLanguageIsolatedAndValidationIsVisible() async throws {
        let store = try makeStore()
        try await bootstrap(store)
        let english = try await store.saveEntry(AddEntryInput(language: .english, categoryID: 1, text: "same", translation: ""), now: 1_000).entry
        let spanish = try await store.saveEntry(AddEntryInput(language: .spanish, categoryID: 1, text: "same", translation: ""), now: 2_000).entry
        XCTAssertNotEqual(english.id, spanish.id)
        let entries = try await store.snapshot().entries
        XCTAssertEqual(entries.count, 2)

        do {
            _ = try await store.saveEntry(AddEntryInput(language: .english, categoryID: 1, text: " \n\t", translation: ""), now: 3_000)
            XCTFail("blank text should fail")
        } catch {
            XCTAssertEqual(error as? PhraseStoreError, .emptyText)
        }
        do {
            _ = try await store.saveEntry(AddEntryInput(language: .english, categoryID: 404, text: "text", translation: ""), now: 3_000)
            XCTFail("unknown category should fail")
        } catch {
            XCTAssertEqual(error as? PhraseStoreError, .categoryNotFound(404))
        }
        do {
            _ = try await store.saveEntry(AddEntryInput(language: .english, categoryID: 1, text: String(repeating: "x", count: 501), translation: ""), now: 3_000)
            XCTFail("long text should fail")
        } catch {
            XCTAssertEqual(error as? PhraseStoreError, .textTooLong)
        }
        do {
            _ = try await store.saveEntry(AddEntryInput(language: .english, categoryID: 1, text: "text", translation: String(repeating: "x", count: 1001)), now: 3_000)
            XCTFail("long translation should fail")
        } catch {
            XCTAssertEqual(error as? PhraseStoreError, .translationTooLong)
        }
    }

    @MainActor
    func testInitialLoadReportsCategoryBootstrapFailure() async throws {
        let configuration = ModelConfiguration(isStoredInMemoryOnly: true, cloudKitDatabase: .none)
        let container = try ModelContainer(
            for: Category.self,
            Entry.self,
            ReviewLog.self,
            RadioExposure.self,
            configurations: configuration
        )
        let context = ModelContext(container)
        context.insert(Category(id: 9, name: "Other", isDefault: 1, createdAt: 1))
        try context.save()
        let store = PhraseStore(modelContainer: container)
        let suite = "Phase3AddTests.initialOrder.\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let preferences = AppPreferences(userDefaults: defaults)
        preferences.learningLanguage = .english
        preferences.addCategoryID = 9
        let state = AddState(
            store: store,
            speak: { _, _ in },
            preferences: preferences
        )

        await state.load()

        XCTAssertNotNil(state.errorMessage)
    }

    func testCategoriesQueryAndDefaultInvariantRejectsOtherDefault() async throws {
        let configuration = ModelConfiguration(isStoredInMemoryOnly: true, cloudKitDatabase: .none)
        let container = try ModelContainer(for: Category.self, Entry.self, ReviewLog.self, RadioExposure.self, configurations: configuration)
        let context = ModelContext(container)
        context.insert(Category(id: 9, name: "Other", isDefault: 1, createdAt: 1))
        try context.save()
        let store = PhraseStore(modelContainer: container)
        do {
            try await store.ensureDefaultCategory(now: 2)
            XCTFail("another default category must not be silently repaired")
        } catch {
            XCTAssertEqual(error as? PhraseStoreError, .missingDefaultCategory)
        }
        let categories = try await store.categories()
        XCTAssertEqual(categories.map(\.id), [9])
    }

    func testDuplicateLogInsertionFailureRollsBackEntryAndGoodLog() async throws {
        let store = try makeStore()
        try await bootstrap(store)
        _ = try await store.saveEntry(AddEntryInput(language: .english, categoryID: 1, text: "atomic", translation: "one"), now: 10_000)
        let before = try await store.snapshot()
        do {
            _ = try await store.saveEntry(AddEntryInput(language: .english, categoryID: 1, text: "atomic", translation: "two"), now: 20_000, failurePoint: .afterDuplicateLogInsert)
            XCTFail("injected failure should propagate")
        } catch {
            XCTAssertEqual(error as? PhraseStoreError, .injectedFailure)
        }
        let after = try await store.snapshot()
        XCTAssertEqual(after, before)
    }

    func testWeightAndTypeUseUTF16Boundaries() {
        let cases: [(String, EntryType, Int, EntryType)] = [
            (String(repeating: "x", count: 5), .word, 70, .word),
            (String(repeating: "x", count: 6), .word, 50, .word),
            (String(repeating: "x", count: 10), .word, 50, .word),
            (String(repeating: "x", count: 11), .word, 30, .word),
            (String(repeating: "x", count: 25), .word, 30, .word),
            (String(repeating: "x", count: 26), .sentence, 60, .sentence),
            ("你好", .word, 70, .word),
            ("你好啊", .sentence, 60, .sentence),
            ("hello world", .sentence, 60, .sentence),
        ]
        for (text, type, weight, expectedType) in cases {
            XCTAssertEqual(WeightCalculator.calculate(text: text, type: type), weight)
            XCTAssertEqual(TextNormalizer.determineType(text), expectedType)
        }
        XCTAssertEqual(WeightCalculator.calculate(text: "😀😀😀", type: .word), 50)
        XCTAssertEqual(WeightCalculator.calculate(text: "😀😀😀😀😀😀", type: .word), 30)
    }

    @MainActor
    func testAddStateLoadBootstrapsGeneralAndDefaultsCategory() async throws {
        let store = try makeStore()
        let state = AddState(store: store, speak: { _, _ in }, now: { 1_000 })
        state.errorMessage = "stale"
        await state.load()
        XCTAssertEqual(state.categories.map(\.id), [1])
        XCTAssertEqual(state.categories.first?.name, "General")
        XCTAssertEqual(state.categoryID, 1)
        XCTAssertNil(state.errorMessage)
        state.selectedLanguage = .spanish
        state.errorMessage = "stale"
        await state.languageChanged(.english)
        XCTAssertNil(state.errorMessage)
    }

    @MainActor
    func testLanguageChangedToCurrentLanguageHasNoSideEffects() async throws {
        let store = try makeStore()
        try await bootstrap(store)
        let suite = "Phase3AddTests.sameLanguage.\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let preferences = AppPreferences(userDefaults: defaults)
        preferences.learningLanguage = .english
        var cancelCount = 0
        var prepareCount = 0
        let state = AddState(
            store: store,
            speak: { _, _ in },
            prepareRecognition: { _ in
                prepareCount += 1
                throw TestError.failure
            },
            cancelRecognition: { cancelCount += 1 },
            preferences: preferences
        )
        state.errorMessage = "keep this message"

        await state.languageChanged(.english)

        XCTAssertEqual(cancelCount, 0)
        XCTAssertEqual(prepareCount, 0)
        XCTAssertEqual(state.errorMessage, "keep this message")
        XCTAssertEqual(state.selectedLanguage, .english)
        XCTAssertEqual(preferences.learningLanguage, .english)
    }

    func testHomeActionBarUsesOneStableHeightForComposerReservation() {
        XCTAssertEqual(ContentView.homeActionBarHeight, 78)
        XCTAssertEqual(
            ContentView.homeActionBarBottomReservation(isKeyboardVisible: false),
            ContentView.homeActionBarHeight
        )
        XCTAssertEqual(
            ContentView.homeActionBarBottomReservation(isKeyboardVisible: true),
            0
        )
    }

    func testHomeComposerAppearsOnlyForTextEntryOrAnActiveDraft() {
        XCTAssertFalse(
            ContentView.shouldPresentHomeComposer(
                hasPendingText: false,
                isRecognizing: false,
                isTextEntryPresented: false
            )
        )
        XCTAssertTrue(
            ContentView.shouldPresentHomeComposer(
                hasPendingText: false,
                isRecognizing: false,
                isTextEntryPresented: true
            )
        )
        XCTAssertTrue(
            ContentView.shouldPresentHomeComposer(
                hasPendingText: true,
                isRecognizing: false,
                isTextEntryPresented: false
            )
        )
        XCTAssertTrue(
            ContentView.shouldPresentHomeComposer(
                hasPendingText: false,
                isRecognizing: true,
                isTextEntryPresented: false
            )
        )
    }

    @MainActor
    func testWrappingDoneTextViewTreatsReturnAsCompletion() {
        var text = "hello"
        var isFocused = true
        let field = WrappingDoneTextView(
            text: Binding(get: { text }, set: { text = $0 }),
            isFocused: Binding(get: { isFocused }, set: { isFocused = $0 }),
            maxLines: 3
        )
        let coordinator = WrappingDoneTextView.Coordinator(parent: field)
        let textView = UITextView()
        textView.text = text

        XCTAssertFalse(
            coordinator.textView(
                textView,
                shouldChangeTextIn: NSRange(location: text.utf16.count, length: 0),
                replacementText: "\n"
            )
        )
        XCTAssertEqual(textView.text, "hello")
        XCTAssertFalse(isFocused)
    }

    func testScrollToTopButtonAppearsAfterOneViewport() {
        XCTAssertFalse(
            ContentView.hasScrolledBeyondFirstViewport(
                contentOffsetY: 699,
                contentInsetTop: 100,
                viewportHeight: 800
            )
        )
        XCTAssertTrue(
            ContentView.hasScrolledBeyondFirstViewport(
                contentOffsetY: 701,
                contentInsetTop: 100,
                viewportHeight: 800
            )
        )
        XCTAssertFalse(
            ContentView.hasScrolledBeyondFirstViewport(
                contentOffsetY: 100,
                contentInsetTop: 100,
                viewportHeight: 0
            )
        )
    }

    func testHomeBrowseTrailingActionSharesReviewAndScrollToTopSlot() {
        XCTAssertEqual(
            ContentView.homeBrowseTrailingAction(hasScrolledBeyondFirstViewport: false),
            .review
        )
        XCTAssertEqual(
            ContentView.homeBrowseTrailingAction(hasScrolledBeyondFirstViewport: true),
            .scrollToTop
        )
    }

    func testHomeBrowseTrailingActionDoesNotChangeDuringUpwardScrolling() {
        XCTAssertEqual(
            ContentView.homeBrowseTrailingActionDuringScroll(
                currentAction: .scrollToTop,
                startingOffset: 1_200,
                currentOffset: 900,
                viewportHeight: 800
            ),
            .scrollToTop
        )
    }

    func testHomeBrowseTrailingActionRestoresScrollToTopWhenScrollingResumes() {
        XCTAssertEqual(
            ContentView.homeBrowseTrailingActionDuringScroll(
                currentAction: .review,
                startingOffset: 1_200,
                currentOffset: 1_199,
                viewportHeight: 800
            ),
            .scrollToTop
        )
    }

    func testHomeBrowseTrailingActionChangesOnlyAfterScrollStops() {
        XCTAssertEqual(
            ContentView.homeBrowseTrailingActionAfterScrollEnds(
                currentAction: .scrollToTop,
                startingOffset: 1_200,
                endingOffset: 1_137,
                viewportHeight: 800
            ),
            .scrollToTop
        )
        XCTAssertEqual(
            ContentView.homeBrowseTrailingActionAfterScrollEnds(
                currentAction: .scrollToTop,
                startingOffset: 1_200,
                endingOffset: 1_136,
                viewportHeight: 800
            ),
            .review
        )
        XCTAssertEqual(
            ContentView.homeBrowseTrailingActionAfterScrollEnds(
                currentAction: .scrollToTop,
                startingOffset: 1_200,
                endingOffset: 700,
                viewportHeight: 800
            ),
            .review
        )
        XCTAssertEqual(
            ContentView.homeBrowseTrailingActionAfterScrollEnds(
                currentAction: .review,
                startingOffset: 900,
                endingOffset: 964,
                viewportHeight: 800
            ),
            .scrollToTop
        )
    }

    @MainActor
    func testAddStateStartsWithPersistedHomeScope() throws {
        let suite = "Phase3AddTests.homeScope.\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let preferences = AppPreferences(userDefaults: defaults)
        preferences.learningLanguage = .english
        preferences.addCategoryID = 7

        let state = AddState(
            store: try makeStore(),
            speak: { _, _ in },
            preferences: preferences
        )

        XCTAssertEqual(state.selectedLanguage, .english)
        XCTAssertEqual(state.categoryID, 7)
    }

    @MainActor
    func testClearingOriginalAlsoClearsTranslation() throws {
        let state = AddState(store: try makeStore(), speak: { _, _ in })
        state.text = "hello"
        state.translation = "hola"

        state.text = ""

        XCTAssertEqual(state.translation, "")
    }

    @MainActor
    func testAddStateSaveFailurePreservesFormAndDoesNotSpeak() async throws {
        let store = try makeStore()
        try await bootstrap(store)
        var spoken = false
        let state = AddState(store: store, speak: { _, _ in spoken = true }, now: { 1_000 })
        state.selectedLanguage = .english
        state.categoryID = 1
        state.text = "   "
        state.translation = "keep"
        state.statusMessage = "stale"
        state.warningMessage = "stale"
        await state.save()
        XCTAssertEqual(state.text, "   ")
        XCTAssertEqual(state.translation, "keep")
        XCTAssertFalse(spoken)
        XCTAssertNotNil(state.errorMessage)
        XCTAssertNil(state.statusMessage)
        XCTAssertNil(state.warningMessage)
    }

    @MainActor
    func testAddStateSuccessClearsDraftAndTTSFailureIsWarning() async throws {
        let store = try makeStore()
        try await bootstrap(store)
        let state = AddState(store: store, speak: { _, _ in throw TestError.failure }, now: { 1_000 })
        state.selectedLanguage = .english
        state.categoryID = 1
        state.text = "hello"
        state.translation = "hola"
        state.statusMessage = "stale"
        state.errorMessage = "stale"
        state.warningMessage = "stale"
        await state.save()
        XCTAssertEqual(state.text, "")
        XCTAssertEqual(state.translation, "")
        let snapshot = try await store.snapshot()
        XCTAssertEqual(snapshot.entries.map(\.text), ["hello"])
        XCTAssertEqual(state.warningMessage, AppStrings.text("已保存但朗读失败"))
        XCTAssertNil(state.errorMessage)
    }

    @MainActor
    func testTTSLocalePolicyAllowsExactThenBaseButNeverCrossLanguage() {
        for language in SupportedLanguage.allCases {
            XCTAssertEqual(
                TextToSpeechService.voiceLocaleCandidates(for: language),
                [language.code, language.baseLanguageCode]
            )
            XCTAssertEqual(try? TextToSpeechService.selectVoiceLocale(language: language, availableLocales: [language.code]), language.code)
            XCTAssertEqual(try? TextToSpeechService.selectVoiceLocale(language: language, availableLocales: [language.baseLanguageCode]), language.baseLanguageCode)
            XCTAssertThrowsError(try TextToSpeechService.selectVoiceLocale(language: language, availableLocales: ["en-US" == language.code ? "es-ES" : "en-US"]))
        }
        XCTAssertEqual(try? TextToSpeechService.selectVoiceLocale(language: .spanish, availableLocales: ["es-MX"]), "es")
        XCTAssertThrowsError(try TextToSpeechService.selectVoiceLocale(language: .spanish, availableLocales: ["en-US"]))
    }

    @MainActor
    func testAddStateHasPendingTextUsesTrimmedDraft() throws {
        let state = AddState(store: try makeStore(), speak: { _, _ in })

        XCTAssertFalse(state.hasPendingText)
        state.text = "  \n\t"
        XCTAssertFalse(state.hasPendingText)
        state.text = "  hello  "
        XCTAssertTrue(state.hasPendingText)
    }

    @MainActor
    func testAddStateSpeakDraftUsesSelectedLanguageAndPreservesDraftOnFailure() async throws {
        let store = try makeStore()
        var spokenLanguage: SupportedLanguage?
        let state = AddState(store: store, speak: { _, language in spokenLanguage = language })
        state.selectedLanguage = .japanese
        state.text = "  こんにちは  "

        await state.speakDraft()

        XCTAssertEqual(spokenLanguage, .japanese)
        XCTAssertEqual(state.text, "  こんにちは  ")
        XCTAssertNil(state.warningMessage)

        let failingState = AddState(store: store, speak: { _, _ in throw TestError.failure })
        failingState.selectedLanguage = .japanese
        failingState.text = "keep draft"
        await failingState.speakDraft()

        XCTAssertEqual(failingState.text, "keep draft")
        XCTAssertEqual(failingState.warningMessage, AppStrings.text("朗读失败"))
    }

    private enum TestError: Error { case failure }
}
