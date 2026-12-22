import SwiftUI
import Charts
import SaifuCore

struct DonutChartView: View {
    let stats: [CategoryStat]
    let totalCents: Int64
    let centerTitle: String
    var currencyCode: String = CurrencyConverter.defaultCurrency
    var rates: [String: CurrencyRate] = [:]

    @State private var selectedAngle: Double?

    private var highlightedStat: CategoryStat? {
        guard let selectedAngle, totalCents > 0 else { return nil }
        var cumulative: Double = 0
        for stat in stats {
            let value = Double(stat.amountCents)
            cumulative += value
            if selectedAngle <= cumulative {
                return stat
            }
        }
        return nil
    }

    var body: some View {
        ZStack {
            if stats.isEmpty || totalCents <= 0 {
                Circle()
                    .stroke(SaifuTheme.subtleFill, lineWidth: 26)
                    .frame(width: 190, height: 190)
            } else {
                Chart(stats) { stat in
                    SectorMark(
                        angle: .value("金额", Double(stat.amountCents)),
                        innerRadius: .ratio(0.62),
                        angularInset: 1.5
                    )
                    .cornerRadius(4)
                    .foregroundStyle(Color(hex: stat.colorHex))
                    .opacity(highlightedStat == nil || highlightedStat?.id == stat.id ? 1.0 : 0.35)
                }
                .chartAngleSelection(value: $selectedAngle)
                .frame(width: 210, height: 210)
            }

            VStack(spacing: 4) {
                if let active = highlightedStat {
                    Text(active.categoryName)
                        .font(.caption.weight(.medium))
                        .foregroundStyle(.secondary)
                    Text(CurrencyConverter.formatCents(active.amountCents, currencyCode: currencyCode, rates: rates))
                        .font(.headline.monospacedDigit())
                        .lineLimit(1)
                        .minimumScaleFactor(0.7)
                    Text(String(format: "%.1f%%", active.percentage * 100))
                        .font(.caption2.monospacedDigit())
                        .foregroundStyle(.secondary)
                } else {
                    Text(centerTitle)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    Text(CurrencyConverter.formatCents(totalCents, currencyCode: currencyCode, rates: rates))
                        .font(.headline.monospacedDigit())
                        .lineLimit(1)
                        .minimumScaleFactor(0.7)
                }
            }
            .padding(.horizontal, 36)
            .allowsHitTesting(false)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 8)
    }
}

struct TrendBarChartView: View {
    let buckets: [TrendBucket]
    let barColor: Color
    var currencyCode: String = CurrencyConverter.defaultCurrency
    var rates: [String: CurrencyRate] = [:]

    @State private var selectedLabel: String?

    private var currencySymbol: String {
        CurrencyConverter.symbol(for: currencyCode, rates: rates)
    }

    private var peakAmountCents: Int64 {
        buckets.map(\.amountCents).max() ?? 0
    }

    private var activeBucket: TrendBucket? {
        guard let selectedLabel else { return nil }
        return buckets.first(where: { $0.label == selectedLabel })
    }

    /// Explicit sparse X-axis tick labels so categorical string labels never overlap.
    private var xAxisTickLabels: [String] {
        let count = buckets.count
        guard count > 0 else { return [] }
        if count <= 7 {
            return buckets.map(\.label)
        }
        let lastIndex = count - 1
        let candidateIndices: [Int]
        if count <= 12 {
            // Yearly view (12 months): 1月, 3月, 6月, 9月, 12月
            candidateIndices = [0, 2, 5, 8, lastIndex]
        } else if count <= 31, buckets.first?.label.hasSuffix("日") == true {
            // Monthly view (28–31 days): 1日, 5日, 10日, 15日, 20日, (25日), 月末
            var days = [0, 4, 9, 14, 19]
            if lastIndex - 24 >= 4 {
                days.append(24)
            }
            days.append(lastIndex)
            candidateIndices = days
        } else {
            // Custom range or multi-week/month buckets: 5 evenly spaced ticks
            let steps = 4
            candidateIndices = (0...steps).map { step in
                Int((Double(lastIndex) * Double(step) / Double(steps)).rounded())
            }
        }
        var seen = Set<Int>()
        return candidateIndices.compactMap { idx in
            guard idx >= 0 && idx < count, seen.insert(idx).inserted else { return nil }
            return buckets[idx].label
        }
    }

