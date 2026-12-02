import SwiftUI
import UniformTypeIdentifiers

public struct TransferDocument: FileDocument {
    public static var readableContentTypes: [UTType] { [.commaSeparatedText, .plainText, .json] }
    public var data: Data

    public init(data: Data = Data()) { self.data = data }
    public init(configuration: ReadConfiguration) throws { data = configuration.file.regularFileContents ?? Data() }
    public func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper { FileWrapper(regularFileWithContents: data) }
}

enum SettingsTransferSection: Equatable {
    case none
    case backup
    case restore

    func toggled(_ section: SettingsTransferSection) -> SettingsTransferSection {
        self == section ? .none : section
    }
}

enum SettingsTransferOperation: Equatable {
    case preparingBackup
    case exportingCSV
    case readingBackup
    case importingCSV
    case restoringBackup

    var message: String {
        switch self {
        case .preparingBackup: AppStrings.text("正在准备完整备份…")
        case .exportingCSV: AppStrings.text("正在导出当前语言…")
        case .readingBackup: AppStrings.text("正在读取完整备份…")
        case .importingCSV: AppStrings.text("正在导入当前语言…")
        case .restoringBackup: AppStrings.text("正在恢复全部数据…")
        }
    }
}

public struct SettingsView: View {
    private enum TransferKind {
        case csv
        case json
    }

    @Environment(\.dismiss) private var dismiss
    @Bindable private var state: SettingsState
    @State private var showingImporter = false
    @State private var showingExporter = false
    @State private var importKind: TransferKind = .csv
    @State private var exportKind: TransferKind = .csv
    @State private var exportDocument = TransferDocument()
    @State private var showingRestoreConfirmation = false
    @State private var statusToastVisible = false
    @State private var statusToastGeneration = 0
    @State private var isCloudBackupExpanded = false
    @State private var isRefreshingCloudBackupList = true
    @State private var expandedTransferSection = SettingsTransferSection.none
    @State private var activeTransferOperation: SettingsTransferOperation?
    @FocusState private var isAPIKeyFocused: Bool

    public init(state: SettingsState) { _state = Bindable(wrappedValue: state) }

