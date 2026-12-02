import Foundation
import Observation

/// Main-actor state for the bounded library list on Home. PhraseStore remains
/// the single source of truth; this object only retains the visible window.
@MainActor
@Observable
public final class LibraryState {
    public let store: PhraseStore
    private let preferences: AppPreferences?
    private let speak: (String, SupportedLanguage) async throws -> Void
    private let now: () -> Int64
    private let residentLimit = 300
    private let prefetchDistance = 30
    private let initialPageSize = LibraryQuery.initialLimit
    private let subsequentPageSize = LibraryQuery.defaultLimit

    public var selectedLanguage: SupportedLanguage? {
        didSet {
            guard selectedLanguage != oldValue else { return }
            queryDidChange()
        }
    }
    public var searchText = "" {
        didSet {
            guard searchText != oldValue else { return }
            queryDidChange()
            if !isResettingFilters { scheduleSearch() }
        }
    }
    public var selectedCategoryID: Int64? {
        didSet {
            guard selectedCategoryID != oldValue else { return }
            queryDidChange()
            if !isResettingFilters { scheduleFilterRefresh() }
        }
    }
    public var selectedType: LibraryEntryType = .all {
        didSet {
            guard selectedType != oldValue else { return }
            queryDidChange()
            if !isResettingFilters { scheduleFilterRefresh() }
        }
    }
    public var selectedProgress: LibraryProgress = .all {
        didSet {
            guard selectedProgress != oldValue else { return }
            queryDidChange()
            if !isResettingFilters { scheduleFilterRefresh() }
        }
    }

    public private(set) var categories: [CategorySnapshot] = []
    public private(set) var entries: [EntrySnapshot] = []
    public private(set) var totalCount = 0
    public private(set) var facets = LibraryFacetCounts(categoryCounts: [:], typeCounts: [:], progressCounts: [:])
    public private(set) var languageCategoryCounts: [Int64: Int] = [:]
    public private(set) var hasMore = false
    public private(set) var isLoading = false
    public private(set) var hasCompletedInitialLoad = false
    public private(set) var isLoadingMore = false
    public private(set) var isSelectionBusy = false

    public var selectedIDs: Set<Int64> = []
    public private(set) var isSelectionMode = false
    public private(set) var editingEntryID: Int64?
    public private(set) var editingEntryIsMastered = false
    public private(set) var isSavingEdit = false
    public private(set) var speechStartingEntryID: Int64?
    public private(set) var pendingRetrainEntryID: Int64?
    internal var retrainUndoDuration: Duration = .seconds(5)
    public var draftText = ""
    public var draftTranslation = ""
    public var draftPhonetic = ""
    public var draftNotes = ""
    public var draftCategoryID: Int64?
    public var errorMessage: String?
    public var statusMessage: String?
    public var warningMessage: String?
    public var categoryDeletionWarning: String?

    /// ContentView installs one direct callback so the existing category
    /// management page refreshes the other page states immediately. This is a
    /// callback, not a second data or event layer.
    public var onCategoryMutation: ((Int64?) async -> Void)?

    /// Focused rollback tests use the same existing persistence seam as the
    /// data layer. Production code leaves this nil.
    internal var failurePoint: PhraseStoreFailurePoint?

    private var nextOffset = 0
    private var queryGeneration = 0
    private var selectionGeneration = 0
    private var editOpenGeneration = 0
    private var searchTask: Task<Void, Never>?
    private var filterTask: Task<Void, Never>?
    private var isResettingFilters = false
    private var toastGeneration = 0
    private var pendingRetrainLanguage: SupportedLanguage?
    private var retrainUndoTask: Task<Void, Never>?

    public init(
        store: PhraseStore,
        preferences: AppPreferences? = nil,
        speak: @escaping (String, SupportedLanguage) async throws -> Void = { _, _ in },
        now: @escaping () -> Int64 = { Int64(Date().timeIntervalSince1970 * 1_000) }
    ) {
        self.store = store
        self.preferences = preferences
        selectedLanguage = preferences?.learningLanguage
        selectedCategoryID = nil
        selectedType = .all
        selectedProgress = .all
        self.speak = speak
        self.now = now
    }

