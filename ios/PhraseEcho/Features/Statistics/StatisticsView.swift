import Charts
import SwiftUI

/// Compact, native Swift Charts presentation of the cross-platform snapshot.
public struct StatisticsView: View {
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Environment(\.scenePhase) private var scenePhase
    @Bindable private var state: StatisticsState
    @ScaledMetric(relativeTo: .caption2) private var axisFontSize = 9.0
    @ScaledMetric(relativeTo: .caption) private var statFontSize = 13.5
    private let green = PhraseEchoColors.primary

    public init(state: StatisticsState) {
        _state = Bindable(wrappedValue: state)
    }

    public var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 32) {
                if let error = state.errorMessage {
                    Label(error, systemImage: "exclamationmark.triangle")
                        .foregroundStyle(PhraseEchoColors.error)
                    Button(AppStrings.text("重试")) { Task { await state.retry() } }
                        .buttonStyle(.bordered)
                }
                if let snapshot = state.snapshot {
                    todaySection(snapshot)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    trendSection(snapshot)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    flowSection(snapshot)
                        .frame(maxWidth: .infinity, alignment: .leading)
                } else if state.isLoading {
                    ProgressView(AppStrings.text("正在加载统计…"))
                        .frame(maxWidth: .infinity).padding(.vertical, 44)
                } else if state.errorMessage == nil {
                    ContentUnavailableView(
                        state.selectedLanguage == nil ? AppStrings.text("请选择学习语言") : AppStrings.text("暂无统计数据"),
                        systemImage: "chart.line.uptrend.xyaxis",
                        description: Text(state.selectedLanguage == nil
                            ? AppStrings.text("请先在设置中选择学习语言。")
                            : AppStrings.text("当前语言和分类范围内还没有统计数据。"))
                    )
                    .frame(maxWidth: .infinity).padding(.vertical, 44)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 20)
            .padding(.top, 16)
            .padding(.bottom, 32)
        }
        .frame(maxWidth: .infinity)
        .background(PhraseEchoColors.background)
        .navigationTitle(AppStrings.text("统计"))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) { categoryMenu }
        }
        .task { await state.load() }
        .onChange(of: scenePhase) { _, newPhase in
            if newPhase == .active {
                Task { await state.refreshIfLoaded() }
            }
        }
    }

    private var categoryMenu: some View {
        Menu {
            let counts = state.snapshot?.categoryCounts ?? []
            Picker(selection: categoryPickerSelection) {
                Text("\(AppStrings.text("全部")) (\(counts.reduce(0) { $0 + $1.count }))")
                    .tag(Int64?.none)
                ForEach(state.categories, id: \.id) { category in
                    let count = counts.first(where: { $0.id == category.id })?.count ?? 0
                    Text("\(category.name) (\(count))")
                        .tag(Optional(category.id))
                }
            } label: {
                EmptyView()
            }
            .pickerStyle(.inline)
        } label: {
            HStack(spacing: 4) {
                Text(selectedCategoryName).lineLimit(1)
                Image(systemName: "chevron.down").font(.caption2.weight(.semibold))
            }
            .font(.subheadline.weight(.medium))
            .foregroundStyle(.primary)
            .frame(maxWidth: 140, minHeight: 28)
        }
        .accessibilityLabel(AppStrings.text("统计分类"))
    }

    private var categoryPickerSelection: Binding<Int64?> {
        Binding(
            get: { state.selectedCategoryID },
            set: { categoryID in
                Task { await state.categoryChanged(categoryID) }
            }
        )
    }

    private var selectedCategoryName: String {
        guard let id = state.selectedCategoryID,
              let value = (state.snapshot?.categoryCounts ?? state.categories.map {
                  StatisticsCategoryCount(id: $0.id, name: $0.name, count: 0)
              }).first(where: { $0.id == id }) else { return AppStrings.text("全部") }
        return value.name
    }

    // MARK: - Section 1: Today's Practice

    private func todaySection(_ snapshot: StatisticsSnapshot) -> some View {
        section(AppStrings.text("今日练习")) {
            VStack(alignment: .leading, spacing: 12) {
                // Header metrics: Practiced & Due in 2 columns
                HStack(spacing: 16) {
                    inlineStatItem(label: AppStrings.text("已练习"), value: snapshot.today.completedOpportunities.formatted())
                        .frame(maxWidth: .infinity, alignment: .leading)
                    inlineStatItem(label: AppStrings.text("待练习"), value: snapshot.today.currentlyTrainable.formatted())
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                .accessibilityElement(children: .combine)
                .accessibilityLabel(String(format: AppStrings.text("今日练习摘要 %@"),
                                           "\(snapshot.today.completedOpportunities), \(snapshot.today.currentlyTrainable)"))

                // Quality breakdown row & thin segmented bar
                HStack {
                    breakdownMetric(label: AppStrings.text("记得"), value: snapshot.today.good, color: green)
                    Spacer()
                    breakdownMetric(label: AppStrings.text("模糊"), value: snapshot.today.fuzzy, color: PhraseEchoColors.secondaryText)
                    Spacer()
                    breakdownMetric(label: AppStrings.text("忘记"), value: snapshot.today.forgot, color: PhraseEchoColors.secondaryText)
                }

                segmentedBar(
                    values: [snapshot.today.good, snapshot.today.fuzzy, snapshot.today.forgot],
                    colors: [green, green.opacity(0.55), green.opacity(0.25)],
                    description: "\(AppStrings.text("记得")) \(snapshot.today.good), \(AppStrings.text("模糊")) \(snapshot.today.fuzzy), \(AppStrings.text("忘记")) \(snapshot.today.forgot)"
                )

                // Optional continuous listening & overdue unstarted row
                let radio = snapshot.today.radioCount
                let overdue = snapshot.recentPhrases.overdueUnstarted
                if radio > 0 || overdue > 0 {
                    HStack {
                        if radio > 0 {
                            Text(String(format: AppStrings.text("连续听 · %d"), radio))
                                .font(.caption2)
                                .foregroundStyle(PhraseEchoColors.secondaryText)
                        }
                        Spacer()
                        if overdue > 0 {
                            Text(String(format: AppStrings.text("⚠️ %d 句超 24h 未开始"), overdue))
                                .font(.caption2)
                                .foregroundStyle(PhraseEchoColors.warning)
                        }
                    }
                    .padding(.top, 2)
                }
            }
        }
    }

    // MARK: - Section 2: Practice Trend

    private func trendSection(_ snapshot: StatisticsSnapshot) -> some View {
        let period = state.trendPeriod
        let count = period == 30 ? snapshot.training30Days.distinctEntries : snapshot.training30Days.distinctEntriesLast7Days
        let radio = period == 30 ? snapshot.training30Days.radioDistinctLast30Days : snapshot.training30Days.radioDistinctLast7Days
        let periodLabel = AppStrings.text(period == 30 ? "30天" : "7天")
        let trendPoints = Array(snapshot.training30Days.daily.suffix(period))
        let minDay = trendPoints.first?.epochDay ?? 0
        let maxDay = max(minDay + 1, trendPoints.last?.epochDay ?? (minDay + 1))
        let rawTrendMax = trendPoints.map(\.count).max() ?? 0
        let trendYMax = calculateNiceYMax(rawTrendMax)
        let trendYValues = [0, trendYMax / 2, trendYMax]
        let trendXValues: [Int64] = {
            guard !trendPoints.isEmpty else { return [] }
            if trendPoints.count <= 7 {
                return [
                    trendPoints[0].epochDay,
                    trendPoints[trendPoints.count / 2].epochDay,
                    trendPoints[trendPoints.count - 1].epochDay
                ]
            } else {
                let indices = [0, 7, 14, 21, trendPoints.count - 1]
                return indices.compactMap { $0 < trendPoints.count ? trendPoints[$0].epochDay : nil }
            }
        }()
        let trendDaySummary = trendPoints.map { point in
            String(format: AppStrings.text("每日点摘要 %@ %d"), accessibilityDate(for: point.epochDay), point.count)
        }.joined(separator: "；")
        let trendChartSummary = String(format: AppStrings.text("练习趋势图表摘要 %@ %@"), periodLabel, trendDaySummary)

        return section(AppStrings.text("练习趋势"), trailing: {
            periodCapsuleToggle()
        }) {
            VStack(alignment: .leading, spacing: 14) {
                Chart {
                    ForEach(trendPoints) { point in
                        LineMark(x: .value("day", point.epochDay), y: .value("count", point.count))
                            .interpolationMethod(.monotone)
                            .foregroundStyle(green)
                            .lineStyle(StrokeStyle(lineWidth: 1.5))
                    }
                    if let lastPoint = trendPoints.last {
                        PointMark(x: .value("day", lastPoint.epochDay), y: .value("count", lastPoint.count))
                            .foregroundStyle(green)
                            .symbolSize(8)
                    }
                }
                .chartYAxis {
                    AxisMarks(position: .leading, values: trendYValues) { value in
                        AxisGridLine(stroke: StrokeStyle(lineWidth: 0.5))
                            .foregroundStyle(PhraseEchoColors.controlBorder.opacity(0.25))
                        AxisValueLabel {
                            if let count = value.as(Int.self) {
                                Text("\(count)")
                                    .font(.system(size: axisFontSize))
                                    .foregroundStyle(PhraseEchoColors.secondaryText)
                            }
                        }
                    }
                }
                .chartXAxis {
                    AxisMarks(values: trendXValues) { value in
                        if let day = value.as(Int64.self) {
                            let anchor: UnitPoint = {
                                if day == trendXValues.first {
                                    return .topLeading
                                } else if day == trendXValues.last {
                                    return .topTrailing
                                } else {
                                    return .top
                                }
                            }()
                            AxisValueLabel(anchor: anchor) {
                                Text(formatAxisDate(for: day))
                                    .font(.system(size: axisFontSize))
                                    .foregroundStyle(PhraseEchoColors.secondaryText)
                            }
                        }
                    }
                }
                .chartXScale(domain: minDay ... maxDay)
                .chartYScale(domain: 0 ... trendYMax)
                .frame(maxWidth: .infinity)
                .frame(height: 100)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(AppStrings.text("每日不同句子趋势"))
                .accessibilityValue(trendChartSummary)

                // 2x2 Metric Grid
                let metricLayout = dynamicTypeSize.isAccessibilitySize
                    ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8))
                    : AnyLayout(HStackLayout(spacing: 16))
                VStack(spacing: 8) {
                    metricLayout {
                        inlineStatItem(
                            label: AppStrings.text("新增"),
                            value: (period == 30 ? snapshot.training30Days.addedLast30Days : snapshot.training30Days.addedLast7Days).formatted()
                        )
                        .frame(maxWidth: .infinity, alignment: .leading)

                        inlineStatItem(
                            label: AppStrings.text("已练习"),
                            value: count.formatted()
                        )
                        .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    metricLayout {
                        inlineStatItem(
                            label: AppStrings.text("接近完成"),
                            value: (period == 30 ? snapshot.training30Days.nearlyCompleteLast30Days : snapshot.training30Days.nearlyCompleteLast7Days).formatted()
                        )
                        .frame(maxWidth: .infinity, alignment: .leading)

                        inlineStatItem(
                            label: AppStrings.text("已完成"),
                            value: (period == 30 ? snapshot.training30Days.completedLast30Days : snapshot.training30Days.completedLast7Days).formatted()
                        )
                        .frame(maxWidth: .infinity, alignment: .leading)
                    }
                }

                if radio > 0 {
                    Text(String(format: AppStrings.text("连续听 · %d"), radio))
                        .font(.caption2)
                        .foregroundStyle(PhraseEchoColors.secondaryText)
                        .padding(.top, 2)
                }
            }
        }
    }

    // MARK: - Section 3: Added vs. Completed

    private func flowSection(_ snapshot: StatisticsSnapshot) -> some View {
        let availablePoints = snapshot.addedCompleted.daily.filter(\.isAvailable)
        let flowXValues: [Int64] = {
            guard !availablePoints.isEmpty else { return [] }
            let indices = [0, 14, 28, 42, availablePoints.count - 1]
            return Array(Set(indices.compactMap { $0 < availablePoints.count ? availablePoints[$0].epochDay : nil })).sorted()
        }()
        let flowSummary: String
        if availablePoints.isEmpty {
            flowSummary = AppStrings.text("新增完成图表暂无可用历史")
        } else {
            let step = max(1, (availablePoints.count + 13) / 14)
            var sampledPoints = availablePoints.enumerated()
                .filter { $0.offset % step == 0 }
                .map(\.element)
            if let last = availablePoints.last, sampledPoints.last?.epochDay != last.epochDay {
                sampledPoints.append(last)
            }
            var pointSummaries = sampledPoints.dropLast().map { point in
                String(format: AppStrings.text("新增完成点摘要 %@ %@ %d %@ %d"),
                       accessibilityDate(for: point.epochDay),
                       AppStrings.text("新增"), point.added,
                       AppStrings.text("完成"), point.completed)
            }
            if let last = sampledPoints.last {
                pointSummaries.append(String(format: AppStrings.text("新增完成最后一点 %@ %@ %d %@ %d"),
                                             accessibilityDate(for: last.epochDay),
                                             AppStrings.text("新增"), last.added,
                                             AppStrings.text("完成"), last.completed))
            }
            flowSummary = pointSummaries.joined(separator: "；")
        }

        return section(AppStrings.text("新增与完成")) {
            VStack(alignment: .leading, spacing: 10) {
                // Header with "7-day rolling" badge and line legends
                HStack(spacing: 12) {
                    Text(AppStrings.text("7日滚动"))
                        .font(.caption2)
                        .foregroundStyle(PhraseEchoColors.secondaryText)
                    legendLine(color: green, label: AppStrings.text("新增"), dashed: false)
                    legendLine(color: PhraseEchoColors.secondaryText, label: AppStrings.text("已完成"), dashed: true)
                }

                if availablePoints.isEmpty {
                    Text(AppStrings.text("新增完成图表暂无可用历史"))
                        .font(.caption)
                        .foregroundStyle(PhraseEchoColors.secondaryText)
                        .frame(maxWidth: .infinity, alignment: .center)
                        .frame(height: 116)
                } else {
                    let minFlowDay = availablePoints.first?.epochDay ?? 0
                    let maxFlowDay = max(minFlowDay + 1, availablePoints.last?.epochDay ?? (minFlowDay + 1))
                    let rawFlowMax = availablePoints.map { max($0.added, $0.completed) }.max() ?? 0
                    let flowYMax = calculateNiceYMax(rawFlowMax)
                    let flowYValues = [0, flowYMax / 2, flowYMax]
                    Chart {
                        ForEach(availablePoints) { point in
                            LineMark(
                                x: .value("day", point.epochDay),
                                y: .value("added", point.added),
                                series: .value("series", AppStrings.text("新增"))
                            )
                            .interpolationMethod(.monotone)
                            .foregroundStyle(green)
                            .lineStyle(StrokeStyle(lineWidth: 1.8))

                            LineMark(
                                x: .value("day", point.epochDay),
                                y: .value("completed", point.completed),
                                series: .value("series", AppStrings.text("已完成"))
                            )
                            .interpolationMethod(.monotone)
                            .foregroundStyle(PhraseEchoColors.secondaryText.opacity(0.85))
                            .lineStyle(StrokeStyle(lineWidth: 1.5, dash: [4, 3]))
                        }
                        if let lastPoint = availablePoints.last {
                            PointMark(
                                x: .value("day", lastPoint.epochDay),
                                y: .value("added", lastPoint.added)
                            )
                            .foregroundStyle(green)
                            .symbolSize(8)

                            PointMark(
                                x: .value("day", lastPoint.epochDay),
                                y: .value("completed", lastPoint.completed)
                            )
                            .foregroundStyle(PhraseEchoColors.secondaryText.opacity(0.85))
                            .symbolSize(8)
                        }
                    }
                    .chartYAxis {
                        AxisMarks(position: .leading, values: flowYValues) { value in
                            AxisGridLine(stroke: StrokeStyle(lineWidth: 0.5))
                                .foregroundStyle(PhraseEchoColors.controlBorder.opacity(0.25))
                            AxisValueLabel {
                                if let count = value.as(Int.self) {
                                    Text("\(count)")
                                        .font(.system(size: axisFontSize))
                                        .foregroundStyle(PhraseEchoColors.secondaryText)
                                }
                            }
                        }
                    }
                    .chartXAxis {
                        AxisMarks(values: flowXValues) { value in
                            if let day = value.as(Int64.self) {
                                let anchor: UnitPoint = {
                                    if day == flowXValues.first {
                                        return .topLeading
                                    } else if day == flowXValues.last {
                                        return .topTrailing
                                    } else {
                                        return .top
                                    }
                                }()
                                AxisValueLabel(anchor: anchor) {
                                    Text(formatAxisDate(for: day))
                                        .font(.system(size: axisFontSize))
                                        .foregroundStyle(PhraseEchoColors.secondaryText)
                                }
                            }
                        }
                    }
                    .chartLegend(.hidden)
                    .chartXScale(domain: minFlowDay ... maxFlowDay)
                    .chartYScale(domain: 0 ... flowYMax)
                    .frame(maxWidth: .infinity)
                    .frame(height: 116)
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(AppStrings.text("56日新增与完成双线趋势"))
                    .accessibilityValue(flowSummary)
                }
            }
        }
    }

    // MARK: - Reusable UI Helpers

    private func section<Content: View, Trailing: View>(
        _ title: String,
        @ViewBuilder trailing: () -> Trailing = { EmptyView() },
        @ViewBuilder content: () -> Content
    ) -> some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .center) {
                Text(title)
                    .font(.headline)
                    .foregroundStyle(PhraseEchoColors.primaryText)
                Spacer()
                trailing()
            }
            content()
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func inlineStatItem(label: String, value: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 5) {
            Text(label)
                .font(.caption)
                .foregroundStyle(PhraseEchoColors.secondaryText)
                .lineLimit(dynamicTypeSize.isAccessibilitySize ? nil : 1)
                .truncationMode(.tail)
            Text(value)
                .font(.system(size: statFontSize, weight: .regular))
                .monospacedDigit()
                .foregroundStyle(PhraseEchoColors.primaryText.opacity(0.88))
                .layoutPriority(1)
        }
    }

    private func breakdownMetric(label: String, value: Int, color: Color) -> some View {
        HStack(spacing: 4) {
            Text(label)
                .font(.caption2)
                .foregroundStyle(color)
            Text(value.formatted())
                .font(.caption.weight(.medium))
                .monospacedDigit()
                .foregroundStyle(color)
                .layoutPriority(1)
        }
    }

    private func segmentedBar(values: [Int], colors: [Color], description: String = "") -> some View {
        GeometryReader { geometry in
            let total = values.reduce(0, +)
            HStack(spacing: 0) {
                if total > 0 {
                    ForEach(0..<values.count, id: \.self) { index in
                        let value = values[index]
                        if value > 0 {
                            Rectangle()
                                .fill(colors[index])
                                .frame(width: geometry.size.width * CGFloat(value) / CGFloat(total))
                        }
                    }
                }
            }
        }
        .frame(height: 3.5)
        .clipShape(Capsule())
        .background(PhraseEchoColors.controlBorder.opacity(0.15), in: Capsule())
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(description)
    }

    private func periodCapsuleToggle() -> some View {
        Picker("", selection: Binding(
            get: { state.trendPeriod },
            set: { state.trendPeriodChanged($0) }
        )) {
            Text(AppStrings.text("7天")).tag(7)
            Text(AppStrings.text("30天")).tag(30)
        }
        .pickerStyle(.segmented)
        .fixedSize()
    }

    private func legendLine(color: Color, label: String, dashed: Bool) -> some View {
        HStack(spacing: 5) {
            if dashed {
                Canvas { context, size in
                    var path = Path()
                    path.move(to: CGPoint(x: 0, y: size.height / 2))
                    path.addLine(to: CGPoint(x: size.width, y: size.height / 2))
                    context.stroke(
                        path,
                        with: .color(color),
                        style: StrokeStyle(lineWidth: 1.5, dash: [3.5, 2.5])
                    )
                }
                .frame(width: 14, height: 8)
            } else {
                Rectangle()
                    .fill(color)
                    .frame(width: 14, height: 1.5)
            }
            Text(label)
                .font(.caption2)
                .foregroundStyle(PhraseEchoColors.secondaryText)
        }
    }

    private func calculateNiceYMax(_ rawMax: Int) -> Int {
        let safe = max(1, rawMax)
        let step: Int
        switch safe {
        case ...10: step = 2
        case ...20: step = 5
        case ...50: step = 10
        case ...100: step = 20
        case ...250: step = 50
        case ...500: step = 100
        default: step = 200
        }
        let calculated = Int(ceil(Double(safe) / Double(step))) * step
        return max(step * 2, calculated)
    }

    private func accessibilityDate(for epochDay: Int64) -> String {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = .current
        let epochStart = calendar.date(from: DateComponents(year: 1970, month: 1, day: 1)) ?? Date(timeIntervalSince1970: 0)
        let date = calendar.date(byAdding: .day, value: Int(epochDay), to: epochStart) ?? epochStart
        let formatter = DateFormatter()
        formatter.calendar = calendar
        formatter.locale = .current
        formatter.dateStyle = .medium
        formatter.timeStyle = .none
        return formatter.string(from: date)
    }

    private static let axisDateFormatter: DateFormatter = {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = .current
        let formatter = DateFormatter()
        formatter.calendar = calendar
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "MM/dd"
        return formatter
    }()

    private static let epochStartDate: Date = {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = .current
        return calendar.date(from: DateComponents(year: 1970, month: 1, day: 1)) ?? Date(timeIntervalSince1970: 0)
    }()

    private func formatAxisDate(for epochDay: Int64) -> String {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = .current
        let date = calendar.date(byAdding: .day, value: Int(epochDay), to: Self.epochStartDate) ?? Self.epochStartDate
        return Self.axisDateFormatter.string(from: date)
    }
}
