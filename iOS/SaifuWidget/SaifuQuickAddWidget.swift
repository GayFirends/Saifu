import WidgetKit
import SwiftUI
import SaifuCore

struct SaifuWidgetEntry: TimelineEntry {
    let date: Date
    let snapshot: WidgetLedgerSnapshot
}

struct SaifuWidgetProvider: TimelineProvider {
    func placeholder(in context: Context) -> SaifuWidgetEntry {
        SaifuWidgetEntry(
            date: Date(),
            snapshot: WidgetLedgerSnapshot(
                ledgerName: "日常账本",
                baseCurrencyCode: "CNY",
                currencySymbol: "¥",
                monthTitle: YearMonthKey.from(date: Date()).displayTitle,
                monthlyExpenseCents: 248_600,
                monthlyIncomeCents: 850_000,
                monthlyBalanceCents: 601_400,
                pendingReimbursementCount: 1,
                updatedAtEpochMs: Int64(Date().timeIntervalSince1970 * 1000)
            )
        )
    }

    func getSnapshot(in context: Context, completion: @escaping (SaifuWidgetEntry) -> Void) {
        if context.isPreview {
            completion(placeholder(in: context))
        } else {
            completion(SaifuWidgetEntry(date: Date(), snapshot: WidgetSnapshotBridge.read()))
        }
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<SaifuWidgetEntry>) -> Void) {
        let now = Date()
        let entry = SaifuWidgetEntry(date: now, snapshot: WidgetSnapshotBridge.read())
        let nextRefresh = Calendar.current.date(byAdding: .minute, value: 30, to: now) ?? now.addingTimeInterval(1800)
        completion(Timeline(entries: [entry], policy: .after(nextRefresh)))
    }
}

struct SaifuQuickAddWidget: Widget {
    let kind: String = "SaifuQuickAddWidget"

    private var supportedWidgetFamilies: [WidgetFamily] {
        #if os(iOS)
        return [.systemSmall, .systemMedium, .accessoryRectangular, .accessoryCircular]
        #else
        return [.systemSmall, .systemMedium]
        #endif
    }

    var body: some WidgetConfiguration {
        StaticConfiguration(kind: kind, provider: SaifuWidgetProvider()) { entry in
            SaifuWidgetEntryView(entry: entry)
        }
        .configurationDisplayName("财簿速记")
        .description("一瞥本月收支结余，一键跳转记支出、记收入或转账。")
        .supportedFamilies(supportedWidgetFamilies)
    }
}

private struct SaifuWidgetEntryView: View {
    @Environment(\.widgetFamily) private var family
    let entry: SaifuWidgetEntry

    private static let brandTeal = Color(red: 13.0 / 255.0, green: 122.0 / 255.0, blue: 111.0 / 255.0)
    private static let expenseRose = Color(red: 217.0 / 255.0, green: 48.0 / 255.0, blue: 79.0 / 255.0)
    private static let incomeGreen = Color(red: 14.0 / 255.0, green: 138.0 / 255.0, blue: 95.0 / 255.0)
    private static let transferBlue = Color(red: 37.0 / 255.0, green: 99.0 / 255.0, blue: 235.0 / 255.0)

    private func formatAmount(_ cents: Int64) -> String {
        let rate = CurrencyRate(
            currencyCode: entry.snapshot.baseCurrencyCode,
            displayName: entry.snapshot.baseCurrencyCode,
            symbol: entry.snapshot.currencySymbol,
            rateToCny: 1.0
        )
        return CurrencyConverter.formatCents(
            cents,
            currencyCode: entry.snapshot.baseCurrencyCode,
            rates: [entry.snapshot.baseCurrencyCode.uppercased(): rate]
        )
    }

    var body: some View {
        switch family {
        case .systemSmall:
            smallView
        case .systemMedium:
            mediumView
        #if os(iOS)
        case .accessoryRectangular:
            accessoryRectangularView
        case .accessoryCircular:
            accessoryCircularView
        #endif
        default:
            smallView
        }
    }

