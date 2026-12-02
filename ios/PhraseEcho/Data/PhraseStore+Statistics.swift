import Foundation
import SwiftData

extension PhraseStore {
    /// Reads one live statistics scope. Fetches only the raw columns needed
    /// by the pure calculator and never passes SwiftData models across actors.
    public func statistics(
        language: SupportedLanguage,
        categoryID: Int64? = nil,
        now: Date,
        calendar: Calendar
    ) throws -> StatisticsSnapshot {
        let languageCode = language.code
        let categoryEnabled = categoryID != nil
        let categoryValue = categoryID ?? 0
        let nowMilliseconds = milliseconds(now)
        var statisticsCalendar = Calendar(identifier: .gregorian)
        statisticsCalendar.timeZone = calendar.timeZone
        statisticsCalendar.locale = calendar.locale
        let todayStart = statisticsCalendar.startOfDay(for: now)
        let thirtyStart = milliseconds(statisticsCalendar.date(byAdding: .day, value: -29, to: todayStart) ?? todayStart)
        var entryDescriptor = FetchDescriptor<Entry>(predicate: #Predicate<Entry> { entry in
            entry.targetLanguageCode == languageCode
                && (!categoryEnabled || entry.categoryId == categoryValue)
            }, sortBy: [SortDescriptor(\.id, order: .forward)])
        entryDescriptor.propertiesToFetch = [\.id, \.isMastered, \.nextReviewAt, \.directCapturedAt]
        let entries = try modelContext.fetch(entryDescriptor).map {
            StatisticsEntryRaw(id: $0.id, isMastered: $0.isMastered,
                               nextReviewAt: $0.nextReviewAt, directCapturedAt: $0.directCapturedAt)
        }
        var formalDescriptor = FetchDescriptor<ReviewLog>(
            predicate: #Predicate<ReviewLog> {
                $0.scheduledDueAt != nil && $0.reviewedAt <= nowMilliseconds
            },
            sortBy: [SortDescriptor(\.reviewedAt, order: .forward), SortDescriptor(\.id, order: .forward)]
        )
        formalDescriptor.propertiesToFetch = [\.reviewedAt]
        formalDescriptor.fetchLimit = 1
        let formalEvidenceStart = try modelContext.fetch(formalDescriptor).first?.reviewedAt

        let hasFormalEvidence = formalEvidenceStart != nil
        let formalEvidenceValue = formalEvidenceStart ?? 0
        let logsPredicate = #Predicate<ReviewLog> { log in
            log.entry.targetLanguageCode == languageCode
                && (!categoryEnabled || log.entry.categoryId == categoryValue)
                && log.reviewedAt <= nowMilliseconds
                && (
                    log.scheduledDueAt != nil
                        || (log.reviewedAt >= thirtyStart
                            && (!hasFormalEvidence || log.reviewedAt < formalEvidenceValue))
                )
        }
        var logDescriptor = FetchDescriptor<ReviewLog>(
            predicate: logsPredicate,
            sortBy: [SortDescriptor(\.entryId, order: .forward),
                     SortDescriptor(\.reviewedAt, order: .forward),
                     SortDescriptor(\.id, order: .forward)]
        )
        logDescriptor.propertiesToFetch = [\.id, \.entryId, \.grade, \.reviewedAt, \.scheduledDueAt]
        let logs = try modelContext.fetch(logDescriptor).map {
            StatisticsLogRaw(id: $0.id, entryID: $0.entryId, grade: $0.grade,
                             reviewedAt: $0.reviewedAt, scheduledDueAt: $0.scheduledDueAt)
        }

        var exposureDescriptor = FetchDescriptor<RadioExposure>(
            predicate: #Predicate<RadioExposure> { exposure in
                exposure.lastHeardAt >= thirtyStart && exposure.lastHeardAt <= nowMilliseconds
            },
            sortBy: [SortDescriptor(\.entryId, order: .forward)]
        )
        exposureDescriptor.propertiesToFetch = [\.entryId, \.lastHeardAt]
        let scopedEntryIDs = Set(entries.map(\.id))
        let radioRows = try modelContext.fetch(exposureDescriptor)
            .filter { scopedEntryIDs.contains($0.entryId) }
            .map { StatisticsRadioRaw(entryID: $0.entryId, lastHeardAt: $0.lastHeardAt) }

        let categories = try modelContext.fetch(FetchDescriptor<Category>()).sorted {
            if $0.sortOrder != $1.sortOrder { return $0.sortOrder < $1.sortOrder }
            return $0.id < $1.id
        }
        let categoryCounts = try categories.map { category in
            let id = category.id
            let count = try modelContext.fetchCount(FetchDescriptor<Entry>(predicate: #Predicate<Entry> { entry in
                entry.targetLanguageCode == languageCode && entry.categoryId == id
            }))
            return StatisticsCategoryCount(id: id, name: category.name, count: count)
        }

        return StatisticsCalculator.snapshot(
            entries: entries, logs: logs, formalEvidenceStart: formalEvidenceStart,
            radioRows: radioRows, currentlyTrainable: entries.filter { !$0.isMastered && $0.nextReviewAt <= nowMilliseconds }.count,
            scope: StatisticsScope(language: language, categoryID: categoryID),
            categoryCounts: categoryCounts, now: now, calendar: statisticsCalendar
        )
    }

    private func milliseconds(_ date: Date) -> Int64 {
        Int64((date.timeIntervalSince1970 * 1_000).rounded())
    }
}
