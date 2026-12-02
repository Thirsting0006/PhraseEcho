import Foundation

public struct CategorySnapshot: Equatable, Sendable {
    public let id: Int64
    public let name: String
    public let isDefault: Int
    public let sortOrder: Int
    public let createdAt: Int64
}

public struct EntrySnapshot: Equatable, Sendable {
    public let id: Int64
    public let type: String
    public let text: String
    public let translation: String
    public let notes: String?
    public let userAudioPath: String?
    public let ttsAudioPath: String?
    public let categoryID: Int64
    public let tags: String
    public let weight: Int
    public let level: Int
    public let streak: Int
    public let isMastered: Bool
    public let nextReviewAt: Int64
    public let lastReviewedAt: Int64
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
}

public struct ReviewLogSnapshot: Equatable, Sendable {
    public let id: Int64
    public let entryID: Int64
    public let grade: Int
    public let levelBefore: Int
    public let levelAfter: Int
    public let reviewedAt: Int64
    public let replayCount: Int
    public let isRevealed: Bool
    public let scheduledDueAt: Int64?
}

public struct StoreSnapshot: Equatable, Sendable {
    public let categories: [CategorySnapshot]
    public let entries: [EntrySnapshot]
    public let reviewLogs: [ReviewLogSnapshot]
}

public struct DeletedEntrySnapshot: Equatable, Sendable {
    public let category: CategorySnapshot
    public let entry: EntrySnapshot
    public let reviewLogs: [ReviewLogSnapshot]

    public init(category: CategorySnapshot, entry: EntrySnapshot, reviewLogs: [ReviewLogSnapshot]) {
        self.category = category
        self.entry = entry
        self.reviewLogs = reviewLogs
    }
}

public struct StatisticsScope: Equatable, Sendable {
    public let language: SupportedLanguage
    public let categoryID: Int64?

    public init(language: SupportedLanguage, categoryID: Int64?) {
        self.language = language
        self.categoryID = categoryID
    }
}

public struct StatisticsCategoryCount: Equatable, Sendable, Identifiable {
    public let id: Int64
    public let name: String
    public let count: Int

    public init(id: Int64, name: String, count: Int) {
        self.id = id
        self.name = name
        self.count = count
    }
}

public struct CSVImportResult: Equatable, Sendable {
    public let inserted: Int
    public let updated: Int
    public let skipped: Int

    public init(inserted: Int, updated: Int, skipped: Int) {
        self.inserted = inserted
        self.updated = updated
        self.skipped = skipped
    }
}

/// Values supplied by Add. The page must provide an explicit canonical
/// language and an existing category before this reaches persistence.
public struct AddEntryInput: Sendable {
    public let language: SupportedLanguage
    public let categoryID: Int64
    public let text: String
    public let translation: String
    public let phonetic: String?

    public init(language: SupportedLanguage, categoryID: Int64, text: String, translation: String, phonetic: String? = nil) {
        self.language = language
        self.categoryID = categoryID
        self.text = text
        self.translation = translation
        self.phonetic = phonetic
    }
}

public struct SaveEntryResult: Equatable, Sendable {
    public let entry: EntrySnapshot
    public let updatedExisting: Bool

    public init(entry: EntrySnapshot, updatedExisting: Bool) {
        self.entry = entry
        self.updatedExisting = updatedExisting
    }
}

public struct ReviewQueueBatch: Equatable, Sendable {
    public let entries: [EntrySnapshot]
    public let hasMore: Bool

    public init(entries: [EntrySnapshot], hasMore: Bool) {
        self.entries = entries
        self.hasMore = hasMore
    }
}

public struct ReviewDueCounts: Equatable, Sendable {
    public let all: Int
    public let byCategory: [Int64: Int]

    public init(all: Int, byCategory: [Int64: Int]) {
        self.all = all
        self.byCategory = byCategory
    }
}

public struct RadioScopeCounts: Equatable, Sendable {
    public let all: Int
    public let byCategory: [Int64: Int]

    public init(all: Int, byCategory: [Int64: Int]) {
        self.all = all
        self.byCategory = byCategory
    }
}

public enum LibraryEntryType: String, CaseIterable, Codable, Sendable {
    case all = "ALL"
    case word = "WORD"
    case sentence = "SENTENCE"
}

public enum LibraryProgress: String, CaseIterable, Codable, Sendable {
    case all = "ALL"
    case new = "NEW"
    case learning = "LEARNING"
    case mastered = "MASTERED"
}

