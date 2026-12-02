import XCTest
import SwiftData
@testable import PhraseEcho

final class Phase6CoreTests: XCTestCase {
    func testPreferencesRoundTripAndRestoreDefaultsWithoutPersistingKey() throws {
        let suite = "Phase6Preferences-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let preferences = AppPreferences(userDefaults: defaults)

        XCTAssertNil(preferences.learningLanguage)
        XCTAssertEqual(preferences.translationTarget, .followSystem)
        preferences.learningLanguage = .japanese
        preferences.translationTarget = .manual(.spanish)
        preferences.addCategoryID = 42
        preferences.reviewCategoryID = 7
        preferences.libraryCategoryID = 9
        preferences.libraryType = .sentence
        preferences.libraryProgress = .learning
        XCTAssertEqual(preferences.learningLanguage, .japanese)
        XCTAssertEqual(preferences.translationTarget, .manual(.spanish))
        XCTAssertEqual(preferences.addCategoryID, 42)
        XCTAssertEqual(preferences.libraryType, .sentence)

        defaults.set("not-a-language", forKey: "learningLanguage")
        XCTAssertNil(preferences.learningLanguage)
        preferences.resetDataFiltersAfterRestore()
        XCTAssertEqual(preferences.addCategoryID, 1)
        XCTAssertNil(preferences.reviewCategoryID)
        XCTAssertNil(preferences.libraryCategoryID)
        XCTAssertEqual(preferences.libraryType, .all)
        XCTAssertEqual(preferences.libraryProgress, .all)
        XCTAssertFalse(defaults.dictionaryRepresentation().keys.contains { $0.localizedCaseInsensitiveContains("openrouter") || $0.localizedCaseInsensitiveContains("apikey") })
    }

    func testPreferencesRoundTripAllLearningLanguagesAndUnknownIsNil() throws {
        let suite = "Phase6PreferencesLanguages-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let preferences = AppPreferences(userDefaults: defaults)
        for language in SupportedLanguage.allCases {
            preferences.learningLanguage = language
            XCTAssertEqual(preferences.learningLanguage, language)
        }
        defaults.set("xx-XX", forKey: "learningLanguage")
        XCTAssertNil(preferences.learningLanguage)
    }

    func testKeychainUniqueAccountRoundTripAndDelete() throws {
        let service = "Phase6-\(UUID().uuidString)"
        let keychain = KeychainService(service: service, account: "openrouter-api-key-\(UUID().uuidString)")
        XCTAssertNil(try keychain.readAPIKey())
        try keychain.saveAPIKey("secret")
        XCTAssertEqual(try keychain.readAPIKey(), "secret")
        try keychain.saveAPIKey("")
        XCTAssertNil(try keychain.readAPIKey())
        try keychain.deleteAPIKey()
        XCTAssertNil(try keychain.readAPIKey())
    }

    func testCSVHeaderCRLFEscapingAndRoundTrip() throws {
        let record = CSVRecord(type: "SENTENCE", text: "hello, \"world\"\nagain", phonetic: nil,
                               translation: "你好", notes: "line1\r\nline2", categoryName: "General",
                               weight: 70, level: 1, streak: 0, isMastered: false,
                               nextReviewAt: 0, lastReviewedAt: 0, totalReviews: 0, correctReviews: 0,
                               createdAt: 1, updatedAt: 2, targetLanguageCode: "en-US",
                               easinessFactor: 2.5, currentInterval: 0, maxLevelReached: 1, lastGrade: nil)
        let data = try CSVCodec.encode([record])
        let text = String(decoding: data, as: UTF8.self)
        XCTAssertTrue(text.hasPrefix(CSVCodec.header + "\r\n"))
        XCTAssertTrue(text.hasSuffix("\r\n"))
        let decoded = try CSVCodec.decode(data, currentLanguage: .english)
        XCTAssertEqual(decoded.records, [record])
        XCTAssertEqual(decoded.skippedCount, 0)
    }

