import Foundation

public enum BackupCodecError: Error, Equatable, Sendable {
    case sizeLimitExceeded
    case invalidUTF8
    case malformedJSON
    case invalidValue(String)
}

private struct AnyCodingKey: CodingKey {
    let stringValue: String
    let intValue: Int?

    init?(stringValue: String) {
        self.stringValue = stringValue
        self.intValue = nil
    }

    init?(intValue: Int) {
        self.stringValue = String(intValue)
        self.intValue = intValue
    }
}

extension CodingUserInfoKey {
    static let backupFormatVersion = CodingUserInfoKey(rawValue: "PhraseEcho.backupFormatVersion")!
}

private func requireExactKeys<K: CodingKey>(
    _ decoder: Decoder,
    _ container: KeyedDecodingContainer<K>,
    expected: Set<String>
) throws {
    // KeyedDecodingContainer.allKeys only contains keys represented by K. A
    // second dynamic-key container is required to observe and reject unknown
    // JSON members at the trust boundary.
    let actual = Set(try decoder.container(keyedBy: AnyCodingKey.self).allKeys.map(\.stringValue))
    guard actual == expected else {
        throw DecodingError.dataCorrupted(.init(
            codingPath: container.codingPath,
            debugDescription: "Backup object must contain exactly the keys for its format version"
        ))
    }
}

private func requireNullable<T: Decodable, K: CodingKey>(
    _ type: T.Type,
    forKey key: K,
    from container: KeyedDecodingContainer<K>
) throws -> T? {
    guard container.contains(key) else {
        throw DecodingError.keyNotFound(key, .init(codingPath: container.codingPath, debugDescription: "Missing required nullable key"))
    }
    if try container.decodeNil(forKey: key) { return nil }
    return try container.decode(type, forKey: key)
}

public struct BackupManifest: Codable, Equatable, Sendable {
    public let formatVersion: Int
    public let appVersion: String
    public let createdAt: Int64
    public let categoryCount: Int
    public let entryCount: Int
    public let reviewLogCount: Int

    public init(formatVersion: Int, appVersion: String, createdAt: Int64, categoryCount: Int, entryCount: Int, reviewLogCount: Int) {
        self.formatVersion = formatVersion
        self.appVersion = appVersion
        self.createdAt = createdAt
        self.categoryCount = categoryCount
        self.entryCount = entryCount
        self.reviewLogCount = reviewLogCount
    }

    private enum CodingKeys: String, CodingKey, CaseIterable {
        case formatVersion, appVersion, createdAt, categoryCount, entryCount, reviewLogCount
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        try requireExactKeys(decoder, c, expected: Set(CodingKeys.allCases.map(\.stringValue)))
        formatVersion = try c.decode(Int.self, forKey: .formatVersion)
        appVersion = try c.decode(String.self, forKey: .appVersion)
        createdAt = try c.decode(Int64.self, forKey: .createdAt)
        categoryCount = try c.decode(Int.self, forKey: .categoryCount)
        entryCount = try c.decode(Int.self, forKey: .entryCount)
        reviewLogCount = try c.decode(Int.self, forKey: .reviewLogCount)
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(formatVersion, forKey: .formatVersion)
        try c.encode(appVersion, forKey: .appVersion)
        try c.encode(createdAt, forKey: .createdAt)
        try c.encode(categoryCount, forKey: .categoryCount)
        try c.encode(entryCount, forKey: .entryCount)
        try c.encode(reviewLogCount, forKey: .reviewLogCount)
    }
}

public struct BackupCategoryDTO: Codable, Equatable, Sendable {
    public let id: Int64
    public let name: String
    public let isDefault: Int
    public let sortOrder: Int
    public let createdAt: Int64

    public init(id: Int64, name: String, isDefault: Int, sortOrder: Int, createdAt: Int64) {
        self.id = id
        self.name = name
        self.isDefault = isDefault
        self.sortOrder = sortOrder
        self.createdAt = createdAt
    }

    private enum CodingKeys: String, CodingKey, CaseIterable { case id, name, isDefault, sortOrder, createdAt }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        try requireExactKeys(decoder, c, expected: Set(CodingKeys.allCases.map(\.stringValue)))
        id = try c.decode(Int64.self, forKey: .id)
        name = try c.decode(String.self, forKey: .name)
        isDefault = try c.decode(Int.self, forKey: .isDefault)
        sortOrder = try c.decode(Int.self, forKey: .sortOrder)
        createdAt = try c.decode(Int64.self, forKey: .createdAt)
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(name, forKey: .name)
        try c.encode(isDefault, forKey: .isDefault)
        try c.encode(sortOrder, forKey: .sortOrder)
        try c.encode(createdAt, forKey: .createdAt)
    }
}

