import Foundation
import SwiftData
import XCTest
@testable import PhraseEcho

@MainActor
final class Phase7CapabilitiesTests: XCTestCase {
    func testTranslationPreparationRunsOnlyWhenSessionIsNotReady() async throws {
        let state = AddState(store: try makeStore(), speak: { _, _ in })
        var preparationCount = 0

        let didPrepare = try await state.prepareTranslationIfNeeded(isReady: false) {
            preparationCount += 1
        }

        XCTAssertTrue(didPrepare)
        XCTAssertEqual(preparationCount, 1)

        let didSkip = try await state.prepareTranslationIfNeeded(isReady: true) {
            preparationCount += 1
        }

        XCTAssertFalse(didSkip)
        XCTAssertEqual(preparationCount, 1)
    }

    func testAutomaticTranslationStaleResultAndManualTranslationAreIgnored() async throws {
        let preferences = AppPreferences(userDefaults: UserDefaults(suiteName: "Phase7-" + UUID().uuidString)!)
        preferences.translationTarget = .manual(.chinese)
        let state = AddState(store: try makeStore(), speak: { _, _ in }, preferences: preferences)
        state.selectedLanguage = .english
        state.text = "hello"
        let first = try XCTUnwrap(state.translationRequestIdentity)
        state.translation = "手动翻译"
        XCTAssertFalse(state.applyAutomaticTranslation("自动翻译", for: first))
        XCTAssertEqual(state.translation, "手动翻译")

        state.text = "goodbye"
        let second = try XCTUnwrap(state.translationRequestIdentity)
        XCTAssertFalse(state.applyAutomaticTranslation("旧结果", for: first))
        XCTAssertTrue(state.applyAutomaticTranslation("新结果", for: second))
        XCTAssertEqual(state.translation, "新结果")
    }

    func testTranslationTargetChangeInvalidatesDraftIdentityAndUsesNewTarget() async throws {
        let suite = "Phase7TargetChange-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let preferences = AppPreferences(userDefaults: defaults)
        preferences.translationTarget = .manual(.chinese)
        let state = AddState(
            store: try makeStore(),
            speak: { _, _ in },
            preferences: preferences,
            preferredLanguages: { ["en-US"] }
        )
        state.selectedLanguage = .english
        state.text = "hello"
        let first = try XCTUnwrap(state.translationRequestIdentity)
        XCTAssertEqual(first.target, .chinese)

        state.translationTargetChanged(.manual(.spanish))
        let second = try XCTUnwrap(state.translationRequestIdentity)
        XCTAssertEqual(second.target, .spanish)
        XCTAssertFalse(state.shouldApplyAutomaticTranslation(for: first))
        XCTAssertTrue(state.shouldApplyAutomaticTranslation(for: second))
    }

    func testFollowSystemTargetWithoutSupportedLanguageLeavesNoTranslationIdentity() async throws {
        let suite = "Phase7TargetUnresolved-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let preferences = AppPreferences(userDefaults: defaults)
        preferences.translationTarget = .followSystem
        let state = AddState(
            store: try makeStore(),
            speak: { _, _ in },
            preferences: preferences,
            preferredLanguages: { ["xx-XX"] }
        )
        state.selectedLanguage = .english
        state.text = "hello"

        XCTAssertNil(state.translationRequestIdentity)
        state.refreshAutomaticTranslationRequest()
        XCTAssertEqual(state.translationStatus, .targetUnavailable)
        XCTAssertEqual(state.errorMessage, AppStrings.text("请选择翻译目标"))
    }

    func testChangingToSameLanguageReplacesOldAutomaticTranslationWithOriginalText() async throws {
        let suite = "Phase7SameLanguageTranslation-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let preferences = AppPreferences(userDefaults: defaults)
        preferences.translationTarget = .manual(.chinese)
        let state = AddState(store: try makeStore(), speak: { _, _ in }, preferences: preferences)
        state.selectedLanguage = .english
        state.text = "hello"
        let oldIdentity = try XCTUnwrap(state.translationRequestIdentity)
        XCTAssertTrue(state.applyAutomaticTranslation("你好", for: oldIdentity))

        state.translationTargetChanged(.manual(.english))

        XCTAssertEqual(state.translation, "hello")
        XCTAssertEqual(state.translationStatus, .noTranslationNeeded)
    }

