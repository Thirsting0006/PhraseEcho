import Foundation

/// The single frozen iOS catalog for learning languages and translation targets.
/// Region tags are stable cross-platform storage values, not user-selectable
/// regional variants.
public enum SupportedLanguage: String, CaseIterable, Codable, Sendable {
    case arabic = "ar-SA"
    case chinese = "zh-CN"
    case dutch = "nl-NL"
    case english = "en-US"
    case french = "fr-FR"
    case german = "de-DE"
    case hindi = "hi-IN"
    case indonesian = "id-ID"
    case italian = "it-IT"
    case japanese = "ja-JP"
    case korean = "ko-KR"
    case polish = "pl-PL"
    case portuguese = "pt-BR"
    case russian = "ru-RU"
    case spanish = "es-ES"
    case turkish = "tr-TR"
    case ukrainian = "uk-UA"
    case vietnamese = "vi-VN"

    public var code: String { rawValue }

    public var baseLanguageCode: String {
        Locale(identifier: code).language.languageCode?.identifier
            ?? String(code.split(separator: "-").first ?? Substring(code))
    }

    /// The language name is generated in the current interface language, so
    /// the catalog does not need a second set of translated display names.
    public var displayName: String { displayName(for: Self.interfaceLocale(for: .current)) }

    public func displayName(for locale: Locale) -> String {
        locale.localizedString(forLanguageCode: baseLanguageCode)
            ?? Locale(identifier: "en").localizedString(forLanguageCode: baseLanguageCode)
            ?? baseLanguageCode
    }

    /// Returns the locale actually used for the app interface. Unsupported
    /// system languages deliberately use English; Traditional Chinese is not
    /// treated as the provided Simplified Chinese interface.
    public static func interfaceLocale(for locale: Locale) -> Locale {
        let normalized = locale.identifier
            .replacingOccurrences(of: "_", with: "-")
            .lowercased()
        let base = locale.language.languageCode?.identifier.lowercased()
            ?? normalized.split(separator: "-").first.map(String.init)

        guard let base else { return Locale(identifier: "en") }
        switch base {
        case "zh":
            if normalized.contains("hans") || normalized.contains("-cn") || normalized.contains("-sg") {
                return Locale(identifier: "zh-Hans")
            }
            return Locale(identifier: "en")
        case "en", "es", "fr", "de", "ja", "ko":
            return Locale(identifier: base)
        default:
            return Locale(identifier: "en")
        }
    }

    /// Supertonic accepts base language codes for every non-Chinese catalog
    /// entry. Chinese intentionally stays on the Apple speech route.
    public var supertonicLanguageCode: String? {
        self == .chinese ? nil : baseLanguageCode
    }

    /// A short utterance used only for the voice preview control.
    public var speechPreviewText: String? {
        switch self {
        case .arabic: "هذا معاينة للصوت المحدد."
        case .chinese: nil
        case .dutch: "Dit is een voorbeeld van de geselecteerde stem."
        case .english: "This is a preview of the selected voice."
        case .french: "Ceci est un aperçu de la voix sélectionnée."
        case .german: "Dies ist eine Vorschau der ausgewählten Stimme."
        case .hindi: "यह चुनी गई आवाज़ का पूर्वावलोकन है।"
        case .indonesian: "Ini adalah pratinjau suara yang dipilih."
        case .italian: "Questa è un'anteprima della voce selezionata."
        case .japanese: "これは選択した音声のプレビューです。"
        case .korean: "선택한 음성의 미리 듣기입니다."
        case .polish: "To jest podgląd wybranego głosu."
        case .portuguese: "Esta é uma prévia da voz selecionada."
        case .russian: "Это предварительный просмотр выбранного голоса."
        case .spanish: "Esta es una muestra de la voz seleccionada."
        case .turkish: "Bu, seçilen sesin önizlemesidir."
        case .ukrainian: "Це попередній перегляд вибраного голосу."
        case .vietnamese: "Đây là bản xem trước của giọng nói đã chọn."
        }
    }

    /// Strictly parses persisted canonical values. Unknown values remain
    /// unknown instead of silently becoming English or Chinese.
    public static func fromCode(_ code: String) -> SupportedLanguage? {
        allCases.first { $0.code == code }
    }

    /// Resolves the first supported system language by base language code.
    /// The resolved value is not persisted; callers can re-run this when the
    /// system language changes.
    public static func resolveSystemLanguage(preferredLanguages: [String]) -> SupportedLanguage? {
        for preferredLanguage in preferredLanguages {
            let locale = Locale(identifier: preferredLanguage)
            let base = locale.language.languageCode?.identifier
                ?? preferredLanguage.split(whereSeparator: { $0 == "-" || $0 == "_" }).first.map(String.init)
            guard let base else { continue }
            if let language = allCases.first(where: {
                $0.baseLanguageCode.caseInsensitiveCompare(base) == .orderedSame
            }) {
                return language
            }
        }
        return nil
    }
}
