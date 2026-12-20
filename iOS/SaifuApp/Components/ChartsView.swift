import SwiftUI
import SaifuCore

struct DonutChartView: View {
    let stats: [CategoryStat]
    let totalCents: Int64
    let centerTitle: String

    var body: some View {
        ZStack {
            if stats.isEmpty || totalCents <= 0 {
                Circle()
                    .stroke(Color(.systemGray5), lineWidth: 24)
            } else {
                ForEach(Array(slices.enumerated()), id: \.offset) { _, slice in
                    Circle()
                        .trim(from: slice.start, to: slice.end)
                        .stroke(
                            Color(hex: slice.stat.colorHex),
                            style: StrokeStyle(lineWidth: 24, lineCap: .butt)
                        )
                        .rotationEffect(.degrees(-90))
                }
            }

            VStack(spacing: 4) {
                Text(centerTitle)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                Text(MoneyFormatter.formatCents(totalCents))
                    .font(.headline.monospacedDigit())
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
            }
            .padding(.horizontal, 28)
        }
        .frame(width: 176, height: 176)
    }

    private var slices: [(stat: CategoryStat, start: CGFloat, end: CGFloat)] {
        var result: [(CategoryStat, CGFloat, CGFloat)] = []
        var current: CGFloat = 0
        for stat in stats {
            let span = CGFloat(stat.percentage)
            let end = min(current + span, 1.0)
            result.append((stat, current, end))
            current = end
        }
        return result
    }
}

struct TrendBarChartView: View {
    let buckets: [TrendBucket]
    let barColor: Color

    private var maxAmount: Int64 {
        max(buckets.map(\.amountCents).max() ?? 1, 1)
    }

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(alignment: .bottom, spacing: 8) {
                ForEach(buckets) { bucket in
                    VStack(spacing: 4) {
                        Spacer(minLength: 0)
                        let height = max(4, CGFloat(bucket.amountCents) / CGFloat(maxAmount) * 100)
                        RoundedRectangle(cornerRadius: 4)
                            .fill(bucket.amountCents > 0 ? barColor : Color(.systemGray5))
                            .frame(width: buckets.count <= 12 ? 20 : 10, height: height)
                        Text(bucket.label)
                            .font(.system(size: 10))
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                    }
                }
            }
            .frame(height: 130)
            .padding(.horizontal, 4)
        }
    }
}
