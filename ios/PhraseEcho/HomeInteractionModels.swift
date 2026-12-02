import SwiftUI
import UIKit

enum MicrophoneTouchAction: Equatable {
    case begin
    case finish
    case cancel
    case cancelStateChanged(Bool)
}

enum RecordingOverlayPresentation: Equatable {
    case hidden
    case starting
    case recording
    case cancelling

    var prompt: String {
        switch self {
        case .starting: AppStrings.text("启动中")
        case .recording: AppStrings.text("松开发送，上滑取消")
        case .cancelling: AppStrings.text("松开取消")
        case .hidden: ""
        }
    }

    static func resolve(
        isActive: Bool,
        phase: AddState.SpeechPhase,
        cancelArmed: Bool,
        hasCapturedAudioThisLaunch: Bool = false
    ) -> RecordingOverlayPresentation {
        guard isActive else { return .hidden }
        if cancelArmed { return .cancelling }
        return switch phase {
        case .starting: hasCapturedAudioThisLaunch ? .hidden : .starting
        case .recording: .recording
        // A first press can be acknowledged while the prepared recognizer is
        // still being joined. It is not recording yet, but the user still
        // needs immediate feedback outside the covered microphone button.
        case .idle: .starting
        }
    }
}

struct MicrophoneTouchInteraction: Equatable {
    let cancelThreshold: CGFloat

    private(set) var isActive = false
    private(set) var isCancelArmed = false
    private(set) var touchToHandlerMilliseconds = 0.0

    mutating func touchDown(eventTimestamp: TimeInterval, handledAt: TimeInterval) -> MicrophoneTouchAction {
        isActive = true
        isCancelArmed = false
        touchToHandlerMilliseconds = max(0, handledAt - eventTimestamp) * 1_000
        return .begin
    }

    mutating func move(verticalTranslation: CGFloat) -> MicrophoneTouchAction? {
        guard isActive else { return nil }
        let nextCancelArmed = verticalTranslation <= -cancelThreshold
        guard nextCancelArmed != isCancelArmed else { return nil }
        isCancelArmed = nextCancelArmed
        return .cancelStateChanged(nextCancelArmed)
    }

    mutating func release() -> MicrophoneTouchAction {
        let action: MicrophoneTouchAction = isActive && isCancelArmed ? .cancel : .finish
        reset()
        return action
    }

    mutating func reset() {
        isActive = false
        isCancelArmed = false
    }
}

extension ContentView {
    enum SpeechScenePhaseAction: Equatable {
        case noOp
        case suspendPrewarming
        case restorePrewarming
    }

    enum HomeBrowseTrailingAction: Equatable {
        case review
        case scrollToTop
    }

    struct HomeScrollPosition: Equatable {
        let distanceFromTop: CGFloat
        let viewportHeight: CGFloat
    }

    static func keyboardAnimationDuration(_ notification: Notification) -> Double {
        notification.userInfo?[UIResponder.keyboardAnimationDurationUserInfoKey] as? Double ?? 0.25
    }

    static func homeActionBarBottomReservation(isKeyboardVisible: Bool) -> CGFloat {
        // The keyboard safe area replaces the action-bar reservation while
        // typing; keeping both would add an unnecessary gap above the keyboard.
        isKeyboardVisible ? 0 : homeActionBarHeight
    }

    static func shouldPresentHomeComposer(
        hasPendingText: Bool,
        isRecognizing: Bool,
        isTextEntryPresented: Bool
    ) -> Bool {
        hasPendingText || isRecognizing || isTextEntryPresented
    }

    static func hasScrolledBeyondFirstViewport(
        contentOffsetY: CGFloat,
        contentInsetTop: CGFloat,
        viewportHeight: CGFloat
    ) -> Bool {
        guard viewportHeight > 0 else { return false }
        return contentOffsetY + contentInsetTop > viewportHeight
    }

    static func homeBrowseTrailingAction(
        hasScrolledBeyondFirstViewport: Bool
    ) -> HomeBrowseTrailingAction {
        hasScrolledBeyondFirstViewport ? .scrollToTop : .review
    }

    static func homeBrowseTrailingActionDuringScroll(
        currentAction: HomeBrowseTrailingAction,
        startingOffset: CGFloat,
        currentOffset: CGFloat,
        viewportHeight: CGFloat
    ) -> HomeBrowseTrailingAction {
        let isBeyondFirstViewport = hasScrolledBeyondFirstViewport(
            contentOffsetY: currentOffset,
            contentInsetTop: 0,
            viewportHeight: viewportHeight
        )
        guard isBeyondFirstViewport else {
            return .review
        }
        guard currentOffset != startingOffset else {
            return currentAction
        }
        return .scrollToTop
    }

    static func homeBrowseTrailingActionAfterScrollEnds(
        currentAction: HomeBrowseTrailingAction,
        startingOffset: CGFloat,
        endingOffset: CGFloat,
        viewportHeight: CGFloat
    ) -> HomeBrowseTrailingAction {
        let isBeyondFirstViewport = hasScrolledBeyondFirstViewport(
            contentOffsetY: endingOffset,
            contentInsetTop: 0,
            viewportHeight: viewportHeight
        )
        guard homeBrowseTrailingAction(
            hasScrolledBeyondFirstViewport: isBeyondFirstViewport
        ) == .scrollToTop else {
            return .review
        }
        if startingOffset - endingOffset >= 64 {
            return .review
        }
        if endingOffset - startingOffset >= 64 {
            return .scrollToTop
        }
        return currentAction
    }

    static func canBeginHomeSelection(
        isMicrophonePressed: Bool,
        isRecognizing: Bool
    ) -> Bool {
        !isMicrophonePressed && !isRecognizing
    }

    static func speechScenePhaseAction(
        for scenePhase: ScenePhase,
        homeVisible: Bool
    ) -> SpeechScenePhaseAction {
        switch scenePhase {
        case .active:
            homeVisible ? .restorePrewarming : .noOp
        case .inactive, .background:
            .suspendPrewarming
        @unknown default:
            .suspendPrewarming
        }
    }
}