    public func load() async {
        let startedAt = ProcessInfo.processInfo.systemUptime
        StartupDiagnostics.mark("library.load.begin")
        defer { StartupDiagnostics.mark("library.load.end", since: startedAt) }
        defer { hasCompletedInitialLoad = true }
        resetForInitialLoad()
        do {
            try await store.ensureDefaultCategory(now: now())
            categories = try await store.categories()
            if let category = selectedCategoryID, !categories.contains(where: { $0.id == category }) {
                selectedCategoryID = nil
            }
            errorMessage = nil
        } catch {
            errorMessage = message(for: error)
            return
        }
        guard selectedLanguage != nil else {
            clearResults()
            return
        }
        await refresh()
    }

    private func resetForInitialLoad() {
        searchTask?.cancel()
        filterTask?.cancel()
        statusMessage = nil
        toastGeneration += 1
        isResettingFilters = true
        searchText = ""
        selectedCategoryID = nil
        selectedType = .all
        selectedProgress = .all
        isResettingFilters = false
        searchTask = nil
        filterTask = nil
        queryGeneration += 1
        isLoading = false
        isLoadingMore = false
        nextOffset = 0
        hasMore = false
        endSelectionMode()
    }

    /// Loads only the shared category list. CategoryManagementView uses this
    /// when presented from Add so opening it never resets Library's search,
    /// paging, or selection state.
    public func reloadCategoriesOnly() async {
        do {
            try await store.ensureDefaultCategory(now: now())
            categories = try await store.categories()
            if let category = selectedCategoryID,
               !categories.contains(where: { $0.id == category }) {
                selectedCategoryID = nil
            }
            if let language = selectedLanguage {
                facets = try await store.librarySummary(
                    query: LibraryQuery(language: language)
                ).facets
                languageCategoryCounts = try await store.categoryCounts(language: language)
            } else {
                facets = LibraryFacetCounts(
                    categoryCounts: [:],
                    typeCounts: [:],
                    progressCounts: [:]
                )
                languageCategoryCounts = [:]
            }
            errorMessage = nil
        } catch {
            errorMessage = message(for: error)
        }
    }

    public func languageChanged(_ language: SupportedLanguage?) async {
        selectedLanguage = language
        guard language != nil else {
            clearResults()
            errorMessage = nil
            return
        }
        await refresh()
    }

    public func speakEntry(_ entry: EntrySnapshot) async {
        guard let language = SupportedLanguage.allCases.first(where: { $0.code == entry.targetLanguageCode }) else {
            warningMessage = AppStrings.text("朗读失败")
            return
        }
        speechStartingEntryID = entry.id
        defer {
            if speechStartingEntryID == entry.id {
                speechStartingEntryID = nil
            }
        }
        do {
            try await speak(entry.text, language)
            warningMessage = nil
        } catch {
            warningMessage = AppStrings.text("朗读失败")
        }
    }

    public func resetFiltersAfterRestore() async {
        selectedLanguage = preferences?.learningLanguage
        selectedCategoryID = nil
        selectedType = .all
        selectedProgress = .all
        do {
            categories = try await store.categories()
        } catch {
            categories = []
            errorMessage = String(localized: "恢复成功，但词库刷新失败：\(error.localizedDescription)")
            return
        }
        await refresh()
    }

    /// Reloads the first page and its summary; complete IDs are fetched only
    /// when an explicit selection action requests them.
    public func refresh() async {
        searchTask?.cancel()
        queryGeneration += 1
        isLoading = false
        isLoadingMore = false
        nextOffset = 0
        entries = []
        totalCount = 0
        facets = LibraryFacetCounts(categoryCounts: [:], typeCounts: [:], progressCounts: [:])
        hasMore = false
        endSelectionMode()
        guard let language = selectedLanguage else {
            errorMessage = nil
            return
        }
        let generation = queryGeneration
        isLoading = true
        defer {
            if generation == queryGeneration { isLoading = false }
        }
        do {
            let queryStartedAt = ProcessInfo.processInfo.systemUptime
            StartupDiagnostics.mark("library.query.request")
            let result = try await store.library(query: makeQuery(language: language, offset: 0, limit: initialPageSize))
            let categoryCounts = try await store.categoryCounts(language: language)
            guard generation == queryGeneration else { return }
            apply(result, offset: 0)
            languageCategoryCounts = categoryCounts
            StartupDiagnostics.mark("library.state.applied", since: queryStartedAt)
            errorMessage = nil
        } catch {
            guard generation == queryGeneration else { return }
            errorMessage = message(for: error)
        }
    }