public struct BackupEntryDTO: Codable, Equatable, Sendable {
    public let id: Int64
    public let type: String
    public let text: String
    public let translation: String
    public let notes: String?
    public let categoryId: Int64
    public let tags: String
    public let weight: Int
    public let level: Int
    public let streak: Int
    public let nextReviewAt: Int64
    public let lastReviewedAt: Int64
    public let isMastered: Bool
    public let totalReviews: Int
    public let correctReviews: Int
    public let createdAt: Int64
    public let updatedAt: Int64
    public let phonetic: String?
    public let targetLanguageCode: String
    public let easinessFactor: Double
    public let currentInterval: Int64
    public let maxLevelReached: Int
    public let lastGrade: Int?
    public let directCapturedAt: Int64?

    public init(
        id: Int64, type: String, text: String, translation: String, notes: String?, categoryId: Int64,
        tags: String, weight: Int, level: Int, streak: Int, nextReviewAt: Int64, lastReviewedAt: Int64,
        isMastered: Bool, totalReviews: Int, correctReviews: Int, createdAt: Int64, updatedAt: Int64,
        phonetic: String?, targetLanguageCode: String, easinessFactor: Double, currentInterval: Int64,
        maxLevelReached: Int, lastGrade: Int?, directCapturedAt: Int64? = nil
    ) {
        self.id = id; self.type = type; self.text = text; self.translation = translation; self.notes = notes
        self.categoryId = categoryId; self.tags = tags; self.weight = weight; self.level = level; self.streak = streak
        self.nextReviewAt = nextReviewAt; self.lastReviewedAt = lastReviewedAt; self.isMastered = isMastered
        self.totalReviews = totalReviews; self.correctReviews = correctReviews; self.createdAt = createdAt; self.updatedAt = updatedAt
        self.phonetic = phonetic; self.targetLanguageCode = targetLanguageCode; self.easinessFactor = easinessFactor
        self.currentInterval = currentInterval; self.maxLevelReached = maxLevelReached; self.lastGrade = lastGrade
        self.directCapturedAt = directCapturedAt
    }

    private enum CodingKeys: String, CodingKey, CaseIterable {
        case id, type, text, translation, notes, categoryId, tags, weight, level, streak, nextReviewAt, lastReviewedAt,
             isMastered, totalReviews, correctReviews, createdAt, updatedAt, phonetic, targetLanguageCode,
             easinessFactor, currentInterval, maxLevelReached, lastGrade, directCapturedAt
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        let version = decoder.userInfo[.backupFormatVersion] as? Int ?? BackupValidator.formatVersion
        var expected = Set(CodingKeys.allCases.map(\.stringValue))
        if version == BackupValidator.legacyFormatVersion { expected.remove(CodingKeys.directCapturedAt.stringValue) }
        try requireExactKeys(decoder, c, expected: expected)
        id = try c.decode(Int64.self, forKey: .id); type = try c.decode(String.self, forKey: .type)
        text = try c.decode(String.self, forKey: .text); translation = try c.decode(String.self, forKey: .translation)
        notes = try requireNullable(String.self, forKey: .notes, from: c); categoryId = try c.decode(Int64.self, forKey: .categoryId)
        tags = try c.decode(String.self, forKey: .tags); weight = try c.decode(Int.self, forKey: .weight)
        level = try c.decode(Int.self, forKey: .level); streak = try c.decode(Int.self, forKey: .streak)
        nextReviewAt = try c.decode(Int64.self, forKey: .nextReviewAt); lastReviewedAt = try c.decode(Int64.self, forKey: .lastReviewedAt)
        isMastered = try c.decode(Bool.self, forKey: .isMastered); totalReviews = try c.decode(Int.self, forKey: .totalReviews)
        correctReviews = try c.decode(Int.self, forKey: .correctReviews); createdAt = try c.decode(Int64.self, forKey: .createdAt)
        updatedAt = try c.decode(Int64.self, forKey: .updatedAt); phonetic = try requireNullable(String.self, forKey: .phonetic, from: c)
        targetLanguageCode = try c.decode(String.self, forKey: .targetLanguageCode); easinessFactor = try c.decode(Double.self, forKey: .easinessFactor)
        currentInterval = try c.decode(Int64.self, forKey: .currentInterval); maxLevelReached = try c.decode(Int.self, forKey: .maxLevelReached)
        lastGrade = try requireNullable(Int.self, forKey: .lastGrade, from: c)
        directCapturedAt = version == BackupValidator.legacyFormatVersion ? nil : try requireNullable(Int64.self, forKey: .directCapturedAt, from: c)
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id); try c.encode(type, forKey: .type); try c.encode(text, forKey: .text); try c.encode(translation, forKey: .translation)
        try c.encode(notes, forKey: .notes); try c.encode(categoryId, forKey: .categoryId); try c.encode(tags, forKey: .tags); try c.encode(weight, forKey: .weight)
        try c.encode(level, forKey: .level); try c.encode(streak, forKey: .streak); try c.encode(nextReviewAt, forKey: .nextReviewAt); try c.encode(lastReviewedAt, forKey: .lastReviewedAt)
        try c.encode(isMastered, forKey: .isMastered); try c.encode(totalReviews, forKey: .totalReviews); try c.encode(correctReviews, forKey: .correctReviews)
        try c.encode(createdAt, forKey: .createdAt); try c.encode(updatedAt, forKey: .updatedAt); try c.encode(phonetic, forKey: .phonetic)
        try c.encode(targetLanguageCode, forKey: .targetLanguageCode); try c.encode(easinessFactor, forKey: .easinessFactor); try c.encode(currentInterval, forKey: .currentInterval)
        try c.encode(maxLevelReached, forKey: .maxLevelReached); try c.encode(lastGrade, forKey: .lastGrade)
        if (encoder.userInfo[.backupFormatVersion] as? Int) != BackupValidator.legacyFormatVersion {
            try c.encode(directCapturedAt, forKey: .directCapturedAt)
        }
    }
}

