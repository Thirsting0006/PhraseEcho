import Foundation

/// The global voice choice used by Supertonic-backed learning languages.
/// Chinese deliberately remains on the system speech route.
public enum SpeechVoicePreference: String, CaseIterable, Codable, Hashable, Sendable {
    case male
    case female

    public var supertonicVoiceCode: String {
        switch self {
        case .male: "M1"
        case .female: "F1"
        }
    }
}

/// The independent target used for new automatic translations and explicit AI
/// analysis. It never changes the interface language or saved Entry data.
public enum TranslationTarget: Equatable, Codable, Hashable, Sendable {
    case followSystem
    case manual(SupportedLanguage)

    fileprivate var persistedValue: String {
        switch self {
        case .followSystem: "followSystem"
        case .manual(let language): language.code
        }
    }

    fileprivate static func fromPersistedValue(_ value: String) -> TranslationTarget? {
        if value == "followSystem" { return .followSystem }
        guard let language = SupportedLanguage.fromCode(value) else { return nil }
        return .manual(language)
    }

    public func resolved(preferredLanguages: [String]) -> SupportedLanguage? {
        switch self {
        case .followSystem:
            SupportedLanguage.resolveSystemLanguage(preferredLanguages: preferredLanguages)
        case .manual(let language):
            language
        }
    }
}

/// The small, concrete UserDefaults boundary for ordinary app preferences.
/// Secrets intentionally do not have a representation in this type.
public final class AppPreferences: @unchecked Sendable {
    private let userDefaults: UserDefaults

    private enum Key {
        static let learningLanguage = "learningLanguage"
        static let nativeLanguage = "nativeLanguage"
        static let translationTarget = "translationTarget"
        static let addCategoryID = "addCategoryID"
        static let aiTranslationEnabled = "aiTranslationEnabled"
        static let reviewCategoryID = "reviewCategoryID"
        static let statisticsCategoryID = "statisticsCategoryID"
        static let statisticsTrendPeriod = "statisticsTrendPeriod"
        static let reviewRadioModeEnabled = "reviewRadioModeEnabled"
        static let reviewRadioScope = "reviewRadioScope"
        static let libraryCategoryID = "libraryCategoryID"
        static let libraryType = "libraryType"
        static let libraryProgress = "libraryProgress"
        static let speechVoicePreference = "speechVoicePreference"
        static let radioHeardPrefix = "radioHeard_v1_"
    }

    public init(userDefaults: UserDefaults = .standard) {
        self.userDefaults = userDefaults
    }

    /// `nil` means no preference or an unrecognised persisted code. There is
    /// deliberately no language guess/fallback for this value.
    public var learningLanguage: SupportedLanguage? {
        get {
            guard let raw = userDefaults.string(forKey: Key.learningLanguage) else { return nil }
            return SupportedLanguage(rawValue: raw)
        }
        set { userDefaults.set(newValue?.code, forKey: Key.learningLanguage) }
    }

    /// The target preference migrates the old explicitly saved native language
    /// once. Missing or invalid legacy values become follow-system rather than
    /// inheriting the old implicit Chinese default.
    public var translationTarget: TranslationTarget {
        get {
            if let raw = userDefaults.string(forKey: Key.translationTarget) {
                return TranslationTarget.fromPersistedValue(raw) ?? .followSystem
            }

            let migrated: TranslationTarget
            if let raw = userDefaults.string(forKey: Key.nativeLanguage),
               let language = SupportedLanguage.fromCode(raw) {
                migrated = .manual(language)
            } else {
                migrated = .followSystem
            }
            userDefaults.set(migrated.persistedValue, forKey: Key.translationTarget)
            return migrated
        }
        set { userDefaults.set(newValue.persistedValue, forKey: Key.translationTarget) }
    }

    public func resolvedTranslationTarget(
        preferredLanguages: [String] = Locale.preferredLanguages
    ) -> SupportedLanguage? {
        translationTarget.resolved(preferredLanguages: preferredLanguages)
    }

    /// Add starts with the default category. The optional page selections are
    /// removed (rather than encoded as sentinels) when no category is chosen.
    public var addCategoryID: Int64 {
        get {
            guard let value = userDefaults.object(forKey: Key.addCategoryID) as? NSNumber else { return 1 }
            return value.int64Value
        }
        set { userDefaults.set(NSNumber(value: newValue), forKey: Key.addCategoryID) }
    }

    /// Matches Android's AI translation enhancement default and controls only
    /// whether the manual AI entry point is shown in Add.
    public var aiTranslationEnabled: Bool {
        get { userDefaults.object(forKey: Key.aiTranslationEnabled) as? Bool ?? true }
        set { userDefaults.set(newValue, forKey: Key.aiTranslationEnabled) }
    }

    /// Global Supertonic voice choice. Unknown or missing values intentionally
    /// fall back to the existing M1 sound.
    public var speechVoicePreference: SpeechVoicePreference {
        get {
            guard let raw = userDefaults.string(forKey: Key.speechVoicePreference),
                  let value = SpeechVoicePreference(rawValue: raw) else { return .male }
            return value
        }
        set { userDefaults.set(newValue.rawValue, forKey: Key.speechVoicePreference) }
    }