    var body: some View {
        if buckets.allSatisfy({ $0.amountCents == 0 }) {
            Text("当前周期暂无趋势数据")
                .font(.caption)
                .foregroundStyle(.secondary)
                .frame(maxWidth: .infinity, minHeight: 150)
        } else {
            VStack(alignment: .leading, spacing: 8) {
                HStack(alignment: .firstTextBaseline) {
                    if let active = activeBucket {
                        Text("\(active.label) · \(CurrencyConverter.formatCents(active.amountCents, currencyCode: currencyCode, rates: rates))")
                            .font(.caption.weight(.semibold).monospacedDigit())
                            .foregroundStyle(barColor)
                    } else {
                        Text("滑动或点按柱条查看具体金额")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                    Spacer()
                    Text("峰值 \(CurrencyConverter.formatCents(peakAmountCents, currencyCode: currencyCode, rates: rates))")
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(.secondary)
                }

                Chart {
                    if let active = activeBucket {
                        RuleMark(x: .value("周期", active.label))
                            .foregroundStyle(barColor.opacity(0.25))
                            .lineStyle(StrokeStyle(lineWidth: 1, dash: [3, 3]))
                    }

                    ForEach(buckets) { bucket in
                        BarMark(
                            x: .value("周期", bucket.label),
                            y: .value("金额", Double(bucket.amountCents) / 100.0)
                        )
                        .foregroundStyle(barColor.gradient)
                        .opacity(activeBucket == nil || activeBucket?.id == bucket.id ? 1.0 : 0.35)
                        .cornerRadius(3)
                    }
                }
                .chartXSelection(value: $selectedLabel)
                .chartYAxis {
                    AxisMarks(position: .leading) { value in
                        AxisGridLine(stroke: StrokeStyle(lineWidth: 0.5, dash: [3, 3]))
                        AxisValueLabel {
                            if let yuan = value.as(Double.self) {
                                Text("\(currencySymbol)\(Int(yuan))")
                                    .font(.caption2.monospacedDigit())
                            }
                        }
                    }
                }
                .chartXAxis {
                    AxisMarks(values: xAxisTickLabels) { value in
                        AxisTick(stroke: StrokeStyle(lineWidth: 0.6))
                        AxisValueLabel {
                            if let label = value.as(String.self) {
                                Text(label)
                                    .font(.caption2.monospacedDigit())
                            }
                        }
                    }
                }
                .frame(height: 180)
            }
            .padding(.top, 4)
            .onChange(of: buckets) { _, _ in
                selectedLabel = nil
            }
        }
    }
}

// MARK: - Phase 4.2: Annual Calendar Heatmap (GitHub-style 52w × 7d)

struct AnnualHeatmapChartView: View {
    let data: AnnualHeatmapData
    let mode: TransactionType
    var currencyCode: String = CurrencyConverter.defaultCurrency
    var rates: [String: CurrencyRate] = [:]

    @State private var selectedCell: HeatmapDayCell?

    private var baseTint: Color {
        mode == .income ? SaifuTheme.incomeColor : SaifuTheme.expenseColor
    }

    private var weeks: [[HeatmapDayCell?]] {
        guard let first = data.cells.first else { return [] }
        let leadingEmpty = max(first.dayOfWeek - 1, 0)
        var slots: [HeatmapDayCell?] = Array(repeating: nil, count: leadingEmpty)
        slots.append(contentsOf: data.cells.map { Optional($0) })
        while slots.count % 7 != 0 {
            slots.append(nil)
        }
        var cols: [[HeatmapDayCell?]] = []
        var idx = 0
        while idx < slots.count {
            cols.append(Array(slots[idx..<min(idx + 7, slots.count)]))
            idx += 7
        }
        return cols
    }

    private var monthHeaderByWeek: [Int: String] {
        var result: [Int: String] = [:]
        var lastLabeledWeek = -3
        for (wIdx, col) in weeks.enumerated() {
            if let firstOfMonth = col.compactMap({ $0 }).first(where: { $0.dayOfMonth == 1 }) {
                if wIdx - lastLabeledWeek >= 3 || wIdx == 0 {
                    result[wIdx] = "\(firstOfMonth.month)月"
                    lastLabeledWeek = wIdx
                }
            }
        }
        return result
    }

    private func level(for cell: HeatmapDayCell) -> Int {
        mode == .income ? cell.incomeLevel : cell.expenseLevel
    }

    private func fillColor(for level: Int) -> Color {
        switch level {
        case 1: return baseTint.opacity(0.24)
        case 2: return baseTint.opacity(0.48)
        case 3: return baseTint.opacity(0.74)
        case 4...: return baseTint
        default: return SaifuTheme.subtleFill
        }
    }

