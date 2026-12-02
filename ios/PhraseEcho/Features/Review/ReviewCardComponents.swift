import SwiftUI

extension ReviewView {
    internal var radioView: some View {
        VStack(spacing: 0) {
            radioScopeBar
                .padding(.horizontal, 20)
                .padding(.top, 2)
                .padding(.bottom, 6)

            if state.radioQueue.isEmpty || state.radioCurrentEntry == nil {
                VStack(spacing: 12) {
                    Spacer()
                    let emptyText = state.radioScope == .completedOnly
                        ? AppStrings.text("当前分类没有已完成的内容")
                        : AppStrings.text("当前分类没有可连续听的内容")
                    Text(state.radioError ?? emptyText)
                        .font(.body)
                        .foregroundStyle(state.radioError == nil ? Color.secondary : PhraseEchoColors.error)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 32)
                    Spacer()
                }
            } else {
                let entry = state.radioCurrentEntry!
                let canRetrain = entry.isMastered
                    && state.pendingRetrainEntryID != entry.id
                    && !state.retrainedEntryIDs.contains(entry.id)
                GeometryReader { proxy in
                    ScrollView(.vertical) {
                        VStack(spacing: 0) {
                            Spacer()
                            VStack(spacing: 0) {
                                Text(entry.text)
                                    .font(.system(size: radioPhraseSize, weight: .medium))
                                    .lineSpacing(8)
                                    .multilineTextAlignment(.center)
                                    .frame(maxWidth: .infinity)
                                    .padding(.horizontal, 28)
                                if !entry.translation.isEmpty {
                                    Text(entry.translation)
                                        .font(.body)
                                        .foregroundStyle(Color.secondary.opacity(0.72))
                                        .multilineTextAlignment(.center)
                                        .frame(maxWidth: .infinity)
                                        .padding(.horizontal, 28)
                                        .padding(.top, 18)
                                }
                                if canRetrain {
                                    Button {
                                        state.requestRadioRetrain(entry)
                                    } label: {
                                        HStack(spacing: 5) {
                                            Image(systemName: "arrow.triangle.2.circlepath")
                                                .font(.caption2.weight(.medium))
                                            Text(AppStrings.text("重新练习"))
                                                .font(.caption.weight(.medium))
                                        }
                                        .foregroundStyle(PhraseEchoColors.secondaryText)
                                        .padding(.horizontal, 12)
                                        .padding(.vertical, 6)
                                        .background(PhraseEchoColors.surfaceElevated, in: Capsule())
                                        .overlay(
                                            Capsule()
                                                .stroke(PhraseEchoColors.controlBorder, lineWidth: 0.5)
                                        )
                                        .contentShape(Capsule())
                                    }
                                    .buttonStyle(.plain)
                                    .padding(.top, 18)
                                }
                                if let error = state.radioError {
                                    Text(error)
                                        .font(.caption)
                                        .foregroundStyle(PhraseEchoColors.error)
                                        .multilineTextAlignment(.center)
                                        .padding(.horizontal, 24)
                                        .padding(.top, 10)
                                }
                            }
                            .frame(maxWidth: .infinity)
                            .fixedSize(horizontal: false, vertical: true)
                            Spacer()
                        }
                        .frame(minHeight: proxy.size.height)
                    }
                    .clipped()
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private var radioScopeBar: some View {
        HStack(spacing: 24) {
            radioScopeTextTab(.all, title: AppStrings.text("全部"))
            radioScopeTextTab(.completedOnly, title: AppStrings.text("已完成"))
        }
        .padding(.vertical, 4)
        .animation(.easeInOut(duration: 0.18), value: state.radioScope)
    }

    private func radioScopeTextTab(_ scope: RadioPlayScope, title: String) -> some View {
        let isSelected = state.radioScope == scope
        return Button {
            Task { await state.setRadioScope(scope) }
        } label: {
            VStack(spacing: 3) {
                Text(title)
                    .font(.subheadline.weight(isSelected ? .semibold : .regular))
                    .foregroundStyle(isSelected ? PhraseEchoColors.primaryText : PhraseEchoColors.secondaryText)
                    .padding(.horizontal, 4)

                Capsule()
                    .fill(isSelected ? PhraseEchoColors.primaryText : Color.clear)
                    .frame(height: 2)
            }
            .fixedSize()
        }
        .buttonStyle(.plain)
        .contentShape(Rectangle())
        .disabled(state.isSubmitting || state.isLoadingQueue)
    }

    internal var radioControlBar: some View {
        HStack(spacing: 22) {
            Button(action: state.radioPrevious) {
                RadioSkipIcon(isPrevious: true)
                    .fill(Color.primary)
                    .frame(width: 30, height: 30)
                    .frame(width: Self.radioControlHitSize, height: Self.radioControlHitSize)
            }
            .buttonStyle(.plain)
            .contentShape(Circle())
            .accessibilityLabel(AppStrings.text("上一条"))

            Button(action: state.toggleRadioPlayback) {
                Image(systemName: state.radioIsPlaying ? "pause.fill" : "play.fill")
                    .font(.system(size: Self.radioPlayIconSize, weight: .semibold))
                    .foregroundStyle(PhraseEchoColors.onPrimary)
                    .frame(width: Self.radioPlayButtonSize, height: Self.radioPlayButtonSize)
                    .background(radioPlayGreen, in: Circle())
            }
            .buttonStyle(.plain)
            .contentShape(Circle())
            .accessibilityLabel(AppStrings.text(state.radioIsPlaying ? "暂停" : "播放"))

            Button(action: state.radioNext) {
                RadioSkipIcon(isPrevious: false)
                    .fill(Color.primary)
                    .frame(width: 30, height: 30)
                    .frame(width: Self.radioControlHitSize, height: Self.radioControlHitSize)
            }
            .buttonStyle(.plain)
            .contentShape(Circle())
            .accessibilityLabel(AppStrings.text("下一条"))
        }
        .frame(height: Self.radioControlBarHeight)
    }

    @ViewBuilder
    internal func reviewCard(_ entry: EntrySnapshot) -> some View {
        VStack(spacing: 0) {
            progressHeader
                .padding(.top, 8)

            GeometryReader { proxy in
                ScrollView(.vertical) {
                    Button {
                        Task {
                            await state.playCurrent()
                        }
                    } label: {
                        VStack(spacing: 18) {
                            Spacer(minLength: 20)
                            if state.isRevealed {
                                revealedDetails(entry)
                                Spacer(minLength: 24)
                                Image(systemName: "speaker.wave.2.fill")
                                    .font(.system(size: 34, weight: .regular))
                                    .foregroundStyle(PhraseEchoColors.reviewDecorativeIconFaint)
                            } else {
                                Image(systemName: "speaker.wave.2.fill")
                                    .font(.system(size: 52, weight: .regular))
                                    .foregroundStyle(PhraseEchoColors.reviewDecorativeIcon)
                            }
                            Spacer(minLength: 20)
                        }
                        .frame(maxWidth: .infinity, minHeight: proxy.size.height)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
                .clipped()
            }
            .frame(maxHeight: .infinity)
            .accessibilityLabel(
                state.isRevealed
                    ? AppStrings.text("再次朗读当前短语")
                    : AppStrings.text("播放当前短语")
            )

            messages
                .padding(.horizontal, 20)
                .padding(.bottom, 8)
        }
    }

    private var progressHeader: some View {
        VStack(spacing: 8) {
            if !state.queue.isEmpty {
                Text("\(min(state.currentIndex + 1, state.queue.count)) / \(state.queue.count)")
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(.secondary)
                ProgressView(value: Double(state.currentIndex + 1), total: Double(state.queue.count))
                    .tint(PhraseEchoColors.success)
                    .scaleEffect(x: 1, y: 0.7, anchor: .center)
            }
            if let entry = state.currentEntry {
                HStack(spacing: 8) {
                    Button {
                        openStatistics()
                    } label: {
                        Image(systemName: "chart.line.uptrend.xyaxis")
                            .font(.title3.weight(.medium))
                            .frame(width: 44, height: 44)
                    }
                    .foregroundStyle(PhraseEchoColors.reviewMetaText)
                    .accessibilityLabel("查看统计")
                    .disabled(statisticsState == nil)

                    if entry.totalReviews > 0 {
                        HStack(spacing: 4) {
                            Image(systemName: "repeat")
                            Text("\(entry.totalReviews)")
                        }
                        .font(.caption)
                        .foregroundStyle(PhraseEchoColors.reviewMetaText)
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel("复习 \(entry.totalReviews) 次")
                    }
                    Spacer()
                    HStack(spacing: 12) {
                        if state.isRevealed {
                            revealedInterval(entry)
                        }
                        Button {
                            editingEntry = entry
                        } label: {
                            Image(systemName: "pencil")
                                .font(.title3.weight(.medium))
                                .frame(width: 44, height: 44)
                        }
                        .foregroundStyle(PhraseEchoColors.reviewMetaText)
                        .accessibilityLabel("编辑当前条目")
                        .disabled(state.isSubmitting || state.isChangingQueue)
                        Button {
                            Task {
                                if let deletion = await state.deleteCurrentForUndo() {
                                    presentDeletionToast(deletion)
                                }
                            }
                        } label: {
                            Image(systemName: "trash")
                                .font(.title3.weight(.medium))
                                .frame(width: 44, height: 44)
                        }
                        .foregroundStyle(PhraseEchoColors.reviewMetaText)
                        .accessibilityLabel("删除当前条目")
                        .disabled(state.isSubmitting || state.isChangingQueue)
                    }
                }
                .foregroundStyle(.secondary)
                .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
            }
        }
        .padding(.horizontal, 20)
        .padding(.top, 10)
    }

    @ViewBuilder
    private func revealedDetails(_ entry: EntrySnapshot) -> some View {
        VStack(spacing: 0) {
            Text(entry.text)
                .font(.title2.weight(.medium))
                .multilineTextAlignment(.center)
                .padding(.vertical, 12)
            if let phonetic = entry.phonetic, !phonetic.isEmpty {
                Text("[ \(phonetic) ]")
                    .font(.body)
                    .foregroundStyle(PhraseEchoColors.selectedText)
            }
            if !entry.translation.isEmpty {
                Text(entry.translation)
                    .font(.headline)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
                    .padding(.top, 16)
            }
            if let notes = entry.notes, !notes.isEmpty {
                Text(notes)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
                    .padding(.top, 8)
            }
        }
        .padding(.horizontal, 24)
    }

    private func revealedInterval(_ entry: EntrySnapshot) -> some View {
        HStack(spacing: 4) {
            Image(systemName: revealedIntervalIcon(entry))
            Text(revealedIntervalLabel(entry))
        }
        .font(.caption)
        .foregroundStyle(PhraseEchoColors.reviewMetaText)
        .frame(minHeight: 32)
        .accessibilityElement(children: .combine)
        .accessibilityLabel("下次复习 \(revealedIntervalLabel(entry))")
    }

    private func revealedIntervalIcon(_ entry: EntrySnapshot) -> String {
        let hour: Int64 = 60 * 60 * 1_000
        let hours = max(0, entry.currentInterval) / hour
        let days = hours / 24
        if hours < 24 {
            return "arrow.triangle.2.circlepath"
        }
        if days < 7 {
            return "clock"
        }
        return "calendar"
    }

    private func revealedIntervalLabel(_ entry: EntrySnapshot) -> String {
        let hour: Int64 = 60 * 60 * 1_000
        let hours = max(0, entry.currentInterval) / hour
        let days = hours / 24
        if hours < 4 { return AppStrings.text("今日稍后") }
        if hours < 12 { return String(localized: "\(hours)小时后") }
        if hours < 24 { return AppStrings.text("明天") }
        if days < 7 { return String(localized: "\(days)天后") }
        if days < 14 { return AppStrings.text("1周后") }
        if days < 21 { return AppStrings.text("2周后") }
        if days < 28 { return AppStrings.text("3周后") }
        return String(localized: "\(days)天后")
    }

    internal var ratingBar: some View {
        GeometryReader { proxy in
            let contentWidth = max(0, proxy.size.width - 40 - 16)
            HStack(spacing: 8) {
                gradeButton(
                    "忘记",
                    hint: "仍听不懂",
                    .forgot,
                    color: PhraseEchoColors.forgotGrade,
                    width: contentWidth * 1.2 / 3.4,
                    cornerRadii: RectangleCornerRadii(
                        topLeading: 31,
                        bottomLeading: 31,
                        bottomTrailing: 0,
                        topTrailing: 0
                    )
                )
                gradeButton(
                    "模糊",
                    hint: "多遍或慢想",
                    .fuzzy,
                    color: PhraseEchoColors.fuzzyGrade,
                    width: contentWidth / 3.4,
                    cornerRadii: RectangleCornerRadii()
                )
                gradeButton(
                    "记得",
                    hint: "1–2遍听懂",
                    .good,
                    color: PhraseEchoColors.goodGrade,
                    width: contentWidth * 1.2 / 3.4,
                    cornerRadii: RectangleCornerRadii(
                        topLeading: 0,
                        bottomLeading: 0,
                        bottomTrailing: 31,
                        topTrailing: 31
                    )
                )
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 8)
        }
        .frame(height: gradeButtonHeight + 16)
    }

    private func gradeButton(
        _ title: String,
        hint: String,
        _ grade: ReviewGrade,
        color: Color,
        width: CGFloat,
        cornerRadii: RectangleCornerRadii
    ) -> some View {
        let shape = UnevenRoundedRectangle(cornerRadii: cornerRadii)
        return Button {
            Task { await state.grade(grade) }
        } label: {
            VStack(spacing: 3) {
                Text(LocalizedStringKey(title))
                    .font(.callout.weight(.medium))
                    .lineLimit(dynamicTypeSize.isAccessibilitySize ? 2 : 1)
                // Accessibility sizes keep only the grade name so the bar does not clip.
                if !dynamicTypeSize.isAccessibilitySize {
                    Text(LocalizedStringKey(hint))
                        .font(.caption2)
                        .lineLimit(1)
                        .minimumScaleFactor(0.8)
                        .opacity(0.75)
                        .padding(.horizontal, 4)
                }
            }
            .foregroundStyle(color)
            .multilineTextAlignment(.center)
            .frame(width: width)
            .frame(minHeight: gradeButtonHeight)
            .background(PhraseEchoColors.surfaceElevated, in: shape)
            .overlay(shape.stroke(color, lineWidth: 1))
        }
        .buttonStyle(.plain)
        .disabled(state.isSubmitting || state.isChangingQueue || state.canAdvance)
    }

    @ViewBuilder
    internal var completionView: some View {
        VStack(spacing: 22) {
            Spacer()
            switch state.completion {
            case .initialEmpty, .allComplete:
                completionCelebrationIcon
                Text("复习完成")
                    .font(.title2.weight(.semibold))
                    .foregroundStyle(.primary)
                    .multilineTextAlignment(.center)
                statisticsButton
            case .roundCompleteHasMore:
                completionCelebrationIcon
                Text("本轮完成")
                    .font(.title2.weight(.semibold))
                statisticsButton
                completionButton(color: sageGreen, action: {
                    Task { await state.continueLocked() }
                }) {
                    Text("继续")
                        .font(.body.weight(.semibold))
                }
                completionButton(color: .secondary, action: finishSession) {
                    Text("休息")
                        .font(.body.weight(.medium))
                }
            case .notStarted:
                Image(systemName: "arrow.left.circle")
                    .font(.system(size: 44))
                    .foregroundStyle(.secondary)
                Text(
                    entryLanguage == nil
                        ? AppStrings.text("请先在设置中选择学习语言")
                        : AppStrings.text("准备复习…")
                )
                .foregroundStyle(.secondary)
            case .inProgress:
                EmptyView()
            }
            messages
            Spacer()
        }
        .frame(maxWidth: .infinity)
        .padding(24)
        .offset(y: -16)
    }

    private var completionCelebrationIcon: some View {
        Text(verbatim: "🎉")
            .font(.system(size: 48))
            .frame(width: 80, height: 80)
    }

    private var statisticsButton: some View {
        Button(action: openStatistics) {
            Image(systemName: "chart.line.uptrend.xyaxis")
                .font(.system(size: 28, weight: .medium))
                .frame(width: 56, height: 56)
        }
        .buttonStyle(.plain)
        .foregroundStyle(sageGreen)
        .disabled(statisticsState == nil)
        .accessibilityLabel("查看统计")
    }

    private func completionButton<Label: View>(
        color: Color,
        action: @escaping () -> Void,
        @ViewBuilder label: () -> Label
    ) -> some View {
        Button(action: action) {
            label()
                .foregroundStyle(color)
                .frame(width: 220)
                .frame(minHeight: 44)
                .background(PhraseEchoColors.surfaceElevated, in: Capsule())
                .overlay(Capsule().stroke(color, lineWidth: 1))
        }
        .buttonStyle(.plain)
    }

    @ViewBuilder
    private var messages: some View {
        if let error = state.errorMessage {
            Label(error, systemImage: "exclamationmark.triangle.fill")
                .font(.caption)
                .foregroundStyle(PhraseEchoColors.error)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        if let warning = state.warningMessage {
            Label(warning, systemImage: "speaker.slash.fill")
                .font(.caption)
                .foregroundStyle(PhraseEchoColors.warning)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}

internal struct RadioSkipIcon: Shape {
    let isPrevious: Bool

    func path(in rect: CGRect) -> Path {
        let scale = min(rect.width, rect.height) / 24
        let origin = CGPoint(
            x: rect.midX - 12 * scale,
            y: rect.midY - 12 * scale
        )

        func point(_ x: CGFloat, _ y: CGFloat) -> CGPoint {
            CGPoint(x: origin.x + x * scale, y: origin.y + y * scale)
        }

        var path = Path()
        if isPrevious {
            path.addRect(CGRect(
                x: origin.x + 6 * scale,
                y: origin.y + 6 * scale,
                width: 2 * scale,
                height: 12 * scale
            ))
            path.move(to: point(18, 6))
            path.addLine(to: point(9.5, 12))
            path.addLine(to: point(18, 18))
        } else {
            path.addRect(CGRect(
                x: origin.x + 16 * scale,
                y: origin.y + 6 * scale,
                width: 2 * scale,
                height: 12 * scale
            ))
            path.move(to: point(6, 6))
            path.addLine(to: point(14.5, 12))
            path.addLine(to: point(6, 18))
        }
        path.closeSubpath()
        return path
    }
}