    public var reviewCategoryID: Int64? {
        get { number(forKey: Key.reviewCategoryID) }
        set { setNumber(newValue, forKey: Key.reviewCategoryID) }
    }

    /// Statistics owns an independent category scope and period selector.
    public var statisticsCategoryID: Int64? {
        get { number(forKey: Key.statisticsCategoryID) }
        set { setNumber(newValue, forKey: Key.statisticsCategoryID) }
    }

    public var statisticsTrendPeriod: Int {
        get {
            let value = userDefaults.object(forKey: Key.statisticsTrendPeriod) as? NSNumber
            return value?.intValue == 30 ? 30 : 7
        }
        set { userDefaults.set(newValue == 30 ? 30 : 7, forKey: Key.statisticsTrendPeriod) }
    }

    public var reviewRadioModeEnabled: Bool {
        get { userDefaults.object(forKey: Key.reviewRadioModeEnabled) as? Bool ?? false }
        set { userDefaults.set(newValue, forKey: Key.reviewRadioModeEnabled) }
    }

    public var reviewRadioScope: RadioPlayScope {
        get {
            guard let raw = userDefaults.string(forKey: Key.reviewRadioScope),
                  let value = RadioPlayScope(rawValue: raw) else { return .all }
            return value
        }
        set { userDefaults.set(newValue.rawValue, forKey: Key.reviewRadioScope) }
    }

    /// IDs successfully heard in the current Radio round. Language and
    /// category (including the explicit nil/All scope) are part of the key.
    public func radioHeardEntryIDs(
        language: SupportedLanguage,
        categoryID: Int64?,
        scope: RadioPlayScope = .all
    ) -> Set<Int64> {
        let values = userDefaults.array(forKey: radioHeardKey(language: language, categoryID: categoryID, scope: scope)) as? [NSNumber]
        return Set(values?.map(\.int64Value) ?? [])
    }

    public func setRadioHeardEntryIDs(
        _ entryIDs: Set<Int64>,
        language: SupportedLanguage,
        categoryID: Int64?,
        scope: RadioPlayScope = .all
    ) {
        let key = radioHeardKey(language: language, categoryID: categoryID, scope: scope)
        if entryIDs.isEmpty {
            userDefaults.removeObject(forKey: key)
        } else {
            userDefaults.set(entryIDs.sorted().map { NSNumber(value: $0) }, forKey: key)
        }
    }

    public func markRadioEntryHeard(
        _ entryID: Int64,
        language: SupportedLanguage,
        categoryID: Int64?,
        scope: RadioPlayScope = .all
    ) {
        var values = radioHeardEntryIDs(language: language, categoryID: categoryID, scope: scope)
        values.insert(entryID)
        setRadioHeardEntryIDs(values, language: language, categoryID: categoryID, scope: scope)
    }

    public var libraryCategoryID: Int64? {
        get { number(forKey: Key.libraryCategoryID) }
        set { setNumber(newValue, forKey: Key.libraryCategoryID) }
    }

    public var libraryType: LibraryEntryType {
        get {
            guard let raw = userDefaults.string(forKey: Key.libraryType),
                  let value = LibraryEntryType(rawValue: raw) else { return .all }
            return value
        }
        set { userDefaults.set(newValue.rawValue, forKey: Key.libraryType) }
    }

    public var libraryProgress: LibraryProgress {
        get {
            guard let raw = userDefaults.string(forKey: Key.libraryProgress),
                  let value = LibraryProgress(rawValue: raw) else { return .all }
            return value
        }
        set { userDefaults.set(newValue.rawValue, forKey: Key.libraryProgress) }
    }

    /// Restore changes the ordinary data filters to their documented initial
    /// state. It does not touch any credential store.
    public func resetDataFiltersAfterRestore() {
        addCategoryID = 1
        reviewCategoryID = nil
        statisticsCategoryID = nil
        statisticsTrendPeriod = 7
        libraryCategoryID = nil
        libraryType = .all
        libraryProgress = .all
    }

    /// Repairs only page selections that pointed at a category removed by the
    /// single PhraseStore delete transaction. Other valid selections remain
    /// untouched.
    public func repairAfterCategoryDeletion(_ categoryID: Int64) {
        if addCategoryID == categoryID { addCategoryID = 1 }
        if libraryCategoryID == categoryID { libraryCategoryID = nil }
        if reviewCategoryID == categoryID { reviewCategoryID = nil }
        if statisticsCategoryID == categoryID { statisticsCategoryID = nil }
    }

    private func number(forKey key: String) -> Int64? {
        (userDefaults.object(forKey: key) as? NSNumber)?.int64Value
    }

    private func setNumber(_ value: Int64?, forKey key: String) {
        if let value { userDefaults.set(NSNumber(value: value), forKey: key) }
        else { userDefaults.removeObject(forKey: key) }
    }

    private func radioHeardKey(
        language: SupportedLanguage,
        categoryID: Int64?,
        scope: RadioPlayScope = .all
    ) -> String {
        let categoryScope = categoryID.map { "category_\($0)" } ?? "all"
        let playScopeSuffix = scope == .completedOnly ? "_completed" : ""
        return "\(Key.radioHeardPrefix)\(language.code.count)_\(language.code)_\(categoryScope)\(playScopeSuffix)"
    }
}
