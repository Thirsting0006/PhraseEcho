import Foundation
import Observation
import OSLog
import Translation

public struct TranslationRequestIdentity: Equatable, Sendable {
    public let originalText: String
    public let source: SupportedLanguage
    public let target: SupportedLanguage

    public init(originalText: String, source: SupportedLanguage, target: SupportedLanguage) {
        self.originalText = originalText
        self.source = source
        self.target = target
    }
}

public enum TranslationStatus: Equatable, Sendable {
    case idle
    case targetUnavailable
    case waiting
    case translating
    case translated
    case noTranslationNeeded
    case failed(String)
}

public struct RecordingLatencySample: Equatable, Sendable {
    public let touchDownAt: TimeInterval
    public let handledAt: TimeInterval
    public let firstAudioFrameAt: TimeInterval

    public var touchToHandlerMilliseconds: Double {
        max(0, handledAt - touchDownAt) * 1_000
    }

    public var handlerToFirstAudioFrameMilliseconds: Double {
        max(0, firstAudioFrameAt - handledAt) * 1_000
    }
}

@MainActor
@Observable
public final class AddState {
    public enum SpeechPhase: Equatable {
        case idle
        case starting
        case recording
    }

    public enum RecognitionReadiness: Equatable {
        case notPrepared
        case preparing
        case ready
        case failed
    }

    public typealias TranscriptHandler = @MainActor (SpeechTranscriptEvent) -> Void
    public typealias FailureHandler = @MainActor (Error) -> Void
    public typealias AudioCaptureStartedHandler = @MainActor (TimeInterval) -> Void

    public let store: PhraseStore
    private static let speechLatencyLogger = Logger(
        subsystem: "com.thirsting0006.phraseecho",
        category: "SpeechLatency"
    )
    private let preferences: AppPreferences?
    private let preferredLanguages: () -> [String]
    private let speak: (String, SupportedLanguage) async throws -> Void
    private let requiresPreparedRecognition: Bool
    private let prewarmRecognitionIfAuthorized: (SupportedLanguage) async throws -> Bool
    private let prepareRecognition: (SupportedLanguage) async throws -> SpeechPreparationOutcome
    private let startRecognition: (
        SupportedLanguage,
        @escaping TranscriptHandler,
        @escaping FailureHandler,
        @escaping AudioCaptureStartedHandler
    ) async throws -> Void
    private let stopRecognition: () -> Void
    private let cancelRecognition: () -> Void
    private let aiService: AIAnalysisService?
    private let now: () -> Int64
    private var recognitionGeneration = 0
    private var recognitionPreparationGeneration = 0
    private var microphonePressIsPreparationOnly = false
    private var preRecognitionText: String?
    private var latestRecognitionText: String?
    private var awaitingStoppedRecognitionResult = false
    private var recognitionTouchDownAt: TimeInterval?
    private var recognitionHandledAt: TimeInterval?
    private var translationDebounceTask: Task<Void, Never>?
    private var duplicateLookupTask: Task<Void, Never>?
    private var duplicateLookupGeneration = 0
    private var reusableTranslationConfiguration: TranslationSession.Configuration?
    private var aiTask: Task<AIAnalysisResult, Error>?
    private var translationGeneration = 0
    private var aiGeneration = 0
    private var automaticTranslationIsApplying = false
    private var aiResultIsApplying = false
    private var translationWasManuallyEdited = false

