import Foundation
import Observation
import CryptoKit
import UIKit

public struct ICloudBackupFile: Identifiable, Equatable, Sendable {
    public let filename: String
    public let createdAt: Int64
    public let byteCount: Int64

    public var id: String { filename }

    public var date: Date {
        Date(timeIntervalSince1970: TimeInterval(createdAt) / 1_000)
    }
}

/// Scheduling and file delivery only. PhraseStore remains the sole snapshot exporter.
@MainActor
@Observable
public final class ICloudBackupService {
    static let interval: TimeInterval = 24 * 60 * 60
    nonisolated static let containerID = "iCloud.com.thirsting0006.phraseecho"
    private let defaults: UserDefaults
    private let export: @Sendable (Int64) async throws -> Data
    private let directory: @Sendable () throws -> URL
    private let clock: () -> Date
    public private(set) var lastSuccess: Date?
    public private(set) var isBackingUp = false
    public private(set) var isLoadingBackups = false
    public private(set) var availableBackups: [ICloudBackupFile] = []
    public private(set) var message: String?
    private var didDelayedCheck = false
    private var backgroundTask: UIBackgroundTaskIdentifier = .invalid
    private var backgroundWork: Task<Void, Never>?
    private static let receiptKey = "iCloudJSONBackup.receipt"

    init(store: PhraseStore) {
        let version = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? ""
        defaults = .standard
        clock = Date.init
        export = { try await store.exportBackup(appVersion: version, createdAt: $0) }
        directory = {
            guard FileManager.default.ubiquityIdentityToken != nil,
                  let root = FileManager.default.url(forUbiquityContainerIdentifier: Self.containerID) else {
                throw CloudBackupError.unavailable
            }
            return root.appendingPathComponent("Documents/AutomaticBackups", isDirectory: true)
        }
        lastSuccess = (defaults.dictionary(forKey: Self.receiptKey)?["date"] as? Date)
    }

    init(defaults: UserDefaults, clock: @escaping () -> Date,
         export: @escaping @Sendable (Int64) async throws -> Data,
         directory: @escaping @Sendable () throws -> URL) {
        self.defaults = defaults
        self.clock = clock
        self.export = export
        self.directory = directory
        lastSuccess = defaults.dictionary(forKey: Self.receiptKey)?["date"] as? Date
    }

    func delayedCheck() async {
        guard !didDelayedCheck else { return }
        do { try await Task.sleep(for: .seconds(180)) } catch { return }
        guard !Task.isCancelled else { return }
        didDelayedCheck = true
        await backup()
    }

    func enteredBackground() {
        guard backgroundWork == nil, !isBackingUp, isDue else { return }
        backgroundTask = UIApplication.shared.beginBackgroundTask(withName: "JSON backup") { [weak self] in
            self?.backgroundWork?.cancel()
            self?.endBackgroundTime()
        }
        guard backgroundTask != .invalid else { return }
        backgroundWork = Task(priority: .utility) { [weak self] in
            guard let self else { return }
            defer {
                self.endBackgroundTime()
                self.backgroundWork = nil
            }
            await self.backup()
        }
    }

    private func endBackgroundTime() {
        if backgroundTask != .invalid {
            UIApplication.shared.endBackgroundTask(backgroundTask)
            backgroundTask = .invalid
        }
    }

    private var isDue: Bool {
        lastSuccess.map { clock().timeIntervalSince($0) > Self.interval } ?? true
    }

    public func refreshAvailableBackups() async {
        guard !isLoadingBackups else { return }
        isLoadingBackups = true
        defer { isLoadingBackups = false }
        let directory = self.directory
        do {
            availableBackups = try await Task.detached(priority: .utility) {
                let folder = try directory()
                let values = try FileManager.default.contentsOfDirectory(
                    at: folder,
                    includingPropertiesForKeys: [.fileSizeKey, .isRegularFileKey],
                    options: [.skipsHiddenFiles]
                )
                return values.compactMap(Self.backupFile(from:))
                    .sorted { $0.createdAt > $1.createdAt }
            }.value
        } catch {
            availableBackups = []
            // Keep a more specific message already set by backup().
            if message == nil { message = String(localized: "iCloud 暂不可用。") }
        }
    }

    public func readBackup(_ file: ICloudBackupFile) async throws -> Data {
        let directory = self.directory
        return try await Task.detached(priority: .userInitiated) {
            let folder = try directory()
            let url = folder.appendingPathComponent(file.filename, isDirectory: false)
            guard FileManager.default.fileExists(atPath: url.path) else {
                throw CloudBackupError.fileMissing
            }
            var coordinationError: NSError?
            var readError: Error?
            var data: Data?
            NSFileCoordinator().coordinate(readingItemAt: url, options: [], error: &coordinationError) { coordinatedURL in
                do { data = try Data(contentsOf: coordinatedURL) }
                catch { readError = error }
            }
            if let coordinationError { throw coordinationError }
            if let readError { throw readError }
            guard let data else { throw CloudBackupError.readFailed }
            return data
        }.value
    }