    private var smallView: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text(entry.snapshot.ledgerName)
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(Self.brandTeal)
                    .lineLimit(1)
                Spacer()
                Text(entry.snapshot.monthTitle.isEmpty ? "本月" : entry.snapshot.monthTitle)
                    .font(.caption2)
                    .foregroundStyle(.secondary)
            }

            Spacer(minLength: 2)

            Text("本月净支出")
                .font(.caption2)
                .foregroundStyle(.secondary)
            Text(formatAmount(entry.snapshot.monthlyExpenseCents))
                .font(.title3.weight(.bold).monospacedDigit())
                .foregroundStyle(Self.expenseRose)
                .minimumScaleFactor(0.65)
                .lineLimit(1)

            Text("结余 \(formatAmount(entry.snapshot.monthlyBalanceCents))")
                .font(.caption2.monospacedDigit())
                .foregroundStyle(.secondary)
                .lineLimit(1)

            Spacer(minLength: 2)

            HStack(spacing: 4) {
                Image(systemName: "plus.circle.fill")
                    .font(.caption)
                Text("快速记一笔")
                    .font(.caption2.weight(.semibold))
            }
            .foregroundStyle(.white)
            .padding(.horizontal, 10)
            .padding(.vertical, 5)
            .background(Self.brandTeal, in: Capsule())
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        .widgetURL(URL(string: "saifu://quick-add?type=expense"))
        .containerBackground(for: .widget) {
            Color(.clear)
        }
    }

    private var mediumView: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 6) {
                Image(systemName: "book.closed.fill")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(Self.brandTeal)
                Text(entry.snapshot.ledgerName)
                    .font(.subheadline.weight(.semibold))
                    .lineLimit(1)
                Text("·")
                    .foregroundStyle(.tertiary)
                Text(entry.snapshot.monthTitle.isEmpty ? "本月" : entry.snapshot.monthTitle)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                Spacer()
                if entry.snapshot.pendingReimbursementCount > 0 {
                    Text("待报销 \(entry.snapshot.pendingReimbursementCount)")
                        .font(.caption2.weight(.semibold))
                        .padding(.horizontal, 7)
                        .padding(.vertical, 2)
                        .background(Color.orange.opacity(0.16), in: Capsule())
                        .foregroundStyle(.orange)
                }
            }

            HStack(spacing: 8) {
                kpiColumn(title: "本月支出", value: formatAmount(entry.snapshot.monthlyExpenseCents), color: Self.expenseRose)
                kpiColumn(title: "本月收入", value: formatAmount(entry.snapshot.monthlyIncomeCents), color: Self.incomeGreen)
                kpiColumn(title: "本月结余", value: formatAmount(entry.snapshot.monthlyBalanceCents), color: .primary)
            }

            HStack(spacing: 8) {
                quickActionLink(title: "记支出", systemImage: "minus.circle.fill", tint: Self.expenseRose, url: "saifu://quick-add?type=expense")
                quickActionLink(title: "记收入", systemImage: "plus.circle.fill", tint: Self.incomeGreen, url: "saifu://quick-add?type=income")
                quickActionLink(title: "转账", systemImage: "arrow.left.arrow.right.circle.fill", tint: Self.transferBlue, url: "saifu://quick-add?type=transfer")
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        .containerBackground(for: .widget) {
            Color(.clear)
        }
    }

    private func kpiColumn(title: String, value: String, color: Color) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title)
                .font(.caption2)
                .foregroundStyle(.secondary)
            Text(value)
                .font(.subheadline.weight(.bold).monospacedDigit())
                .foregroundStyle(color)
                .minimumScaleFactor(0.65)
                .lineLimit(1)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func quickActionLink(title: String, systemImage: String, tint: Color, url: String) -> some View {
        Link(destination: URL(string: url)!) {
            HStack(spacing: 4) {
                Image(systemName: systemImage)
                    .font(.caption)
                Text(title)
                    .font(.caption.weight(.semibold))
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 7)
            .background(tint.opacity(0.14), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            .foregroundStyle(tint)
        }
    }

    #if os(iOS)
    private var accessoryRectangularView: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text("财簿 · \(entry.snapshot.ledgerName)")
                .font(.caption2.weight(.semibold))
                .lineLimit(1)
            Text("支 \(formatAmount(entry.snapshot.monthlyExpenseCents))")
                .font(.headline.weight(.bold).monospacedDigit())
                .minimumScaleFactor(0.7)
                .lineLimit(1)
            Text("余 \(formatAmount(entry.snapshot.monthlyBalanceCents))")
                .font(.caption2.monospacedDigit())
                .foregroundStyle(.secondary)
                .lineLimit(1)
        }
        .widgetURL(URL(string: "saifu://quick-add?type=expense"))
        .containerBackground(for: .widget) {
            Color.clear
        }
    }

    private var accessoryCircularView: some View {
        ZStack {
            AccessoryWidgetBackground()
            VStack(spacing: 1) {
                Image(systemName: "plus.circle.fill")
                    .font(.title3)
                Text("记账")
                    .font(.system(size: 10, weight: .semibold))
            }
        }
        .widgetURL(URL(string: "saifu://quick-add?type=expense"))
        .containerBackground(for: .widget) {
            Color.clear
        }
    }
    #endif
}
