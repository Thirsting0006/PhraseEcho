import Foundation

public enum BackupValidator {
    public static let legacyFormatVersion = 1
    public static let formatVersion = 2
    public static let maximumBytes = 64 * 1024 * 1024

    private static func fitsAndroidInt(_ value: Int) -> Bool {
        value >= Int(Int32.min) && value <= Int(Int32.max)
    }

    public static func validate(_ payload: BackupPayload) throws {
        guard payload.manifest.formatVersion == legacyFormatVersion || payload.manifest.formatVersion == formatVersion else {
            throw BackupCodecError.invalidValue("Unsupported backup format version")
        }
        guard payload.manifest.categoryCount == payload.categories.count,
              payload.manifest.entryCount == payload.entries.count,
              payload.manifest.reviewLogCount == payload.reviewLogs.count else {
            throw BackupCodecError.invalidValue("Manifest count mismatch")
        }
        guard !payload.entries.isEmpty else {
            throw BackupCodecError.invalidValue("Backup contains no entries")
        }

        let categoryIDs = payload.categories.map(\.id)
        let entryIDs = payload.entries.map(\.id)
        let reviewLogIDs = payload.reviewLogs.map(\.id)
        guard categoryIDs.allSatisfy({ $0 > 0 }), entryIDs.allSatisfy({ $0 > 0 }), reviewLogIDs.allSatisfy({ $0 > 0 }) else {
            throw BackupCodecError.invalidValue("Business IDs must be positive")
        }
        guard Set(categoryIDs).count == categoryIDs.count,
              Set(entryIDs).count == entryIDs.count,
              Set(reviewLogIDs).count == reviewLogIDs.count else {
            throw BackupCodecError.invalidValue("Duplicate business ID")
        }
        guard payload.categories.allSatisfy({
            fitsAndroidInt($0.sortOrder) && fitsAndroidInt($0.isDefault)
                && ($0.isDefault == 0 || $0.isDefault == 1)
        }) else {
            throw BackupCodecError.invalidValue("Invalid category")
        }
        let defaults = payload.categories.filter { $0.isDefault == 1 }
        guard defaults.count == 1, defaults[0].id == 1 else {
            throw BackupCodecError.invalidValue("Exactly Category(id=1) must be the default")
        }

        let categorySet = Set(categoryIDs)
        let entrySet = Set(entryIDs)
        for entry in payload.entries {
            guard categorySet.contains(entry.categoryId),
                  entry.type == "WORD" || entry.type == "SENTENCE",
                  fitsAndroidInt(entry.weight), fitsAndroidInt(entry.level), fitsAndroidInt(entry.streak),
                  fitsAndroidInt(entry.totalReviews), fitsAndroidInt(entry.correctReviews),
                  fitsAndroidInt(entry.maxLevelReached),
                  entry.lastGrade == nil || fitsAndroidInt(entry.lastGrade!),
                  entry.easinessFactor.isFinite else {
                throw BackupCodecError.invalidValue("Invalid entry")
            }
        }
        for log in payload.reviewLogs {
            guard entrySet.contains(log.entryId),
                  fitsAndroidInt(log.grade), fitsAndroidInt(log.levelBefore), fitsAndroidInt(log.levelAfter),
                  fitsAndroidInt(log.replayCount) else {
                throw BackupCodecError.invalidValue("Review log entry foreign key is missing")
            }
        }
    }
}

public enum BackupCodec {
    public static let maximumBytes = BackupValidator.maximumBytes

    public static func encode(_ payload: BackupPayload) throws -> Data {
        try BackupValidator.validate(payload)
        if payload.manifest.formatVersion == BackupValidator.legacyFormatVersion,
           payload.entries.contains(where: { $0.directCapturedAt != nil }) ||
           payload.reviewLogs.contains(where: { $0.scheduledDueAt != nil }) {
            throw BackupCodecError.invalidValue("v1 backup cannot contain EchoFlow v5 facts")
        }
        let sorted = BackupPayload(
            manifest: BackupManifest(
                formatVersion: payload.manifest.formatVersion,
                appVersion: payload.manifest.appVersion,
                createdAt: payload.manifest.createdAt,
                categoryCount: payload.categories.count,
                entryCount: payload.entries.count,
                reviewLogCount: payload.reviewLogs.count
            ),
            categories: payload.categories.sorted { $0.id < $1.id },
            entries: payload.entries.sorted { $0.id < $1.id },
            reviewLogs: payload.reviewLogs.sorted { $0.id < $1.id }
        )
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys, .withoutEscapingSlashes]
        encoder.userInfo[.backupFormatVersion] = payload.manifest.formatVersion
        let data = try encoder.encode(sorted)
        guard data.count <= maximumBytes else { throw BackupCodecError.sizeLimitExceeded }
        return data
    }

    public static func decode(_ data: Data) throws -> BackupPayload {
        guard data.count <= maximumBytes else { throw BackupCodecError.sizeLimitExceeded }
        guard String(data: data, encoding: .utf8) != nil else { throw BackupCodecError.invalidUTF8 }
        guard let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let manifest = root["manifest"] as? [String: Any],
              let formatVersion = manifest["formatVersion"] as? Int,
              formatVersion == BackupValidator.legacyFormatVersion || formatVersion == BackupValidator.formatVersion else {
            throw BackupCodecError.malformedJSON
        }
        let decoder = JSONDecoder()
        decoder.userInfo[.backupFormatVersion] = formatVersion
        do {
            let payload = try decoder.decode(BackupPayload.self, from: data)
            try BackupValidator.validate(payload)
            return payload
        } catch let error as BackupCodecError {
            throw error
        } catch is DecodingError {
            throw BackupCodecError.malformedJSON
        } catch {
            throw BackupCodecError.malformedJSON
        }
    }
}
