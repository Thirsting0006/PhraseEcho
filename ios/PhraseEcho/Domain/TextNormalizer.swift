/// The two values produced by Android's text-type detector.
public enum EntryType: String, Codable, Sendable {
    case word
    case sentence

}

/// Pure text normalization and type detection rules.
public enum TextNormalizer {
    private static let contractions: [(String, String)] = [
        ("i'm", "i am"), ("he's", "he is"), ("she's", "she is"),
        ("it's", "it is"), ("that's", "that is"), ("what's", "what is"),
        ("there's", "there is"), ("here's", "here is"), ("we're", "we are"),
        ("you're", "you are"), ("they're", "they are"), ("i've", "i have"),
        ("we've", "we have"), ("you've", "you have"), ("they've", "they have"),
        ("i'll", "i will"), ("he'll", "he will"), ("she'll", "she will"),
        ("we'll", "we will"), ("you'll", "you will"), ("they'll", "they will"),
        ("i'd", "i would"), ("he'd", "he would"), ("she'd", "she would"),
        ("we'd", "we would"), ("you'd", "you would"), ("they'd", "they would"),
        ("isn't", "is not"), ("aren't", "are not"), ("wasn't", "was not"),
        ("weren't", "were not"), ("hasn't", "has not"), ("haven't", "have not"),
        ("hadn't", "had not"), ("doesn't", "does not"), ("don't", "do not"),
        ("didn't", "did not"), ("won't", "will not"), ("wouldn't", "would not"),
        ("shouldn't", "should not"), ("couldn't", "could not"), ("can't", "cannot"),
        ("mightn't", "might not"), ("mustn't", "must not")
    ]

    public static func normalize(_ input: String) -> String {
        var text = input.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        for (short, expanded) in contractions {
            text = text.replacingOccurrences(of: short, with: expanded)
        }
        var filtered: [Unicode.Scalar] = []
        for codeUnit in text.utf16 {
            guard let scalar = Unicode.Scalar(codeUnit) else { continue }
            if isLetterOrDigit(scalar) || isKotlinWhitespace(scalar) {
                filtered.append(scalar)
            }
        }
        return normalizeWhitespace(String(String.UnicodeScalarView(filtered)))
    }

    public static func normalizeTranslation(_ input: String) -> String {
        let withoutPunctuation = input.lowercased().unicodeScalars.filter { scalar in
            !isPunctuationOrSymbol(scalar)
        }
        return normalizeWhitespace(String(String.UnicodeScalarView(withoutPunctuation)))
    }

    public static func determineType(_ text: String) -> EntryType {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.contains(" ") { return .sentence }

        let sentencePunctuation: Set<Character> = [
            ".", "!", "?", ";", ":", "。", "！", "？", "；", "：", "、", "，", "¡", "¿"
        ]
        if trimmed.contains(where: sentencePunctuation.contains) { return .sentence }

        let hasCJK = trimmed.unicodeScalars.contains { scalar in
            switch scalar.value {
            case 0x4E00...0x9FFF, 0x3040...0x309F, 0x30A0...0x30FF, 0xAC00...0xD7AF:
                true
            default:
                false
            }
        }
        if hasCJK {
            return trimmed.utf16.count > 2 ? .sentence : .word
        }
        return trimmed.utf16.count > 25 ? .sentence : .word
    }

    private static func normalizeWhitespace(_ input: String) -> String {
        let scalars = Array(input.unicodeScalars)
        var start = 0
        var end = scalars.count
        while start < end && isKotlinWhitespace(scalars[start]) { start += 1 }
        while end > start && isKotlinWhitespace(scalars[end - 1]) { end -= 1 }

        var result: [Unicode.Scalar] = []
        var inAsciiWhitespace = false
        for scalar in scalars[start..<end] {
            if isAsciiRegexWhitespace(scalar) {
                if !inAsciiWhitespace {
                    result.append(" ")
                    inAsciiWhitespace = true
                }
            } else {
                result.append(scalar)
                inAsciiWhitespace = false
            }
        }
        return String(String.UnicodeScalarView(result))
    }

    private static func isKotlinWhitespace(_ scalar: Unicode.Scalar) -> Bool {
        switch scalar.value {
        case 9...13, 28...32:
            return true
        default:
            switch scalar.properties.generalCategory {
            case .spaceSeparator, .lineSeparator, .paragraphSeparator:
                return true
            default:
                return false
            }
        }
    }

    private static func isLetterOrDigit(_ scalar: Unicode.Scalar) -> Bool {
        switch scalar.properties.generalCategory {
        case .uppercaseLetter, .lowercaseLetter, .titlecaseLetter,
             .modifierLetter, .otherLetter, .decimalNumber:
            return true
        default:
            return false
        }
    }

    private static func isAsciiRegexWhitespace(_ scalar: Unicode.Scalar) -> Bool {
        scalar.value == 0x20 || (0x09...0x0D).contains(scalar.value)
    }

    private static func isPunctuationOrSymbol(_ scalar: Unicode.Scalar) -> Bool {
        switch scalar.properties.generalCategory {
        case .connectorPunctuation, .dashPunctuation, .openPunctuation,
             .closePunctuation, .initialPunctuation, .finalPunctuation,
             .otherPunctuation, .mathSymbol, .currencySymbol,
             .modifierSymbol, .otherSymbol:
            return true
        default:
            return false
        }
    }
}
