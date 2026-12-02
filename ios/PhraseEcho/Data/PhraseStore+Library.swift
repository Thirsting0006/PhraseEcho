import Foundation
import SwiftData

extension PhraseStore {
    /// Reads the first page and its summary in one serial store call. The
    /// page, summary, and explicit ID snapshot are intentionally separate
    /// reads so ordinary browsing never materializes all matching IDs.
    public func library(query: LibraryQuery) throws -> LibraryResult {
        let startedAt = ProcessInfo.processInfo.systemUptime
        StartupDiagnostics.mark("library.store.begin")
        let page = try libraryPage(query: query)
        StartupDiagnostics.mark("library.store.page", since: startedAt)
        let summaryStartedAt = ProcessInfo.processInfo.systemUptime
        let summary = try librarySummary(query: query)
        StartupDiagnostics.mark("library.store.summary", since: summaryStartedAt)
        return LibraryResult(page: page, summary: summary)
    }

    /// Reads only the requested page. SwiftData applies every Library filter,
    /// stable ordering, offset, and limit in the database fetch.
    public func libraryPage(query: LibraryQuery) throws -> LibraryPage {
        guard query.effectiveLimit > 0 else { return LibraryPage(entries: []) }
        var descriptor = FetchDescriptor<Entry>(
            predicate: libraryPredicate(query),
            sortBy: [SortDescriptor(\.updatedAt, order: .reverse), SortDescriptor(\.id, order: .reverse)]
        )
        descriptor.fetchOffset = query.effectiveOffset
        descriptor.fetchLimit = query.effectiveLimit
        return LibraryPage(entries: try modelContext.fetch(descriptor).map(entrySnapshot))
    }

    /// Reads only total and linked facet counts. Every count is a native
    /// SwiftData count query with the facet's own dimension excluded.
    public func librarySummary(query: LibraryQuery) throws -> LibrarySummary {
        let totalCount = try modelContext.fetchCount(FetchDescriptor<Entry>(predicate: libraryPredicate(query)))
        let categories = try modelContext.fetch(FetchDescriptor<Category>())
        var categoryCounts: [Int64: Int] = [:]
        for category in categories {
            categoryCounts[category.id] = try modelContext.fetchCount(FetchDescriptor<Entry>(
                predicate: libraryPredicate(query, excluding: .category, categoryOverride: category.id)
            ))
        }

        var typeCounts: [LibraryEntryType: Int] = [:]
        for type in [LibraryEntryType.word, .sentence] {
            typeCounts[type] = try modelContext.fetchCount(FetchDescriptor<Entry>(
                predicate: libraryPredicate(query, excluding: .type, typeOverride: type.rawValue)
            ))
        }

        var progressCounts: [LibraryProgress: Int] = [:]
        for progress in [LibraryProgress.new, .learning, .mastered] {
            progressCounts[progress] = try modelContext.fetchCount(FetchDescriptor<Entry>(
                predicate: libraryPredicate(query, excluding: .progress, progressOverride: progress)
            ))
        }

        return LibrarySummary(
            totalCount: totalCount,
            facets: LibraryFacetCounts(
                categoryCounts: categoryCounts,
                typeCounts: typeCounts,
                progressCounts: progressCounts
            )
        )
    }