    func testCSVLegacyDefaultsBadRowsAndLanguageMismatch() throws {
        let header = CSVCodec.header
        let old = "WORD,old,,translation,,[],General,50,3,1,false,0,0,2,1,10,11,en-US,,"
        let bad = "WORD,bad,,translation,,[],General,not-a-number,3,1,false,0,0,2,1,10,11,en-US,,"
        let overflow = "WORD,overflow,,translation,,[],General,2147483648,3,1,false,0,0,2,1,10,11,en-US,,"
        let parsed = try CSVCodec.decode(Data("\(header)\r\n\(old)\r\n\(bad)\r\n\(overflow)\r\n".utf8), currentLanguage: .english)
        XCTAssertEqual(parsed.records.count, 1)
        XCTAssertEqual(parsed.skippedCount, 2)
        XCTAssertEqual(parsed.records[0].easinessFactor, 2.5)
        XCTAssertEqual(parsed.records[0].currentInterval, 0)
        XCTAssertEqual(parsed.records[0].maxLevelReached, 3)
        XCTAssertNil(parsed.records[0].lastGrade)

        XCTAssertThrowsError(try CSVCodec.decode(Data("\(header)\r\n\(old.replacingOccurrences(of: "en-US", with: "es-ES"))\r\n".utf8), currentLanguage: .english)) { error in
            XCTAssertEqual(error as? CSVCodecError, .languageMismatch)
        }
    }

    func testCSVWhitespaceTextIsSkippedAndBlankCategoryDefaultsToGeneral() throws {
        let valid = "WORD,valid,,translation,,[],   ,50,1,0,false,0,0,0,0,1,2, en-US ,,,2.5,0,1,"
        let blankText = "WORD,   ,,translation,,[],General,50,1,0,false,0,0,0,0,1,2,en-US,,,2.5,0,1,"
        let data = Data("\(CSVCodec.header)\r\n\(blankText)\r\n\(valid)\r\n".utf8)
        let parsed = try CSVCodec.decode(data, currentLanguage: .english)
        XCTAssertEqual(parsed.records.count, 1)
        XCTAssertEqual(parsed.skippedCount, 1)
        XCTAssertEqual(parsed.records[0].categoryName, "General")
        XCTAssertEqual(parsed.records[0].targetLanguageCode, "en-US")
    }

    func testPhraseStoreCSVExportsCurrentLanguageOrderedAndImportsAtomically() async throws {
        let store = try makeStore()
        try await store.ensureDefaultCategory(now: 1)
        _ = try await store.createCategory(name: "Travel", now: 2)
        _ = try await store.saveEntry(AddEntryInput(language: .english, categoryID: 1, text: "Hello", translation: "a"), now: 10)
        _ = try await store.saveEntry(AddEntryInput(language: .spanish, categoryID: 1, text: "Hola", translation: "b"), now: 11)
        let exported = try await store.exportCSV(language: .english)
        let parsed = try CSVCodec.decode(exported, currentLanguage: .english)
        XCTAssertEqual(parsed.records.map(\.text), ["Hello"])

        let incoming = CSVRecord(type: "WORD", text: " hello ", phonetic: "/h/", translation: "updated", notes: "n", categoryName: "New",
                                 weight: 70, level: 2, streak: 1, isMastered: false, nextReviewAt: 3,
                                 lastReviewedAt: 4, totalReviews: 5, correctReviews: 4, createdAt: 5, updatedAt: 6,
                                 targetLanguageCode: "en-US", easinessFactor: 2.4, currentInterval: 7, maxLevelReached: 2, lastGrade: 3)
        let result = try await store.importCSV(records: [incoming], skipped: 2, language: .english)
        XCTAssertEqual(result.updated, 1)
        XCTAssertEqual(result.inserted, 0)
        XCTAssertEqual(result.skipped, 2)
        let snapshot = try await store.snapshot()
        XCTAssertEqual(snapshot.entries.count, 2)
        XCTAssertEqual(snapshot.entries.first(where: { $0.targetLanguageCode == "en-US" })?.translation, "updated")

        let failing = CSVRecord(type: "WORD", text: "created", phonetic: nil, translation: "x", notes: nil, categoryName: "Rollback",
                                weight: 50, level: 1, streak: 0, isMastered: false, nextReviewAt: 0, lastReviewedAt: 0,
                                totalReviews: 0, correctReviews: 0, createdAt: 9, updatedAt: 9, targetLanguageCode: "en-US",
                                easinessFactor: 2.5, currentInterval: 0, maxLevelReached: 1, lastGrade: nil)
        do {
            _ = try await store.importCSV(records: [failing], skipped: 0, language: .english, failurePoint: .afterCSVImport)
            XCTFail("injected import failure should throw")
        } catch {
            XCTAssertEqual(error as? PhraseStoreError, .injectedFailure)
        }
        let categoriesAfterFailure = try await store.categories()
        XCTAssertFalse(categoriesAfterFailure.contains { $0.name == "Rollback" })
    }

