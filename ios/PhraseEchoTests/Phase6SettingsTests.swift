import XCTest
import SwiftData
@testable import PhraseEcho

@MainActor
final class Phase6SettingsTests: XCTestCase {
    private enum PreviewError: LocalizedError {
        case failed

        var errorDescription: String? { "试听测试错误" }
    }

    func testTransferSectionToggleKeepsAtMostOneSectionExpanded() {
        var expanded = SettingsTransferSection.none

        expanded = expanded.toggled(.backup)
        XCTAssertEqual(expanded, .backup)

        expanded = expanded.toggled(.restore)
        XCTAssertEqual(expanded, .restore)

        expanded = expanded.toggled(.restore)
        XCTAssertEqual(expanded, .none)
    }

    func testTransferOperationsProvideSpecificProgressText() {
        XCTAssertEqual(SettingsTransferOperation.preparingBackup.message, AppStrings.text("正在准备完整备份…"))
        XCTAssertEqual(SettingsTransferOperation.exportingCSV.message, AppStrings.text("正在导出当前语言…"))
        XCTAssertEqual(SettingsTransferOperation.readingBackup.message, AppStrings.text("正在读取完整备份…"))
        XCTAssertEqual(SettingsTransferOperation.importingCSV.message, AppStrings.text("正在导入当前语言…"))
        XCTAssertEqual(SettingsTransferOperation.restoringBackup.message, AppStrings.text("正在恢复全部数据…"))
    }

    func testAITranslationEnhancementPreferenceDefaultsOnAndPersists() {
        let suite = "Phase6AISettings-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }

        let preferences = AppPreferences(userDefaults: defaults)
        XCTAssertTrue(preferences.aiTranslationEnabled)

        preferences.aiTranslationEnabled = false
        XCTAssertFalse(AppPreferences(userDefaults: defaults).aiTranslationEnabled)

        preferences.aiTranslationEnabled = true
        XCTAssertTrue(AppPreferences(userDefaults: defaults).aiTranslationEnabled)
    }

    func testTranslationTargetMigratesLegacyNativeLanguageAndPersistsNewValue() {
        let suite = "Phase6TranslationTarget-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        defaults.set("ja-JP", forKey: "nativeLanguage")

        let preferences = AppPreferences(userDefaults: defaults)

        XCTAssertEqual(preferences.translationTarget, .manual(.japanese))
        XCTAssertEqual(defaults.string(forKey: "translationTarget"), "ja-JP")

        preferences.translationTarget = .manual(.arabic)
        XCTAssertEqual(AppPreferences(userDefaults: defaults).translationTarget, .manual(.arabic))
    }

    func testTranslationTargetDefaultsToFollowSystemWhenLegacyValueIsMissingOrInvalid() {
        let missingSuite = "Phase6TranslationTargetMissing-\(UUID().uuidString)"
        let missingDefaults = UserDefaults(suiteName: missingSuite)!
        defer { missingDefaults.removePersistentDomain(forName: missingSuite) }
        let missingPreferences = AppPreferences(userDefaults: missingDefaults)
        XCTAssertEqual(missingPreferences.translationTarget, .followSystem)
        XCTAssertEqual(missingDefaults.string(forKey: "translationTarget"), "followSystem")

        let invalidSuite = "Phase6TranslationTargetInvalid-\(UUID().uuidString)"
        let invalidDefaults = UserDefaults(suiteName: invalidSuite)!
        defer { invalidDefaults.removePersistentDomain(forName: invalidSuite) }
        invalidDefaults.set("xx-XX", forKey: "nativeLanguage")
        let invalidPreferences = AppPreferences(userDefaults: invalidDefaults)
        XCTAssertEqual(invalidPreferences.translationTarget, .followSystem)
        XCTAssertEqual(invalidDefaults.string(forKey: "translationTarget"), "followSystem")
    }

