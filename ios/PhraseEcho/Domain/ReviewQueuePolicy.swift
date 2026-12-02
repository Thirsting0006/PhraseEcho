public struct ReviewQueueCandidate: Equatable, Sendable {
    public let id: Int64
    public let languageCode: String
    public let categoryID: Int64
    public let nextReviewAt: Int64
    public let isMastered: Bool
    public let totalReviews: Int
    public let currentInterval: Int64
    public let lastGrade: ReviewGrade?
    public let lastReviewedAt: Int64
    public let maxLevelReached: Int
    public let correctReviews: Int
    public let easinessFactor: Double
    public let level: Int
    public let directCapturedAt: Int64?
    public let formalReviewCount: Int

    public init(
        id: Int64,
        languageCode: String,
        categoryID: Int64,
        nextReviewAt: Int64,
        isMastered: Bool,
        totalReviews: Int,
        currentInterval: Int64,
        lastGrade: ReviewGrade?,
        lastReviewedAt: Int64,
        maxLevelReached: Int,
        correctReviews: Int,
        easinessFactor: Double,
        level: Int = 1,
        directCapturedAt: Int64? = nil,
        formalReviewCount: Int = 0
    ) {
        self.id = id
        self.languageCode = languageCode
        self.categoryID = categoryID
        self.nextReviewAt = nextReviewAt
        self.isMastered = isMastered
        self.totalReviews = totalReviews
        self.currentInterval = currentInterval
        self.lastGrade = lastGrade
        self.lastReviewedAt = lastReviewedAt
        self.maxLevelReached = maxLevelReached
        self.correctReviews = correctReviews
        self.easinessFactor = easinessFactor
        self.level = level
        self.directCapturedAt = directCapturedAt
        self.formalReviewCount = formalReviewCount
    }
}

public enum ReviewQueueLayer: Int, Sendable {
    case protectedFresh
    case activeFuzzy
    case ordinaryLearning
    case recovery
}

/// EchoFlow's queue constants and deterministic layer classification.
/// Persistence callers may use this classifier after a bounded fetch; it does
/// not own persistence or any derived state.
public enum ReviewQueuePolicy {
    public static let defaultBatchSize = 20
    public static let probeSize = defaultBatchSize + 1
    public static let sweepWindow: Int64 = 8 * 60 * 60 * 1000
    public static let relearningThreshold: Int64 = 12 * 60 * 60 * 1000
    public static let freshWindow: Int64 = 48 * 60 * 60 * 1000
    public static let freshProtectionCount = 3
    public static let shortIntervalUsageGrace: Int64 = 24 * 60 * 60 * 1000
    public static let coolingInterval: Int64 = 30 * 24 * 60 * 60 * 1000

    public static func buildQueue(
        candidates: [ReviewQueueCandidate],
        language: SupportedLanguage,
        categoryID: Int64? = nil,
        now: Int64,
        batchSize: Int = defaultBatchSize,
        habitAware: Bool = true
    ) -> [ReviewQueueCandidate] {
        buildQueue(
            candidates: candidates,
            languageCode: language.code,
            categoryID: categoryID,
            now: now,
            batchSize: batchSize,
            habitAware: habitAware
        )
    }

    public static func buildQueue(
        candidates: [ReviewQueueCandidate],
        languageCode: String,
        categoryID: Int64? = nil,
        now: Int64,
        batchSize: Int = defaultBatchSize,
        habitAware: Bool = true
    ) -> [ReviewQueueCandidate] {
        guard batchSize > 0 else { return [] }
        let filtered = candidates.filter { candidate in
            candidate.languageCode == languageCode
                && (categoryID == nil || candidate.categoryID == categoryID)
                && !candidate.isMastered
        }

        let unique = Dictionary(grouping: filtered, by: \.id).compactMap { _, values in
            values.sorted(by: ascendingOrder).first
        }
        let due = unique.filter { $0.nextReviewAt <= now }
        let grouped = Dictionary(grouping: due) { classify($0, now: now) }
        let core = [
            ReviewQueueLayer.protectedFresh,
            .activeFuzzy,
            .ordinaryLearning,
            .recovery,
        ].flatMap { layer in
            let order: (ReviewQueueCandidate, ReviewQueueCandidate) -> Bool =
                layer == .recovery ? recoveryOrder : ascendingOrder
            return (grouped[layer] ?? []).sorted(by: order)
        }
        var selected = Array(core.prefix(batchSize))
        guard habitAware, selected.count < batchSize else { return selected }

        let end = saturatingAdd(now, sweepWindow)
        let selectedIDs = Set(selected.map(\.id))
        let sweep = unique
            .filter {
                !selectedIDs.contains($0.id)
                    && $0.nextReviewAt > now
                    && $0.nextReviewAt <= end
                    && $0.currentInterval >= relearningThreshold
                    && !isCoolingEntry($0)
            }
            .sorted(by: ascendingOrder)
        selected.append(contentsOf: sweep.prefix(batchSize - selected.count))
        return selected
    }

