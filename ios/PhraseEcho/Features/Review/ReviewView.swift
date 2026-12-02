import SwiftUI

internal func reviewCategoryDisplayCount(mode: ReviewMode, due: Int, radio: Int) -> Int {
    mode == .radio ? radio : due
}

/// Starts the review session for the language selected on the home screen.
/// A changed language ends the previous locked session; category changes load
/// the new queue before replacing the visible locked session.
@MainActor
internal func prepareReviewSession(
    state: ReviewState,
    entryLanguage: SupportedLanguage?,
    categoryID: Int64?
) async {
    guard !state.isSubmitting, let language = entryLanguage else { return }

    if let lockedLanguage = state.lockedLanguage {
        if lockedLanguage == language {
            if let request = state.registerCategorySelection(categoryID) {
                await state.loadCategory(request)
            }
        } else {
            state.endSession()
            state.selectedLanguage = language
            state.categoryChanged(categoryID)
            await state.start()
        }
        return
    }

    state.selectedLanguage = language
    state.categoryChanged(categoryID)
    await state.start()
}

public struct ReviewView: View {
    public static let modeSwitcherMaxWidth: CGFloat = 320
    public static let radioControlHitSize: CGFloat = 56
    public static let radioPlayButtonSize: CGFloat = 60
    public static let radioPlayIconSize: CGFloat = 24
    public static let radioControlBarHeight: CGFloat = 78

    @Environment(\.dismiss) private var dismiss
    @ScaledMetric(relativeTo: .title) internal var radioPhraseSize = 30.0
    @ScaledMetric(relativeTo: .callout) internal var gradeButtonHeight = 62.0
    @Environment(\.dynamicTypeSize) internal var dynamicTypeSize
    @Bindable internal var state: ReviewState
    internal let entryLanguage: SupportedLanguage?
    internal let statisticsState: StatisticsState?
    internal let sageGreen = PhraseEchoColors.secondaryBrand
    internal let radioPlayGreen = PhraseEchoColors.primary
    @State internal var editingEntry: EntrySnapshot?
    @State private var showStatistics = false
    @State private var preserveSession = false
    @State private var deletedEntryForUndo: ReviewEntryDeletion?
    @State private var deletionToastGeneration = 0
    @State private var statusToastVisible = false
    @State private var statusToastGeneration = 0
    @State private var isModeSwitching = false

    public init(
        state: ReviewState,
        initialLanguage: SupportedLanguage? = nil,
        statisticsState: StatisticsState? = nil
    ) {
        _state = Bindable(wrappedValue: state)
        entryLanguage = initialLanguage
        self.statisticsState = statisticsState
    }

    public var body: some View {
        VStack(spacing: 0) {
            modeSwitcher
                .padding(.horizontal, 20)
                .padding(.top, 8)
                .padding(.bottom, 8)

            if state.mode == .radio {
                radioView
            } else if let entry = state.currentEntry, state.completion == .inProgress {
                reviewCard(entry)
            } else {
                completionView
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(PhraseEchoColors.background.ignoresSafeArea())
        .navigationBarTitleDisplayMode(.inline)
        .navigationTitle("")
        .toolbarBackground(.visible, for: .navigationBar)
        .toolbarBackground(PhraseEchoColors.background, for: .navigationBar)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                if entryLanguage != nil || state.lockedLanguage != nil {
                    categoryMenu
                }
            }
        }
        .overlay(alignment: .bottom) {
            VStack(spacing: 8) {
                if deletedEntryForUndo != nil {
                    AppToast(message: AppStrings.text("已删除 1 条"), actionTitle: AppStrings.text("撤销")) {
                        undoDeletion()
                    }
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                }
                if state.pendingRetrainEntryID != nil {
                    AppToast(message: AppStrings.text("已加入重新训练，约 1 天后练习"), actionTitle: AppStrings.text("撤销")) {
                        state.undoRadioRetrain()
                    }
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                }
                if statusToastVisible, let status = state.statusMessage {
                    AppToast(message: status)
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                }
            }
            .padding(.bottom, 8)
        }
        .animation(.easeInOut(duration: 0.2), value: deletedEntryForUndo != nil)
        .animation(.easeInOut(duration: 0.2), value: state.pendingRetrainEntryID != nil)
        .animation(.easeInOut(duration: 0.2), value: statusToastVisible)
        .safeAreaInset(edge: .bottom, spacing: 0) {
            if state.mode == .radio {
                if !state.radioQueue.isEmpty, state.radioCurrentEntry != nil {
                    radioControlBar
                        .padding(.bottom, 120)
                }
            } else if state.currentEntry != nil, state.completion == .inProgress {
                if state.canAdvance {
                    Button {
                        Task { await state.next() }
                    } label: {
                        Text("下一个")
                            .font(.callout.weight(.medium))
                            .foregroundStyle(PhraseEchoColors.secondaryBrand)
                            .multilineTextAlignment(.center)
                            .lineLimit(2)
                            .frame(maxWidth: .infinity)
                            .frame(minHeight: gradeButtonHeight)
                            .background(PhraseEchoColors.surfaceElevated, in: Capsule())
                            .overlay(
                                Capsule()
                                    .stroke(
                                        PhraseEchoColors.secondaryBrand,
                                        lineWidth: 1
                                    )
                            )
                    }
                    .buttonStyle(.plain)
                    .disabled(state.isSubmitting || state.isChangingQueue)
                    .padding(.horizontal, 20)
                    .padding(.vertical, 8)
                    .padding(.bottom, 120)
                } else {
                    ratingBar
                        .padding(.bottom, 120)
                }
            }
        }
        .task {
            let generation = state.sessionGeneration
            await state.load()
            guard !Task.isCancelled, generation == state.sessionGeneration else { return }
            await prepareReviewSession(
                state: state,
                entryLanguage: entryLanguage,
                categoryID: state.lockedCategoryID ?? state.selectedCategoryID
            )
        }
        .onChange(of: state.statusMessageRevision) { _, _ in
            presentStatusToast(state.statusMessage)
        }
        .navigationDestination(isPresented: $showStatistics) {
            if let statisticsState {
                StatisticsView(state: statisticsState)
            }
        }
        .sheet(
            isPresented: Binding(
                get: { editingEntry != nil },
                set: { isPresented in
                    if !isPresented { editingEntry = nil }
                }
            ),
            onDismiss: { editingEntry = nil }
        ) {
            if let entry = editingEntry {
                ReviewEditSheet(
                    entry: entry,
                    categories: state.categories,
                    onSave: { text, translation, phonetic, notes, categoryID in
                        let saved = await state.editCurrent(
                            text: text,
                            translation: translation,
                            phonetic: phonetic,
                            notes: notes,
                            categoryID: categoryID
                        )
                        return saved ? nil : state.errorMessage
                    }
                )
            }
        }
        .onDisappear {
            if !preserveSession {
                state.endSession()
            }
            preserveSession = false
        }
    }