    func testTranslationTargetResolvesFirstSupportedSystemBaseLanguage() {
        let suite = "Phase6TranslationTargetSystem-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let preferences = AppPreferences(userDefaults: defaults)

        XCTAssertEqual(
            preferences.resolvedTranslationTarget(preferredLanguages: ["xx-XX", "de-DE"]),
            .german
        )
        preferences.translationTarget = .manual(.vietnamese)
        XCTAssertEqual(
            preferences.resolvedTranslationTarget(preferredLanguages: ["de-DE"]),
            .vietnamese
        )
        preferences.translationTarget = .followSystem
        XCTAssertNil(preferences.resolvedTranslationTarget(preferredLanguages: ["xx-XX"]))
    }

    func testCSVRequiresExplicitCurrentLanguage() async throws {
        let store = try makeStore()
        let suite = "Phase6Settings-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let state = SettingsState(
            store: store,
            preferences: AppPreferences(userDefaults: defaults),
            keychain: KeychainService(service: "Phase6Settings-\(UUID().uuidString)", account: "key")
        )

        _ = await state.exportCSV()
        XCTAssertEqual(state.errorMessage, AppStrings.text("请选择学习语言后再导出 CSV"))
        await state.importCSV(data: Data(CSVCodec.header.utf8))
        XCTAssertEqual(state.errorMessage, AppStrings.text("请选择学习语言后再导入 CSV"))
    }

    func testJSONPreviewCancelDoesNotMutateStore() async throws {
        let store = try makeStore()
        try await store.ensureDefaultCategory(now: 1)
        _ = try await store.saveEntry(AddEntryInput(language: .english, categoryID: 1, text: "keep", translation: ""), now: 2)
        let payload = BackupPayload(
            manifest: BackupManifest(formatVersion: 1, appVersion: "test", createdAt: 3, categoryCount: 1, entryCount: 1, reviewLogCount: 0),
            categories: [BackupCategoryDTO(id: 1, name: "General", isDefault: 1, sortOrder: 0, createdAt: 1)],
            entries: [BackupEntryDTO(id: 9, type: "WORD", text: "replacement", translation: "", notes: nil, categoryId: 1, tags: "[]", weight: 50, level: 1, streak: 0, nextReviewAt: 0, lastReviewedAt: 0, isMastered: false, totalReviews: 0, correctReviews: 0, createdAt: 1, updatedAt: 1, phonetic: nil, targetLanguageCode: "en-US", easinessFactor: 2.5, currentInterval: 0, maxLevelReached: 1, lastGrade: nil)], reviewLogs: [])
        let suite = "Phase6Settings-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let state = SettingsState(store: store, preferences: AppPreferences(userDefaults: defaults), keychain: KeychainService(service: "Phase6Settings-\(UUID().uuidString)", account: "key"))

        await state.prepareBackupImport(data: try BackupCodec.encode(payload))
        XCTAssertEqual(state.backupPreview?.entryCount, 1)
        state.cancelBackupImport()
        XCTAssertNil(state.backupPreview)
        let snapshot = try await store.snapshot()
        XCTAssertEqual(snapshot.entries.map(\.text), ["keep"])
    }

    func testCSVImportReportsMutationCounts() async throws {
        let store = try makeStore()
        try await store.ensureDefaultCategory(now: 1)
        let suite = "Phase6Settings-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let state = SettingsState(store: store, preferences: AppPreferences(userDefaults: defaults), keychain: KeychainService(service: "Phase6Settings-\(UUID().uuidString)", account: "key"))
        state.learningLanguage = .english
        let record = CSVRecord(type: "WORD", text: "hello", phonetic: nil, translation: "你好", notes: nil, categoryName: "General", weight: 50, level: 1, streak: 0, isMastered: false, nextReviewAt: 0, lastReviewedAt: 0, totalReviews: 0, correctReviews: 0, createdAt: 1, updatedAt: 1, targetLanguageCode: "en-US", easinessFactor: 2.5, currentInterval: 0, maxLevelReached: 1, lastGrade: nil)
        await state.importCSV(data: try CSVCodec.encode([record]))
        XCTAssertEqual(state.statusMessage, String(localized: "CSV 导入完成：新增 \(1)，更新 \(0)，跳过 \(0)"))
        let snapshot = try await store.snapshot()
        XCTAssertEqual(snapshot.entries.count, 1)
    }

    func testEndingReviewDoesNotErasePersistedLanguageOrCategory() async throws {
        let store = try makeStore()
        try await store.ensureDefaultCategory(now: 1)
        let suite = "Phase6ReviewPreferences-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let preferences = AppPreferences(userDefaults: defaults)
        preferences.learningLanguage = .japanese
        preferences.reviewCategoryID = 1
        let state = ReviewState(store: store, speak: { _, _ in }, preferences: preferences)

        state.endSession()

        XCTAssertEqual(preferences.learningLanguage, .japanese)
        XCTAssertEqual(preferences.reviewCategoryID, 1)
        await state.load()
        XCTAssertEqual(state.selectedLanguage, .japanese)
        XCTAssertEqual(state.selectedCategoryID, 1)
    }

    func testSpeechPreviewTextFollowsEveryNonChineseLearningLanguage() {
        for language in SupportedLanguage.allCases where language != .chinese {
            XCTAssertEqual(SettingsState.speechPreviewText(for: language), language.speechPreviewText)
            XCTAssertFalse(SettingsState.speechPreviewText(for: language)?.isEmpty ?? true)
        }
        XCTAssertNil(SettingsState.speechPreviewText(for: .chinese))
        XCTAssertNil(SettingsState.speechPreviewText(for: nil))
    }

    func testSpeechPreviewUsesCurrentLearningLanguageAndPreventsDuplicatePreparation() async throws {
        let store = try makeStore()
        let suite = "Phase6SpeechPreview-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        var requests: [(String, SupportedLanguage)] = []
        var continuation: CheckedContinuation<Void, Never>?
        let state = SettingsState(
            store: store,
            preferences: AppPreferences(userDefaults: defaults),
            keychain: KeychainService(service: suite, account: "key"),
            previewSpeech: { text, language in
                requests.append((text, language))
                await withCheckedContinuation { continuation = $0 }
            }
        )
        state.learningLanguage = .spanish

        let firstPreview = Task { await state.previewSpeechVoice() }
        await Task.yield()
        XCTAssertTrue(state.isPreparingSpeechVoicePreview)
        await state.previewSpeechVoice()
        XCTAssertEqual(requests.count, 1)

        continuation?.resume()
        await firstPreview.value
        XCTAssertFalse(state.isPreparingSpeechVoicePreview)
        XCTAssertEqual(requests.first?.0, "Esta es una muestra de la voz seleccionada.")
        XCTAssertEqual(requests.first?.1, .spanish)
    }

    func testSpeechPreviewIsUnavailableForChineseOrNoLearningLanguage() async throws {
        let store = try makeStore()
        let suite = "Phase6SpeechPreview-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        var requestCount = 0
        let state = SettingsState(
            store: store,
            preferences: AppPreferences(userDefaults: defaults),
            keychain: KeychainService(service: suite, account: "key"),
            previewSpeech: { _, _ in requestCount += 1 }
        )

        XCTAssertFalse(state.canPreviewSpeechVoice)
        await state.previewSpeechVoice()
        state.learningLanguage = .chinese
        XCTAssertFalse(state.canPreviewSpeechVoice)
        await state.previewSpeechVoice()

        XCTAssertEqual(requestCount, 0)
    }

    func testSpeechPreviewReportsFinalPlaybackFailure() async throws {
        let store = try makeStore()
        let suite = "Phase6SpeechPreview-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let state = SettingsState(
            store: store,
            preferences: AppPreferences(userDefaults: defaults),
            keychain: KeychainService(service: suite, account: "key"),
            previewSpeech: { _, _ in throw PreviewError.failed }
        )
        state.learningLanguage = .english

        await state.previewSpeechVoice()

        XCTAssertEqual(state.errorMessage, String(localized: "试听失败：试听测试错误"))
        XCTAssertFalse(state.isPreparingSpeechVoicePreview)
    }

    private func makeStore() throws -> PhraseStore {
        let configuration = ModelConfiguration(isStoredInMemoryOnly: true, cloudKitDatabase: .none)
        return PhraseStore(modelContainer: try ModelContainer(for: Category.self, Entry.self, ReviewLog.self, RadioExposure.self, configurations: configuration))
    }
}

