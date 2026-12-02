import Foundation
import XCTest
@testable import PhraseEcho

final class Phase1DomainTests: XCTestCase {
    private let hour: Int64 = 60 * 60 * 1000
    private let day: Int64 = 24 * 60 * 60 * 1000

    func testSupportedLanguageUsesFrozenCanonicalCodesWithoutUnknownFallback() {
        XCTAssertEqual(SupportedLanguage.allCases.map(\.code), [
            "ar-SA", "zh-CN", "nl-NL", "en-US", "fr-FR", "de-DE", "hi-IN",
            "id-ID", "it-IT", "ja-JP", "ko-KR", "pl-PL", "pt-BR", "ru-RU",
            "es-ES", "tr-TR", "uk-UA", "vi-VN"
        ])
        XCTAssertEqual(SupportedLanguage.fromCode("ja-JP"), .japanese)
        XCTAssertNil(SupportedLanguage.fromCode("ja_JP"))
        XCTAssertNil(SupportedLanguage(rawValue: "unknown"))
        XCTAssertEqual(SupportedLanguage.japanese.baseLanguageCode, "ja")
    }

    func testSupportedLanguageResolvesSystemBasesAndProvidesLocaleNames() {
        XCTAssertEqual(
            SupportedLanguage.resolveSystemLanguage(preferredLanguages: ["pt-PT", "en-GB"]),
            .portuguese
        )
        XCTAssertEqual(
            SupportedLanguage.resolveSystemLanguage(preferredLanguages: ["xx-XX", "ja-JP"]),
            .japanese
        )
        XCTAssertNil(SupportedLanguage.resolveSystemLanguage(preferredLanguages: ["xx-XX", "yy-YY"]))
        XCTAssertEqual(SupportedLanguage.arabic.displayName(for: Locale(identifier: "en")), "Arabic")
        XCTAssertEqual(
            SupportedLanguage.arabic.displayName(for: Locale(identifier: "zh-Hans")),
            Locale(identifier: "zh-Hans").localizedString(forLanguageCode: "ar")
        )
        XCTAssertEqual(SupportedLanguage.interfaceLocale(for: Locale(identifier: "es-MX")).identifier, "es")
        XCTAssertEqual(SupportedLanguage.interfaceLocale(for: Locale(identifier: "zh-Hans-CN")).identifier, "zh-Hans")
        XCTAssertEqual(SupportedLanguage.interfaceLocale(for: Locale(identifier: "zh-Hant-TW")).identifier, "en")
        XCTAssertEqual(SupportedLanguage.interfaceLocale(for: Locale(identifier: "ru-RU")).identifier, "en")
    }

    func testLocalizableCatalogHasSevenLocalesAndMatchingFormatArguments() throws {
        let catalogURL = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent()
            .deletingLastPathComponent()
            .appendingPathComponent("PhraseEcho/Localizable.xcstrings")
        let data = try Data(contentsOf: catalogURL)
        let root = try XCTUnwrap(JSONSerialization.jsonObject(with: data) as? [String: Any])
        let strings = try XCTUnwrap(root["strings"] as? [String: Any])
        let requiredLocales: Set<String> = ["de", "en", "es", "fr", "ja", "ko", "zh-Hans"]
        let translatedLocales: Set<String> = ["de", "es", "fr", "ja", "ko"]
        let universallySharedEnglishKeys: Set<String> = [
            "[ %@ ]", "%@ · %lld", "%lld", "%lld / %lld", "%lld/%lld",
            "OpenRouter API Key", "%@ (%lld)", "%@。%@",
            "新增完成点摘要 %@ %@ %d %@ %d"
        ]
        let naturallySharedEnglishKeys: [String: Set<String>] = [
            "de": ["原文", "短语", "暂停", "Support"],
            "es": ["原文", "7天", "30天"],
            "fr": ["原文", "备注", "短语", "类型", "句子", "暂停"]
        ]
        let nonLocalizedExtractionKeys: Set<String> = [
            "", "\n", "added", "completed", "count", "day",
            "JSON is the complete backup format. CSV is intended for PhraseEcho-formatted data for the current learning language.",
            "series"
        ]
        let unexpectedScriptPatterns = [
            "de": #"[一-龯ぁ-ゟ゠-ヿ가-힣]"#,
            "es": #"[一-龯ぁ-ゟ゠-ヿ가-힣]"#,
            "fr": #"[一-龯ぁ-ゟ゠-ヿ가-힣]"#,
            "ja": #"[가-힣]"#,
            "ko": #"[ぁ-ゟ゠-ヿ]"#
        ]
        XCTAssertEqual(strings.count, 396, "Unexpected Localizable.xcstrings key count")

        for (key, rawEntry) in strings where !nonLocalizedExtractionKeys.contains(key) {
            let entry = try XCTUnwrap(rawEntry as? [String: Any], "Invalid entry for \(key)")
            let localizations = try XCTUnwrap(entry["localizations"] as? [String: Any], "Missing localizations for \(key)")
            XCTAssertEqual(Set(localizations.keys), requiredLocales, "Incomplete locales for \(key)")
            let expectedArguments = formatArguments(in: key)
            let english = try localizedValue(in: localizations, locale: "en", key: key)
            for locale in requiredLocales {
                let value = try localizedValue(in: localizations, locale: locale, key: key)
                XCTAssertEqual(formatArguments(in: value), expectedArguments, "Format arguments differ for \(key) [\(locale)]")
                let mayMatchEnglish = universallySharedEnglishKeys.contains(key)
                    || naturallySharedEnglishKeys[locale, default: []].contains(key)
                if translatedLocales.contains(locale), !mayMatchEnglish {
                    XCTAssertNotEqual(value, english, "English placeholder remains for \(key) [\(locale)]")
                }
                if let pattern = unexpectedScriptPatterns[locale] {
                    XCTAssertNil(
                        value.range(of: pattern, options: .regularExpression),
                        "Unexpected writing system remains for \(key) [\(locale)]"
                    )
                }
            }
        }
    }