    internal func finishSession() {
        state.endSession()
        dismiss()
    }

    internal func openStatistics() {
        guard let statisticsState else { return }
        statisticsState.selectedLanguage = state.lockedLanguage ?? state.selectedLanguage
        statisticsState.selectedCategoryID = state.lockedCategoryID
        preserveSession = true
        showStatistics = true
    }

    private var modeSwitcher: some View {
        Picker(
            selection: modePickerSelection,
            label: Text(AppStrings.text("复习模式"))
        ) {
            Text(AppStrings.text("每日复习"))
                .tag(ReviewMode.daily)
            Text(AppStrings.text("连续听"))
                .tag(ReviewMode.radio)
        }
        .pickerStyle(.segmented)
        .labelsHidden()
        .disabled(isModeSwitching || state.isSubmitting || state.isChangingQueue)
        .frame(maxWidth: Self.modeSwitcherMaxWidth)
    }

    private var modePickerSelection: Binding<ReviewMode> {
        Binding(
            get: { state.mode },
            set: { newMode in
                guard !isModeSwitching, state.mode != newMode else { return }
                isModeSwitching = true
                Task { @MainActor in
                    await state.setMode(newMode)
                    isModeSwitching = false
                }
            }
        )
    }

    private var categoryMenu: some View {
        Menu {
            let allCount = reviewCategoryDisplayCount(
                mode: state.mode,
                due: state.dueCount,
                radio: state.radioAllCount
            )
            Picker(selection: categoryPickerSelection) {
                Text("\(AppStrings.text("全部")) (\(allCount))")
                    .tag(Int64?.none)
                ForEach(state.categories, id: \.id) { category in
                    let count = reviewCategoryDisplayCount(
                        mode: state.mode,
                        due: state.categoryDueCounts[category.id, default: 0],
                        radio: state.radioCategoryCounts[category.id, default: 0]
                    )
                    Text("\(category.name) (\(count))")
                        .tag(Optional(category.id))
                }
            } label: {
                EmptyView()
            }
            .pickerStyle(.inline)
        } label: {
            HStack(spacing: 4) {
                Text(categoryName)
                    .lineLimit(1)
                    .truncationMode(.tail)
                    .layoutPriority(1)
                Image(systemName: "chevron.down")
                    .font(.caption2.weight(.semibold))
            }
            .font(.subheadline.weight(.medium))
            .foregroundStyle(.primary)
            .padding(.horizontal, 5)
            .frame(maxWidth: 140, minHeight: 28)
            .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(AppStrings.text("复习分类"))
        .disabled(state.isSubmitting || state.isLoadingQueue)
    }

    private var categoryPickerSelection: Binding<Int64?> {
        Binding(
            get: { state.selectedCategoryID },
            set: { restartWithCategory($0) }
        )
    }

    private var categoryName: String {
        guard let categoryID = state.selectedCategoryID else {
            return AppStrings.text("全部")
        }
        guard let category = state.categories.first(where: { $0.id == categoryID }) else {
            return AppStrings.text("全部")
        }
        return category.name
    }

    private func restartWithCategory(_ categoryID: Int64?) {
        guard let language = state.lockedLanguage ?? state.selectedLanguage else { return }
        if state.mode == .radio {
            Task { await state.setRadioCategory(categoryID) }
            return
        }
        if state.lockedLanguage != nil {
            guard let request = state.registerCategorySelection(categoryID) else { return }
            Task { await state.loadCategory(request) }
        } else {
            state.selectCategory(categoryID)
            Task {
                await prepareReviewSession(state: state, entryLanguage: language, categoryID: categoryID)
            }
        }
    }

    internal func presentDeletionToast(_ deletion: ReviewEntryDeletion) {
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

    private func presentStatusToast(_ status: String?) {
        guard status != nil else {
            statusToastVisible = false
            return
        }
        statusToastVisible = true
        statusToastGeneration += 1
        let generation = statusToastGeneration
        Task { @MainActor in
            try? await Task.sleep(for: .seconds(2))
            guard statusToastGeneration == generation else { return }
            statusToastVisible = false
        }
    }
}
