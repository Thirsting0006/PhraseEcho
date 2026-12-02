import Foundation
import SwiftData

/// The sole SwiftData boundary for persistence operations.
public actor PhraseStore: ModelActor {
    internal static let libraryDatabaseBatchSize = 256
    public let modelContainer: ModelContainer
    public let modelExecutor: any ModelExecutor

    public init(modelContainer: ModelContainer) {
        self.modelContainer = modelContainer
        let context = ModelContext(modelContainer)
        self.modelExecutor = DefaultSerialModelExecutor(modelContext: context)
    }

    /// Creates the container and its serial ModelContext away from the main
    /// actor. SwiftData's DefaultSerialModelExecutor follows the context's
    /// creation executor, so this boundary must be established before the
    /// store reaches the UI.
    internal static func makeForBackground(modelContainer: ModelContainer? = nil) async throws -> PhraseStore {
        try await Task.detached(priority: .userInitiated) {
            // iCloud is a JSON file destination only; keep this existing local
            // store local even when the app gains iCloud container entitlements.
            let container = try modelContainer ?? ModelContainer(
                for: Category.self, Entry.self, ReviewLog.self, RadioExposure.self,
                configurations: ModelConfiguration(cloudKitDatabase: .none)
            )
            return PhraseStore(modelContainer: container)
        }.value
    }

    /// Runtime probe used by the focused persistence executor test.
    internal func persistenceWorkRunsOnMainThread() -> Bool {
        Thread.isMainThread
    }

    /// Creates the one required default category at the serial persistence
    /// boundary. Repeated calls and legal existing data are no-ops.
    public func ensureDefaultCategory(now: Int64) throws {
        let categories = try modelContext.fetch(FetchDescriptor<Category>())
        let defaults = categories.filter { $0.isDefault == 1 }
        guard defaults.count <= 1 else { throw PhraseStoreError.missingDefaultCategory }
        if let existing = categories.first(where: { $0.id == 1 }) {
            guard existing.isDefault == 1, defaults.count == 1 else {
                throw PhraseStoreError.missingDefaultCategory
            }
            return
        }
        guard defaults.isEmpty else { throw PhraseStoreError.missingDefaultCategory }
        do {
            try modelContext.transaction {
                if try fetchCategory(id: 1) == nil {
                    modelContext.insert(Category(id: 1, name: "General", isDefault: 1, sortOrder: 0, createdAt: now))
                    try modelContext.save()
                }
            }
        } catch {
            modelContext.rollback()
            throw error
        }
    }

    /// Returns the learning languages that currently have saved entries.
    /// Speech-model eviction uses this set to avoid evicting a language with
    /// data the user is actively learning.
    public func languageCodesWithEntries() throws -> Set<String> {
        let startedAt = ProcessInfo.processInfo.systemUptime
        StartupDiagnostics.mark("protection.query.begin")
        defer { StartupDiagnostics.mark("protection.query.end", since: startedAt) }
        let entries = try modelContext.fetch(FetchDescriptor<Entry>())
        return Set(entries.map(\.targetLanguageCode))
    }

    /// Persists one Add operation, including same-language duplicate handling
    /// and its GOOD reinforcement log, in one transaction.
    public func saveEntry(_ input: AddEntryInput, now: Int64) throws -> SaveEntryResult {
        try saveEntry(input, now: now, failurePoint: nil)
    }

    /// Returns the existing same-language entry whose normalized text matches
    /// the current draft. Used only for the Add-page inline indicator.
    public func findDuplicateCandidate(text: String, language: SupportedLanguage) throws -> EntrySnapshot? {
        let normalizedText = TextNormalizer.normalize(text)
        guard !normalizedText.isEmpty else { return nil }
        let languageCode = language.code
        let descriptor = FetchDescriptor<Entry>(predicate: #Predicate<Entry> { entry in
            entry.targetLanguageCode == languageCode
        })
        guard let existing = try modelContext.fetch(descriptor).first(where: {
            TextNormalizer.normalize($0.text) == normalizedText
        }) else {
            return nil
        }
        return entrySnapshot(existing)
    }

    func saveEntry(
        _ input: AddEntryInput,
        now: Int64,
        failurePoint: PhraseStoreFailurePoint? = nil
    ) throws -> SaveEntryResult {
        let language = input.language
        let categoryID = input.categoryID
        let text = input.text.trimmingCharacters(in: .whitespacesAndNewlines)
        let translation = input.translation.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { throw PhraseStoreError.emptyText }
        guard text.utf16.count <= 500 else { throw PhraseStoreError.textTooLong }
        guard translation.utf16.count <= 1_000 else { throw PhraseStoreError.translationTooLong }
        guard let category = try fetchCategory(id: categoryID) else {
            throw PhraseStoreError.categoryNotFound(categoryID)
        }

        let normalizedText = TextNormalizer.normalize(text)
        let languageCode = language.code
        let descriptor = FetchDescriptor<Entry>(predicate: #Predicate<Entry> { entry in
            entry.targetLanguageCode == languageCode
        })
        let existing = try modelContext.fetch(descriptor).first {
            TextNormalizer.normalize($0.text) == normalizedText
        }
        if let existing {
            let oldLevel = existing.level
            let mergedTranslation = mergeTranslation(existing: existing.translation, incoming: translation)
            do {
                try modelContext.transaction {
                    // Duplicate reinforcement is an exposure, not a formal review.
                    // It leaves all scheduling and formal-review state untouched.
                    existing.type = TextNormalizer.determineType(existing.text).rawValue.uppercased()
                    existing.translation = mergedTranslation
                    if let phonetic = input.phonetic?.trimmingCharacters(in: .whitespacesAndNewlines), !phonetic.isEmpty {
                        existing.phonetic = phonetic
                    }
                    existing.updatedAt = now
                    existing.totalReviews = incrementing(existing.totalReviews)
                    existing.correctReviews = incrementing(existing.correctReviews)
                    let log = ReviewLog(
                        id: try nextReviewLogID(), entryId: existing.id, grade: ReviewGrade.good.rawValue,
                        levelBefore: oldLevel, levelAfter: oldLevel, reviewedAt: now,
                        replayCount: 0, isRevealed: false, entry: existing, scheduledDueAt: nil
                    )
                    modelContext.insert(log)
                    if failurePoint == .afterDuplicateLogInsert { throw PhraseStoreError.injectedFailure }
                    try modelContext.save()
                }
                return SaveEntryResult(entry: entrySnapshot(existing), updatedExisting: true)
            } catch {
                modelContext.rollback()
                throw error
            }
        }

        let type = TextNormalizer.determineType(text)
        let phonetic = input.phonetic?.trimmingCharacters(in: .whitespacesAndNewlines)
        var createdEntry: Entry?
        do {
            try modelContext.transaction {
                let entry = Entry(
                    id: try nextID(modelContext.fetch(FetchDescriptor<Entry>()).map(\.id)),
                    type: type.rawValue.uppercased(), text: text, translation: translation,
                    categoryId: category.id, tags: "[]", weight: WeightCalculator.calculate(text: text, type: type),
                    level: 1, streak: 0, isMastered: false,
                    nextReviewAt: saturatingAdd(now, 4 * 60 * 60 * 1000), lastReviewedAt: 0,
                    totalReviews: 0, correctReviews: 0, createdAt: now, updatedAt: now,
                    phonetic: phonetic?.isEmpty == true ? nil : phonetic,
                    targetLanguageCode: language.code, easinessFactor: 2.5, currentInterval: 0,
                    maxLevelReached: 1, lastGrade: nil, category: category,
                    directCapturedAt: now
                )
                createdEntry = entry
                modelContext.insert(entry)
                try modelContext.save()
            }
            guard let createdEntry else { throw PhraseStoreError.entryNotFound(0) }
            return SaveEntryResult(entry: entrySnapshot(createdEntry), updatedExisting: false)
        } catch {
            modelContext.rollback()
            throw error
        }
    }

    /// Reads the latest persisted entry for the requested language.
    public func entry(entryID: Int64, language: SupportedLanguage) throws -> EntrySnapshot {
        let entry = try fetchEntry(id: entryID)
        guard entry.targetLanguageCode == language.code else {
            throw PhraseStoreError.entryLanguageMismatch(entryID)
        }
        return entrySnapshot(entry)
    }

    /// Lightweight category read for Add. It never materializes Entry rows.
    public func categories() throws -> [CategorySnapshot] {
        try modelContext.fetch(FetchDescriptor<Category>()).sorted {
            if $0.sortOrder != $1.sortOrder { return $0.sortOrder < $1.sortOrder }
            return $0.id < $1.id
        }.map(categorySnapshot)
    }

    public func createCategory(name: String, now: Int64) throws -> CategorySnapshot {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { throw PhraseStoreError.emptyCategoryName }
        let categories = try modelContext.fetch(FetchDescriptor<Category>())
        guard !categories.contains(where: { $0.name.caseInsensitiveCompare(trimmed) == .orderedSame }) else {
            throw PhraseStoreError.duplicateCategoryName
        }
        let maximumSortOrder = categories.map(\.sortOrder).max()
        let sortOrder: Int
        if let maximumSortOrder {
            guard maximumSortOrder < Int.max else { throw PhraseStoreError.idOverflow }
            sortOrder = maximumSortOrder + 1
        } else {
            sortOrder = 0
        }
        let category = Category(id: try nextID(categories.map(\.id)), name: trimmed, isDefault: 0, sortOrder: sortOrder, createdAt: now)
        do {
            try modelContext.transaction {
                modelContext.insert(category)
                try modelContext.save()
            }
            return categorySnapshot(category)
        } catch {
            modelContext.rollback()
            throw error
        }
    }

    public func renameCategory(categoryID: Int64, name: String) throws -> CategorySnapshot {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { throw PhraseStoreError.emptyCategoryName }
        guard let category = try fetchCategory(id: categoryID) else { throw PhraseStoreError.categoryNotFound(categoryID) }
        let categories = try modelContext.fetch(FetchDescriptor<Category>())
        guard !categories.contains(where: { $0.id != categoryID && $0.name.caseInsensitiveCompare(trimmed) == .orderedSame }) else {
            throw PhraseStoreError.duplicateCategoryName
        }
        do {
            try modelContext.transaction {
                category.name = trimmed
                try modelContext.save()
            }
            return categorySnapshot(category)
        } catch {
            modelContext.rollback()
            throw error
        }
    }

    public func deleteCategory(categoryID: Int64, now: Int64) throws {
        try deleteCategory(categoryID: categoryID, now: now, failurePoint: nil)
    }

    func deleteCategory(
        categoryID: Int64,
        now: Int64,
        failurePoint: PhraseStoreFailurePoint? = nil
    ) throws {
        if categoryID == 1 { throw PhraseStoreError.defaultCategoryCannotBeDeleted }
        let defaultCategory = try fetchDefaultCategory()
        guard let category = try fetchCategory(id: categoryID) else {
            throw PhraseStoreError.categoryNotFound(categoryID)
        }
        do {
            try modelContext.transaction {
                let categoryID = category.id
                let entries = try modelContext.fetch(FetchDescriptor<Entry>(predicate: #Predicate<Entry> { entry in
                    entry.categoryId == categoryID
                }))
                for entry in entries {
                    entry.categoryId = defaultCategory.id
                    entry.category = defaultCategory
                    entry.updatedAt = now
                }
                if failurePoint == .afterCategoryReassignment { throw PhraseStoreError.injectedFailure }
                modelContext.delete(category)
                try modelContext.save()
            }
        } catch {
            modelContext.rollback()
            throw error
        }
    }

    public func deleteEntry(entryID: Int64) throws {
        try deleteEntry(entryID: entryID, failurePoint: nil)
    }

    func deleteEntry(entryID: Int64, failurePoint: PhraseStoreFailurePoint? = nil) throws {
        let entry = try fetchEntry(id: entryID)
        do {
            try modelContext.transaction {
                let entryID = entry.id
                let logs = try modelContext.fetch(FetchDescriptor<ReviewLog>(predicate: #Predicate<ReviewLog> { log in
                    log.entryId == entryID
                }))
                logs.forEach(modelContext.delete)
                let exposures = try modelContext.fetch(FetchDescriptor<RadioExposure>(predicate: #Predicate<RadioExposure> { exposure in
                    exposure.entryId == entryID
                }))
                exposures.forEach(modelContext.delete)
                modelContext.delete(entry)
                if failurePoint == .afterEntryDelete { throw PhraseStoreError.injectedFailure }
                try modelContext.save()
            }
        } catch {
            modelContext.rollback()
            throw error
        }
    }

    func allocateCategoryID() throws -> Int64 { try nextID(modelContext.fetch(FetchDescriptor<Category>()).map(\.id)) }
    func allocateEntryID() throws -> Int64 { try nextID(modelContext.fetch(FetchDescriptor<Entry>()).map(\.id)) }
    func allocateReviewLogID() throws -> Int64 { try nextReviewLogID() }

    // MARK: - Shared Internal Helpers

    internal func nextReviewLogID() throws -> Int64 {
        try nextID(modelContext.fetch(FetchDescriptor<ReviewLog>()).map(\.id))
    }

    internal func nextID(_ ids: [Int64]) throws -> Int64 {
        let maximum = ids.filter { $0 > 0 }.max() ?? 0
        guard maximum < Int64.max else { throw PhraseStoreError.idOverflow }
        return maximum + 1
    }

    internal func fetchCategory(id: Int64) throws -> Category? {
        var descriptor = FetchDescriptor<Category>(predicate: #Predicate<Category> { category in category.id == id })
        descriptor.fetchLimit = 1
        return try modelContext.fetch(descriptor).first
    }

    internal func fetchDefaultCategory() throws -> Category {
        guard let category = try fetchCategory(id: 1), category.isDefault == 1 else {
            throw PhraseStoreError.missingDefaultCategory
        }
        return category
    }

    internal func fetchEntry(id: Int64) throws -> Entry {
        var descriptor = FetchDescriptor<Entry>(predicate: #Predicate<Entry> { entry in entry.id == id })
        descriptor.fetchLimit = 1
        guard let entry = try modelContext.fetch(descriptor).first else {
            throw PhraseStoreError.entryNotFound(id)
        }
        return entry
    }

    internal func entrySnapshot(_ entry: Entry) -> EntrySnapshot {
        EntrySnapshot(
            id: entry.id, type: entry.type, text: entry.text, translation: entry.translation, notes: entry.notes,
            userAudioPath: entry.userAudioPath, ttsAudioPath: entry.ttsAudioPath, categoryID: entry.categoryId,
            tags: entry.tags, weight: entry.weight, level: entry.level, streak: entry.streak, isMastered: entry.isMastered,
            nextReviewAt: entry.nextReviewAt, lastReviewedAt: entry.lastReviewedAt, totalReviews: entry.totalReviews,
            correctReviews: entry.correctReviews, createdAt: entry.createdAt, updatedAt: entry.updatedAt,
            phonetic: entry.phonetic, targetLanguageCode: entry.targetLanguageCode, easinessFactor: entry.easinessFactor,
            currentInterval: entry.currentInterval, maxLevelReached: entry.maxLevelReached, lastGrade: entry.lastGrade,
            directCapturedAt: entry.directCapturedAt
        )
    }

    internal func categorySnapshot(_ category: Category) -> CategorySnapshot {
        CategorySnapshot(id: category.id, name: category.name, isDefault: category.isDefault, sortOrder: category.sortOrder, createdAt: category.createdAt)
    }

    internal func incrementing(_ value: Int) -> Int {
        value == Int.max ? Int.max : value + 1
    }

    internal func saturatingAdd(_ lhs: Int64, _ rhs: Int64) -> Int64 {
        if rhs > 0 && lhs > Int64.max - rhs { return Int64.max }
        if rhs < 0 && lhs < Int64.min - rhs { return Int64.min }
        return lhs + rhs
    }

    private func mergeTranslation(existing: String, incoming: String) -> String {
        guard !incoming.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return existing }
        guard !existing.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return incoming }
        let normalizedNew = TextNormalizer.normalizeTranslation(incoming)
        let alreadyContains = existing.split(separator: "//", omittingEmptySubsequences: false).contains { component in
            let normalizedExisting = TextNormalizer.normalizeTranslation(String(component).trimmingCharacters(in: .whitespacesAndNewlines))
            if normalizedExisting == normalizedNew { return true }
            guard normalizedExisting.unicodeScalars.contains(where: { scalar in
                (0x4E00...0x9FFF).contains(scalar.value)
            }) else { return false }
            let left = Set(normalizedExisting)
            let right = Set(normalizedNew)
            let union = left.union(right)
            return !union.isEmpty && Double(left.intersection(right).count) / Double(union.count) >= 0.6
        }
        return alreadyContains ? existing : "\(existing) // \(incoming)"
    }
}