    public static func classify(_ candidate: ReviewQueueCandidate, now: Int64) -> ReviewQueueLayer {
        if isCoolingDue(candidate, now: now) { return .recovery }
        if isProtectedFresh(candidate, now: now) { return .protectedFresh }
        if isActiveFuzzy(candidate, now: now) { return .activeFuzzy }
        if isOrdinaryLearning(candidate, now: now) { return .ordinaryLearning }
        return .recovery
    }

    public static func isCoolingEntry(_ candidate: ReviewQueueCandidate) -> Bool {
        candidate.currentInterval >= coolingInterval && candidate.level <= 3
    }

    private static func isCoolingDue(_ candidate: ReviewQueueCandidate, now: Int64) -> Bool {
        candidate.nextReviewAt <= now && isCoolingEntry(candidate)
    }

    private static func isFreshIdentity(_ candidate: ReviewQueueCandidate, now: Int64) -> Bool {
        guard let directCapturedAt = candidate.directCapturedAt else { return false }
        return now < saturatingAdd(directCapturedAt, freshWindow)
    }

    private static func isProtectedFresh(_ candidate: ReviewQueueCandidate, now: Int64) -> Bool {
        isFreshIdentity(candidate, now: now)
            && candidate.formalReviewCount < freshProtectionCount
    }

    private static func isActiveFuzzy(_ candidate: ReviewQueueCandidate, now: Int64) -> Bool {
        guard !isCoolingEntry(candidate), candidate.lastGrade == .fuzzy,
              candidate.lastReviewedAt > 0, candidate.currentInterval > 0 else { return false }
        guard !isProtectedFresh(candidate, now: now) else { return false }
        return !isStaleNonGood(candidate, now: now)
    }

    private static func isStaleNonGood(_ candidate: ReviewQueueCandidate, now: Int64) -> Bool {
        guard !isCoolingEntry(candidate), candidate.lastReviewedAt > 0,
              candidate.currentInterval > 0,
              candidate.lastGrade == .forgot || candidate.lastGrade == .fuzzy else { return false }
        let grace = max(candidate.currentInterval, shortIntervalUsageGrace)
        return now > saturatingAdd(candidate.nextReviewAt, grace)
    }

    private static func isUnstartedNonFresh(_ candidate: ReviewQueueCandidate, now: Int64) -> Bool {
        !isFreshIdentity(candidate, now: now)
            && candidate.directCapturedAt == nil
            && candidate.lastReviewedAt == 0
    }

    private static func isOrdinaryLearning(_ candidate: ReviewQueueCandidate, now: Int64) -> Bool {
        guard !isCoolingEntry(candidate), !isProtectedFresh(candidate, now: now) else { return false }
        if isFreshIdentity(candidate, now: now) { return true }
        guard !isStaleNonGood(candidate, now: now), !isUnstartedNonFresh(candidate, now: now) else { return false }
        return candidate.currentInterval < 3 * 24 * 60 * 60 * 1000 || candidate.lastGrade == .forgot
    }

    private static func ascendingOrder(_ lhs: ReviewQueueCandidate, _ rhs: ReviewQueueCandidate) -> Bool {
        if lhs.nextReviewAt != rhs.nextReviewAt { return lhs.nextReviewAt < rhs.nextReviewAt }
        return lhs.id < rhs.id
    }

    private static func recoveryOrder(_ lhs: ReviewQueueCandidate, _ rhs: ReviewQueueCandidate) -> Bool {
        if lhs.nextReviewAt != rhs.nextReviewAt { return lhs.nextReviewAt > rhs.nextReviewAt }
        return lhs.id < rhs.id
    }

    private static func saturatingAdd(_ lhs: Int64, _ rhs: Int64) -> Int64 {
        if rhs > 0 && lhs > Int64.max - rhs { return Int64.max }
        if rhs < 0 && lhs < Int64.min - rhs { return Int64.min }
        return lhs + rhs
    }
}