    var body: some View {
        let cellSize: CGFloat = 11.5
        let spacing: CGFloat = 3
        let totalCents = mode == .income ? data.totalIncomeCents : data.totalExpenseCents
        let peakCents = mode == .income ? data.maxDailyIncomeCents : data.maxDailyExpenseCents

        VStack(alignment: .leading, spacing: 10) {
            // Top summary row
            HStack(spacing: 8) {
                heatmapMetric(title: "记账活跃", value: "\(data.activeDaysCount) 天", tint: .primary)
                Divider().frame(height: 24)
                heatmapMetric(
                    title: mode == .income ? "全年收入" : "全年支出",
                    value: CurrencyConverter.formatCents(totalCents, currencyCode: currencyCode, rates: rates),
                    tint: baseTint
                )
                Divider().frame(height: 24)
                heatmapMetric(
                    title: "单日峰值",
                    value: CurrencyConverter.formatCents(peakCents, currencyCode: currencyCode, rates: rates),
                    tint: .secondary
                )
            }
            .padding(.vertical, 2)

            // Selected day detail bar
            if let cell = selectedCell {
                HStack(spacing: 8) {
                    Text(cell.dateIso)
                        .font(.caption.weight(.semibold).monospacedDigit())
                    Text("支 \(CurrencyConverter.formatCents(cell.expenseCents, currencyCode: currencyCode, rates: rates))")
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(SaifuTheme.expenseColor)
                    if cell.incomeCents > 0 {
                        Text("收 \(CurrencyConverter.formatCents(cell.incomeCents, currencyCode: currencyCode, rates: rates))")
                            .font(.caption.monospacedDigit())
                            .foregroundStyle(SaifuTheme.incomeColor)
                    }
                    Spacer()
                    Text("\(cell.count) 笔")
                        .font(.caption2.monospacedDigit())
                        .foregroundStyle(.secondary)
                }
                .padding(.horizontal, 10)
                .padding(.vertical, 6)
                .background(baseTint.opacity(0.09), in: RoundedRectangle(cornerRadius: 8, style: .continuous))
            } else {
                Text("横向滑动浏览全年，点击任意色块查看当日明细")
                    .font(.caption2)
                    .foregroundStyle(.secondary)
            }

            // Grid: Weekday rail + Horizontally scrollable week columns
            HStack(alignment: .top, spacing: 6) {
                // Weekday legend column (offset down by month header height)
                VStack(spacing: spacing) {
                    Spacer().frame(height: 15)
                    ForEach(0..<7, id: \.self) { row in
                        let label: String = {
                            switch row {
                            case 0: return "一"
                            case 2: return "三"
                            case 4: return "五"
                            case 6: return "日"
                            default: return ""
                            }
                        }()
                        Text(label)
                            .font(.system(size: 9))
                            .foregroundStyle(.secondary)
                            .frame(width: 12, height: cellSize)
                    }
                }

                ScrollView(.horizontal, showsIndicators: false) {
                    let headers = monthHeaderByWeek
                    LazyHStack(alignment: .top, spacing: spacing) {
                        ForEach(Array(weeks.enumerated()), id: \.offset) { wIdx, weekCells in
                            VStack(alignment: .leading, spacing: spacing) {
                                Text(headers[wIdx] ?? "")
                                    .font(.system(size: 9))
                                    .foregroundStyle(.secondary)
                                    .lineLimit(1)
                                    .fixedSize(horizontal: true, vertical: false)
                                    .frame(width: cellSize, height: 15, alignment: .leading)

                                ForEach(0..<7, id: \.self) { row in
                                    if let cell = weekCells[row] {
                                        let isPicked = selectedCell?.dateIso == cell.dateIso
                                        RoundedRectangle(cornerRadius: 2.5, style: .continuous)
                                            .fill(fillColor(for: level(for: cell)))
                                            .frame(width: cellSize, height: cellSize)
                                            .overlay(
                                                RoundedRectangle(cornerRadius: 2.5, style: .continuous)
                                                    .strokeBorder(isPicked ? Color.primary : Color.clear, lineWidth: 1.2)
                                            )
                                            .onTapGesture {
                                                selectedCell = isPicked ? nil : cell
                                            }
                                    } else {
                                        Color.clear
                                            .frame(width: cellSize, height: cellSize)
                                    }
                                }
                            }
                        }
                    }
                    .padding(.trailing, 8)
                }
            }

            // Bottom quantile legend
            HStack(spacing: 4) {
                Spacer()
                Text("少")
                    .font(.caption2)
                    .foregroundStyle(.secondary)
                ForEach(0...4, id: \.self) { lvl in
                    RoundedRectangle(cornerRadius: 2, style: .continuous)
                        .fill(fillColor(for: lvl))
                        .frame(width: 10, height: 10)
                }
                Text("多")
                    .font(.caption2)
                    .foregroundStyle(.secondary)
            }
        }
        .padding(.vertical, 4)
        .onChange(of: data.year) { _, _ in
            selectedCell = nil
        }
    }

