import Foundation
import Observation

internal struct ReviewEntryDeletion: Sendable {
    let snapshot: DeletedEntrySnapshot
    let queueIndex: Int
}

public enum ReviewCompletionState: Equatable, Sendable {
    case notStarted
    case initialEmpty
    case inProgress
    case roundCompleteHasMore
    case allComplete
}

public enum ReviewMode: Equatable, Sendable {
    case daily
    case radio

    public static let menuChoices: [ReviewMode] = [.daily, .radio]
}

internal struct ReviewCategoryRequest: Equatable, Sendable {
    let id: Int
    let language: SupportedLanguage
    let categoryID: Int64?
}

@MainActor
@Observable
public final class ReviewState {
    public let store: PhraseStore
    internal let preferences: AppPreferences?
    private let speak: (String, SupportedLanguage) async throws -> Void
    internal let speakAndWait: (String, SupportedLanguage, SpeechPlaybackStartCompletion) async throws -> Void
    internal let stopSpeaking: () -> Void
    internal let radioDelay: (Duration) async -> Void
    internal let now: () -> Int64
    private let batchSize: Int

    public var selectedLanguage: SupportedLanguage?
    public var selectedCategoryID: Int64?
    public private(set) var categories: [CategorySnapshot] = []
    public private(set) var dueCount = 0
    public private(set) var categoryDueCounts: [Int64: Int] = [:]

    public private(set) var lockedLanguage: SupportedLanguage?
    public private(set) var lockedCategoryID: Int64?
    public private(set) var queue: [EntrySnapshot] = []
    public private(set) var currentIndex = 0
    public private(set) var currentEntry: EntrySnapshot?
    public private(set) var isRevealed = false
    public private(set) var replayCount = 0
    public private(set) var hasPlayedSuccessfully = false
    public private(set) var isSubmitting = false
    public private(set) var canAdvance = false
    public private(set) var lastReviewResult: EntrySnapshot?
    public private(set) var completion: ReviewCompletionState = .notStarted
    public var errorMessage: String?
    public var warningMessage: String?
    public internal(set) var statusMessage: String?
    public internal(set) var statusMessageRevision = 0

    public internal(set) var mode: ReviewMode = .daily
    public internal(set) var radioScope: RadioPlayScope = .all
    public internal(set) var radioQueue: [EntrySnapshot] = []
    public internal(set) var radioCurrentEntry: EntrySnapshot?
    public internal(set) var radioTotal = 0
    public internal(set) var radioAllCount = 0
    public internal(set) var radioCategoryCounts: [Int64: Int] = [:]
    public internal(set) var radioIndex = 0
    public internal(set) var radioIsPlaying = false
    public internal(set) var radioError: String?
    public internal(set) var pendingRetrainEntryID: Int64?
    public internal(set) var retrainedEntryIDs: Set<Int64> = []
    internal var retrainUndoDuration: Duration = .seconds(5)

    // Focused tests use the existing transaction failure seam; production
    // callers leave this nil.
    internal var failurePoint: PhraseStoreFailurePoint?
    internal private(set) var sessionGeneration = 0
    private var shouldEndSessionAfterSubmit = false
    public private(set) var isLoadingQueue = false
    public var isChangingQueue: Bool { isLoadingQueue || pendingCategoryRequest != nil }

    private var hasRatedCurrent = false
    private var queueHasMore = false
    private var categoryRequestID = 0
    private var pendingCategoryRequest: ReviewCategoryRequest?
    internal var radioPlaybackTask: Task<Void, Never>?
    internal var radioLoadTask: Task<Void, Never>?
    internal var radioGeneration: UInt = 0
    internal var radioLoadGeneration: UInt = 0
    internal var radioHistory: [EntrySnapshot] = []
    internal var radioHeardEntryIDs: Set<Int64> = []
    internal var radioLanguage: SupportedLanguage?
    internal var radioCategoryID: Int64?
    internal var pendingRetrainLanguage: SupportedLanguage?
    internal var retrainUndoTask: Task<Void, Never>?