    public func loadMore() async {
        guard !isLoading, !isLoadingMore, hasMore, let language = selectedLanguage else { return }
        let offset = nextOffset
        let generation = queryGeneration
        isLoadingMore = true
        defer {
            if generation == queryGeneration { isLoadingMore = false }
        }
        do {
            let page = try await store.libraryPage(query: makeQuery(language: language, offset: offset, limit: subsequentPageSize))
            guard generation == queryGeneration else { return }
            append(page, offset: offset)
            errorMessage = nil
        } catch {
            guard generation == queryGeneration else { return }
            errorMessage = message(for: error)
        }
    }

    public func shouldPrefetch(at index: Int) -> Bool {
        guard hasMore, !isLoading, !isLoadingMore, !entries.isEmpty else { return false }
        return index >= max(0, entries.count - prefetchDistance)
    }

    public func loadMoreIfNeeded(at index: Int) async {
        guard shouldPrefetch(at: index) else { return }
        await loadMore()
    }

    public func selectAll() async {
        await updateSelection(inverting: false)
    }

    public func invertSelection() async {
        await updateSelection(inverting: true)
    }

    public func beginSelectionMode(selecting entryID: Int64) {
        guard !isSelectionBusy else { return }
        isSelectionMode = true
        selectedIDs = [entryID]
    }

    public func toggleSelection(_ entryID: Int64) {
        guard isSelectionMode, !isSelectionBusy else { return }
        if selectedIDs.contains(entryID) {
            selectedIDs.remove(entryID)
        } else {
            selectedIDs.insert(entryID)
        }
        if selectedIDs.isEmpty {
            endSelectionMode()
        }
    }

    public func endSelectionMode() {
        selectionGeneration += 1
        isSelectionBusy = false
        isSelectionMode = false
        selectedIDs.removeAll()
    }

    public func resetSelectedFilters() {
        filterTask?.cancel()
        isResettingFilters = true
        selectedCategoryID = nil
        selectedType = .all
        selectedProgress = .all
        isResettingFilters = false
        filterTask = nil
        scheduleFilterRefresh()
    }

    public func beginEditing(entryID: Int64) async {
        editOpenGeneration += 1
        let generation = editOpenGeneration
        let language = selectedLanguage
        editingEntryID = nil
        errorMessage = nil

        guard let language else {
            errorMessage = AppStrings.text("请选择学习语言")
            return
        }

        do {
            let entry = try await store.entry(entryID: entryID, language: language)
            guard generation == editOpenGeneration, language == selectedLanguage else { return }
            let categories = try await store.categories()
            guard generation == editOpenGeneration, language == selectedLanguage else { return }
            self.categories = categories
            draftText = entry.text
            draftTranslation = entry.translation
            draftPhonetic = entry.phonetic ?? ""
            draftNotes = entry.notes ?? ""
            draftCategoryID = entry.categoryID
            editingEntryIsMastered = entry.isMastered
            editingEntryID = entryID
            errorMessage = nil
        } catch {
            guard generation == editOpenGeneration, language == selectedLanguage else { return }
            editingEntryIsMastered = false
            editingEntryID = nil
            errorMessage = message(for: error)
        }
    }

    public func cancelEditing() {
        editingEntryIsMastered = false
        editingEntryID = nil
    }