    private func heatmapMetric(title: String, value: String, tint: Color) -> some View {
        VStack(spacing: 2) {
            Text(title)
                .font(.caption2)
                .foregroundStyle(.secondary)
            Text(value)
                .font(.caption.weight(.semibold).monospacedDigit())
                .foregroundStyle(tint)
                .lineLimit(1)
                .minimumScaleFactor(0.75)
        }
        .frame(maxWidth: .infinity)
    }
}

// MARK: - Phase 4.2: Multi-Month Net Worth / Assets / Liabilities Trend Chart

struct NetWorthTrendChartView: View {
    let points: [NetWorthPoint]
    var currencyCode: String = CurrencyConverter.defaultCurrency
    var rates: [String: CurrencyRate] = [:]

    @State private var selectedLabel: String?
    @State private var showAssetsAndLiabilities: Bool = true

    private var currencySymbol: String {
        CurrencyConverter.symbol(for: currencyCode, rates: rates)
    }

    private var activePoint: NetWorthPoint? {
        if let selectedLabel, let match = points.first(where: { $0.label == selectedLabel }) {
            return match
        }
        return points.last
    }

    private var periodDeltaCents: Int64? {
        guard let first = points.first, let last = points.last, points.count >= 2 else { return nil }
        return last.netWorthCents - first.netWorthCents
    }

    private var xAxisTicks: [String] {
        let count = points.count
        guard count > 0 else { return [] }
        if count <= 6 {
            return points.map(\.label)
        }
        let last = count - 1
        let indices = [0, last / 3, (last * 2) / 3, last]
        var seen = Set<Int>()
        return indices.compactMap { idx in
            guard idx >= 0, idx < count, seen.insert(idx).inserted else { return nil }
            return points[idx].label
        }
    }