    func testPhraseStoreCSVExistingDuplicateCategoryNamesDoNotCrash() async throws {
        let store = try makeStore()
        let payload = BackupPayload(
            manifest: BackupManifest(formatVersion: 1, appVersion: "1", createdAt: 1, categoryCount: 3, entryCount: 1, reviewLogCount: 0),
            categories: [
                BackupCategoryDTO(id: 1, name: "General", isDefault: 1, sortOrder: 0, createdAt: 1),
                BackupCategoryDTO(id: 2, name: "Travel", isDefault: 0, sortOrder: 1, createdAt: 1),
                BackupCategoryDTO(id: 3, name: "travel", isDefault: 0, sortOrder: 2, createdAt: 1)
            ], entries: [BackupEntryDTO(id: 10, type: "WORD", text: "seed", translation: "x", notes: nil, categoryId: 1, tags: "[]", weight: 50, level: 1, streak: 0, nextReviewAt: 0, lastReviewedAt: 0, isMastered: false, totalReviews: 0, correctReviews: 0, createdAt: 1, updatedAt: 1, phonetic: nil, targetLanguageCode: "en-US", easinessFactor: 2.5, currentInterval: 0, maxLevelReached: 1, lastGrade: nil)], reviewLogs: [])
        try await store.restoreBackup(payload)
        let record = CSVRecord(type: "WORD", text: "new", phonetic: nil, translation: "x", notes: nil, categoryName: "TRAVEL", weight: 50, level: 1, streak: 0, isMastered: false, nextReviewAt: 0, lastReviewedAt: 0, totalReviews: 0, correctReviews: 0, createdAt: 2, updatedAt: 2, targetLanguageCode: "en-US", easinessFactor: 2.5, currentInterval: 0, maxLevelReached: 1, lastGrade: nil)
        let result = try await store.importCSV(records: [record], skipped: 0, language: .english)
        XCTAssertEqual(result.inserted, 1)
    }

    func testPhraseStoreCSVOtherLanguageSameNormalizedTextInserts() async throws {
        let store = try makeStore()
        try await store.ensureDefaultCategory(now: 1)
        _ = try await store.saveEntry(AddEntryInput(language: .english, categoryID: 1, text: "Hello", translation: "a"), now: 2)
        let record = CSVRecord(type: "WORD", text: " hello ", phonetic: nil, translation: "b", notes: nil, categoryName: "General", weight: 50, level: 1, streak: 0, isMastered: false, nextReviewAt: 0, lastReviewedAt: 0, totalReviews: 0, correctReviews: 0, createdAt: 3, updatedAt: 3, targetLanguageCode: "es-ES", easinessFactor: 2.5, currentInterval: 0, maxLevelReached: 1, lastGrade: nil)
        let result = try await store.importCSV(records: [record], skipped: 0, language: .spanish)
        XCTAssertEqual(result.inserted, 1)
        XCTAssertEqual(result.updated, 0)
        let snapshot = try await store.snapshot()
        XCTAssertEqual(snapshot.entries.count, 2)
    }

    func testPhraseStoreCSVEmptyExportAndOrdering() async throws {
        let emptyStore = try makeStore()
        try await emptyStore.ensureDefaultCategory(now: 1)
        do {
            _ = try await emptyStore.exportCSV(language: .english)
            XCTFail("empty CSV export should throw")
        } catch {
            XCTAssertEqual(error as? PhraseStoreError, .emptyCSVExport)
        }

        let store = try makeStore()
        try await store.ensureDefaultCategory(now: 1)
        _ = try await store.saveEntry(AddEntryInput(language: .english, categoryID: 1, text: "first", translation: "a"), now: 10)
        _ = try await store.saveEntry(AddEntryInput(language: .english, categoryID: 1, text: "second", translation: "b"), now: 20)
        let records = try CSVCodec.decode(try await store.exportCSV(language: .english), currentLanguage: .english).records
        XCTAssertEqual(records.map(\.text), ["second", "first"])
    }

    private func makeStore() throws -> PhraseStore {
        let configuration = ModelConfiguration(isStoredInMemoryOnly: true, cloudKitDatabase: .none)
        let container = try ModelContainer(for: Category.self, Entry.self, ReviewLog.self, RadioExposure.self, configurations: configuration)
        return PhraseStore(modelContainer: container)
    }
}