@MainActor
final class ICloudBackupTests: XCTestCase {
    private func payload(text: String = "seed", createdAt: Int64 = 1) -> BackupPayload {
        BackupPayload(
            manifest: BackupManifest(formatVersion: 2, appVersion: "test", createdAt: createdAt,
                                     categoryCount: 1, entryCount: 1, reviewLogCount: 0),
            categories: [BackupCategoryDTO(id: 1, name: "General", isDefault: 1, sortOrder: 0, createdAt: 1)],
            entries: [BackupEntryDTO(id: 10, type: "WORD", text: text, translation: "x", notes: nil,
                                     categoryId: 1, tags: "[]", weight: 50, level: 1, streak: 0,
                                     nextReviewAt: 0, lastReviewedAt: 0, isMastered: false, totalReviews: 0,
                                     correctReviews: 0, createdAt: 1, updatedAt: 1, phonetic: nil,
                                     targetLanguageCode: "en-US", easinessFactor: 2.5, currentInterval: 0,
                                     maxLevelReached: 1, lastGrade: nil)], reviewLogs: [])
    }

    func testExplicitLocalConfigurationPreservesDefaultStoreLocation() {
        XCTAssertEqual(ModelConfiguration().url, ModelConfiguration(cloudKitDatabase: .none).url)
    }

