import SwiftUI
import SaifuCore

struct CalendarView: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    @State private var currentMonth: YearMonthKey = YearMonthKey.from(date: Date())
    @State private var selectedDate: Date = Calendar.current.startOfDay(for: Date())
    @State private var showingQuickAdd = false

    private let weekdays = ["日", "一", "二", "三", "四", "五", "六"]

    private var dailyMap: [Date: DailySummary] {
        LedgerAnalytics.dailySummaries(transactions: appState.transactions(in: currentMonth))
    }

    private var selectedDayDetails: [TransactionDetail] {
        let cal = Calendar.current
        let txs = appState.transactions(in: currentMonth).filter { tx in
            let d = Date(timeIntervalSince1970: Double(tx.occurredAtEpochMs) / 1000.0)
            return cal.isDate(d, inSameDayAs: selectedDate)
        }
        return LedgerAnalytics.toDetails(
            transactions: txs,
            categories: appState.allCategories,
            accounts: appState.accounts
        )
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 12) {
                HStack {
                    Button { currentMonth = currentMonth.addingMonths(-1) } label: {
                        Image(systemName: "chevron.left").padding(8)
                    }
                    Spacer()
                    Text(currentMonth.displayTitle).font(.headline)
                    Spacer()
                    Button { currentMonth = currentMonth.addingMonths(1) } label: {
                        Image(systemName: "chevron.right").padding(8)
                    }
                }
                .padding(.horizontal)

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
                            Color.clear.frame(height: 50)
                        }
                    }
                }
                .padding(.horizontal)

                Divider()

                List {
                    Section {
                        if selectedDayDetails.isEmpty {
                            Text("当日无账单记录")
                                .foregroundStyle(.secondary)
                        } else {
                            ForEach(selectedDayDetails) { detail in
                                TransactionRowView(detail: detail)
                            }
                        }
                    } header: {
                        HStack {
                            Text(selectedDateLabel)
                            Spacer()
                            Button("按日补记") { showingQuickAdd = true }
                                .font(.caption.weight(.semibold))
                        }
                    }
                }
                .listStyle(.insetGrouped)
            }
            .navigationTitle("收支日历")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") { dismiss() }
                }
            }
            .sheet(isPresented: $showingQuickAdd) {
                AddTransactionView(initialDate: selectedDate)
            }
        }
    }

    private func dayCell(_ date: Date) -> some View {
        let cal = Calendar.current
        let dayNum = cal.component(.day, from: date)
        let isSelected = cal.isDate(date, inSameDayAs: selectedDate)
        let summary = dailyMap[cal.startOfDay(for: date)]

        return Button {
            selectedDate = cal.startOfDay(for: date)
        } label: {
            VStack(spacing: 2) {
                Text("\(dayNum)")
                    .font(.subheadline.weight(isSelected ? .bold : .regular))
                    .foregroundStyle(isSelected ? .white : .primary)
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
            .frame(maxWidth: .infinity, minHeight: 50)
            .background(isSelected ? SaifuTheme.brandPrimary : Color.clear)
            .clipShape(RoundedRectangle(cornerRadius: 10))
        }
        .buttonStyle(.plain)
    }

    private func monthCells() -> [Date?] {
        let cal = Calendar.current
        let firstDay = currentMonth.date(day: 1, calendar: cal)
        let weekday = cal.component(.weekday, from: firstDay) // 1 = Sunday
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
