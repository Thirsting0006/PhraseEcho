import SwiftData

/// One immutable review event associated with an Entry.
@Model
public final class ReviewLog {
    #Index<ReviewLog>([\.entryId, \.reviewedAt, \.id])

    @Attribute(.unique) public var id: Int64
    public var entryId: Int64
    public var grade: Int
    public var levelBefore: Int
    public var levelAfter: Int
    public var reviewedAt: Int64
    public var replayCount: Int
    public var isRevealed: Bool
    /// Scheduled due time before a formal review; duplicate/legacy exposure is nil.
    public var scheduledDueAt: Int64?

    public var entry: Entry

    public init(
        id: Int64,
        entryId: Int64,
        grade: Int,
        levelBefore: Int,
        levelAfter: Int,
        reviewedAt: Int64,
        replayCount: Int = 0,
        isRevealed: Bool = false,
        entry: Entry,
        scheduledDueAt: Int64? = nil
    ) {
        self.id = id
        self.entryId = entryId
        self.grade = grade
        self.levelBefore = levelBefore
        self.levelAfter = levelAfter
        self.reviewedAt = reviewedAt
        self.replayCount = replayCount
        self.isRevealed = isRevealed
        self.scheduledDueAt = scheduledDueAt
        self.entry = entry
    }
}