    public func requestRetrain(entryID: Int64) {
        guard let language = selectedLanguage else {
            errorMessage = AppStrings.text("请选择学习语言")
            return
        }
        if pendingRetrainEntryID == entryID { return }
        if let previousID = pendingRetrainEntryID,
           let previousLanguage = pendingRetrainLanguage {
            retrainUndoTask?.cancel()
            retrainUndoTask = nil
            Task { @MainActor [weak self] in
                await self?.commitPendingRetrain(entryID: previousID, language: previousLanguage)
            }
        }
        if editingEntryID == entryID {
            cancelEditing()
        }
        pendingRetrainEntryID = entryID
        pendingRetrainLanguage = language
        retrainUndoTask?.cancel()
        let duration = retrainUndoDuration
        retrainUndoTask = Task { @MainActor [weak self] in
            guard let self else { return }
            try? await Task.sleep(for: duration)
            guard !Task.isCancelled, self.pendingRetrainEntryID == entryID else { return }
            await self.flushPendingRetrain()
        }
    }

    public func undoRetrain() {
        retrainUndoTask?.cancel()
        retrainUndoTask = nil
        pendingRetrainEntryID = nil
        pendingRetrainLanguage = nil
    }

    public func flushPendingRetrain() async {
        guard let entryID = pendingRetrainEntryID,
              let language = pendingRetrainLanguage else { return }
        retrainUndoTask?.cancel()
        retrainUndoTask = nil
        pendingRetrainEntryID = nil
        pendingRetrainLanguage = nil
        await commitPendingRetrain(entryID: entryID, language: language)
    }

    private func commitPendingRetrain(entryID: Int64, language: SupportedLanguage) async {
        do {
            _ = try await store.retrainCompletedEntry(
                entryID: entryID,
                language: language,
                now: now(),
                failurePoint: failurePoint
            )
            errorMessage = nil
            await refresh()
        } catch PhraseStoreError.entryNotFound,
                PhraseStoreError.entryLanguageMismatch,
                PhraseStoreError.entryNotMastered {
            errorMessage = AppStrings.text("该条目当前无法重新训练")
        } catch {
            errorMessage = String(
                format: AppStrings.text("重新训练失败：%@"),
                error.localizedDescription
            )
        }
    }

    @discardableResult
    public func saveEdit() async -> Bool {
        guard !isSavingEdit else { return false }
        statusMessage = nil
        guard let entryID = editingEntryID, let language = selectedLanguage else {
            errorMessage = selectedLanguage == nil ? AppStrings.text("请选择学习语言") : AppStrings.text("未选择条目")
            return false
        }
        isSavingEdit = true
        defer { isSavingEdit = false }
        do {
            _ = try await store.editEntry(
                entryID: entryID,
                language: language,
                text: draftText,
                translation: draftTranslation,
                phonetic: draftPhonetic,
                notes: draftNotes,
                categoryID: draftCategoryID,
                updatedAt: now(),
                failurePoint: failurePoint
            )
            editingEntryID = nil
            errorMessage = nil
            await refresh()
            showStatus(AppStrings.text("已保存修改"))
            return true
        } catch {
            // Keep editingEntryID and every draft field intact on failure.
            errorMessage = String(localized: "保存编辑失败：\(error.localizedDescription)")
            return false
        }
    }

    @discardableResult
    public func moveSelected(to categoryID: Int64) async -> Bool {
        await moveEntries(Array(selectedIDs), to: categoryID)
    }

    @discardableResult
    public func moveEntries(_ ids: [Int64], to categoryID: Int64) async -> Bool {
        statusMessage = nil
        guard let language = selectedLanguage else {
            errorMessage = AppStrings.text("请选择学习语言")
            return false
        }
        let explicitIDs = Array(Set(ids))
        guard !explicitIDs.isEmpty else { return false }
        do {
            try await store.moveEntries(
                entryIDs: explicitIDs,
                language: language,
                categoryID: categoryID,
                now: now(),
                failurePoint: failurePoint
            )
            await refresh()
            showStatus(String(localized: "已移动 \(explicitIDs.count) 条"))
            return true
        } catch {
            errorMessage = String(localized: "批量移动失败：\(error.localizedDescription)")
            return false
        }
    }

    @discardableResult
    public func deleteSelected() async -> Bool {
        await deleteEntries(Array(selectedIDs))
    }

