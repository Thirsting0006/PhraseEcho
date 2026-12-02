/// The three persisted review grades used by EchoFlow v5.
public enum ReviewGrade: Int, Codable, Sendable {
    case forgot = 1
    case fuzzy = 2
    case good = 3

}

public struct ReviewContext: Equatable, Sendable {
    public let currentInterval: Int64
    public let currentEf: Double
    public let maxLevelReached: Int
    public let grade: ReviewGrade
    public let currentStreak: Int
    public let lastGrade: ReviewGrade?
    public let totalReviews: Int
    public let entryLevel: Int

    public init(
        currentInterval: Int64,
        currentEf: Double,
        maxLevelReached: Int,
        grade: ReviewGrade,
        currentStreak: Int,
        lastGrade: ReviewGrade? = nil,
        totalReviews: Int = 0,
        entryLevel: Int = 0
    ) {
        self.currentInterval = currentInterval
        self.currentEf = currentEf
        self.maxLevelReached = maxLevelReached
        self.grade = grade
        self.currentStreak = currentStreak
        self.lastGrade = lastGrade
        self.totalReviews = totalReviews
        self.entryLevel = entryLevel
    }
}

public struct ReviewResult: Equatable, Sendable {
    public let nextInterval: Int64
    public let nextEf: Double
    public let newLevel: Int
    public let newStreak: Int
    public let newMaxLevelReached: Int

    public init(nextInterval: Int64, nextEf: Double, newLevel: Int, newStreak: Int, newMaxLevelReached: Int) {
        self.nextInterval = nextInterval
        self.nextEf = nextEf
        self.newLevel = newLevel
        self.newStreak = newStreak
        self.newMaxLevelReached = newMaxLevelReached
    }
}

/// Pure EchoFlow scoring logic. All intervals are signed 64-bit milliseconds.
public enum ReviewEngine {
    /// Minimal formal-log shape shared by online completion and statistics.
    public struct CompletionLog: Equatable, Sendable {
        public let id: Int64
        public let grade: Int
        public let reviewedAt: Int64
        public let scheduledDueAt: Int64?

        public init(id: Int64, grade: Int, reviewedAt: Int64, scheduledDueAt: Int64?) {
            self.id = id
            self.grade = grade
            self.reviewedAt = reviewedAt
            self.scheduledDueAt = scheduledDueAt
        }
    }

    public struct CompletionSummary: Equatable, Sendable {
        public let firstVerifiableCompletionAt: Int64?
        public let trailingGoodCount: Int
        public let trailingGoodRunStartAt: Int64?
        public let completionAtEnd: Int64?
    }

    /// v5.1 online completion span: full Good run first-to-current >= 7 days.
    public static let completionMinimumSpan: Int64 = 7 * 24 * 60 * 60 * 1_000
    /// Minimum completion evidence used by v5.0 (24h); statistics use it only
    /// to date completions of currently mastered entries under either rule.
    public static let completionEvidenceMinimumSpan: Int64 = 24 * 60 * 60 * 1_000

    /// Incremental completion state machine. Unknown/null logs are
    /// transparent; Fuzzy and Forgot interrupt the trailing Good run.
    public struct CompletionAccumulator: Sendable {
        private let minimumSpan: Int64
        private var firstProofAt: Int64?
        private var goodRunCount = 0
        private var goodRunStartAt: Int64?
        private var completionAtEnd: Int64?

        public init(minimumSpan: Int64 = ReviewEngine.completionMinimumSpan) {
            self.minimumSpan = minimumSpan
        }

        public mutating func add(_ log: CompletionLog) {
            add(grade: log.grade, reviewedAt: log.reviewedAt, scheduledDueAt: log.scheduledDueAt)
        }

        public mutating func add(grade: Int, reviewedAt: Int64, scheduledDueAt: Int64?) {
            guard scheduledDueAt != nil else { return }
            guard grade == ReviewGrade.good.rawValue else {
                goodRunCount = 0
                goodRunStartAt = nil
                completionAtEnd = nil
                return
            }
            if goodRunCount == 0 { goodRunStartAt = reviewedAt }
            goodRunCount += 1
            completionAtEnd = nil
            if goodRunCount >= 3, let start = goodRunStartAt,
               reviewedAt >= ReviewEngine.saturatingAdd(start, minimumSpan) {
                firstProofAt = firstProofAt ?? reviewedAt
                completionAtEnd = reviewedAt
            }
        }

        public func summary() -> CompletionSummary {
            CompletionSummary(
                firstVerifiableCompletionAt: firstProofAt,
                trailingGoodCount: goodRunCount,
                trailingGoodRunStartAt: goodRunStartAt,
                completionAtEnd: completionAtEnd
            )
        }
    }

