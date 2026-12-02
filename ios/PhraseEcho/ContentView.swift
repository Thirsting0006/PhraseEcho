import SwiftUI
import Translation
import UIKit

struct ContentView: View {
    private static let brandGreen = PhraseEchoColors.primary
    private static let composerOptionGray = Color(uiColor: .systemGray3)

    // The action bar and the composer's bottom reservation must use the same
    // stable design height. Runtime geometry can publish a temporary height
    // during safe-area layout and caused the iPhone 14 gap fixed here.
    static let homeActionBarHeight: CGFloat = 78

    private let tts: TextToSpeechService
    private let speech: SpeechRecognitionService
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    @State private var isHomeVisible = false
    @State private var speechPrewarmTask: Task<Void, Never>?
    @State private var state: AddState
    @State private var reviewState: ReviewState
    @State private var libraryState: LibraryState
    @State private var hasLoadedHomeLibrary = false
    @State private var needsLibraryRefreshAfterReview = false
    @State private var settingsState: SettingsState
    @State private var statisticsState: StatisticsState
    @State private var showingCategorySheet = false
    @State private var microphoneCancelArmed = false
    @State private var feedbackVisible = false
    @State private var feedbackGeneration = 0
    @State private var isKeyboardVisible = false
    @State private var homeViewportWidth: CGFloat = 0
    @State private var isHomeSearchPresented = false
    @State private var isHomeFilterPresented = false
    @State private var isShowingSettings = false
    @State private var isTextEntryPresented = false
    @State private var homeTrailingAction: HomeBrowseTrailingAction = .review
    @State private var homeScrollPhase: ScrollPhase = .idle
    @State private var homeScrollStartOffset: CGFloat?
    @State private var scrollToTopRequest = 0
    @State private var composerFocusedField: EditorField?
    @FocusState private var focusedField: EditorField?

    private struct FeedbackNotice {
        let message: String
        let systemImage: String
        let color: Color
    }

    private enum EditorField: Hashable {
        case search
        case text
        case translation
    }

    private var homeControlSurfaceColor: Color { PhraseEchoColors.surfaceElevated }

    private var isHomeComposerPresented: Bool {
        Self.shouldPresentHomeComposer(
            hasPendingText: state.hasPendingText,
            isRecognizing: state.isRecognizing,
            isTextEntryPresented: isTextEntryPresented
        )
    }

    init(store: PhraseStore, tts: TextToSpeechService, speech: SpeechRecognitionService, preferences: AppPreferences, keychain: KeychainService, cloudBackup: ICloudBackupService) {
        self.tts = tts
        self.speech = speech
        let speak: (String, SupportedLanguage) async throws -> Void = { text, language in
            try await tts.speak(text, language: language)
        }
        let speakAndWait: (String, SupportedLanguage, SpeechPlaybackStartCompletion) async throws -> Void = { text, language, playbackStart in
            try await tts.speakAndWait(text, language: language, playbackStart: playbackStart)
        }
        let addState = AddState(
            store: store,
            speak: speak,
            requiresPreparedRecognition: speech.requiresPreparedRecognition,
            prewarmRecognitionIfAuthorized: { language in
                try await speech.prewarmIfAlreadyAuthorized(language: language)
            },
            prepareRecognition: { language in
                try await speech.prewarm(language: language)
            },
            startRecognition: { language, onTranscript, onFailure, onAudioCaptureStarted in
                tts.stop()
                try await speech.start(
                    language: language,
                    onTranscript: onTranscript,
                    onFailure: onFailure,
                    onAudioCaptureStarted: onAudioCaptureStarted
                )
            },
            stopRecognition: { speech.stop() },
            cancelRecognition: { speech.cancel() },
            preferences: preferences,
            aiService: AIAnalysisService(keychain: keychain)
        )
        let reviewState = ReviewState(
            store: store,
            speak: speak,
            speakAndWait: speakAndWait,
            stopSpeaking: { tts.stop() },
            preferences: preferences
        )
        let libraryState = LibraryState(store: store, preferences: preferences, speak: speak)
        let statisticsState = StatisticsState(store: store, preferences: preferences)
        libraryState.onCategoryMutation = { deletedCategoryID in
            try? await addState.reload()
            await reviewState.reloadAfterCategoryMutation(deletedCategoryID: deletedCategoryID)
            await statisticsState.load()
        }
        let settingsState = SettingsState(store: store, preferences: preferences, keychain: keychain, cloudBackup: cloudBackup, previewSpeech: speak, onRestore: {
            try await addState.reload()
            await libraryState.resetFiltersAfterRestore()
            await reviewState.resetFiltersAfterRestore()
            await statisticsState.resetFiltersAfterRestore()
        })
        _state = State(initialValue: addState)
        _reviewState = State(initialValue: reviewState)
        _libraryState = State(initialValue: libraryState)
        _settingsState = State(initialValue: settingsState)
        _statisticsState = State(initialValue: statisticsState)
    }

