import AVFAudio
import Foundation
import OSLog
import Speech

extension SpeechRecognitionService {
    @available(iOS 26.0, *)
    @MainActor
    final class ModernSpeechResources {
        let locale: Locale
        let analyzerFormat: AVAudioFormat?

        init(
            locale: Locale,
            analyzerFormat: AVAudioFormat?
        ) {
            self.locale = locale
            self.analyzerFormat = analyzerFormat
        }
    }

    @available(iOS 26.0, *)
    @MainActor
    final class ModernSpeechSession {
        private let transcriber: SpeechTranscriber
        private let analyzer: SpeechAnalyzer
        private let language: SupportedLanguage
        private let preparedAnalyzerFormat: AVAudioFormat?
        private let audioEngine = AVAudioEngine()
        private var inputContinuation: AsyncStream<AnalyzerInput>.Continuation?
        private var resultTask: Task<Void, Never>?
        private var inputTapInstalled = false
        private var isFinishing = false
        private var isCancelled = false
        private var finishTask: Task<Void, Never>?
        private var transcript = SpeechTranscriptAccumulator()
        private var onTranscript: TranscriptHandler?

        init(resources: ModernSpeechResources, language: SupportedLanguage) {
            let transcriber = SpeechTranscriber(
                locale: resources.locale,
                preset: .progressiveTranscription
            )
            self.transcriber = transcriber
            analyzer = SpeechAnalyzer(
                modules: [transcriber],
                options: SpeechRecognitionService.modernAnalyzerOptions
            )
            self.language = language
            preparedAnalyzerFormat = resources.analyzerFormat
        }

        func start(
            onTranscript: @escaping TranscriptHandler,
            onFailure: @escaping FailureHandler,
            onAudioCaptureStarted: @escaping AudioCaptureStartedHandler
        ) async throws {
            isFinishing = false
            isCancelled = false
            finishTask = nil
            transcript = SpeechTranscriptAccumulator()
            self.onTranscript = onTranscript

            let inputNode = audioEngine.inputNode
            let sourceFormat = inputNode.outputFormat(forBus: 0)
            guard sourceFormat.sampleRate > 0, sourceFormat.channelCount > 0 else {
                throw SpeechRecognitionServiceError.audioStartFailed("麦克风没有可用的音频格式")
            }

            let analyzerFormat = preparedAnalyzerFormat ?? sourceFormat
            let inputContinuation = try await SpeechRecognitionService.startAnalyzerInputStream { inputSequence in
                try await analyzer.start(inputSequence: inputSequence)
            }
            self.inputContinuation = inputContinuation

            resultTask = Task { @MainActor [weak self] in
                do {
                    guard let self else { return }
                    for try await result in self.transcriber.results {
                        guard !Task.isCancelled else { return }
                        let text = String(result.text.characters)
                        onTranscript(self.transcript.consume(text: text, segmentIsFinal: result.isFinal))
                    }
                } catch {
                    guard let self, !self.isFinishing, !Task.isCancelled else { return }
                    onFailure(SpeechRecognitionService.recognitionError(error, language: self.language))
                }
            }

            let converter: AVAudioConverter?
            if sourceFormat.sampleRate == analyzerFormat.sampleRate,
               sourceFormat.channelCount == analyzerFormat.channelCount {
                converter = nil
            } else {
                converter = AVAudioConverter(from: sourceFormat, to: analyzerFormat)
                guard converter != nil else {
                    throw SpeechRecognitionServiceError.audioStartFailed("无法转换麦克风音频格式")
                }
            }

            let firstAudioFrameLatch = FirstAudioFrameLatch()
            inputNode.installTap(onBus: 0, bufferSize: 1_024, format: sourceFormat) { buffer, _ in
                let inputBuffer: AVAudioPCMBuffer
                if let converter {
                    let ratio = analyzerFormat.sampleRate / sourceFormat.sampleRate
                    let capacity = AVAudioFrameCount(ceil(Double(buffer.frameLength) * ratio)) + 1
                    guard let convertedBuffer = AVAudioPCMBuffer(
                        pcmFormat: analyzerFormat,
                        frameCapacity: capacity
                    ) else { return }

                    var conversionError: NSError?
                    var suppliedInput = false
                    let status = converter.convert(to: convertedBuffer, error: &conversionError) { _, inputStatus in
                        guard !suppliedInput else {
                            inputStatus.pointee = .noDataNow
                            return nil
                        }
                        suppliedInput = true
                        inputStatus.pointee = .haveData
                        return buffer
                    }
                    guard status != .error, conversionError == nil, convertedBuffer.frameLength > 0 else {
                        return
                    }
                    inputBuffer = convertedBuffer
                } else {
                    inputBuffer = buffer
                }

                inputContinuation.yield(
                    SpeechRecognitionService.makeContinuousAnalyzerInput(buffer: inputBuffer)
                )
                guard buffer.frameLength > 0, firstAudioFrameLatch.claim() else { return }
                let firstAudioFrameAt = ProcessInfo.processInfo.systemUptime
                Task { @MainActor in
                    onAudioCaptureStarted(firstAudioFrameAt)
                }
            }
            inputTapInstalled = true

            do {
                audioEngine.prepare()
                try audioEngine.start()
            } catch {
                _ = cancel()
                throw SpeechRecognitionServiceError.audioStartFailed(error.localizedDescription)
            }
        }

