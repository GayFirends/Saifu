import SwiftUI
import SaifuCore

struct StatisticsView: View {
    @Environment(SaifuAppState.self) private var appState

    @State private var periodMode: ReportPeriodMode = .monthly
    @State private var txType: TransactionType = .expense
    @State private var selectedMonth: YearMonthKey = YearMonthKey.from(date: Date())
    @State private var selectedQuarterYear: Int = Calendar.current.component(.year, from: Date())
    @State private var selectedQuarter: Int = ((Calendar.current.component(.month, from: Date()) - 1) / 3) + 1
    @State private var customStartDate: Date = Calendar.current.date(byAdding: .day, value: -29, to: Date()) ?? Date()
    @State private var customEndDate: Date = Date()
    @State private var groupByParentCategory: Bool = true
    @State private var netWorthMonthsCount: Int = 12
    @State private var heatmapMode: TransactionType = .expense

    private var activeYear: Int {
        switch periodMode {
        case .monthly, .yearly:
            return selectedMonth.year
        case .quarterly:
            return selectedQuarterYear
        case .custom:
            return Calendar.current.component(.year, from: max(customStartDate, customEndDate))
        }
    }

    private var netWorthEndMonth: YearMonthKey {
        switch periodMode {
        case .monthly:
            return selectedMonth
        case .quarterly:
            return YearMonthKey(year: selectedQuarterYear, month: min(selectedQuarter * 3, 12))
        case .yearly:
            let now = YearMonthKey.from(date: Date())
            return selectedMonth.year == now.year ? now : YearMonthKey(year: selectedMonth.year, month: 12)
        case .custom:
            return YearMonthKey.from(date: max(customStartDate, customEndDate))
        }
    }

    private var periodTransactions: [SaifuCore.Transaction] {
        switch periodMode {
        case .monthly:
            return appState.transactions(in: selectedMonth)
        case .quarterly:
            return appState.transactions(inYear: selectedQuarterYear, quarter: selectedQuarter)
        case .yearly:
            return appState.transactions(inYear: selectedMonth.year)
        case .custom:
            return appState.transactions(from: customStartDate, to: customEndDate)
        }
    }

    private var report: StatisticsReport {
        switch periodMode {
        case .monthly:
            return LedgerAnalytics.buildMonthlyStatistics(
                yearMonth: selectedMonth,
                type: txType,
                transactions: periodTransactions,
                categories: appState.allCategories,
                groupByParentCategory: groupByParentCategory,
                baseCurrencyCode: appState.baseCurrencyCode,
                rates: appState.currencyRateMap
            )
        case .quarterly:
            return LedgerAnalytics.buildQuarterlyStatistics(
                year: selectedQuarterYear,
                quarter: selectedQuarter,
                type: txType,
                transactions: periodTransactions,
                categories: appState.allCategories,
                groupByParentCategory: groupByParentCategory,
                baseCurrencyCode: appState.baseCurrencyCode,
                rates: appState.currencyRateMap
            )
        case .yearly:
            return LedgerAnalytics.buildYearlyStatistics(
                year: selectedMonth.year,
                type: txType,
                transactions: periodTransactions,
                categories: appState.allCategories,
                groupByParentCategory: groupByParentCategory,
                baseCurrencyCode: appState.baseCurrencyCode,
                rates: appState.currencyRateMap
            )
        case .custom:
            return LedgerAnalytics.buildRangeStatistics(
                startDate: customStartDate,
                endDateInclusive: customEndDate,
                type: txType,
                transactions: periodTransactions,
                categories: appState.allCategories,
                groupByParentCategory: groupByParentCategory,
                baseCurrencyCode: appState.baseCurrencyCode,
                rates: appState.currencyRateMap
            )
        }
    }

    private var sankeyData: CashFlowSankeyData {
        LedgerAnalytics.buildCashFlowSankey(
            transactions: periodTransactions,
            categories: appState.allCategories,
            maxCategories: 6,
            baseCurrencyCode: appState.baseCurrencyCode,
            rates: appState.currencyRateMap
        )
    }

    private var netWorthPoints: [NetWorthPoint] {
        LedgerAnalytics.buildNetWorthTrend(
            accounts: appState.accounts,
            allTransactions: appState.allTransactions,
            endYearMonth: netWorthEndMonth,
            monthsCount: netWorthMonthsCount,
            baseCurrencyCode: appState.baseCurrencyCode,
            rates: appState.currencyRateMap
        )
    }

