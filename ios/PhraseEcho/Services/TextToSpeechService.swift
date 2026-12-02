import AVFoundation
import Foundation
import OSLog

enum TextToSpeechRoute: Equatable {
    case apple
    case supertonic3

    static var supertonicIsEnabledForCurrentRuntime: Bool {
        #if targetEnvironment(simulator)
        false
        #else
        true
        #endif
    }

    static func supertonicLanguage(for language: SupportedLanguage) -> String? {
        language.supertonicLanguageCode
    }

    static func primary(for language: SupportedLanguage) -> Self {
        primary(
            for: language,
            supertonicIsEnabled: supertonicIsEnabledForCurrentRuntime
        )
    }

    static func primary(
        for language: SupportedLanguage,
        supertonicIsEnabled: Bool
    ) -> Self {
        guard supertonicIsEnabled, supertonicLanguage(for: language) != nil else {
            return .apple
        }
        return .supertonic3
    }

    static func afterSupertonicFailure(
        language: SupportedLanguage,
        requestIsCurrent: Bool
    ) -> Self? {
        guard supertonicLanguage(for: language) != nil, requestIsCurrent else { return nil }
        return .apple
    }
}

struct SpeechPlaybackPolicy: Equatable {
    private var generation: UInt = 0

    mutating func begin() -> UInt {
        generation &+= 1
        return generation
    }

    mutating func stop() {
        generation &+= 1
    }

    func isCurrent(_ token: UInt) -> Bool {
        token == generation
    }
}

struct SpeechPlaybackRequestQueue<Value> {
    private var pending: Value?

    var hasPending: Bool {
        pending != nil
    }

    mutating func enqueue(_ value: Value) {
        pending = value
    }

    mutating func takePending() -> Value? {
        defer { pending = nil }
        return pending
    }

    mutating func clear() {
        pending = nil
    }
}

struct SupertonicPlaybackAudioSessionState {
    let category: AVAudioSession.Category
    let mode: AVAudioSession.Mode
    let options: AVAudioSession.CategoryOptions
}

struct SpeechPlaybackRequest {
    let text: String
    let language: SupportedLanguage
    let voice: SpeechVoicePreference
    let startupCompletion: SpeechStartupCompletion?
    let playbackStart: SpeechPlaybackStartCompletion?
    let playbackCompletion: SpeechPlaybackCompletion?
}

public enum TextToSpeechError: LocalizedError, Equatable, Sendable {
    case emptyText
    case voiceUnavailable(String)
    case playbackStopped

    public var errorDescription: String? {
        switch self {
        case .emptyText:
            AppStrings.text("请输入原文")
        case .voiceUnavailable(let language):
            String(localized: "所选语言 \(language) 没有可用的语音")
        case .playbackStopped:
            AppStrings.text("朗读已停止")
        }
    }
}

@MainActor
final class SpeechStartupCompletion {
    private var result: Result<Void, Error>?
    private var continuation: CheckedContinuation<Void, Error>?

    func wait() async throws {
        if let result {
            try result.get()
            return
        }

        try await withCheckedThrowingContinuation { continuation in
            if let result = self.result {
                continuation.resume(with: result)
            } else {
                self.continuation = continuation
            }
        }
    }

    public func succeed() {
        resolve(.success(()))
    }

    func fail(_ error: Error) {
        resolve(.failure(error))
    }

    private func resolve(_ result: Result<Void, Error>) {
        guard self.result == nil else { return }
        self.result = result
        let continuation = self.continuation
        self.continuation = nil
        continuation?.resume(with: result)
    }
}

@MainActor
public final class SpeechPlaybackStartCompletion {
    private var callback: (() -> Void)?

    init(callback: @escaping () -> Void) {
        self.callback = callback
    }

    func succeed() {
        let callback = callback
        self.callback = nil
        callback?()
    }
}

/// Completion for callers that need to wait until the utterance has actually
/// finished. Ordinary speak callers continue to use startup-only semantics.
@MainActor
final class SpeechPlaybackCompletion {
    private var result: Result<Void, Error>?
    private var continuation: CheckedContinuation<Void, Error>?

    func wait() async throws {
        if let result {
            try result.get()
            return
        }
        try await withCheckedThrowingContinuation { continuation in
            if let result = self.result {
                continuation.resume(with: result)
            } else {
                self.continuation = continuation
            }
        }
    }

    func succeed() { resolve(.success(())) }
    func fail(_ error: Error) { resolve(.failure(error)) }

    private func resolve(_ result: Result<Void, Error>) {
        guard self.result == nil else { return }
        self.result = result
        let continuation = self.continuation
        self.continuation = nil
        continuation?.resume(with: result)
    }
}