    /// Unfiltered per-category counts for one learning language. Selection and
    /// move destinations use this scope even when Library filters are active.
    public func categoryCounts(language: SupportedLanguage) throws -> [Int64: Int] {
        let languageCode = language.code
        let categories = try modelContext.fetch(FetchDescriptor<Category>())
        var counts: [Int64: Int] = [:]
        for category in categories {
            let categoryID = category.id
            counts[categoryID] = try modelContext.fetchCount(FetchDescriptor<Entry>(
                predicate: #Predicate<Entry> { entry in
                    entry.targetLanguageCode == languageCode && entry.categoryId == categoryID
                }
            ))
        }
        return counts
    }

    /// Reads the complete cross-language scope affected by category deletion.
    public func categoryDeletionImpact(categoryID: Int64) throws -> CategoryDeletionImpact {
        if categoryID == 1 { throw PhraseStoreError.defaultCategoryCannotBeDeleted }
        guard try fetchCategory(id: categoryID) != nil else {
            throw PhraseStoreError.categoryNotFound(categoryID)
        }
        let entries = try modelContext.fetch(FetchDescriptor<Entry>(
            predicate: #Predicate<Entry> { entry in entry.categoryId == categoryID }
        ))
        let counts = Dictionary(grouping: entries, by: \.targetLanguageCode)
            .mapValues(\.count)
        return CategoryDeletionImpact(languageCounts: counts)
    }

    public func matchingIDs(_ query: LibraryQuery) throws -> [Int64] {
        var descriptor = FetchDescriptor<Entry>(
            predicate: libraryPredicate(query)
        )
        descriptor.propertiesToFetch = [\.id]
        return try modelContext.fetch(descriptor).map(\.id)
    }

    public func editEntry(_ input: EditEntryInput) throws -> EntrySnapshot {
        try editEntry(input, failurePoint: nil)
    }

    func editEntry(_ input: EditEntryInput, failurePoint: PhraseStoreFailurePoint?) throws -> EntrySnapshot {
        let entry = try fetchEntry(id: input.entryID)
        guard entry.targetLanguageCode == input.language.code else {
            throw PhraseStoreError.entryLanguageMismatch(input.entryID)
        }
        if let text = input.text {
            guard !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { throw PhraseStoreError.emptyText }
            guard text.utf16.count <= 500 else { throw PhraseStoreError.textTooLong }
        }
        if let translation = input.translation, translation.utf16.count > 1_000 {
            throw PhraseStoreError.translationTooLong
        }
        let category: Category?
        if let categoryID = input.categoryID {
            category = try fetchCategory(id: categoryID)
            guard category != nil else { throw PhraseStoreError.categoryNotFound(categoryID) }
        } else {
            category = nil
        }
        do {
            try modelContext.transaction {
                if let text = input.text { entry.text = text }
                if let translation = input.translation { entry.translation = translation }
                if let phonetic = input.phonetic { entry.phonetic = phonetic }
                if let notes = input.notes { entry.notes = notes }
                if let category {
                    entry.categoryId = category.id
                    entry.category = category
                }
                entry.updatedAt = input.updatedAt
                if failurePoint == .afterEntryEdit { throw PhraseStoreError.injectedFailure }
                try modelContext.save()
            }
            return entrySnapshot(entry)
        } catch {
            modelContext.rollback()
            throw error
        }
    }

    public func editEntry(entryID: Int64, language: SupportedLanguage, text: String? = nil, translation: String? = nil, phonetic: String? = nil, notes: String? = nil, categoryID: Int64? = nil, updatedAt: Int64) throws -> EntrySnapshot {
        try editEntry(EditEntryInput(entryID: entryID, language: language, text: text, translation: translation, phonetic: phonetic, notes: notes, categoryID: categoryID, updatedAt: updatedAt), failurePoint: nil)
    }

    func editEntry(entryID: Int64, language: SupportedLanguage, text: String? = nil, translation: String? = nil, phonetic: String? = nil, notes: String? = nil, categoryID: Int64? = nil, updatedAt: Int64, failurePoint: PhraseStoreFailurePoint?) throws -> EntrySnapshot {
        try editEntry(EditEntryInput(entryID: entryID, language: language, text: text, translation: translation, phonetic: phonetic, notes: notes, categoryID: categoryID, updatedAt: updatedAt), failurePoint: failurePoint)
    }

    public func moveEntries(entryIDs: [Int64], language: SupportedLanguage, categoryID: Int64, now: Int64) throws {
        try moveEntries(entryIDs: entryIDs, language: language, categoryID: categoryID, now: now, failurePoint: nil)
    }

    func moveEntries(entryIDs: [Int64], language: SupportedLanguage, categoryID: Int64, now: Int64, failurePoint: PhraseStoreFailurePoint?) throws {
        guard let category = try fetchCategory(id: categoryID) else { throw PhraseStoreError.categoryNotFound(categoryID) }
        do {
            try modelContext.transaction {
                try forEachResolvedBatch(entryIDs, language: language) { entries in
                    for entry in entries {
                        entry.categoryId = category.id
                        entry.category = category
                        entry.updatedAt = now
                    }
                }
                if failurePoint == .afterBatchMove { throw PhraseStoreError.injectedFailure }
                try modelContext.save()
            }
        } catch {
            modelContext.rollback()
            throw error
        }
    }

    public func deleteEntries(entryIDs: [Int64], language: SupportedLanguage) throws {
        try deleteEntries(entryIDs: entryIDs, language: language, failurePoint: nil)
    }

    public func deletedEntrySnapshot(entryID: Int64) throws -> DeletedEntrySnapshot {
        let entry = try fetchEntry(id: entryID)
        guard let category = try fetchCategory(id: entry.categoryId) else {
            throw PhraseStoreError.categoryNotFound(entry.categoryId)
        }
        let logs = try modelContext.fetch(FetchDescriptor<ReviewLog>(predicate: #Predicate<ReviewLog> { log in
            log.entryId == entryID
        }))
        return DeletedEntrySnapshot(
            category: categorySnapshot(category),
            entry: entrySnapshot(entry),
            reviewLogs: logs.map {
                ReviewLogSnapshot(
                    id: $0.id,
                    entryID: $0.entryId,
                    grade: $0.grade,
                    levelBefore: $0.levelBefore,
                    levelAfter: $0.levelAfter,
                    reviewedAt: $0.reviewedAt,
                    replayCount: $0.replayCount,
                    isRevealed: $0.isRevealed,
                    scheduledDueAt: $0.scheduledDueAt
                )
            }
        )
    }

    public func restoreDeletedEntry(_ snapshot: DeletedEntrySnapshot) throws {
        let entryID = snapshot.entry.id
        var entryDescriptor = FetchDescriptor<Entry>(predicate: #Predicate<Entry> { entry in
            entry.id == entryID
        })
        entryDescriptor.fetchLimit = 1
        guard try modelContext.fetch(entryDescriptor).isEmpty else {
            throw PhraseStoreError.entryAlreadyExists(entryID)
        }
        guard let category = try fetchCategory(id: snapshot.category.id) else {
            throw PhraseStoreError.categoryNotFound(snapshot.category.id)
        }
        do {
            try modelContext.transaction {
                let staleExposures = try modelContext.fetch(FetchDescriptor<RadioExposure>(predicate: #Predicate<RadioExposure> { exposure in
                    exposure.entryId == entryID
                }))
                staleExposures.forEach(modelContext.delete)
                let value = snapshot.entry
                let entry = Entry(
                    id: value.id,
                    type: value.type,
                    text: value.text,
                    translation: value.translation,
                    notes: value.notes,
                    userAudioPath: value.userAudioPath,
                    ttsAudioPath: value.ttsAudioPath,
                    categoryId: value.categoryID,
                    tags: value.tags,
                    weight: value.weight,
                    level: value.level,
                    streak: value.streak,
                    isMastered: value.isMastered,
                    nextReviewAt: value.nextReviewAt,
                    lastReviewedAt: value.lastReviewedAt,
                    totalReviews: value.totalReviews,
                    correctReviews: value.correctReviews,
                    createdAt: value.createdAt,
                    updatedAt: value.updatedAt,
                    phonetic: value.phonetic,
                    targetLanguageCode: value.targetLanguageCode,
                    easinessFactor: value.easinessFactor,
                    currentInterval: value.currentInterval,
                    maxLevelReached: value.maxLevelReached,
                    lastGrade: value.lastGrade,
                    category: category,
                    directCapturedAt: value.directCapturedAt
                )
                modelContext.insert(entry)
                for log in snapshot.reviewLogs {
                    modelContext.insert(ReviewLog(
                        id: log.id,
                        entryId: log.entryID,
                        grade: log.grade,
                        levelBefore: log.levelBefore,
                        levelAfter: log.levelAfter,
                        reviewedAt: log.reviewedAt,
                        replayCount: log.replayCount,
                        isRevealed: log.isRevealed,
                        entry: entry,
                        scheduledDueAt: log.scheduledDueAt
                    ))
                }
                try modelContext.save()
            }
        } catch {
            modelContext.rollback()
            throw error
        }
    }

    func deleteEntries(entryIDs: [Int64], language: SupportedLanguage, failurePoint: PhraseStoreFailurePoint?) throws {
        do {
            try modelContext.transaction {
                try forEachResolvedBatch(entryIDs, language: language) { batch in
                    let batchIDs = Set(batch.map(\.id))
                    let logs = try modelContext.fetch(FetchDescriptor<ReviewLog>(predicate: #Predicate<ReviewLog> { log in
                        batchIDs.contains(log.entryId)
                    }))
                    logs.forEach(modelContext.delete)
                    let exposures = try modelContext.fetch(FetchDescriptor<RadioExposure>(predicate: #Predicate<RadioExposure> { exposure in
                        batchIDs.contains(exposure.entryId)
                    }))
                    exposures.forEach(modelContext.delete)
                    batch.forEach(modelContext.delete)
                }
                if failurePoint == .afterBatchDelete { throw PhraseStoreError.injectedFailure }
                try modelContext.save()
            }
        } catch {
            modelContext.rollback()
            throw error
        }
    }

    private enum FacetDimension {
        case category
        case type
        case progress
        case none
    }

    private func libraryPredicate(
        _ query: LibraryQuery,
        excluding: FacetDimension = .none,
        categoryOverride: Int64? = nil,
        typeOverride: String? = nil,
        progressOverride: LibraryProgress? = nil
    ) -> Predicate<Entry> {
        let languageCode = query.language.code
        let search = query.effectiveSearch ?? ""
        let hasSearch = !search.isEmpty

        let categoryValue = categoryOverride ?? query.categoryID ?? 0
        let categoryEnabled = categoryOverride != nil || (excluding != .category && query.categoryID != nil)

        let typeValue = typeOverride ?? (excluding == .type || query.type == .all ? nil : query.type.rawValue) ?? ""
        let typeEnabled = !typeValue.isEmpty

        let appliedProgress = progressOverride ?? (excluding == .progress ? .all : query.progress)
        switch appliedProgress {
        case .all:
            return #Predicate<Entry> { entry in
                entry.targetLanguageCode == languageCode &&
                (!hasSearch || entry.text.localizedStandardContains(search) || entry.translation.localizedStandardContains(search)) &&
                (!categoryEnabled || entry.categoryId == categoryValue) &&
                (!typeEnabled || entry.type == typeValue)
            }
        case .new:
            return #Predicate<Entry> { entry in
                entry.targetLanguageCode == languageCode &&
                (!hasSearch || entry.text.localizedStandardContains(search) || entry.translation.localizedStandardContains(search)) &&
                (!categoryEnabled || entry.categoryId == categoryValue) &&
                (!typeEnabled || entry.type == typeValue) &&
                entry.totalReviews == 0 && !entry.isMastered
            }
        case .learning:
            return #Predicate<Entry> { entry in
                entry.targetLanguageCode == languageCode &&
                (!hasSearch || entry.text.localizedStandardContains(search) || entry.translation.localizedStandardContains(search)) &&
                (!categoryEnabled || entry.categoryId == categoryValue) &&
                (!typeEnabled || entry.type == typeValue) &&
                entry.totalReviews > 0 && !entry.isMastered
            }
        case .mastered:
            return #Predicate<Entry> { entry in
                entry.targetLanguageCode == languageCode &&
                (!hasSearch || entry.text.localizedStandardContains(search) || entry.translation.localizedStandardContains(search)) &&
                (!categoryEnabled || entry.categoryId == categoryValue) &&
                (!typeEnabled || entry.type == typeValue) &&
                entry.isMastered
            }
        }
    }

    private func forEachResolvedBatch(
        _ ids: [Int64],
        language: SupportedLanguage,
        _ body: ([Entry]) throws -> Void
    ) throws {
        var uniqueIDs: [Int64] = []
        var seenIDs: Set<Int64> = []
        for id in ids where seenIDs.insert(id).inserted { uniqueIDs.append(id) }
        guard !uniqueIDs.isEmpty else { return }
        for start in stride(from: 0, to: uniqueIDs.count, by: Self.libraryDatabaseBatchSize) {
            let end = min(start + Self.libraryDatabaseBatchSize, uniqueIDs.count)
            let batch = Array(uniqueIDs[start..<end])
            let batchIDs = Set(batch)
            let descriptor = FetchDescriptor<Entry>(predicate: #Predicate<Entry> { entry in
                batchIDs.contains(entry.id)
            })
            let entries = try modelContext.fetch(descriptor)
            let entriesByID = Dictionary(uniqueKeysWithValues: entries.map { ($0.id, $0) })
            var resolved: [Entry] = []
            resolved.reserveCapacity(batch.count)
            for id in batch {
                guard let entry = entriesByID[id] else { throw PhraseStoreError.entryNotFound(id) }
                guard entry.targetLanguageCode == language.code else { throw PhraseStoreError.entryLanguageMismatch(id) }
                resolved.append(entry)
            }
            try body(resolved)
        }
    }
}