    @discardableResult
    public func deleteEntries(_ ids: [Int64]) async -> Bool {
        statusMessage = nil
        guard let language = selectedLanguage else {
            errorMessage = AppStrings.text("请选择学习语言")
            return false
        }
        let explicitIDs = Array(Set(ids))
        guard !explicitIDs.isEmpty else { return false }
        do {
            try await store.deleteEntries(entryIDs: explicitIDs, language: language, failurePoint: failurePoint)
            await refresh()
            showStatus(String(localized: "已删除 \(explicitIDs.count) 条"))
            return true
        } catch {
            errorMessage = String(localized: "批量删除失败：\(error.localizedDescription)")
            return false
        }
    }

    internal func deleteEntryForUndo(_ id: Int64) async -> DeletedEntrySnapshot? {
        statusMessage = nil
        guard let language = selectedLanguage else {
            errorMessage = AppStrings.text("请选择学习语言")
            return nil
        }
        do {
            let snapshot = try await store.deletedEntrySnapshot(entryID: id)
            try await store.deleteEntries(entryIDs: [id], language: language, failurePoint: failurePoint)
            await refresh()
            errorMessage = nil
            return snapshot
        } catch {
            errorMessage = String(localized: "删除失败：\(error.localizedDescription)")
            return nil
        }
    }

    @discardableResult
    internal func undoDelete(_ snapshot: DeletedEntrySnapshot) async -> Bool {
        do {
            try await store.restoreDeletedEntry(snapshot)
            await refresh()
            errorMessage = nil
            return true
        } catch {
            errorMessage = String(localized: "撤销删除失败：\(error.localizedDescription)")
            return false
        }
    }

    public func createCategory(name: String) async -> Bool {
        statusMessage = nil
        do {
            _ = try await store.createCategory(name: name, now: now())
            await reloadCategoriesOnly()
            errorMessage = nil
            await onCategoryMutation?(nil)
            showStatus(AppStrings.text("已创建分类"))
            return true
        } catch {
            errorMessage = String(localized: "创建分类失败：\(error.localizedDescription)")
            return false
        }
    }

    public func renameCategory(categoryID: Int64, name: String) async -> Bool {
        statusMessage = nil
        do {
            _ = try await store.renameCategory(categoryID: categoryID, name: name)
            await reloadCategoriesOnly()
            errorMessage = nil
            await onCategoryMutation?(nil)
            showStatus(AppStrings.text("已重命名分类"))
            return true
        } catch {
            errorMessage = String(localized: "重命名分类失败：\(error.localizedDescription)")
            return false
        }
    }

    public func categoryDeletionImpact(categoryID: Int64) async -> CategoryDeletionImpact? {
        do {
            let impact = try await store.categoryDeletionImpact(categoryID: categoryID)
            errorMessage = nil
            return impact
        } catch {
            errorMessage = message(for: error)
            return nil
        }
    }

    /// The UI calls this with `confirmed == true` after presenting the warning
    /// for a non-default category. No destructive operation occurs before it.
    public func deleteCategory(categoryID: Int64, confirmed: Bool = false) async -> Bool {
        guard categoryID != 1 else {
            errorMessage = AppStrings.text("默认分类不能删除")
            return false
        }
        guard confirmed else {
            categoryDeletionWarning = AppStrings.text("删除分类后，其中所有语言的条目都会迁移到 General。是否继续？")
            return false
        }
        statusMessage = nil
        do {
            try await store.deleteCategory(categoryID: categoryID, now: now())
            preferences?.repairAfterCategoryDeletion(categoryID)
            categories = try await store.categories()
            if selectedCategoryID == categoryID { selectedCategoryID = nil }
            categoryDeletionWarning = nil
            errorMessage = nil
            await refresh()
            await onCategoryMutation?(categoryID)
            showStatus(AppStrings.text("已删除分类，条目已迁移"))
            return true
        } catch {
            errorMessage = String(localized: "删除分类失败：\(error.localizedDescription)")
            return false
        }
    }

    private func queryDidChange() {
        queryGeneration += 1
        isLoading = false
        isLoadingMore = false
        endSelectionMode()
        nextOffset = 0
        hasMore = false
    }