    public init(
        store: PhraseStore,
        speak: @escaping (String, SupportedLanguage) async throws -> Void,
        speakAndWait: ((String, SupportedLanguage, SpeechPlaybackStartCompletion) async throws -> Void)? = nil,
        stopSpeaking: @escaping () -> Void = {},
        radioDelay: ((Duration) async -> Void)? = nil,
        preferences: AppPreferences? = nil,
        now: @escaping () -> Int64 = { Int64(Date().timeIntervalSince1970 * 1_000) },
        batchSize: Int = ReviewQueuePolicy.defaultBatchSize
    ) {
        self.store = store
        self.speak = speak
        self.speakAndWait = speakAndWait ?? { text, language, playbackStart in
            try await speak(text, language)
            playbackStart.succeed()
        }
        self.stopSpeaking = stopSpeaking
        self.radioDelay = radioDelay ?? { duration in
            try? await Task.sleep(for: duration)
        }
        self.preferences = preferences
        self.mode = preferences?.reviewRadioModeEnabled == true ? .radio : .daily
        self.radioScope = preferences?.reviewRadioScope ?? .all
        self.now = now
        self.batchSize = min(max(batchSize, 1), ReviewQueuePolicy.defaultBatchSize)
        selectedLanguage = preferences?.learningLanguage
        selectedCategoryID = preferences?.reviewCategoryID
    }

    public func load() async {
        let generation = sessionGeneration
        do {
            try await store.ensureDefaultCategory(now: now())
            let loadedCategories = try await store.categories()
            guard generation == sessionGeneration, !Task.isCancelled else { return }
            categories = loadedCategories
            if lockedLanguage == nil, let preferences {
                selectedLanguage = preferences.learningLanguage
                selectedCategoryID = preferences.reviewCategoryID
            }
            if let category = selectedCategoryID, !categories.contains(where: { $0.id == category }) {
                categoryChanged(nil)
            }
            errorMessage = nil
            if let language = selectedLanguage {
                await refreshDueCounts(for: language)
            }
        } catch {
            guard generation == sessionGeneration, !Task.isCancelled else { return }
            errorMessage = String(localized: "无法加载复习数据：\(error.localizedDescription)")
        }
    }

    public func start() async {
        guard !isSubmitting, !isChangingQueue, !Task.isCancelled, lockedLanguage == nil else { return }
        guard let language = selectedLanguage else {
            errorMessage = AppStrings.text("请选择学习语言")
            return
        }
        sessionGeneration &+= 1
        let generation = sessionGeneration
        lockedLanguage = language
        lockedCategoryID = selectedCategoryID
        await loadQueue()
        guard generation == sessionGeneration, !Task.isCancelled else { return }
        if mode == .radio {
            await loadRadioQueue(language: language, categoryID: selectedCategoryID)
        }
        if completion == .notStarted {
            lockedLanguage = nil
            lockedCategoryID = nil
        }
    }

    public func continueLocked() async {
        guard !isSubmitting, !isChangingQueue, lockedLanguage != nil else { return }
        sessionGeneration &+= 1
        selectedLanguage = lockedLanguage
        selectedCategoryID = lockedCategoryID
        await loadQueue()
    }

    public func languageChanged(_ language: SupportedLanguage?) {
        if lockedLanguage != nil { endSession() }
        selectedLanguage = language
    }

    public func categoryChanged(_ categoryID: Int64?) {
        // A session's queue is immutable with respect to its category. The
        // Review UI explicitly ends/restarts before calling this method.
        guard lockedLanguage == nil else { return }
        selectedCategoryID = categoryID
        preferences?.reviewCategoryID = categoryID
    }

    public func selectCategory(_ categoryID: Int64?) {
        _ = registerCategorySelection(categoryID)
    }

    @discardableResult
    internal func registerCategorySelection(_ categoryID: Int64?) -> ReviewCategoryRequest? {
        guard !isSubmitting, !isLoadingQueue else { return nil }
        if let pendingCategoryRequest, pendingCategoryRequest.categoryID == categoryID {
            return pendingCategoryRequest
        }
        selectedCategoryID = categoryID
        preferences?.reviewCategoryID = categoryID
        categoryRequestID &+= 1
        pendingCategoryRequest = nil

        guard let language = lockedLanguage, lockedCategoryID != categoryID else {
            return nil
        }
        let request = ReviewCategoryRequest(id: categoryRequestID, language: language, categoryID: categoryID)
        pendingCategoryRequest = request
        return request
    }

    /// Loads a previously registered category without clearing the currently
    /// visible session. The locked scope changes only after the result matches
    /// the latest request.
    @discardableResult
    internal func loadCategory(_ request: ReviewCategoryRequest) async -> Bool {
        guard isCurrentCategoryRequest(request) else { return false }
        do {
            let batch = try await store.reviewQueue(
                language: request.language,
                categoryID: request.categoryID,
                now: now(),
                limit: batchSize
            )
            return receiveCategoryResult(batch, for: request)
        } catch {
            guard isCurrentCategoryRequest(request) else { return false }
            categoryRequestID &+= 1
            pendingCategoryRequest = nil
            selectedCategoryID = lockedCategoryID
            preferences?.reviewCategoryID = lockedCategoryID
            errorMessage = String(localized: "无法切换复习分类：\(error.localizedDescription)")
            return false
        }
    }

