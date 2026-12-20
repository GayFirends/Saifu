import SwiftUI
import SaifuCore

struct StatisticsView: View {
    @Environment(SaifuAppState.self) private var appState

    enum PeriodScope: String, CaseIterable {
        case month = "按月"
        case year = "按年"
    }

    @State private var scope: PeriodScope = .month
    @State private var txType: TransactionType = .expense
    @State private var selectedMonth: YearMonthKey = YearMonthKey.from(date: Date())

    private var report: StatisticsReport {
        switch scope {
        case .month:
            return LedgerAnalytics.buildMonthlyStatistics(
                yearMonth: selectedMonth,
                type: txType,
                transactions: appState.transactions(in: selectedMonth),
                categories: appState.allCategories
            )
        case .year:
            return LedgerAnalytics.buildYearlyStatistics(
                year: selectedMonth.year,
                type: txType,
                transactions: appState.transactions(inYear: selectedMonth.year),
                categories: appState.allCategories
            )
        }
    }

    private var accentColor: Color {
        txType == .expense ? SaifuTheme.expenseColor : SaifuTheme.incomeColor
    }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    HStack {
                        Picker("周期", selection: $scope) {
                            ForEach(PeriodScope.allCases, id: \.self) { s in
                                Text(s.rawValue).tag(s)
                            }
                        }
                        .pickerStyle(.segmented)

                        Picker("类型", selection: $txType) {
                            Text("支出").tag(TransactionType.expense)
                            Text("收入").tag(TransactionType.income)
                        }
                        .pickerStyle(.segmented)
                    }

                    HStack {
                        Button {
                            selectedMonth = scope == .month
                                ? selectedMonth.addingMonths(-1)
                                : YearMonthKey(year: selectedMonth.year - 1, month: selectedMonth.month)
                        } label: {
                            Image(systemName: "chevron.left").padding(6)
                        }
                        .buttonStyle(.plain)

                        Spacer()
                        Text(scope == .month ? selectedMonth.displayTitle : "\(selectedMonth.year)年")
                            .font(.headline)
                        Spacer()

                        Button {
                            selectedMonth = scope == .month
                                ? selectedMonth.addingMonths(1)
                                : YearMonthKey(year: selectedMonth.year + 1, month: selectedMonth.month)
                        } label: {
                            Image(systemName: "chevron.right").padding(6)
                        }
                        .buttonStyle(.plain)
                    }
                }

                Section("分类占比") {
                    HStack {
                        Spacer()
                        DonutChartView(
                            stats: report.categoryStats,
                            totalCents: report.totalAmountCents,
                            centerTitle: txType == .expense ? "总支出" : "总收入"
                        )
                        Spacer()
                    }
                    .padding(.vertical, 8)
                }

                Section("趋势柱状图") {
                    TrendBarChartView(buckets: report.trendBuckets, barColor: accentColor)
                        .padding(.vertical, 6)
                }

                Section("分类排行（共 \(report.transactionCount) 笔）") {
                    if report.categoryStats.isEmpty {
                        Text("暂无统计数据").foregroundStyle(.secondary)
                    } else {
                        ForEach(report.categoryStats) { stat in
                            HStack(spacing: 12) {
                                Image(systemName: SaifuTheme.sfSymbol(for: stat.iconKey))
                                    .foregroundStyle(.white)
                                    .frame(width: 32, height: 32)
                                    .background(Color(hex: stat.colorHex))
                                    .clipShape(Circle())

                                VStack(alignment: .leading, spacing: 4) {
                                    HStack {
                                        Text(stat.categoryName).font(.body.weight(.medium))
                                        Text(String(format: "%.1f%%", stat.percentage * 100))
                                            .font(.caption)
                                            .foregroundStyle(.secondary)
                                    }
                                    ProgressView(value: stat.percentage)
                                        .tint(Color(hex: stat.colorHex))
                                }

                                Spacer()
                                Text(MoneyFormatter.formatCents(stat.amountCents))
                                    .font(.subheadline.weight(.semibold).monospacedDigit())
                            }
                        }
                    }
                }
            }
            .listStyle(.insetGrouped)
            .navigationTitle("统计")
        }
    }
}
