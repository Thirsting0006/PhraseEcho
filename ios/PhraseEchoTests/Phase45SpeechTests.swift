import AVFAudio
import FluidAudio
import Speech
import SwiftData
import SwiftUI
import XCTest
@testable import PhraseEcho

final class Phase45SpeechTests: XCTestCase {
    private typealias TranscriptHandler = AddState.TranscriptHandler
    private typealias FailureHandler = @MainActor (Error) -> Void

    @MainActor
    func testAssetWaitDoesNotInventDownloadingForInstalledOrUnsupportedModels() async throws {
        guard #available(iOS 26.0, *) else { return }
        for status: AssetInventory.Status in [.installed, .unsupported, .supported] {
            let actual = try await SpeechRecognitionService.waitForAssetStatus(
                language: .spanish, readStatus: { status },
                onWaiting: { XCTFail("No active download") },
                pause: { XCTFail("No need to wait") }
            )
            XCTAssertEqual(actual, status)
        }
    }

    @MainActor
    func testAssetWaitKeepsDownloadFactUntilInstalledAndCanBeCancelled() async throws {
        guard #available(iOS 26.0, *) else { return }
        var reads = 0
        var notices = 0
        let status = try await SpeechRecognitionService.waitForAssetStatus(
            language: .spanish,
            readStatus: { reads += 1; return reads < 4 ? .downloading : .installed },
            onWaiting: { notices += 1 }, pause: {}
        )
        XCTAssertEqual(status, .installed)
        XCTAssertEqual(reads, 4)
        XCTAssertEqual(notices, 1)
        do {
            _ = try await SpeechRecognitionService.waitForAssetStatus(
                language: .spanish, readStatus: { .downloading }, onWaiting: {},
                pause: { throw CancellationError() }
            )
            XCTFail("Cancellation must not report ready")
        } catch is CancellationError { }
    }

    @MainActor
    func testLongAssetWaitReportsDownloadingInsteadOfReadyOrNetworkFailure() async throws {
        guard #available(iOS 26.0, *) else { return }
        var pauses = 0
        do {
            _ = try await SpeechRecognitionService.waitForAssetStatus(
                language: .spanish, readStatus: { .downloading }, onWaiting: {},
                pause: { pauses += 1 }
            )
            XCTFail("A pending download must not be considered ready")
        } catch SpeechRecognitionServiceError.speechModelDownloading { }
        XCTAssertEqual(pauses, 40)
    }

    @MainActor
    func testReservationReadsProtectionOnlyWhenReleasingAModel() async throws {
        guard #available(iOS 26.0, *) else { return }
        let service = SpeechRecognitionService()
        var queries = 0
        service.loadProtectedLanguageCodes = { queries += 1; return ["fr-FR"] }
        for codes in [["es-ES"], [], ["fr-FR", "de-DE"]] {
            var released: [String] = []
            var reservations = 0
            try await service.ensureModernAssetReservation(
                for: Locale(identifier: "es-ES"), language: .spanish,
                readReservedLocales: { codes.map { Locale(identifier: $0) } },
                maximumReservedLocales: 2,
                release: { released.append($0.identifier); return true },
                reserve: { _ in reservations += 1; return true }
            )
            XCTAssertEqual(released, codes.count == 2 ? ["de-DE"] : [])
            XCTAssertEqual(reservations, codes == ["es-ES"] ? 0 : 1)
            XCTAssertEqual(queries, codes.count == 2 ? 1 : 0)
        }
    }

    @MainActor
    func testReservationQueryFailureNeverReleasesOrReserves() async throws {
        guard #available(iOS 26.0, *) else { return }
        let service = SpeechRecognitionService()
        service.loadProtectedLanguageCodes = { throw CocoaError(.fileReadUnknown) }
        do {
            try await service.ensureModernAssetReservation(
                for: Locale(identifier: "es-ES"), language: .spanish,
                readReservedLocales: { [Locale(identifier: "fr-FR")] },
                maximumReservedLocales: 1,
                release: { _ in XCTFail("Must not release on query failure"); return true },
                reserve: { _ in XCTFail("Must not reserve on query failure"); return true }
            )
            XCTFail("Expected query failure")
        } catch { XCTAssertTrue(error is CocoaError) }
    }

    @MainActor
    func testReservationCancellationWhileReadingProtectionHasNoSideEffects() async throws {
        guard #available(iOS 26.0, *) else { return }
        let service = SpeechRecognitionService()
        var resume: CheckedContinuation<Set<String>, Never>?
        service.loadProtectedLanguageCodes = { await withCheckedContinuation { resume = $0 } }
        let task = Task {
            try await service.ensureModernAssetReservation(
                for: Locale(identifier: "es-ES"), language: .spanish,
                readReservedLocales: { [Locale(identifier: "fr-FR")] },
                maximumReservedLocales: 1,
                release: { _ in XCTFail("Cancelled preparation must not release"); return true },
                reserve: { _ in XCTFail("Cancelled preparation must not reserve"); return true }
            )
        }
        while resume == nil { await Task.yield() }
        task.cancel()
        resume?.resume(returning: [])
        do { try await task.value; XCTFail("Expected cancellation") }
        catch { XCTAssertTrue(error is CancellationError) }
    }

    @MainActor
    func testReservationRechecksCapacityAfterProtectionQuery() async throws {
        guard #available(iOS 26.0, *) else { return }
        let service = SpeechRecognitionService()
        service.loadProtectedLanguageCodes = { [] }
        var reads = 0
        try await service.ensureModernAssetReservation(
            for: Locale(identifier: "es-ES"), language: .spanish,
            readReservedLocales: {
                reads += 1
                return reads == 1 ? [Locale(identifier: "fr-FR")] : []
            },
            maximumReservedLocales: 1,
            release: { _ in XCTFail("Capacity is now available"); return true },
            reserve: { _ in true }
        )
        XCTAssertEqual(reads, 2)
    }

    @MainActor
    func testRepeatedBackgroundPreparationKeepsReadyStateAndSharesPendingWork() async throws {
        var resume: CheckedContinuation<Bool, Never>?
        var calls = 0
        let state = AddState(
            store: try makeStore(), speak: { _, _ in }, requiresPreparedRecognition: true,
            prewarmRecognitionIfAuthorized: { _ in
                calls += 1
                return await withCheckedContinuation { resume = $0 }
            }
        )
        state.selectedLanguage = .spanish
        let first = Task { await state.prewarmSpeechRecognition() }
        while resume == nil { await Task.yield() }
        await state.prewarmSpeechRecognition()
        XCTAssertEqual(calls, 1)
        resume?.resume(returning: true)
        await first.value
        resume = nil
        let refresh = Task { await state.prewarmSpeechRecognition() }
        while resume == nil { await Task.yield() }
        XCTAssertEqual(state.recognitionReadiness, .ready)
        resume?.resume(returning: true)
        await refresh.value
    }

    @MainActor
    func testBackgroundRefreshDoesNotSupersedeHeldPressPreparation() async throws {
        var resume: CheckedContinuation<SpeechPreparationOutcome, Never>?
        var starts = 0
        let state = AddState(
            store: try makeStore(), speak: { _, _ in }, requiresPreparedRecognition: true,
            prewarmRecognitionIfAuthorized: { _ in XCTFail("Background work must not replace the press"); return true },
            prepareRecognition: { _ in await withCheckedContinuation { resume = $0 } },
            startRecognition: { _, _, _, _ in starts += 1 }
        )
        state.selectedLanguage = .spanish
        state.microphonePressBegan(touchDownAt: 1, handledAt: 1)
        let press = Task { await state.startSpeechRecognitionForActivePress() }
        while resume == nil { await Task.yield() }
        await state.prewarmSpeechRecognition()
        resume?.resume(returning: .readyForCurrentPress)
        await press.value
        XCTAssertEqual(starts, 1)
        state.microphonePressEnded(cancelled: true)
    }

    private func makeStore() throws -> PhraseStore {
        let configuration = ModelConfiguration(isStoredInMemoryOnly: true, cloudKitDatabase: .none)
        let container = try ModelContainer(
            for: Category.self,
            Entry.self,
            ReviewLog.self,
            RadioExposure.self,
            configurations: configuration
        )
        return PhraseStore(modelContainer: container)
    }

