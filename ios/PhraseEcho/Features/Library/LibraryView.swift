import SwiftUI

struct AppToastLayout: Layout {
    let minWidth: CGFloat
    let maxWidth: CGFloat
    let minHeight: CGFloat

    func sizeThatFits(
        proposal: ProposedViewSize,
        subviews: Subviews,
        cache: inout ()
    ) -> CGSize {
        guard let subview = subviews.first else { return .zero }

        let availableWidth = proposal.width ?? maxWidth
        let upperBound = min(maxWidth, max(0, availableWidth))
        let lowerBound = min(minWidth, upperBound)
        let idealWidth = subview.sizeThatFits(.unspecified).width
        let width = min(max(idealWidth, lowerBound), upperBound)
        let fittedSize = subview.sizeThatFits(
            ProposedViewSize(width: width, height: proposal.height)
        )

        return CGSize(width: width, height: max(fittedSize.height, minHeight))
    }

    func placeSubviews(
        in bounds: CGRect,
        proposal: ProposedViewSize,
        subviews: Subviews,
        cache: inout ()
    ) {
        subviews.first?.place(
            at: CGPoint(x: bounds.midX, y: bounds.midY),
            anchor: .center,
            proposal: ProposedViewSize(width: bounds.width, height: bounds.height)
        )
    }
}

struct AppToast: View {
    let message: String
    let actionTitle: String?
    let action: (() -> Void)?

    init(message: String, actionTitle: String? = nil, action: (() -> Void)? = nil) {
        self.message = message
        self.actionTitle = actionTitle
        self.action = action
    }

    var body: some View {
        AppToastLayout(minWidth: 200, maxWidth: 340, minHeight: 40) {
            Group {
                if let actionTitle, let action {
                    HStack(spacing: 12) {
                        Text(message)
                            .font(.subheadline.weight(.medium))
                            .multilineTextAlignment(.leading)
                        Button(LocalizedStringKey(actionTitle), action: action)
                            .font(.subheadline.weight(.bold))
                            .foregroundStyle(PhraseEchoColors.toastText)
                            .accessibilityLabel("撤销删除")
                    }
                } else {
                    Text(message)
                        .font(.subheadline.weight(.medium))
                        .multilineTextAlignment(.center)
                }
            }
            .foregroundStyle(PhraseEchoColors.toastText)
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
        }
        .background(
            PhraseEchoColors.toastBackground,
            in: RoundedRectangle(cornerRadius: 20, style: .continuous)
        )
        .padding(.horizontal, 20)
        .shadow(color: .black.opacity(0.2), radius: 8, y: 3)
        .accessibilityAddTraits(.isStaticText)
    }
}

struct LibraryListContent: View {
    @Bindable private var state: LibraryState
    private let onEntryTap: @MainActor () -> Void
    private let onBeginSelection: @MainActor (Int64) -> Void
    private let onOpenSettings: @MainActor () -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    private let scrollToTopRequest: Int
    @State private var highlightedEntryID: Int64?
    @State private var deletedEntryForUndo: DeletedEntrySnapshot?
    @State private var deletionToastGeneration = 0

    init(
        state: LibraryState,
        onEntryTap: @escaping @MainActor () -> Void,
        onBeginSelection: @escaping @MainActor (Int64) -> Void,
        onOpenSettings: @escaping @MainActor () -> Void,
        scrollToTopRequest: Int = 0
    ) {
        _state = Bindable(wrappedValue: state)
        self.onEntryTap = onEntryTap
        self.onBeginSelection = onBeginSelection
        self.onOpenSettings = onOpenSettings
        self.scrollToTopRequest = scrollToTopRequest
    }

    public var body: some View {
        Group {
            if state.selectedLanguage == nil {
                ContentUnavailableView {
                    Label("请选择学习语言", systemImage: "globe")
                } description: {
                    Text("请先在设置中选择学习语言。")
                } actions: {
                    Button("前往设置", action: onOpenSettings)
                        .buttonStyle(.borderedProminent)
                }
            } else {
                libraryList
            }
        }
    }