    private var heatmapData: AnnualHeatmapData {
        LedgerAnalytics.buildAnnualHeatmap(
            year: activeYear,
            transactions: appState.transactions(inYear: activeYear),
            baseCurrencyCode: appState.baseCurrencyCode,
            rates: appState.currencyRateMap
        )
    }

    private var accentColor: Color {
        txType == .expense ? SaifuTheme.expenseColor : SaifuTheme.incomeColor
    }

    private var periodTitle: String {
        switch periodMode {
        case .monthly:
            return selectedMonth.displayTitle
        case .quarterly:
            let startM = (selectedQuarter - 1) * 3 + 1
            return "\(selectedQuarterYear)年 Q\(selectedQuarter)（\(startM)–\(startM + 2)月）"
        case .yearly:
            return "\(selectedMonth.year)年"
        case .custom:
            let fmt = DateFormatter()
            fmt.dateFormat = "yyyy/MM/dd"
            let s = min(customStartDate, customEndDate)
            let e = max(customStartDate, customEndDate)
            return "\(fmt.string(from: s)) – \(fmt.string(from: e))"
        }
    }

    private var averageLabel: String {
        switch periodMode {
        case .monthly, .custom:
            return "日均 \(appState.formatBaseCents(report.averageCents))"
        case .quarterly, .yearly:
            return "月均 \(appState.formatBaseCents(report.averageCents))"
        }
    }

    private var trendSectionTitle: String {
        switch periodMode {
        case .monthly: return "每日趋势"
        case .quarterly: return "季度各月趋势"
        case .yearly: return "全年各月趋势"
        case .custom: return "自定义区间趋势"
        }
    }