    private func scheduleSearch() {
        searchTask?.cancel()
        let generation = queryGeneration
        searchTask = Task { [weak self] in
            do {
                try await Task.sleep(for: .milliseconds(300))
                guard !Task.isCancelled, let self, self.queryGeneration == generation else { return }
                await self.refresh()
            } catch { }
        }
    }

    private func scheduleFilterRefresh() {
        filterTask?.cancel()
        let generation = queryGeneration
        filterTask = Task { [weak self] in
            guard let self, self.queryGeneration == generation else { return }
            await self.refresh()
        }
    }

    private func makeQuery(language: SupportedLanguage, offset: Int, limit: Int) -> LibraryQuery {
        LibraryQuery(
            language: language,
            search: searchText,
            categoryID: selectedCategoryID,
            type: selectedType,
            progress: selectedProgress,
            offset: offset,
            limit: limit
        )
    }

    private func apply(_ result: LibraryResult, offset: Int) {
        let page = result.page
        entries = unique(page.entries).prefix(residentLimit).map { $0 }
        totalCount = result.summary.totalCount
        facets = result.summary.facets
        nextOffset = offset + page.entries.count
        hasMore = nextOffset < totalCount
    }

    private func append(_ page: LibraryPage, offset: Int) {
        var combined = entries
        let known = Set(combined.map(\.id))
        combined.append(contentsOf: page.entries.filter { !known.contains($0.id) })
        entries = Array(combined.suffix(residentLimit))
        nextOffset = offset + page.entries.count
        hasMore = nextOffset < totalCount
    }

    private func clearResults() {
        entries = []
        totalCount = 0
        facets = LibraryFacetCounts(categoryCounts: [:], typeCounts: [:], progressCounts: [:])
        languageCategoryCounts = [:]
        hasMore = false
        nextOffset = 0
        endSelectionMode()
    }

    private func showStatus(_ message: String) {
        statusMessage = message
        toastGeneration += 1
        let generation = toastGeneration
        Task { [weak self] in
            try? await Task.sleep(for: .seconds(2))
            guard !Task.isCancelled, let self, self.toastGeneration == generation else { return }
            self.statusMessage = nil
        }
    }

    private func unique(_ values: [EntrySnapshot]) -> [EntrySnapshot] {
        var seen = Set<Int64>()
        return values.filter { seen.insert($0.id).inserted }
    }

    private func updateSelection(inverting: Bool) async {
        guard !isSelectionBusy, let language = selectedLanguage else { return }
        let queryVersion = queryGeneration
        let selectionVersion = selectionGeneration
        isSelectionBusy = true
        defer {
            if selectionVersion == selectionGeneration {
                isSelectionBusy = false
            }
        }
        do {
            let ids = try await store.matchingIDs(makeQuery(language: language, offset: 0, limit: LibraryQuery.maximumLimit))
            guard queryVersion == queryGeneration, selectionVersion == selectionGeneration else { return }
            let all = Set(ids)
            selectedIDs = inverting ? all.subtracting(selectedIDs) : all
            isSelectionMode = !selectedIDs.isEmpty
            errorMessage = nil
        } catch {
            guard queryVersion == queryGeneration, selectionVersion == selectionGeneration else { return }
            errorMessage = message(for: error)
        }
    }

    private func message(for error: Error) -> String {
        if let storeError = error as? PhraseStoreError {
            switch storeError {
            case .defaultCategoryCannotBeDeleted: return AppStrings.text("默认分类不能删除")
            case .categoryNotFound: return AppStrings.text("分类不存在")
            case .entryNotFound: return AppStrings.text("条目不存在")
            case .missingDefaultCategory: return AppStrings.text("默认分类数据异常")
            case .emptyCategoryName: return AppStrings.text("分类名称不能为空")
            case .duplicateCategoryName: return AppStrings.text("分类名称已存在")
            case .entryLanguageMismatch: return AppStrings.text("条目不属于当前学习语言")
            case .entryNotMastered: return AppStrings.text("该条目当前无法重新训练")
            default: break
            }
        }
        return error.localizedDescription
    }
}