    private var libraryList: some View {
        ScrollViewReader { proxy in
            Group {
                if !state.hasCompletedInitialLoad && state.entries.isEmpty && state.errorMessage == nil {
                    Color.clear
                } else if state.entries.isEmpty && !state.isLoading && state.errorMessage == nil {
                    libraryEmptyState
                } else {
                    List {
                        ForEach(Array(state.entries.enumerated()), id: \.element.id) { index, entry in
                            Group {
                                if state.isSelectionMode {
                                    Button {
                                        state.toggleSelection(entry.id)
                                    } label: {
                                        entryRowContent(entry)
                                    }
                                    .buttonStyle(.plain)
                                } else {
                                    Button {
                                        handleEntryTap(entry)
                                    } label: {
                                        entryRowContent(entry)
                                    }
                                    .buttonStyle(.plain)
                                    .frame(maxWidth: .infinity)
                                    .highPriorityGesture(
                                        LongPressGesture(minimumDuration: 0.5, maximumDistance: 24)
                                            .onEnded { _ in
                                                requestSelection(for: entry.id)
                                            }
                                    )
                                    .accessibilityAction(named: "选择多项") {
                                        requestSelection(for: entry.id)
                                    }
                                    .swipeActions(edge: .trailing, allowsFullSwipe: true) {
                                        Button(role: .destructive) {
                                            Task {
                                                if let deletion = await state.deleteEntryForUndo(entry.id) {
                                                    presentDeletionToast(deletion)
                                                }
                                            }
                                        } label: {
                                            Label("删除", systemImage: "trash")
                                        }
                                        Button {
                                            Task { await state.beginEditing(entryID: entry.id) }
                                        } label: {
                                            Label("编辑", systemImage: "pencil")
                                        }
                                        .tint(.blue)
                                        if entry.isMastered && state.pendingRetrainEntryID != entry.id {
                                            Button {
                                                state.requestRetrain(entryID: entry.id)
                                            } label: {
                                                Label(AppStrings.text("重新训练"), systemImage: "arrow.triangle.2.circlepath")
                                            }
                                            .tint(PhraseEchoColors.secondaryBrand)
                                        }
                                    }
                                }
                            }
                            .listRowInsets(EdgeInsets(top: 6, leading: 20, bottom: 6, trailing: 20))
                            .listRowSeparator(.hidden)
                            .listRowBackground(Color.clear)
                            .onAppear {
                                if index == 0 { StartupDiagnostics.mark("library.firstRow.appear") }
                                Task { await state.loadMoreIfNeeded(at: index) }
                            }
                        }
                        if state.isLoadingMore {
                            ProgressView().frame(maxWidth: .infinity)
                        } else if state.hasMore {
                            Button("加载更多") { Task { await state.loadMore() } }
                                .frame(maxWidth: .infinity)
                        }
                    }
                    .listStyle(.plain)
                    .scrollContentBackground(.hidden)
                }
            }
            .safeAreaInset(edge: .bottom, spacing: 0) {
                if state.isSelectionMode {
                    selectionBottomBar
                }
            }
            .overlay(alignment: .bottom) {
                VStack(spacing: 6) {
                    if deletedEntryForUndo != nil {
                        AppToast(message: AppStrings.text("已删除 1 条"), actionTitle: AppStrings.text("撤销")) {
                            undoDeletion()
                        }
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                    }
                    if state.pendingRetrainEntryID != nil {
                        AppToast(message: AppStrings.text("已加入重新训练，约 1 天后练习"), actionTitle: AppStrings.text("撤销")) {
                            state.undoRetrain()
                        }
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                    }
                    if let status = state.statusMessage {
                        AppToast(message: status)
                            .transition(.move(edge: .bottom).combined(with: .opacity))
                    }
                    if let error = state.errorMessage {
                        Label(error, systemImage: "exclamationmark.triangle.fill")
                            .font(.caption)
                            .foregroundStyle(PhraseEchoColors.error)
                            .padding(10)
                            .background(.thinMaterial, in: Capsule())
                    }
                    if let warning = state.warningMessage {
                        Label(warning, systemImage: "speaker.slash.fill")
                            .font(.caption)
                            .foregroundStyle(PhraseEchoColors.warning)
                            .padding(10)
                            .background(.thinMaterial, in: Capsule())
                    }
                }
                .padding(.bottom, state.isSelectionMode ? 84 : 8)
                .animation(.easeInOut(duration: 0.2), value: state.pendingRetrainEntryID != nil)
                .animation(.easeInOut(duration: 0.2), value: state.statusMessage)
            }
            .onDisappear {
                Task { await state.flushPendingRetrain() }
            }
            .onChange(of: scrollToTopRequest) { oldValue, newValue in
                guard oldValue != newValue, let firstEntryID = state.entries.first?.id else { return }
                withAnimation(reduceMotion ? nil : .easeOut(duration: 0.25)) {
                    proxy.scrollTo(firstEntryID, anchor: .top)
                }
            }
        }
    }