    var body: some View {
        let s = appState.strings
        NavigationStack {
            List {
                // 1. Report Period & Filter Controls
                Section {
                    VStack(spacing: 12) {
                        Picker("Period", selection: $periodMode) {
                            ForEach(ReportPeriodMode.allCases, id: \.self) { mode in
                                Text(s.periodModeLabel(mode)).tag(mode)
                            }
                        }
                        .pickerStyle(.segmented)

                        HStack(spacing: 10) {
                            Picker("Type", selection: $txType) {
                                Text(s.expense).tag(TransactionType.expense)
                                Text(s.income).tag(TransactionType.income)
                            }
                            .pickerStyle(.segmented)

                            Picker("Level", selection: $groupByParentCategory) {
                                Text(s.parentCategoryLevel).tag(true)
                                Text(s.subCategoryLevel).tag(false)
                            }
                            .pickerStyle(.segmented)
                        }

                        if periodMode == .custom {
                            VStack(spacing: 8) {
                                HStack(spacing: 10) {
                                    DatePicker("起", selection: $customStartDate, displayedComponents: .date)
                                        .labelsHidden()
                                    Text("至")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                    DatePicker("止", selection: $customEndDate, displayedComponents: .date)
                                        .labelsHidden()
                                }
                                HStack(spacing: 8) {
                                    quickRangeChip("近30天") {
                                        customEndDate = Date()
                                        customStartDate = Calendar.current.date(byAdding: .day, value: -29, to: customEndDate) ?? customEndDate
                                    }
                                    quickRangeChip("近90天") {
                                        customEndDate = Date()
                                        customStartDate = Calendar.current.date(byAdding: .day, value: -89, to: customEndDate) ?? customEndDate
                                    }
                                    quickRangeChip("今年以来") {
                                        let now = Date()
                                        let year = Calendar.current.component(.year, from: now)
                                        customEndDate = now
                                        customStartDate = Calendar.current.date(from: DateComponents(year: year, month: 1, day: 1)) ?? now
                                    }
                                    Spacer()
                                    Text(averageLabel)
                                        .font(.caption.monospacedDigit())
                                        .foregroundStyle(.secondary)
                                }
                            }
                        } else {
                            HStack {
                                Button {
                                    shiftPeriod(by: -1)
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
                                    Text(periodTitle)
                                        .font(.headline)
                                    Text(averageLabel)
                                        .font(.caption.monospacedDigit())
                                        .foregroundStyle(.secondary)
                                }
                                Spacer()

                                Button {
                                    shiftPeriod(by: 1)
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
                    }
                    .padding(.vertical, 4)
                }

                // 2. Category Donut
                Section(groupByParentCategory ? s.parentCategoryLevel : s.subCategoryLevel) {
                    DonutChartView(
                        stats: report.categoryStats,
                        totalCents: report.totalAmountCents,
                        centerTitle: txType == .expense ? s.totalExpense : s.totalIncome,
                        currencyCode: appState.baseCurrencyCode,
                        rates: appState.currencyRateMap
                    )
                }

                // 3. Trend Bar Chart
                Section(trendSectionTitle) {
                    TrendBarChartView(
                        buckets: report.trendBuckets,
                        barColor: accentColor,
                        currencyCode: appState.baseCurrencyCode,
                        rates: appState.currencyRateMap
                    )
                }

                // 4. Phase 4.2: Cash Flow Sankey Diagram
                Section("\(s.cashFlowSankeyTitle) (\(s.periodModeLabel(periodMode)))") {
                    CashFlowSankeyChartView(
                        data: sankeyData,
                        currencyCode: appState.baseCurrencyCode,
                        rates: appState.currencyRateMap
                    )
                }

                // 5. Phase 4.2: Multi-Month Net Worth Trend
                Section {
                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Text(s.netWorthTrendTitle)
                                .font(.caption)
                                .foregroundStyle(.secondary)
                            Spacer()
                            Picker("Range", selection: $netWorthMonthsCount) {
                                Text("6M").tag(6)
                                Text("12M").tag(12)
                            }
                            .pickerStyle(.segmented)
                            .frame(width: 132)
                        }

                        NetWorthTrendChartView(
                            points: netWorthPoints,
                            currencyCode: appState.baseCurrencyCode,
                            rates: appState.currencyRateMap
                        )
                    }
                    .padding(.vertical, 2)
                } header: {
                    Text(s.netWorthTrendTitle)
                }

                // 6. Phase 4.2: Annual Calendar Heatmap
                Section {
                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Text("\(activeYear)")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                            Spacer()
                            Picker("Mode", selection: $heatmapMode) {
                                Text(s.expense).tag(TransactionType.expense)
                                Text(s.income).tag(TransactionType.income)
                            }
                            .pickerStyle(.segmented)
                            .frame(width: 120)
                        }

                        AnnualHeatmapChartView(
                            data: heatmapData,
                            mode: heatmapMode,
                            currencyCode: appState.baseCurrencyCode,
                            rates: appState.currencyRateMap
                        )
                    }
                    .padding(.vertical, 2)
                } header: {
                    Text(s.annualHeatmapTitle)
                }

                // 7. Category Ranking
                Section("\(s.categoryRanking) (\(report.transactionCount))") {
                    if report.categoryStats.isEmpty {
                        ContentUnavailableView {
                            Label(s.emptyStatsTitle, systemImage: "chart.pie")
                        } description: {
                            Text(s.emptyStatsSubtitle)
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
            .navigationTitle(s.statsTitle)
            .toolbar {
                ToolbarItem(placement: .primaryAction) {
                    Button {
                        appState.presentQuickAdd()
                    } label: {
                        Label(s.quickAdd, systemImage: "plus")
                    }
                }
            }
        }
    }

    private func shiftPeriod(by delta: Int) {
        switch periodMode {
        case .monthly:
            selectedMonth = selectedMonth.addingMonths(delta)
        case .quarterly:
            let totalQ = selectedQuarterYear * 4 + (selectedQuarter - 1) + delta
            selectedQuarterYear = totalQ / 4
            selectedQuarter = (totalQ % 4) + 1
            if selectedQuarter < 1 {
                selectedQuarter += 4
                selectedQuarterYear -= 1
            }
        case .yearly:
            selectedMonth = YearMonthKey(year: selectedMonth.year + delta, month: selectedMonth.month)
        case .custom:
            break
        }
    }

    private func quickRangeChip(_ title: String, action: @escaping () -> Void) -> some View {
        Button(title, action: action)
            .font(.caption.weight(.medium))
            .padding(.horizontal, 9)
            .padding(.vertical, 4)
            .background(SaifuTheme.controlFill, in: Capsule())
            .buttonStyle(.plain)
    }
}
