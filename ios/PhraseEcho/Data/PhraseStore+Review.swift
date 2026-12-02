import Foundation
import SwiftData

extension PhraseStore {
    /// Read-only snapshot for the Radio player. Unlike the review queue this
    /// deliberately includes due, future, and mastered entries.
    public func radioEntries(
        language: SupportedLanguage,
        categoryID: Int64? = nil,
        scope: RadioPlayScope = .all
    ) throws -> [EntrySnapshot] {
        let languageCode = language.code
        let categoryEnabled = categoryID != nil
        let categoryValue = categoryID ?? 0
        let completedOnly = scope == .completedOnly
        let descriptor = FetchDescriptor<Entry>(
            predicate: #Predicate<Entry> { entry in
                entry.targetLanguageCode == languageCode
                    && (!categoryEnabled || entry.categoryId == categoryValue)
                    && (!completedOnly || entry.isMastered)
            },
            sortBy: [SortDescriptor(\.id, order: .forward)]
        )
        return try modelContext.fetch(descriptor).map(entrySnapshot)
    }

    public func radioScopeCounts(
        language: SupportedLanguage,
        scope: RadioPlayScope = .all
    ) throws -> RadioScopeCounts {
        let languageCode = language.code
        let completedOnly = scope == .completedOnly
        let all = try modelContext.fetchCount(FetchDescriptor<Entry>(predicate: #Predicate<Entry> { entry in
            entry.targetLanguageCode == languageCode
                && (!completedOnly || entry.isMastered)
        }))
        let categories = try modelContext.fetch(FetchDescriptor<Category>())
        var byCategory: [Int64: Int] = [:]
        for category in categories {
            let categoryID = category.id
            byCategory[categoryID] = try modelContext.fetchCount(FetchDescriptor<Entry>(predicate: #Predicate<Entry> { entry in
                entry.targetLanguageCode == languageCode
                    && entry.categoryId == categoryID
                    && (!completedOnly || entry.isMastered)
            }))
        }
        return RadioScopeCounts(all: all, byCategory: byCategory)
    }

    /// Updates the latest device-local Radio exposure. This is deliberately a
    /// separate write from Entry and never changes Entry.updatedAt.
    public func recordRadioExposure(entryID: Int64, at timestamp: Int64) throws {
        var entryDescriptor = FetchDescriptor<Entry>(predicate: #Predicate<Entry> { entry in
            entry.id == entryID
        })
        entryDescriptor.fetchLimit = 1
        guard try !modelContext.fetch(entryDescriptor).isEmpty else { return }
        let existing = try modelContext.fetch(FetchDescriptor<RadioExposure>(
            predicate: #Predicate<RadioExposure> { exposure in exposure.entryId == entryID }
        )).first
        if let existing {
            existing.lastHeardAt = timestamp
        } else {
            modelContext.insert(RadioExposure(entryId: entryID, lastHeardAt: timestamp))
        }
        try modelContext.save()
    }

    public func radioExposure(entryID: Int64) throws -> Int64? {
        try modelContext.fetch(FetchDescriptor<RadioExposure>(
            predicate: #Predicate<RadioExposure> { exposure in exposure.entryId == entryID }
        )).first?.lastHeardAt
    }

    public func reviewDueCounts(language: SupportedLanguage, now: Int64) throws -> ReviewDueCounts {
        let languageCode = language.code
        let all = try modelContext.fetchCount(FetchDescriptor<Entry>(predicate: #Predicate<Entry> { entry in
            entry.targetLanguageCode == languageCode
                && !entry.isMastered
                && entry.nextReviewAt <= now
        }))
        let categories = try modelContext.fetch(FetchDescriptor<Category>())
        var byCategory: [Int64: Int] = [:]
        for category in categories {
            let categoryID = category.id
            byCategory[categoryID] = try modelContext.fetchCount(FetchDescriptor<Entry>(predicate: #Predicate<Entry> { entry in
                entry.targetLanguageCode == languageCode
                    && entry.categoryId == categoryID
                    && !entry.isMastered
                    && entry.nextReviewAt <= now
            }))
        }
        return ReviewDueCounts(all: all, byCategory: byCategory)
    }

    /// Reads only the bounded set needed for the requested review session.
    public func reviewQueue(
        language: SupportedLanguage,
        categoryID: Int64? = nil,
        now: Int64,
        limit: Int = ReviewQueuePolicy.defaultBatchSize
    ) throws -> ReviewQueueBatch {
        let effectiveLimit = min(max(limit, 0), ReviewQueuePolicy.defaultBatchSize)
        guard effectiveLimit > 0 else { return ReviewQueueBatch(entries: [], hasMore: false) }
        let probeLimit = ReviewQueuePolicy.probeSize
        let languageCode = language.code
        let layers: [ReviewQueueLayer] = [.protectedFresh, .activeFuzzy, .ordinaryLearning, .recovery]
        var selected: [ReviewQueueCandidate] = []
        var selectedIDs = Set<Int64>()

        for layer in layers {
            let candidates = try fetchQueueLayer(
                layer: layer,
                languageCode: languageCode,
                categoryID: categoryID,
                now: now,
                limit: probeLimit
            )
            for candidate in candidates where selectedIDs.insert(candidate.id).inserted {
                selected.append(candidate)
                if selected.count == probeLimit { break }
            }
            if selected.count == probeLimit { break }
        }

        if selected.count < effectiveLimit {
            let sweepEntries = try fetchQueueSweep(
                languageCode: languageCode,
                categoryID: categoryID,
                now: now,
                windowEnd: saturatingAdd(now, ReviewQueuePolicy.sweepWindow),
                excluding: selectedIDs,
                limit: probeLimit - selected.count
            )
            let sweepCandidates = try queueCandidates(sweepEntries).filter {
                !ReviewQueuePolicy.isCoolingEntry($0)
            }
            for candidate in sweepCandidates where selectedIDs.insert(candidate.id).inserted {
                selected.append(candidate)
                if selected.count == probeLimit { break }
            }
        }

        let hasMore = selected.count > effectiveLimit
        return ReviewQueueBatch(entries: try queueSnapshots(for: selected.prefix(effectiveLimit).map(\.id)), hasMore: hasMore)
    }

    public func submitReview(
        entryID: Int64,
        grade: ReviewGrade,
        now: Int64,
        replayCount: Int = 0,
        isRevealed: Bool = false
    ) throws -> EntrySnapshot {
        try submitReview(
            entryID: entryID,
            grade: grade,
            now: now,
            replayCount: replayCount,
            isRevealed: isRevealed,
            failurePoint: nil
        )
    }

    func submitReview(
        entryID: Int64,
        grade: ReviewGrade,
        now: Int64,
        replayCount: Int = 0,
        isRevealed: Bool = false,
        failurePoint: PhraseStoreFailurePoint? = nil
    ) throws -> EntrySnapshot {
        let entry = try fetchEntry(id: entryID)
        let oldLevel = entry.level
        let scheduledDueAt = entry.nextReviewAt
        let review = ReviewEngine.calculate(context: ReviewContext(
            currentInterval: entry.currentInterval,
            currentEf: entry.easinessFactor,
            maxLevelReached: entry.maxLevelReached,
            grade: grade,
            currentStreak: entry.streak == Int.max ? Int.max - 1 : entry.streak,
            lastGrade: entry.lastGrade.flatMap(ReviewGrade.init(rawValue:)),
            totalReviews: entry.totalReviews == Int.max ? Int.max - 1 : entry.totalReviews,
            entryLevel: entry.level
        ))
        let newTotalReviews = incrementing(entry.totalReviews)
        let newCorrectReviews = grade == .good ? incrementing(entry.correctReviews) : entry.correctReviews

        do {
            try modelContext.transaction {
                entry.easinessFactor = review.nextEf
                entry.currentInterval = review.nextInterval
                entry.nextReviewAt = saturatingAdd(now, review.nextInterval)
                entry.level = review.newLevel
                entry.maxLevelReached = review.newMaxLevelReached
                entry.streak = review.newStreak
                entry.totalReviews = newTotalReviews
                entry.correctReviews = newCorrectReviews
                entry.lastReviewedAt = now
                entry.lastGrade = grade.rawValue
                entry.updatedAt = now
                if failurePoint == .afterEntryUpdate { throw PhraseStoreError.injectedFailure }

                let log = ReviewLog(
                    id: try nextReviewLogID(),
                    entryId: entry.id,
                    grade: grade.rawValue,
                    levelBefore: oldLevel,
                    levelAfter: review.newLevel,
                    reviewedAt: now,
                    replayCount: replayCount,
                    isRevealed: isRevealed,
                    entry: entry,
                    scheduledDueAt: scheduledDueAt
                )
                modelContext.insert(log)
                if !entry.isMastered {
                    entry.isMastered = try formalGoodRunCompletes(entryID: entry.id, currentLogID: log.id)
                }
                try modelContext.save()
            }
            return entrySnapshot(entry)
        } catch {
            modelContext.rollback()
            throw error
        }
    }

    public func retrainCompletedEntry(
        entryID: Int64,
        language: SupportedLanguage,
        now: Int64
    ) throws -> EntrySnapshot {
        try retrainCompletedEntry(
            entryID: entryID,
            language: language,
            now: now,
            failurePoint: nil
        )
    }

    func retrainCompletedEntry(
        entryID: Int64,
        language: SupportedLanguage,
        now: Int64,
        failurePoint: PhraseStoreFailurePoint? = nil
    ) throws -> EntrySnapshot {
        do {
            var updatedEntry: Entry?
            try modelContext.transaction {
                let entry = try fetchEntry(id: entryID)
                guard entry.targetLanguageCode == language.code else {
                    throw PhraseStoreError.entryLanguageMismatch(entryID)
                }
                guard entry.isMastered else {
                    throw PhraseStoreError.entryNotMastered(entryID)
                }
                let oldLevel = entry.level
                let scheduledDueAt = entry.nextReviewAt
                let retrainInterval: Int64 = 24 * 60 * 60 * 1000
                entry.isMastered = false
                entry.currentInterval = retrainInterval
                entry.nextReviewAt = saturatingAdd(now, retrainInterval)
                entry.level = 2
                entry.streak = 0
                entry.lastGrade = ReviewGrade.forgot.rawValue
                entry.lastReviewedAt = now
                entry.totalReviews = incrementing(entry.totalReviews)
                entry.updatedAt = now
                if failurePoint == .afterRetrainUpdate { throw PhraseStoreError.injectedFailure }

                let log = ReviewLog(
                    id: try nextReviewLogID(),
                    entryId: entry.id,
                    grade: ReviewGrade.forgot.rawValue,
                    levelBefore: oldLevel,
                    levelAfter: 2,
                    reviewedAt: now,
                    replayCount: 0,
                    isRevealed: false,
                    entry: entry,
                    scheduledDueAt: scheduledDueAt
                )
                modelContext.insert(log)
                try modelContext.save()
                updatedEntry = entry
            }
            guard let updatedEntry else { throw PhraseStoreError.entryNotFound(entryID) }
            return entrySnapshot(updatedEntry)
        } catch {
            modelContext.rollback()
            throw error
        }
    }

    // MARK: - Private Review Queue Helpers

    private func queueSnapshots(for ids: [Int64]) throws -> [EntrySnapshot] {
        let requested = Set(ids)
        let entries = try modelContext.fetch(FetchDescriptor<Entry>(predicate: #Predicate<Entry> { entry in
            requested.contains(entry.id)
        }))
        let byID = Dictionary(uniqueKeysWithValues: entries.map { ($0.id, entrySnapshot($0)) })
        return ids.compactMap { byID[$0] }
    }

    private func fetchQueueLayer(
        layer: ReviewQueueLayer,
        languageCode: String,
        categoryID: Int64?,
        now: Int64,
        limit: Int
    ) throws -> [ReviewQueueCandidate] {
        let pageLimit = min(max(limit, 1), ReviewQueuePolicy.probeSize)
        var cursor: (nextReviewAt: Int64, id: Int64)?
        var matches: [ReviewQueueCandidate] = []

        // Classification needs review-log facts that cannot be expressed as a
        // scalar SwiftData predicate. Keep each database page bounded, then
        // advance by its sorted key so unrelated rows cannot hide later
        // candidates in the same layer.
        while matches.count < pageLimit {
            let entries = try fetchQueueLayerPage(
                layer: layer,
                languageCode: languageCode,
                categoryID: categoryID,
                now: now,
                cursor: cursor,
                limit: pageLimit
            )
            guard !entries.isEmpty else { break }
            let pageMatches = try queueCandidates(entries).filter {
                ReviewQueuePolicy.classify($0, now: now) == layer
            }
            matches.append(contentsOf: pageMatches)
            guard let last = entries.last else { break }
            let nextCursor = (nextReviewAt: last.nextReviewAt, id: last.id)
            if cursor?.nextReviewAt == nextCursor.nextReviewAt, cursor?.id == nextCursor.id {
                break
            }
            cursor = nextCursor
            if entries.count < pageLimit { break }
        }
        return Array(matches.prefix(pageLimit))
    }

    private func fetchQueueLayerPage(
        layer: ReviewQueueLayer,
        languageCode: String,
        categoryID: Int64?,
        now: Int64,
        cursor: (nextReviewAt: Int64, id: Int64)?,
        limit: Int
    ) throws -> [Entry] {
        let categoryEnabled = categoryID != nil
        let categoryValue = categoryID ?? 0
        let cursorAt = cursor?.nextReviewAt ?? 0
        let cursorID = cursor?.id ?? 0
        let fuzzyGrade = ReviewGrade.fuzzy.rawValue
        let isRecovery = layer == .recovery
        var descriptor: FetchDescriptor<Entry>

        if layer == .activeFuzzy {
            if cursor != nil {
                descriptor = FetchDescriptor<Entry>(predicate: #Predicate<Entry> { entry in
                    entry.targetLanguageCode == languageCode
                        && (!categoryEnabled || entry.categoryId == categoryValue)
                        && !entry.isMastered
                        && entry.nextReviewAt <= now
                        && entry.lastGrade == fuzzyGrade
                        && (entry.nextReviewAt > cursorAt || (entry.nextReviewAt == cursorAt && entry.id > cursorID))
                }, sortBy: [SortDescriptor(\.nextReviewAt), SortDescriptor(\.id)])
            } else {
                descriptor = FetchDescriptor<Entry>(predicate: #Predicate<Entry> { entry in
                    entry.targetLanguageCode == languageCode
                        && (!categoryEnabled || entry.categoryId == categoryValue)
                        && !entry.isMastered
                        && entry.nextReviewAt <= now
                        && entry.lastGrade == fuzzyGrade
                        && entry.lastReviewedAt > 0
                        && entry.currentInterval > 0
                }, sortBy: [SortDescriptor(\.nextReviewAt), SortDescriptor(\.id)])
            }
        } else if isRecovery {
            if cursor != nil {
                descriptor = FetchDescriptor<Entry>(predicate: #Predicate<Entry> { entry in
                    entry.targetLanguageCode == languageCode
                        && (!categoryEnabled || entry.categoryId == categoryValue)
                        && !entry.isMastered
                        && entry.nextReviewAt <= now
                        && (entry.nextReviewAt < cursorAt || (entry.nextReviewAt == cursorAt && entry.id > cursorID))
                }, sortBy: [SortDescriptor(\.nextReviewAt, order: .reverse), SortDescriptor(\.id)])
            } else {
                descriptor = FetchDescriptor<Entry>(predicate: #Predicate<Entry> { entry in
                    entry.targetLanguageCode == languageCode
                        && (!categoryEnabled || entry.categoryId == categoryValue)
                        && !entry.isMastered
                        && entry.nextReviewAt <= now
                }, sortBy: [SortDescriptor(\.nextReviewAt, order: .reverse), SortDescriptor(\.id)])
            }
        } else {
            if cursor != nil {
                descriptor = FetchDescriptor<Entry>(predicate: #Predicate<Entry> { entry in
                    entry.targetLanguageCode == languageCode
                        && (!categoryEnabled || entry.categoryId == categoryValue)
                        && !entry.isMastered
                        && entry.nextReviewAt <= now
                        && (entry.nextReviewAt > cursorAt || (entry.nextReviewAt == cursorAt && entry.id > cursorID))
                }, sortBy: [SortDescriptor(\.nextReviewAt), SortDescriptor(\.id)])
            } else {
                descriptor = FetchDescriptor<Entry>(predicate: #Predicate<Entry> { entry in
                    entry.targetLanguageCode == languageCode
                        && (!categoryEnabled || entry.categoryId == categoryValue)
                        && !entry.isMastered
                        && entry.nextReviewAt <= now
                }, sortBy: [SortDescriptor(\.nextReviewAt), SortDescriptor(\.id)])
            }
        }
        descriptor.fetchLimit = limit
        return try modelContext.fetch(descriptor)
    }

    private func queueCandidates(_ entries: [Entry]) throws -> [ReviewQueueCandidate] {
        guard !entries.isEmpty else { return [] }
        let entryIDs = Set(entries.map(\.id))
        let logs = try modelContext.fetch(FetchDescriptor<ReviewLog>(predicate: #Predicate<ReviewLog> { log in
            entryIDs.contains(log.entryId)
        }))
        let logsByEntry = Dictionary(grouping: logs, by: \.entryId)
        return entries.map { entry in
            let entryLogs = logsByEntry[entry.id] ?? []
            let formalLogs = entryLogs.filter { $0.scheduledDueAt != nil }
            return ReviewQueueCandidate(
                id: entry.id,
                languageCode: entry.targetLanguageCode,
                categoryID: entry.categoryId,
                nextReviewAt: entry.nextReviewAt,
                isMastered: entry.isMastered,
                totalReviews: entry.totalReviews,
                currentInterval: entry.currentInterval,
                lastGrade: entry.lastGrade.flatMap(ReviewGrade.init(rawValue:)),
                lastReviewedAt: entry.lastReviewedAt,
                maxLevelReached: entry.maxLevelReached,
                correctReviews: entry.correctReviews,
                easinessFactor: entry.easinessFactor,
                level: entry.level,
                directCapturedAt: entry.directCapturedAt,
                formalReviewCount: formalLogs.count
            )
        }
    }

    private func fetchQueueSweep(
        languageCode: String,
        categoryID: Int64?,
        now: Int64,
        windowEnd: Int64,
        excluding selectedIDs: Set<Int64>,
        limit: Int
    ) throws -> [Entry] {
        let coolingInterval = ReviewQueuePolicy.coolingInterval
        let nonCoolingLevel = 4
        let fetchLimit = limit + selectedIDs.count
        let entries: [Entry]
        if let categoryID {
            var shortIntervalDescriptor = FetchDescriptor<Entry>(predicate: #Predicate<Entry> { entry in
                entry.targetLanguageCode == languageCode
                    && entry.categoryId == categoryID
                    && !entry.isMastered
                    && entry.nextReviewAt > now
                    && entry.nextReviewAt <= windowEnd
                    && entry.currentInterval >= 12 * 60 * 60 * 1000
                    && entry.currentInterval < coolingInterval
            }, sortBy: [SortDescriptor(\.nextReviewAt), SortDescriptor(\.id)])
            var establishedDescriptor = FetchDescriptor<Entry>(predicate: #Predicate<Entry> { entry in
                entry.targetLanguageCode == languageCode
                    && entry.categoryId == categoryID
                    && !entry.isMastered
                    && entry.nextReviewAt > now
                    && entry.nextReviewAt <= windowEnd
                    && entry.currentInterval >= 12 * 60 * 60 * 1000
                    && entry.level >= nonCoolingLevel
            }, sortBy: [SortDescriptor(\.nextReviewAt), SortDescriptor(\.id)])
            shortIntervalDescriptor.fetchLimit = fetchLimit
            establishedDescriptor.fetchLimit = fetchLimit
            entries = try modelContext.fetch(shortIntervalDescriptor) + modelContext.fetch(establishedDescriptor)
        } else {
            var shortIntervalDescriptor = FetchDescriptor<Entry>(predicate: #Predicate<Entry> { entry in
                entry.targetLanguageCode == languageCode
                    && !entry.isMastered
                    && entry.nextReviewAt > now
                    && entry.nextReviewAt <= windowEnd
                    && entry.currentInterval >= 12 * 60 * 60 * 1000
                    && entry.currentInterval < coolingInterval
            }, sortBy: [SortDescriptor(\.nextReviewAt), SortDescriptor(\.id)])
            var establishedDescriptor = FetchDescriptor<Entry>(predicate: #Predicate<Entry> { entry in
                entry.targetLanguageCode == languageCode
                    && !entry.isMastered
                    && entry.nextReviewAt > now
                    && entry.nextReviewAt <= windowEnd
                    && entry.currentInterval >= 12 * 60 * 60 * 1000
                    && entry.level >= nonCoolingLevel
            }, sortBy: [SortDescriptor(\.nextReviewAt), SortDescriptor(\.id)])
            shortIntervalDescriptor.fetchLimit = fetchLimit
            establishedDescriptor.fetchLimit = fetchLimit
            entries = try modelContext.fetch(shortIntervalDescriptor) + modelContext.fetch(establishedDescriptor)
        }
        let uniqueEntries = Dictionary(grouping: entries, by: \.id).compactMap { $0.value.first }
        return uniqueEntries
            .filter { !selectedIDs.contains($0.id) }
            .sorted {
                if $0.nextReviewAt != $1.nextReviewAt { return $0.nextReviewAt < $1.nextReviewAt }
                return $0.id < $1.id
            }
            .prefix(limit)
            .map { $0 }
    }

    private func formalGoodRunCompletes(entryID: Int64, currentLogID: Int64) throws -> Bool {
        let logs = try modelContext.fetch(FetchDescriptor<ReviewLog>(predicate: #Predicate<ReviewLog> { log in
            log.entryId == entryID
        })).sorted {
            if $0.reviewedAt != $1.reviewedAt { return $0.reviewedAt < $1.reviewedAt }
            return $0.id < $1.id
        }
        guard let currentIndex = logs.firstIndex(where: { $0.id == currentLogID }) else { return false }
        guard logs[currentIndex].grade == ReviewGrade.good.rawValue else { return false }
        var accumulator = ReviewEngine.CompletionAccumulator()
        for log in logs.prefix(currentIndex + 1) {
            accumulator.add(ReviewEngine.CompletionLog(
                id: log.id, grade: log.grade, reviewedAt: log.reviewedAt,
                scheduledDueAt: log.scheduledDueAt
            ))
        }
        return accumulator.summary().completionAtEnd != nil
    }
}
