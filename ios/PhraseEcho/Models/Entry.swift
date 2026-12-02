import SwiftData

/// A phrase/word and its complete EchoFlow state.
@Model
public final class Entry {
    #Index<Entry>(
        [\.targetLanguageCode, \.isMastered, \.nextReviewAt, \.id],
        [\.targetLanguageCode, \.categoryId, \.isMastered, \.nextReviewAt, \.id]
    )

    @Attribute(.unique) public var id: Int64
    /// Stable wire value: `WORD` or `SENTENCE`.
    public var type: String
    public var text: String
    public var translation: String
    public var notes: String?
    public var userAudioPath: String?
    public var ttsAudioPath: String?
    public var categoryId: Int64
    public var tags: String
    public var weight: Int
    public var level: Int
    public var streak: Int
    public var isMastered: Bool
    public var nextReviewAt: Int64
    public var lastReviewedAt: Int64
    public var totalReviews: Int
    public var correctReviews: Int
    public var createdAt: Int64
    public var updatedAt: Int64
    public var phonetic: String?
    public var targetLanguageCode: String
    public var easinessFactor: Double
    public var currentInterval: Int64
    public var maxLevelReached: Int
    public var lastGrade: Int?
    /// Direct-capture fact; imported and pre-v5 entries keep nil.
    public var directCapturedAt: Int64?

    @Relationship(deleteRule: .cascade, inverse: \ReviewLog.entry)
    public var reviewLogs: [ReviewLog] = []

    public var category: Category?

    public init(
        id: Int64,
        type: String,
        text: String,
        translation: String,
        notes: String? = nil,
        userAudioPath: String? = nil,
        ttsAudioPath: String? = nil,
        categoryId: Int64 = 1,
        tags: String = "[]",
        weight: Int = 50,
        level: Int = 1,
        streak: Int = 0,
        isMastered: Bool = false,
        nextReviewAt: Int64 = 0,
        lastReviewedAt: Int64 = 0,
        totalReviews: Int = 0,
        correctReviews: Int = 0,
        createdAt: Int64,
        updatedAt: Int64,
        phonetic: String? = nil,
        targetLanguageCode: String = "en-US",
        easinessFactor: Double = 2.5,
        currentInterval: Int64 = 0,
        maxLevelReached: Int = 1,
        lastGrade: Int? = nil,
        category: Category,
        directCapturedAt: Int64? = nil
    ) {
        self.id = id
        self.type = type
        self.text = text
        self.translation = translation
        self.notes = notes
        self.userAudioPath = userAudioPath
        self.ttsAudioPath = ttsAudioPath
        self.categoryId = categoryId
        self.tags = tags
        self.weight = weight
        self.level = level
        self.streak = streak
        self.isMastered = isMastered
        self.nextReviewAt = nextReviewAt
        self.lastReviewedAt = lastReviewedAt
        self.totalReviews = totalReviews
        self.correctReviews = correctReviews
        self.createdAt = createdAt
        self.updatedAt = updatedAt
        self.phonetic = phonetic
        self.targetLanguageCode = targetLanguageCode
        self.easinessFactor = easinessFactor
        self.currentInterval = currentInterval
        self.maxLevelReached = maxLevelReached
        self.lastGrade = lastGrade
        self.directCapturedAt = directCapturedAt
        self.category = category
    }
}