@MainActor
public final class TextToSpeechService: NSObject, AVSpeechSynthesizerDelegate, AVAudioPlayerDelegate {
    private static let diagnosticLogger = Logger(
        subsystem: "com.thirsting0006.phraseecho",
        category: "TextToSpeech"
    )

    private let synthesizer = AVSpeechSynthesizer()
    private let preferences: AppPreferences
    private let supertonic: SupertonicTTSService?
    private var playbackPolicy = SpeechPlaybackPolicy()
    private var pendingPlayback = SpeechPlaybackRequestQueue<SpeechPlaybackRequest>()
    private var currentPlaybackToken: UInt?
    private var currentUtterance: AVSpeechUtterance?
    private var currentAudioPlayer: AVAudioPlayer?
    private var currentRequest: SpeechPlaybackRequest?
    private var currentRoute: TextToSpeechRoute?
    private var supertonicTask: Task<Void, Never>?
    private var supertonicAudioSessionRestoreState: SupertonicPlaybackAudioSessionState?

    public init(preferences: AppPreferences = AppPreferences()) {
        self.preferences = preferences
        if TextToSpeechRoute.supertonicIsEnabledForCurrentRuntime {
            supertonic = try? SupertonicTTSService()
        } else {
            supertonic = nil
        }
        super.init()
        synthesizer.usesApplicationAudioSession = false
        synthesizer.delegate = self
        logState("service initialized")
    }

    static func makePlaybackRequest(
        text: String,
        language: SupportedLanguage,
        preferences: AppPreferences,
        startupCompletion: SpeechStartupCompletion? = nil,
        playbackStart: SpeechPlaybackStartCompletion? = nil,
        playbackCompletion: SpeechPlaybackCompletion? = nil
    ) -> SpeechPlaybackRequest {
        SpeechPlaybackRequest(
            text: text,
            language: language,
            voice: preferences.speechVoicePreference,
            startupCompletion: startupCompletion,
            playbackStart: playbackStart,
            playbackCompletion: playbackCompletion
        )
    }

    public func speak(_ text: String, language: SupportedLanguage) async throws {
        try await speakInternal(text, language: language, playbackStart: nil, playbackCompletion: nil)
    }

    /// Speaks one phrase and waits for the real Apple/Supertonic playback
    /// completion. Cancellation is reported when stop() invalidates it.
    public func speakAndWait(_ text: String, language: SupportedLanguage) async throws {
        try await speakAndWait(text, language: language, playbackStart: nil)
    }

    func speakAndWait(
        _ text: String,
        language: SupportedLanguage,
        playbackStart: SpeechPlaybackStartCompletion?
    ) async throws {
        let completion = SpeechPlaybackCompletion()
        try await speakInternal(
            text,
            language: language,
            playbackStart: playbackStart,
            playbackCompletion: completion
        )
        try await completion.wait()
    }

    private func speakInternal(
        _ text: String,
        language: SupportedLanguage,
        playbackStart: SpeechPlaybackStartCompletion?,
        playbackCompletion: SpeechPlaybackCompletion?
    ) async throws {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            logState("playback rejected: empty text")
            throw TextToSpeechError.emptyText
        }

        let startupCompletion = TextToSpeechRoute.primary(for: language) == .supertonic3
            ? SpeechStartupCompletion()
            : nil
        let request = Self.makePlaybackRequest(
            text: trimmed,
            language: language,
            preferences: preferences,
            startupCompletion: startupCompletion,
            playbackStart: playbackStart,
            playbackCompletion: playbackCompletion
        )
        logState("playback requested: language=\(language.code), characters=\(trimmed.count)")

        if TextToSpeechRoute.primary(for: language) == .apple {
            try validateAppleVoice(for: language)
        }

        if currentPlaybackToken != nil {
            enqueuePendingPlayback(request)
            stopCurrentForReplacement()
            if let startupCompletion {
                try await startupCompletion.wait()
            }
            return
        }

