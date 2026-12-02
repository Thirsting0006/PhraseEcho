import Foundation

/// The small value rows captured by PhraseStore before any statistics work is
/// performed.  SwiftData models never leave the store actor.
struct StatisticsEntryRaw: Sendable {
    let id: Int64
    let isMastered: Bool
    let nextReviewAt: Int64
    let directCapturedAt: Int64?
}

struct StatisticsLogRaw: Sendable {
    let id: Int64
    let entryID: Int64
    let grade: Int
    let reviewedAt: Int64
    let scheduledDueAt: Int64?
}

struct StatisticsRadioRaw: Sendable {
    let entryID: Int64
    let lastHeardAt: Int64
}

public struct StatisticsSnapshot: Equatable, Sendable {
    public let scope: StatisticsScope
    public let categoryCounts: [StatisticsCategoryCount]
    public let library: LibraryStatistics
    public let today: TodayStatistics
    public let training30Days: Training30DaysStatistics
    public let addedCompleted: AddedCompletedStatistics
    public let recentPhrases: RecentPhraseStatistics
    public let continuousTraining: ContinuousTrainingStatistics

    init(
        scope: StatisticsScope,
        categoryCounts: [StatisticsCategoryCount],
        library: LibraryStatistics,
        today: TodayStatistics,
        training30Days: Training30DaysStatistics,
        addedCompleted: AddedCompletedStatistics,
        recentPhrases: RecentPhraseStatistics,
        continuousTraining: ContinuousTrainingStatistics
    ) {
        self.scope = scope
        self.categoryCounts = categoryCounts
        self.library = library
        self.today = today
        self.training30Days = training30Days
        self.addedCompleted = addedCompleted
        self.recentPhrases = recentPhrases
        self.continuousTraining = continuousTraining
    }
}

public struct LibraryStatistics: Equatable, Sendable {
    public let total: Int
    public let training: Int
    public let completed: Int
}

public struct TodayStatistics: Equatable, Sendable {
    public let completedOpportunities: Int
    public let currentlyTrainable: Int
    public let forgot: Int
    public let fuzzy: Int
    public let good: Int
    public let radioCount: Int

    public var totalOpportunities: Int { completedOpportunities + currentlyTrainable }
}

public struct DailyTrainingPoint: Equatable, Sendable, Identifiable {
    public let epochDay: Int64
    public let count: Int
    public var id: Int64 { epochDay }
}

public struct Training30DaysStatistics: Equatable, Sendable {
    public let distinctEntries: Int
    public let daily: [DailyTrainingPoint]
    public let distinctEntriesLast7Days: Int
    public let trainingDaysLast7Days: Int
    public let radioDistinctLast7Days: Int
    public let trainingDaysLast30Days: Int
    public let radioDistinctLast30Days: Int
    public let addedLast7Days: Int
    public let addedLast30Days: Int
    public let completedLast7Days: Int
    public let completedLast30Days: Int
    public let nearlyCompleteLast7Days: Int
    public let nearlyCompleteLast30Days: Int
}

public struct AddedCompletedPoint: Equatable, Sendable, Identifiable {
    public let epochDay: Int64
    public let added: Int
    public let completed: Int
    public let isAvailable: Bool
    public var id: Int64 { epochDay }
}

public struct AddedCompletedStatistics: Equatable, Sendable {
    public let daily: [AddedCompletedPoint]
    public let firstCompleteWindowEpochDay: Int64?
}

public struct RecentPhraseStatistics: Equatable, Sendable {
    public let total: Int
    public let unstarted: Int
    public let training: Int
    public let nearlyComplete: Int
    public let completed: Int
    public let overdueUnstarted: Int
}

public struct ContinuousTrainingStatistics: Equatable, Sendable {
    public let oneToThreeEntries: Int
    public let fourToSixEntries: Int
    public let sevenToNineEntries: Int
    public let tenOrMoreEntries: Int
    public let tenOrMoreRecentLogs: Int
    public let recentFormalLogCount: Int

