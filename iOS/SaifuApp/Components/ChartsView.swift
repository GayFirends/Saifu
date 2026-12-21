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
        } else {
            // Monthly view (28–31 days): 1日, 5日, 10日, 15日, 20日, (25日), 月末
            var days = [0, 4, 9, 14, 19]
            if lastIndex - 24 >= 4 {
                days.append(24)
            }
            days.append(lastIndex)
            candidateIndices = days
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
