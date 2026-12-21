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
    @State private var groupByParentCategory: Bool = true

    private var report: StatisticsReport {
        switch scope {
        case .month:
            return LedgerAnalytics.buildMonthlyStatistics(
                yearMonth: selectedMonth,
                type: txType,
                transactions: appState.transactions(in: selectedMonth),
                categories: appState.allCategories,
                groupByParentCategory: groupByParentCategory,
                baseCurrencyCode: appState.baseCurrencyCode,
                rates: appState.currencyRateMap
            )
        case .year:
            return LedgerAnalytics.buildYearlyStatistics(
                year: selectedMonth.year,
                type: txType,
                transactions: appState.transactions(inYear: selectedMonth.year),
                categories: appState.allCategories,
                groupByParentCategory: groupByParentCategory,
                baseCurrencyCode: appState.baseCurrencyCode,
                rates: appState.currencyRateMap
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
                    VStack(spacing: 12) {
                        HStack(spacing: 10) {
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

                        Picker("分类层级", selection: $groupByParentCategory) {
                            Text("一级分类汇总").tag(true)
                            Text("二级分类明细").tag(false)
                        }
                        .pickerStyle(.segmented)

                        HStack {
                            Button {
                                selectedMonth = scope == .month
                                    ? selectedMonth.addingMonths(-1)
                                    : YearMonthKey(year: selectedMonth.year - 1, month: selectedMonth.month)
                            } label: {
                                Image(systemName: "chevron.left")
                                    .font(.subheadline.weight(.semibold))
                                    .frame(width: 28, height: 28)
                                    .background(SaifuTheme.subtleFill)
                                    .clipShape(Circle())
                            }
                            .buttonStyle(.plain)

                            Spacer()
                            VStack(spacing: 2) {
                                Text(scope == .month ? selectedMonth.displayTitle : "\(selectedMonth.year)年")
                                    .font(.headline)
                                Text(scope == .month
                                     ? "日均 \(appState.formatBaseCents(report.averageCents))"
                                     : "月均 \(appState.formatBaseCents(report.averageCents))")
                                    .font(.caption.monospacedDigit())
                                    .foregroundStyle(.secondary)
                            }
                            Spacer()

                            Button {
                                selectedMonth = scope == .month
                                    ? selectedMonth.addingMonths(1)
                                    : YearMonthKey(year: selectedMonth.year + 1, month: selectedMonth.month)
                            } label: {
                                Image(systemName: "chevron.right")
                                    .font(.subheadline.weight(.semibold))
                                    .frame(width: 28, height: 28)
                                    .background(SaifuTheme.subtleFill)
                                    .clipShape(Circle())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.vertical, 4)
                }

                Section(groupByParentCategory ? "分类占比（一级汇总）" : "分类占比（二级明细）") {
                    DonutChartView(
                        stats: report.categoryStats,
                        totalCents: report.totalAmountCents,
                        centerTitle: txType == .expense ? "总支出" : "总收入",
                        currencyCode: appState.baseCurrencyCode,
                        rates: appState.currencyRateMap
                    )
                }

                Section(scope == .month ? "每日趋势" : "每月趋势") {
                    TrendBarChartView(
                        buckets: report.trendBuckets,
                        barColor: accentColor,
                        currencyCode: appState.baseCurrencyCode,
                        rates: appState.currencyRateMap
                    )
                }

                Section("分类排行（共 \(report.transactionCount) 笔）") {
                    if report.categoryStats.isEmpty {
                        ContentUnavailableView {
                            Label("暂无统计数据", systemImage: "chart.pie")
                        } description: {
                            Text("该周期暂无可分析的账单记录。")
                        }
                        .padding(.vertical, 12)
                    } else {
                        ForEach(report.categoryStats) { stat in
                            let color = Color(hex: stat.colorHex)
                            HStack(spacing: 12) {
                                Image(systemName: SaifuTheme.sfSymbol(for: stat.iconKey))
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(color)
                                    .frame(width: 34, height: 34)
                                    .background(color.opacity(0.14))
                                    .clipShape(RoundedRectangle(cornerRadius: 9, style: .continuous))

                                VStack(alignment: .leading, spacing: 5) {
                                    HStack(alignment: .firstTextBaseline) {
                                        Text(stat.categoryName)
                                            .font(.body.weight(.medium))
                                        Text(String(format: "%.1f%%", stat.percentage * 100))
                                            .font(.caption.monospacedDigit())
                                            .foregroundStyle(.secondary)
                                        Spacer()
                                        Text(appState.formatBaseCents(stat.amountCents))
                                            .font(.subheadline.weight(.semibold).monospacedDigit())
                                    }
                                    ProgressView(value: stat.percentage)
                                        .tint(color)
                                }
                            }
                            .padding(.vertical, 2)
                        }
                    }
                }
            }
            .saifuGroupedListStyle()
            .navigationTitle("统计")
            .toolbar {
                ToolbarItem(placement: .primaryAction) {
                    Button {
                        appState.presentQuickAdd()
                    } label: {
                        Label("记一笔", systemImage: "plus")
                    }
                }
            }
        }
    }
}