    @discardableResult
    internal func receiveCategoryResult(_ batch: ReviewQueueBatch, for request: ReviewCategoryRequest) -> Bool {
        guard isCurrentCategoryRequest(request) else { return false }
        pendingCategoryRequest = nil
        sessionGeneration &+= 1
        lockedCategoryID = request.categoryID
        queue = batch.entries
        queueHasMore = batch.hasMore
        currentIndex = 0
        lastReviewResult = nil
        errorMessage = nil
        warningMessage = nil
        statusMessage = nil

        if queue.isEmpty {
            currentEntry = nil
            isRevealed = false
            replayCount = 0
            hasPlayedSuccessfully = false
            canAdvance = false
            hasRatedCurrent = false
            completion = .initialEmpty
        } else {
            completion = .inProgress
            resetCard()
        }
        return true
    }

    private func isCurrentCategoryRequest(_ request: ReviewCategoryRequest) -> Bool {
        request.id == categoryRequestID
            && pendingCategoryRequest == request
            && lockedLanguage == request.language
    }

    /// Refreshes the shared category list without silently changing a live
    /// queue. If its locked category was deleted, the session must end before
    /// the now-invalid scope is loaded again.
    public func reloadAfterCategoryMutation(deletedCategoryID: Int64? = nil) async {
        if let deletedCategoryID, lockedCategoryID == deletedCategoryID {
            endSession()
        }
        await load()
    }

    public func resetFiltersAfterRestore() async {
        if lockedLanguage != nil { endSession() }
        selectedLanguage = preferences?.learningLanguage
        selectedCategoryID = nil
        do {
            categories = try await store.categories()
        } catch {
            categories = []
            errorMessage = String(localized: "恢复成功，但复习筛选刷新失败：\(error.localizedDescription)")
        }
    }

    public func endSession() {
        if let entryID = pendingRetrainEntryID,
           let language = pendingRetrainLanguage {
            retrainUndoTask?.cancel()
            retrainUndoTask = nil
            pendingRetrainEntryID = nil
            pendingRetrainLanguage = nil
            let store = self.store
            let timestamp = now()
            let failurePoint = self.failurePoint
            Task {
                _ = try? await store.retrainCompletedEntry(
                    entryID: entryID,
                    language: language,
                    now: timestamp,
                    failurePoint: failurePoint
                )
            }
        }
        sessionGeneration &+= 1
        isLoadingQueue = false
        radioLoadGeneration &+= 1
        radioLoadTask?.cancel()
        radioLoadTask = nil
        stopRadio()
        guard !isSubmitting else {
            shouldEndSessionAfterSubmit = true
            return
        }
        shouldEndSessionAfterSubmit = false
        categoryRequestID &+= 1
        pendingCategoryRequest = nil
        lockedLanguage = nil
        lockedCategoryID = nil
        selectedLanguage = nil
        selectedCategoryID = nil
        queue = []
        currentIndex = 0
        currentEntry = nil
        isRevealed = false
        replayCount = 0
        hasPlayedSuccessfully = false
        canAdvance = false
        hasRatedCurrent = false
        queueHasMore = false
        lastReviewResult = nil
        completion = .notStarted
        errorMessage = nil
        warningMessage = nil
        statusMessage = nil
        dueCount = 0
        categoryDueCounts = [:]
        radioQueue = []
        radioCurrentEntry = nil
        radioTotal = 0
        radioAllCount = 0
        radioCategoryCounts = [:]
        radioIndex = 0
        radioError = nil
        radioHistory = []
        radioHeardEntryIDs = []
        radioLanguage = nil
        radioCategoryID = nil
        retrainedEntryIDs = []
    }

    public func playCurrent() async {
        guard !isSubmitting, !isChangingQueue, let entry = currentEntry, let language = lockedLanguage else { return }
        let generation = sessionGeneration
        let playbackGeneration = radioGeneration
        do {
            try await speak(entry.text, language)
            guard generation == sessionGeneration, playbackGeneration == radioGeneration,
                  currentEntry?.id == entry.id else { return }
            warningMessage = nil
            if hasPlayedSuccessfully {
                replayCount = replayCount == Int.max ? Int.max : replayCount + 1
            } else {
                hasPlayedSuccessfully = true
            }
        } catch {
            guard generation == sessionGeneration, playbackGeneration == radioGeneration,
                  currentEntry?.id == entry.id else { return }
            warningMessage = AppStrings.text("朗读失败")
        }
    }