        func stop() -> Task<Void, Never> {
            if let finishTask { return finishTask }
            isFinishing = true
            stopAudioCapture()
            let task = Task { @MainActor in
                do {
                    try await analyzer.finalizeAndFinishThroughEndOfInput()
                    await resultTask?.value
                    guard !isCancelled else { return }
                    onTranscript?(transcript.finishSession())
                } catch {
                    resultTask?.cancel()
                    guard !isCancelled else { return }
                    onTranscript?(transcript.finishSession())
                }
            }
            finishTask = task
            return task
        }

        func cancel() -> Task<Void, Never> {
            if isCancelled, let finishTask { return finishTask }
            let previousFinish = finishTask
            isCancelled = true
            isFinishing = true
            stopAudioCapture()
            resultTask?.cancel()
            onTranscript = nil
            let task = Task { @MainActor in
                await analyzer.cancelAndFinishNow()
                await previousFinish?.value
            }
            finishTask = task
            return task
        }

        private func stopAudioCapture() {
            if audioEngine.isRunning {
                audioEngine.stop()
            }
            if inputTapInstalled {
                audioEngine.inputNode.removeTap(onBus: 0)
                inputTapInstalled = false
            }
            inputContinuation?.finish()
            inputContinuation = nil
        }
    }

    @available(iOS 26.0, *)
    public static func isSpeechModelReady(_ status: AssetInventory.Status) -> Bool {
        modernAssetAction(for: status) == .useModernRecognizer
    }

    @available(iOS 26.0, *)
    static func modernAssetAction(for status: AssetInventory.Status) -> ModernAssetAction {
        switch status {
        case .installed:
            .useModernRecognizer
        case .supported:
            .requestInstallation
        case .unsupported:
            .useLegacyRecognizer
        case .downloading:
            .reportUnavailable
        @unknown default:
            .reportUnavailable
        }
    }

    @available(iOS 26.0, *)
    static func makeContinuousAnalyzerInput(buffer: AVAudioPCMBuffer) -> AnalyzerInput {
        AnalyzerInput(buffer: buffer)
    }

    static func modernPreparationError(
        _ error: Error,
        language: SupportedLanguage
    ) -> SpeechRecognitionServiceError {
        let nsError = error as NSError
        preparationLogger.error(
            "speech resource preparation failed: language=\(language.code, privacy: .public), domain=\(nsError.domain, privacy: .public), code=\(nsError.code, privacy: .public), description=\(nsError.localizedDescription, privacy: .public)"
        )
        if nsError.domain == NSCocoaErrorDomain, nsError.code == 4_099 {
            return .speechServiceConnectionFailed
        }
        if nsError.domain == SFSpeechErrorDomain {
            if nsError.code == SFSpeechError.Code.internalServiceError.rawValue {
                return .speechServiceConnectionFailed
            }
            if #available(iOS 26.0, *),
               nsError.code == SFSpeechError.Code.insufficientResources.rawValue {
                return .speechResourcesBusy
            }
        }
        if isNetworkError(error) {
            return .speechModelNetworkUnavailable(language.displayName)
        }
        return .speechModelInstallationFailed(language.displayName)
    }