    var body: some View {
        if points.isEmpty {
            Text("暂无资产走势数据")
                .font(.caption)
                .foregroundStyle(.secondary)
                .frame(maxWidth: .infinity, minHeight: 150)
        } else {
            VStack(alignment: .leading, spacing: 10) {
                // Active month metrics strip
                if let pt = activePoint {
                    HStack(alignment: .firstTextBaseline) {
                        Text(selectedLabel == nil ? "最新月末（\(pt.key)）" : "选中月份（\(pt.key)）")
                            .font(.caption.weight(.medium))
                            .foregroundStyle(.secondary)
                        Spacer()
                        if let delta = periodDeltaCents {
                            let isUp = delta >= 0
                            Text("区间 \(CurrencyConverter.formatCents(delta, currencyCode: currencyCode, rates: rates, showPlus: true))")
                                .font(.caption2.weight(.semibold).monospacedDigit())
                                .padding(.horizontal, 7)
                                .padding(.vertical, 2)
                                .background((isUp ? SaifuTheme.incomeColor : SaifuTheme.expenseColor).opacity(0.13), in: Capsule())
                                .foregroundStyle(isUp ? SaifuTheme.incomeColor : SaifuTheme.expenseColor)
                        }
                    }

                    HStack(spacing: 8) {
                        nwPill(
                            title: "净资产",
                            cents: pt.netWorthCents,
                            color: SaifuTheme.brandPrimary
                        )
                        nwPill(
                            title: "总资产",
                            cents: pt.assetsCents,
                            color: SaifuTheme.incomeColor
                        )
                        nwPill(
                            title: "总负债",
                            cents: pt.liabilitiesCents,
                            color: SaifuTheme.expenseColor
                        )
                    }
                }

                Chart {
                    if let active = activePoint, selectedLabel != nil {
                        RuleMark(x: .value("月份", active.label))
                            .foregroundStyle(SaifuTheme.brandPrimary.opacity(0.25))
                            .lineStyle(StrokeStyle(lineWidth: 1, dash: [3, 3]))
                    }

                    ForEach(points) { pt in
                        AreaMark(
                            x: .value("月份", pt.label),
                            y: .value("金额", Double(pt.netWorthCents) / 100.0)
                        )
                        .interpolationMethod(.catmullRom)
                        .foregroundStyle(
                            LinearGradient(
                                colors: [SaifuTheme.brandPrimary.opacity(0.22), SaifuTheme.brandPrimary.opacity(0.01)],
                                startPoint: .top,
                                endPoint: .bottom
                            )
                        )

                        LineMark(
                            x: .value("月份", pt.label),
                            y: .value("金额", Double(pt.netWorthCents) / 100.0),
                            series: .value("指标", "净资产")
                        )
                        .interpolationMethod(.catmullRom)
                        .lineStyle(StrokeStyle(lineWidth: 2.5, lineCap: .round))
                        .foregroundStyle(SaifuTheme.brandPrimary)
                    }

                    if showAssetsAndLiabilities {
                        ForEach(points) { pt in
                            LineMark(
                                x: .value("月份", pt.label),
                                y: .value("金额", Double(pt.assetsCents) / 100.0),
                                series: .value("指标", "总资产")
                            )
                            .interpolationMethod(.catmullRom)
                            .lineStyle(StrokeStyle(lineWidth: 1.4, dash: [4, 3]))
                            .foregroundStyle(SaifuTheme.incomeColor.opacity(0.75))

                            if points.contains(where: { $0.liabilitiesCents > 0 }) {
                                LineMark(
                                    x: .value("月份", pt.label),
                                    y: .value("金额", Double(pt.liabilitiesCents) / 100.0),
                                    series: .value("指标", "总负债")
                                )
                                .interpolationMethod(.catmullRom)
                                .lineStyle(StrokeStyle(lineWidth: 1.4, dash: [2, 3]))
                                .foregroundStyle(SaifuTheme.expenseColor.opacity(0.75))
                            }
                        }
                    }

                    if let active = activePoint {
                        PointMark(
                            x: .value("月份", active.label),
                            y: .value("金额", Double(active.netWorthCents) / 100.0)
                        )
                        .foregroundStyle(SaifuTheme.brandPrimary)
                        .symbolSize(46)
                    }
                }
                .chartXSelection(value: $selectedLabel)
                .chartYAxis {
                    AxisMarks(position: .leading) { value in
                        AxisGridLine(stroke: StrokeStyle(lineWidth: 0.5, dash: [3, 3]))
                        AxisValueLabel {
                            if let yuan = value.as(Double.self) {
                                Text(compactAxisAmount(yuan))
                                    .font(.caption2.monospacedDigit())
                            }
                        }
                    }
                }
                .chartXAxis {
                    AxisMarks(values: xAxisTicks) { value in
                        AxisTick(stroke: StrokeStyle(lineWidth: 0.6))
                        AxisValueLabel {
                            if let label = value.as(String.self) {
                                Text(label)
                                    .font(.caption2.monospacedDigit())
                            }
                        }
                    }
                }
                .frame(height: 190)

                HStack(spacing: 12) {
                    legendDot(color: SaifuTheme.brandPrimary, label: "净资产", dashed: false)
                    if showAssetsAndLiabilities {
                        legendDot(color: SaifuTheme.incomeColor, label: "总资产", dashed: true)
                        legendDot(color: SaifuTheme.expenseColor, label: "总负债", dashed: true)
                    }
                    Spacer()
                    Button(showAssetsAndLiabilities ? "仅看净值" : "叠加资产/负债") {
                        showAssetsAndLiabilities.toggle()
                    }
                    .font(.caption2.weight(.medium))
                    .buttonStyle(.plain)
                    .foregroundStyle(SaifuTheme.brandPrimary)
                }
            }
            .padding(.vertical, 4)
            .onChange(of: points) { _, _ in
                selectedLabel = nil
            }
        }
    }

    private func nwPill(title: String, cents: Int64, color: Color) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title)
                .font(.caption2)
                .foregroundStyle(.secondary)
            Text(CurrencyConverter.formatCents(cents, currencyCode: currencyCode, rates: rates))
                .font(.caption.weight(.semibold).monospacedDigit())
                .foregroundStyle(color)
                .lineLimit(1)
                .minimumScaleFactor(0.7)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 8)
        .padding(.vertical, 6)
        .background(color.opacity(0.08), in: RoundedRectangle(cornerRadius: 8, style: .continuous))
    }

    private func legendDot(color: Color, label: String, dashed: Bool) -> some View {
        HStack(spacing: 4) {
            if dashed {
                Rectangle()
                    .fill(color.opacity(0.75))
                    .frame(width: 10, height: 2)
            } else {
                Circle()
                    .fill(color)
                    .frame(width: 7, height: 7)
            }
            Text(label)
                .font(.caption2)
                .foregroundStyle(.secondary)
        }
    }

    private func compactAxisAmount(_ yuan: Double) -> String {
        let absVal = abs(yuan)
        let sign = yuan < 0 ? "-" : ""
        if absVal >= 10_000 {
            return String(format: "%@%@%.1f万", sign, currencySymbol, absVal / 10_000.0)
        }
        return "\(sign)\(currencySymbol)\(Int(absVal.rounded()))"
    }
}