    func testChangingToUnresolvedFollowSystemTargetClearsOldAutomaticTranslation() async throws {
        let suite = "Phase7UnresolvedTranslation-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let preferences = AppPreferences(userDefaults: defaults)
        preferences.translationTarget = .manual(.chinese)
        let state = AddState(
            store: try makeStore(),
            speak: { _, _ in },
            preferences: preferences,
            preferredLanguages: { ["xx-XX"] }
        )
        state.selectedLanguage = .english
        state.text = "hello"
        let oldIdentity = try XCTUnwrap(state.translationRequestIdentity)
        XCTAssertTrue(state.applyAutomaticTranslation("你好", for: oldIdentity))

        state.translationTargetChanged(.followSystem)

        XCTAssertEqual(state.translation, "")
        XCTAssertEqual(state.translationStatus, .targetUnavailable)
        XCTAssertEqual(state.errorMessage, AppStrings.text("请选择翻译目标"))
    }

    func testAsyncAutomaticResultCannotRestoreTranslationAfterOriginalChanges() async throws {
        let suite = "Phase7StaleAutomaticTranslation-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let preferences = AppPreferences(userDefaults: defaults)
        preferences.translationTarget = .manual(.chinese)
        let state = AddState(store: try makeStore(), speak: { _, _ in }, preferences: preferences)
        state.selectedLanguage = .english
        state.text = "hello"
        let oldIdentity = try XCTUnwrap(state.translationRequestIdentity)
        XCTAssertTrue(state.applyAutomaticTranslation("你好", for: oldIdentity))

        state.text = "goodbye"

        XCTAssertFalse(state.applyAutomaticTranslation("旧结果", for: oldIdentity))
        XCTAssertEqual(state.translation, "")
    }

    func testAutomaticTranslationSameLanguageAndFailureKeepVisibleDraft() async throws {
        let preferences = AppPreferences(userDefaults: UserDefaults(suiteName: "Phase7-" + UUID().uuidString)!)
        preferences.translationTarget = .manual(.english)
        let state = AddState(store: try makeStore(), speak: { _, _ in }, preferences: preferences)
        state.selectedLanguage = .english
        state.text = "hello"
        state.refreshAutomaticTranslationRequest()
        XCTAssertEqual(state.translationStatus, .noTranslationNeeded)
        state.translation = "manual"
        let identity = try XCTUnwrap(state.translationRequestIdentity)
        state.failAutomaticTranslation(for: identity, message: "translation failed")
        XCTAssertEqual(state.translation, "manual")
        XCTAssertEqual(state.translationStatus, .idle)

        preferences.translationTarget = .manual(.chinese)
        state.translationTargetChanged(.manual(.chinese))
        state.text = "next"
        let nextIdentity = try XCTUnwrap(state.translationRequestIdentity)
        state.failAutomaticTranslation(for: nextIdentity, message: "translation failed")
        XCTAssertEqual(state.translationStatus, .failed("translation failed"))
    }

    func testRepeatedSameLanguagePairInvalidatesExistingTranslationConfiguration() async throws {
        let preferences = AppPreferences(userDefaults: UserDefaults(suiteName: "Phase7-" + UUID().uuidString)!)
        preferences.translationTarget = .manual(.chinese)
        let state = AddState(store: try makeStore(), speak: { _, _ in }, preferences: preferences)
        state.selectedLanguage = .english
        state.text = "first phrase"
        try await Task.sleep(for: .milliseconds(500))
        let firstConfiguration = try XCTUnwrap(state.translationConfiguration)

        state.text = "second phrase"
        try await Task.sleep(for: .milliseconds(500))
        let secondConfiguration = try XCTUnwrap(state.translationConfiguration)

        XCTAssertEqual(secondConfiguration.source, firstConfiguration.source)
        XCTAssertEqual(secondConfiguration.target, firstConfiguration.target)
        XCTAssertGreaterThan(secondConfiguration.version, firstConfiguration.version)
    }