    func testMicrophoneTouchTracksDownFinishAndSlideCancellation() {
        var interaction = MicrophoneTouchInteraction(cancelThreshold: 70)

        XCTAssertEqual(interaction.touchDown(eventTimestamp: 10, handledAt: 10.004), .begin)
        XCTAssertEqual(interaction.touchToHandlerMilliseconds, 4, accuracy: 0.001)
        XCTAssertNil(interaction.move(verticalTranslation: -20))
        XCTAssertFalse(interaction.isCancelArmed)
        XCTAssertEqual(interaction.release(), .finish)

        XCTAssertEqual(interaction.touchDown(eventTimestamp: 20, handledAt: 20.002), .begin)
        XCTAssertEqual(interaction.move(verticalTranslation: -80), .cancelStateChanged(true))
        XCTAssertEqual(interaction.release(), .cancel)
        XCTAssertFalse(interaction.isActive)
    }

    func testScenePhasePolicyRequiresVisibleHomeToRestorePrewarming() {
        XCTAssertEqual(
            ContentView.speechScenePhaseAction(for: .active, homeVisible: true),
            .restorePrewarming
        )
        XCTAssertEqual(
            ContentView.speechScenePhaseAction(for: .active, homeVisible: false),
            .noOp
        )
        XCTAssertEqual(
            ContentView.speechScenePhaseAction(for: .inactive, homeVisible: true),
            .suspendPrewarming
        )
        XCTAssertEqual(
            ContentView.speechScenePhaseAction(for: .background, homeVisible: false),
            .suspendPrewarming
        )
    }

    func testPlaybackPolicyIgnoresStaleCompletionAfterAnotherItemStarts() {
        var policy = SpeechPlaybackPolicy()

        let first = policy.begin()
        let second = policy.begin()

        XCTAssertFalse(policy.isCurrent(first))
        XCTAssertTrue(policy.isCurrent(second))
        policy.stop()
        XCTAssertFalse(policy.isCurrent(second))
    }

    func testSupertonicCapableRuntimeUsesEveryNonChineseBaseLanguageCode() {
        for language in SupportedLanguage.allCases where language != .chinese {
            XCTAssertEqual(
                TextToSpeechRoute.primary(for: language, supertonicIsEnabled: true),
                .supertonic3
            )
            XCTAssertEqual(TextToSpeechRoute.supertonicLanguage(for: language), language.baseLanguageCode)
        }
        XCTAssertEqual(
            TextToSpeechRoute.primary(for: .chinese, supertonicIsEnabled: true),
            .apple
        )
        XCTAssertNil(TextToSpeechRoute.supertonicLanguage(for: .chinese))
    }

    func testSimulatorRuntimeRoutesEveryLanguageToAppleSpeech() {
        #if targetEnvironment(simulator)
        for language in SupportedLanguage.allCases {
            XCTAssertEqual(TextToSpeechRoute.primary(for: language), .apple)
        }
        #endif
    }

    func testSpanishSupertonicTextNormalizerSpellsOutSupportedNumbers() {
        XCTAssertEqual(
            SupertonicTextNormalizer.normalize("23 125 2026", language: "es"),
            "veintitrés ciento veinticinco dos mil veintiséis"
        )
        XCTAssertEqual(
            SupertonicTextNormalizer.normalize("Tengo 23 años.", language: "es"),
            "Tengo veintitrés años."
        )
        XCTAssertEqual(
            SupertonicTextNormalizer.normalize("La cuenta es 125.", language: "es"),
            "La cuenta es ciento veinticinco."
        )
        XCTAssertEqual(
            SupertonicTextNormalizer.normalize("El año es 2026.", language: "es"),
            "El año es dos mil veintiséis."
        )
        XCTAssertEqual(
            SupertonicTextNormalizer.normalize("Hay 0 elementos.", language: "es-ES"),
            "Hay cero elementos."
        )
        XCTAssertEqual(
            SupertonicTextNormalizer.normalize("Hay 12345 personas.", language: "es"),
            "Hay doce mil trescientos cuarenta y cinco personas."
        )
        XCTAssertEqual(
            SupertonicTextNormalizer.normalize("Son 12.345 personas.", language: "es"),
            "Son doce mil trescientos cuarenta y cinco personas."
        )
        XCTAssertEqual(
            SupertonicTextNormalizer.normalize("Mide 1,50 metros.", language: "es"),
            "Mide uno coma cinco metros."
        )
        XCTAssertEqual(
            SupertonicTextNormalizer.normalize("El valor es 12.345,67.", language: "es"),
            "El valor es doce mil trescientos cuarenta y cinco coma seis siete."
        )
    }

    func testSpanishSupertonicTextNormalizerLeavesExcludedFormsUntouched() {
        let excluded = [
            "007",
            "abc23",
            "item_23",
            "23_code",
            "3.14",
            "v2.3",
            "12:30",
            "12/03/2026",
            "12-03-2026",
            "600-123-456",
            "+34 612 345 678",
            "23€",
            "USD 23",
            "1,50 €",
            "23%",
            "23°",
            "23.º"
        ]

        for text in excluded {
            XCTAssertEqual(
                SupertonicTextNormalizer.normalize(text, language: "es"),
                text,
                "Excluded form changed: \(text)"
            )
        }
        XCTAssertEqual(
            SupertonicTextNormalizer.normalize("No hay números.", language: "es"),
            "No hay números."
        )
        XCTAssertEqual(
            SupertonicTextNormalizer.normalize("23 125", language: "en"),
            "23 125"
        )
        XCTAssertEqual(
            SupertonicTextNormalizer.normalize("23 125", language: "zh-CN"),
            "23 125"
        )
    }

    func testSpanishSupertonicTextNormalizerReadsDollarSignAsDollars() {
        let examples = [
            "$1": "un dólar",
            "$23": "veintitrés dólares",
            "23 $": "veintitrés dólares",
            "$1,50": "un dólar con cincuenta centavos",
            "$1,5": "un dólar con cincuenta centavos",
            "$1,00": "un dólar",
            "$0,50": "cincuenta centavos",
            "$1,01": "un dólar con un centavo",
            "$12.345,67": "doce mil trescientos cuarenta y cinco dólares con sesenta y siete centavos",
            "Cuesta $23.": "Cuesta veintitrés dólares.",
            "El símbolo $ aparece aquí.": "El símbolo dólares aparece aquí."
        ]

        for (input, expected) in examples {
            XCTAssertEqual(
                SupertonicTextNormalizer.normalize(input, language: "es"),
                expected,
                "Dollar amount changed unexpectedly: \(input)"
            )
        }
        XCTAssertEqual(
            SupertonicTextNormalizer.normalize("$23", language: "en"),
            "$23"
        )
    }

