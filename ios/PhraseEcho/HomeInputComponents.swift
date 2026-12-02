import SwiftUI
import UIKit

final class MicrophoneTouchControlView: UIControl {
    var cancelThreshold: CGFloat = 70
    var onTouchDown: ((TimeInterval, TimeInterval) -> Void)?
    var onCancelStateChanged: ((Bool) -> Void)?
    var onRelease: ((Bool) -> Void)?

    private var initialPoint: CGPoint?
    private var interaction = MicrophoneTouchInteraction(cancelThreshold: 70)

    override init(frame: CGRect) {
        super.init(frame: frame)
        isExclusiveTouch = true
        isAccessibilityElement = false
        backgroundColor = .clear
    }

    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
        guard let touch = touches.first else { return }
        initialPoint = touch.location(in: self)
        let eventTimestamp = event?.timestamp ?? ProcessInfo.processInfo.systemUptime
        let handledAt = ProcessInfo.processInfo.systemUptime
        interaction = MicrophoneTouchInteraction(cancelThreshold: cancelThreshold)
        _ = interaction.touchDown(eventTimestamp: eventTimestamp, handledAt: handledAt)
        onTouchDown?(eventTimestamp, handledAt)
    }

    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {
        guard let touch = touches.first, let initialPoint else { return }
        guard case .cancelStateChanged(let isArmed) = interaction.move(
            verticalTranslation: touch.location(in: self).y - initialPoint.y
        ) else { return }
        onCancelStateChanged?(isArmed)
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {
        guard initialPoint != nil else { return }
        finish(cancelled: interaction.release() == .cancel)
    }

    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) {
        finish(cancelled: true)
    }

    private func finish(cancelled: Bool) {
        guard initialPoint != nil else { return }
        initialPoint = nil
        interaction.reset()
        onRelease?(cancelled)
    }
}

struct MicrophoneTouchControl: UIViewRepresentable {
    let isEnabled: Bool
    let cancelThreshold: CGFloat
    let onTouchDown: (TimeInterval, TimeInterval) -> Void
    let onCancelStateChanged: (Bool) -> Void
    let onRelease: (Bool) -> Void

    func makeUIView(context: Context) -> MicrophoneTouchControlView {
        MicrophoneTouchControlView()
    }

    func updateUIView(_ view: MicrophoneTouchControlView, context: Context) {
        view.isUserInteractionEnabled = isEnabled
        view.cancelThreshold = cancelThreshold
        view.onTouchDown = onTouchDown
        view.onCancelStateChanged = onCancelStateChanged
        view.onRelease = onRelease
    }
}

struct MicrophoneCenterPreferenceKey: PreferenceKey {
    static var defaultValue: Anchor<CGPoint>?

    static func reduce(value: inout Anchor<CGPoint>?, nextValue: () -> Anchor<CGPoint>?) {
        value = nextValue() ?? value
    }
}

struct DecorativeRecordingOverlay: View {
    let presentation: RecordingOverlayPresentation
    let microphoneCenter: CGPoint
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var tint: Color {
        switch presentation {
        case .starting: PhraseEchoColors.warning
        case .recording: PhraseEchoColors.primary
        case .cancelling: PhraseEchoColors.error
        case .hidden: .clear
        }
    }

    private var symbol: String {
        switch presentation {
        case .starting: "mic.badge.plus"
        case .recording: "waveform"
        case .cancelling: "xmark"
        case .hidden: "mic"
        }
    }