    func testPhraseStorePersistsPhoneticAndDuplicateBlankKeepsExistingValue() async throws {
        let store = try makeStore()
        try await store.ensureDefaultCategory(now: 1)
        let first = try await store.saveEntry(
            AddEntryInput(language: .english, categoryID: 1, text: "hello", translation: "你好", phonetic: "/həˈloʊ/"),
            now: 2
        )
        XCTAssertEqual(first.entry.phonetic, "/həˈloʊ/")
        let duplicate = try await store.saveEntry(
            AddEntryInput(language: .english, categoryID: 1, text: "hello", translation: "", phonetic: "  "),
            now: 3
        )
        XCTAssertEqual(duplicate.entry.phonetic, "/həˈloʊ/")
    }

    func testAIServiceRejectsMissingKeyWithoutNetworkRequest() async throws {
        let service = AIAnalysisService(session: .shared, readAPIKey: { nil })
        do {
            _ = try await service.analyze(originalText: "hello", source: .english, target: .chinese)
            XCTFail("missing key should fail")
        } catch {
            XCTAssertEqual(error as? AIAnalysisError, .missingAPIKey)
        }
    }

    func testAIServiceReportsKeychainReadFailure() async throws {
        let service = AIAnalysisService(session: .shared, readAPIKey: {
            throw KeychainServiceError.invalidStoredValue
        })
        do {
            _ = try await service.analyze(originalText: "hello", source: .english, target: .chinese)
            XCTFail("keychain read failure should be visible")
        } catch {
            XCTAssertEqual(error as? AIAnalysisError, .keychainReadFailed)
        }
    }