    @MainActor
    func testSupertonicSynthesisReceivesSpanishNumbersBeforeManagerCall() async throws {
        let root = FileManager.default.temporaryDirectory
            .appendingPathComponent("PhraseEcho-Supertonic-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: root) }
        let manager = Supertonic3Manager(directory: root)
        let style = Supertonic3VoiceStyle(
            name: "M1",
            ttlValues: [],
            ttlDims: [],
            dpValues: [],
            dpDims: []
        )
        var receivedText: String?
        let service = try SupertonicTTSService(
            modelsDirectory: root,
            requiredModelFiles: [],
            initializeManager: { manager },
            loadCachedVoiceStyle: { _ in style },
            synthesizeSamples: { _, text, _, _ in
                receivedText = text
                return [0, 0]
            }
        )

        _ = try await service.synthesize(
            text: "Repaso 23 y 125.",
            language: "es",
            voice: .male
        )

        XCTAssertEqual(receivedText, "Repaso veintitrés y ciento veinticinco.")
    }

    @MainActor
    func testSupertonicCachedCompletenessUsesOneRequiredFileSet() throws {
        let root = FileManager.default.temporaryDirectory
            .appendingPathComponent("PhraseEcho-Supertonic-\(UUID().uuidString)", isDirectory: true)
        let repo = root.appendingPathComponent(Repo.supertonic3.folderName, isDirectory: true)
        defer { try? FileManager.default.removeItem(at: root) }
        try FileManager.default.createDirectory(at: repo, withIntermediateDirectories: true)

        XCTAssertFalse(SupertonicTTSService.cachedModelsAreComplete(in: root))

        for relativePath in SupertonicTTSService.requiredModelFiles {
            let url = repo.appendingPathComponent(relativePath)
            try FileManager.default.createDirectory(
                at: url.deletingLastPathComponent(),
                withIntermediateDirectories: true
            )
            XCTAssertTrue(FileManager.default.createFile(atPath: url.path, contents: Data([0])))
        }

        XCTAssertTrue(SupertonicTTSService.cachedModelsAreComplete(in: root))
        let missing = try XCTUnwrap(SupertonicTTSService.requiredModelFiles.first)
        try FileManager.default.removeItem(at: repo.appendingPathComponent(missing))
        XCTAssertFalse(SupertonicTTSService.cachedModelsAreComplete(in: root))
    }

    @MainActor
    func testSupertonicCachedPrewarmSharesOneManagerInitialization() async throws {
        let root = FileManager.default.temporaryDirectory
            .appendingPathComponent("PhraseEcho-Supertonic-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: root) }
        var initializationCount = 0
        let manager = Supertonic3Manager(directory: root)
        let service = try SupertonicTTSService(
            modelsDirectory: root,
            requiredModelFiles: [],
            initializeManager: {
                initializationCount += 1
                try await Task.sleep(for: .milliseconds(50))
                return manager
            }
        )

        async let first = service.prewarmIfCached()
        async let second = service.prewarmIfCached()
        let firstResult = try await first
        let secondResult = try await second
        XCTAssertTrue(firstResult)
        XCTAssertTrue(secondResult)
        XCTAssertEqual(initializationCount, 1)
    }

    @MainActor
    func testCachedInferencePrewarmFinishesBeforeRealSynthesis() async throws {
        let root = FileManager.default.temporaryDirectory
            .appendingPathComponent("PhraseEcho-Supertonic-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: root) }
        let manager = Supertonic3Manager(directory: root)
        let style = Supertonic3VoiceStyle(
            name: "M1",
            ttlValues: [],
            ttlDims: [],
            dpValues: [],
            dpDims: []
        )
        var events: [String] = []
        let warmupStarted = expectation(description: "warmup inference started")
        let service = try SupertonicTTSService(
            modelsDirectory: root,
            requiredModelFiles: [],
            initializeManager: { manager },
            loadCachedVoiceStyle: { _ in style },
            synthesizeSamples: { _, text, _, _ in
                events.append("\(text)-start")
                if text == "warmup" {
                    warmupStarted.fulfill()
                    try await Task.sleep(for: .milliseconds(50))
                }
                events.append("\(text)-end")
                return [0, 0]
            }
        )

        let warmupTask = Task {
            try await service.prewarmInferenceIfCached(
                text: "warmup",
                language: "es",
                voice: .male
            )
        }
        await fulfillment(of: [warmupStarted], timeout: 1)
        let actualTask = Task {
            try await service.synthesize(text: "actual", language: "es", voice: .male)
        }

        let didWarm = try await warmupTask.value
        XCTAssertTrue(didWarm)
        _ = try await actualTask.value
        XCTAssertEqual(
            events,
            ["warmup-start", "warmup-end", "actual-start", "actual-end"]
        )
    }

    @MainActor
    func testRealSynthesisDoesNotOverlapWarmupWhileManagerInitializes() async throws {
        let root = FileManager.default.temporaryDirectory
            .appendingPathComponent("PhraseEcho-Supertonic-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: root) }
        let manager = Supertonic3Manager(directory: root)
        let style = Supertonic3VoiceStyle(
            name: "M1",
            ttlValues: [],
            ttlDims: [],
            dpValues: [],
            dpDims: []
        )
        var activeInferenceCount = 0
        var maximumActiveInferenceCount = 0
        let service = try SupertonicTTSService(
            modelsDirectory: root,
            requiredModelFiles: [],
            initializeManager: {
                try await Task.sleep(for: .milliseconds(30))
                return manager
            },
            loadCachedVoiceStyle: { _ in style },
            synthesizeSamples: { _, _, _, _ in
                activeInferenceCount += 1
                maximumActiveInferenceCount = max(
                    maximumActiveInferenceCount,
                    activeInferenceCount
                )
                try await Task.sleep(for: .milliseconds(30))
                activeInferenceCount -= 1
                return [0, 0]
            }
        )

        async let warmup = service.prewarmInferenceIfCached(
            text: "warmup",
            language: "es",
            voice: .male
        )
        async let actual = service.synthesize(text: "actual", language: "es", voice: .male)
        let results = try await (warmup, actual)

        _ = results.0
        XCTAssertFalse(results.1.isEmpty)
        XCTAssertEqual(maximumActiveInferenceCount, 1)
    }

    func testSpeechVoicePreferenceDefaultsAndPersistsAsMaleOrFemale() {
        let defaults = UserDefaults(suiteName: "Phase45Speech-\(UUID().uuidString)")!
        let preferences = AppPreferences(userDefaults: defaults)

        XCTAssertEqual(preferences.speechVoicePreference, .male)
        preferences.speechVoicePreference = .female
        XCTAssertEqual(AppPreferences(userDefaults: defaults).speechVoicePreference, .female)

        defaults.set("not-a-voice", forKey: "speechVoicePreference")
        XCTAssertEqual(AppPreferences(userDefaults: defaults).speechVoicePreference, .male)
    }

    func testSpeechVoicePreferenceMapsToM1AndF1() {
        XCTAssertEqual(SpeechVoicePreference.male.supertonicVoiceCode, "M1")
        XCTAssertEqual(SpeechVoicePreference.female.supertonicVoiceCode, "F1")
    }

    @MainActor
    func testPlaybackRequestKeepsVoiceCapturedBeforePreferenceChanges() {
        let defaults = UserDefaults(suiteName: "Phase45Speech-\(UUID().uuidString)")!
        let preferences = AppPreferences(userDefaults: defaults)
        let request = TextToSpeechService.makePlaybackRequest(
            text: "queued",
            language: .english,
            preferences: preferences
        )

        preferences.speechVoicePreference = .female

        XCTAssertEqual(request.voice, .male)
    }

    @MainActor
    func testSpeechPlaybackRequestRetainsOriginalTextForAppleAndSupertonicFallback() {
        let defaults = UserDefaults(suiteName: "Phase45Speech-\(UUID().uuidString)")!
        let request = TextToSpeechService.makePlaybackRequest(
            text: "Repaso 23.",
            language: .spanish,
            preferences: AppPreferences(userDefaults: defaults)
        )

        XCTAssertEqual(request.text, "Repaso 23.")
    }

    func testSupertonicFailureFallsBackToAppleOnlyWhileRequestIsCurrent() {
        var policy = SpeechPlaybackPolicy()
        let token = policy.begin()

        for language in SupportedLanguage.allCases where language != .chinese {
            XCTAssertEqual(
                TextToSpeechRoute.afterSupertonicFailure(
                    language: language,
                    requestIsCurrent: policy.isCurrent(token)
                ),
                .apple
            )
        }
        XCTAssertNil(
            TextToSpeechRoute.afterSupertonicFailure(
                language: .chinese,
                requestIsCurrent: policy.isCurrent(token)
            )
        )

        policy.stop()
        XCTAssertNil(
            TextToSpeechRoute.afterSupertonicFailure(
                language: .spanish,
                requestIsCurrent: policy.isCurrent(token)
            )
        )
    }

    func testStopInvalidatesSupertonicGenerationToken() {
        var policy = SpeechPlaybackPolicy()
        let token = policy.begin()

        XCTAssertTrue(policy.isCurrent(token))
        policy.stop()
        XCTAssertFalse(policy.isCurrent(token))
    }

    @MainActor
    func testSpeechStartupCompletionResolvesExactlyOnce() async throws {
        let completion = SpeechStartupCompletion()
        let waiter = Task { try await completion.wait() }
        await Task.yield()

        completion.succeed()
        completion.fail(TextToSpeechError.voiceUnavailable("es-ES"))

        try await waiter.value
    }

    @MainActor
    func testSpeechStartupCompletionPropagatesFailureExactlyOnce() async {
        let completion = SpeechStartupCompletion()
        let waiter = Task { () -> Bool in
            do {
                try await completion.wait()
                return false
            } catch {
                return true
            }
        }
        await Task.yield()

        completion.fail(TextToSpeechError.voiceUnavailable("es-ES"))
        completion.fail(TextToSpeechError.emptyText)

        let didThrow = await waiter.value
        XCTAssertTrue(didThrow)
    }

    @MainActor
    func testSpeechPlaybackCompletionSupportsFinishBeforeAndAfterWait() async throws {
        let finishedBeforeWait = SpeechPlaybackCompletion()
        finishedBeforeWait.succeed()
        try await finishedBeforeWait.wait()

        let finishedAfterWait = SpeechPlaybackCompletion()
        let waiter = Task { try await finishedAfterWait.wait() }
        await Task.yield()
        finishedAfterWait.succeed()
        finishedAfterWait.fail(TextToSpeechError.emptyText)
        try await waiter.value
    }

    @MainActor
    func testSpeechPlaybackCompletionPropagatesOneShotFailure() async {
        let completion = SpeechPlaybackCompletion()
        let waiter = Task { () -> Bool in
            do {
                try await completion.wait()
                return false
            } catch {
                return true
            }
        }
        await Task.yield()
        completion.fail(TextToSpeechError.voiceUnavailable("es-ES"))
        completion.fail(TextToSpeechError.emptyText)
        let didThrow = await waiter.value
        XCTAssertTrue(didThrow)
    }

    @MainActor
    func testWarmUpCompletionUsesTheSameOneShotResolution() async throws {
        let completion = SpeechStartupCompletion()
        let waiter = Task { try await completion.wait() }
        await Task.yield()

        completion.succeed()
        completion.succeed()

        try await waiter.value
    }

    func testRapidPlaybackRequestsKeepOnlyTheLatestPendingPhrase() {
        var queue = SpeechPlaybackRequestQueue<String>()

        queue.enqueue("first")
        queue.enqueue("second")
        queue.enqueue("latest")

        XCTAssertEqual(queue.takePending(), "latest")
        XCTAssertNil(queue.takePending())
    }

    func testRecordingOverlayPresentationFollowsExistingCaptureState() {
        XCTAssertEqual(
            RecordingOverlayPresentation.resolve(
                isActive: false,
                phase: .idle,
                cancelArmed: false
            ),
            .hidden
        )
        XCTAssertEqual(
            RecordingOverlayPresentation.resolve(
                isActive: true,
                phase: .idle,
                cancelArmed: false
            ),
            .starting
        )
        XCTAssertEqual(
            RecordingOverlayPresentation.resolve(
                isActive: true,
                phase: .starting,
                cancelArmed: false,
                hasCapturedAudioThisLaunch: true
            ),
            .hidden
        )
        XCTAssertEqual(
            RecordingOverlayPresentation.resolve(
                isActive: true,
                phase: .starting,
                cancelArmed: false
            ),
            .starting
        )
        XCTAssertEqual(
            RecordingOverlayPresentation.resolve(
                isActive: true,
                phase: .recording,
                cancelArmed: false
            ),
            .recording
        )
        XCTAssertEqual(
            RecordingOverlayPresentation.resolve(
                isActive: true,
                phase: .recording,
                cancelArmed: true
            ),
            .cancelling
        )
        XCTAssertEqual(
            RecordingOverlayPresentation.starting.prompt,
            "启动中"
        )
    }

    func testRecordingHintUsesItsOwnCompactMaximumWidth() throws {
        let componentsURL = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent()
            .deletingLastPathComponent()
            .appendingPathComponent("PhraseEcho/HomeInputComponents.swift")
        let source = try String(contentsOf: componentsURL, encoding: .utf8)

        XCTAssertTrue(source.contains("min(260, max(0, proxy.size.width - 32))"))
        XCTAssertTrue(source.contains(".lineLimit(2)"))
        XCTAssertTrue(source.contains(".fixedSize(horizontal: true, vertical: false)"))
        XCTAssertFalse(source.contains(".frame(maxWidth: max(0, proxy.size.width - 32))"))
    }

    @MainActor
    func testReleaseWhileStartingCancelsAndCannotStartLater() async throws {
        let store = try makeStore()
        var continuation: CheckedContinuation<Void, Never>?
        var cancelCount = 0
        var stopCount = 0
        let state = AddState(
            store: store,
            speak: { _, _ in },
            startRecognition: { _, _, _, _ in
                await withCheckedContinuation { continuation = $0 }
            },
            stopRecognition: { stopCount += 1 },
            cancelRecognition: { cancelCount += 1 }
        )
        state.selectedLanguage = .english

        state.microphonePressBegan(touchDownAt: 10, handledAt: 10.003)
        let startTask = Task { await state.startSpeechRecognitionForActivePress() }
        await Task.yield()
        XCTAssertEqual(state.speechPhase, .starting)

        state.microphonePressEnded(cancelled: false)
        continuation?.resume()
        await startTask.value

        XCTAssertFalse(state.isRecognizing)
        XCTAssertEqual(state.speechPhase, .idle)
        XCTAssertEqual(cancelCount, 1)
        XCTAssertEqual(stopCount, 0)
    }

    @MainActor
    func testFirstAudioFrameMarksRecordingAndCompletesLatencyMeasurement() async throws {
        let store = try makeStore()
        var audioStarted: AddState.AudioCaptureStartedHandler?
        let state = AddState(
            store: store,
            speak: { _, _ in },
            startRecognition: { _, _, _, onAudioCaptureStarted in
                audioStarted = onAudioCaptureStarted
            }
        )
        state.selectedLanguage = .english
        state.microphonePressBegan(touchDownAt: 10, handledAt: 10.004)

        await state.startSpeechRecognitionForActivePress()
        XCTAssertEqual(state.speechPhase, .starting)
        audioStarted?(10.024)

        XCTAssertEqual(state.speechPhase, .recording)
        let latency = try XCTUnwrap(state.lastRecordingLatency)
        XCTAssertEqual(latency.touchToHandlerMilliseconds, 4, accuracy: 0.001)
        XCTAssertEqual(latency.handlerToFirstAudioFrameMilliseconds, 20, accuracy: 0.001)
    }

    @MainActor
    func testHomePrewarmUsesSelectedLanguageBeforePress() async throws {
        let store = try makeStore()
        var preparedLanguages: [SupportedLanguage] = []
        let state = AddState(
            store: store,
            speak: { _, _ in },
            requiresPreparedRecognition: true,
            prewarmRecognitionIfAuthorized: {
                preparedLanguages.append($0)
                return true
            }
        )
        state.selectedLanguage = .japanese

        await state.prewarmSpeechRecognition()

        XCTAssertEqual(preparedLanguages, [.japanese])
        XCTAssertEqual(state.recognitionReadiness, .ready)
        XCTAssertFalse(state.isRecognizing)
        XCTAssertEqual(state.speechPhase, .idle)
        XCTAssertNil(state.errorMessage)
    }

    @MainActor
    func testHomePrewarmFailureIsVisibleAfterLanguageChange() async throws {
        let store = try makeStore()
        let preparationError = SpeechRecognitionServiceError.speechModelDownloading(
            SupportedLanguage.french.displayName
        )
        let state = AddState(
            store: store,
            speak: { _, _ in },
            requiresPreparedRecognition: true,
            prewarmRecognitionIfAuthorized: { _ in
                throw preparationError
            }
        )
        state.selectedLanguage = .french

        await state.prewarmSpeechRecognition()

        XCTAssertEqual(state.recognitionReadiness, .failed)
        XCTAssertEqual(state.errorMessage, preparationError.localizedDescription)
    }

    @MainActor
    func testSpeechPreparationStatusExplainsNetworkAndNextAction() async throws {
        let store = try makeStore()
        let state = AddState(
            store: store,
            speak: { _, _ in },
            requiresPreparedRecognition: true,
            prewarmRecognitionIfAuthorized: { _ in
                try await Task.sleep(for: .milliseconds(20))
                return true
            }
        )
        state.selectedLanguage = .french

        let preparation = Task { await state.prewarmSpeechRecognition() }
        await Task.yield()

        // Ordinary cached prewarming must never advertise a model download.
        XCTAssertNil(state.speechPreparationMessage)
        XCTAssertNil(state.speechPreparationHint)
        state.speechModelPreparationLanguage = .french
        XCTAssertEqual(
            state.speechPreparationMessage,
            String(localized: "正在准备 \(SupportedLanguage.french.displayName) 的语音识别模型…")
        )
        XCTAssertEqual(
            state.speechPreparationHint,
            AppStrings.text("首次使用需要准备系统语音模型，准备完成后即可按住麦克风")
        )

        await preparation.value
        // Resource status, not readiness, controls the banner.
        XCTAssertNotNil(state.speechPreparationMessage)
        state.selectedLanguage = .spanish
        XCTAssertNil(state.speechPreparationMessage)
        state.selectedLanguage = .french
        XCTAssertNotNil(state.speechPreparationMessage)
        state.speechModelPreparationLanguage = nil
        XCTAssertNil(state.speechPreparationMessage)
        XCTAssertNil(state.speechPreparationHint)
    }

    @MainActor
    func testFirstPressPreparesRecognitionWithoutRecordingAndSecondPressStarts() async throws {
        let store = try makeStore()
        var prepareCount = 0
        var startCount = 0
        let state = AddState(
            store: store,
            speak: { _, _ in },
            requiresPreparedRecognition: true,
            prepareRecognition: { _ in
                prepareCount += 1
                return .requiresNewPress
            },
            startRecognition: { _, _, _, _ in startCount += 1 }
        )
        state.selectedLanguage = .spanish

        state.microphonePressBegan(touchDownAt: 10, handledAt: 10.002)
        XCTAssertFalse(state.isRecognizing)
        XCTAssertEqual(state.speechPhase, .idle)

        await state.startSpeechRecognitionForActivePress()
        state.microphonePressEnded(cancelled: false)

        XCTAssertEqual(prepareCount, 1)
        XCTAssertEqual(startCount, 0)
        XCTAssertEqual(state.recognitionReadiness, .ready)
        XCTAssertFalse(state.isRecognizing)
        XCTAssertEqual(state.statusMessage, AppStrings.text("录音已准备好，请按住输入"))

        state.microphonePressBegan(touchDownAt: 20, handledAt: 20.002)
        await state.startSpeechRecognitionForActivePress()

        XCTAssertEqual(prepareCount, 1)
        XCTAssertEqual(startCount, 1)
        XCTAssertTrue(state.isRecognizing)
        XCTAssertEqual(state.speechPhase, .starting)
        XCTAssertEqual(state.recognitionReadiness, .ready)
    }

    @MainActor
    func testHeldPressContinuesAfterAlreadyInstalledResourcesFinishPreparing() async throws {
        let store = try makeStore()
        var startCount = 0
        let state = AddState(
            store: store,
            speak: { _, _ in },
            requiresPreparedRecognition: true,
            prepareRecognition: { _ in .readyForCurrentPress },
            startRecognition: { _, _, _, _ in startCount += 1 }
        )
        state.selectedLanguage = .spanish

        state.microphonePressBegan(touchDownAt: 10, handledAt: 10.002)
        await state.startSpeechRecognitionForActivePress()

        XCTAssertEqual(startCount, 1)
        XCTAssertTrue(state.isMicrophonePressed)
        XCTAssertTrue(state.isRecognizing)
        XCTAssertEqual(state.speechPhase, .starting)
        XCTAssertEqual(state.recognitionReadiness, .ready)
        XCTAssertNil(state.statusMessage)
    }

    @MainActor
    func testDraftSpeechDoesNotStartWhileRecording() async throws {
        let store = try makeStore()
        var speakCount = 0
        let state = AddState(
            store: store,
            speak: { _, _ in speakCount += 1 },
            startRecognition: { _, _, _, onAudioCaptureStarted in
                onAudioCaptureStarted(ProcessInfo.processInfo.systemUptime)
            }
        )
        state.selectedLanguage = .spanish
        state.text = "vamos al mercado"

        await state.toggleSpeechRecognition()
        XCTAssertEqual(state.speechPhase, .recording)

        await state.speakDraft()

        XCTAssertEqual(speakCount, 0)
        XCTAssertNil(state.warningMessage)
    }


    @MainActor
    func testRecognitionLocalesUseTheEighteenCanonicalLanguageCodes() {
        XCTAssertEqual(SupportedLanguage.allCases.count, 18)
        for language in SupportedLanguage.allCases {
            XCTAssertEqual(SpeechRecognitionService.localeIdentifier(for: language), language.code)
        }
    }

    @MainActor
    func testRecognizerLocaleValidationRejectsCrossLanguageFallback() {
        XCTAssertTrue(SpeechRecognitionService.recognizerLocaleMatches(requestedBase: "es", actualIdentifier: "es-ES"))
        XCTAssertTrue(SpeechRecognitionService.recognizerLocaleMatches(requestedBase: "zh", actualIdentifier: "zh-Hans-CN"))
        XCTAssertFalse(SpeechRecognitionService.recognizerLocaleMatches(requestedBase: "es", actualIdentifier: "en-US"))
    }

    func testPreparedRecognizerOnlyWritesBackForCurrentLanguageAndGeneration() {
        XCTAssertTrue(
            SpeechRecognitionService.preparationMatches(
                language: .spanish,
                generation: 4,
                currentLanguage: .spanish,
                currentGeneration: 4
            )
        )
        XCTAssertFalse(
            SpeechRecognitionService.preparationMatches(
                language: .spanish,
                generation: 3,
                currentLanguage: .spanish,
                currentGeneration: 4
            )
        )
        XCTAssertFalse(
            SpeechRecognitionService.preparationMatches(
                language: .spanish,
                generation: 4,
                currentLanguage: .english,
                currentGeneration: 4
            )
        )
    }

    func testModernFinalizedSegmentRemainsLiveUntilTheSessionFinishes() {
        var transcript = SpeechTranscriptAccumulator()

        XCTAssertEqual(
            transcript.consume(text: "hola", segmentIsFinal: false),
            .live("hola")
        )
        XCTAssertEqual(
            transcript.consume(text: "hola ", segmentIsFinal: true),
            .live("hola ")
        )
        XCTAssertEqual(
            transcript.consume(text: "mundo", segmentIsFinal: false),
            .live("hola mundo")
        )
        XCTAssertEqual(
            transcript.finishSession(),
            .sessionFinal("hola mundo")
        )
    }

    @MainActor
    func testNextRecognitionWaitsForOutstandingAnalyzerCleanup() async {
        let cleanupBarrier = SpeechAnalyzerCleanupBarrier()
        var cleanupContinuation: CheckedContinuation<Void, Never>?
        let cleanupTask = Task { @MainActor in
            await withCheckedContinuation { continuation in
                cleanupContinuation = continuation
            }
        }
        cleanupBarrier.track(cleanupTask)

        var didStartNextRecognition = false
        let nextRecognition = Task { @MainActor in
            await cleanupBarrier.waitForCleanup()
            didStartNextRecognition = true
        }

        await Task.yield()
        XCTAssertFalse(didStartNextRecognition)

        cleanupContinuation?.resume()
        await nextRecognition.value
        XCTAssertTrue(didStartNextRecognition)
    }

    @MainActor
    func testLegacyRecognizerUsesNetworkWhenOnDeviceRecognitionIsUnavailable() {
        XCTAssertEqual(
            SpeechRecognitionService.requestMode(supportsOnDeviceRecognition: true),
            .onDevice
        )
        XCTAssertEqual(
            SpeechRecognitionService.requestMode(supportsOnDeviceRecognition: false),
            .network
        )
    }

    @available(iOS 26.0, *)
    @MainActor
    func testSpeechModelStatusSelectsReadyInstallFallbackOrUnavailableBehavior() {
        XCTAssertEqual(
            SpeechRecognitionService.modernAssetAction(for: .installed),
            .useModernRecognizer
        )
        XCTAssertEqual(
            SpeechRecognitionService.modernAssetAction(for: .supported),
            .requestInstallation
        )
        XCTAssertEqual(
            SpeechRecognitionService.modernAssetAction(for: .downloading),
            .reportUnavailable
        )
        XCTAssertEqual(
            SpeechRecognitionService.modernAssetAction(for: .unsupported),
            .useLegacyRecognizer
        )
    }

    @available(iOS 26.0, *)
    @MainActor
    func testAnalyzerPrewarmingOnlyPreparesResources() async throws {
        var events: [String] = []

        try await SpeechRecognitionService.prepareAnalyzerForPrewarming(
            prepare: { events.append("prepare") },
            finish: { events.append("finish") }
        )

        XCTAssertEqual(events, ["prepare", "finish"])
    }

    @available(iOS 26.0, *)
    @MainActor
    func testAnalyzerInputStartsWhenRecordingBegins() async throws {
        var didStart = false

        let continuation = try await SpeechRecognitionService.startAnalyzerInputStream { _ in
            didStart = true
        }
        defer { continuation.finish() }

        XCTAssertTrue(didStart)
    }

    @MainActor
    func testSpeechServiceConnectionDuringPreparationIsReportedAsConnectionFailure() {
        let connectionError = NSError(
            domain: NSCocoaErrorDomain,
            code: 4_099,
            userInfo: nil
        )

        let mapped = SpeechRecognitionService.modernPreparationError(
            connectionError,
            language: .russian
        )

        guard case .speechServiceConnectionFailed = mapped else {
            XCTFail("准备阶段的服务连接异常应表示为语音服务连接失败")
            return
        }
    }

    @available(iOS 26.0, *)
    @MainActor
    func testModelReservationReleaseWorksForAnyRequestedLanguage() {
        let reservedLocales = [
            Locale(identifier: "zh-CN"),
            Locale(identifier: "fr-FR")
        ]

        let localeToRelease = SpeechRecognitionService.reservedLocaleToRelease(
            for: Locale(identifier: "ko-KR"),
            reservedLocales: reservedLocales,
            maximumReservedLocales: 2
        )

        XCTAssertEqual(localeToRelease?.language.languageCode?.identifier, "zh")

        let protectedLocaleToRelease = SpeechRecognitionService.reservedLocaleToRelease(
            for: Locale(identifier: "ko-KR"),
            reservedLocales: reservedLocales,
            maximumReservedLocales: 2,
            protectedLanguageCodes: ["zh-CN"]
        )
        XCTAssertEqual(protectedLocaleToRelease?.language.languageCode?.identifier, "fr")

        XCTAssertNil(
            SpeechRecognitionService.reservedLocaleToRelease(
                for: Locale(identifier: "fr-CA"),
                reservedLocales: reservedLocales,
                maximumReservedLocales: 2,
                protectedLanguageCodes: ["zh-CN", "fr-FR"]
            )
        )
    }

    @available(iOS 26.0, *)
    @MainActor
    func testSimultaneousRequestLimitUsesActionableChineseMessage() {
        let error = NSError(
            domain: SFSpeechErrorDomain,
            code: SFSpeechError.Code.insufficientResources.rawValue,
            userInfo: [NSLocalizedDescriptionKey: "Maximum number of simultaneous requests reached"]
        )

        let mapped = SpeechRecognitionService.recognitionError(error, language: .spanish)

        XCTAssertEqual(
            mapped.localizedDescription,
            AppStrings.text("语音识别资源暂时繁忙，请松开后重新按住录音")
        )
    }

    @MainActor
    func testRecognitionNetworkFailureIsNotReportedAsModelDownload() {
        let error = NSError(domain: NSURLErrorDomain, code: NSURLErrorNotConnectedToInternet)
        guard case .recognitionNetworkUnavailable = SpeechRecognitionService.recognitionError(error) else {
            return XCTFail("A confirmed network failure needs a network-specific message")
        }
        let wrapped = NSError(domain: "kAFAssistantErrorDomain", code: 203,
                              userInfo: [NSUnderlyingErrorKey: error])
        guard case .recognitionNetworkUnavailable = SpeechRecognitionService.recognitionError(wrapped) else {
            return XCTFail("Preserve a confirmed underlying network error")
        }
        let unknown = NSError(domain: "kAFAssistantErrorDomain", code: 203)
        guard case .recognitionFailed = SpeechRecognitionService.recognitionError(unknown) else {
            return XCTFail("203 alone does not establish a download or network failure")
        }
    }

    @MainActor
    func testUnknownRecognitionErrorDoesNotExposeSystemEnglish() {
        let error = NSError(
            domain: "UnknownSpeechDomain",
            code: 99,
            userInfo: [NSLocalizedDescriptionKey: "An internal English failure"]
        )

        let mapped = SpeechRecognitionService.recognitionError(error, language: .english)

        XCTAssertEqual(mapped.localizedDescription, AppStrings.text("语音识别失败，请重试"))
    }

    @MainActor
    func testModelNetworkErrorExplainsThatNetworkMayBeUnavailable() {
        let downloadError = NSError(domain: NSURLErrorDomain, code: NSURLErrorNotConnectedToInternet)

        let mapped = SpeechRecognitionService.modernPreparationError(
            downloadError,
            language: .russian
        )

        guard case .speechModelNetworkUnavailable(let language) = mapped else {
            XCTFail("网络错误应提示检查网络")
            return
        }
        XCTAssertEqual(language, SupportedLanguage.russian.displayName)
    }

    @available(iOS 26.0, *)
    @MainActor
    func testDownloadingSpeechModelExplainsWhatTheUserShouldDo() {
        let error = SpeechRecognitionServiceError.speechModelDownloading(
            SupportedLanguage.french.displayName
        )

        XCTAssertEqual(
            error.localizedDescription,
            String(
                localized: "正在准备 \(SupportedLanguage.french.displayName) 的语音识别模型，请等待完成后再按住录音"
            )
        )
    }

    @available(iOS 26.0, *)
    @MainActor
    func testMissingSpeechModelExplainsThatItNeedsToBeDownloaded() {
        let error = NSError(
            domain: SFSpeechErrorDomain,
            code: SFSpeechError.Code.noModel.rawValue,
            userInfo: nil
        )

        let mapped = SpeechRecognitionService.recognitionError(error, language: .russian)

        guard case .speechModelInstallationFailed(let language) = mapped else {
            XCTFail("模型尚未就绪不应误报为网络断开")
            return
        }
        XCTAssertEqual(language, SupportedLanguage.russian.displayName)
    }

    @MainActor
    func testUnknownModelInstallationErrorDoesNotClaimNetworkIsUnavailable() {
        let error = NSError(
            domain: "SpeechAssetDomain",
            code: 1,
            userInfo: [NSLocalizedDescriptionKey: "asset not found after attempted download"]
        )

        let mapped = SpeechRecognitionService.modernPreparationError(
            error,
            language: .korean
        )

        guard case .speechModelInstallationFailed(let language) = mapped else {
            XCTFail("未知的模型安装错误应显示安装失败，而不是网络断开")
            return
        }
        XCTAssertEqual(language, SupportedLanguage.korean.displayName)
    }

    @available(iOS 26.0, *)
    @MainActor
    func testContinuousAnalyzerInputOmitsExplicitTimestamp() throws {
        guard let format = AVAudioFormat(standardFormatWithSampleRate: 16_000, channels: 1),
              let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: 160)
        else {
            XCTFail("无法创建测试音频 buffer")
            return
        }
        buffer.frameLength = 160

        let input = SpeechRecognitionService.makeContinuousAnalyzerInput(buffer: buffer)

        XCTAssertNil(input.bufferStartTime)
    }

    @available(iOS 26.0, *)
    @MainActor
    func testSpanishSpeechModelDownloadsAndInstallsOnIOS26Device() async throws {
        #if targetEnvironment(simulator)
        throw XCTSkip("需要 iOS 26 真机才能验证系统语音模型下载")
        #else
        guard SpeechTranscriber.isAvailable else {
            throw XCTSkip("当前设备不支持 SpeechTranscriber")
        }
        guard let locale = await SpeechTranscriber.supportedLocale(
            equivalentTo: Locale(identifier: SupportedLanguage.spanish.code)
        ) else {
            throw XCTSkip("当前设备不提供西班牙语 SpeechTranscriber 模型")
        }

        let transcriber = SpeechTranscriber(locale: locale, preset: .transcription)
        if !SpeechRecognitionService.isSpeechModelReady(
            await AssetInventory.status(forModules: [transcriber])
        ) {
            guard let request = try await AssetInventory.assetInstallationRequest(
                supporting: [transcriber]
            ) else {
                throw XCTSkip("系统没有返回西班牙语模型安装请求")
            }
            try await request.downloadAndInstall()
        }

        let finalStatus = await AssetInventory.status(forModules: [transcriber])
        XCTAssertTrue(SpeechRecognitionService.isSpeechModelReady(finalStatus))
        #endif
    }

    @MainActor
    func testStartRequiresAnExplicitLanguage() async throws {
        let store = try makeStore()
        var startCount = 0
        let state = AddState(
            store: store,
            speak: { _, _ in },
            startRecognition: { _, _, _, _ in startCount += 1 }
        )

        await state.toggleSpeechRecognition()

        XCTAssertEqual(startCount, 0)
        XCTAssertFalse(state.isRecognizing)
        XCTAssertEqual(state.errorMessage, AppStrings.text("请选择学习语言后再开始语音输入"))
    }

    @MainActor
    func testPartialTranscriptStaysInternalUntilFinalResult() async throws {
        let store = try makeStore()
        var transcriptHandler: TranscriptHandler?
        let state = AddState(
            store: store,
            speak: { _, _ in },
            startRecognition: { language, onTranscript, _, onAudioCaptureStarted in
                XCTAssertEqual(language, .japanese)
                transcriptHandler = onTranscript
                onAudioCaptureStarted(ProcessInfo.processInfo.systemUptime)
            }
        )
        state.selectedLanguage = .japanese

        await state.toggleSpeechRecognition()
        transcriptHandler?(.live("こん"))
        XCTAssertTrue(state.text.isEmpty)
        XCTAssertTrue(state.isRecognizing)
        XCTAssertEqual(state.speechPhase, .recording)

        transcriptHandler?(.sessionFinal("こんにちは"))
        XCTAssertEqual(state.text, "こんにちは")
        XCTAssertFalse(state.isRecognizing)

        state.text += "！"
        XCTAssertEqual(state.text, "こんにちは！")
    }

    @MainActor
    func testFinalizedModernSegmentDoesNotEndTheHeldRecording() async throws {
        let store = try makeStore()
        var transcriptHandler: AddState.TranscriptHandler?
        let state = AddState(
            store: store,
            speak: { _, _ in },
            startRecognition: { _, onTranscript, _, onAudioCaptureStarted in
                transcriptHandler = onTranscript
                onAudioCaptureStarted(ProcessInfo.processInfo.systemUptime)
            }
        )
        state.selectedLanguage = .spanish

        await state.toggleSpeechRecognition()
        transcriptHandler?(.live("hola "))

        XCTAssertTrue(state.isRecognizing)
        XCTAssertEqual(state.recognitionPreviewText, "hola ")
        XCTAssertTrue(state.text.isEmpty)

        transcriptHandler?(.sessionFinal("hola mundo"))

        XCTAssertFalse(state.isRecognizing)
        XCTAssertEqual(state.text, "hola mundo")
    }

    @MainActor
    func testRecognitionFailureIsVisibleAndPreservesCurrentText() async throws {
        let store = try makeStore()
        var failureHandler: FailureHandler?
        let state = AddState(
            store: store,
            speak: { _, _ in },
            startRecognition: { _, _, onFailure, onAudioCaptureStarted in
                failureHandler = onFailure
                onAudioCaptureStarted(ProcessInfo.processInfo.systemUptime)
            }
        )
        state.selectedLanguage = .english
        state.text = "keep this"

        await state.toggleSpeechRecognition()
        failureHandler?(TestError.microphoneDenied)

        XCTAssertEqual(state.text, "keep this")
        XCTAssertFalse(state.isRecognizing)
        XCTAssertEqual(state.errorMessage, "麦克风权限被拒绝")
    }

    @MainActor
    func testFailureAfterPartialRestoresPreRecordingManualText() async throws {
        let store = try makeStore()
        var transcriptHandler: TranscriptHandler?
        var failureHandler: FailureHandler?
        let state = AddState(
            store: store,
            speak: { _, _ in },
            startRecognition: { _, onTranscript, onFailure, onAudioCaptureStarted in
                transcriptHandler = onTranscript
                failureHandler = onFailure
                onAudioCaptureStarted(ProcessInfo.processInfo.systemUptime)
            }
        )
        state.selectedLanguage = .english
        state.text = "manual draft"

        await state.toggleSpeechRecognition()
        transcriptHandler?(.live("partial replacement"))
        XCTAssertEqual(state.text, "manual draft")
        failureHandler?(TestError.microphoneDenied)

        XCTAssertEqual(state.text, "manual draft")
        XCTAssertEqual(state.errorMessage, "麦克风权限被拒绝")
    }

    @MainActor
    func testBlankFinalRestoresManualTextWithoutHeaderFailure() async throws {
        let store = try makeStore()
        var transcriptHandler: TranscriptHandler?
        let state = AddState(
            store: store,
            speak: { _, _ in },
            startRecognition: { _, onTranscript, _, onAudioCaptureStarted in
                transcriptHandler = onTranscript
                onAudioCaptureStarted(ProcessInfo.processInfo.systemUptime)
            }
        )
        state.selectedLanguage = .english
        state.text = "manual draft"

        await state.toggleSpeechRecognition()
        transcriptHandler?(.sessionFinal(""))

        XCTAssertEqual(state.text, "manual draft")
        XCTAssertFalse(state.isRecognizing)
        XCTAssertNil(state.errorMessage)
    }

    @MainActor
    func testPartialTranscriptWaitsToTranslateAndSurvivesEmptyFinal() async throws {
        let store = try makeStore()
        var transcriptHandler: TranscriptHandler?
        let state = AddState(
            store: store,
            speak: { _, _ in },
            startRecognition: { _, onTranscript, _, onAudioCaptureStarted in
                transcriptHandler = onTranscript
                onAudioCaptureStarted(ProcessInfo.processInfo.systemUptime)
            }
        )
        state.selectedLanguage = .english

        await state.toggleSpeechRecognition()
        transcriptHandler?(.live("keep this partial"))

        XCTAssertTrue(state.text.isEmpty)
        XCTAssertEqual(state.recognitionPreviewText, "keep this partial")
        XCTAssertFalse(state.hasPendingText)
        XCTAssertEqual(state.translationStatus, .idle)
        XCTAssertTrue(state.isRecognizing)

        transcriptHandler?(.sessionFinal(""))

        XCTAssertEqual(state.text, "keep this partial")
        XCTAssertNil(state.recognitionPreviewText)
        XCTAssertTrue(state.hasPendingText)
        XCTAssertFalse(state.isRecognizing)
        XCTAssertNil(state.errorMessage)
        XCTAssertEqual(state.translationStatus, .waiting)
    }

    @MainActor
    func testEmptyTranscriptFailureAfterPartialKeepsDraftAndNextSessionWorks() async throws {
        let store = try makeStore()
        var transcriptHandlers: [TranscriptHandler] = []
        var failureHandlers: [FailureHandler] = []
        let state = AddState(
            store: store,
            speak: { _, _ in },
            startRecognition: { _, onTranscript, onFailure, onAudioCaptureStarted in
                transcriptHandlers.append(onTranscript)
                failureHandlers.append(onFailure)
                onAudioCaptureStarted(ProcessInfo.processInfo.systemUptime)
            }
        )
        state.selectedLanguage = .english

        await state.toggleSpeechRecognition()
        transcriptHandlers[0](.live("first usable phrase"))
        failureHandlers[0](SpeechRecognitionServiceError.emptyTranscript)

        XCTAssertEqual(state.text, "first usable phrase")
        XCTAssertTrue(state.hasPendingText)
        XCTAssertFalse(state.isRecognizing)

        await state.toggleSpeechRecognition()
        transcriptHandlers[1](.sessionFinal("second complete phrase"))

        XCTAssertEqual(state.text, "second complete phrase")
        XCTAssertFalse(state.isRecognizing)
        XCTAssertNil(state.errorMessage)
    }

    @MainActor
    func testStoppingCaptureReturnsImmediatelyAndAcceptsFinalBeforeNextSession() async throws {
        let store = try makeStore()
        var stopCount = 0
        var cancelCount = 0
        var transcriptHandlers: [TranscriptHandler] = []
        let state = AddState(
            store: store,
            speak: { _, _ in },
            startRecognition: { _, onTranscript, _, onAudioCaptureStarted in
                transcriptHandlers.append(onTranscript)
                onAudioCaptureStarted(ProcessInfo.processInfo.systemUptime)
            },
            stopRecognition: { stopCount += 1 },
            cancelRecognition: { cancelCount += 1 }
        )
        state.selectedLanguage = .english

        await state.toggleSpeechRecognition()
        XCTAssertTrue(state.isRecognizing)
        await state.toggleSpeechRecognition()
        XCTAssertEqual(stopCount, 1)
        XCTAssertEqual(cancelCount, 0)
        XCTAssertFalse(state.isRecognizing)
        XCTAssertEqual(state.speechPhase, .idle)
        XCTAssertTrue(state.text.isEmpty)

        transcriptHandlers[0](.sessionFinal("accepted final"))
        XCTAssertEqual(state.text, "accepted final")
        XCTAssertFalse(state.isRecognizing)

        await state.toggleSpeechRecognition()
        transcriptHandlers[0](.sessionFinal("late result from first session"))
        XCTAssertEqual(state.text, "accepted final")
        state.cancelSpeechRecognition()
        XCTAssertEqual(cancelCount, 1)
        XCTAssertFalse(state.isRecognizing)
    }

    @MainActor
    func testTapDuringPermissionRequestCancelsInsteadOfStopping() async throws {
        let store = try makeStore()
        var startContinuation: CheckedContinuation<Void, Never>?
        var stopCount = 0
        var cancelCount = 0
        let state = AddState(
            store: store,
            speak: { _, _ in },
            startRecognition: { _, _, _, _ in
                await withCheckedContinuation { continuation in
                    startContinuation = continuation
                }
            },
            stopRecognition: { stopCount += 1 },
            cancelRecognition: { cancelCount += 1 }
        )
        state.selectedLanguage = .english

        let startTask = Task { await state.toggleSpeechRecognition() }
        await Task.yield()
        XCTAssertEqual(state.speechPhase, .starting)
        await state.toggleSpeechRecognition()
        startContinuation?.resume()
        await startTask.value

        XCTAssertEqual(cancelCount, 1)
        XCTAssertEqual(stopCount, 0)
        XCTAssertFalse(state.isRecognizing)
    }

    @MainActor
    func testLateCallbackAfterCancelCannotOverwriteText() async throws {
        let store = try makeStore()
        var transcriptHandler: TranscriptHandler?
        let state = AddState(
            store: store,
            speak: { _, _ in },
            startRecognition: { _, onTranscript, _, onAudioCaptureStarted in
                transcriptHandler = onTranscript
                onAudioCaptureStarted(ProcessInfo.processInfo.systemUptime)
            }
        )
        state.selectedLanguage = .english
        state.text = "keep"

        await state.toggleSpeechRecognition()
        transcriptHandler?(.live("partial replacement"))
        XCTAssertEqual(state.text, "keep")
        state.cancelSpeechRecognition()
        XCTAssertEqual(state.text, "keep")
        transcriptHandler?(.sessionFinal("late result"))

        XCTAssertEqual(state.text, "keep")
        XCTAssertFalse(state.isRecognizing)
    }

    @MainActor
    func testLanguageChangeRestoresManualTextAfterPartialTranscript() async throws {
        let store = try makeStore()
        var transcriptHandler: TranscriptHandler?
        let state = AddState(
            store: store,
            speak: { _, _ in },
            startRecognition: { _, onTranscript, _, onAudioCaptureStarted in
                transcriptHandler = onTranscript
                onAudioCaptureStarted(ProcessInfo.processInfo.systemUptime)
            }
        )
        state.selectedLanguage = .english
        state.text = "manual draft"

        await state.toggleSpeechRecognition()
        transcriptHandler?(.live("old language partial"))
        XCTAssertEqual(state.text, "manual draft")

        await state.languageChanged(.spanish)

        XCTAssertEqual(state.text, "manual draft")
        XCTAssertEqual(state.selectedLanguage, .spanish)
        XCTAssertFalse(state.isRecognizing)
    }

    @MainActor
    func testLanguageChangeCancelsActiveRecognitionAndFinalResultCanSave() async throws {
        let store = try makeStore()
        try await store.ensureDefaultCategory(now: 1_000)
        var cancelCount = 0
        var transcriptHandler: TranscriptHandler?
        let state = AddState(
            store: store,
            speak: { _, _ in },
            startRecognition: { _, onTranscript, _, onAudioCaptureStarted in
                transcriptHandler = onTranscript
                onAudioCaptureStarted(ProcessInfo.processInfo.systemUptime)
            },
            cancelRecognition: { cancelCount += 1 }
        )
        state.selectedLanguage = .english
        state.categoryID = 1

        await state.toggleSpeechRecognition()
        await state.languageChanged(.spanish)
        XCTAssertEqual(cancelCount, 1)
        XCTAssertEqual(state.selectedLanguage, .spanish)

        await state.toggleSpeechRecognition()
        transcriptHandler?(.sessionFinal("hola completa"))
        XCTAssertEqual(state.text, "hola completa")
        await state.save()
        XCTAssertEqual(cancelCount, 1)
        let saved = (try await store.snapshot()).entries.filter {
            $0.targetLanguageCode == SupportedLanguage.spanish.code
        }
        XCTAssertEqual(saved.map(\.text), ["hola completa"])
    }

    func testGeneratedInfoPlistContainsSpeechPrivacyDescriptions() {
        let speechDescription = Bundle.main.object(forInfoDictionaryKey: "NSSpeechRecognitionUsageDescription") as? String
        let microphoneDescription = Bundle.main.object(forInfoDictionaryKey: "NSMicrophoneUsageDescription") as? String

        XCTAssertFalse(speechDescription?.isEmpty ?? true)
        XCTAssertFalse(microphoneDescription?.isEmpty ?? true)
    }

    @MainActor
    func testTTSCanBeStoppedBeforeMicrophoneCapture() {
        TextToSpeechService().stop()
    }

    @MainActor
    func testTTSUsesSystemManagedAudioSession() {
        let service = TextToSpeechService()
        let synthesizer = Mirror(reflecting: service).children.first {
            $0.label == "synthesizer"
        }?.value as? AVSpeechSynthesizer

        XCTAssertEqual(synthesizer?.usesApplicationAudioSession, false)
    }

    @MainActor
    func testTTSDoesNotChangeApplicationAudioSession() async throws {
        let audioSession = AVAudioSession.sharedInstance()
        try? audioSession.setActive(false, options: .notifyOthersOnDeactivation)
        try audioSession.setCategory(.record, mode: .measurement)
        let service = TextToSpeechService()

        try await service.speak("音频会话测试", language: .chinese)

        XCTAssertEqual(audioSession.category, .record)
        XCTAssertEqual(audioSession.mode, .measurement)
        service.stop()
        try? audioSession.setActive(false, options: .notifyOthersOnDeactivation)
    }

    @MainActor
    func testSupertonicPlaybackChangesRecordingSessionToAudiblePlayback() throws {
        let audioSession = AVAudioSession.sharedInstance()
        try? audioSession.setActive(false, options: .notifyOthersOnDeactivation)
        try audioSession.setCategory(.record, mode: .measurement)
        defer {
            try? audioSession.setActive(false, options: .notifyOthersOnDeactivation)
            try? audioSession.setCategory(.record, mode: .measurement)
        }

        let originalState = try TextToSpeechService.activateSupertonicPlaybackAudioSession()

        XCTAssertEqual(audioSession.category, .playback)
        XCTAssertEqual(audioSession.mode, .spokenAudio)
        TextToSpeechService.deactivateSupertonicPlaybackAudioSession(
            restoring: originalState
        )
        XCTAssertEqual(audioSession.category, .record)
        XCTAssertEqual(audioSession.mode, .measurement)
    }

    private enum TestError: LocalizedError {
        case microphoneDenied

        var errorDescription: String? { "麦克风权限被拒绝" }
    }
}