    private var libraryEmptyState: some View {
        VStack(spacing: 10) {
            Image(systemName: hasActiveLibraryQuery ? "magnifyingglass" : "book.closed")
                .font(.system(size: 30, weight: .regular))
                .foregroundStyle(.secondary)

            if hasActiveLibraryQuery {
                Text("没有找到匹配内容")
                    .font(.headline)
            } else if let language = state.selectedLanguage {
                Text(String(localized: "\(language.displayName)还没有条目"))
                    .font(.headline)
                Text("按住麦克风，或点击键盘录入")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .padding(.horizontal, 24)
    }

    private var hasActiveLibraryQuery: Bool {
        !state.searchText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            || state.selectedCategoryID != nil
            || state.selectedType != .all
            || state.selectedProgress != .all
    }

    private func presentDeletionToast(_ deletion: DeletedEntrySnapshot) {
        deletedEntryForUndo = deletion
        deletionToastGeneration += 1
        let generation = deletionToastGeneration
        Task { @MainActor in
            try? await Task.sleep(for: .seconds(4))
            guard deletionToastGeneration == generation else { return }
            deletedEntryForUndo = nil
        }
    }

    private func undoDeletion() {
        guard let deletion = deletedEntryForUndo else { return }
        deletedEntryForUndo = nil
        deletionToastGeneration += 1
        Task { _ = await state.undoDelete(deletion) }
    }

    private var selectionBottomBar: some View {
        Group {
            if state.isSelectionMode {
                Group {
                    if state.selectedIDs.isEmpty {
                        HStack {
                            Spacer(minLength: 0)
                            Button { Task { await state.selectAll() } } label: {
                                selectionActionLabel("全选")
                            }
                            .buttonStyle(.plain)
                            .frame(width: 76)
                            .disabled(state.isSelectionBusy || state.totalCount == 0)
                            Spacer(minLength: 0)
                        }
                    } else {
                        HStack(spacing: 6) {
                            Button { Task { await state.selectAll() } } label: {
                                selectionActionLabel("全选")
                            }
                            .buttonStyle(.plain)
                            .frame(maxWidth: .infinity)
                            .disabled(state.isSelectionBusy || state.totalCount == 0)

                            Button { Task { await state.invertSelection() } } label: {
                                selectionActionLabel("反选")
                            }
                            .buttonStyle(.plain)
                            .frame(maxWidth: .infinity)
                            .disabled(state.isSelectionBusy || state.totalCount == 0)

                            Menu {
                                ForEach(state.categories, id: \.id) { category in
                                    Button {
                                        Task { _ = await state.moveSelected(to: category.id) }
                                    } label: {
                                        Text(verbatim: "\(category.name)（\(state.languageCategoryCounts[category.id, default: 0])）")
                                    }
                                }
                            } label: {
                                selectionActionLabel("移动")
                            }
                            .buttonStyle(.plain)
                            .frame(maxWidth: .infinity)
                            .disabled(state.isSelectionBusy || state.selectedIDs.isEmpty)

                            Button {
                                Task { _ = await state.deleteSelected() }
                            } label: {
                                selectionActionLabel("删除")
                            }
                            .buttonStyle(.plain)
                            .frame(maxWidth: .infinity)
                            .disabled(state.isSelectionBusy || state.selectedIDs.isEmpty)
                        }
                    }
                }
                .padding(.horizontal, 12)
                .frame(maxWidth: .infinity)
                .frame(height: 72)
                .background(.regularMaterial)
            }
        }
    }

    private func selectionActionLabel(_ title: String) -> some View {
        Text(LocalizedStringKey(title))
            .font(.body.weight(.medium))
            .foregroundStyle(PhraseEchoColors.selectionActionText)
            .multilineTextAlignment(.center)
            .lineLimit(2)
            .padding(.horizontal, 4)
            .frame(maxWidth: .infinity, minHeight: 52)
            .background(PhraseEchoColors.selectionControlSurface, in: Capsule())
            .overlay {
                Capsule()
                    .stroke(PhraseEchoColors.border, lineWidth: 1)
            }
            .shadow(color: .black.opacity(0.10), radius: 7, y: 2)
    }

    @ViewBuilder
    private func entryRowContent(_ entry: EntrySnapshot) -> some View {
        let isSelected = state.isSelectionMode && state.selectedIDs.contains(entry.id)
        PhraseListRow(
            entry: entry,
            selectionMode: state.isSelectionMode,
            isSelected: isSelected,
            isSpeechStarting: state.speechStartingEntryID == entry.id
        )
        .background(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .fill(
                    isSelected
                        ? PhraseListRow.selectionGreen.opacity(0.16)
                        : highlightedEntryID == entry.id ? Color.primary.opacity(0.12) : Color.clear
                )
        )
        .accessibilityAddTraits(isSelected ? .isSelected : [])
        .accessibilityValue(
            isSelected
                ? AppStrings.text("已选中")
                : state.isSelectionMode ? AppStrings.text("未选中") : ""
        )
    }

    private func handleEntryTap(_ entry: EntrySnapshot) {
        guard !state.isSelectionMode else { return }
        onEntryTap()
        highlightedEntryID = entry.id
        Task { @MainActor in
            try? await Task.sleep(nanoseconds: 450_000_000)
            if highlightedEntryID == entry.id {
                highlightedEntryID = nil
            }
        }
        Task { @MainActor in
            await state.speakEntry(entry)
        }
    }

    private func requestSelection(for entryID: Int64) {
        onBeginSelection(entryID)
    }

}

struct LibraryFilterControls: View {
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Bindable private var state: LibraryState
    private let toolbarWidth: CGFloat?

    init(state: LibraryState, toolbarWidth: CGFloat? = nil) {
        _state = Bindable(wrappedValue: state)
        self.toolbarWidth = toolbarWidth
    }

    var body: some View {
        let layout = dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8))
            : AnyLayout(HStackLayout(spacing: toolbarWidth == nil ? 8 : 6))
        layout {
            Menu {
                Button("全部分类（\(categoryFacetTotal)）") { state.selectedCategoryID = nil }
                ForEach(state.categories, id: \.id) { category in
                    Button {
                        state.selectedCategoryID = category.id
                    } label: {
                        filterOption(
                            Text(verbatim: "\(category.name)（\(state.facets.categoryCounts[category.id, default: 0])）"),
                            isSelected: state.selectedCategoryID == category.id
                        )
                    }
                }
            } label: {
                LibraryFilterPill(
                    title: selectedCategoryTitle,
                    isActive: state.selectedCategoryID != nil,
                    fixedWidth: toolbarPillWidth
                )
            }
            .buttonStyle(.plain)
            .tint(Color(uiColor: .label))
            .menuIndicator(.hidden)
            .frame(width: toolbarPillWidth)
            .frame(maxWidth: toolbarWidth == nil || dynamicTypeSize.isAccessibilitySize ? .infinity : nil)

            Menu {
                Button("全部类型（\(typeFacetTotal)）") { state.selectedType = .all }
                Button { state.selectedType = .word } label: {
                    filterOption(Text("单词（\(state.facets.typeCounts[.word, default: 0])）"), isSelected: state.selectedType == .word)
                }
                Button { state.selectedType = .sentence } label: {
                    filterOption(Text("句子（\(state.facets.typeCounts[.sentence, default: 0])）"), isSelected: state.selectedType == .sentence)
                }
            } label: {
                LibraryFilterPill(
                    title: selectedTypeTitle,
                    isActive: state.selectedType != .all,
                    fixedWidth: toolbarPillWidth
                )
            }
            .buttonStyle(.plain)
            .tint(Color(uiColor: .label))
            .menuIndicator(.hidden)
            .frame(width: toolbarPillWidth)
            .frame(maxWidth: toolbarWidth == nil || dynamicTypeSize.isAccessibilitySize ? .infinity : nil)

            Menu {
                Button("全部进度（\(progressFacetTotal)）") { state.selectedProgress = .all }
                Button { state.selectedProgress = .new } label: {
                    filterOption(Text("新条目（\(state.facets.progressCounts[.new, default: 0])）"), isSelected: state.selectedProgress == .new)
                }
                Button { state.selectedProgress = .learning } label: {
                    filterOption(Text("学习中（\(state.facets.progressCounts[.learning, default: 0])）"), isSelected: state.selectedProgress == .learning)
                }
                Button { state.selectedProgress = .mastered } label: {
                    filterOption(Text("已完成（\(state.facets.progressCounts[.mastered, default: 0])）"), isSelected: state.selectedProgress == .mastered)
                }
            } label: {
                LibraryFilterPill(
                    title: selectedProgressTitle,
                    isActive: state.selectedProgress != .all,
                    fixedWidth: toolbarPillWidth
                )
            }
            .buttonStyle(.plain)
            .tint(Color(uiColor: .label))
            .menuIndicator(.hidden)
            .frame(width: toolbarPillWidth)
            .frame(maxWidth: toolbarWidth == nil || dynamicTypeSize.isAccessibilitySize ? .infinity : nil)

            if hasActiveFilters {
                Button {
                    state.resetSelectedFilters()
                } label: {
                    Image(systemName: "arrow.counterclockwise")
                        .font(.system(size: 15, weight: .medium))
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .foregroundStyle(.secondary)
                .frame(width: 44, height: 44)
                .accessibilityLabel("重置筛选")
            } else if toolbarWidth != nil {
                Color.clear
                    .frame(width: 44, height: 44)
                    .accessibilityHidden(true)
            }
        }
        .frame(width: toolbarWidth)
        .frame(maxWidth: toolbarWidth == nil || dynamicTypeSize.isAccessibilitySize ? .infinity : nil)
        .padding(.vertical, 4)
    }

    private var toolbarPillWidth: CGFloat? {
        guard !dynamicTypeSize.isAccessibilitySize, let toolbarWidth else { return nil }
        return max(0, (toolbarWidth - 62) / 3)
    }

    private var selectedCategoryTitle: String {
        guard let id = state.selectedCategoryID else { return AppStrings.text("分类") }
        return state.categories.first(where: { $0.id == id })?.name ?? AppStrings.text("分类")
    }

    private var selectedTypeTitle: String {
        switch state.selectedType {
        case .all: return AppStrings.text("类型")
        case .word: return AppStrings.text("单词")
        case .sentence: return AppStrings.text("句子")
        }
    }

    private var selectedProgressTitle: String {
        switch state.selectedProgress {
        case .all: return AppStrings.text("进度")
        case .new: return AppStrings.text("新条目")
        case .learning: return AppStrings.text("学习中")
        case .mastered: return AppStrings.text("已完成")
        }
    }

    private var hasActiveFilters: Bool {
        state.selectedCategoryID != nil || state.selectedType != .all || state.selectedProgress != .all
    }

    private func filterOption(_ title: Text, isSelected: Bool) -> some View {
        HStack {
            title
            if isSelected {
                Spacer()
                Image(systemName: "checkmark")
            }
        }
    }

    private var categoryFacetTotal: Int {
        state.facets.categoryCounts.values.reduce(0, +)
    }

    private var typeFacetTotal: Int {
        state.facets.typeCounts.values.reduce(0, +)
    }

    private var progressFacetTotal: Int {
        state.facets.progressCounts.values.reduce(0, +)
    }
}

private struct LibraryFilterPill: View {
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    let title: String
    let isActive: Bool
    let fixedWidth: CGFloat?