    func testAIRequestUsesFixedEndpointHeadersBodyAndStrictResponse() async throws {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [Phase7URLProtocol.self]
        let service = AIAnalysisService(session: URLSession(configuration: configuration), readAPIKey: { "secret" })
        Phase7URLProtocol.handler = { request in
            XCTAssertEqual(request.url?.path, "/api/v1/chat/completions")
            XCTAssertEqual(request.httpMethod, "POST")
            XCTAssertEqual(request.value(forHTTPHeaderField: "Authorization"), "Bearer secret")
            XCTAssertNil(request.value(forHTTPHeaderField: "HTTP-Referer"))
            let body = try XCTUnwrap(Self.requestBodyData(from: request))
            let object = try XCTUnwrap(JSONSerialization.jsonObject(with: body) as? [String: Any])
            XCTAssertEqual(object["model"] as? String, "google/gemini-2.0-flash-lite-001")
            let messages = try XCTUnwrap(object["messages"] as? [[String: Any]])
            let prompt = try XCTUnwrap(messages.last?["content"] as? String)
            XCTAssertTrue(prompt.contains("en-US"))
            XCTAssertTrue(prompt.contains("zh-CN"))
            XCTAssertTrue(prompt.contains("original_text"))
            XCTAssertFalse(prompt.contains("secret"))
            let response = "{\"choices\":[{\"message\":{\"content\":\"{\\\"original_text\\\":\\\"hello\\\",\\\"corrected_text\\\":\\\"hello\\\",\\\"translation\\\":\\\"你好\\\",\\\"phonetic\\\":\\\"/h/\\\",\\\"grammar_notes\\\":\\\"ok\\\",\\\"is_correction_needed\\\":false}\"}}]}"
            return (HTTPURLResponse(url: request.url!, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json"])!, Data(response.utf8))
        }
        defer { Phase7URLProtocol.handler = nil }
        let result = try await service.analyze(originalText: "hello", source: .english, target: .chinese)
        XCTAssertEqual(result.translation, "你好")
        XCTAssertEqual(result.phonetic, "/h/")
    }

    func testAIResultAppliesCorrectionTranslationPhoneticAndNotes() async throws {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [Phase7URLProtocol.self]
        Phase7URLProtocol.handler = { request in
            let response = "{\"choices\":[{\"message\":{\"content\":\"{\\\"original_text\\\":\\\"hello\\\",\\\"corrected_text\\\":\\\"hello!\\\",\\\"translation\\\":\\\"你好\\\",\\\"phonetic\\\":\\\"/h/\\\",\\\"grammar_notes\\\":\\\"punctuation\\\",\\\"is_correction_needed\\\":true}\"}}]}"
            return (HTTPURLResponse(url: request.url!, statusCode: 200, httpVersion: nil, headerFields: nil)!, Data(response.utf8))
        }
        defer { Phase7URLProtocol.handler = nil }
        let service = AIAnalysisService(session: URLSession(configuration: configuration), readAPIKey: { "secret" })
        let state = AddState(store: try makeStore(), speak: { _, _ in }, aiService: service)
        state.selectedLanguage = .english
        state.text = "hello"
        await state.optimizeWithAI()
        XCTAssertEqual(state.text, "hello!")
        XCTAssertEqual(state.translation, "你好")
        XCTAssertEqual(state.phonetic, "/h/")
        XCTAssertEqual(state.grammarNotes, "punctuation")
        let identity = try XCTUnwrap(state.translationRequestIdentity)
        XCTAssertFalse(state.applyAutomaticTranslation("late automatic result", for: identity))
        XCTAssertEqual(state.translation, "你好")
    }

    func testAIStaleResultIsIgnoredAfterOriginalChanges() async throws {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [Phase7URLProtocol.self]
        Phase7URLProtocol.handler = { request in
            Thread.sleep(forTimeInterval: 0.15)
            let response = "{\"choices\":[{\"message\":{\"content\":\"{\\\"original_text\\\":\\\"hello\\\",\\\"corrected_text\\\":\\\"hello!\\\",\\\"translation\\\":\\\"你好\\\",\\\"phonetic\\\":\\\"/h/\\\",\\\"grammar_notes\\\":\\\"punctuation\\\",\\\"is_correction_needed\\\":true}\"}}]}"
            return (HTTPURLResponse(url: request.url!, statusCode: 200, httpVersion: nil, headerFields: nil)!, Data(response.utf8))
        }
        defer { Phase7URLProtocol.handler = nil }
        let state = AddState(store: try makeStore(), speak: { _, _ in }, aiService: AIAnalysisService(session: URLSession(configuration: configuration), readAPIKey: { "secret" }))
        state.selectedLanguage = .english
        state.text = "hello"
        let task = Task { @MainActor in await state.optimizeWithAI() }
        try await Task.sleep(for: .milliseconds(30))
        state.text = "goodbye"
        await task.value
        XCTAssertEqual(state.text, "goodbye")
        XCTAssertEqual(state.translation, "")
    }

    func testAIHTTPFailureIsVisibleAndDoesNotBlockSave() async throws {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [Phase7URLProtocol.self]
        Phase7URLProtocol.handler = { request in
            (HTTPURLResponse(url: request.url!, statusCode: 429, httpVersion: nil, headerFields: nil)!, Data())
        }
        defer { Phase7URLProtocol.handler = nil }
        let state = AddState(store: try makeStore(), speak: { _, _ in }, aiService: AIAnalysisService(session: URLSession(configuration: configuration), readAPIKey: { "secret" }))
        state.selectedLanguage = .english
        state.text = "hello"
        await state.optimizeWithAI()
        XCTAssertNotNil(state.errorMessage)
        state.categoryID = 1
        try await state.store.ensureDefaultCategory(now: 1)
        let didSave = await state.save()
        XCTAssertTrue(didSave)
    }

    private func makeStore() throws -> PhraseStore {
        let configuration = ModelConfiguration(isStoredInMemoryOnly: true, cloudKitDatabase: .none)
        return PhraseStore(modelContainer: try ModelContainer(for: Category.self, Entry.self, ReviewLog.self, RadioExposure.self, configurations: configuration))
    }

    private static func requestBodyData(from request: URLRequest) -> Data? {
        if let body = request.httpBody {
            return body
        }
        guard let stream = request.httpBodyStream else { return nil }

        stream.open()
        defer { stream.close() }

        var body = Data()
        var buffer = [UInt8](repeating: 0, count: 4 * 1024)
        while stream.hasBytesAvailable {
            let count = buffer.withUnsafeMutableBufferPointer {
                stream.read($0.baseAddress!, maxLength: $0.count)
            }
            guard count > 0 else { return count == 0 ? body : nil }
            body.append(buffer, count: count)
        }
        return body
    }
}

private final class Phase7URLProtocol: URLProtocol {
    static var handler: ((URLRequest) throws -> (HTTPURLResponse, Data))?

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func startLoading() {
        do {
            let (response, data) = try XCTUnwrap(Self.handler?(request))
            client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: data)
            client?.urlProtocolDidFinishLoading(self)
        } catch {
            client?.urlProtocol(self, didFailWithError: error)
        }
    }
    override func stopLoading() {}
}