    public var tenOrMoreShare: Double? {
        guard recentFormalLogCount > 0 else { return nil }
        return Double(tenOrMoreRecentLogs) / Double(recentFormalLogCount)
    }
}

/// Pure, single-now statistics calculation.  Its ordering and boundary rules
/// intentionally mirror Android's StatisticsRepository.
enum StatisticsCalculator {
    private static let dayMilliseconds: Int64 = 24 * 60 * 60 * 1_000

    static func snapshot(
        entries: [StatisticsEntryRaw],
        logs: [StatisticsLogRaw],
        formalEvidenceStart: Int64?,
        radioRows: [StatisticsRadioRaw],
        currentlyTrainable: Int,
        scope: StatisticsScope,
        categoryCounts: [StatisticsCategoryCount],
        now: Date,
        calendar inputCalendar: Calendar
    ) -> StatisticsSnapshot {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = inputCalendar.timeZone
        calendar.locale = inputCalendar.locale
        let today = calendar.startOfDay(for: now)
        let todayStart = milliseconds(today)
        let sevenStart = milliseconds(calendar.date(byAdding: .day, value: -6, to: today) ?? today)
        let thirtyStart = milliseconds(calendar.date(byAdding: .day, value: -29, to: today) ?? today)
        let flowStart = milliseconds(calendar.date(byAdding: .day, value: -61, to: today) ?? today)
        let nowMs = milliseconds(now)
        let todayEpochDay = epochDay(today, calendar: calendar)

#if DEBUG
        // PhraseStore owns this ordering and excludes future rows before the
        // raw Sendable handoff. Keep the assertion debug-only: the production
        // path must remain a single cursor scan for large libraries.
        assert(entries.enumerated().dropFirst().allSatisfy { index, value in
            entries[index - 1].id < value.id
        })
        assert(logs.enumerated().dropFirst().allSatisfy { index, value in
            let previous = logs[index - 1]
            return previous.reviewedAt <= nowMs
                && (previous.entryID < value.entryID
                    || (previous.entryID == value.entryID
                        && (previous.reviewedAt < value.reviewedAt
                            || (previous.reviewedAt == value.reviewedAt && previous.id < value.id))))
        })
        assert(logs.allSatisfy { $0.reviewedAt <= nowMs })
#endif
        var logIndex = 0
        var total = 0
        var completed = 0
        var completedOpportunities = 0
        var forgot = 0
        var fuzzy = 0
        var good = 0
        var recentFormalLogCount = 0
        var oneToThree = 0
        var fourToSix = 0
        var sevenToNine = 0
        var tenOrMore = 0
        var tenOrMoreRecentLogs = 0
        var activityEntries7 = Set<Int64>()
        var activityEntries30 = Set<Int64>()
        var activityDays7 = Set<Int64>()
        var activityDays30 = Set<Int64>()
        var dailyActivity = [Int64: Int]()
        var additionsByDay = [Int64: Int]()
        var completionsByDay = [Int64: Int]()
        var recentTotal = 0
        var recentUnstarted = 0
        var recentTraining = 0
        var recentNearlyComplete = 0
        var recentCompleted = 0
        var overdueUnstarted = 0
        var addedLast7 = 0
        var addedLast30 = 0
        var nearly7 = 0
        var nearly30 = 0

        for entry in entries {
            total += 1
            if entry.isMastered { completed += 1 }
            var formalCount = 0
            var recentFormalCount = 0
            var hasActivity7 = false
            var hasActivity30 = false
            var lastActivityDay: Int64?
            var accumulator = ReviewEngine.CompletionAccumulator()
            // Dates completions made under both the v5.0 24h rule and the v5.1 rule.
            var completionEvidence = ReviewEngine.CompletionAccumulator(
                minimumSpan: ReviewEngine.completionEvidenceMinimumSpan
            )
            while logIndex < logs.count {
                let log = logs[logIndex]
                if log.entryID < entry.id {
                    // Keep the cursor monotone even for a direct caller that
                    // supplied a log whose Entry is outside this scope.
                    logIndex += 1
                    continue
                }
                guard log.entryID == entry.id else { break }
                logIndex += 1

                if log.scheduledDueAt != nil {
                    formalCount += 1
                    accumulator.add(grade: log.grade, reviewedAt: log.reviewedAt, scheduledDueAt: log.scheduledDueAt)
                    completionEvidence.add(grade: log.grade, reviewedAt: log.reviewedAt, scheduledDueAt: log.scheduledDueAt)
                    if log.reviewedAt >= todayStart, log.reviewedAt <= nowMs {
                        completedOpportunities += 1
                        switch log.grade {
                        case ReviewGrade.forgot.rawValue: forgot += 1
                        case ReviewGrade.fuzzy.rawValue: fuzzy += 1
                        case ReviewGrade.good.rawValue: good += 1
                        default: break
                        }
                    }
                    if log.reviewedAt >= thirtyStart, log.reviewedAt <= nowMs {
                        recentFormalLogCount += 1
                        recentFormalCount += 1
                    }
                }

                guard isActivity(log, firstFormalAt: formalEvidenceStart) else { continue }
                if log.reviewedAt >= thirtyStart, log.reviewedAt <= nowMs {
                    let day = epochDay(log.reviewedAt, calendar: calendar)
                    hasActivity30 = true
                    activityEntries30.insert(entry.id)
                    activityDays30.insert(day)
                    // Logs are ordered per entry.  This counts each entry at
                    // most once per day, while preserving 30-day zeroes.
                    if lastActivityDay != day {
                        dailyActivity[day, default: 0] += 1
                    }
                    lastActivityDay = day
                    if log.reviewedAt >= sevenStart {
                        hasActivity7 = true
                        activityEntries7.insert(entry.id)
                        activityDays7.insert(day)
                    }
                }
            }

            let summary = accumulator.summary()
            let nearly = ReviewEngine.isTrainingNearlyComplete(
                alreadyMastered: entry.isMastered,
                summary: summary,
                nowMs: nowMs
            )
            if !entry.isMastered {
                switch formalCount {
                case 1...3: oneToThree += 1
                case 4...6: fourToSix += 1
                case 7...9: sevenToNine += 1
                case 10...:
                    tenOrMore += 1
                    tenOrMoreRecentLogs += recentFormalCount
                default: break
                }
            }

            if let captured = entry.directCapturedAt, captured >= flowStart, captured <= nowMs {
                let day = epochDay(captured, calendar: calendar)
                additionsByDay[day, default: 0] += 1
                if captured >= sevenStart {
                    addedLast7 += 1
                }
                if captured >= thirtyStart {
                    addedLast30 += 1
                    recentTotal += 1
                    if entry.isMastered {
                        recentCompleted += 1
                    } else if nearly {
                        recentNearlyComplete += 1
                    } else if formalCount == 0 {
                        recentUnstarted += 1
                    } else {
                        recentTraining += 1
                    }
                    if !entry.isMastered, captured <= nowMs - dayMilliseconds, formalCount == 0 {
                        overdueUnstarted += 1
                    }
                }
            }

            if nearly {
                if hasActivity7 { nearly7 += 1 }
                if hasActivity30 { nearly30 += 1 }
            }
            if entry.isMastered, let proof = completionEvidence.summary().completionAtEnd {
                completionsByDay[epochDay(proof, calendar: calendar), default: 0] += 1
            }
        }

        let firstCompleteWindow = formalEvidenceStart.map { epochDay($0, calendar: calendar) + 6 }
        let daily = stride(from: 29, through: 0, by: -1).map { offset in
            let day = todayEpochDay - Int64(offset)
            return DailyTrainingPoint(epochDay: day, count: dailyActivity[day] ?? 0)
        }
        let addedCompleted = stride(from: 55, through: 0, by: -1).map { offset in
            let day = todayEpochDay - Int64(offset)
            return AddedCompletedPoint(
                epochDay: day,
                added: rolling7(additionsByDay, endDay: day),
                completed: rolling7(completionsByDay, endDay: day),
                isAvailable: firstCompleteWindow.map { day >= $0 } ?? false
            )
        }
        var radioToday = 0
        var radio7 = 0
        var radio30 = 0
        for row in radioRows where row.lastHeardAt >= thirtyStart && row.lastHeardAt <= nowMs {
            radio30 += 1
            if row.lastHeardAt >= sevenStart { radio7 += 1 }
            if row.lastHeardAt >= todayStart { radioToday += 1 }
        }

        return StatisticsSnapshot(
            scope: scope,
            categoryCounts: categoryCounts,
            library: LibraryStatistics(total: total, training: total - completed, completed: completed),
            today: TodayStatistics(
                completedOpportunities: completedOpportunities,
                currentlyTrainable: currentlyTrainable,
                forgot: forgot,
                fuzzy: fuzzy,
                good: good,
                radioCount: radioToday
            ),
            training30Days: Training30DaysStatistics(
                distinctEntries: activityEntries30.count,
                daily: daily,
                distinctEntriesLast7Days: activityEntries7.count,
                trainingDaysLast7Days: activityDays7.count,
                radioDistinctLast7Days: radio7,
                trainingDaysLast30Days: activityDays30.count,
                radioDistinctLast30Days: radio30,
                addedLast7Days: addedLast7,
                addedLast30Days: addedLast30,
                completedLast7Days: sum(completionsByDay, from: todayEpochDay - 6, to: todayEpochDay),
                completedLast30Days: sum(completionsByDay, from: todayEpochDay - 29, to: todayEpochDay),
                nearlyCompleteLast7Days: nearly7,
                nearlyCompleteLast30Days: nearly30
            ),
            addedCompleted: AddedCompletedStatistics(daily: addedCompleted, firstCompleteWindowEpochDay: firstCompleteWindow),
            recentPhrases: RecentPhraseStatistics(
                total: recentTotal,
                unstarted: recentUnstarted,
                training: recentTraining,
                nearlyComplete: recentNearlyComplete,
                completed: recentCompleted,
                overdueUnstarted: overdueUnstarted
            ),
            continuousTraining: ContinuousTrainingStatistics(
                oneToThreeEntries: oneToThree,
                fourToSixEntries: fourToSix,
                sevenToNineEntries: sevenToNine,
                tenOrMoreEntries: tenOrMore,
                tenOrMoreRecentLogs: tenOrMoreRecentLogs,
                recentFormalLogCount: recentFormalLogCount
            )
        )
    }

    private static func isActivity(_ log: StatisticsLogRaw, firstFormalAt: Int64?) -> Bool {
        log.scheduledDueAt != nil || firstFormalAt == nil || log.reviewedAt < firstFormalAt!
    }

    private static func milliseconds(_ date: Date) -> Int64 {
        Int64((date.timeIntervalSince1970 * 1_000).rounded())
    }

    private static func epochDay(_ date: Date, calendar: Calendar) -> Int64 {
        calendar.dateComponents([.day], from: Date(timeIntervalSince1970: 0), to: calendar.startOfDay(for: date)).day.map(Int64.init) ?? 0
    }

    private static func epochDay(_ timestamp: Int64, calendar: Calendar) -> Int64 {
        epochDay(Date(timeIntervalSince1970: TimeInterval(timestamp) / 1_000), calendar: calendar)
    }

    private static func rolling7(_ values: [Int64: Int], endDay: Int64) -> Int {
        (0...6).reduce(0) { $0 + (values[endDay - Int64($1)] ?? 0) }
    }

    private static func sum(_ values: [Int64: Int], from: Int64, to: Int64) -> Int {
        values.filter { $0.key >= from && $0.key <= to }.reduce(0) { $0 + $1.value }
    }
}
