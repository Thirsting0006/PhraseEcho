import Foundation
import FluidAudio
import OSLog

enum SupertonicTTSError: Error {
    case unavailable
}

/// Expands only conservative numeric forms for Supertonic synthesis. The
/// original request remains unchanged for Apple speech and fallback routing.
enum SupertonicTextNormalizer {
    private static let spanishLanguageCodes: Set<String> = ["es", "es-es"]
    private static let spanishDollarAmount =
        #"(?:[1-9][0-9]{0,2}(?:\.[0-9]{3})+|0|[1-9][0-9]{0,8})(?:,[0-9]{1,2})?"#
    private static let protectedPatterns = [
        #"[+-]\s*[0-9][0-9.,]*"#, // signed values
        #"[\p{L}_][\p{L}\p{N}_]*(?:[.,:/-][0-9]+)+"#, // prefixed versions and identifiers
        #"[0-9]+(?:[.,:/-][0-9]+)*[\p{L}_]"#, // suffixed versions and identifiers
        #"(?:\+[0-9]{1,3}\s+|[0-9]{3}\s+)[0-9]{3}\s+[0-9]{3,4}"#, // grouped phone
        #"\([0-9]{2,3}\)[ .-]?[0-9]{3}[ .-][0-9]{3,4}"#, // parenthesized phone
        #"\b(?:AUD|BRL|CAD|CHF|CNY|EUR|GBP|INR|JPY|MXN|RMB|USD)\s*[0-9][0-9.,]*\b|[0-9][0-9.,]*\s*(?:AUD|BRL|CAD|CHF|CNY|EUR|GBP|INR|JPY|MXN|RMB|USD)\b"#, // currency codes
        #"[$€£¥₹₽₩]\s*[0-9][0-9.,]*|[0-9][0-9.,]*\s*[$€£¥₹₽₩]"#, // currency symbols
        #"[0-9][0-9.,]*\s*[%°]|[%°]\s*[0-9][0-9.,]*"#, // percentages and degrees
        #"[0-9][0-9.,]*\s*(?:\.\s*)?[ºª]"# // ordinals
    ]

    static func normalize(_ text: String, language: String) -> String {
        guard spanishLanguageCodes.contains(language.lowercased()) else { return text }
        let text = normalizeDollarAmounts(text)
        guard let candidateRegex = try? NSRegularExpression(
            pattern: #"(?<![\p{L}\p{N}_])[0-9](?:[0-9.,:/-]*[0-9])?(?![\p{L}\p{N}_])"#
        ) else { return text }

        let fullRange = NSRange(text.startIndex..., in: text)
        let protectedRanges = protectedPatterns.compactMap { pattern in
            try? NSRegularExpression(pattern: pattern, options: .caseInsensitive)
        }.flatMap { regex in
            regex.matches(in: text, range: fullRange).map(\.range)
        }
        var replacements: [(NSRange, String)] = []
        candidateRegex.enumerateMatches(in: text, range: fullRange) { match, _, _ in
            guard let match,
                  !protectedRanges.contains(where: { NSIntersectionRange(match.range, $0).location != NSNotFound }) else {
                return
            }
            let token = (text as NSString).substring(with: match.range)
            guard let numberString = spanishNumberString(from: token),
                  let spelled = spellOut(numberString) else { return }
            replacements.append((match.range, spelled))
        }

        let mutable = NSMutableString(string: text)
        for (range, replacement) in replacements.reversed() {
            mutable.replaceCharacters(in: range, with: replacement)
        }
        return String(mutable)
    }

    /// A bare dollar sign is ambiguous across Spanish-speaking countries.
    /// PhraseEcho deliberately reads it as US dollars without changing saved text.
    private static func normalizeDollarAmounts(_ text: String) -> String {
        let pattern = #"\$\s*(\#(spanishDollarAmount))(?![0-9,]|\.[0-9])|(?<![0-9.,])(\#(spanishDollarAmount))\s*\$"#
        guard let regex = try? NSRegularExpression(pattern: pattern) else { return text }
        let fullRange = NSRange(text.startIndex..., in: text)
        let matches = regex.matches(in: text, range: fullRange)
        let mutable = NSMutableString(string: text)

        for match in matches.reversed() {
            let amountRange = match.range(at: 1).location != NSNotFound
                ? match.range(at: 1)
                : match.range(at: 2)
            let amount = (text as NSString).substring(with: amountRange)
            guard let spoken = dollarSpeech(for: amount) else { continue }
            mutable.replaceCharacters(in: match.range, with: spoken)
        }
        return String(mutable).replacingOccurrences(of: "$", with: "dólares")
    }

