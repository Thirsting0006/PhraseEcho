import AVFAudio
import Foundation
import OSLog
import Speech

/// Apple Speech session with an iOS 26 on-device path and an iOS 18–25
/// SFSpeechRecognizer fallback. Every start owns exactly one token so
/// callbacks from a stopped or replaced task cannot escape.
@MainActor
public final class SpeechRecognitionService {
    public typealias TranscriptHandler = @MainActor (SpeechTranscriptEvent) -> Void
    public typealias FailureHandler = @MainActor (Error) -> Void
    public typealias AudioCaptureStartedHandler = @MainActor (TimeInterval) -> Void

    static let preparationLogger = Logger(
        subsystem: "com.thirsting0006.phraseecho",
        category: "SpeechPreparation"
    )

    /// Only installation/download work is presented as model preparation.
    public internal(set) var modelPreparationLanguage: SupportedLanguage? {
        didSet {
            guard oldValue != modelPreparationLanguage else { return }
            onModelPreparationChanged?(modelPreparationLanguage)
        }
    }
    public var onModelPreparationChanged: ((SupportedLanguage?) -> Void)?
    /// Queried only when a reservation must be released; absence must fail closed.
    public var loadProtectedLanguageCodes: (() async throws -> Set<String>)?

    private var audioEngine = AVAudioEngine()
    private var recognitionRequest: SFSpeechAudioBufferRecognitionRequest?
    private var recognitionTask: SFSpeechRecognitionTask?
    internal var recognizer: SFSpeechRecognizer?
    private var inputTapInstalled = false
    internal var sessionToken: UUID?
    internal var preparedLanguage: SupportedLanguage?
    private var enginePrepared = false
    internal var modernPreparedLanguage: SupportedLanguage?
    internal var modernPreparedResources: AnyObject?
    internal var modernPreparationTask: Task<Bool, Error>?
    internal var modernPreparationTaskLanguage: SupportedLanguage?
    internal var modernPreparationGeneration = 0
    internal var modernPreparationRequiredDownload = false
    internal var modernSession: AnyObject?
    internal let modernCleanupBarrier = SpeechAnalyzerCleanupBarrier()

    #if DEBUG
    /// Aggregate timing only: never retains audio samples or transcription text.
    private final class CaptureDiagnostics: @unchecked Sendable {
        private let lock = NSLock()
        private var buffers = 0
        private var seconds = 0.0
        private var lastArrival: TimeInterval?
        private var largestGap = 0.0

        nonisolated func record(frames: AVAudioFrameCount, sampleRate: Double) {
            let now = ProcessInfo.processInfo.systemUptime
            lock.lock()
            defer { lock.unlock() }
            buffers += 1
            if sampleRate > 0 { seconds += Double(frames) / sampleRate }
            if let lastArrival { largestGap = max(largestGap, now - lastArrival) }
            lastArrival = now
        }

        nonisolated func summary() -> String {
            lock.lock()
            defer { lock.unlock() }
            return "buffers=\(buffers), audio_seconds=\(seconds), max_gap_ms=\(largestGap * 1000)"
        }
    }
    private var captureDiagnostics: CaptureDiagnostics?
    #endif

    public init() {}

    public static func localeIdentifier(for language: SupportedLanguage) -> String {
        language.code
    }

    public static func requestMode(supportsOnDeviceRecognition: Bool) -> RequestMode {
        supportsOnDeviceRecognition ? .onDevice : .network
    }

    public static func recognizerLocaleMatches(requestedBase: String, actualIdentifier: String) -> Bool {
        let actualBase = Locale(identifier: actualIdentifier).language.languageCode?.identifier
        return actualBase?.lowercased() == requestedBase.lowercased()
    }

    static func isNetworkError(_ error: Error) -> Bool {
        let nsError = error as NSError
        if nsError.domain == NSURLErrorDomain {
            return true
        }
        if let underlyingError = nsError.userInfo[NSUnderlyingErrorKey] as? Error {
            return isNetworkError(underlyingError)
        }
        return false
    }