        let token = playbackPolicy.begin()
        currentPlaybackToken = token
        currentRequest = request
        currentRoute = TextToSpeechRoute.primary(for: language)
        switch TextToSpeechRoute.primary(for: language) {
        case .apple:
            do {
                try startApplePlayback(request, token: token)
            } catch {
                currentPlaybackToken = nil
                currentRequest = nil
                currentRoute = nil
                throw error
            }
        case .supertonic3:
            startSupertonicPlayback(request, token: token)
        }
        if let startupCompletion {
            try await startupCompletion.wait()
        }
    }

    /// Runs one discarded inference using only cached Supertonic resources.
    /// It neither creates a player nor activates an audio session.
    @discardableResult
    public func prewarmSupertonicIfCached(language: SupportedLanguage) async -> Bool {
        guard let supertonic,
              let languageCode = TextToSpeechRoute.supertonicLanguage(for: language)
        else { return false }
        let text = language.speechPreviewText ?? ""
        do {
            return try await supertonic.prewarmInferenceIfCached(
                text: text,
                language: languageCode,
                voice: preferences.speechVoicePreference
            )
        } catch {
            logState("cached Supertonic prewarm failed: \(error)")
            return false
        }
    }

    public func stop() {
        logState("stop requested")
        playbackPolicy.stop()
        clearPendingPlayback()
        currentRequest?.startupCompletion?.succeed()
        currentRequest?.playbackCompletion?.fail(TextToSpeechError.playbackStopped)
        supertonicTask?.cancel()
        supertonicTask = nil
        currentPlaybackToken = nil
        currentUtterance = nil
        currentRequest = nil
        currentRoute = nil
        let stoppedSpeech = synthesizer.stopSpeaking(at: .immediate)
        currentAudioPlayer?.stop()
        currentAudioPlayer = nil
        releaseSupertonicPlaybackAudioSessionIfNeeded()
        logState("stop completed: stopSpeaking=\(stoppedSpeech)")
    }

    nonisolated public func speechSynthesizer(
        _ synthesizer: AVSpeechSynthesizer,
        didStart utterance: AVSpeechUtterance
    ) {
        Task { @MainActor [weak self] in
            guard let self else { return }
            self.logState("delegate didStart", utterance: utterance)
            guard self.currentUtterance === utterance,
                  let token = self.currentPlaybackToken,
                  self.playbackPolicy.isCurrent(token) else { return }
            self.currentRequest?.playbackStart?.succeed()
        }
    }

    nonisolated public func speechSynthesizer(
        _ synthesizer: AVSpeechSynthesizer,
        didFinish utterance: AVSpeechUtterance
    ) {
        Task { @MainActor [weak self] in
            self?.finishSpeechPlayback(utterance, event: "didFinish")
        }
    }

    nonisolated public func speechSynthesizer(
        _ synthesizer: AVSpeechSynthesizer,
        didCancel utterance: AVSpeechUtterance
    ) {
        Task { @MainActor [weak self] in
            self?.finishSpeechPlayback(utterance, event: "didCancel")
        }
    }

    nonisolated public func audioPlayerDidFinishPlaying(
        _ player: AVAudioPlayer,
        successfully flag: Bool
    ) {
        Task { @MainActor [weak self] in
            self?.finishAudioPlayback(
                player,
                event: flag ? "didFinish" : "didNotFinish"
            )
        }
    }

    nonisolated public func audioPlayerDecodeErrorDidOccur(
        _ player: AVAudioPlayer,
        error: Error?
    ) {
        Task { @MainActor [weak self] in
            self?.finishAudioPlayback(player, event: "decodeError", error: error)
        }
    }

    private func startSupertonicPlayback(_ request: SpeechPlaybackRequest, token: UInt) {
        guard let supertonic else {
            failSupertonicGeneration(
                request: request,
                token: token,
                error: SupertonicTTSError.unavailable
            )
            return
        }
        currentRequest = request
        currentRoute = .supertonic3
        logState("Supertonic generation started: token=\(token)")
        supertonicTask = Task { [weak self] in
            guard let self else { return }
            do {
                guard let language = TextToSpeechRoute.supertonicLanguage(for: request.language) else {
                    throw SupertonicTTSError.unavailable
                }
                let audioData = try await supertonic.synthesize(
                    text: request.text,
                    language: language,
                    voice: request.voice
                )
                guard !Task.isCancelled else { return }
                self.finishSupertonicGeneration(
                    audioData,
                    request: request,
                    token: token
                )
            } catch {
                guard !Task.isCancelled else { return }
                self.failSupertonicGeneration(request: request, token: token, error: error)
            }
        }
    }

    private func finishSupertonicGeneration(
        _ data: Data,
        request: SpeechPlaybackRequest,
        token: UInt
    ) {
        guard playbackPolicy.isCurrent(token), currentPlaybackToken == token else {
            logState("Supertonic generation ignored: stale token=\(token)")
            return
        }
        supertonicTask = nil
        do {
            let player = try AVAudioPlayer(data: data)
            player.delegate = self
            supertonicAudioSessionRestoreState = try Self.activateSupertonicPlaybackAudioSession()
            currentAudioPlayer = player
            guard player.play() else {
                throw TextToSpeechError.voiceUnavailable(request.language.code)
            }
            logState("Supertonic audio playback started: token=\(token)")
            request.playbackStart?.succeed()
            request.startupCompletion?.succeed()
        } catch {
            currentAudioPlayer?.stop()
            currentAudioPlayer = nil
            failSupertonicGeneration(request: request, token: token, error: error)
        }
    }

    private func failSupertonicGeneration(
        request: SpeechPlaybackRequest,
        token: UInt,
        error: Error
    ) {
        guard playbackPolicy.isCurrent(token), currentPlaybackToken == token else {
            logState("Supertonic failure ignored: stale token=\(token)")
            return
        }
        supertonicTask = nil
        currentAudioPlayer?.stop()
        currentAudioPlayer = nil
        releaseSupertonicPlaybackAudioSessionIfNeeded()
        logState("Supertonic failed; falling back to Apple: \(error)")
        guard TextToSpeechRoute.afterSupertonicFailure(
            language: request.language,
            requestIsCurrent: true
        ) == .apple else {
            request.startupCompletion?.succeed()
            request.playbackCompletion?.fail(error)
            currentPlaybackToken = nil
            startNextPendingPlayback()
            return
        }

        do {
            try startApplePlayback(request, token: token)
        } catch {
            request.startupCompletion?.fail(error)
            request.playbackCompletion?.fail(error)
            currentPlaybackToken = nil
            currentRequest = nil
            currentRoute = nil
            startNextPendingPlayback()
        }
    }

    private func startApplePlayback(_ request: SpeechPlaybackRequest, token: UInt) throws {
        guard let voice = Self.voiceLocaleCandidates(for: request.language).lazy.compactMap({
            AVSpeechSynthesisVoice(language: $0)
        }).first else {
            logState("playback rejected: voice unavailable for \(request.language.code)")
            throw TextToSpeechError.voiceUnavailable(request.language.code)
        }

        let utterance = AVSpeechUtterance(string: request.text)
        utterance.voice = voice
        currentPlaybackToken = token
        currentRequest = request
        currentRoute = .apple
        currentUtterance = utterance
        logState("synthesizer speak called: token=\(token)", utterance: utterance)
        synthesizer.speak(utterance)
        request.startupCompletion?.succeed()
        logState("synthesizer speak returned: token=\(token)", utterance: utterance)
    }

    private func stopCurrentForReplacement() {
        currentRequest?.startupCompletion?.succeed()
        currentRequest?.playbackCompletion?.fail(TextToSpeechError.playbackStopped)
        supertonicTask?.cancel()
        supertonicTask = nil

        if let player = currentAudioPlayer {
            currentAudioPlayer = nil
            player.stop()
            finishCurrentPlayback(event: "audioCancelled")
            return
        }

        if currentUtterance != nil {
            let stopped = synthesizer.stopSpeaking(at: .immediate)
            logState("playback queued: stopSpeaking=\(stopped)")
            if !stopped {
                finishCurrentPlayback(event: "stopWithoutCallback")
            }
            return
        }

        playbackPolicy.stop()
        currentPlaybackToken = nil
        startNextPendingPlayback()
    }

    private func finishSpeechPlayback(_ utterance: AVSpeechUtterance, event: String) {
        logState("delegate \(event)", utterance: utterance)
        guard currentUtterance === utterance,
              let token = currentPlaybackToken,
              playbackPolicy.isCurrent(token) else {
            logState("delegate \(event) ignored: callback does not match current playback", utterance: utterance)
            return
        }
        finishCurrentPlayback(event: event)
    }

    private func finishAudioPlayback(
        _ player: AVAudioPlayer,
        event: String,
        error: Error? = nil
    ) {
        logState("audio delegate \(event)")
        guard currentAudioPlayer === player else {
            logState("audio delegate \(event) ignored: callback does not match current playback")
            return
        }
        currentAudioPlayer = nil
        if (event == "decodeError" || event == "didNotFinish"),
           currentRoute == .supertonic3,
           let request = currentRequest,
           let token = currentPlaybackToken {
            failSupertonicGeneration(
                request: request,
                token: token,
                error: error ?? SupertonicTTSError.unavailable
            )
            return
        }
        finishCurrentPlayback(event: "audio\(event)")
    }

    private func finishCurrentPlayback(event: String) {
        guard let token = currentPlaybackToken, playbackPolicy.isCurrent(token) else {
            return
        }
        currentRequest?.playbackCompletion?.succeed()
        currentUtterance = nil
        currentAudioPlayer = nil
        releaseSupertonicPlaybackAudioSessionIfNeeded()
        currentPlaybackToken = nil
        currentRequest = nil
        currentRoute = nil
        logState("playback cleared after \(event)")
        startNextPendingPlayback()
    }

    private func startNextPendingPlayback() {
        guard currentPlaybackToken == nil,
              let pending = pendingPlayback.takePending() else { return }
        let token = playbackPolicy.begin()
        currentPlaybackToken = token
        currentRequest = pending
        currentRoute = TextToSpeechRoute.primary(for: pending.language)
        switch TextToSpeechRoute.primary(for: pending.language) {
        case .apple:
            do {
                try startApplePlayback(pending, token: token)
            } catch {
                pending.playbackCompletion?.fail(error)
                currentPlaybackToken = nil
                currentRequest = nil
                currentRoute = nil
                startNextPendingPlayback()
            }
        case .supertonic3:
            startSupertonicPlayback(pending, token: token)
        }
    }

    private func enqueuePendingPlayback(_ request: SpeechPlaybackRequest) {
        if let replaced = pendingPlayback.takePending() {
            replaced.startupCompletion?.succeed()
            replaced.playbackCompletion?.fail(TextToSpeechError.playbackStopped)
        }
        pendingPlayback.enqueue(request)
    }

    private func clearPendingPlayback() {
        if let pending = pendingPlayback.takePending() {
            pending.startupCompletion?.succeed()
            pending.playbackCompletion?.fail(TextToSpeechError.playbackStopped)
        }
    }

    static func activateSupertonicPlaybackAudioSession(
        _ audioSession: AVAudioSession = .sharedInstance()
    ) throws -> SupertonicPlaybackAudioSessionState {
        let restoreState = SupertonicPlaybackAudioSessionState(
            category: audioSession.category,
            mode: audioSession.mode,
            options: audioSession.categoryOptions
        )
        do {
            try audioSession.setCategory(.playback, mode: .spokenAudio, options: .duckOthers)
            try audioSession.setActive(true)
            return restoreState
        } catch {
            try? audioSession.setActive(false, options: .notifyOthersOnDeactivation)
            try? audioSession.setCategory(
                restoreState.category,
                mode: restoreState.mode,
                options: restoreState.options
            )
            throw error
        }
    }

    static func deactivateSupertonicPlaybackAudioSession(
        _ audioSession: AVAudioSession = .sharedInstance(),
        restoring restoreState: SupertonicPlaybackAudioSessionState
    ) {
        try? audioSession.setActive(false, options: .notifyOthersOnDeactivation)
        try? audioSession.setCategory(
            restoreState.category,
            mode: restoreState.mode,
            options: restoreState.options
        )
    }

    private func releaseSupertonicPlaybackAudioSessionIfNeeded() {
        guard let restoreState = supertonicAudioSessionRestoreState else { return }
        supertonicAudioSessionRestoreState = nil
        Self.deactivateSupertonicPlaybackAudioSession(restoring: restoreState)
    }

    private func validateAppleVoice(for language: SupportedLanguage) throws {
        guard Self.voiceLocaleCandidates(for: language).contains(where: {
            AVSpeechSynthesisVoice(language: $0) != nil
        }) else {
            logState("playback rejected: voice unavailable for \(language.code)")
            throw TextToSpeechError.voiceUnavailable(language.code)
        }
    }

    private func logState(_ event: String, utterance: AVSpeechUtterance? = nil) {
        let utteranceKind = utterance == nil ? "none" : "playback"
        Self.diagnosticLogger.notice(
            "\(event, privacy: .public); utterance=\(utteranceKind, privacy: .public), current=\(self.currentPlaybackToken != nil, privacy: .public), pending=\(self.pendingPlayback.hasPending, privacy: .public), synthesizerSpeaking=\(self.synthesizer.isSpeaking, privacy: .public), audioPlaying=\(self.currentAudioPlayer?.isPlaying == true, privacy: .public)"
        )
    }

    public static func voiceLocaleCandidates(for language: SupportedLanguage) -> [String] {
        [language.code, language.baseLanguageCode]
    }

    public static func selectVoiceLocale(language: SupportedLanguage, availableLocales: [String]) throws -> String {
        let canonical = language.code.lowercased()
        if let exact = availableLocales.first(where: { $0.lowercased() == canonical }) {
            return exact
        }
        let base = language.baseLanguageCode.lowercased()
        if availableLocales.contains(where: {
            let locale = $0.lowercased()
            return locale == base || locale.split(separator: "-").first.map(String.init) == base
        }) {
            return language.baseLanguageCode
        }
        throw TextToSpeechError.voiceUnavailable(language.code)
    }
}