    private func playAutomatically(_ entry: EntrySnapshot?) async {
        guard !shouldEndSessionAfterSubmit, let entry, let language = lockedLanguage else { return }
        let generation = sessionGeneration
        let playbackGeneration = radioGeneration
        do {
            try await speak(entry.text, language)
            guard generation == sessionGeneration, playbackGeneration == radioGeneration,
                  currentEntry?.id == entry.id else { return }
            warningMessage = nil
        } catch {
            guard generation == sessionGeneration, playbackGeneration == radioGeneration,
                  currentEntry?.id == entry.id else { return }
            warningMessage = AppStrings.text("朗读失败")
        }
    }

    public func reveal() {
        guard currentEntry != nil else { return }
        isRevealed = true
    }

    public func grade(_ grade: ReviewGrade) async {
        guard !isSubmitting, !isChangingQueue, !hasRatedCurrent,
              let entry = currentEntry,
              let language = lockedLanguage else { return }
        isSubmitting = true
        defer { finishSubmission() }

        do {
            let result = try await store.submitReview(
                entryID: entry.id,
                grade: grade,
                now: now(),
                replayCount: replayCount,
                isRevealed: isRevealed,
                failurePoint: failurePoint
            )
            guard !shouldEndSessionAfterSubmit else { return }
            errorMessage = nil
            statusMessage = nil
            lastReviewResult = result
            hasRatedCurrent = true
            if grade == .good {
                advance(preserveResult: true)
                statusMessage = Self.goodStatusMessage(for: result.currentInterval)
                statusMessageRevision &+= 1
                await playAutomatically(currentEntry)
            } else {
                isRevealed = true
                currentEntry = result
                queue[currentIndex] = result
                canAdvance = true
                await playAutomatically(currentEntry)
            }
            await refreshDueCounts(for: language)
        } catch {
            guard !shouldEndSessionAfterSubmit else { return }
            errorMessage = String(localized: "评分保存失败：\(error.localizedDescription)")
        }
    }

    private static func goodStatusMessage(for interval: Int64) -> String {
        let hour: Int64 = 60 * 60 * 1_000
        let hours = max(0, interval) / hour
        let days = hours / 24
        let timing: String

        switch hours {
        case ..<4:
            timing = AppStrings.text("今日稍后")
        case ..<12:
            timing = String(localized: "\(hours)小时后")
        case ..<24:
            timing = AppStrings.text("明天")
        default:
            switch days {
            case ..<7:
                timing = String(localized: "\(days)天后")
            case ..<14:
                timing = AppStrings.text("1周后")
            case ..<21:
                timing = AppStrings.text("2周后")
            case ..<28:
                timing = AppStrings.text("3周后")
            default:
                timing = String(localized: "\(days)天后")
            }
        }

        return String(localized: "\(timing)再见")
    }

    /// Moves past a successfully rated Forgot/Fuzzy card. Good cards already
    /// advance automatically after the persistence transaction succeeds.
    public func next() async {
        guard !isSubmitting, !isChangingQueue, hasRatedCurrent, canAdvance else { return }
        advance()
        await playAutomatically(currentEntry)
    }

    @discardableResult
    public func editCurrent(
        text: String,
        translation: String,
        phonetic: String,
        notes: String,
        categoryID: Int64
    ) async -> Bool {
        guard !isSubmitting, !isChangingQueue, let entry = currentEntry, let language = lockedLanguage else { return false }
        isSubmitting = true
        defer { finishSubmission() }
        do {
            let updated = try await store.editEntry(
                entryID: entry.id,
                language: language,
                text: text.trimmingCharacters(in: .whitespacesAndNewlines),
                translation: translation,
                phonetic: phonetic,
                notes: notes,
                categoryID: categoryID,
                updatedAt: now(),
                failurePoint: failurePoint
            )
            guard !shouldEndSessionAfterSubmit else { return true }
            if let index = queue.firstIndex(where: { $0.id == updated.id }) {
                queue[index] = updated
            }
            currentEntry = updated
            errorMessage = nil
            statusMessage = AppStrings.text("已保存修改")
            statusMessageRevision &+= 1
            await refreshDueCounts(for: language)
            return true
        } catch {
            guard !shouldEndSessionAfterSubmit else { return false }
            errorMessage = String(localized: "保存编辑失败：\(error.localizedDescription)")
            return false
        }
    }

    @discardableResult
    public func deleteCurrent() async -> Bool {
        await deleteCurrentForUndo() != nil
    }