    public func backup(immediately: Bool = false) async {
        guard !isBackingUp, immediately || isDue else { return }
        isBackingUp = true
        message = nil
        defer { isBackingUp = false }
        let previousHash = defaults.dictionary(forKey: Self.receiptKey)?["hash"] as? String
        let export = self.export
        let directory = self.directory
        let createdAt = Int64(clock().timeIntervalSince1970 * 1_000)
        let work = Task.detached(priority: .utility) { () throws -> (String, Bool)? in
            try Task.checkCancellation()
            let folder = try directory()
            try Task.checkCancellation()
            let data = try await export(createdAt)
            let hash = try Self.fingerprint(data)
            guard immediately || hash != previousHash else { return nil }
            try Task.checkCancellation()
            let cleanupFailed = try Self.write(data, to: folder, createdAt: createdAt)
            return (hash, cleanupFailed)
        }
        do {
            let result = try await withTaskCancellationHandler {
                try await work.value
            } onCancel: { work.cancel() }
            guard let (hash, cleanupFailed) = result else { return }
            // Commit the receipt only after the atomic file write. Changes after
            // the snapshot will still differ on the next eligible check.
            let date = clock()
            defaults.set(["hash": hash, "date": date], forKey: Self.receiptKey)
            lastSuccess = date
            message = cleanupFailed
                ? String(localized: "备份已写入，但旧备份清理失败；暂时保留更多文件。")
                : String(localized: "备份已写入 iCloud Drive，上传由系统完成。")
        } catch is CancellationError {
            message = String(localized: "备份未完成，将在下次满足条件时重试。")
        } catch BackupCodecError.invalidValue("Backup contains no entries") {
            message = String(localized: "学习库为空，未生成备份；已有备份保留。")
        } catch BackupCodecError.sizeLimitExceeded {
            message = String(localized: "JSON 文件超过 64 MiB 限制")
        } catch {
            message = String(localized: "iCloud 备份未完成：\(error.localizedDescription)")
        }
    }

    nonisolated static func fingerprint(_ data: Data) throws -> String {
        let payload = try BackupCodec.decode(data)
        let normalized = BackupPayload(
            manifest: BackupManifest(formatVersion: payload.manifest.formatVersion, appVersion: "", createdAt: 0,
                                     categoryCount: payload.categories.count, entryCount: payload.entries.count,
                                     reviewLogCount: payload.reviewLogs.count),
            categories: payload.categories, entries: payload.entries, reviewLogs: payload.reviewLogs
        )
        return SHA256.hash(data: try BackupCodec.encode(normalized)).map { String(format: "%02x", $0) }.joined()
    }

    nonisolated private static func backupFile(from url: URL) -> ICloudBackupFile? {
        let name = url.lastPathComponent
        guard let createdAt = timestamp(from: name),
              let values = try? url.resourceValues(forKeys: [.fileSizeKey, .isRegularFileKey]),
              values.isRegularFile == true else { return nil }
        return ICloudBackupFile(filename: name, createdAt: createdAt, byteCount: Int64(values.fileSize ?? 0))
    }

    nonisolated private static func timestamp(from filename: String) -> Int64? {
        let prefix = "PhraseEcho_Auto_"
        guard filename.hasPrefix(prefix), filename.count > prefix.count + 20,
              let value = Int64(filename.dropFirst(prefix.count).prefix(20)),
              filename.hasSuffix(".json") else { return nil }
        let pattern = #"^PhraseEcho_Auto_[0-9]{20}_[0-9A-Fa-f-]{36}\.json$"#
        return filename.range(of: pattern, options: .regularExpression) == nil ? nil : value
    }

    /// Coordinates the directory to serialize creation and retention. Only our
    /// generated filenames are eligible for deletion; manual exports are untouched.
    nonisolated static func write(_ data: Data, to folder: URL, createdAt: Int64) throws -> Bool {
        let manager = FileManager.default
        try manager.createDirectory(at: folder, withIntermediateDirectories: true)
        let name = "PhraseEcho_Auto_\(String(format: "%020lld", createdAt))_\(UUID().uuidString).json"
        var coordinationError: NSError?
        var writeError: Error?
        var cleanupFailed = false
        NSFileCoordinator().coordinate(writingItemAt: folder, options: .forMerging, error: &coordinationError) { url in
            do {
                try Task.checkCancellation()
                try data.write(to: url.appendingPathComponent(name), options: .atomic)
            } catch { writeError = error; return }
            do {
                let files = try manager.contentsOfDirectory(at: url, includingPropertiesForKeys: nil)
                    .filter { $0.lastPathComponent.range(of: #"^PhraseEcho_Auto_[0-9]{20}_[0-9A-Fa-f-]{36}\.json$"#, options: .regularExpression) != nil }
                    .sorted { $0.lastPathComponent > $1.lastPathComponent }
                for old in files.filter({ $0.lastPathComponent != name }).dropFirst(6) { try manager.removeItem(at: old) }
            } catch { cleanupFailed = true }
        }
        if let coordinationError { throw coordinationError }
        if let writeError { throw writeError }
        return cleanupFailed
    }
}

private enum CloudBackupError: LocalizedError {
    case unavailable
    case fileMissing
    case readFailed
    var errorDescription: String? {
        switch self {
        case .unavailable:
            return String(localized: "iCloud Drive 不可用，请检查系统 iCloud 登录和 App 的 iCloud Drive 权限。")
        case .fileMissing, .readFailed:
            return String(localized: "无法读取这份 iCloud 备份。")
        }
    }
}