    @available(iOS 26.0, *)
    static func prepareAnalyzerForPrewarming(
        prepare: () async throws -> Void,
        finish: () async -> Void
    ) async throws {
        do {
            try await prepare()
        } catch {
            await finish()
            throw error
        }
        await finish()
    }

    @available(iOS 26.0, *)
    static var modernAnalyzerOptions: SpeechAnalyzer.Options {
        SpeechAnalyzer.Options(priority: .userInitiated, modelRetention: .lingering)
    }

    @available(iOS 26.0, *)
    static func startAnalyzerInputStream(
        start: (AsyncStream<AnalyzerInput>) async throws -> Void
    ) async throws -> AsyncStream<AnalyzerInput>.Continuation {
        let (inputSequence, inputContinuation) = AsyncStream<AnalyzerInput>.makeStream()
        do {
            try await start(inputSequence)
            return inputContinuation
        } catch {
            inputContinuation.finish()
            throw error
        }
    }

    @available(iOS 26.0, *)
    func prepareModernResourcesIfAvailable(
        language: SupportedLanguage
    ) async throws -> Bool {
        if modernPreparedLanguage == language,
           modernPreparedResources is ModernSpeechResources {
            modernPreparationRequiredDownload = false
            return true
        }

        if modernPreparationTaskLanguage == language, let modernPreparationTask {
            return try await modernPreparationTask.value
        }

        invalidateModernPreparation()
        // A joining caller must not erase the active task's download history.
        modernPreparationRequiredDownload = false
        modernPreparationTaskLanguage = language
        let generation = modernPreparationGeneration
        let task = Task { @MainActor [weak self] () throws -> Bool in
            guard let self else { throw CancellationError() }
            return try await self.buildModernSpeechResources(
                language: language,
                generation: generation
            )
        }
        modernPreparationTask = task

        do {
            let didPrepare = try await task.value
            if Self.preparationMatches(
                language: language,
                generation: generation,
                currentLanguage: modernPreparationTaskLanguage,
                currentGeneration: modernPreparationGeneration
            ) {
                modernPreparationTask = nil
                modernPreparationTaskLanguage = nil
            }
            return didPrepare
        } catch {
            if Self.preparationMatches(
                language: language,
                generation: generation,
                currentLanguage: modernPreparationTaskLanguage,
                currentGeneration: modernPreparationGeneration
            ) {
                modernPreparationTask = nil
                modernPreparationTaskLanguage = nil
            }
            throw error
        }
    }