// MARK: - Phase 4.2: Cash Flow Sankey Diagram (3-Column Cubic Bézier Ribbons)

struct CashFlowSankeyChartView: View {
    let data: CashFlowSankeyData
    var currencyCode: String = CurrencyConverter.defaultCurrency
    var rates: [String: CurrencyRate] = [:]

    @State private var selectedNodeId: String?

    private var leftNodes: [SankeyNode] {
        data.nodes.filter { $0.column == 0 }
    }

    private var centerNode: SankeyNode? {
        data.nodes.first(where: { $0.column == 1 })
    }

    private var rightNodes: [SankeyNode] {
        data.nodes.filter { $0.column == 2 }
    }

    private var diagramHeight: CGFloat {
        let maxCount = max(leftNodes.count, rightNodes.count, 1)
        return max(220, CGFloat(maxCount) * 38 + 24)
    }

    private var selectedNode: SankeyNode? {
        guard let selectedNodeId else { return nil }
        return data.nodes.first(where: { $0.id == selectedNodeId })
    }

    var body: some View {
        if data.nodes.isEmpty || data.links.isEmpty {
            Text("当前周期暂无足够收支流向数据")
                .font(.caption)
                .foregroundStyle(.secondary)
                .frame(maxWidth: .infinity, minHeight: 130)
        } else {
            VStack(alignment: .leading, spacing: 10) {
                // Summary Strip
                HStack(spacing: 8) {
                    sankeySummaryItem(
                        title: "本期流入",
                        cents: data.totalIncomeCents,
                        color: SaifuTheme.incomeColor
                    )
                    Divider().frame(height: 24)
                    sankeySummaryItem(
                        title: "本期流出",
                        cents: data.totalExpenseCents,
                        color: SaifuTheme.expenseColor
                    )
                    Divider().frame(height: 24)
                    sankeySummaryItem(
                        title: "净结余",
                        cents: data.netSurplusCents,
                        color: data.netSurplusCents >= 0 ? SaifuTheme.brandPrimary : SaifuTheme.warningColor,
                        showPlus: true
                    )
                }

                if let node = selectedNode {
                    let pool = max(centerNode?.amountCents ?? 1, 1)
                    let pct = Double(node.amountCents) / Double(pool) * 100.0
                    HStack(spacing: 8) {
                        Circle()
                            .fill(Color(hex: node.colorHex))
                            .frame(width: 8, height: 8)
                        Text(node.label)
                            .font(.caption.weight(.semibold))
                        Text(CurrencyConverter.formatCents(node.amountCents, currencyCode: currencyCode, rates: rates))
                            .font(.caption.monospacedDigit())
                            .foregroundStyle(.primary)
                        Text(String(format: "占资金池 %.1f%%", pct))
                            .font(.caption2.monospacedDigit())
                            .foregroundStyle(.secondary)
                        Spacer()
                        Button("重置") {
                            selectedNodeId = nil
                        }
                        .font(.caption2)
                        .buttonStyle(.plain)
                        .foregroundStyle(SaifuTheme.brandPrimary)
                    }
                    .padding(.horizontal, 10)
                    .padding(.vertical, 6)
                    .background(Color(hex: node.colorHex).opacity(0.11), in: RoundedRectangle(cornerRadius: 8, style: .continuous))
                } else {
                    Text("左侧为资金来源，中间为总资金池，右侧为支出流向与结余（点按节点可高亮流向）")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                }

                GeometryReader { proxy in
                    let layout = computeLayout(size: proxy.size)
                    ZStack(alignment: .topLeading) {
                        Canvas { context, _ in
                            // 1. Draw cubic Bézier ribbons
                            for ribbon in layout.ribbons {
                                let isHighlighted: Bool = {
                                    guard let sel = selectedNodeId else { return true }
                                    return ribbon.fromId == sel || ribbon.toId == sel
                                }()
                                let alpha: Double = selectedNodeId == nil ? 0.32 : (isHighlighted ? 0.62 : 0.08)

                                var path = Path()
                                let midX = (ribbon.startX + ribbon.endX) * 0.5
                                path.move(to: CGPoint(x: ribbon.startX, y: ribbon.startTopY))
                                path.addCurve(
                                    to: CGPoint(x: ribbon.endX, y: ribbon.endTopY),
                                    control1: CGPoint(x: midX, y: ribbon.startTopY),
                                    control2: CGPoint(x: midX, y: ribbon.endTopY)
                                )
                                path.addLine(to: CGPoint(x: ribbon.endX, y: ribbon.endBottomY))
                                path.addCurve(
                                    to: CGPoint(x: ribbon.startX, y: ribbon.startBottomY),
                                    control1: CGPoint(x: midX, y: ribbon.endBottomY),
                                    control2: CGPoint(x: midX, y: ribbon.startBottomY)
                                )
                                path.closeSubpath()

                                context.fill(path, with: .color(Color(hex: ribbon.colorHex).opacity(alpha)))
                            }

                            // 2. Draw column node bars
                            for placed in layout.nodes {
                                let isDimmed = selectedNodeId != nil && selectedNodeId != placed.node.id
                                    && !data.links.contains(where: {
                                        ($0.fromId == selectedNodeId && $0.toId == placed.node.id)
                                            || ($0.toId == selectedNodeId && $0.fromId == placed.node.id)
                                    })
                                let rectPath = Path(roundedRect: placed.rect, cornerRadius: 3.5)
                                context.fill(
                                    rectPath,
                                    with: .color(Color(hex: placed.node.colorHex).opacity(isDimmed ? 0.30 : 0.95))
                                )
                            }
                        }

                        // 3. Crisp text labels & tap targets
                        ForEach(layout.nodes, id: \.node.id) { placed in
                            let node = placed.node
                            let formatted = compactSankeyAmount(node.amountCents)
                            let isSelected = selectedNodeId == node.id

                            Group {
                                if node.column == 0 {
                                    VStack(alignment: .leading, spacing: 1) {
                                        Text(node.label)
                                            .font(.system(size: 10, weight: isSelected ? .bold : .medium))
                                            .lineLimit(1)
                                        Text(formatted)
                                            .font(.system(size: 9).monospacedDigit())
                                            .foregroundStyle(.secondary)
                                            .lineLimit(1)
                                    }
                                    .frame(width: max(proxy.size.width * 0.33, 72), alignment: .leading)
                                    .position(
                                        x: placed.rect.maxX + 6 + max(proxy.size.width * 0.33, 72) / 2,
                                        y: placed.rect.midY
                                    )
                                } else if node.column == 2 {
                                    VStack(alignment: .trailing, spacing: 1) {
                                        Text(node.label)
                                            .font(.system(size: 10, weight: isSelected ? .bold : .medium))
                                            .lineLimit(1)
                                        Text(formatted)
                                            .font(.system(size: 9).monospacedDigit())
                                            .foregroundStyle(.secondary)
                                            .lineLimit(1)
                                    }
                                    .frame(width: max(proxy.size.width * 0.33, 72), alignment: .trailing)
                                    .position(
                                        x: placed.rect.minX - 6 - max(proxy.size.width * 0.33, 72) / 2,
                                        y: placed.rect.midY
                                    )
                                } else {
                                    Text(node.label)
                                        .font(.system(size: 10, weight: .semibold))
                                        .foregroundStyle(.secondary)
                                        .position(x: placed.rect.midX, y: max(placed.rect.minY - 10, 8))
                                }
                            }
                            .contentShape(Rectangle())
                            .onTapGesture {
                                selectedNodeId = (selectedNodeId == node.id) ? nil : node.id
                            }

                            // Direct tap hitbox on the node bar itself
                            Color.clear
                                .contentShape(Rectangle())
                                .frame(width: max(placed.rect.width + 18, 28), height: max(placed.rect.height, 22))
                                .position(x: placed.rect.midX, y: placed.rect.midY)
                                .onTapGesture {
                                    selectedNodeId = (selectedNodeId == node.id) ? nil : node.id
                                }
                        }
                    }
                }
                .frame(height: diagramHeight)
            }
            .padding(.vertical, 4)
            .onChange(of: data) { _, _ in
                selectedNodeId = nil
            }
        }
    }