    private static func dollarSpeech(for token: String) -> String? {
        guard let numberString = spanishNumberString(from: token) else { return nil }
        let parts = numberString.split(separator: ".", omittingEmptySubsequences: false)
        guard let wholeToken = parts.first,
              let whole = Int(wholeToken),
              let wholeSpoken = spellOut(String(whole)) else { return nil }

        let dollars: String
        switch whole {
        case 0: dollars = ""
        case 1: dollars = "un dólar"
        default: dollars = "\(wholeSpoken) dólares"
        }

        let fractional = parts.count == 2 ? String(parts[1]) : ""
        let centsToken = fractional.isEmpty ? "0" : fractional.padding(
            toLength: 2,
            withPad: "0",
            startingAt: 0
        )
        guard let cents = Int(centsToken.prefix(2)) else { return nil }
        if cents == 0 {
            return dollars.isEmpty ? "cero dólares" : dollars
        }
        guard let centsSpoken = spellOut(String(cents)) else { return nil }
        let centsPhrase = cents == 1 ? "un centavo" : "\(centsSpoken) centavos"
        return dollars.isEmpty ? centsPhrase : "\(dollars) con \(centsPhrase)"
    }

    /// Accepts plain integers, Spanish thousands grouping, and comma decimals.
    /// Other punctuation-bearing tokens (dates, times, versions, ranges) stay unchanged.
    private static func spanishNumberString(from token: String) -> String? {
        let plainInteger = #"(?:0|[1-9][0-9]{0,8})"#
        let groupedInteger = #"[1-9][0-9]{0,2}(?:\.[0-9]{3})+"#

        if matchesWhole(token, pattern: plainInteger) {
            return token
        }
        if matchesWhole(token, pattern: groupedInteger) {
            let digits = token.replacingOccurrences(of: ".", with: "")
            return digits.count <= 9 ? digits : nil
        }
        guard matchesWhole(
            token,
            pattern: #"(?:\#(plainInteger)|\#(groupedInteger)),[0-9]{1,4}"#
        ) else { return nil }

        let decimal = token
            .replacingOccurrences(of: ".", with: "")
            .replacingOccurrences(of: ",", with: ".")
        let integerDigitCount = decimal.split(
            separator: ".",
            omittingEmptySubsequences: false
        ).first?.count ?? Int.max
        guard integerDigitCount <= 9 else { return nil }
        return decimal
    }

    private static func matchesWhole(_ text: String, pattern: String) -> Bool {
        text.range(of: #"^(?:\#(pattern))$"#, options: .regularExpression) != nil
    }

    private static func spellOut(_ numberString: String) -> String? {
        let formatter = NumberFormatter()
        formatter.locale = Locale(identifier: "es-ES")
        formatter.numberStyle = .spellOut
        let value = NSDecimalNumber(
            string: numberString,
            locale: Locale(identifier: "en_US_POSIX")
        )
        guard value != .notANumber, let result = formatter.string(from: value) else {
            return nil
        }
        return result.replacingOccurrences(of: "\u{00AD}", with: "")
    }
}

@MainActor
/// Shared offline Supertonic service for all supported learning languages.
final class SupertonicTTSService {
    private static let sampleRate = 44_100.0
    private static let modelVariant = "ane-int4"
    private static let preparationLogger = Logger(
        subsystem: "com.thirsting0006.phraseecho",
        category: "SupertonicPreparation"
    )

    static let requiredModelFiles = ModelNames.Supertonic3.requiredFiles(
        veVariant: modelVariant
    )