    func testConcurrentTriggersCreateOnlyOneFile() async throws {
        let suite = "ICloudConcurrent-\(UUID())"
        let defaults = UserDefaults(suiteName: suite)!
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(suite)
        defer { defaults.removePersistentDomain(forName: suite); try? FileManager.default.removeItem(at: folder) }
        let data = try BackupCodec.encode(payload())
        let service = ICloudBackupService(defaults: defaults, clock: Date.init, export: { _ in
            try await Task.sleep(for: .milliseconds(50))
            return data
        }, directory: { folder })
        async let first: Void = service.backup(immediately: true)
        async let second: Void = service.backup(immediately: true)
        _ = await (first, second)
        XCTAssertEqual(try FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil).count, 1)
    }

    func testCloudRestoreListContainsOnlyAutomaticBackupsAndReadsOriginalJSON() async throws {
        let suite = "ICloudRestoreList-\(UUID())"
        let defaults = UserDefaults(suiteName: suite)!
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(suite)
        defer { defaults.removePersistentDomain(forName: suite); try? FileManager.default.removeItem(at: folder) }
        let data = try BackupCodec.encode(payload())
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try data.write(to: folder.appendingPathComponent("PhraseEcho_Backup_manual.json"))
        for time in 1...2 { XCTAssertFalse(try ICloudBackupService.write(data, to: folder, createdAt: Int64(time))) }

        let service = ICloudBackupService(defaults: defaults, clock: Date.init, export: { _ in data }, directory: { folder })
        await service.refreshAvailableBackups()

        XCTAssertEqual(service.availableBackups.count, 2)
        let selected = try XCTUnwrap(service.availableBackups.last)
        let restored = try await service.readBackup(selected)
        XCTAssertEqual(restored, data)
    }

    func testFingerprintIgnoresExportTimeButIncludesContent() throws {
        let original = try ICloudBackupService.fingerprint(BackupCodec.encode(payload()))
        XCTAssertEqual(original, try ICloudBackupService.fingerprint(BackupCodec.encode(payload(createdAt: 9))))
        XCTAssertNotEqual(original, try ICloudBackupService.fingerprint(BackupCodec.encode(payload(text: "edited"))))
    }

    func testSchedulePersistenceAndManualOverridePreserveExactJSON() async throws {
        let suite = "ICloudBackupTests-\(UUID())"
        let defaults = UserDefaults(suiteName: suite)!
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(suite)
        defer { defaults.removePersistentDomain(forName: suite); try? FileManager.default.removeItem(at: folder) }
        var date = Date(timeIntervalSince1970: 100_000)
        let data = try BackupCodec.encode(payload())
        let service = ICloudBackupService(defaults: defaults, clock: { date }, export: { _ in data }, directory: { folder })
        await service.backup()
        XCTAssertEqual(service.lastSuccess, date)
        let first = try XCTUnwrap(FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil).first)
        XCTAssertEqual(try Data(contentsOf: first), data)
        XCTAssertEqual(try BackupCodec.decode(Data(contentsOf: first)), try BackupCodec.decode(data))
        let changed = try BackupCodec.encode(payload(text: "changed"))
        let restarted = ICloudBackupService(defaults: defaults, clock: { date }, export: { _ in changed }, directory: { folder })
        date.addTimeInterval(86_400)
        await restarted.backup()
        XCTAssertEqual(restarted.lastSuccess, service.lastSuccess, "Exactly 24 hours is not over 24 hours")
        date.addTimeInterval(1)
        await restarted.backup()
        XCTAssertEqual(restarted.lastSuccess, date)
        let last = date
        date.addTimeInterval(86_401)
        await restarted.backup()
        XCTAssertEqual(restarted.lastSuccess, last, "Unchanged data must not advance success time")
        await restarted.backup(immediately: true)
        XCTAssertEqual(restarted.lastSuccess, date)
    }

    func testFailureDoesNotAdvanceReceiptAndNextAttemptRetries() async throws {
        let suite = "ICloudBackupFailure-\(UUID())"
        let defaults = UserDefaults(suiteName: suite)!
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(suite)
        defer { defaults.removePersistentDomain(forName: suite); try? FileManager.default.removeItem(at: folder) }
        let data = try BackupCodec.encode(payload())
        let unavailable = ICloudBackupService(defaults: defaults, clock: Date.init, export: { _ in data }, directory: {
            throw CocoaError(.fileNoSuchFile)
        })
        await unavailable.backup()
        XCTAssertNil(unavailable.lastSuccess)
        XCTAssertNotNil(unavailable.message)
        try data.write(to: folder) // A file where a directory is required.
        let service = ICloudBackupService(defaults: defaults, clock: Date.init, export: { _ in data }, directory: { folder })
        await service.backup()
        XCTAssertNil(service.lastSuccess)
        XCTAssertNotNil(service.message)
        try FileManager.default.removeItem(at: folder)
        await service.backup()
        XCTAssertNotNil(service.lastSuccess)
    }

    func testRetentionKeepsSevenAndNeverDeletesManualFiles() throws {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent("ICloudRetention-\(UUID())")
        defer { try? FileManager.default.removeItem(at: folder) }
        let data = try BackupCodec.encode(payload())
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let manual = folder.appendingPathComponent("PhraseEcho_Backup_manual.json")
        try data.write(to: manual)
        for time in 1...9 { XCTAssertFalse(try ICloudBackupService.write(data, to: folder, createdAt: Int64(time))) }
        let files = try FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)
        XCTAssertEqual(files.count, 8)
        XCTAssertTrue(files.contains(manual))
        for file in files { XCTAssertEqual(try Data(contentsOf: file), data) }
        XCTAssertFalse(files.contains { $0.lastPathComponent.hasPrefix("PhraseEcho_Auto_00000000000000000001_") })
        XCTAssertFalse(files.contains { $0.lastPathComponent.hasPrefix("PhraseEcho_Auto_00000000000000000002_") })
    }

    func testInvalidSnapshotPreservesExistingBackup() async throws {
        let suite = "ICloudInvalid-\(UUID())"
        let defaults = UserDefaults(suiteName: suite)!
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(suite)
        defer { defaults.removePersistentDomain(forName: suite); try? FileManager.default.removeItem(at: folder) }
        let data = try BackupCodec.encode(payload())
        _ = try ICloudBackupService.write(data, to: folder, createdAt: 1)
        let service = ICloudBackupService(defaults: defaults, clock: Date.init, export: { _ in Data("{}".utf8) }, directory: { folder })
        await service.backup()
        XCTAssertNil(service.lastSuccess)
        XCTAssertEqual(try FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil).count, 1)
    }
}