    private struct PlacedNode {
        let node: SankeyNode
        let rect: CGRect
    }

    private struct RibbonGeometry {
        let fromId: String
        let toId: String
        let colorHex: String
        let startX: CGFloat
        let startTopY: CGFloat
        let startBottomY: CGFloat
        let endX: CGFloat
        let endTopY: CGFloat
        let endBottomY: CGFloat
    }

    private struct SankeyLayout {
        let nodes: [PlacedNode]
        let ribbons: [RibbonGeometry]
    }

    private func computeLayout(size: CGSize) -> SankeyLayout {
        let barW: CGFloat = 10
        let topPad: CGFloat = 20
        let bottomPad: CGFloat = 8
        let usableH = max(size.height - topPad - bottomPad, 60)
        let gap: CGFloat = 8

        func placeColumn(_ colNodes: [SankeyNode], x: CGFloat) -> [PlacedNode] {
            guard !colNodes.isEmpty else { return [] }
            let totalGap = gap * CGFloat(max(colNodes.count - 1, 0))
            let netH = max(usableH - totalGap, CGFloat(colNodes.count) * 14)
            let sumAmt = max(colNodes.reduce(Int64(0)) { $0 + $1.amountCents }, 1)

            // Proportional heights with a floor so small categories remain readable, then normalized to fit netH
            let minH: CGFloat = 16
            let rawHeights = colNodes.map { max(CGFloat($0.amountCents) / CGFloat(sumAmt) * netH, minH) }
            let rawSum = max(rawHeights.reduce(0, +), 1)
            let scale = netH / rawSum

            var y = topPad
            var placed: [PlacedNode] = []
            for (i, node) in colNodes.enumerated() {
                let h = rawHeights[i] * scale
                placed.append(PlacedNode(node: node, rect: CGRect(x: x, y: y, width: barW, height: h)))
                y += h + gap
            }
            return placed
        }

        let leftPlaced = placeColumn(leftNodes, x: 0)
        let centerPlaced = centerNode.map {
            [PlacedNode(node: $0, rect: CGRect(x: (size.width - barW) / 2, y: topPad, width: barW, height: usableH))]
        } ?? []
        let rightPlaced = placeColumn(rightNodes, x: max(size.width - barW, barW))

        let allPlaced = leftPlaced + centerPlaced + rightPlaced
        let rectById = Dictionary(uniqueKeysWithValues: allPlaced.map { ($0.node.id, $0.rect) })
        let nodeById = Dictionary(uniqueKeysWithValues: allPlaced.map { ($0.node.id, $0.node) })

        var outCursor: [String: CGFloat] = Dictionary(uniqueKeysWithValues: allPlaced.map { ($0.node.id, $0.rect.minY) })
        var inCursor: [String: CGFloat] = Dictionary(uniqueKeysWithValues: allPlaced.map { ($0.node.id, $0.rect.minY) })

        var outTotalByNode: [String: Int64] = [:]
        var inTotalByNode: [String: Int64] = [:]
        for link in data.links {
            outTotalByNode[link.fromId, default: 0] += link.amountCents
            inTotalByNode[link.toId, default: 0] += link.amountCents
        }

        var ribbons: [RibbonGeometry] = []
        for link in data.links {
            guard let fromRect = rectById[link.fromId],
                  let toRect = rectById[link.toId] else { continue }
            let fromDenom = max(outTotalByNode[link.fromId] ?? nodeById[link.fromId]?.amountCents ?? 1, 1)
            let toDenom = max(inTotalByNode[link.toId] ?? nodeById[link.toId]?.amountCents ?? 1, 1)

            let startH = fromRect.height * (CGFloat(link.amountCents) / CGFloat(fromDenom))
            let endH = toRect.height * (CGFloat(link.amountCents) / CGFloat(toDenom))

            let sy = outCursor[link.fromId] ?? fromRect.minY
            let ty = inCursor[link.toId] ?? toRect.minY
            outCursor[link.fromId] = sy + startH
            inCursor[link.toId] = ty + endH

            ribbons.append(
                RibbonGeometry(
                    fromId: link.fromId,
                    toId: link.toId,
                    colorHex: link.colorHex,
                    startX: fromRect.maxX,
                    startTopY: sy,
                    startBottomY: sy + startH,
                    endX: toRect.minX,
                    endTopY: ty,
                    endBottomY: ty + endH
                )
            )
        }

        return SankeyLayout(nodes: allPlaced, ribbons: ribbons)
    }

    private func sankeySummaryItem(title: String, cents: Int64, color: Color, showPlus: Bool = false) -> some View {
        VStack(spacing: 2) {
            Text(title)
                .font(.caption2)
                .foregroundStyle(.secondary)
            Text(CurrencyConverter.formatCents(cents, currencyCode: currencyCode, rates: rates, showPlus: showPlus))
                .font(.caption.weight(.semibold).monospacedDigit())
                .foregroundStyle(color)
                .lineLimit(1)
                .minimumScaleFactor(0.75)
        }
        .frame(maxWidth: .infinity)
    }

    private func compactSankeyAmount(_ cents: Int64) -> String {
        let yuan = Double(cents) / 100.0
        let sym = CurrencyConverter.symbol(for: currencyCode, rates: rates)
        if abs(yuan) >= 10_000 {
            return String(format: "%@%.1f万", sym, yuan / 10_000.0)
        }
        return CurrencyConverter.formatCents(cents, currencyCode: currencyCode, rates: rates)
    }
}
