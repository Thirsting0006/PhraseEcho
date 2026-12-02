import Foundation

public enum SpeechRecognitionServiceError: LocalizedError, Sendable {
    case speechPermissionDenied
    case speechPermissionRestricted
    case speechPermissionUnavailable
    case microphonePermissionDenied
    case recognizerNotSupported(String)
    case recognizerUnavailable(String)
    case recognizerLanguageMismatch(requested: String, actual: String)
    case speechServiceConnectionFailed
    case speechResourcesBusy
    case speechModelDownloading(String)
    case speechModelNetworkUnavailable(String)
    case speechModelInstallationFailed(String)
    case speechModelReservationUnavailable(String)
    case audioStartFailed(String)
    case recognitionFailed(String)
    case recognitionNetworkUnavailable
    case emptyTranscript

    public var errorDescription: String? {
        switch self {
        case .speechPermissionDenied:
            AppStrings.text("语音识别权限被拒绝，请在系统设置中允许后重试")
        case .speechPermissionRestricted:
            AppStrings.text("此设备限制了语音识别权限")
        case .speechPermissionUnavailable:
            AppStrings.text("无法取得语音识别权限，请稍后重试")
        case .microphonePermissionDenied:
            AppStrings.text("麦克风权限被拒绝，请在系统设置中允许后重试")
        case .recognizerNotSupported(let language):
            String(localized: "此设备不支持 \(language) 语音识别")
        case .recognizerUnavailable(let language):
            String(localized: "\(language) 语音识别当前不可用，请稍后重试或手动输入")
        case .recognizerLanguageMismatch:
            AppStrings.text("系统无法使用所选语言进行语音识别，请改用手动输入")
        case .speechServiceConnectionFailed:
            AppStrings.text("设备端语音识别服务暂时不可用，请稍后重试或手动输入")
        case .speechResourcesBusy:
            AppStrings.text("语音识别资源暂时繁忙，请松开后重新按住录音")
        case .speechModelDownloading(let language):
            String(localized: "正在准备 \(language) 的语音识别模型，请等待完成后再按住录音")
        case .speechModelNetworkUnavailable(let language):
            String(localized: "无法连接 \(language) 语音模型下载服务，请检查网络或稍后重试")
        case .speechModelInstallationFailed(let language):
            String(localized: "无法完成 \(language) 的设备端语音模型安装，请稍后重试或改用手动输入")
        case .speechModelReservationUnavailable(let language):
            String(localized: "语音模型资源已达上限，暂时无法准备 \(language)，请稍后重试或改用手动输入")
        case .audioStartFailed(let detail):
            String(localized: "无法启动麦克风：\(detail)")
        case .recognitionFailed:
            AppStrings.text("语音识别失败，请重试")
        case .recognitionNetworkUnavailable:
            AppStrings.text("无法连接语音识别服务，请检查网络或稍后重试")
        case .emptyTranscript:
            AppStrings.text("没有识别到语音，请重试或手动输入")
        }
    }
}

public enum SpeechTranscriptEvent: Equatable, Sendable {
    case live(String)
    case sessionFinal(String)
}

public enum SpeechPreparationOutcome: Equatable, Sendable {
    case readyForCurrentPress
    case requiresNewPress
}

struct SpeechTranscriptAccumulator {
    private var finalizedTranscript = ""
    private var volatileTranscript = ""

    mutating func consume(text: String, segmentIsFinal: Bool) -> SpeechTranscriptEvent {
        if segmentIsFinal {
            finalizedTranscript += text
            volatileTranscript = ""
        } else {
            volatileTranscript = text
        }
        return .live(finalizedTranscript + volatileTranscript)
    }

    func finishSession() -> SpeechTranscriptEvent {
        .sessionFinal(finalizedTranscript + volatileTranscript)
    }
}

/// Keeps the next analyzer from starting until every previously registered
/// analyzer shutdown has actually returned.
@MainActor
final class SpeechAnalyzerCleanupBarrier {
    private var cleanupTask: Task<Void, Never>?
    private var generation = 0

    func track(_ task: Task<Void, Never>) {
        generation += 1
        cleanupTask = task
    }

    func waitForCleanup() async {
        while let task = cleanupTask {
            let observedGeneration = generation
            await task.value
            if generation == observedGeneration {
                cleanupTask = nil
            }
        }
    }
}

final class FirstAudioFrameLatch: @unchecked Sendable {
    private let lock = NSLock()
    private var reported = false

    func claim() -> Bool {
        lock.lock()
        defer { lock.unlock() }
        guard !reported else { return false }
        reported = true
        return true
    }
}

extension SpeechRecognitionService {
    public enum RequestMode: Equatable {
        case onDevice
        case network
    }

    enum ModernAssetAction: Equatable {
        case useModernRecognizer
        case requestInstallation
        case useLegacyRecognizer
        case reportUnavailable
    }
}
