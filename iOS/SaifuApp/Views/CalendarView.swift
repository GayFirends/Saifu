import SwiftUI
import SaifuCore

struct CalendarView: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss
    #if os(iOS)
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass
    #endif

    var embeddedInSplitView: Bool = false

    @State private var currentMonth: YearMonthKey = YearMonthKey.from(date: Date())
    @State private var selectedDate: Date = Calendar.current.startOfDay(for: Date())

    private let weekdays = ["日", "一", "二", "三", "四", "五", "六"]

    private var useSideBySideLayout: Bool {
        #if os(macOS)
        return true
        #else
        return horizontalSizeClass == .regular
        #endif
    }

    private var dailyMap: [Date: DailySummary] {
        appState.dailySummaries(for: currentMonth)
    }

    private var selectedDayDetails: [TransactionDetail] {
        let cal = Calendar.current
        let txs = appState.transactions(in: currentMonth).filter { tx in
            let d = Date(timeIntervalSince1970: Double(tx.occurredAtEpochMs) / 1000.0)
            return cal.isDate(d, inSameDayAs: selectedDate)
        }
        return LedgerAnalytics.toDetails(
            transactions: txs,
            categories: appState.allCategoriesIncludingArchived,
            accounts: appState.allAccountsIncludingArchived,
            tags: appState.allTagsIncludingArchived,
            allTransactionsForLinking: appState.transactions
        )
    }

    var body: some View {
        NavigationStack {
            Group {
                if useSideBySideLayout {
                    HStack(spacing: 0) {
                        calendarPanel
                            .frame(minWidth: 340, maxWidth: 440)
                        Divider()
                        dayDetailList
                    }
                } else {
                    VStack(spacing: 0) {
                        calendarPanel
                        Divider()
                        dayDetailList
                    }
                }
            }
            .navigationTitle("收支日历")
            .saifuInlineNavigationTitle()
            .toolbar {
                if !embeddedInSplitView {
                    ToolbarItem(placement: .confirmationAction) {
                        Button("完成") { dismiss() }
                    }
                }
                ToolbarItem(placement: .primaryAction) {
                    Button {
                        appState.presentQuickAdd(date: selectedDate)
                    } label: {
                        Label("按日补记", systemImage: "plus")
                    }
                }
            }
        }
    }

    private var calendarPanel: some View {
        VStack(spacing: 12) {
            HStack {
                Button { currentMonth = currentMonth.addingMonths(-1) } label: {
                    Image(systemName: "chevron.left")
                        .frame(width: 28, height: 28)
                        .background(SaifuTheme.subtleFill)
                        .clipShape(Circle())
                }
                .buttonStyle(.plain)

                Spacer()
                Text(currentMonth.displayTitle).font(.headline)
                Spacer()

                Button { currentMonth = currentMonth.addingMonths(1) } label: {
                    Image(systemName: "chevron.right")
                        .frame(width: 28, height: 28)
                        .background(SaifuTheme.subtleFill)
                        .clipShape(Circle())
                }
                .buttonStyle(.plain)
            }
            .padding(.horizontal)
            .padding(.top, 12)

            LazyVGrid(columns: Array(repeating: GridItem(.flexible()), count: 7), spacing: 6) {
                ForEach(weekdays, id: \.self) { wd in
                    Text(wd)
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(.secondary)
                }

                ForEach(Array(monthCells().enumerated()), id: \.offset) { _, date in
                    if let date {
                        dayCell(date)
                    } else {
                        Color.clear.frame(height: 52)
                    }
                }
            }
            .padding(.horizontal, 12)
            .padding(.bottom, 12)

            if useSideBySideLayout {
                Spacer(minLength: 0)
            }
        }
    }

    private var dayDetailList: some View {
        List {
            Section {
                if selectedDayDetails.isEmpty {
                    ContentUnavailableView {
                        Label("当日无账单", systemImage: "calendar.badge.plus")
                    } description: {
                        Text("\(selectedDateLabel) 暂无收支记录")
                    } actions: {
                        Button("补记一笔") {
                            appState.presentQuickAdd(date: selectedDate)
                        }
                        .buttonStyle(.borderedProminent)
                    }
                    .padding(.vertical, 12)
                } else {
                    ForEach(selectedDayDetails) { detail in
                        TransactionRowView(detail: detail)
                    }
                }
            } header: {
                HStack {
                    Text(selectedDateLabel)
                    Spacer()
                    Text("\(selectedDayDetails.count) 笔")
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(.secondary)
                }
            }
        }
        .saifuGroupedListStyle()
    }

    private func dayCell(_ date: Date) -> some View {
        let cal = Calendar.current
        let dayNum = cal.component(.day, from: date)
        let isSelected = cal.isDate(date, inSameDayAs: selectedDate)
        let isToday = cal.isDateInToday(date)
        let summary = dailyMap[cal.startOfDay(for: date)]

        return Button {
            selectedDate = cal.startOfDay(for: date)
        } label: {
            VStack(spacing: 2) {
                Text("\(dayNum)")
                    .font(.subheadline.weight(isSelected || isToday ? .semibold : .regular).monospacedDigit())
                    .foregroundStyle(isSelected ? .white : (isToday ? SaifuTheme.brandPrimary : .primary))
                if let s = summary {
                    if s.expenseCents > 0 {
                        Text("-\(MoneyFormatter.formatCompact(s.expenseCents))")
                            .font(.system(size: 9).monospacedDigit())
                            .foregroundStyle(isSelected ? .white.opacity(0.9) : SaifuTheme.expenseColor)
                            .lineLimit(1)
                    }
                    if s.incomeCents > 0 {
                        Text("+\(MoneyFormatter.formatCompact(s.incomeCents))")
                            .font(.system(size: 9).monospacedDigit())
                            .foregroundStyle(isSelected ? .white.opacity(0.9) : SaifuTheme.incomeColor)
                            .lineLimit(1)
                    }
                }
            }
            .frame(maxWidth: .infinity, minHeight: 52)
            .background(isSelected ? SaifuTheme.brandPrimary : (isToday ? SaifuTheme.brandPrimary.opacity(0.10) : .clear))
            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
        }
        .buttonStyle(.plain)
    }

    private func monthCells() -> [Date?] {
        let cal = Calendar.current
        let firstDay = currentMonth.date(day: 1, calendar: cal)
        let weekday = cal.component(.weekday, from: firstDay)
        let leadingBlanks = weekday - 1
        let daysCount = currentMonth.daysInMonth(calendar: cal)
        var cells: [Date?] = Array(repeating: nil, count: leadingBlanks)
        for day in 1...daysCount {
            cells.append(currentMonth.date(day: day, calendar: cal))
        }
        return cells
    }

    private var selectedDateLabel: String {
        let fmt = DateFormatter()
        fmt.locale = Locale(identifier: "zh_CN")
        fmt.dateFormat = "yyyy年M月d日"
        return fmt.string(from: selectedDate)
    }
}