    var body: some View {
        GeometryReader { proxy in
            let promptMaxWidth = min(260, max(0, proxy.size.width - 32))
            ZStack {
                if presentation != .starting {
                    TimelineView(.animation(minimumInterval: 1.0 / 30.0, paused: reduceMotion)) { timeline in
                        Canvas { context, size in
                            let duration = 1.5
                            let baseProgress = reduceMotion
                                ? 0.35
                                : timeline.date.timeIntervalSinceReferenceDate
                                    .truncatingRemainder(dividingBy: duration) / duration
                            for offset in [0.0, 0.5] {
                                let progress = (baseProgress + offset).truncatingRemainder(dividingBy: 1)
                                let radius = 42 + CGFloat(progress) * 190
                                let alpha = (1 - progress) * (presentation == .cancelling ? 0.32 : 0.24)
                                let rect = CGRect(
                                    x: microphoneCenter.x - radius,
                                    y: microphoneCenter.y - radius,
                                    width: radius * 2,
                                    height: radius * 2
                                )
                                context.stroke(
                                    Path(ellipseIn: rect),
                                    with: .color(tint.opacity(alpha)),
                                    lineWidth: presentation == .cancelling ? 13 : 11
                                )
                            }
                        }
                    }
                }

                HStack(spacing: 9) {
                    if presentation == .starting {
                        ProgressView()
                            .controlSize(.small)
                            .tint(PhraseEchoColors.recordingOverlayText)
                            .frame(width: 18, height: 18)
                    } else {
                        Image(systemName: symbol)
                            .frame(width: 18, height: 18)
                    }
                    Text(presentation.prompt)
                        .multilineTextAlignment(.center)
                        .lineSpacing(2)
                        .lineLimit(2)
                        .fixedSize(horizontal: false, vertical: true)
                        .frame(maxWidth: max(0, promptMaxWidth - 40 - 18 - 9))
                }
                .font(.subheadline.weight(.semibold))
                .foregroundColor(PhraseEchoColors.recordingOverlayText)
                .padding(.horizontal, 20)
                .padding(.vertical, 11)
                .frame(maxWidth: promptMaxWidth)
                .fixedSize(horizontal: true, vertical: false)
                .background(
                    presentation == .cancelling
                        ? PhraseEchoColors.cancellingOverlayBackground
                        : presentation == .starting
                            ? PhraseEchoColors.startingOverlayBackground
                            : PhraseEchoColors.recordingOverlayBackground,
                    in: RoundedRectangle(cornerRadius: 24, style: .continuous)
                )
                .position(
                    x: microphoneCenter.x,
                    y: max(40, microphoneCenter.y - 150)
                )
            }
            .clipped()
        }
        .allowsHitTesting(false)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(presentation.prompt)
    }
}

struct WrappingDoneTextView: UIViewRepresentable {
    @Binding var text: String
    @Binding var isFocused: Bool
    let maxLines: Int
    var textStyle: UIFont.TextStyle = .body
    var textColor: UIColor = .label
    var isEditable = true
    var allowsFirstResponder = true
    var accessibilityLabel: String?

    func makeCoordinator() -> Coordinator {
        Coordinator(parent: self)
    }

    func makeUIView(context: Context) -> UITextView {
        let textView = UITextView()
        textView.delegate = context.coordinator
        textView.backgroundColor = .clear
        textView.textContainerInset = .zero
        textView.textContainer.lineFragmentPadding = 0
        textView.returnKeyType = .done
        textView.enablesReturnKeyAutomatically = false
        textView.adjustsFontForContentSizeCategory = true
        textView.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        return textView
    }

    func updateUIView(_ textView: UITextView, context: Context) {
        context.coordinator.parent = self
        if textView.text != text {
            textView.text = text
        }
        textView.font = UIFont.preferredFont(forTextStyle: textStyle)
        textView.textColor = textColor
        textView.isEditable = isEditable
        textView.accessibilityLabel = accessibilityLabel

        if isFocused, allowsFirstResponder, !textView.isFirstResponder {
            context.coordinator.requestFirstResponder(for: textView)
        } else if (!isFocused || !allowsFirstResponder), textView.isFirstResponder {
            context.coordinator.requestResignFirstResponder(for: textView)
        } else {
            context.coordinator.cancelFirstResponderRequest()
        }
    }