    private func loadHomeLibraryIfNeeded() async {
        guard !hasLoadedHomeLibrary else { return }
        await libraryState.load()
        guard !Task.isCancelled else { return }
        hasLoadedHomeLibrary = true
        // A load restarted after returning from Review is already current.
        // An off-screen completion must preserve the marker for Home's refresh.
        if isHomeVisible {
            needsLibraryRefreshAfterReview = false
        }
    }

    private func refreshHomeLibraryAfterReviewIfNeeded() {
        guard needsLibraryRefreshAfterReview, hasLoadedHomeLibrary else { return }
        needsLibraryRefreshAfterReview = false
        Task { await libraryState.refresh() }
    }

    private func dismissInputFocus() {
        focusedField = nil
        composerFocusedField = nil
    }

    private func openSettings() {
        // The home composer remains in the navigation hierarchy while
        // Settings is pushed. Clear its focus before the transition so an
        // off-screen UITextView cannot request a keyboard session.
        dismissInputFocus()
        isTextEntryPresented = false
        isKeyboardVisible = false
        isShowingSettings = true
    }

    private func beginHomeFilterMode() {
        guard !libraryState.isSelectionMode else { return }
        dismissInputFocus()
        if !state.hasPendingText {
            isTextEntryPresented = false
        }
        isHomeFilterPresented = true
    }

    private func beginHomeSearchMode() {
        guard !libraryState.isSelectionMode else { return }
        dismissInputFocus()
        if !state.hasPendingText {
            isTextEntryPresented = false
        }
        isHomeFilterPresented = false
        isHomeSearchPresented = true
    }

    private func beginTextEntry() {
        guard !libraryState.isSelectionMode else { return }
        isTextEntryPresented = true
        Task { @MainActor in
            await Task.yield()
            composerFocusedField = .text
        }
    }

    private func beginHomeSelectionMode(for entryID: Int64) {
        guard Self.canBeginHomeSelection(
            isMicrophonePressed: state.isMicrophonePressed,
            isRecognizing: state.isRecognizing
        ) else { return }
        dismissInputFocus()
        if !state.hasPendingText {
            isTextEntryPresented = false
        }
        libraryState.beginSelectionMode(selecting: entryID)
    }