    private let modelsDirectory: URL
    private let fileManager: FileManager
    private let modelFiles: Set<String>
    private let initializeManager: @MainActor () async throws -> Supertonic3Manager
    private let loadCachedVoiceStyle: @MainActor (SpeechVoicePreference) -> Supertonic3VoiceStyle?
    private let synthesizeSamples: @MainActor (
        Supertonic3Manager,
        String,
        String,
        Supertonic3VoiceStyle
    ) async throws -> [Float]
    private var manager: Supertonic3Manager?
    private var managerPreparationTask: Task<Supertonic3Manager, Error>?
    private var inferencePreparationTask: Task<Void, Error>?
    private var inferenceIsWarm = false
    private var userInferenceInProgress = false
    private var voiceStyles: [SpeechVoicePreference: Supertonic3VoiceStyle] = [:]

    convenience init(fileManager: FileManager = .default) throws {
        guard let applicationSupport = fileManager.urls(
            for: .applicationSupportDirectory,
            in: .userDomainMask
        ).first else {
            throw SupertonicTTSError.unavailable
        }

        let modelsDirectory = applicationSupport
            .appendingPathComponent("PhraseEcho", isDirectory: true)
            .appendingPathComponent("Supertonic3", isDirectory: true)

        try self.init(
            modelsDirectory: modelsDirectory,
            fileManager: fileManager,
            requiredModelFiles: Self.requiredModelFiles,
            initializeManager: {
                let manager = Supertonic3Manager(
                    directory: modelsDirectory,
                    computeUnits: .cpuAndNeuralEngine,
                    vectorEstimator: .default
                )
                try await manager.initialize()
                return manager
            },
            loadCachedVoiceStyle: { voicePreference in
                guard let voice = Supertonic3Voice(name: voicePreference.supertonicVoiceCode) else {
                    return nil
                }
                let styleURL = modelsDirectory
                    .appendingPathComponent(Repo.supertonic3.folderName, isDirectory: true)
                    .appendingPathComponent(voice.fileName)
                guard fileManager.fileExists(atPath: styleURL.path) else { return nil }
                return try? Supertonic3VoiceStyle.load(from: styleURL)
            }
        )
    }

    init(
        modelsDirectory: URL,
        fileManager: FileManager = .default,
        requiredModelFiles: Set<String>,
        initializeManager: @escaping @MainActor () async throws -> Supertonic3Manager,
        loadCachedVoiceStyle: @escaping @MainActor (
            SpeechVoicePreference
        ) -> Supertonic3VoiceStyle? = { _ in nil },
        synthesizeSamples: @escaping @MainActor (
            Supertonic3Manager,
            String,
            String,
            Supertonic3VoiceStyle
        ) async throws -> [Float] = { manager, text, language, style in
            try await manager.synthesize(
                text: text,
                language: language,
                style: style
            ).samples
        }
    ) throws {
        self.modelsDirectory = modelsDirectory
        self.fileManager = fileManager
        modelFiles = requiredModelFiles
        self.initializeManager = initializeManager
        self.loadCachedVoiceStyle = loadCachedVoiceStyle
        self.synthesizeSamples = synthesizeSamples

        try fileManager.createDirectory(
            at: modelsDirectory,
            withIntermediateDirectories: true
        )
        var resourceValues = URLResourceValues()
        resourceValues.isExcludedFromBackup = true
        var directory = modelsDirectory
        try directory.setResourceValues(resourceValues)
    }

    static func cachedModelsAreComplete(
        in modelsDirectory: URL,
        fileManager: FileManager = .default
    ) -> Bool {
        cachedModelsAreComplete(
            in: modelsDirectory,
            requiredFiles: requiredModelFiles,
            fileManager: fileManager
        )
    }

    @discardableResult
    func prewarmIfCached() async throws -> Bool {
        guard Self.cachedModelsAreComplete(
            in: modelsDirectory,
            requiredFiles: modelFiles,
            fileManager: fileManager
        ) else {
            Self.preparationLogger.info("cached-only prepare skipped: model files incomplete")
            return false
        }
        _ = try await preparedManager()
        return true
    }

