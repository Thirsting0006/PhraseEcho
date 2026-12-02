import Foundation
import Observation

/// Main-actor state for the read-only, live statistics scope.
@MainActor
@Observable
public final class StatisticsState {
    public let store: PhraseStore
    public let preferences: AppPreferences

    private let now: () -> Date
    private let calendar: Calendar
    private var generation = 0

    public var selectedLanguage: SupportedLanguage?
    public var selectedCategoryID: Int64?
    public private(set) var trendPeriod: Int
    public private(set) var categories: [CategorySnapshot] = []
    public private(set) var snapshot: StatisticsSnapshot?
    public private(set) var isLoading = false
    public var errorMessage: String?

    public init(
        store: PhraseStore,
        preferences: AppPreferences,
        now: @escaping () -> Date = Date.init,
        calendar: Calendar = .current
    ) {
        self.store = store
        self.preferences = preferences
        self.now = now
        var gregorian = Calendar(identifier: .gregorian)
        gregorian.timeZone = calendar.timeZone
        gregorian.locale = calendar.locale
        self.calendar = gregorian
        selectedLanguage = preferences.learningLanguage
        selectedCategoryID = preferences.statisticsCategoryID
        trendPeriod = preferences.statisticsTrendPeriod
    }

    public func load() async {
        let currentGeneration = beginLoad()
        do {
            let loadedCategories = try await store.categories()
            guard currentGeneration == generation else { return }
            categories = loadedCategories
            let validCategory = selectedCategoryID.flatMap { id in
                loadedCategories.contains(where: { $0.id == id }) ? id : nil
            }
            if validCategory != selectedCategoryID {
                selectedCategoryID = validCategory
                preferences.statisticsCategoryID = validCategory
            }
            let validatedScope = selectedLanguage.map {
                StatisticsScope(language: $0, categoryID: validCategory)
            }
            if snapshot?.scope != validatedScope {
                snapshot = nil
            }
            guard let language = selectedLanguage else {
                snapshot = nil
                errorMessage = nil
                isLoading = false
                return
            }
            let loadedSnapshot = try await store.statistics(
                language: language,
                categoryID: validCategory,
                now: now(),
                calendar: calendar
            )
            guard currentGeneration == generation else { return }
            snapshot = loadedSnapshot
            errorMessage = nil
            isLoading = false
        } catch {
            guard currentGeneration == generation else { return }
            errorMessage = String(localized: "无法加载统计：\(error.localizedDescription)")
            isLoading = false
        }
    }

    public func retry() async {
        await load()
    }

    public func languageChanged(_ language: SupportedLanguage?) async {
        selectedLanguage = language
        preferences.learningLanguage = language
        await load()
    }

    public func categoryChanged(_ categoryID: Int64?) async {
        let validCategory = categoryID.flatMap { id in
            categories.contains(where: { $0.id == id }) ? id : nil
        }
        selectedCategoryID = validCategory
        // Persist the shared Review/Statistics preference before reporting
        // the resulting scope or any loading error.
        preferences.statisticsCategoryID = validCategory
        await load()
    }

    /// Period changes only affect presentation; the snapshot already contains
    /// both windows and therefore must not trigger a database query.
    public func trendPeriodChanged(_ period: Int) {
        let normalized = period == 30 ? 30 : 7
        trendPeriod = normalized
        preferences.statisticsTrendPeriod = normalized
    }

    public func refreshIfLoaded() async {
        guard snapshot != nil else { return }
        await load()
    }

    public func resetFiltersAfterRestore() async {
        selectedLanguage = preferences.learningLanguage
        selectedCategoryID = nil
        preferences.statisticsCategoryID = nil
        trendPeriod = 7
        preferences.statisticsTrendPeriod = 7
        await load()
    }

    private func beginLoad() -> Int {
        generation += 1
        isLoading = true
        let requestedScope = selectedLanguage.map {
            StatisticsScope(language: $0, categoryID: selectedCategoryID)
        }
        if snapshot?.scope != requestedScope {
            snapshot = nil
        }
        errorMessage = nil
        return generation
    }
}
