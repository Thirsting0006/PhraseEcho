import Foundation
import Observation

public struct BackupImportPreview: Equatable, Sendable {
    public let formatVersion: Int
    public let appVersion: String
    public let createdAt: Int64
    public let categoryCount: Int
    public let entryCount: Int
    public let reviewLogCount: Int

    public init(manifest: BackupManifest) {
        formatVersion = manifest.formatVersion
        appVersion = manifest.appVersion
        createdAt = manifest.createdAt
        categoryCount = manifest.categoryCount
        entryCount = manifest.entryCount
        reviewLogCount = manifest.reviewLogCount
    }
}

/// Main-actor state for preferences, secure credentials, and file exchange.
/// File decoding happens before any PhraseStore mutation; JSON restoration is
/// held behind an explicit confirmation.
@MainActor
@Observable
public final class SettingsState {
    public typealias SpeechPreviewHandler = @MainActor (String, SupportedLanguage) async throws -> Void

    public let cloudBackup: ICloudBackupService
    public let store: PhraseStore
    public let preferences: AppPreferences
    public let keychain: KeychainService
    private let previewSpeech: SpeechPreviewHandler
    private let onRestore: () async throws -> Void
    private let preferredLanguages: () -> [String]

    public var translationTarget: TranslationTarget {
        didSet { preferences.translationTarget = translationTarget }
    }
    public var learningLanguage: SupportedLanguage? {
        didSet { preferences.learningLanguage = learningLanguage }
    }
    public var aiTranslationEnabled: Bool {
        didSet { preferences.aiTranslationEnabled = aiTranslationEnabled }
    }
    public var speechVoicePreference: SpeechVoicePreference {
        didSet { preferences.speechVoicePreference = speechVoicePreference }
    }
    public var apiKey = ""
    public private(set) var apiKeyConfigured = false
    public private(set) var pendingBackup: BackupPayload?
    public private(set) var backupPreview: BackupImportPreview?
    public private(set) var isProcessing = false
    public private(set) var isPreparingSpeechVoicePreview = false
    public var statusMessage: String?
    public var warningMessage: String?
    public var errorMessage: String?

    public init(
        store: PhraseStore,
        preferences: AppPreferences,
        keychain: KeychainService,
        cloudBackup: ICloudBackupService? = nil,
        previewSpeech: @escaping SpeechPreviewHandler = { _, _ in },
        onRestore: @escaping () async throws -> Void = {},
        preferredLanguages: @escaping () -> [String] = { Locale.preferredLanguages }
    ) {
        self.store = store
        self.cloudBackup = cloudBackup ?? ICloudBackupService(store: store)
        self.preferences = preferences
        self.keychain = keychain
        self.previewSpeech = previewSpeech
        self.onRestore = onRestore
        self.preferredLanguages = preferredLanguages
        translationTarget = preferences.translationTarget
        learningLanguage = preferences.learningLanguage
        aiTranslationEnabled = preferences.aiTranslationEnabled
        speechVoicePreference = preferences.speechVoicePreference
    }

    public var resolvedTranslationTarget: SupportedLanguage? {
        translationTarget.resolved(preferredLanguages: preferredLanguages())
    }

    public var translationTargetSummary: String {
        switch translationTarget {
        case .followSystem:
            guard let resolvedTranslationTarget else { return AppStrings.text("跟随系统（不支持）") }
            return String(localized: "跟随系统（\(resolvedTranslationTarget.displayName)）")
        case .manual(let language):
            return language.displayName
        }
    }

    public var canPreviewSpeechVoice: Bool {
        !isPreparingSpeechVoicePreview && Self.speechPreviewText(for: learningLanguage) != nil
    }

    public static func speechPreviewText(for language: SupportedLanguage?) -> String? {
        guard let language, language != .chinese else { return nil }
        return language.speechPreviewText
    }

    public func previewSpeechVoice() async {
        guard !isPreparingSpeechVoicePreview,
              let language = learningLanguage,
              let text = Self.speechPreviewText(for: language) else { return }
        isPreparingSpeechVoicePreview = true
        errorMessage = nil
        defer { isPreparingSpeechVoicePreview = false }
        do {
            try await previewSpeech(text, language)
        } catch {
            errorMessage = String(localized: "试听失败：\(error.localizedDescription)")
        }
    }

    public func load() async {
        statusMessage = nil
        warningMessage = nil
        errorMessage = nil
        do {
            let stored = try keychain.readAPIKey()
            apiKey = stored ?? ""
            apiKeyConfigured = !apiKey.isEmpty
            errorMessage = nil
        } catch {
            apiKey = ""
            apiKeyConfigured = false
            errorMessage = String(localized: "无法读取 API Key：\(error.localizedDescription)")
        }
    }

    public func saveAPIKey() {
        statusMessage = nil
        warningMessage = nil
        errorMessage = nil
        do {
            try keychain.saveAPIKey(apiKey.trimmingCharacters(in: .whitespacesAndNewlines))
            apiKey = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
            apiKeyConfigured = !apiKey.isEmpty
            statusMessage = apiKeyConfigured ? AppStrings.text("API Key 已安全保存") : AppStrings.text("API Key 已删除")
            errorMessage = nil
            warningMessage = nil
        } catch {
            errorMessage = String(localized: "无法保存 API Key：\(error.localizedDescription)")
        }
    }