    @discardableResult
    func prewarmInferenceIfCached(
        text: String,
        language: String,
        voice: SpeechVoicePreference
    ) async throws -> Bool {
        guard Self.cachedModelsAreComplete(
            in: modelsDirectory,
            requiredFiles: modelFiles,
            fileManager: fileManager
        ) else {
            Self.preparationLogger.info("cached inference skipped: model files incomplete")
            return false
        }
        if inferenceIsWarm { return true }
        if userInferenceInProgress { return false }
        if let inferencePreparationTask {
            try await inferencePreparationTask.value
            return true
        }
        guard let style = loadCachedVoiceStyle(voice) else {
            Self.preparationLogger.info("cached inference skipped: voice style missing")
            return false
        }
        voiceStyles[voice] = style
        let manager = try await preparedManager()
        if inferenceIsWarm { return true }
        if userInferenceInProgress { return false }

        let startedAt = ProcessInfo.processInfo.systemUptime
        Self.preparationLogger.info("discarded inference started: language=\(language, privacy: .public)")
        let normalizedText = SupertonicTextNormalizer.normalize(text, language: language)
        let task = Task { @MainActor [synthesizeSamples] in
            _ = try await synthesizeSamples(manager, normalizedText, language, style)
        }
        inferencePreparationTask = task
        do {
            try await task.value
            inferenceIsWarm = true
            inferencePreparationTask = nil
            let milliseconds = (ProcessInfo.processInfo.systemUptime - startedAt) * 1_000
            Self.preparationLogger.info(
                "discarded inference completed: duration=\(milliseconds, privacy: .public) ms"
            )
            return true
        } catch {
            inferencePreparationTask = nil
            throw error
        }
    }

    func synthesize(
        text: String,
        language: String,
        voice: SpeechVoicePreference
    ) async throws -> Data {
        if let inferencePreparationTask {
            _ = try? await inferencePreparationTask.value
        }
        let (manager, style) = try await prepared(voice: voice)
        userInferenceInProgress = true
        defer { userInferenceInProgress = false }
        let normalizedText = SupertonicTextNormalizer.normalize(text, language: language)
        let samples = try await synthesizeSamples(manager, normalizedText, language, style)
        inferenceIsWarm = true
        return try AudioWAV.data(
            from: samples,
            sampleRate: Self.sampleRate,
            normalize: false
        )
    }

    private func prepared(voice: SpeechVoicePreference) async throws -> (
        manager: Supertonic3Manager,
        style: Supertonic3VoiceStyle
    ) {
        if let manager, let voiceStyle = voiceStyles[voice] {
            return (manager, voiceStyle)
        }

        let manager = try await preparedManager()
        guard let supertonicVoice = Supertonic3Voice(name: voice.supertonicVoiceCode) else {
            throw SupertonicTTSError.unavailable
        }
        let style = try await Supertonic3ResourceDownloader.loadVoiceStyle(
            supertonicVoice,
            directory: modelsDirectory
        )
        voiceStyles[voice] = style
        return (manager, style)
    }

    private func preparedManager() async throws -> Supertonic3Manager {
        if let manager { return manager }
        if let managerPreparationTask {
            return try await managerPreparationTask.value
        }

        let startedAt = ProcessInfo.processInfo.systemUptime
        Self.preparationLogger.info("manager initialize started")
        let task = Task { @MainActor [initializeManager] in
            try await initializeManager()
        }
        managerPreparationTask = task
        do {
            let prepared = try await task.value
            manager = prepared
            managerPreparationTask = nil
            let milliseconds = (ProcessInfo.processInfo.systemUptime - startedAt) * 1_000
            Self.preparationLogger.info(
                "manager initialize completed: duration=\(milliseconds, privacy: .public) ms"
            )
            return prepared
        } catch {
            managerPreparationTask = nil
            let milliseconds = (ProcessInfo.processInfo.systemUptime - startedAt) * 1_000
            Self.preparationLogger.error(
                "manager initialize failed: duration=\(milliseconds, privacy: .public) ms"
            )
            throw error
        }
    }

    private static func cachedModelsAreComplete(
        in modelsDirectory: URL,
        requiredFiles: Set<String>,
        fileManager: FileManager
    ) -> Bool {
        let repoDirectory = modelsDirectory.appendingPathComponent(
            Repo.supertonic3.folderName,
            isDirectory: true
        )
        return requiredFiles.allSatisfy { relativePath in
            fileManager.fileExists(
                atPath: repoDirectory.appendingPathComponent(relativePath).path
            )
        }
    }
}
