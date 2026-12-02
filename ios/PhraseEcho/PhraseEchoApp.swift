import SwiftUI
import OSLog

/// Local development timings only; never records entry text or sends telemetry.
enum StartupDiagnostics {
    nonisolated private static let logger = Logger(
        subsystem: "com.thirsting0006.phraseecho", category: "StartupTiming"
    )

    nonisolated static func mark(_ event: String, since startedAt: TimeInterval? = nil) {
        #if DEBUG
        let elapsed = startedAt.map { (ProcessInfo.processInfo.systemUptime - $0) * 1_000 } ?? 0
        logger.info("\(event, privacy: .public) duration_ms=\(elapsed, privacy: .public)")
        #endif
    }
}

@main
struct PhraseEchoApp: App {
    private let tts: TextToSpeechService
    private let speech: SpeechRecognitionService
    private let preferences: AppPreferences
    private let keychain: KeychainService

    init() {
        StartupDiagnostics.mark("app.init")
        let preferences = AppPreferences()
        self.preferences = preferences
        tts = TextToSpeechService(preferences: preferences)
        speech = SpeechRecognitionService()
        keychain = KeychainService()
    }

    var body: some Scene {
        WindowGroup {
            RootView(tts: tts, speech: speech, preferences: preferences, keychain: keychain)
        }
    }
}

@MainActor
private struct RootView: View {
    let tts: TextToSpeechService
    let speech: SpeechRecognitionService
    let preferences: AppPreferences
    let keychain: KeychainService

    @Environment(\.scenePhase) private var scenePhase
    @State private var cloudBackup: ICloudBackupService?
    @State private var store: PhraseStore?
    @State private var startupError: String?
    @State private var isStarting = false

    var body: some View {
        Group {
            if let store, let cloudBackup {
                ContentView(store: store, tts: tts, speech: speech, preferences: preferences, keychain: keychain, cloudBackup: cloudBackup)
            } else if let startupError {
                ContentUnavailableView(
                    "无法启动",
                    systemImage: "externaldrive.badge.exclamationmark",
                    description: Text(startupError)
                )
            } else {
                ProgressView("正在打开本地数据…")
            }
        }
        .task {
            await startStoreIfNeeded()
        }
        .task(id: scenePhase == .active && cloudBackup != nil) {
            if scenePhase == .active { await cloudBackup?.delayedCheck() }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .background { cloudBackup?.enteredBackground() }
        }
    }

    private func startStoreIfNeeded() async {
        guard store == nil, startupError == nil, !isStarting else { return }
        isStarting = true
        defer { isStarting = false }

        let startupLanguage = preferences.learningLanguage
        let startedAt = ProcessInfo.processInfo.systemUptime
        StartupDiagnostics.mark("store.open.begin")
        do {
            let store = try await PhraseStore.makeForBackground()
            StartupDiagnostics.mark("store.open.ready", since: startedAt)
            speech.loadProtectedLanguageCodes = { try await store.languageCodesWithEntries() }
            cloudBackup = ICloudBackupService(store: store)
            self.store = store
            await prewarmCachedTTS(language: startupLanguage)
        } catch {
            startupError = String(localized: "无法打开本地数据：\(error.localizedDescription)")
        }
    }

    private func prewarmCachedTTS(language: SupportedLanguage?) async {
        guard let language, TextToSpeechRoute.primary(for: language) == .supertonic3 else { return }
        _ = await Task(priority: .utility) {
            await tts.prewarmSupertonicIfCached(language: language)
        }.value
    }
}