    internal func deleteCurrentForUndo() async -> ReviewEntryDeletion? {
        guard !isSubmitting, !isChangingQueue, let entry = currentEntry else { return nil }
        isSubmitting = true
        defer { finishSubmission() }
        do {
            let snapshot = try await store.deletedEntrySnapshot(entryID: entry.id)
            let deletedIndex = currentIndex
            try await store.deleteEntry(entryID: entry.id, failurePoint: failurePoint)
            guard !shouldEndSessionAfterSubmit else { return nil }
            queue.remove(at: currentIndex)
            lastReviewResult = nil
            if currentIndex < queue.count {
                resetCard()
            } else {
                currentEntry = nil
                canAdvance = false
                completion = queueHasMore ? .roundCompleteHasMore : .allComplete
            }
            errorMessage = nil
            statusMessage = nil
            if let language = lockedLanguage {
                await refreshDueCounts(for: language)
            }
            return ReviewEntryDeletion(snapshot: snapshot, queueIndex: deletedIndex)
        } catch {
            guard !shouldEndSessionAfterSubmit else { return nil }
            errorMessage = String(localized: "删除失败：\(error.localizedDescription)")
            return nil
        }
    }

    @discardableResult
    internal func undoDelete(_ deletion: ReviewEntryDeletion) async -> Bool {
        guard !isSubmitting, !isChangingQueue, lockedLanguage != nil else { return false }
        isSubmitting = true
        defer { finishSubmission() }
        do {
            try await store.restoreDeletedEntry(deletion.snapshot)
            guard !shouldEndSessionAfterSubmit else { return true }
            let insertionIndex = min(deletion.queueIndex, queue.count)
            queue.insert(deletion.snapshot.entry, at: insertionIndex)
            currentIndex = insertionIndex
            completion = .inProgress
            resetCard()
            errorMessage = nil
            if let language = lockedLanguage {
                await refreshDueCounts(for: language)
            }
            return true
        } catch {
            guard !shouldEndSessionAfterSubmit else { return false }
            errorMessage = String(localized: "撤销删除失败：\(error.localizedDescription)")
            return false
        }
    }

    private func finishSubmission() {
        isSubmitting = false
        if shouldEndSessionAfterSubmit { endSession() }
    }

    private func loadQueue() async {
        guard let language = lockedLanguage else { return }
        let generation = sessionGeneration
        isLoadingQueue = true
        defer {
            if generation == sessionGeneration { isLoadingQueue = false }
        }
        errorMessage = nil
        warningMessage = nil
        statusMessage = nil
        do {
            let batch = try await store.reviewQueue(
                language: language,
                categoryID: lockedCategoryID,
                now: now(),
                limit: batchSize
            )
            guard generation == sessionGeneration, !Task.isCancelled else { return }
            queue = batch.entries
            queueHasMore = batch.hasMore
            currentIndex = 0
            lastReviewResult = nil
            if queue.isEmpty {
                currentEntry = nil
                completion = .initialEmpty
            } else {
                completion = .inProgress
                resetCard()
            }
            await refreshDueCounts(for: language)
        } catch {
            guard generation == sessionGeneration, !Task.isCancelled else { return }
            queue = []
            currentEntry = nil
            errorMessage = String(localized: "无法加载复习队列：\(error.localizedDescription)")
        }
    }

    private func refreshDueCounts(for language: SupportedLanguage) async {
        guard !shouldEndSessionAfterSubmit else { return }
        let generation = sessionGeneration
        do {
            let counts = try await store.reviewDueCounts(language: language, now: now())
            guard generation == sessionGeneration, !Task.isCancelled else { return }
            dueCount = counts.all
            categoryDueCounts = counts.byCategory
        } catch {
            guard generation == sessionGeneration, !Task.isCancelled else { return }
            warningMessage = String(localized: "无法刷新复习数量：\(error.localizedDescription)")
        }
    }

    private func advance() {
        advance(preserveResult: false)
    }

    private func advance(preserveResult: Bool) {
        currentIndex += 1
        if currentIndex >= queue.count {
            currentEntry = nil
            completion = queueHasMore ? .roundCompleteHasMore : .allComplete
            return
        }
        resetCard(clearResult: !preserveResult)
    }

    private func resetCard(clearResult: Bool = true) {
        currentEntry = queue[currentIndex]
        isRevealed = false
        replayCount = 0
        hasPlayedSuccessfully = false
        hasRatedCurrent = false
        canAdvance = false
        warningMessage = nil
        statusMessage = nil
        if clearResult { lastReviewResult = nil }
    }
}