    @available(iOS 26.0, *)
    private func buildModernSpeechResources(
        language: SupportedLanguage,
        generation: Int
    ) async throws -> Bool {
        defer {
            if modernPreparationGeneration == generation {
                modelPreparationLanguage = nil
            }
        }
        guard SpeechTranscriber.isAvailable else {
            return try await prepareDictationResources(language: language)
        }
        guard let locale = await SpeechTranscriber.supportedLocale(
            equivalentTo: Locale(identifier: language.code)
        ) else {
            Self.preparationLogger.info("legacy speech route: language=\(language.code, privacy: .public), reason=no modern locale")
            return try await prepareDictationResources(language: language)
        }

        let transcriber = SpeechTranscriber(locale: locale, preset: .progressiveTranscription)
        try Task.checkCancellation()
        let status = try await waitForModernAssetStatus(
            for: transcriber,
            language: language
        )
        let requiredDownload: Bool
        switch Self.modernAssetAction(for: status) {
        case .useModernRecognizer:
            requiredDownload = false
        case .requestInstallation:
            requiredDownload = true
            modelPreparationLanguage = language
            do {
                try await ensureModernAssetReservation(
                    for: locale,
                    language: language
                )
                if let installationRequest = try await AssetInventory.assetInstallationRequest(
                    supporting: [transcriber]
                ) {
                    try await installationRequest.downloadAndInstall()
                }
            } catch {
                if error is CancellationError { throw error }
                if let speechError = error as? SpeechRecognitionServiceError {
                    throw speechError
                }
                throw Self.modernPreparationError(error, language: language)
            }
        case .useLegacyRecognizer:
            return try await prepareDictationResources(language: language)
        case .reportUnavailable:
            throw SpeechRecognitionServiceError.recognizerUnavailable(language.displayName)
        }

        let finalStatus = try await waitForModernAssetStatus(
            for: transcriber,
            language: language
        )
        switch Self.modernAssetAction(for: finalStatus) {
        case .useModernRecognizer:
            break
        case .useLegacyRecognizer:
            return try await prepareDictationResources(language: language)
        case .requestInstallation:
            throw SpeechRecognitionServiceError.speechModelInstallationFailed(language.displayName)
        case .reportUnavailable:
            throw SpeechRecognitionServiceError.recognizerUnavailable(language.displayName)
        }

        let analyzer = SpeechAnalyzer(
            modules: [transcriber],
            options: Self.modernAnalyzerOptions
        )
        let analyzerFormat = await SpeechAnalyzer.bestAvailableAudioFormat(
            compatibleWith: [transcriber]
        )
        let preparationStartedAt = ProcessInfo.processInfo.systemUptime
        do {
            try await Self.prepareAnalyzerForPrewarming(
                prepare: {
                    let startedAt = ProcessInfo.processInfo.systemUptime
                    Self.preparationLogger.info(
                        "prepareToAnalyze started: language=\(language.code, privacy: .public)"
                    )
                    do {
                        try await analyzer.prepareToAnalyze(in: analyzerFormat)
                        let milliseconds = (ProcessInfo.processInfo.systemUptime - startedAt) * 1_000
                        Self.preparationLogger.info(
                            "prepareToAnalyze completed: language=\(language.code, privacy: .public), duration=\(milliseconds, privacy: .public) ms"
                        )
                    } catch {
                        let milliseconds = (ProcessInfo.processInfo.systemUptime - startedAt) * 1_000
                        Self.preparationLogger.error(
                            "prepareToAnalyze failed: language=\(language.code, privacy: .public), duration=\(milliseconds, privacy: .public) ms"
                        )
                        throw error
                    }
                },
                finish: {
                    await analyzer.cancelAndFinishNow()
                }
            )
        } catch {
            if error is CancellationError { throw error }
            throw Self.modernPreparationError(error, language: language)
        }

        guard !Task.isCancelled,
              Self.preparationMatches(
                language: language,
                generation: generation,
                currentLanguage: modernPreparationTaskLanguage,
                currentGeneration: modernPreparationGeneration
              )
        else {
            throw CancellationError()
        }

        let milliseconds = (ProcessInfo.processInfo.systemUptime - preparationStartedAt) * 1_000
        Self.preparationLogger.info(
            "speech resources ready: language=\(language.code, privacy: .public), duration=\(milliseconds, privacy: .public) ms"
        )
        modernPreparedResources = ModernSpeechResources(
            locale: locale,
            analyzerFormat: analyzerFormat
        )
        modernPreparedLanguage = language
        modernPreparationRequiredDownload = modernPreparationRequiredDownload || requiredDownload
        preparedLanguage = language
        recognizer = nil
        return true
    }