    public var selectedLanguage: SupportedLanguage? {
        didSet {
            guard oldValue != selectedLanguage else { return }
            recognitionPreparationGeneration += 1
            recognitionReadiness = requiresPreparedRecognition ? .notPrepared : .ready
            sourceOrLanguageChanged()
        }
    }
    public var categoryID: Int64? {
        didSet {
            if let categoryID { preferences?.addCategoryID = categoryID }
        }
    }
    public var categories: [CategorySnapshot] = []
    public var text = "" {
        didSet {
            guard oldValue != text, !aiResultIsApplying else { return }
            if text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                translation = ""
            }
            sourceOrLanguageChanged()
        }
    }
    public var translation = "" {
        didSet {
            if !automaticTranslationIsApplying && !aiResultIsApplying {
                translationWasManuallyEdited = true
                translationDebounceTask?.cancel()
                translationDebounceTask = nil
                translationGeneration += 1
                detachTranslationConfiguration()
                translationStatus = .idle
            }
        }
    }
    public var phonetic = ""
    public var grammarNotes = ""
    public var translationConfiguration: TranslationSession.Configuration?
    public private(set) var translationStatus: TranslationStatus = .idle
    public private(set) var isAIAnalyzing = false
    public var aiStatusMessage: String?
    public var isSaving = false
    public private(set) var isRecognizing = false
    public private(set) var isMicrophonePressed = false
    public private(set) var speechPhase: SpeechPhase = .idle
    public private(set) var recognitionReadiness: RecognitionReadiness
    public var speechModelPreparationLanguage: SupportedLanguage?
    public private(set) var isDraftSpeechStarting = false
    public private(set) var lastRecordingLatency: RecordingLatencySample?
    public private(set) var duplicateReviewCount: Int? = nil
    public var statusMessage: String?
    public var errorMessage: String?
    public var warningMessage: String?

    public var hasPendingText: Bool {
        !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    public var speechPreparationMessage: String? {
        guard let language = selectedLanguage,
              speechModelPreparationLanguage == language else { return nil }
        return String(localized: "正在准备 \(language.displayName) 的语音识别模型…")
    }

    public var speechPreparationHint: String? {
        guard speechPreparationMessage != nil else { return nil }
        return AppStrings.text("首次使用需要准备系统语音模型，准备完成后即可按住麦克风")
    }

    /// Live Apple Speech text shown during a hold without turning it into an
    /// editable/savable draft until the recording finishes normally.
    public var recognitionPreviewText: String? {
        guard isRecognizing,
              let latestRecognitionText,
              !latestRecognitionText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        else { return nil }
        return latestRecognitionText
    }

    public init(
        store: PhraseStore,
        speak: @escaping (String, SupportedLanguage) async throws -> Void,
        requiresPreparedRecognition: Bool = false,
        prewarmRecognitionIfAuthorized: @escaping (SupportedLanguage) async throws -> Bool = { _ in false },
        prepareRecognition: @escaping (SupportedLanguage) async throws -> SpeechPreparationOutcome = { _ in .readyForCurrentPress },
        startRecognition: @escaping (
            SupportedLanguage,
            @escaping TranscriptHandler,
            @escaping FailureHandler,
            @escaping AudioCaptureStartedHandler
        ) async throws -> Void = { _, _, _, _ in
            throw SpeechRecognitionServiceError.recognizerUnavailable(AppStrings.text("所选语言"))
        },
        stopRecognition: @escaping () -> Void = {},
        cancelRecognition: @escaping () -> Void = {},
        preferences: AppPreferences? = nil,
        aiService: AIAnalysisService? = nil,
        preferredLanguages: @escaping () -> [String] = { Locale.preferredLanguages },
        now: @escaping () -> Int64 = { Int64(Date().timeIntervalSince1970 * 1_000) }
    ) {
        self.store = store
        self.speak = speak
        self.requiresPreparedRecognition = requiresPreparedRecognition
        self.prewarmRecognitionIfAuthorized = prewarmRecognitionIfAuthorized
        self.prepareRecognition = prepareRecognition
        self.startRecognition = startRecognition
        self.stopRecognition = stopRecognition
        self.cancelRecognition = cancelRecognition
        self.preferences = preferences
        self.aiService = aiService
        self.preferredLanguages = preferredLanguages
        self.now = now
        recognitionReadiness = requiresPreparedRecognition ? .notPrepared : .ready
        selectedLanguage = preferences?.learningLanguage
        categoryID = preferences?.addCategoryID
    }

    public var translationTarget: TranslationTarget {
        preferences?.translationTarget ?? .followSystem
    }

    public var resolvedTranslationTarget: SupportedLanguage? {
        translationTarget.resolved(preferredLanguages: preferredLanguages())
    }

    public var translationRequestIdentity: TranslationRequestIdentity? {
        guard let source = selectedLanguage else { return nil }
        let originalText = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !originalText.isEmpty else { return nil }
        guard let target = resolvedTranslationTarget else { return nil }
        return TranslationRequestIdentity(originalText: originalText, source: source, target: target)
    }

    /// Invalidates the current automatic request and starts the documented
    /// short debounce. The SwiftUI view supplies the resulting configuration
    /// to `.translationTask`, which is the only place an iOS session exists.
    public func refreshAutomaticTranslationRequest() {
        translationDebounceTask?.cancel()
        translationDebounceTask = nil
        translationGeneration += 1
        translationWasManuallyEdited = false

        let trimmedText = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedText.isEmpty, selectedLanguage != nil else {
            clearCurrentTranslation()
            detachTranslationConfiguration()
            translationStatus = .idle
            return
        }
        guard let identity = translationRequestIdentity else {
            clearCurrentTranslation()
            detachTranslationConfiguration()
            translationStatus = .targetUnavailable
            errorMessage = AppStrings.text("请选择翻译目标")
            return
        }
        guard identity.source != identity.target else {
            setAutomaticTranslation(trimmedText)
            detachTranslationConfiguration()
            translationStatus = .noTranslationNeeded
            return
        }

        clearCurrentTranslation()
        let generation = translationGeneration
        translationStatus = .waiting
        translationDebounceTask = Task { [weak self] in
            do {
                try await Task.sleep(for: .milliseconds(400))
            } catch {
                return
            }
            guard !Task.isCancelled else { return }
            self?.activateTranslationConfiguration(identity: identity, generation: generation)
        }
    }

    public func invalidateAutomaticTranslation() {
        translationDebounceTask?.cancel()
        translationDebounceTask = nil
        translationGeneration += 1
        detachTranslationConfiguration()
        if translationRequestIdentity == nil { translationStatus = .idle }
    }

    public func translationTargetChanged(_ target: TranslationTarget) {
        preferences?.translationTarget = target
        sourceOrLanguageChanged()
    }

    public func shouldApplyAutomaticTranslation(for identity: TranslationRequestIdentity) -> Bool {
        translationRequestIdentity == identity && !translationWasManuallyEdited
    }

    @discardableResult
    public func applyAutomaticTranslation(_ value: String, for identity: TranslationRequestIdentity) -> Bool {
        let translated = value.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !translated.isEmpty, shouldApplyAutomaticTranslation(for: identity) else { return false }
        automaticTranslationIsApplying = true
        translation = translated
        automaticTranslationIsApplying = false
        translationStatus = .translated
        return true
    }

    public func failAutomaticTranslation(for identity: TranslationRequestIdentity, message: String) {
        guard translationRequestIdentity == identity, !translationWasManuallyEdited else { return }
        translationStatus = .failed(message)
    }

    @discardableResult
    func prepareTranslationIfNeeded(
        isReady: Bool,
        prepare: () async throws -> Void
    ) async throws -> Bool {
        guard !isReady else { return false }
        try await prepare()
        return true
    }

    public func handleAutomaticTranslation(_ session: TranslationSession) async {
        guard !Task.isCancelled else { return }
        guard let identity = translationRequestIdentity,
              identity.source != identity.target,
              translationConfiguration != nil else { return }
        translationStatus = .translating
        do {
            if #available(iOS 26.0, *) {
                _ = try await prepareTranslationIfNeeded(isReady: await session.isReady) {
                    try await session.prepareTranslation()
                }
            } else {
                try await session.prepareTranslation()
            }
            let response = try await session.translate(identity.originalText)
            guard translationRequestIdentity == identity else { return }
            _ = applyAutomaticTranslation(response.targetText, for: identity)
        } catch is CancellationError {
            return
        } catch {
            failAutomaticTranslation(for: identity, message: error.localizedDescription)
        }
    }

    private func activateTranslationConfiguration(identity: TranslationRequestIdentity, generation: Int) {
        guard generation == translationGeneration, translationRequestIdentity == identity else { return }
        guard identity.source != identity.target else {
            translationStatus = .noTranslationNeeded
            return
        }
        let source = Locale.Language(identifier: identity.source.code)
        let target = Locale.Language(identifier: identity.target.code)
        if var configuration = translationConfiguration ?? reusableTranslationConfiguration,
           configuration.source == source,
           configuration.target == target {
            configuration.invalidate()
            reusableTranslationConfiguration = configuration
            translationConfiguration = configuration
        } else {
            let configuration = TranslationSession.Configuration(source: source, target: target)
            reusableTranslationConfiguration = configuration
            translationConfiguration = configuration
        }
    }

    private func sourceOrLanguageChanged() {
        errorMessage = nil
        translationWasManuallyEdited = false
        invalidateAIAnalysis()
        refreshDuplicateCandidate()
        if isRecognizing {
            pauseAutomaticTranslationForRecognition()
        } else {
            refreshAutomaticTranslationRequest()
        }
    }

    private func pauseAutomaticTranslationForRecognition() {
        translationDebounceTask?.cancel()
        translationDebounceTask = nil
        translationGeneration += 1
        detachTranslationConfiguration()
        translationStatus = .idle
    }

    private func refreshDuplicateCandidate() {
        duplicateLookupTask?.cancel()
        duplicateLookupGeneration += 1
        duplicateReviewCount = nil

        let normalizedText = TextNormalizer.normalize(text)
        guard let language = selectedLanguage, !normalizedText.isEmpty else { return }
        let generation = duplicateLookupGeneration
        duplicateLookupTask = Task { [weak self] in
            do {
                try await Task.sleep(for: .milliseconds(150))
                guard !Task.isCancelled else { return }
                guard let store = self?.store else { return }
                let candidate = try await store.findDuplicateCandidate(text: normalizedText, language: language)
                guard let self, !Task.isCancelled,
                      self.duplicateLookupGeneration == generation,
                      TextNormalizer.normalize(self.text) == normalizedText,
                      self.selectedLanguage == language else { return }
                self.duplicateReviewCount = candidate?.totalReviews
            } catch {
                guard let self, self.duplicateLookupGeneration == generation else { return }
                self.duplicateReviewCount = nil
            }
        }
    }

    private func detachTranslationConfiguration() {
        if let translationConfiguration {
            reusableTranslationConfiguration = translationConfiguration
        }
        translationConfiguration = nil
    }

    private func clearCurrentTranslation() {
        setAutomaticTranslation("")
    }

    private func setAutomaticTranslation(_ value: String) {
        automaticTranslationIsApplying = true
        translation = value
        automaticTranslationIsApplying = false
        translationWasManuallyEdited = false
    }

    public func prewarmSpeechRecognition() async {
        guard requiresPreparedRecognition else {
            recognitionReadiness = .ready
            return
        }
        guard let language = selectedLanguage else {
            recognitionReadiness = .notPrepared
            return
        }
        // A background refresh must not supersede a held press waiting on the
        // same service task, or restart the page's in-flight readiness update.
        guard recognitionReadiness != .preparing, !isMicrophonePressed, !isRecognizing else { return }
        recognitionPreparationGeneration += 1
        let generation = recognitionPreparationGeneration
        if recognitionReadiness != .ready { recognitionReadiness = .preparing }
        let startedAt = ProcessInfo.processInfo.systemUptime
        StartupDiagnostics.mark("speech.page.prepare.begin")
        do {
            let didPrepare = try await prewarmRecognitionIfAuthorized(language)
            guard recognitionPreparationGeneration == generation,
                  selectedLanguage == language
            else { return }
            recognitionReadiness = didPrepare ? .ready : .notPrepared
            StartupDiagnostics.mark("speech.page.prepare.end", since: startedAt)
        } catch {
            guard recognitionPreparationGeneration == generation,
                  selectedLanguage == language
            else { return }
            recognitionReadiness = .failed
            errorMessage = error.localizedDescription
        }
    }

    /// Synchronous press acknowledgement. This is called directly from the
    /// UIKit control's `touchesBegan`, before any asynchronous setup begins.
    public func microphonePressBegan(touchDownAt: TimeInterval, handledAt: TimeInterval) {
        guard !isSaving, !isRecognizing else { return }
        errorMessage = nil
        statusMessage = nil
        guard selectedLanguage != nil else {
            errorMessage = AppStrings.text("请选择学习语言后再开始语音输入")
            return
        }
        recognitionTouchDownAt = touchDownAt
        recognitionHandledAt = handledAt
        isMicrophonePressed = true
        if requiresPreparedRecognition, recognitionReadiness != .ready {
            microphonePressIsPreparationOnly = true
            clearRecognitionTiming()
            return
        }
        microphonePressIsPreparationOnly = false
        beginRecognition()
    }

    public func startSpeechRecognitionForActivePress() async {
        guard isMicrophonePressed, let language = selectedLanguage else { return }
        if microphonePressIsPreparationOnly {
            await prepareRecognitionForUser(language: language)
            return
        }
        guard isRecognizing, speechPhase == .starting else { return }
        await performRecognitionStart(language: language, generation: recognitionGeneration)
    }

    public func microphonePressEnded(cancelled: Bool) {
        let wasPressed = isMicrophonePressed
        isMicrophonePressed = false
        if microphonePressIsPreparationOnly {
            microphonePressIsPreparationOnly = false
            return
        }
        guard wasPressed || isRecognizing else { return }
        if cancelled || speechPhase == .starting {
            cancelSpeechRecognition()
        } else if speechPhase == .recording {
            stopSpeechRecognition()
        }
    }

    public func toggleSpeechRecognition() async {
        guard !isSaving else { return }
        if isRecognizing {
            switch speechPhase {
            case .starting:
                cancelSpeechRecognition()
            case .recording:
                stopSpeechRecognition()
            case .idle:
                break
            }
            return
        }
        errorMessage = nil
        guard let language = selectedLanguage else {
            errorMessage = AppStrings.text("请选择学习语言后再开始语音输入")
            return
        }

        if requiresPreparedRecognition, recognitionReadiness != .ready {
            await prepareRecognitionForUser(language: language)
            return
        }

        recognitionTouchDownAt = nil
        recognitionHandledAt = nil
        beginRecognition()
        await performRecognitionStart(language: language, generation: recognitionGeneration)
    }

    private func beginRecognition() {
        recognitionGeneration += 1
        preRecognitionText = text
        latestRecognitionText = nil
        awaitingStoppedRecognitionResult = false
        isRecognizing = true
        speechPhase = .starting
        pauseAutomaticTranslationForRecognition()
    }

    private func prepareRecognitionForUser(language: SupportedLanguage) async {
        recognitionPreparationGeneration += 1
        let generation = recognitionPreparationGeneration
        recognitionReadiness = .preparing
        errorMessage = nil
        do {
            let outcome = try await prepareRecognition(language)
            guard recognitionPreparationGeneration == generation,
                  selectedLanguage == language
            else { return }
            recognitionReadiness = .ready
            if outcome == .readyForCurrentPress, isMicrophonePressed {
                microphonePressIsPreparationOnly = false
                beginRecognition()
                await performRecognitionStart(language: language, generation: recognitionGeneration)
                return
            }
            statusMessage = AppStrings.text("录音已准备好，请按住输入")
        } catch {
            guard recognitionPreparationGeneration == generation,
                  selectedLanguage == language
            else { return }
            recognitionReadiness = .failed
            errorMessage = error.localizedDescription
        }
        isMicrophonePressed = false
        microphonePressIsPreparationOnly = false
    }

    private func performRecognitionStart(language: SupportedLanguage, generation: Int) async {
        do {
            try await startRecognition(
                language,
                { [weak self] event in
                    guard let self,
                          self.recognitionGeneration == generation,
                          self.selectedLanguage == language,
                          self.isRecognizing || self.awaitingStoppedRecognitionResult
                    else { return }
                    let transcript: String
                    let isSessionFinal: Bool
                    switch event {
                    case .live(let currentTranscript):
                        transcript = currentTranscript
                        isSessionFinal = false
                    case .sessionFinal(let finalTranscript):
                        transcript = finalTranscript
                        isSessionFinal = true
                    }
                    let trimmed = transcript.trimmingCharacters(in: .whitespacesAndNewlines)
                    if !trimmed.isEmpty {
                        self.latestRecognitionText = transcript
                    }
                    if isSessionFinal {
                        if let latest = self.latestRecognitionText,
                           !latest.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                            self.text = latest
                            self.finishSuccessfulRecognition()
                        } else {
                            self.finishEmptyRecognition()
                        }
                    }
                },
                { [weak self] error in
                    guard let self,
                          self.recognitionGeneration == generation,
                          self.selectedLanguage == language,
                          self.isRecognizing || self.awaitingStoppedRecognitionResult
                    else { return }
                    if self.awaitingStoppedRecognitionResult,
                       let latest = self.latestRecognitionText,
                       !latest.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        self.text = latest
                        self.finishSuccessfulRecognition()
                        return
                    }
                    if case .emptyTranscript = error as? SpeechRecognitionServiceError,
                       let latest = self.latestRecognitionText,
                       !latest.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        self.text = latest
                        self.finishSuccessfulRecognition()
                        return
                    }
                    self.text = self.preRecognitionText ?? self.text
                    self.preRecognitionText = nil
                    self.latestRecognitionText = nil
                    self.awaitingStoppedRecognitionResult = false
                    self.isRecognizing = false
                    self.isMicrophonePressed = false
                    self.speechPhase = .idle
                    self.clearRecognitionTiming()
                    self.errorMessage = self.shouldHideSpeechFailure(error) ? nil : error.localizedDescription
                },
                { [weak self] firstAudioFrameAt in
                    guard let self,
                          self.recognitionGeneration == generation,
                          self.selectedLanguage == language,
                          self.isRecognizing,
                          self.speechPhase == .starting
                    else { return }
                    self.speechPhase = .recording
                    if let touchDownAt = self.recognitionTouchDownAt,
                       let handledAt = self.recognitionHandledAt {
                        let sample = RecordingLatencySample(
                            touchDownAt: touchDownAt,
                            handledAt: handledAt,
                            firstAudioFrameAt: firstAudioFrameAt
                        )
                        self.lastRecordingLatency = sample
                        Self.speechLatencyLogger.info(
                            "touchDown=\(sample.touchDownAt, privacy: .public), handled=\(sample.handledAt, privacy: .public), firstAudio=\(sample.firstAudioFrameAt, privacy: .public); touch-to-handler=\(sample.touchToHandlerMilliseconds, privacy: .public) ms, handler-to-audio=\(sample.handlerToFirstAudioFrameMilliseconds, privacy: .public) ms"
                        )
                    }
                }
            )
        } catch {
            guard recognitionGeneration == generation else { return }
            text = preRecognitionText ?? text
            preRecognitionText = nil
            latestRecognitionText = nil
            awaitingStoppedRecognitionResult = false
            isRecognizing = false
            isMicrophonePressed = false
            speechPhase = .idle
            clearRecognitionTiming()
            errorMessage = error.localizedDescription
        }
    }

    public func stopSpeechRecognition() {
        guard isRecognizing, speechPhase == .recording else { return }
        stopRecognition()
        guard isRecognizing, speechPhase == .recording else { return }
        // End the user interaction immediately, but let Apple Speech deliver
        // the final result from the already-finished audio stream. A new
        // session increments the generation and invalidates this one.
        awaitingStoppedRecognitionResult = true
        isRecognizing = false
        isMicrophonePressed = false
        speechPhase = .idle
        clearRecognitionTiming()
        errorMessage = nil
        if let latest = latestRecognitionText,
           !latest.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            text = latest
            refreshAutomaticTranslationRequest()
        }
    }

    public func cancelSpeechRecognition() {
        cancelSpeechRecognition(restoringText: true)
    }

    private func cancelSpeechRecognition(restoringText: Bool) {
        guard isRecognizing || awaitingStoppedRecognitionResult else { return }
        recognitionGeneration += 1
        cancelRecognition()
        awaitingStoppedRecognitionResult = false
        if restoringText {
            text = preRecognitionText ?? text
        }
        preRecognitionText = nil
        latestRecognitionText = nil
        isRecognizing = false
        isMicrophonePressed = false
        speechPhase = .idle
        clearRecognitionTiming()
    }

    private func finishSuccessfulRecognition() {
        preRecognitionText = nil
        latestRecognitionText = nil
        awaitingStoppedRecognitionResult = false
        isRecognizing = false
        isMicrophonePressed = false
        speechPhase = .idle
        clearRecognitionTiming()
        errorMessage = nil
        refreshAutomaticTranslationRequest()
    }

    private func finishEmptyRecognition() {
        text = preRecognitionText ?? text
        preRecognitionText = nil
        latestRecognitionText = nil
        awaitingStoppedRecognitionResult = false
        isRecognizing = false
        isMicrophonePressed = false
        speechPhase = .idle
        clearRecognitionTiming()
        errorMessage = nil
    }

    private func clearRecognitionTiming() {
        recognitionTouchDownAt = nil
        recognitionHandledAt = nil
    }

    private func shouldHideSpeechFailure(_ error: Error) -> Bool {
        guard let speechError = error as? SpeechRecognitionServiceError else { return false }
        switch speechError {
        case .emptyTranscript:
            return true
        case .recognitionFailed(let detail):
            let normalized = detail.lowercased()
            return normalized.contains("no speech") && normalized.contains("detect")
        default:
            return false
        }
    }

    public func load() async {
        if let preferences {
            selectedLanguage = preferences.learningLanguage
            categoryID = preferences.addCategoryID
        }

        do {
            try await store.ensureDefaultCategory(now: now())
            categories = try await store.categories()
            if let categoryID, !categories.contains(where: { $0.id == categoryID }) {
                self.categoryID = 1
            }
            if categoryID == nil, categories.contains(where: { $0.id == 1 }) {
                categoryID = 1
            }
            errorMessage = nil
        } catch {
            errorMessage = String(localized: "无法加载数据：\(error.localizedDescription)")
        }
    }

    public func reload() async throws {
        if let preferences { selectedLanguage = preferences.learningLanguage }
        categories = try await store.categories()
        if let categoryID, !categories.contains(where: { $0.id == categoryID }) {
            self.categoryID = 1
        }
        if categoryID == nil, categories.contains(where: { $0.id == 1 }) {
            categoryID = 1
        }
    }

    public func languageChanged(_ language: SupportedLanguage?) async {
        guard selectedLanguage != language else { return }
        cancelSpeechRecognition()
        selectedLanguage = language
        preferences?.learningLanguage = language
        await prewarmSpeechRecognition()
    }

    public func speakDraft() async {
        guard !isRecognizing, speechPhase == .idle else { return }
        warningMessage = nil
        errorMessage = nil
        guard let language = selectedLanguage else {
            errorMessage = AppStrings.text("请选择学习语言")
            return
        }
        let finalText = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !finalText.isEmpty else {
            errorMessage = AppStrings.text("请输入原文")
            return
        }
        isDraftSpeechStarting = true
        defer { isDraftSpeechStarting = false }
        do {
            try await speak(finalText, language)
        } catch {
            warningMessage = AppStrings.text("朗读失败")
        }
    }

    public func invalidateAIAnalysis() {
        aiTask?.cancel()
        aiTask = nil
        aiGeneration += 1
        isAIAnalyzing = false
        aiStatusMessage = nil
    }

    /// Discards the current unsaved draft without touching persisted entries.
    public func clearDraft() {
        cancelSpeechRecognition(restoringText: false)
        invalidateAutomaticTranslation()
        invalidateAIAnalysis()
        text = ""
        translation = ""
        phonetic = ""
        grammarNotes = ""
        errorMessage = nil
        warningMessage = nil
        statusMessage = nil
    }

    /// AI is deliberately user-triggered. A stale response is discarded by
    /// comparing the complete original/source/target identity captured here.
    public func optimizeWithAI() async {
        guard let aiService else {
            errorMessage = AppStrings.text("AI 优化不可用")
            return
        }
        guard let language = selectedLanguage else {
            errorMessage = AppStrings.text("请选择学习语言")
            return
        }
        guard let identity = translationRequestIdentity else {
            errorMessage = hasPendingText ? AppStrings.text("请选择翻译目标") : AppStrings.text("请输入原文")
            return
        }

        invalidateAIAnalysis()
        let generation = aiGeneration
        isAIAnalyzing = true
        aiStatusMessage = AppStrings.text("正在 AI 优化…")
        errorMessage = nil
        let task = Task {
            try await aiService.analyze(
                originalText: identity.originalText,
                source: language,
                target: identity.target
            )
        }
        aiTask = task
        do {
            let result = try await task.value
            guard generation == aiGeneration,
                  translationRequestIdentity == identity,
                  text.trimmingCharacters(in: .whitespacesAndNewlines) == identity.originalText
            else { return }

            aiResultIsApplying = true
            if result.isCorrectionNeeded {
                text = result.correctedText
            }
            translation = result.translation
            aiResultIsApplying = false
            translationWasManuallyEdited = true
            invalidateAutomaticTranslation()
            translationStatus = .idle
            phonetic = result.phonetic
            grammarNotes = result.grammarNotes
            aiTask = nil
            isAIAnalyzing = false
            aiStatusMessage = AppStrings.text("AI 优化完成")
        } catch is CancellationError {
            if generation == aiGeneration {
                aiTask = nil
                isAIAnalyzing = false
            }
        } catch let error as AIAnalysisError where error == .cancelled {
            if generation == aiGeneration {
                aiTask = nil
                isAIAnalyzing = false
            }
        } catch {
            guard generation == aiGeneration else { return }
            aiTask = nil
            isAIAnalyzing = false
            aiStatusMessage = nil
            errorMessage = error.localizedDescription
        }
    }

    @discardableResult
    public func save() async -> Bool {
        guard !isSaving else { return false }
        cancelSpeechRecognition(restoringText: false)
        invalidateAutomaticTranslation()
        invalidateAIAnalysis()
        statusMessage = nil
        errorMessage = nil
        warningMessage = nil
        guard let language = selectedLanguage else {
            errorMessage = AppStrings.text("请选择学习语言")
            return false
        }
        guard let categoryID else {
            errorMessage = AppStrings.text("请选择分类")
            return false
        }
        let savedCategoryName = categories.first(where: { $0.id == categoryID })?.name ?? "General"
        let finalText = text.trimmingCharacters(in: .whitespacesAndNewlines)
        let input = AddEntryInput(
            language: language,
            categoryID: categoryID,
            text: text,
            translation: translation,
            phonetic: phonetic
        )
        isSaving = true
        defer { isSaving = false }

        do {
            _ = try await store.saveEntry(input, now: now())
        } catch {
            errorMessage = message(for: error)
            return false
        }

        // Persistence succeeded. Clear before attempting TTS so an audio
        // failure can never turn a saved entry into a failed save.
        text = ""
        translation = ""
        phonetic = ""
        grammarNotes = ""
        do {
            try await speak(finalText, language)
            statusMessage = String(localized: "已保存至 \(savedCategoryName)")
        } catch {
            warningMessage = AppStrings.text("已保存但朗读失败")
            statusMessage = String(localized: "已保存至 \(savedCategoryName)")
        }
        return true
    }

    private func message(for error: Error) -> String {
        switch error as? PhraseStoreError {
        case .emptyText: return AppStrings.text("请输入原文")
        case .textTooLong: return AppStrings.text("原文不能超过500个UTF-16字符")
        case .translationTooLong: return AppStrings.text("翻译不能超过1000个UTF-16字符")
        case .categoryNotFound: return AppStrings.text("所选分类不存在")
        default: return String(localized: "保存失败：\(error.localizedDescription)")
        }
    }
}