    private func localizedValue(
        in localizations: [String: Any],
        locale: String,
        key: String
    ) throws -> String {
        let localization = try XCTUnwrap(localizations[locale] as? [String: Any], "Missing \(locale) value for \(key)")
        let stringUnit = try XCTUnwrap(localization["stringUnit"] as? [String: Any], "Missing \(locale) string unit for \(key)")
        return try XCTUnwrap(stringUnit["value"] as? String, "Missing \(locale) text for \(key)")
    }

    private func formatArguments(in value: String) -> [String] {
        let regex = try! NSRegularExpression(pattern: #"%(?:[0-9]+\$)?(lld|@)|%%"#)
        let range = NSRange(value.startIndex..<value.endIndex, in: value)
        return regex.matches(in: value, range: range).map { match in
            guard match.numberOfRanges > 1,
                  let typeRange = Range(match.range(at: 1), in: value)
            else { return "%%" }
            return String(value[typeRange])
        }.sorted()
    }

    func testTextNormalizerExpandsContractionsPunctuationAndWhitespace() {
        XCTAssertEqual(
            TextNormalizer.normalize("  I'm,  ready!  "),
            "i am ready"
        )
    }

    func testTextNormalizerSupportsUnicodeTranslationAndTypeRules() {
        XCTAssertEqual(TextNormalizer.normalizeTranslation(" ¡Hola, 世界！ "), "hola 世界")
        XCTAssertEqual(TextNormalizer.determineType("学习"), .word)
        XCTAssertEqual(TextNormalizer.determineType("不错啊"), .sentence)
        XCTAssertEqual(TextNormalizer.determineType("hello.world"), .sentence)
        XCTAssertEqual(TextNormalizer.determineType(String(repeating: "a", count: 26)), .sentence)
    }

    func testTextNormalizerMatchesKotlinUnicodeScalarAndUTF16Boundaries() {
        XCTAssertEqual(TextNormalizer.normalize("e\u{301}"), "e")
        XCTAssertEqual(TextNormalizer.normalize("Ⅷ"), "")
        XCTAssertEqual(TextNormalizer.normalize("\u{10400}"), "")
        XCTAssertEqual(TextNormalizer.normalize("hello\u{00A0}world"), "hello\u{00A0}world")
        XCTAssertEqual(TextNormalizer.normalizeTranslation("hello\u{00A0}world"), "hello\u{00A0}world")
        let twelveEmoji = String(repeating: "😀", count: 12)
        let thirteenEmoji = String(repeating: "😀", count: 13)
        XCTAssertEqual(TextNormalizer.determineType(twelveEmoji), .word)
        XCTAssertEqual(TextNormalizer.determineType(thirteenEmoji), .sentence)
        XCTAssertEqual(TextNormalizer.determineType(thirteenEmoji + "a"), .sentence)
    }

    func testReviewEngineV52FirstReviewAlwaysFourHours() {
        for grade in [ReviewGrade.forgot, .fuzzy, .good] {
            let result = ReviewEngine.calculate(context: ReviewContext(currentInterval: 0, currentEf: 2.5, maxLevelReached: 1, grade: grade, currentStreak: 0, totalReviews: 0))
            XCTAssertEqual(result.nextInterval, 4 * hour)
            XCTAssertEqual(result.newLevel, 1)
        }
    }

    func testReviewEngineV52GoodUsesFixedTripleWithoutFloorOrLateBoost() {
        let short = ReviewEngine.calculate(context: ReviewContext(currentInterval: 4 * hour, currentEf: 2.5, maxLevelReached: 1, grade: .good, currentStreak: 1, totalReviews: 3))
        XCTAssertEqual(short.nextInterval, 12 * hour); XCTAssertEqual(short.newLevel, 2); XCTAssertEqual(short.newMaxLevelReached, 2); XCTAssertEqual(short.newStreak, 2)
        let late = ReviewEngine.calculate(context: ReviewContext(currentInterval: 2 * day, currentEf: 3.0, maxLevelReached: 2, grade: .good, currentStreak: 0, totalReviews: 15))
        XCTAssertEqual(late.nextInterval, 6 * day)
        let noFloor = ReviewEngine.calculate(context: ReviewContext(currentInterval: day, currentEf: 2.5, maxLevelReached: 5, grade: .good, currentStreak: 0, totalReviews: 3))
        XCTAssertEqual(noFloor.nextInterval, 3 * day); XCTAssertEqual(noFloor.newLevel, 3); XCTAssertEqual(noFloor.newMaxLevelReached, 5)
        let long = ReviewEngine.calculate(context: ReviewContext(currentInterval: 10 * day, currentEf: 2.5, maxLevelReached: 4, grade: .good, currentStreak: 0, totalReviews: 3))
        XCTAssertEqual(long.nextInterval, 30 * day); XCTAssertEqual(long.newLevel, 5)
        let huge = ReviewEngine.calculate(context: ReviewContext(currentInterval: Int64.max / 2, currentEf: 2.5, maxLevelReached: 5, grade: .good, currentStreak: 0, totalReviews: 3))
        XCTAssertEqual(huge.nextInterval, Int64.max)
    }

    func testReviewEngineV52FailureIntervalsAreBounded() {
        let fuzzyShort = ReviewEngine.calculate(context: ReviewContext(currentInterval: 4 * hour, currentEf: 2.5, maxLevelReached: 1, grade: .fuzzy, currentStreak: 2, totalReviews: 3))
        XCTAssertEqual(fuzzyShort.nextInterval, day); XCTAssertEqual(fuzzyShort.newLevel, 2); XCTAssertEqual(fuzzyShort.newStreak, 0)
        let fuzzyMiddle = ReviewEngine.calculate(context: ReviewContext(currentInterval: 2 * day, currentEf: 2.5, maxLevelReached: 2, grade: .fuzzy, currentStreak: 0, totalReviews: 3))
        XCTAssertEqual(fuzzyMiddle.nextInterval, 2 * day)
        let fuzzyLong = ReviewEngine.calculate(context: ReviewContext(currentInterval: 20 * day, currentEf: 2.5, maxLevelReached: 4, grade: .fuzzy, currentStreak: 0, totalReviews: 3))
        XCTAssertEqual(fuzzyLong.nextInterval, 3 * day); XCTAssertEqual(fuzzyLong.newLevel, 3); XCTAssertEqual(fuzzyLong.newMaxLevelReached, 4)
        let forgotShort = ReviewEngine.calculate(context: ReviewContext(currentInterval: 4 * hour, currentEf: 2.5, maxLevelReached: 1, grade: .forgot, currentStreak: 3, totalReviews: 3))
        XCTAssertEqual(forgotShort.nextInterval, day); XCTAssertEqual(forgotShort.newStreak, 0)
        let forgotLong = ReviewEngine.calculate(context: ReviewContext(currentInterval: 20 * day, currentEf: 2.5, maxLevelReached: 4, grade: .forgot, currentStreak: 0, totalReviews: 3))
        XCTAssertEqual(forgotLong.nextInterval, day); XCTAssertEqual(forgotLong.newMaxLevelReached, 4)
    }

    func testReviewEngineV52ReturnsEfUnchanged() {
        for grade in [ReviewGrade.forgot, .fuzzy, .good] {
            let result = ReviewEngine.calculate(context: ReviewContext(currentInterval: 2 * day, currentEf: 2.37, maxLevelReached: 2, grade: grade, currentStreak: 0, lastGrade: .fuzzy, totalReviews: 3))
            XCTAssertEqual(result.nextEf, 2.37)
        }
    }

    func testReviewEngineV54NoNewCoolingAndRepeatedForgot() {
        for grade in [ReviewGrade.forgot, .fuzzy] {
            let formerTrigger = ReviewEngine.calculate(context: ReviewContext(currentInterval: 2 * day, currentEf: 2.0, maxLevelReached: 2, grade: grade, currentStreak: 0, lastGrade: .fuzzy, totalReviews: 11, entryLevel: 2))
            XCTAssertEqual(formerTrigger.nextInterval, grade == .forgot ? day : 2 * day)
            XCTAssertEqual(formerTrigger.newLevel, 2)
        }
        let repeatedForgot = ReviewEngine.calculate(context: ReviewContext(currentInterval: day, currentEf: 2.0, maxLevelReached: 2, grade: .forgot, currentStreak: 0, lastGrade: .forgot, totalReviews: 20, entryLevel: 2))
        XCTAssertEqual(repeatedForgot.nextInterval, 3 * day); XCTAssertEqual(repeatedForgot.newLevel, 3); XCTAssertEqual(repeatedForgot.newStreak, 0)
        let firstForgotAfterNil = ReviewEngine.calculate(context: ReviewContext(currentInterval: 2 * day, currentEf: 2.0, maxLevelReached: 2, grade: .forgot, currentStreak: 0, totalReviews: 3))
        XCTAssertEqual(firstForgotAfterNil.nextInterval, day)
        let goodHighCount = ReviewEngine.calculate(context: ReviewContext(currentInterval: 2 * day, currentEf: 2.0, maxLevelReached: 2, grade: .good, currentStreak: 0, totalReviews: 20, entryLevel: 2))
        XCTAssertEqual(goodHighCount.nextInterval, 6 * day)
    }

    func testReviewEngineLegacyCoolingReturn() {
        for grade in [ReviewGrade.forgot, .fuzzy] {
            let returned = ReviewEngine.calculate(context: ReviewContext(currentInterval: 30 * day, currentEf: 2.0, maxLevelReached: 2, grade: grade, currentStreak: 0, lastGrade: .forgot, totalReviews: 20, entryLevel: 2))
            XCTAssertEqual(returned.nextInterval, 24 * hour); XCTAssertEqual(returned.newLevel, 2); XCTAssertEqual(returned.newMaxLevelReached, 2)
        }
        let returnedGood = ReviewEngine.calculate(context: ReviewContext(currentInterval: 30 * day, currentEf: 2.5, maxLevelReached: 2, grade: .good, currentStreak: 0, totalReviews: 15, entryLevel: 2))
        XCTAssertEqual(returnedGood.nextInterval, 3 * day); XCTAssertEqual(returnedGood.newLevel, 3); XCTAssertEqual(returnedGood.newMaxLevelReached, 3)
        let unknownLevel = ReviewEngine.calculate(context: ReviewContext(currentInterval: 30 * day, currentEf: 2.5, maxLevelReached: 2, grade: .good, currentStreak: 0, totalReviews: 15))
        XCTAssertEqual(unknownLevel.nextInterval, 90 * day); XCTAssertEqual(unknownLevel.newLevel, 5)
    }

    func testReviewEngineMapsIntervalBoundaries() {
        XCTAssertEqual(ReviewEngine.mapIntervalToLevel(12 * hour - 1), 1)
        XCTAssertEqual(ReviewEngine.mapIntervalToLevel(12 * hour), 2)
        XCTAssertEqual(ReviewEngine.mapIntervalToLevel(3 * day), 3)
        XCTAssertEqual(ReviewEngine.mapIntervalToLevel(7 * day), 4)
        XCTAssertEqual(ReviewEngine.mapIntervalToLevel(21 * day), 5)
    }

    func testReviewQueuePolicyFiltersPartitionsSortsAndSweepsWithoutDuplicates() {
        let now: Int64 = 1_000_000
        let candidates = [
            ReviewQueueCandidate(id: 1, languageCode: "en-US", categoryID: 7, nextReviewAt: now - 10, isMastered: false, totalReviews: 5, currentInterval: 5 * day, lastGrade: .good, lastReviewedAt: 0, maxLevelReached: 3, correctReviews: 3, easinessFactor: 2.5),
            ReviewQueueCandidate(id: 2, languageCode: "en-US", categoryID: 7, nextReviewAt: now - 20, isMastered: false, totalReviews: 2, currentInterval: 2 * day, lastGrade: .forgot, lastReviewedAt: now - hour, maxLevelReached: 1, correctReviews: 0, easinessFactor: 2.5),
            ReviewQueueCandidate(id: 3, languageCode: "en-US", categoryID: 7, nextReviewAt: now - 30, isMastered: true, totalReviews: 5, currentInterval: 2 * day, lastGrade: .forgot, lastReviewedAt: now - hour, maxLevelReached: 5, correctReviews: 4, easinessFactor: 2.5),
            ReviewQueueCandidate(id: 4, languageCode: "es-ES", categoryID: 7, nextReviewAt: now - 40, isMastered: false, totalReviews: 2, currentInterval: 2 * day, lastGrade: .forgot, lastReviewedAt: now - hour, maxLevelReached: 1, correctReviews: 0, easinessFactor: 2.5),
            ReviewQueueCandidate(id: 5, languageCode: "en-US", categoryID: 8, nextReviewAt: now - 50, isMastered: false, totalReviews: 2, currentInterval: 2 * day, lastGrade: .forgot, lastReviewedAt: now - hour, maxLevelReached: 1, correctReviews: 0, easinessFactor: 2.5),
            ReviewQueueCandidate(id: 6, languageCode: "en-US", categoryID: 7, nextReviewAt: now + 2 * hour, isMastered: false, totalReviews: 5, currentInterval: 12 * hour, lastGrade: .good, lastReviewedAt: 0, maxLevelReached: 3, correctReviews: 3, easinessFactor: 2.5),
            ReviewQueueCandidate(id: 7, languageCode: "en-US", categoryID: 7, nextReviewAt: now + 9 * hour, isMastered: false, totalReviews: 5, currentInterval: 12 * hour, lastGrade: .good, lastReviewedAt: 0, maxLevelReached: 3, correctReviews: 3, easinessFactor: 2.5),
            ReviewQueueCandidate(id: 8, languageCode: "en-US", categoryID: 7, nextReviewAt: now + hour, isMastered: false, totalReviews: 5, currentInterval: 11 * hour, lastGrade: .good, lastReviewedAt: 0, maxLevelReached: 3, correctReviews: 3, easinessFactor: 2.5),
            ReviewQueueCandidate(id: 6, languageCode: "en-US", categoryID: 7, nextReviewAt: now + 3 * hour, isMastered: false, totalReviews: 5, currentInterval: 12 * hour, lastGrade: .good, lastReviewedAt: 0, maxLevelReached: 3, correctReviews: 3, easinessFactor: 2.5)
        ]

        let queue = ReviewQueuePolicy.buildQueue(
            candidates: candidates,
            language: .english,
            categoryID: 7,
            now: now,
            batchSize: 3,
            habitAware: true
        )
        XCTAssertEqual(queue.map(\.id), [2, 1, 6])
    }

    func testReviewQueuePolicyUsesRecoveryCandidatesToFillDefaultTwenty() {
        let now: Int64 = 1_000_000
        var candidates: [ReviewQueueCandidate] = []
        for index in 0..<25 {
            let ordinary = index < 3
            candidates.append(ReviewQueueCandidate(
                id: Int64(index), languageCode: "en-US", categoryID: 1,
                nextReviewAt: now - Int64(index), isMastered: false,
                totalReviews: ordinary ? 2 : 5, currentInterval: ordinary ? 2 * day : 5 * day,
                lastGrade: ordinary ? ReviewGrade.forgot : ReviewGrade.good,
                lastReviewedAt: ordinary ? now - hour : 0, maxLevelReached: 1,
                correctReviews: 0, easinessFactor: 2.5
            ))
        }
        let queue = ReviewQueuePolicy.buildQueue(candidates: candidates, language: .english, now: now)
        XCTAssertEqual(queue.count, 20)
        XCTAssertEqual(Array(queue.prefix(3)).map(\.id), [2, 1, 0])
        XCTAssertEqual(Set(queue.map(\.id)).count, 20)
    }

    func testReviewQueuePolicyKeepsFirstTwoRecentGoodOpportunitiesProtectedAndStopsAfterThird() {
        let now: Int64 = 100 * day
        let firstGood = ReviewQueueCandidate(
            id: 1, languageCode: "en-US", categoryID: 1,
            nextReviewAt: now - 1, isMastered: false,
            totalReviews: 1, currentInterval: 4 * hour,
            lastGrade: .good, lastReviewedAt: now - 4 * hour,
            maxLevelReached: 1, correctReviews: 1, easinessFactor: 2.6,
            directCapturedAt: now - day, formalReviewCount: 1
        )
        let secondGood = ReviewQueueCandidate(
            id: 3, languageCode: "en-US", categoryID: 1,
            nextReviewAt: now - 3, isMastered: false,
            totalReviews: 2, currentInterval: 10 * hour,
            lastGrade: .good, lastReviewedAt: now - 10 * hour,
            maxLevelReached: 1, correctReviews: 2, easinessFactor: 2.7,
            directCapturedAt: now - day, formalReviewCount: 2
        )
        let thirdOpportunityCompleted = ReviewQueueCandidate(
            id: 4, languageCode: "en-US", categoryID: 1,
            nextReviewAt: now - 4, isMastered: false,
            totalReviews: 3, currentInterval: 20 * hour,
            lastGrade: .good, lastReviewedAt: now - 20 * hour,
            maxLevelReached: 2, correctReviews: 3, easinessFactor: 2.8,
            directCapturedAt: now - day, formalReviewCount: 3
        )
        let olderActiveFuzzy = ReviewQueueCandidate(
            id: 2, languageCode: "en-US", categoryID: 1,
            nextReviewAt: now - 2, isMastered: false,
            totalReviews: 4, currentInterval: day,
            lastGrade: .fuzzy, lastReviewedAt: now - day,
            maxLevelReached: 2, correctReviews: 1, easinessFactor: 2.3
        )

        let queue = ReviewQueuePolicy.buildQueue(
            candidates: [olderActiveFuzzy, thirdOpportunityCompleted, firstGood, secondGood],
            language: .english,
            now: now,
            batchSize: 4,
            habitAware: false
        )

        XCTAssertEqual(queue.map(\.id), [3, 1, 2, 4])
    }

    func testReviewQueuePolicyUsesOrdinaryThenNewestRecoveryAndExcludesCompleted() {
        let now: Int64 = 100 * day
        let candidates = [
            ReviewQueueCandidate(id: 1, languageCode: "en-US", categoryID: 1, nextReviewAt: now - 1, isMastered: false, totalReviews: 0, currentInterval: 10 * day, lastGrade: .good, lastReviewedAt: 0, maxLevelReached: 1, correctReviews: 0, easinessFactor: 2.5),
            ReviewQueueCandidate(id: 2, languageCode: "en-US", categoryID: 1, nextReviewAt: now - 2, isMastered: false, totalReviews: 5, currentInterval: 1 * day, lastGrade: .good, lastReviewedAt: 0, maxLevelReached: 3, correctReviews: 4, easinessFactor: 2.5),
            ReviewQueueCandidate(id: 3, languageCode: "en-US", categoryID: 1, nextReviewAt: now - 3, isMastered: false, totalReviews: 5, currentInterval: 10 * day, lastGrade: .forgot, lastReviewedAt: now - hour, maxLevelReached: 3, correctReviews: 2, easinessFactor: 2.0),
            ReviewQueueCandidate(id: 4, languageCode: "en-US", categoryID: 1, nextReviewAt: now - 4, isMastered: false, totalReviews: 10, currentInterval: 10 * day, lastGrade: .good, lastReviewedAt: 0, maxLevelReached: 4, correctReviews: 8, easinessFactor: 2.3),
            ReviewQueueCandidate(id: 5, languageCode: "en-US", categoryID: 1, nextReviewAt: now - 5, isMastered: true, totalReviews: 0, currentInterval: 1 * day, lastGrade: nil, lastReviewedAt: 0, maxLevelReached: 1, correctReviews: 0, easinessFactor: 1.3),
            ReviewQueueCandidate(id: 6, languageCode: "en-US", categoryID: 1, nextReviewAt: now - 6, isMastered: false, totalReviews: 5, currentInterval: 10 * day, lastGrade: .good, lastReviewedAt: now - hour, maxLevelReached: 3, correctReviews: 3, easinessFactor: 2.0),
            ReviewQueueCandidate(id: 7, languageCode: "en-US", categoryID: 1, nextReviewAt: now - 7, isMastered: false, totalReviews: 12, currentInterval: 30 * day, lastGrade: .forgot, lastReviewedAt: 0, maxLevelReached: 2, correctReviews: 2, easinessFactor: 2.0)
        ]
        let queue = ReviewQueuePolicy.buildQueue(candidates: candidates, language: .english, now: now, batchSize: 5, habitAware: false)
        XCTAssertEqual(queue.map(\.id), [3, 1, 2, 4, 6])
    }

}