    var body: some View {
        NavigationStack {
            ZStack(alignment: .bottom) {
                LibraryListContent(
                    state: libraryState,
                    onEntryTap: dismissInputFocus,
                    onBeginSelection: beginHomeSelectionMode(for:),
                    onOpenSettings: openSettings,
                    scrollToTopRequest: scrollToTopRequest
                )
                    .scrollDismissesKeyboard(.interactively)
                    // The dedicated touch control owns the hold while active;
                    // do not let the list move underneath the user's finger.
                    .scrollDisabled(state.isMicrophonePressed || state.isRecognizing)
                    .onScrollGeometryChange(for: HomeScrollPosition.self) { geometry in
                        HomeScrollPosition(
                            distanceFromTop: geometry.contentOffset.y + geometry.contentInsets.top,
                            viewportHeight: geometry.containerSize.height
                        )
                    } action: { _, position in
                        if homeScrollPhase.isScrolling {
                            homeTrailingAction = Self.homeBrowseTrailingActionDuringScroll(
                                currentAction: homeTrailingAction,
                                startingOffset: homeScrollStartOffset ?? position.distanceFromTop,
                                currentOffset: position.distanceFromTop,
                                viewportHeight: position.viewportHeight
                            )
                        } else {
                            homeTrailingAction = Self.homeBrowseTrailingActionAfterScrollEnds(
                                currentAction: homeTrailingAction,
                                startingOffset: homeScrollStartOffset ?? position.distanceFromTop,
                                endingOffset: position.distanceFromTop,
                                viewportHeight: position.viewportHeight
                            )
                        }
                    }
                    .onScrollPhaseChange { oldPhase, newPhase, context in
                        let position = HomeScrollPosition(
                            distanceFromTop: context.geometry.contentOffset.y
                                + context.geometry.contentInsets.top,
                            viewportHeight: context.geometry.containerSize.height
                        )
                        if oldPhase == .idle, newPhase != .idle {
                            homeScrollStartOffset = position.distanceFromTop
                        }
                        homeScrollPhase = newPhase
                        if newPhase == .idle {
                            homeTrailingAction = Self.homeBrowseTrailingActionAfterScrollEnds(
                                currentAction: homeTrailingAction,
                                startingOffset: homeScrollStartOffset ?? position.distanceFromTop,
                                endingOffset: position.distanceFromTop,
                                viewportHeight: position.viewportHeight
                            )
                            homeScrollStartOffset = nil
                        }
                    }
                    .background(PhraseEchoColors.background)
                    .frame(maxHeight: .infinity)
                    .task {
                        await state.load()
                    }
                    .task {
                        await settingsState.load()
                    }
                    .task {
                        await loadHomeLibraryIfNeeded()
                    }
                    .onChange(of: state.isRecognizing) { _, isRecognizing in
                        if !isRecognizing {
                            if !state.hasPendingText && !isKeyboardVisible {
                                isTextEntryPresented = false
                            }
                        }
                    }
                    .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillShowNotification)) { notification in
                        withAnimation(.easeOut(duration: Self.keyboardAnimationDuration(notification))) {
                            isKeyboardVisible = true
                        }
                    }
                    .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { notification in
                        withAnimation(.easeOut(duration: Self.keyboardAnimationDuration(notification))) {
                            isKeyboardVisible = false
                            if !state.hasPendingText && !state.isRecognizing {
                                isTextEntryPresented = false
                            }
                        }
                    }
                    .safeAreaInset(edge: .bottom, spacing: 0) {
                        if !libraryState.isSelectionMode {
                            VStack(spacing: 0) {
                                if let message = state.speechPreparationMessage,
                                   let hint = state.speechPreparationHint {
                                    speechPreparationBanner(
                                        message: message,
                                        hint: hint
                                    )
                                    .padding(.bottom, 8)
                                }

                                if isHomeComposerPresented {
                                    compactComposer
                                }

                                Color.clear
                                    .frame(
                                        height: Self.homeActionBarBottomReservation(
                                            isKeyboardVisible: isKeyboardVisible
                                        )
                                    )
                            }
                            .background {
                                if isHomeComposerPresented {
                                    PhraseEchoColors.background
                                        .ignoresSafeArea(.container, edges: .bottom)
                                }
                            }
                        }
                    }

                if !libraryState.isSelectionMode {
                    if !isHomeComposerPresented {
                        floatingActionFade
                            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottom)
                            .ignoresSafeArea(edges: .bottom)
                            .ignoresSafeArea(.keyboard, edges: .bottom)
                            .zIndex(0.5)
                    }

                    VStack(spacing: 0) {
                        Spacer(minLength: 0)
                        actionBar
                            .frame(maxWidth: .infinity)
                            .offset(y: 6)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    // Keep the action bar fixed at the screen bottom so the
                    // keyboard covers it instead of moving the whole bar upward.
                    .ignoresSafeArea(.keyboard, edges: .bottom)
                    .zIndex(1)
                }

            }
            .onGeometryChange(for: CGFloat.self) { proxy in
                proxy.size.width
            } action: { width in
                homeViewportWidth = width
            }
            .safeAreaInset(edge: .top, spacing: 0) {
                if isHomeFilterPresented, dynamicTypeSize.isAccessibilitySize, !libraryState.isSelectionMode {
                    LibraryFilterControls(state: libraryState)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 8)
                        .background(PhraseEchoColors.background)
                }
            }
            .toolbar {
                if libraryState.isSelectionMode {
                    ToolbarItem(placement: .principal) {
                        Text("已选择 \(libraryState.selectedIDs.count) 条")
                            .font(.headline)
                            .monospacedDigit()
                    }
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("取消", role: .cancel) {
                            libraryState.endSelectionMode()
                        }
                        .accessibilityLabel("取消选择")
                    }
                } else if isHomeFilterPresented {
                    if dynamicTypeSize.isAccessibilitySize {
                        ToolbarItem(placement: .principal) {
                            Text("筛选").font(.headline)
                        }
                        ToolbarItem(placement: .topBarTrailing) {
                            Button { isHomeFilterPresented = false } label: {
                                Image(systemName: "xmark")
                                    .frame(width: 44, height: 44)
                                    .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            .background(homeControlSurfaceColor, in: Circle())
                            .overlay(Circle().stroke(Color.primary.opacity(0.14), lineWidth: 0.75))
                            .accessibilityLabel("关闭筛选")
                        }
                    } else {
                        ToolbarItem(placement: .principal) {
                            HStack(spacing: 8) {
                                LibraryFilterControls(
                                    state: libraryState,
                                    toolbarWidth: max(0, homeViewportWidth - 84)
                                )

                                Button {
                                    isHomeFilterPresented = false
                                } label: {
                                    Image(systemName: "xmark")
                                }
                                .buttonStyle(.plain)
                                .frame(width: 44, height: 44)
                                .background(homeControlSurfaceColor, in: Circle())
                                .overlay {
                                    Circle()
                                        .stroke(Color.primary.opacity(0.14), lineWidth: 0.75)
                                }
                                .accessibilityLabel("关闭筛选")
                            }
                            .frame(width: max(0, homeViewportWidth - 32))
                        }
                    }
                } else if isHomeSearchPresented {
                    ToolbarItem(placement: .principal) {
                        HStack(spacing: 8) {
                            HStack(spacing: 8) {
                                Image(systemName: "magnifyingglass")
                                    .font(.system(size: 17, weight: .medium))
                                    .foregroundStyle(.primary)
                                    .fixedSize()

                                TextField(
                                    "搜索原文或翻译",
                                    text: Binding(
                                        get: { libraryState.searchText },
                                        set: { libraryState.searchText = $0 }
                                    )
                                )
                                .textFieldStyle(.plain)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .submitLabel(.search)
                                .focused($focusedField, equals: .search)
                                .layoutPriority(1)
                            }
                            .padding(.horizontal, 14)
                            .frame(maxWidth: .infinity, minHeight: 44)
                            .background(homeControlSurfaceColor, in: Capsule())
                            .overlay {
                                Capsule()
                                    .stroke(Color.primary.opacity(0.14), lineWidth: 0.75)
                            }

                            Button {
                                isHomeSearchPresented = false
                            } label: {
                                Image(systemName: "xmark")
                            }
                            .buttonStyle(.plain)
                            .frame(width: 44, height: 44)
                            .background(homeControlSurfaceColor, in: Circle())
                            .overlay {
                                Circle()
                                    .stroke(Color.primary.opacity(0.14), lineWidth: 0.75)
                            }
                            .accessibilityLabel("关闭搜索")
                        }
                        .frame(width: max(0, homeViewportWidth - 32))
                        .task {
                            focusedField = .search
                        }
                    }
                } else {
                    ToolbarItemGroup(placement: .topBarLeading) {
                        Button(action: beginHomeSearchMode) {
                            Image(systemName: "magnifyingglass")
                        }
                        .foregroundStyle(.secondary)
                        .accessibilityLabel("搜索")

                        Button(action: beginHomeFilterMode) {
                            ZStack(alignment: .topTrailing) {
                                Image(systemName: "line.3.horizontal.decrease")
                                if hasActiveHomeFilters {
                                    Circle()
                                        .fill(Self.brandGreen)
                                        .frame(width: 6, height: 6)
                                        .offset(x: 4, y: -3)
                                }
                            }
                            .foregroundStyle(hasActiveHomeFilters ? Self.brandGreen : .secondary)
                        }
                        .accessibilityLabel("筛选")
                    }
                    ToolbarItem(placement: .topBarTrailing) {
                        Button(action: openSettings) {
                            Image(systemName: "gearshape")
                        }
                        .foregroundStyle(.secondary)
                        .accessibilityLabel("设置")
                    }
                }
            }
            .navigationDestination(isPresented: $isShowingSettings) {
                SettingsView(state: settingsState)
            }
            .sheet(isPresented: $showingCategorySheet) {
                CategoryManagementView(
                    state: libraryState,
                    selectedCategoryID: Binding(
                        get: { state.categoryID },
                        set: { categoryID in
                            guard state.categoryID != categoryID else { return }
                            state.categoryID = categoryID
                            let categoryName = state.categories.first(where: { $0.id == categoryID })?.name ?? "General"
                            state.statusMessage = String(localized: "将保存到 \(categoryName)")
                        }
                    )
                )
                .presentationDetents([.medium, .large])
            }
            .translationTask(state.translationConfiguration) { session in
                await state.handleAutomaticTranslation(session)
            }
            .onAppear {
                isHomeVisible = true
                if isShowingSettings {
                    // Scene restoration can restore the Settings destination
                    // together with stale focus state from the home composer.
                    dismissInputFocus()
                    isTextEntryPresented = false
                    isKeyboardVisible = false
                }
                StartupDiagnostics.mark("home.appear")
                state.speechModelPreparationLanguage = speech.modelPreparationLanguage
                speech.onModelPreparationChanged = { [weak state] language in
                    state?.speechModelPreparationLanguage = language
                }
                startHomeSpeechPrewarming()
                refreshHomeLibraryAfterReviewIfNeeded()
            }
            .onDisappear {
                isHomeVisible = false
                isKeyboardVisible = false
                dismissInputFocus()
                microphoneCancelArmed = false
                stopHomeSpeechPrewarming()
                state.cancelSpeechRecognition()
                state.invalidateAutomaticTranslation()
                state.invalidateAIAnalysis()
            }
            .onChange(of: isShowingSettings) { _, isPresented in
                guard isPresented else { return }
                dismissInputFocus()
                isTextEntryPresented = false
                isKeyboardVisible = false
            }
            .onChange(of: scenePhase) { _, newPhase in
                switch Self.speechScenePhaseAction(for: newPhase, homeVisible: isHomeVisible) {
                case .noOp:
                    break
                case .suspendPrewarming:
                    microphoneCancelArmed = false
                    stopHomeSpeechPrewarming()
                    state.cancelSpeechRecognition()
                case .restorePrewarming:
                    startHomeSpeechPrewarming()
                    Task { await statisticsState.refreshIfLoaded() }
                }
            }
            .onChange(of: state.selectedLanguage) { _, language in
                settingsState.learningLanguage = language
                Task { await libraryState.languageChanged(language) }
                reviewState.languageChanged(language)
                statisticsState.selectedLanguage = language
            }
            .onChange(of: isHomeSearchPresented) { wasPresented, isPresented in
                if isPresented {
                    isHomeFilterPresented = false
                } else if wasPresented {
                    if focusedField == .search {
                        focusedField = nil
                    }
                    if !libraryState.isSelectionMode {
                        libraryState.searchText = ""
                    }
                }
            }
            .onChange(of: libraryState.isSelectionMode) { wasSelectionMode, isSelectionMode in
                if isSelectionMode {
                    isHomeFilterPresented = false
                    isHomeSearchPresented = false
                } else if wasSelectionMode {
                    libraryState.searchText = ""
                }
            }
            .onChange(of: settingsState.learningLanguage) { _, language in
                guard state.selectedLanguage != language else { return }
                reviewState.languageChanged(language)
                statisticsState.selectedLanguage = language
                Task {
                    await state.languageChanged(language)
                }
            }
            .onChange(of: settingsState.translationTarget) { _, target in
                state.translationTargetChanged(target)
            }
            .onChange(of: state.errorMessage) { _, _ in
                presentFeedback()
            }
            .onChange(of: state.warningMessage) { _, _ in
                presentFeedback()
            }
            .onChange(of: state.statusMessage) { _, _ in
                presentFeedback()
            }
            .overlay(alignment: .bottom) {
                VStack(spacing: 8) {
                    if feedbackVisible, let notice = feedbackNotice {
                        Group {
                            if notice.systemImage == "checkmark.circle.fill" {
                                AppToast(message: notice.message)
                            } else {
                                feedbackRow(notice.message, systemImage: notice.systemImage, color: notice.color)
                            }
                        }
                        .allowsHitTesting(false)
                    }
                }
                .padding(.horizontal, 20)
                .padding(.bottom, 122)
                .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        .sheet(isPresented: Binding(
            get: { libraryState.editingEntryID != nil },
            set: { if !$0 { libraryState.cancelEditing() } }
        )) {
            EntryEditView(state: libraryState)
        }
        .overlayPreferenceValue(MicrophoneCenterPreferenceKey.self) { microphoneCenter in
            GeometryReader { proxy in
                if let microphoneCenter, recordingOverlayPresentation != .hidden {
                    DecorativeRecordingOverlay(
                        presentation: recordingOverlayPresentation,
                        microphoneCenter: proxy[microphoneCenter]
                    )
                }
            }
        }
    }

    private func startHomeSpeechPrewarming() {
        guard isHomeVisible, speechPrewarmTask == nil else { return }
        speechPrewarmTask = Task { @MainActor in
            defer { speechPrewarmTask = nil }
            await state.prewarmSpeechRecognition()
        }
    }

    private func stopHomeSpeechPrewarming() {
        speechPrewarmTask?.cancel()
    }

    private var recordingOverlayPresentation: RecordingOverlayPresentation {
        .resolve(
            isActive: state.isMicrophonePressed || state.isRecognizing,
            phase: state.speechPhase,
            cancelArmed: microphoneCancelArmed,
            hasCapturedAudioThisLaunch: state.lastRecordingLatency != nil
        )
    }

    private var hasActiveHomeFilters: Bool {
        libraryState.selectedCategoryID != nil
            || libraryState.selectedType != .all
            || libraryState.selectedProgress != .all
    }

    private var compactComposer: some View {
        @Bindable var state = state
        let translation = state.translation.trimmingCharacters(in: .whitespacesAndNewlines)
        let phonetic = state.phonetic.trimmingCharacters(in: .whitespacesAndNewlines)
        let grammarNotes = state.grammarNotes.trimmingCharacters(in: .whitespacesAndNewlines)
        let isComposerFocused = composerFocusedField == .text || composerFocusedField == .translation
        let sourceText = Binding(
            get: { state.recognitionPreviewText ?? state.text },
            set: { state.text = $0 }
        )
        let sourceFocus = Binding(
            get: { composerFocusedField == .text },
            set: { isFocused in
                if isFocused {
                    composerFocusedField = .text
                } else if composerFocusedField == .text {
                    composerFocusedField = nil
                }
            }
        )
        let translationFocus = Binding(
            get: { composerFocusedField == .translation },
            set: { isFocused in
                if isFocused {
                    composerFocusedField = .translation
                } else if composerFocusedField == .translation {
                    composerFocusedField = nil
                }
            }
        )

        return VStack(alignment: .leading, spacing: 7) {
            HStack(alignment: .top, spacing: 8) {
                ZStack(alignment: .topLeading) {
                    WrappingDoneTextView(
                        text: sourceText,
                        isFocused: sourceFocus,
                        maxLines: 3,
                        isEditable: !state.isRecognizing,
                        allowsFirstResponder: scenePhase == .active
                            && isHomeVisible
                            && !isShowingSettings,
                        accessibilityLabel: AppStrings.text("短语原文")
                    )

                    if sourceText.wrappedValue.isEmpty {
                        Text("点击输入")
                            .foregroundStyle(.tertiary)
                            .allowsHitTesting(false)
                            .accessibilityHidden(true)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .layoutPriority(1)

                if state.hasPendingText && !state.isRecognizing {
                    Button {
                        state.clearDraft()
                        dismissInputFocus()
                        isTextEntryPresented = false
                    } label: {
                        Image(systemName: "xmark.circle.fill")
                            .font(.system(size: 18, weight: .semibold))
                            .foregroundStyle(.secondary)
                            .frame(width: 44, height: 44)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .contentShape(Rectangle())
                    .accessibilityLabel("清空输入")
                    .accessibilityHint("删除当前未保存的原文和翻译")
                }
            }

            if !translation.isEmpty || composerFocusedField == .translation {
                WrappingDoneTextView(
                    text: $state.translation,
                    isFocused: translationFocus,
                    maxLines: 2,
                    textStyle: .subheadline,
                    textColor: .secondaryLabel,
                    allowsFirstResponder: scenePhase == .active
                        && isHomeVisible
                        && !isShowingSettings,
                    accessibilityLabel: AppStrings.text("翻译")
                )
            }

            if !phonetic.isEmpty {
                Text(phonetic)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }

            if !grammarNotes.isEmpty {
                Text(grammarNotes)
                    .font(.caption2)
                    .foregroundStyle(.secondary)
                    .lineLimit(2)
            }

            if let message = state.aiStatusMessage {
                Label(message, systemImage: "sparkles")
                    .font(.caption2)
                    .foregroundStyle(.secondary)
            }

            HStack(spacing: 8) {
                Button {
                    showingCategorySheet = true
                } label: {
                    HStack(spacing: 5) {
                        Image(systemName: "folder")
                        Text(selectedCategoryName)
                            .lineLimit(1)
                            .truncationMode(.tail)
                        Image(systemName: "chevron.down")
                            .font(.caption2.weight(.semibold))
                    }
                    .font(.caption.weight(.medium))
                    .foregroundStyle(.secondary)
                    .frame(maxWidth: 180, alignment: .leading)
                    .frame(minHeight: 44)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .contentShape(Rectangle())
                .accessibilityLabel("分类：\(selectedCategoryName)")
                .accessibilityHint("打开分类选择与管理")

                Spacer(minLength: 8)

                if settingsState.aiTranslationEnabled && settingsState.apiKeyConfigured {
                    Button {
                        Task { await state.optimizeWithAI() }
                    } label: {
                        Group {
                            if state.isAIAnalyzing {
                                ProgressView()
                                    .controlSize(.small)
                            } else {
                                Image(systemName: "sparkles")
                                    .font(.subheadline.weight(.medium))
                            }
                        }
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .foregroundStyle(Self.composerOptionGray)
                    .disabled(state.isSaving || state.isAIAnalyzing || !state.hasPendingText)
                    .accessibilityLabel("AI 翻译增强")
                }

                if !state.isRecognizing,
                   let reviewCount = state.duplicateReviewCount,
                   !sourceText.wrappedValue.isEmpty {
                    PhraseReviewMarker(reviewCount: reviewCount)
                }
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 9)
        .frame(maxWidth: .infinity, minHeight: 76, alignment: .topLeading)
        .background(PhraseEchoColors.surfaceElevated, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay {
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .stroke(
                    isComposerFocused ? Self.brandGreen.opacity(0.85) : Color.primary.opacity(0.16),
                    lineWidth: isComposerFocused ? 1 : 0.75
                )
        }
        .shadow(color: .black.opacity(0.07), radius: 7, y: 2)
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
    }

    private var selectedCategoryName: String {
        guard let categoryID = state.categoryID,
              let category = state.categories.first(where: { $0.id == categoryID }) else {
            return AppStrings.text("请选择分类")
        }
        return category.name
    }

    private var feedbackNotice: FeedbackNotice? {
        if let error = state.errorMessage {
            return FeedbackNotice(message: error, systemImage: "exclamationmark.triangle.fill", color: PhraseEchoColors.error)
        }
        if let warning = state.warningMessage {
            return FeedbackNotice(message: warning, systemImage: "speaker.slash.fill", color: PhraseEchoColors.warning)
        }
        if let status = state.statusMessage {
            return FeedbackNotice(message: status, systemImage: "checkmark.circle.fill", color: PhraseEchoColors.toastText)
        }
        return nil
    }

    private func presentFeedback() {
        guard feedbackNotice != nil else {
            feedbackVisible = false
            return
        }
        feedbackVisible = true
        feedbackGeneration += 1
        let generation = feedbackGeneration
        Task { @MainActor in
            try? await Task.sleep(for: .seconds(3))
            guard feedbackGeneration == generation else { return }
            feedbackVisible = false
        }
    }

    private func speechPreparationBanner(message: String, hint: String) -> some View {
        HStack(alignment: .top, spacing: 10) {
            ProgressView()
                .controlSize(.small)
                .tint(Self.brandGreen)
                .padding(.top, 2)

            VStack(alignment: .leading, spacing: 2) {
                Text(message)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(.primary)
                Text(hint)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            }

            Spacer(minLength: 0)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(.thinMaterial, in: RoundedRectangle(cornerRadius: 14))
        .overlay {
            RoundedRectangle(cornerRadius: 14)
                .stroke(Color.primary.opacity(0.1), lineWidth: 0.75)
        }
        .accessibilityElement(children: .combine)
        .accessibilityLabel("\(message)。\(hint)")
    }

    private func feedbackRow(_ message: String, systemImage: String, color: Color) -> some View {
        AppToastLayout(minWidth: 200, maxWidth: 340, minHeight: 0) {
            ZStack(alignment: .leading) {
                Text(message)
                    .font(.subheadline.weight(.medium))
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 28)
                Image(systemName: systemImage)
                    .font(.subheadline.weight(.semibold))
            }
            .foregroundStyle(color)
            .padding(.horizontal, 14)
            .padding(.vertical, 9)
        }
        .background(PhraseEchoColors.feedbackBackground, in: Capsule())
        .overlay {
            Capsule()
                .stroke(PhraseEchoColors.feedbackBorder, lineWidth: 1)
        }
        .shadow(color: .black.opacity(0.12), radius: 8, y: 3)
    }

    private var actionBar: some View {
        HStack(spacing: 12) {
            if state.hasPendingText {
                Button {
                    Task { await state.speakDraft() }
                } label: {
                    floatingActionLabel(
                        systemImage: state.isDraftSpeechStarting ? "ellipsis" : "speaker.wave.2.fill",
                        tint: Self.brandGreen
                    )
                }
                .disabled(state.isDraftSpeechStarting)
                .accessibilityLabel("重听草稿")
            } else {
                Button {
                    beginTextEntry()
                } label: {
                    floatingActionLabel(systemImage: "keyboard", tint: .secondary)
                }
                .accessibilityLabel("文字输入")
            }

            microphoneButtonLabel
                .contentShape(Rectangle())
                .overlay {
                    MicrophoneTouchControl(
                        isEnabled: !state.isSaving,
                        cancelThreshold: 70,
                        onTouchDown: { touchDownAt, handledAt in
                            let needsStartingFeedbackFrame =
                                state.lastRecordingLatency == nil
                                || state.recognitionReadiness != .ready
                            dismissInputFocus()
                            microphoneCancelArmed = false
                            state.microphonePressBegan(touchDownAt: touchDownAt, handledAt: handledAt)
                            Task { @MainActor in
                                if needsStartingFeedbackFrame {
                                    // Let SwiftUI commit the cold-start overlay before
                                    // AVAudioEngine performs its potentially slow first start.
                                    try? await Task.sleep(for: .milliseconds(40))
                                }
                                await state.startSpeechRecognitionForActivePress()
                            }
                        },
                        onCancelStateChanged: { isArmed in
                            microphoneCancelArmed = isArmed
                        },
                        onRelease: { cancelled in
                            microphoneCancelArmed = false
                            state.microphonePressEnded(cancelled: cancelled)
                        }
                    )
                }
                .opacity(state.isSaving ? 0.45 : 1)
                .accessibilityAddTraits(.isButton)
                .accessibilityAction {
                    Task { await state.toggleSpeechRecognition() }
                }
                .accessibilityLabel(microphoneAccessibilityLabel)

            if state.hasPendingText {
                Button {
                    Task {
                        if await state.save() {
                            dismissInputFocus()
                            isTextEntryPresented = false
                            await libraryState.refresh()
                        }
                    }
                } label: {
                    floatingActionLabel(systemImage: "checkmark", tint: Self.brandGreen)
                }
                .disabled(state.isSaving)
                .accessibilityLabel("保存短语")
            } else {
                ZStack {
                    NavigationLink {
                        ReviewView(
                            state: reviewState,
                            initialLanguage: state.selectedLanguage,
                            statisticsState: statisticsState
                        )
                        .onAppear {
                            needsLibraryRefreshAfterReview = true
                        }
                    } label: {
                        floatingActionLabel(systemImage: "headphones", tint: .primary)
                    }
                    .opacity(homeTrailingAction == .review ? 1 : 0)
                    .allowsHitTesting(homeTrailingAction == .review)
                    .accessibilityHidden(homeTrailingAction != .review)
                    .accessibilityLabel("开始复习")
                    .disabled(reviewState.isSubmitting)

                    Button {
                        scrollToTopRequest &+= 1
                    } label: {
                        floatingActionLabel(systemImage: "arrow.up", tint: .secondary)
                    }
                    .opacity(homeTrailingAction == .scrollToTop ? 1 : 0)
                    .allowsHitTesting(homeTrailingAction == .scrollToTop)
                    .accessibilityHidden(homeTrailingAction != .scrollToTop)
                    .accessibilityLabel("回到顶部")
                }
                .animation(.easeOut(duration: 0.18), value: homeTrailingAction)
            }
        }
        .padding(.horizontal, 20)
        .frame(height: Self.homeActionBarHeight)
    }

    private var floatingActionFade: some View {
        let background = PhraseEchoColors.background
        let stops: [Gradient.Stop] = [
            .init(color: background.opacity(0), location: 0),
            .init(color: background.opacity(0.22), location: 0.34),
            .init(color: background.opacity(0.82), location: 0.7),
            .init(color: background, location: 1)
        ]

        return LinearGradient(
            stops: stops,
            startPoint: .top,
            endPoint: .bottom
        )
        .frame(maxWidth: .infinity)
        .frame(height: Self.homeActionBarHeight + 44)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }

    private func floatingActionLabel(systemImage: String, tint: Color) -> some View {
        Image(systemName: systemImage)
            .font(.system(size: 20, weight: .semibold))
            .foregroundStyle(tint)
            .frame(width: 44, height: 44)
            .background(homeControlSurfaceColor, in: Circle())
            .overlay {
                Circle()
                    .stroke(Color.primary.opacity(0.14), lineWidth: 0.75)
            }
            .shadow(color: .black.opacity(0.08), radius: 5, y: 2)
            .frame(maxWidth: .infinity)
            .contentShape(Rectangle())
    }

    private var microphoneButtonLabel: some View {
        ZStack {
            Circle().fill(microphoneColor)
            if state.speechPhase == .idle, state.recognitionReadiness == .preparing {
                ProgressView()
                    .tint(microphoneForeground)
            } else {
                Image(systemName: microphoneSymbol)
                    .font(.system(size: 24, weight: .semibold))
                    .foregroundStyle(microphoneForeground)
            }
        }
        .frame(width: 60, height: 60)
        .anchorPreference(key: MicrophoneCenterPreferenceKey.self, value: .center) { $0 }
        .frame(maxWidth: .infinity)
    }

    private var microphoneSymbol: String {
        if microphoneCancelArmed && state.isRecognizing {
            return "xmark"
        }
        return switch state.speechPhase {
        case .idle: "mic.fill"
        case .starting, .recording: "stop.fill"
        }
    }

    private var microphoneColor: Color {
        switch state.speechPhase {
        case .idle: Self.brandGreen
        case .starting, .recording: PhraseEchoColors.error
        }
    }

    private var microphoneForeground: Color {
        switch state.speechPhase {
        case .idle: PhraseEchoColors.onPrimary
        case .starting, .recording: PhraseEchoColors.onError
        }
    }

    private var microphoneAccessibilityLabel: String {
        switch state.speechPhase {
        case .idle: AppStrings.text("开始语音输入")
        case .starting: AppStrings.text("正在启动录音，松开取消")
        case .recording: AppStrings.text("停止录音并完成转写")
        }
    }
}