    public static func completionSummary(_ logs: [CompletionLog]) -> CompletionSummary {
        var accumulator = CompletionAccumulator()
        for log in logs.sorted(by: completionLogOrder) { accumulator.add(log) }
        return accumulator.summary()
    }

    private static func completionLogOrder(_ lhs: CompletionLog, _ rhs: CompletionLog) -> Bool {
        if lhs.reviewedAt != rhs.reviewedAt { return lhs.reviewedAt < rhs.reviewedAt }
        return lhs.id < rhs.id
    }

    public static func isTrainingNearlyComplete(
        alreadyMastered: Bool,
        summary: CompletionSummary,
        nowMs: Int64
    ) -> Bool {
        guard !alreadyMastered, summary.completionAtEnd == nil,
              summary.trailingGoodCount >= 2,
              let start = summary.trailingGoodRunStartAt else { return false }
        return nowMs >= saturatingAdd(start, completionMinimumSpan)
    }

    private static let hour: Int64 = 60 * 60 * 1000
    private static let day: Int64 = 24 * hour
    private static let relearningThreshold: Int64 = 12 * hour
    private static let coolingInterval: Int64 = 30 * day
    /// v5.1: short relearning base after a legacy Cooling entry returns.
    private static let coolingReturnInterval: Int64 = 24 * hour
    /// v5.2/v5.4 interval parameters.
    private static let firstReviewInterval: Int64 = 4 * hour
    private static let goodMultiplier = 3.0
    private static let failureMinimumInterval: Int64 = 24 * hour
    private static let failureMaximumInterval: Int64 = 3 * day

    /// EchoFlow v5.4: EF is returned unchanged and no new Cooling is produced.
    public static func calculate(context: ReviewContext) -> ReviewResult {
        // Prefer the persisted level to recognise legacy Cooling entries.
        let entryLevel = context.entryLevel > 0 ? context.entryLevel : mapIntervalToLevel(context.currentInterval)
        let nextInterval = calculateInterval(
            currentInterval: context.currentInterval,
            level: entryLevel,
            grade: context.grade,
            lastGrade: context.lastGrade
        )
        let newStreak = context.grade == .good ? context.currentStreak + 1 : 0
        let newLevel = mapIntervalToLevel(nextInterval)
        let newMaxLevelReached = context.grade == .good
            ? max(context.maxLevelReached, newLevel)
            : context.maxLevelReached
        return ReviewResult(
            nextInterval: nextInterval,
            nextEf: context.currentEf,
            newLevel: newLevel,
            newStreak: newStreak,
            newMaxLevelReached: newMaxLevelReached
        )
    }

    public static func mapIntervalToLevel(_ interval: Int64) -> Int {
        switch interval {
        case ..<relearningThreshold: return 1
        case ..<(3 * day): return 2
        case ..<(7 * day): return 3
        case ..<(21 * day): return 4
        default: return 5
        }
    }

    /// Order: first review -> legacy Cooling return -> Forgot/Fuzzy -> Good.
    private static func calculateInterval(
        currentInterval: Int64,
        level: Int,
        grade: ReviewGrade,
        lastGrade: ReviewGrade?
    ) -> Int64 {
        if currentInterval == 0 { return firstReviewInterval }

        if isCoolingReturn(currentInterval, level) {
            return grade == .good ? scaled(coolingReturnInterval, by: goodMultiplier) : coolingReturnInterval
        }

        switch grade {
        case .good:
            return scaled(currentInterval, by: goodMultiplier)
        case .forgot:
            return lastGrade == .forgot ? failureMaximumInterval : failureMinimumInterval
        case .fuzzy:
            return min(max(currentInterval, failureMinimumInterval), failureMaximumInterval)
        }
    }

    /// v5.1: a legacy CoolingEntry (`currentInterval >= 30d AND level <= 3`) returning for review.
    /// v5.4 no longer creates Cooling entries.
    private static func isCoolingReturn(_ currentInterval: Int64, _ level: Int) -> Bool {
        currentInterval >= coolingInterval && level <= 3
    }

    private static func scaled(_ value: Int64, by multiplier: Double) -> Int64 {
        guard multiplier.isFinite else { return 0 }
        let product = Double(value) * multiplier
        if product >= Double(Int64.max) { return Int64.max }
        if product <= Double(Int64.min) { return Int64.min }
        return Int64(product.rounded(.towardZero))
    }

    private static func saturatingAdd(_ lhs: Int64, _ rhs: Int64) -> Int64 {
        if rhs > 0 && lhs > Int64.max - rhs { return Int64.max }
        if rhs < 0 && lhs < Int64.min - rhs { return Int64.min }
        return lhs + rhs
    }
}