    func sizeThatFits(
        _ proposal: ProposedViewSize,
        uiView: UITextView,
        context: Context
    ) -> CGSize? {
        guard let width = proposal.width, width > 0 else { return nil }
        let font = uiView.font ?? UIFont.preferredFont(forTextStyle: textStyle)
        let minimumHeight = ceil(font.lineHeight)
        let maximumHeight = ceil(font.lineHeight * CGFloat(max(1, maxLines)))
        let naturalHeight = uiView.sizeThatFits(
            CGSize(width: width, height: .greatestFiniteMagnitude)
        ).height
        uiView.isScrollEnabled = naturalHeight > maximumHeight
        return CGSize(
            width: width,
            height: min(max(naturalHeight, minimumHeight), maximumHeight)
        )
    }

    final class Coordinator: NSObject, UITextViewDelegate {
        private enum ResponderAction: Equatable {
            case become
            case resign
        }

        var parent: WrappingDoneTextView
        private var focusRequestToken = 0
        private var pendingResponderAction: ResponderAction?

        init(parent: WrappingDoneTextView) {
            self.parent = parent
        }

        func requestFirstResponder(for textView: UITextView) {
            schedule(.become, for: textView)
        }

        func requestResignFirstResponder(for textView: UITextView) {
            schedule(.resign, for: textView)
        }

        private func schedule(_ action: ResponderAction, for textView: UITextView) {
            guard pendingResponderAction != action else { return }
            cancelFirstResponderRequest()
            pendingResponderAction = action
            focusRequestToken &+= 1
            let requestToken = focusRequestToken

            // UIKit must be allowed to finish attaching/layouting the view
            // before asking the keyboard for a text-input session. Calling
            // first-responder methods directly from updateUIView() can target
            // a view that is being covered by a navigation destination and
            // can create a SwiftUI AttributeGraph update cycle.
            DispatchQueue.main.async { [weak self, weak textView] in
                guard let self,
                      self.focusRequestToken == requestToken,
                      self.pendingResponderAction == action else { return }
                defer { self.pendingResponderAction = nil }

                guard let textView else { return }
                switch action {
                case .become:
                    guard self.parent.isFocused,
                          self.parent.allowsFirstResponder,
                          let window = textView.window,
                          !window.isHidden,
                          window.windowScene?.activationState == .foregroundActive,
                          !textView.isHidden,
                          textView.alpha > 0,
                          !textView.isFirstResponder else { return }

                    if !textView.becomeFirstResponder() {
                        // Do not keep requesting a keyboard session forever
                        // when UIKit rejects this transition.
                        self.parent.isFocused = false
                    }
                case .resign:
                    guard !self.parent.isFocused || !self.parent.allowsFirstResponder else { return }
                    if textView.isFirstResponder {
                        textView.resignFirstResponder()
                    }
                }
            }
        }

        func cancelFirstResponderRequest() {
            focusRequestToken &+= 1
            pendingResponderAction = nil
        }

        func textViewDidBeginEditing(_ textView: UITextView) {
            parent.isFocused = true
        }

        func textViewDidEndEditing(_ textView: UITextView) {
            parent.isFocused = false
        }

        func textViewDidChange(_ textView: UITextView) {
            parent.text = textView.text
        }

        func textView(
            _ textView: UITextView,
            shouldChangeTextIn range: NSRange,
            replacementText replacement: String
        ) -> Bool {
            if replacement == "\n" {
                parent.isFocused = false
                textView.resignFirstResponder()
                return false
            }

            guard replacement.contains("\n") || replacement.contains("\r") else {
                return true
            }
            let flattened = replacement
                .replacingOccurrences(of: "\r\n", with: " ")
                .replacingOccurrences(of: "\n", with: " ")
                .replacingOccurrences(of: "\r", with: " ")
            let updated = (textView.text as NSString).replacingCharacters(in: range, with: flattened)
            textView.text = updated
            parent.text = updated
            return false
        }
    }
}