    static func recognitionError(
        _ error: Error,
        language: SupportedLanguage? = nil
    ) -> SpeechRecognitionServiceError {
        if let speechError = error as? SpeechRecognitionServiceError {
            return speechError
        }
        if isNetworkError(error) {
            return .recognitionNetworkUnavailable
        }
        let nsError = error as NSError
        let underlying = nsError.userInfo[NSUnderlyingErrorKey] as? NSError
        let detail = nsError.localizedDescription.lowercased()
        let reportsNoSpeech = detail.contains("no speech") && detail.contains("detect")
        preparationLogger.error(
            "recognition failure: language=\(language?.code ?? "unknown", privacy: .public), domain=\(nsError.domain, privacy: .public), code=\(nsError.code, privacy: .public), reportsNoSpeech=\(reportsNoSpeech, privacy: .public), underlyingDomain=\(underlying?.domain ?? "none", privacy: .public), underlyingCode=\(underlying?.code ?? 0, privacy: .public)"
        )
        if nsError.domain == NSCocoaErrorDomain, nsError.code == 4_099 {
            return .speechServiceConnectionFailed
        }
        if nsError.domain == SFSpeechErrorDomain {
            if nsError.code == SFSpeechError.Code.internalServiceError.rawValue {
                return .speechServiceConnectionFailed
            }
            if #available(iOS 26.0, *) {
                if nsError.code == SFSpeechError.Code.insufficientResources.rawValue {
                    return .speechResourcesBusy
                }
                if nsError.code == SFSpeechError.Code.noModel.rawValue, let language {
                    return .speechModelInstallationFailed(language.displayName)
                }
            }
        }
        return .recognitionFailed(nsError.localizedDescription)
    }

    nonisolated static func preparationMatches(
        language: SupportedLanguage,
        generation: Int,
        currentLanguage: SupportedLanguage?,
        currentGeneration: Int
    ) -> Bool {
        language == currentLanguage && generation == currentGeneration
    }

    public var requiresPreparedRecognition: Bool {
        if #available(iOS 26.0, *) {
            return true
        }
        return false
    }

    /// Requests permissions and prepares model resources. The temporary
    /// analyzer is closed before returning; microphone capture starts on press.
    public func prewarm(
        language: SupportedLanguage
    ) async throws -> SpeechPreparationOutcome {
        let requestedPermission = try await ensurePermissions()
        guard !Task.isCancelled else { throw CancellationError() }
        try await prepareAuthorizedResources(
            language: language
        )
        return requestedPermission || modernPreparationRequiredDownload
            ? .requiresNewPress
            : .readyForCurrentPress
    }

    /// Starts preparation only when both permissions were granted previously.
    /// This method never presents either system permission prompt.
    @discardableResult
    public func prewarmIfAlreadyAuthorized(
        language: SupportedLanguage
    ) async throws -> Bool {
        guard SFSpeechRecognizer.authorizationStatus() == .authorized,
              AVAudioApplication.shared.recordPermission == .granted
        else { return false }
        try await prepareAuthorizedResources(
            language: language
        )
        return true
    }

    private func prepareAuthorizedResources(
        language: SupportedLanguage
    ) async throws {
        guard !Task.isCancelled else { return }
        if #available(iOS 26.0, *) {
            if try await prepareModernResourcesIfAvailable(
                language: language
            ) {
                enginePrepared = false
            } else {
                clearModernResources()
                try await prepareRecognizer(language: language)
                try prepareAudioEngine()
            }
        } else {
            try await prepareRecognizer(language: language)
            try prepareAudioEngine()
        }
    }

    public func start(
        language: SupportedLanguage,
        onTranscript: @escaping TranscriptHandler,
        onFailure: @escaping FailureHandler,
        onAudioCaptureStarted: @escaping AudioCaptureStartedHandler = { _ in }
    ) async throws {
        if sessionToken != nil || recognitionTask != nil || inputTapInstalled {
            cancelActiveSession()
        }
        let token = UUID()
        sessionToken = token
        #if DEBUG
        captureDiagnostics = nil
        Self.preparationLogger.info("capture begin: id=\(token.uuidString, privacy: .public), language=\(language.code, privacy: .public)")
        #endif

        do {
            await modernCleanupBarrier.waitForCleanup()
            guard sessionToken == token else { return }
            _ = try await ensurePermissions()
            guard sessionToken == token else { return }

            if #available(iOS 26.0, *) {
                if try await prepareModernResourcesIfAvailable(
                    language: language
                ) {
                    guard sessionToken == token else { return }
                    try activateRecordingAudioSession()
                    try await startModernRecognition(
                        language: language,
                        token: token,
                        onTranscript: onTranscript,
                        onFailure: onFailure,
                        onAudioCaptureStarted: onAudioCaptureStarted
                    )
                    return
                }
                clearModernResources()
            }

            if preparedLanguage != language || !enginePrepared || recognizer == nil {
                try await prepareRecognizer(language: language)
                try prepareAudioEngine()
            }
            guard sessionToken == token else { return }
            guard let recognizer else {
                throw SpeechRecognitionServiceError.recognizerNotSupported(language.displayName)
            }
            guard recognizer.isAvailable else {
                throw SpeechRecognitionServiceError.recognizerUnavailable(language.displayName)
            }

            let request = SFSpeechAudioBufferRecognitionRequest()
            request.shouldReportPartialResults = true
            request.requiresOnDeviceRecognition = Self.requestMode(
                supportsOnDeviceRecognition: recognizer.supportsOnDeviceRecognition
            ) == .onDevice
            recognitionRequest = request

            #if DEBUG
            Self.preparationLogger.info(
                "legacy recognition start: language=\(language.code, privacy: .public), available=\(recognizer.isAvailable, privacy: .public), supportsOnDevice=\(recognizer.supportsOnDeviceRecognition, privacy: .public), requiresOnDevice=\(request.requiresOnDeviceRecognition, privacy: .public)"
            )
            #endif

            try activateRecordingAudioSession()

            // Keep recognition resources cached, but do not carry a stopped
            // input graph across audio-session deactivation and reactivation.
            audioEngine = AVAudioEngine()
            let inputNode = audioEngine.inputNode
            let format = inputNode.outputFormat(forBus: 0)
            guard format.sampleRate > 0, format.channelCount > 0 else {
                throw SpeechRecognitionServiceError.audioStartFailed("麦克风没有可用的音频格式")
            }
            let firstAudioFrameLatch = FirstAudioFrameLatch()
            #if DEBUG
            let diagnostics = CaptureDiagnostics()
            captureDiagnostics = diagnostics
            #endif
            inputNode.installTap(onBus: 0, bufferSize: 1_024, format: format) { buffer, _ in
                request.append(buffer)
                #if DEBUG
                diagnostics.record(frames: buffer.frameLength, sampleRate: buffer.format.sampleRate)
                #endif
                guard buffer.frameLength > 0, firstAudioFrameLatch.claim() else { return }
                let firstAudioFrameAt = ProcessInfo.processInfo.systemUptime
                Task { @MainActor [weak self] in
                    guard let self, self.sessionToken == token else { return }
                    onAudioCaptureStarted(firstAudioFrameAt)
                }
            }
            inputTapInstalled = true

            recognitionTask = recognizer.recognitionTask(with: request) { [weak self] result, error in
                Task { @MainActor in
                    #if DEBUG
                    Self.preparationLogger.info("capture callback: id=\(token.uuidString, privacy: .public), current=\(self?.sessionToken == token, privacy: .public), result=\(result != nil, privacy: .public), final=\(result?.isFinal ?? false, privacy: .public), hasText=\(!(result?.bestTranscription.formattedString.isEmpty ?? true), privacy: .public), error=\(error != nil, privacy: .public), \(diagnostics.summary(), privacy: .public)")
                    #endif
                    guard let self, self.sessionToken == token else { return }
                    if let result {
                        let transcript = result.bestTranscription.formattedString
                        onTranscript(result.isFinal ? .sessionFinal(transcript) : .live(transcript))
                        if result.isFinal {
                            self.completeActiveSession()
                            return
                        }
                    }
                    if let error {
                        onFailure(Self.recognitionError(error, language: language))
                        self.cancelActiveSession()
                    }
                }
            }

            audioEngine.prepare()
            try audioEngine.start()
            enginePrepared = false
        } catch let error as SpeechRecognitionServiceError {
            cancelActiveSession()
            throw error
        } catch {
            cancelActiveSession()
            throw SpeechRecognitionServiceError.audioStartFailed(error.localizedDescription)
        }
    }

    public func stop() {
        #if DEBUG
        Self.preparationLogger.info("capture stop: id=\(self.sessionToken?.uuidString ?? "none", privacy: .public), taskState=\(self.recognitionTask?.state.rawValue ?? -1, privacy: .public), \(self.captureDiagnostics?.summary() ?? "modern", privacy: .public)")
        #endif
        guard sessionToken != nil else { return }
        if #available(iOS 26.0, *), let modernSession = modernSession as? ModernSpeechSession {
            let token = sessionToken
            let cleanupTask = modernSession.stop()
            modernCleanupBarrier.track(cleanupTask)
            Task { @MainActor [weak self, weak modernSession] in
                await cleanupTask.value
                guard let self, let modernSession,
                      self.modernSession === modernSession
                else { return }
                self.modernSession = nil
                if self.sessionToken == token {
                    self.sessionToken = nil
                }
            }
            deactivateRecordingAudioSession()
            return
        }
        stopAudioCapture()
        recognitionTask?.finish()
        #if DEBUG
        Self.preparationLogger.info("capture finish requested: id=\(self.sessionToken?.uuidString ?? "none", privacy: .public), taskState=\(self.recognitionTask?.state.rawValue ?? -1, privacy: .public), \(self.captureDiagnostics?.summary() ?? "none", privacy: .public)")
        #endif
        settleAudioSessionAfterCapture()
    }

    public func cancel() {
        cancelActiveSession()
    }

    private func ensurePermissions() async throws -> Bool {
        let requestedSpeechPermission = SFSpeechRecognizer.authorizationStatus() == .notDetermined
        let speechAuthorization: SFSpeechRecognizerAuthorizationStatus
        switch SFSpeechRecognizer.authorizationStatus() {
        case .notDetermined:
            speechAuthorization = await requestSpeechAuthorization()
        case let current:
            speechAuthorization = current
        }

        switch speechAuthorization {
        case .authorized:
            break
        case .denied:
            throw SpeechRecognitionServiceError.speechPermissionDenied
        case .restricted:
            throw SpeechRecognitionServiceError.speechPermissionRestricted
        case .notDetermined:
            throw SpeechRecognitionServiceError.speechPermissionUnavailable
        @unknown default:
            throw SpeechRecognitionServiceError.speechPermissionUnavailable
        }

        let requestedMicrophonePermission = AVAudioApplication.shared.recordPermission == .undetermined
        let microphoneGranted: Bool
        switch AVAudioApplication.shared.recordPermission {
        case .granted:
            microphoneGranted = true
        case .denied:
            microphoneGranted = false
        case .undetermined:
            microphoneGranted = await requestMicrophonePermission()
        @unknown default:
            microphoneGranted = false
        }
        guard microphoneGranted else {
            throw SpeechRecognitionServiceError.microphonePermissionDenied
        }
        return requestedSpeechPermission || requestedMicrophonePermission
    }

    private func prepareRecognizer(language: SupportedLanguage) async throws {
        if preparedLanguage == language, let recognizer {
            try await waitForRecognizerAvailability(recognizer, language: language)
            return
        }

        let requestedLocale = Self.localeIdentifier(for: language)
        guard let recognizer = SFSpeechRecognizer(locale: Locale(identifier: requestedLocale)) else {
            throw SpeechRecognitionServiceError.recognizerNotSupported(language.displayName)
        }
        guard Self.recognizerLocaleMatches(
            requestedBase: language.baseLanguageCode,
            actualIdentifier: recognizer.locale.identifier
        ) else {
            throw SpeechRecognitionServiceError.recognizerLanguageMismatch(
                requested: requestedLocale,
                actual: recognizer.locale.identifier
            )
        }
        try await waitForRecognizerAvailability(recognizer, language: language)
        self.recognizer = recognizer
        preparedLanguage = language
    }

    private func waitForRecognizerAvailability(
        _ recognizer: SFSpeechRecognizer,
        language: SupportedLanguage
    ) async throws {
        for attempt in 0..<3 {
            if recognizer.isAvailable {
                return
            }
            if attempt < 2 {
                try await Task.sleep(for: .milliseconds(300))
            }
        }
        throw SpeechRecognitionServiceError.recognizerUnavailable(language.displayName)
    }

    private func prepareAudioEngine() throws {
        guard !audioEngine.isRunning else { return }
        let audioSession = AVAudioSession.sharedInstance()
        try audioSession.setCategory(.record, mode: .measurement, options: .duckOthers)
        let format = audioEngine.inputNode.outputFormat(forBus: 0)
        guard format.sampleRate > 0, format.channelCount > 0 else {
            throw SpeechRecognitionServiceError.audioStartFailed("麦克风没有可用的音频格式")
        }
        audioEngine.prepare()
        enginePrepared = true
    }

    private func activateRecordingAudioSession() throws {
        let audioSession = AVAudioSession.sharedInstance()
        try audioSession.setCategory(.record, mode: .measurement, options: .duckOthers)
        try audioSession.setActive(true, options: .notifyOthersOnDeactivation)
    }

    private func deactivateRecordingAudioSession() {
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }

    private func requestSpeechAuthorization() async -> SFSpeechRecognizerAuthorizationStatus {
        await withCheckedContinuation { continuation in
            SFSpeechRecognizer.requestAuthorization { status in
                Task { @MainActor in
                    continuation.resume(returning: status)
                }
            }
        }
    }

    private func requestMicrophonePermission() async -> Bool {
        await withCheckedContinuation { continuation in
            AVAudioApplication.requestRecordPermission { granted in
                Task { @MainActor in
                    continuation.resume(returning: granted)
                }
            }
        }
    }

    internal func cancelActiveSession() {
        #if DEBUG
        Self.preparationLogger.info("capture cancel: id=\(self.sessionToken?.uuidString ?? "none", privacy: .public)")
        #endif
        let usedModernRecognizer: Bool
        if #available(iOS 26.0, *) {
            usedModernRecognizer = modernSession is ModernSpeechSession
        } else {
            usedModernRecognizer = false
        }
        sessionToken = nil
        if #available(iOS 26.0, *) {
            if let session = modernSession as? ModernSpeechSession {
                modernCleanupBarrier.track(session.cancel())
            }
            modernSession = nil
        }
        recognitionTask?.cancel()
        recognitionTask = nil
        stopAudioCapture()
        recognitionRequest = nil
        settleAudioSessionAfterCapture(usedModernRecognizer: usedModernRecognizer)
    }

    private func completeActiveSession() {
        sessionToken = nil
        recognitionTask = nil
        stopAudioCapture()
        recognitionRequest = nil
        settleAudioSessionAfterCapture()
    }

    private func settleAudioSessionAfterCapture(usedModernRecognizer: Bool = false) {
        guard preparedLanguage != nil, AVAudioApplication.shared.recordPermission == .granted else { return }
        if usedModernRecognizer {
            deactivateRecordingAudioSession()
            return
        }
        try? prepareAudioEngine()
        deactivateRecordingAudioSession()
    }

    private func stopAudioCapture() {
        if audioEngine.isRunning {
            audioEngine.stop()
        }
        if inputTapInstalled {
            audioEngine.inputNode.removeTap(onBus: 0)
            inputTapInstalled = false
        }
        recognitionRequest?.endAudio()
    }
}