    @ScaledMetric(relativeTo: .subheadline) private var fontSize = 14.0
    private let selectedBorder = PhraseEchoColors.secondaryBrand
    private let selectedText = PhraseEchoColors.selectedText
    private let surfaceColor = PhraseEchoColors.surfaceElevated

    var body: some View {
        Text(title)
            .font(.system(size: fontSize, weight: .medium))
            .foregroundColor(isActive ? selectedText : PhraseEchoColors.primaryText)
            .padding(.horizontal, 8)
            .lineLimit(dynamicTypeSize.isAccessibilitySize ? nil : 1)
            .truncationMode(.tail)
            .frame(width: fixedWidth)
            .frame(maxWidth: fixedWidth == nil ? .infinity : nil, minHeight: 36)
            .background(surfaceColor, in: Capsule(style: .continuous))
            .overlay {
                Capsule(style: .continuous)
                    .strokeBorder(
                        isActive ? selectedBorder.opacity(0.70) : Color.primary.opacity(0.14),
                        lineWidth: 0.75
                    )
            }
            .frame(minHeight: 44)
            .contentShape(Rectangle())
    }
}

struct EntryEditView: View {
    @Bindable var state: LibraryState

    var body: some View {
        NavigationStack {
            Form {
                Section("内容") {
                    TextField("原文", text: $state.draftText, axis: .vertical)
                    TextField("翻译", text: $state.draftTranslation, axis: .vertical)
                    TextField("音标", text: $state.draftPhonetic)
                    TextField("备注", text: $state.draftNotes, axis: .vertical)
                }
                Section("分类") {
                    Picker("分类", selection: $state.draftCategoryID) {
                        ForEach(state.categories, id: \.id) { category in
                            Text(category.name).tag(Optional(category.id))
                        }
                    }
                }
                if state.editingEntryIsMastered,
                   let editingID = state.editingEntryID,
                   state.pendingRetrainEntryID != editingID {
                    Section {
                        Button {
                            state.requestRetrain(entryID: editingID)
                        } label: {
                            Label(AppStrings.text("重新训练"), systemImage: "arrow.triangle.2.circlepath")
                        }
                    }
                }
                if let error = state.errorMessage {
                    Text(error).foregroundStyle(PhraseEchoColors.error)
                }
            }
            .navigationTitle("编辑条目")
            .navigationBarTitleDisplayMode(.inline)
            .interactiveDismissDisabled(state.isSavingEdit)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { state.cancelEditing() }
                        .disabled(state.isSavingEdit)
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        Task { _ = await state.saveEdit() }
                    }
                    .disabled(state.isSavingEdit)
                }
            }
        }
    }
}

