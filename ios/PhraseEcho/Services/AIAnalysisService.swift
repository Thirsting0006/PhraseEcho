import Foundation

public struct AIAnalysisResult: Codable, Equatable, Sendable {
    public let originalText: String
    public let correctedText: String
    public let translation: String
    public let phonetic: String
    public let grammarNotes: String
    public let isCorrectionNeeded: Bool

    public init(
        originalText: String,
        correctedText: String,
        translation: String,
        phonetic: String,
        grammarNotes: String,
        isCorrectionNeeded: Bool
    ) {
        self.originalText = originalText
        self.correctedText = correctedText
        self.translation = translation
        self.phonetic = phonetic
        self.grammarNotes = grammarNotes
        self.isCorrectionNeeded = isCorrectionNeeded
    }

    enum CodingKeys: String, CodingKey {
        case originalText = "original_text"
        case correctedText = "corrected_text"
        case translation
        case phonetic
        case grammarNotes = "grammar_notes"
        case isCorrectionNeeded = "is_correction_needed"
    }
}

public enum AIAnalysisError: Error, Equatable, Sendable {
    case missingAPIKey
    case keychainReadFailed
    case requestTooLarge
    case responseTooLarge
    case emptyChoices
    case malformedResponse
    case httpStatus(Int)
    case timedOut
    case cancelled
}

extension AIAnalysisError: LocalizedError {
    public var errorDescription: String? {
        switch self {
        case .missingAPIKey: AppStrings.text("未配置 OpenRouter API Key")
        case .keychainReadFailed: AppStrings.text("无法读取 OpenRouter API Key")
        case .requestTooLarge: AppStrings.text("AI 请求内容过长")
        case .responseTooLarge: AppStrings.text("AI 返回内容过大")
        case .emptyChoices: AppStrings.text("AI 返回为空")
        case .malformedResponse: AppStrings.text("AI 返回格式无效")
        case .httpStatus(let status): String(localized: "AI 请求失败（HTTP \(status)）")
        case .timedOut: AppStrings.text("AI 请求超时")
        case .cancelled: AppStrings.text("AI 请求已取消")
        }
    }
}

/// The only network boundary for the manually-triggered Phase 7 AI action.
/// It intentionally has no protocol or background retry layer: the caller
/// owns cancellation and decides whether a result is still current.
public final class AIAnalysisService: @unchecked Sendable {
    public static let endpoint = URL(string: "https://openrouter.ai/api/v1/chat/completions")!
    public static let model = "google/gemini-2.0-flash-lite-001"

    private static let maxRequestBytes = 32 * 1024
    private static let maxResponseBytes = 256 * 1024
    private let readAPIKey: @Sendable () throws -> String?
    private let session: URLSession

    public init(keychain: KeychainService = KeychainService(), session: URLSession = .shared) {
        self.readAPIKey = { try keychain.readAPIKey() }
        self.session = session
    }

    init(
        session: URLSession,
        readAPIKey: @escaping @Sendable () throws -> String?
    ) {
        self.readAPIKey = readAPIKey
        self.session = session
    }

    public func analyze(
        originalText: String,
        source: SupportedLanguage,
        target: SupportedLanguage
    ) async throws -> AIAnalysisResult {
        try Task.checkCancellation()
        let text = originalText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { throw AIAnalysisError.malformedResponse }

        let apiKey: String
        do {
            guard let value = try readAPIKey()?.trimmingCharacters(in: .whitespacesAndNewlines), !value.isEmpty else {
                throw AIAnalysisError.missingAPIKey
            }
            apiKey = value
        } catch let error as AIAnalysisError {
            throw error
        } catch {
            throw AIAnalysisError.keychainReadFailed
        }

        var request = URLRequest(url: Self.endpoint)
        request.httpMethod = "POST"
        request.timeoutInterval = 30
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("Bearer " + apiKey, forHTTPHeaderField: "Authorization")

        let prompt = """
        Analyze this language-learning phrase. The canonical source language is \(source.code), and the translation target language is \(target.code). Return ONLY a JSON object with exactly these fields and types: original_text (string), corrected_text (string), translation (string), phonetic (string), grammar_notes (string), is_correction_needed (boolean). Do not use Markdown fences.
        {"original_text":\(jsonString(text)),"source_language":"\(source.code)","target_language":"\(target.code)"}
        """
        let body = OpenRouterRequest(
            model: Self.model,
            messages: [
                .init(role: "system", content: "You are a strict JSON language assistant."),
                .init(role: "user", content: prompt)
            ],
            responseFormat: .init(type: "json_object")
        )
        let bodyData: Data
        do {
            bodyData = try JSONEncoder().encode(body)
        } catch {
            throw AIAnalysisError.malformedResponse
        }
        guard bodyData.count <= Self.maxRequestBytes else { throw AIAnalysisError.requestTooLarge }
        request.httpBody = bodyData

        let data: Data
        let response: URLResponse
        do {
            (data, response) = try await session.data(for: request)
        } catch is CancellationError {
            throw AIAnalysisError.cancelled
        } catch let error as NSError where error.domain == NSURLErrorDomain && error.code == NSURLErrorCancelled {
            throw AIAnalysisError.cancelled
        } catch let error as NSError where error.domain == NSURLErrorDomain && error.code == NSURLErrorTimedOut {
            throw AIAnalysisError.timedOut
        } catch {
            throw error
        }
        try Task.checkCancellation()
        guard let http = response as? HTTPURLResponse else { throw AIAnalysisError.malformedResponse }
        guard (200...299).contains(http.statusCode) else { throw AIAnalysisError.httpStatus(http.statusCode) }
        guard data.count <= Self.maxResponseBytes else { throw AIAnalysisError.responseTooLarge }
        guard !data.isEmpty else { throw AIAnalysisError.malformedResponse }

        let envelope: OpenRouterResponse
        do {
            envelope = try JSONDecoder().decode(OpenRouterResponse.self, from: data)
        } catch {
            throw AIAnalysisError.malformedResponse
        }
        guard let content = envelope.choices.first?.message.content else {
            throw AIAnalysisError.emptyChoices
        }
        guard !content.contains("```") else { throw AIAnalysisError.malformedResponse }

        let result: AIAnalysisResult
        do {
            result = try JSONDecoder().decode(AIAnalysisResult.self, from: Data(content.utf8))
        } catch {
            throw AIAnalysisError.malformedResponse
        }
        guard !result.originalText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
              result.originalText == text,
              (!result.correctedText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || !result.isCorrectionNeeded),
              result.correctedText.utf16.count <= 500,
              result.translation.utf16.count <= 1_000,
              result.phonetic.utf16.count <= 1_000,
              result.grammarNotes.utf16.count <= 4_000
        else {
            throw AIAnalysisError.malformedResponse
        }
        return result
    }

    private func jsonString(_ value: String) -> String {
        guard let data = try? JSONEncoder().encode(value) else { return "\"\"" }
        return String(decoding: data, as: UTF8.self)
    }
}

private struct OpenRouterRequest: Encodable {
    let model: String
    let messages: [Message]
    let responseFormat: ResponseFormat

    enum CodingKeys: String, CodingKey {
        case model
        case messages
        case responseFormat = "response_format"
    }

    struct Message: Encodable {
        let role: String
        let content: String
    }

    struct ResponseFormat: Encodable {
        let type: String
    }
}

private struct OpenRouterResponse: Decodable {
    let choices: [Choice]

    struct Choice: Decodable {
        let message: Message
    }

    struct Message: Decodable {
        let content: String
    }
}