public struct LibraryQuery: Equatable, Sendable {
    public static let initialLimit = 100
    public static let defaultLimit = 50
    public static let maximumLimit = 100

    public let language: SupportedLanguage
    public let search: String?
    public let categoryID: Int64?
    public let type: LibraryEntryType
    public let progress: LibraryProgress
    public let offset: Int
    public let limit: Int

    public init(
        language: SupportedLanguage,
        search: String? = nil,
        categoryID: Int64? = nil,
        type: LibraryEntryType = .all,
        progress: LibraryProgress = .all,
        offset: Int = 0,
        limit: Int = LibraryQuery.defaultLimit
    ) {
        self.language = language
        self.search = search
        self.categoryID = categoryID
        self.type = type
        self.progress = progress
        self.offset = offset
        self.limit = limit
    }

    internal var effectiveSearch: String? {
        guard let search, !search.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
        return search
    }
    internal var effectiveOffset: Int { max(offset, 0) }
    internal var effectiveLimit: Int { min(max(limit, 0), Self.maximumLimit) }
}

public struct LibraryFacetCounts: Equatable, Sendable {
    public let categoryCounts: [Int64: Int]
    public let typeCounts: [LibraryEntryType: Int]
    public let progressCounts: [LibraryProgress: Int]

    public init(categoryCounts: [Int64: Int], typeCounts: [LibraryEntryType: Int], progressCounts: [LibraryProgress: Int]) {
        self.categoryCounts = categoryCounts
        self.typeCounts = typeCounts
        self.progressCounts = progressCounts
    }
}

public struct CategoryDeletionImpact: Equatable, Sendable {
    public let languageCounts: [String: Int]

    public var totalCount: Int { languageCounts.values.reduce(0, +) }

    public init(languageCounts: [String: Int]) {
        self.languageCounts = languageCounts
    }
}

public struct LibraryPage: Equatable, Sendable {
    public let entries: [EntrySnapshot]

    public init(entries: [EntrySnapshot]) {
        self.entries = entries
    }
}

public struct LibrarySummary: Equatable, Sendable {
    public let totalCount: Int
    public let facets: LibraryFacetCounts

    public init(totalCount: Int, facets: LibraryFacetCounts) {
        self.totalCount = totalCount
        self.facets = facets
    }
}

public struct LibraryResult: Equatable, Sendable {
    public let page: LibraryPage
    public let summary: LibrarySummary

    public init(page: LibraryPage, summary: LibrarySummary) {
        self.page = page
        self.summary = summary
    }
}

public struct EditEntryInput: Sendable {
    public let entryID: Int64
    public let language: SupportedLanguage
    public let text: String?
    public let translation: String?
    public let phonetic: String?
    public let notes: String?
    public let categoryID: Int64?
    public let updatedAt: Int64

    public init(entryID: Int64, language: SupportedLanguage, text: String? = nil, translation: String? = nil, phonetic: String? = nil, notes: String? = nil, categoryID: Int64? = nil, updatedAt: Int64) {
        self.entryID = entryID
        self.language = language
        self.text = text
        self.translation = translation
        self.phonetic = phonetic
        self.notes = notes
        self.categoryID = categoryID
        self.updatedAt = updatedAt
    }
}

public enum RadioPlayScope: String, CaseIterable, Codable, Hashable, Sendable {
    case all = "ALL"
    case completedOnly = "COMPLETED_ONLY"
}

public enum PhraseStoreError: Error, Equatable, Sendable {
    case defaultCategoryCannotBeDeleted
    case categoryNotFound(Int64)
    case entryNotFound(Int64)
    case entryAlreadyExists(Int64)
    case missingDefaultCategory
    case idOverflow
    case injectedFailure
    case emptyText
    case textTooLong
    case translationTooLong
    case emptyCategoryName
    case duplicateCategoryName
    case entryLanguageMismatch(Int64)
    case entryNotMastered(Int64)
    case emptyCSVExport
    case csvNoValidRecords
    case csvLanguageMismatch
}

/// A deliberately small value used only by focused rollback tests. Production callers use nil.
internal enum PhraseStoreFailurePoint: Sendable {
    case afterEntryUpdate
    case afterDuplicateLogInsert
    case afterCategoryReassignment
    case afterEntryDelete
    case afterRestoreDeletes
    case afterRestoreInsertions
    case afterEntryEdit
    case afterBatchMove
    case afterBatchDelete
    case afterCSVImport
    case afterRetrainUpdate
}