    @available(iOS 26.0, *)
    func ensureModernAssetReservation(
        for locale: Locale,
        language: SupportedLanguage,
        readReservedLocales: () async -> [Locale] = { await AssetInventory.reservedLocales },
        maximumReservedLocales: Int = AssetInventory.maximumReservedLocales,
        release: (Locale) async -> Bool = { await AssetInventory.release(reservedLocale: $0) },
        reserve: (Locale) async throws -> Bool = { try await AssetInventory.reserve(locale: $0) }
    ) async throws {
        var reservedLocales = await readReservedLocales()
        try Task.checkCancellation()
        if reservedLocales.contains(where: { Self.localeLanguageMatches($0, locale) }) {
            return
        }

        if reservedLocales.count >= maximumReservedLocales {
            guard let loadProtectedLanguageCodes else {
                throw SpeechRecognitionServiceError.speechModelReservationUnavailable(language.displayName)
            }
            let protectedLanguageCodes = try await loadProtectedLanguageCodes()
            try Task.checkCancellation()
            reservedLocales = await readReservedLocales()
            try Task.checkCancellation()
            if reservedLocales.contains(where: { Self.localeLanguageMatches($0, locale) }) { return }
            if reservedLocales.count >= maximumReservedLocales {
                guard let localeToRelease = Self.reservedLocaleToRelease(
                    for: locale,
                    reservedLocales: reservedLocales,
                    maximumReservedLocales: maximumReservedLocales,
                    protectedLanguageCodes: protectedLanguageCodes
                ) else {
                    throw SpeechRecognitionServiceError.speechModelReservationUnavailable(
                        language.displayName
                    )
                }
                let didRelease = await release(localeToRelease)
                guard didRelease else {
                    throw SpeechRecognitionServiceError.speechModelReservationUnavailable(
                        language.displayName
                    )
                }
                Self.preparationLogger.info(
                    "released reserved speech locale: locale=\(localeToRelease.identifier, privacy: .public), requested=\(locale.identifier, privacy: .public)"
                )
            }
        }

        do {
            try Task.checkCancellation()
            guard try await reserve(locale) else {
                throw SpeechRecognitionServiceError.speechModelReservationUnavailable(
                    language.displayName
                )
            }
        } catch {
            if error is CancellationError { throw error }
            if error is SpeechRecognitionServiceError { throw error }
            throw Self.modernPreparationError(error, language: language)
        }
    }

    private static func localeLanguageMatches(_ lhs: Locale, _ rhs: Locale) -> Bool {
        lhs.language.languageCode?.identifier.caseInsensitiveCompare(
            rhs.language.languageCode?.identifier ?? ""
        ) == .orderedSame
    }

    static func reservedLocaleToRelease(
        for requestedLocale: Locale,
        reservedLocales: [Locale],
        maximumReservedLocales: Int,
        protectedLanguageCodes: Set<String> = []
    ) -> Locale? {
        guard maximumReservedLocales > 0,
              reservedLocales.count >= maximumReservedLocales
        else { return nil }
        return reservedLocales.first(where: { reservedLocale in
            !localeLanguageMatches(reservedLocale, requestedLocale) &&
                !protectedLanguageCodes.contains(where: { code in
                    localeLanguageMatches(reservedLocale, Locale(identifier: code))
                })
        })
    }

    @available(iOS 26.0, *)
    private func prepareDictationResources(language: SupportedLanguage) async throws -> Bool {
        // Run inside the existing single-flight preparation task. This manages
        // the model shared with SFSpeechRecognizer, not a second recorder.
        guard let locale = await DictationTranscriber.supportedLocale(
            equivalentTo: Locale(identifier: language.code)
        ) else {
            try Task.checkCancellation()
            return false // A network-only locale has no local asset to await.
        }
        try Task.checkCancellation()
        let module = DictationTranscriber(locale: locale, preset: .progressiveShortDictation)
        let status = try await waitForModernAssetStatus(for: module, language: language)
        Self.preparationLogger.info("dictation asset: language=\(language.code, privacy: .public), status=\(String(describing: status), privacy: .public)")
        switch Self.modernAssetAction(for: status) {
        case .useModernRecognizer, .useLegacyRecognizer:
            return false
        case .reportUnavailable:
            throw SpeechRecognitionServiceError.recognizerUnavailable(language.displayName)
        case .requestInstallation:
            modelPreparationLanguage = language
            modernPreparationRequiredDownload = true
            do {
                try await ensureModernAssetReservation(for: locale, language: language)
                try Task.checkCancellation()
                if let request = try await AssetInventory.assetInstallationRequest(supporting: [module]) {
                    try Task.checkCancellation()
                    try await request.downloadAndInstall()
                }
                try Task.checkCancellation()
                let finalStatus = try await waitForModernAssetStatus(for: module, language: language)
                Self.preparationLogger.info("dictation asset after preparation: language=\(language.code, privacy: .public), status=\(String(describing: finalStatus), privacy: .public)")
                guard finalStatus == .installed else {
                    throw SpeechRecognitionServiceError.speechModelInstallationFailed(language.displayName)
                }
            } catch {
                if error is CancellationError { throw error }
                if let speechError = error as? SpeechRecognitionServiceError { throw speechError }
                throw Self.modernPreparationError(error, language: language)
            }
            return false
        }
    }