public struct BackupReviewLogDTO: Codable, Equatable, Sendable {
    public let id: Int64
    public let entryId: Int64
    public let grade: Int
    public let levelBefore: Int
    public let levelAfter: Int
    public let reviewedAt: Int64
    public let replayCount: Int
    public let isRevealed: Bool
    public let scheduledDueAt: Int64?

    public init(id: Int64, entryId: Int64, grade: Int, levelBefore: Int, levelAfter: Int, reviewedAt: Int64, replayCount: Int, isRevealed: Bool, scheduledDueAt: Int64? = nil) {
        self.id = id; self.entryId = entryId; self.grade = grade; self.levelBefore = levelBefore; self.levelAfter = levelAfter
        self.reviewedAt = reviewedAt; self.replayCount = replayCount; self.isRevealed = isRevealed
        self.scheduledDueAt = scheduledDueAt
    }

    private enum CodingKeys: String, CodingKey, CaseIterable { case id, entryId, grade, levelBefore, levelAfter, reviewedAt, replayCount, isRevealed, scheduledDueAt }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        let version = decoder.userInfo[.backupFormatVersion] as? Int ?? BackupValidator.formatVersion
        var expected = Set(CodingKeys.allCases.map(\.stringValue))
        if version == BackupValidator.legacyFormatVersion { expected.remove(CodingKeys.scheduledDueAt.stringValue) }
        try requireExactKeys(decoder, c, expected: expected)
        id = try c.decode(Int64.self, forKey: .id); entryId = try c.decode(Int64.self, forKey: .entryId); grade = try c.decode(Int.self, forKey: .grade)
        levelBefore = try c.decode(Int.self, forKey: .levelBefore); levelAfter = try c.decode(Int.self, forKey: .levelAfter); reviewedAt = try c.decode(Int64.self, forKey: .reviewedAt)
        replayCount = try c.decode(Int.self, forKey: .replayCount); isRevealed = try c.decode(Bool.self, forKey: .isRevealed)
        scheduledDueAt = version == BackupValidator.legacyFormatVersion ? nil : try requireNullable(Int64.self, forKey: .scheduledDueAt, from: c)
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id); try c.encode(entryId, forKey: .entryId); try c.encode(grade, forKey: .grade)
        try c.encode(levelBefore, forKey: .levelBefore); try c.encode(levelAfter, forKey: .levelAfter); try c.encode(reviewedAt, forKey: .reviewedAt)
        try c.encode(replayCount, forKey: .replayCount); try c.encode(isRevealed, forKey: .isRevealed)
        if (encoder.userInfo[.backupFormatVersion] as? Int) != BackupValidator.legacyFormatVersion {
            try c.encode(scheduledDueAt, forKey: .scheduledDueAt)
        }
    }
}

public struct BackupPayload: Codable, Equatable, Sendable {
    public let manifest: BackupManifest
    public let categories: [BackupCategoryDTO]
    public let entries: [BackupEntryDTO]
    public let reviewLogs: [BackupReviewLogDTO]

    public init(manifest: BackupManifest, categories: [BackupCategoryDTO], entries: [BackupEntryDTO], reviewLogs: [BackupReviewLogDTO]) {
        self.manifest = manifest; self.categories = categories; self.entries = entries; self.reviewLogs = reviewLogs
    }

    private enum CodingKeys: String, CodingKey, CaseIterable { case manifest, categories, entries, reviewLogs }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        try requireExactKeys(decoder, c, expected: Set(CodingKeys.allCases.map(\.stringValue)))
        manifest = try c.decode(BackupManifest.self, forKey: .manifest)
        categories = try c.decode([BackupCategoryDTO].self, forKey: .categories)
        entries = try c.decode([BackupEntryDTO].self, forKey: .entries)
        reviewLogs = try c.decode([BackupReviewLogDTO].self, forKey: .reviewLogs)
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(manifest, forKey: .manifest); try c.encode(categories, forKey: .categories); try c.encode(entries, forKey: .entries); try c.encode(reviewLogs, forKey: .reviewLogs)
    }
}