    public func deleteAPIKey() {
        statusMessage = nil
        warningMessage = nil
        errorMessage = nil
        do {
            try keychain.deleteAPIKey()
            apiKey = ""
            apiKeyConfigured = false
            statusMessage = AppStrings.text("API Key 已删除")
            errorMessage = nil
        } catch {
            errorMessage = String(localized: "无法删除 API Key：\(error.localizedDescription)")
        }
    }

    public func importCSV(data: Data) async {
        guard !isProcessing else { return }
        statusMessage = nil
        warningMessage = nil
        errorMessage = nil
        guard let language = learningLanguage else {
            errorMessage = AppStrings.text("请选择学习语言后再导入 CSV")
            return
        }
        isProcessing = true
        defer { isProcessing = false }
        do {
            let parsed = try await Task.detached(priority: .userInitiated) {
                try CSVCodec.decode(data, currentLanguage: language)
            }.value
            let result = try await store.importCSV(records: parsed.records, skipped: parsed.skippedCount, language: language)
            statusMessage = String(localized: "CSV 导入完成：新增 \(result.inserted)，更新 \(result.updated)，跳过 \(result.skipped)")
            if result.skipped > 0 { warningMessage = String(localized: "CSV 已导入，但有 \(result.skipped) 条记录被跳过") }
        } catch {
            errorMessage = String(localized: "CSV 导入失败：\(message(for: error))")
        }
    }

    public func exportCSV() async -> Data? {
        guard !isProcessing else { return nil }
        statusMessage = nil
        warningMessage = nil
        errorMessage = nil
        guard let language = learningLanguage else {
            errorMessage = AppStrings.text("请选择学习语言后再导出 CSV")
            return nil
        }
        isProcessing = true
        defer { isProcessing = false }
        do {
            let data = try await store.exportCSV(language: language)
            return data
        } catch {
            errorMessage = String(localized: "CSV 导出失败：\(message(for: error))")
            return nil
        }
    }

    public func prepareBackupImport(data: Data) async {
        guard !isProcessing else { return }
        statusMessage = nil
        warningMessage = nil
        errorMessage = nil
        isProcessing = true
        defer { isProcessing = false }
        do {
            let payload = try await Task.detached(priority: .userInitiated) {
                try BackupCodec.decode(data)
            }.value
            pendingBackup = payload
            backupPreview = BackupImportPreview(manifest: payload.manifest)
        } catch {
            pendingBackup = nil
            backupPreview = nil
            errorMessage = String(localized: "JSON 导入失败：\(message(for: error))")
        }
    }

    public func cancelBackupImport() {
        pendingBackup = nil
        backupPreview = nil
    }

    @discardableResult
    public func restorePendingBackup() async -> Bool {
        guard !isProcessing else { return false }
        guard let payload = pendingBackup else {
            errorMessage = AppStrings.text("没有待确认的备份")
            return false
        }
        isProcessing = true
        defer { isProcessing = false }
        do {
            try await store.restoreBackup(payload)
            preferences.resetDataFiltersAfterRestore()
            pendingBackup = nil
            backupPreview = nil
            statusMessage = String(localized: "已恢复 \(payload.manifest.entryCount) 条条目")
            warningMessage = nil
            errorMessage = nil
            do {
                try await onRestore()
            } catch {
                warningMessage = String(localized: "学习数据已恢复，但页面刷新失败：\(error.localizedDescription)")
            }
            return true
        } catch {
            errorMessage = String(localized: "JSON 恢复失败：\(message(for: error))")
            return false
        }
    }

    public var csvFilename: String { filename(prefix: "PhraseEcho_\(learningLanguage?.code ?? "unknown")", suffix: "csv") }
    public var backupFilename: String { filename(prefix: "PhraseEcho_Backup", suffix: "json") }

    public func exportBackup(appVersion: String) async -> Data? {
        guard !isProcessing else { return nil }
        statusMessage = nil
        warningMessage = nil
        errorMessage = nil
        isProcessing = true
        defer { isProcessing = false }
        do {
            let data = try await store.exportBackup(appVersion: appVersion, createdAt: now())
            return data
        } catch {
            errorMessage = String(localized: "JSON 导出失败：\(message(for: error))")
            return nil
        }
    }

    private func filename(prefix: String, suffix: String) -> String {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyyMMdd_HHmm"
        return "\(prefix)_\(formatter.string(from: Date())).\(suffix)"
    }

    private func now() -> Int64 { Int64(Date().timeIntervalSince1970 * 1_000) }

    private func message(for error: Error) -> String {
        switch error {
        case CSVCodecError.invalidUTF8: return AppStrings.text("文件不是有效 UTF-8")
        case CSVCodecError.malformedCSV: return AppStrings.text("CSV 格式错误")
        case CSVCodecError.invalidHeader: return AppStrings.text("CSV 表头不受支持")
        case CSVCodecError.invalidValue: return AppStrings.text("CSV 含有无效字段")
        case CSVCodecError.languageMismatch: return AppStrings.text("CSV 学习语言与当前语言不一致")
        case CSVCodecError.noValidRecords: return AppStrings.text("CSV 没有有效记录")
        case PhraseStoreError.emptyCSVExport: return AppStrings.text("当前学习语言没有可导出的条目")
        case BackupCodecError.sizeLimitExceeded: return AppStrings.text("JSON 文件超过 64 MiB 限制")
        case BackupCodecError.invalidUTF8: return AppStrings.text("JSON 文件不是有效 UTF-8")
        case BackupCodecError.invalidValue(let detail): return detail
        case BackupCodecError.malformedJSON: return AppStrings.text("JSON 格式或字段错误")
        default: return error.localizedDescription
        }
    }
}