    public var body: some View {
        Form {
            languageSection
            aiSection
            cloudBackupSection
            filesSection
            helpSection
            feedbackSection
        }
        .navigationTitle("设置")
        .toolbar { ToolbarItem(placement: .confirmationAction) { Button("完成") { dismiss() } } }
        .overlay(alignment: .bottom) {
            if statusToastVisible, let status = state.statusMessage {
                AppToast(message: status)
                    .padding(.bottom, 8)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        .animation(.easeInOut(duration: 0.2), value: statusToastVisible)
        .task {
            isRefreshingCloudBackupList = true
            await state.load()
            await state.cloudBackup.refreshAvailableBackups()
            isRefreshingCloudBackupList = false
        }
        .onChange(of: state.statusMessage) { _, status in
            presentStatusToast(status)
        }
        .fileImporter(isPresented: $showingImporter, allowedContentTypes: importContentTypes, allowsMultipleSelection: false) { result in
            handleImport(result, isJSON: importKind == .json)
        }
        .fileExporter(isPresented: $showingExporter, document: exportDocument, contentType: exportContentType, defaultFilename: exportFilename) { result in
            switch result {
            case .success:
                state.statusMessage = exportKind == .json
                    ? AppStrings.text("JSON 备份已导出")
                    : AppStrings.text("CSV 已导出")
            case .failure(let error) where !isUserCancellation(error):
                let fileType = exportKind == .json ? "JSON" : "CSV"
                state.errorMessage = String(localized: "\(fileType) 导出失败：\(error.localizedDescription)")
            case .failure:
                break
            }
        }
        .alert("确认完整恢复？", isPresented: $showingRestoreConfirmation) {
            Button("恢复并替换全部数据", role: .destructive) {
                guard activeTransferOperation == nil else { return }
                activeTransferOperation = .restoringBackup
                Task {
                    defer { activeTransferOperation = nil }
                    _ = await state.restorePendingBackup()
                }
            }
            Button("取消", role: .cancel) { state.cancelBackupImport() }
        } message: {
            if let preview = state.backupPreview {
                let backupDate = Date(timeIntervalSince1970: TimeInterval(preview.createdAt) / 1_000)
                (
                    Text("备份时间：")
                    + Text(backupDate, format: .dateTime.year().month().day().hour().minute())
                    + Text("\n")
                    + Text("包含 \(preview.entryCount) 条目、\(preview.categoryCount) 个分类和 \(preview.reviewLogCount) 条复习记录。")
                    + Text("\n")
                    + Text("恢复后将替换本地全部学习数据。")
                )
                .multilineTextAlignment(.leading)
            }
        }
    }

    private var cloudBackupSection: some View {
        Section {
            DisclosureGroup(isExpanded: $isCloudBackupExpanded) {
                VStack(alignment: .leading, spacing: 0) {
                    if isRefreshingCloudBackupList || state.cloudBackup.isLoadingBackups {
                        HStack(spacing: 8) {
                            ProgressView()
                                .tint(.secondary)
                            Text("正在读取备份…")
                                .font(.footnote)
                                .foregroundStyle(.secondary)
                        }
                        .padding(.vertical, 10)
                    } else if !state.cloudBackup.availableBackups.isEmpty {
                        ForEach(state.cloudBackup.availableBackups) { file in
                            Button {
                                prepareCloudRestore(file)
                            } label: {
                                HStack {
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(file.date, format: .dateTime.year().month().day().hour().minute())
                                            .font(.subheadline)
                                            .foregroundStyle(.primary)
                                        Text(ByteCountFormatter.string(fromByteCount: file.byteCount, countStyle: .file))
                                            .font(.caption)
                                            .foregroundStyle(.secondary)
                                    }
                                    Spacer()
                                    Image(systemName: "arrow.uturn.backward.circle")
                                        .font(.body.weight(.medium))
                                        .foregroundStyle(.secondary)
                                }
                                .frame(maxWidth: .infinity, alignment: .leading)
                            }
                            .buttonStyle(.plain)
                            .disabled(activeTransferOperation != nil || state.isProcessing)
                            .padding(.vertical, 9)
                        }
                    }

                    Divider()
                        .padding(.top, 8)

                    Text("有数据变化且距离上次成功备份超过 24 小时，自动保存完整 JSON，最多保留 7 份。")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .padding(.top, 8)

                    Button {
                        Task {
                            await state.cloudBackup.backup(immediately: true)
                            await state.cloudBackup.refreshAvailableBackups()
                        }
                    } label: {
                        HStack {
                            Label("立即备份", systemImage: "archivebox")
                                .foregroundStyle(.primary)
                            if state.cloudBackup.isBackingUp {
                                Spacer()
                                ProgressView()
                                    .tint(.secondary)
                            }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    .buttonStyle(.plain)
                    .disabled(state.cloudBackup.isBackingUp || state.isProcessing)
                    .padding(.top, 8)
                    .padding(.bottom, 4)

                    if let message = state.cloudBackup.message {
                        Text(message)
                            .font(.footnote)
                            .foregroundStyle(.secondary)
                            .padding(.top, 8)
                            .padding(.bottom, 4)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            } label: {
                Label("iCloud 备份", systemImage: "icloud")
            }
            .tint(.secondary)
            .listRowSeparator(.hidden)
        }
    }

    private func prepareCloudRestore(_ file: ICloudBackupFile) {
        guard activeTransferOperation == nil else { return }
        activeTransferOperation = .readingBackup
        Task {
            defer { activeTransferOperation = nil }
            do {
                let data = try await state.cloudBackup.readBackup(file)
                await state.prepareBackupImport(data: data)
                if state.backupPreview != nil { showingRestoreConfirmation = true }
            } catch {
                state.errorMessage = String(localized: "iCloud 备份读取失败：\(error.localizedDescription)")
            }
        }
    }

    private var languageSection: some View {
        Section {
            Picker("学习语言", selection: $state.learningLanguage) {
                Text("未选择").tag(SupportedLanguage?.none)
                ForEach(SupportedLanguage.allCases, id: \.self) { language in
                    Text(language.displayName).tag(Optional(language))
                }
            }
            HStack {
                Text("朗读声音")
                Spacer()
                ZStack {
                    Button {
                        Task { await state.previewSpeechVoice() }
                    } label: {
                        Image(systemName: "speaker.wave.2")
                            .foregroundStyle(PhraseEchoColors.voicePreviewIcon)
                            .frame(width: 58, height: 44)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .disabled(!state.canPreviewSpeechVoice)
                    .accessibilityLabel("试听当前声音")
                    .opacity(state.isPreparingSpeechVoicePreview ? 0 : 1)
                    ProgressView()
                        .controlSize(.small)
                        .tint(PhraseEchoColors.voicePreviewProgress)
                        .opacity(state.isPreparingSpeechVoicePreview ? 1 : 0)
                }
                .frame(width: 58, height: 26)
                .background(PhraseEchoColors.surfaceElevated, in: Capsule())
                .overlay(Capsule().stroke(PhraseEchoColors.controlBorder, lineWidth: 0.5))
                .frame(minHeight: 44)
                .padding(.trailing, 14)
                Menu {
                    Button {
                        state.speechVoicePreference = .male
                    } label: {
                        if state.speechVoicePreference == .male {
                            Label("男声", systemImage: "checkmark")
                        } else {
                            Text("男声")
                        }
                    }
                    Button {
                        state.speechVoicePreference = .female
                    } label: {
                        if state.speechVoicePreference == .female {
                            Label("女声", systemImage: "checkmark")
                        } else {
                            Text("女声")
                        }
                    }
                } label: {
                    HStack(spacing: 4) {
                        Text(state.speechVoicePreference == .male ? "男声" : "女声")
                        Image(systemName: "chevron.up.chevron.down")
                            .font(.caption2)
                    }
                    .foregroundStyle(.secondary)
                }
                .tint(.secondary)
            }
            Picker("翻译成", selection: $state.translationTarget) {
                Text(state.translationTargetSummary)
                    .tag(TranslationTarget.followSystem)
                ForEach(SupportedLanguage.allCases, id: \.self) { language in
                    Text(language.displayName).tag(TranslationTarget.manual(language))
                }
            }
        } header: {
            Text("语言")
        } footer: {
            if state.learningLanguage == .chinese {
                Text("中文继续使用系统语音，男声和女声设置不适用。")
            } else if state.learningLanguage == nil {
                Text("选择学习语言后可以试听 Supertonic 声音。")
            }
        }
    }

    private var aiSection: some View {
        Section {
            DisclosureGroup {
                SecureField("OpenRouter API Key", text: $state.apiKey)
                .focused($isAPIKeyFocused)
                .onSubmit {
                    isAPIKeyFocused = false
                }
                .onChange(of: isAPIKeyFocused) { wasFocused, isFocused in
                    if wasFocused && !isFocused {
                        state.saveAPIKey()
                    }
                }

                Toggle(
                    isOn: Binding(
                        get: { state.apiKeyConfigured && state.aiTranslationEnabled },
                        set: { state.aiTranslationEnabled = $0 }
                    )
                ) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("AI 翻译")
                        if state.apiKeyConfigured {
                            Text("在录入页启用 AI 翻译。")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        } else {
                            Text("配置 API Key 后可用。")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                    }
                }
                    .disabled(!state.apiKeyConfigured)

                Text("When AI analysis is used, the current phrase and language settings are sent to OpenRouter. Do not submit passwords, private conversations, or other sensitive content.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            } label: {
                HStack {
                    Text("AI 增强")
                    Spacer()
                    if state.apiKeyConfigured {
                        Text("已配置")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                }
            }
        }
    }

    private var helpSection: some View {
        Section {
            NavigationLink {
                HelpAndPrivacyView()
            } label: {
                Label("Help & Privacy", systemImage: "questionmark.circle")
            }
        } header: {
            Text("Support")
        }
    }

    private var filesSection: some View {
        Section("本地备份") {
            DisclosureGroup(
                isExpanded: transferExpansionBinding(for: .backup),
                content: {
                    transferAction(
                        title: "完整备份（JSON）",
                        subtitle: "全部语言、分类与复习记录",
                        systemImage: "doc.badge.plus",
                        progressText: progressText(for: .preparingBackup)
                    ) {
                        guard activeTransferOperation == nil else { return }
                        activeTransferOperation = .preparingBackup
                        Task {
                            defer { activeTransferOperation = nil }
                            let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "unknown"
                            guard let data = await state.exportBackup(appVersion: version) else { return }
                            exportKind = .json
                            exportDocument = TransferDocument(data: data)
                            showingExporter = true
                        }
                    }
                    transferAction(
                        title: "导出当前语言（CSV）",
                        subtitle: "便于查看和编辑的数据表",
                        systemImage: "tablecells",
                        progressText: progressText(for: .exportingCSV)
                    ) {
                        guard activeTransferOperation == nil else { return }
                        activeTransferOperation = .exportingCSV
                        Task {
                            defer { activeTransferOperation = nil }
                            guard let data = await state.exportCSV() else { return }
                            exportKind = .csv
                            exportDocument = TransferDocument(data: data)
                            showingExporter = true
                        }
                    }
                },
                label: {
                    transferGroupLabel(title: "备份", systemImage: "archivebox")
                }
            )
            .tint(.secondary)
            DisclosureGroup(
                isExpanded: transferExpansionBinding(for: .restore),
                content: {
                    transferAction(
                        title: "完整恢复（JSON）",
                        subtitle: "确认后将替换全部学习数据",
                        systemImage: "arrow.uturn.backward.circle",
                        isWarning: true,
                        progressText: progressText(for: .readingBackup, .restoringBackup)
                    ) {
                        importKind = .json
                        showingImporter = true
                    }
                    transferAction(
                        title: "导入当前语言（CSV）",
                        subtitle: "新增或更新当前学习语言的数据",
                        systemImage: "square.and.arrow.down",
                        progressText: progressText(for: .importingCSV)
                    ) {
                        importKind = .csv
                        showingImporter = true
                    }
                },
                label: {
                    transferGroupLabel(title: "恢复", systemImage: "arrow.counterclockwise")
                }
            )
            .tint(.secondary)
        }
    }

    private func transferExpansionBinding(for section: SettingsTransferSection) -> Binding<Bool> {
        Binding(
            get: { expandedTransferSection == section },
            set: { isExpanded in
                guard activeTransferOperation == nil else { return }
                if isExpanded {
                    expandedTransferSection = expandedTransferSection.toggled(section)
                } else if expandedTransferSection == section {
                    expandedTransferSection = .none
                }
            }
        )
    }

    private func transferGroupLabel(title: String, systemImage: String) -> some View {
        Label {
            Text(LocalizedStringKey(title))
                .foregroundStyle(.primary)
        } icon: {
            Image(systemName: systemImage)
                .foregroundStyle(.secondary)
        }
    }

    private func progressText(for operations: SettingsTransferOperation...) -> String? {
        guard let activeTransferOperation, operations.contains(activeTransferOperation) else { return nil }
        return activeTransferOperation.message
    }

    private func transferAction(
        title: String,
        subtitle: String,
        systemImage: String,
        isWarning: Bool = false,
        progressText: String? = nil,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: systemImage)
                    .frame(width: 20)
                    .foregroundStyle(.secondary)
                VStack(alignment: .leading, spacing: 2) {
                    Text(LocalizedStringKey(title))
                        .foregroundStyle(.primary)
                    Text(LocalizedStringKey(progressText ?? subtitle))
                        .font(.caption)
                        .foregroundStyle(progressText == nil && isWarning ? PhraseEchoColors.warning : Color.secondary)
                }
                Spacer(minLength: 12)
                if progressText != nil {
                    ProgressView()
                        .controlSize(.small)
                        .tint(.secondary)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .allowsHitTesting(activeTransferOperation == nil)
    }

    private var importContentTypes: [UTType] {
        importKind == .json ? [.json] : [.commaSeparatedText, .plainText]
    }

    private var exportContentType: UTType {
        exportKind == .json ? .json : .commaSeparatedText
    }

    private var exportFilename: String {
        exportKind == .json ? state.backupFilename : state.csvFilename
    }

    @ViewBuilder private var feedbackSection: some View {
        if let error = state.errorMessage { Section { Label(error, systemImage: "exclamationmark.triangle.fill").foregroundStyle(PhraseEchoColors.error) } }
        if let warning = state.warningMessage { Section { Label(warning, systemImage: "exclamationmark.circle").foregroundStyle(PhraseEchoColors.warning) } }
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

    private func handleImport(_ result: Result<[URL], Error>, isJSON: Bool) {
        guard case .success(let urls) = result, let url = urls.first else {
            if case .failure(let error) = result, !isUserCancellation(error) {
                state.errorMessage = String(localized: "文件打开失败：\(error.localizedDescription)")
            }
            return
        }
        guard activeTransferOperation == nil else { return }
        activeTransferOperation = isJSON ? .readingBackup : .importingCSV
        Task {
            defer { activeTransferOperation = nil }
            do {
                let data = try await Task.detached(priority: .userInitiated) {
                    let scoped = url.startAccessingSecurityScopedResource()
                    defer { if scoped { url.stopAccessingSecurityScopedResource() } }
                    return try Data(contentsOf: url)
                }.value
                if isJSON {
                    await state.prepareBackupImport(data: data)
                    if state.backupPreview != nil { showingRestoreConfirmation = true }
                } else {
                    await state.importCSV(data: data)
                }
            } catch {
                state.errorMessage = String(localized: "文件读取失败：\(error.localizedDescription)")
            }
        }
    }

    private func isUserCancellation(_ error: Error) -> Bool {
        (error as? CocoaError)?.code == .userCancelled
    }
}

private struct HelpAndPrivacyView: View {
    private let privacyURL = URL(string: "https://thirsting0006.github.io/phraseecho-site/privacy.html")!
    private let supportURL = URL(string: "https://thirsting0006.github.io/phraseecho-site/support.html#contact")!

    var body: some View {
        List {
            Section("Quick start") {
                Text("Choose a learning language, add a phrase by typing or pressing and holding the microphone button, then play it back and review it later.")
                Text("Speech recognition requires microphone and speech-recognition permission. The core library, playback, and review flow do not require an account or an OpenRouter API key.")
            }

            Section("How to rate") {
                Text("Good: understood the whole sentence quickly, within 1–2 listens.")
                Text("Fuzzy: needed several listens or a moment to think, or only got the gist.")
                Text("Forgot: still not understood after several listens, or needed the text.")
                Text("When unsure, choose Fuzzy. It only brings the sentence back sooner for more practice.")
            }

            Section("AI privacy") {
                Text("AI analysis is optional. When you tap the AI action, the current phrase and related language settings are sent to OpenRouter and its model provider. Do not submit sensitive content.")
                Text("Your OpenRouter API key is stored in the device's secure storage. PhraseEcho does not send the key to a PhraseEcho server.")
            }

            Section("Backups and speech resources") {
                Text("JSON is the complete backup format. CSV is intended for PhraseEcho-formatted data for the current learning language.")
                Text("On iOS, optional iCloud backups are stored in your iCloud Drive. Some speech resources may need to be downloaded the first time they are used.")
                Text("Restoring a complete JSON backup replaces the local learning data after confirmation.")
            }

            Section("More information") {
                Link(destination: privacyURL) {
                    Label("Privacy Policy", systemImage: "hand.raised")
                }
                Link(destination: supportURL) {
                    Label("Technical Support", systemImage: "envelope")
                }
            }
        }
        .navigationTitle("Help & Privacy")
    }
}