    @available(iOS 26.0, *)
    private func waitForModernAssetStatus(
        for transcriber: any SpeechModule,
        language: SupportedLanguage
    ) async throws -> AssetInventory.Status {
        try await Self.waitForAssetStatus(
            language: language,
            readStatus: { await AssetInventory.status(forModules: [transcriber]) },
            onWaiting: {
                self.modernPreparationRequiredDownload = true
                self.modelPreparationLanguage = language
            }
        )
    }

    @available(iOS 26.0, *)
    static func waitForAssetStatus(
        language: SupportedLanguage,
        readStatus: () async -> AssetInventory.Status,
        onWaiting: () -> Void,
        pause: () async throws -> Void = { try await Task.sleep(for: .milliseconds(500)) }
    ) async throws -> AssetInventory.Status {
        var status = await readStatus()
        try Task.checkCancellation()
        guard status == .downloading else { return status }
        onWaiting()

        // AssetInventory can report downloading while another preparation
        // request is completing. Give that request time to finish instead of
        // turning a valid language into a permanent "unavailable" failure.
        for _ in 0..<40 {
            try await pause()
            status = await readStatus()
            try Task.checkCancellation()
            if status != .downloading {
                return status
            }
        }
        throw SpeechRecognitionServiceError.speechModelDownloading(language.displayName)
    }

    @available(iOS 26.0, *)
    func clearModernResources() {
        if let session = modernSession as? ModernSpeechSession {
            modernCleanupBarrier.track(session.cancel())
        }
        modernSession = nil
        invalidateModernPreparation()
    }

    @available(iOS 26.0, *)
    func invalidateModernPreparation() {
        modernPreparationGeneration += 1
        modelPreparationLanguage = nil
        modernPreparationTask?.cancel()
        modernPreparationTask = nil
        modernPreparationTaskLanguage = nil
        modernPreparedResources = nil
        modernPreparedLanguage = nil
    }

    @available(iOS 26.0, *)
    func startModernRecognition(
        language: SupportedLanguage,
        token: UUID,
        onTranscript: @escaping TranscriptHandler,
        onFailure: @escaping FailureHandler,
        onAudioCaptureStarted: @escaping AudioCaptureStartedHandler
    ) async throws {
        guard modernPreparedLanguage == language,
              let resources = modernPreparedResources as? ModernSpeechResources
        else {
            throw SpeechRecognitionServiceError.recognizerNotSupported(language.displayName)
        }

        let session = ModernSpeechSession(resources: resources, language: language)
        modernSession = session

        do {
            try await session.start(
                onTranscript: { [weak self] event in
                    guard let self, self.sessionToken == token else { return }
                    onTranscript(event)
                },
                onFailure: { [weak self] error in
                    guard let self, self.sessionToken == token else { return }
                    onFailure(error)
                    self.cancelActiveSession()
                },
                onAudioCaptureStarted: { [weak self] firstAudioFrameAt in
                    guard let self, self.sessionToken == token else { return }
                    onAudioCaptureStarted(firstAudioFrameAt)
                }
            )
        } catch {
            modernCleanupBarrier.track(session.cancel())
            await modernCleanupBarrier.waitForCleanup()
            modernSession = nil
            throw Self.recognitionError(error, language: language)
        }
    }
}