struct CategoryManagementView: View {
    @Environment(\.dismiss) private var dismiss
    @Bindable var state: LibraryState
    private let selectedCategoryID: Binding<Int64?>?
    @State private var newName = ""
    @State private var editingID: Int64?
    @State private var editingName = ""
    @State private var deletingID: Int64?
    @State private var deletionImpact: CategoryDeletionImpact?

    init(state: LibraryState, selectedCategoryID: Binding<Int64?>? = nil) {
        self.state = state
        self.selectedCategoryID = selectedCategoryID
    }

    func selectCategory(_ categoryID: Int64) {
        selectedCategoryID?.wrappedValue = categoryID
    }

    var body: some View {
        NavigationStack {
            List {
                Section("新建分类") {
                    HStack {
                        TextField("分类名称", text: $newName)
                        Button("创建") {
                            let name = newName
                            Task {
                                if await state.createCategory(name: name) { newName = "" }
                            }
                        }
                        .disabled(newName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    }
                }
                Section("已有分类") {
                    ForEach(state.categories, id: \.id) { category in
                        HStack {
                            if editingID == category.id {
                                TextField("分类名称", text: $editingName)
                                Button("保存") {
                                    let id = category.id
                                    let name = editingName
                                    Task {
                                        if await state.renameCategory(categoryID: id, name: name) { editingID = nil }
                                    }
                                }
                            } else {
                                if selectedCategoryID != nil {
                                    Button {
                                        selectCategory(category.id)
                                        dismiss()
                                    } label: {
                                        HStack(spacing: 10) {
                                            Image(systemName: "folder")
                                                .foregroundStyle(.secondary)
                                            Text(category.name)
                                                .foregroundStyle(.primary)
                                            if selectedCategoryID?.wrappedValue == category.id {
                                                Image(systemName: "checkmark")
                                                    .fontWeight(.semibold)
                                                    .foregroundStyle(.tint)
                                            }
                                            Spacer()
                                            Text("\(state.languageCategoryCounts[category.id, default: 0])")
                                                .font(.subheadline.monospacedDigit())
                                                .foregroundStyle(.secondary)
                                        }
                                        .contentShape(Rectangle())
                                    }
                                    .buttonStyle(.plain)
                                } else {
                                    Image(systemName: "folder")
                                        .foregroundStyle(.secondary)
                                    Text(category.name)
                                    Spacer()
                                    Text("\(state.languageCategoryCounts[category.id, default: 0])")
                                        .font(.subheadline.monospacedDigit())
                                        .foregroundStyle(.secondary)
                                }
                                if category.id != 1 {
                                    Menu {
                                        Button {
                                            editingID = category.id
                                            editingName = category.name
                                        } label: {
                                            Label("重命名", systemImage: "pencil")
                                        }
                                        Button(role: .destructive) {
                                            Task {
                                                guard let impact = await state.categoryDeletionImpact(categoryID: category.id) else { return }
                                                deletionImpact = impact
                                                deletingID = category.id
                                            }
                                        } label: {
                                            Label("删除", systemImage: "trash")
                                        }
                                    } label: {
                                        Image(systemName: "ellipsis.circle")
                                            .foregroundStyle(.secondary)
                                            .frame(minWidth: 44, minHeight: 44)
                                            .contentShape(Rectangle())
                                            .accessibilityLabel("分类操作：\(category.name)")
                                    }
                                    .buttonStyle(.borderless)
                                }
                            }
                        }
                    }
                }
                if let error = state.errorMessage {
                    Section { Text(error).foregroundStyle(PhraseEchoColors.error) }
                }
            }
            .navigationTitle(
                selectedCategoryID == nil
                    ? AppStrings.text("分类管理")
                    : AppStrings.text("选择分类")
            )
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("完成") { dismiss() } }
            }
            .task { await state.reloadCategoriesOnly() }
            .overlay(alignment: .bottom) {
                if let status = state.statusMessage {
                    AppToast(message: status)
                        .padding(.bottom, 12)
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                }
            }
        }
        .confirmationDialog(
            "删除分类？",
            isPresented: Binding(
                get: { deletingID != nil },
                set: {
                    if !$0 {
                        deletingID = nil
                        deletionImpact = nil
                    }
                }
            ),
            titleVisibility: .visible
        ) {
            Button(role: .destructive) {
                guard let id = deletingID else { return }
                deletingID = nil
                deletionImpact = nil
                Task { _ = await state.deleteCategory(categoryID: id, confirmed: true) }
            } label: {
                Text(deletionImpact?.totalCount == 0 ? LocalizedStringKey("删除") : LocalizedStringKey("删除并迁移条目"))
            }
            Button("取消", role: .cancel) {}
        } message: {
            Text(deleteConfirmationMessage)
        }
    }

    private var deleteConfirmationMessage: String {
        guard let impact = deletionImpact else { return "" }
        guard impact.totalCount > 0 else {
            return AppStrings.text("该分类为空。")
        }
        let summary = String.localizedStringWithFormat(
            AppStrings.text("该分类共有 %lld 条内容，将全部移动到 General。"),
            Int64(impact.totalCount)
        )
        guard impact.languageCounts.count > 1 else { return summary }
        let breakdown = impact.languageCounts
            .sorted {
                if $0.value != $1.value { return $0.value > $1.value }
                return $0.key < $1.key
            }
            .map { code, count in
                let name = SupportedLanguage.fromCode(code)?.displayName ?? code
                return "\(name) \(count)"
            }
            .joined(separator: " · ")
        return "\(summary)\n\(breakdown)"
    }
}
