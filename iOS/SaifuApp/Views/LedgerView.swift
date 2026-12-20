import SwiftUI
import SaifuCore

struct LedgerView: View {
    @Environment(SaifuAppState.self) private var appState
    @State private var editingTransaction: Transaction?
    @State private var showingCalendar = false
    @State private var showingSearch = false

    private var summary: LedgerSummary {
        appState.monthlySummary(for: appState.selectedYearMonth)
    }

    private var groups: [DayTransactionGroup] {
        appState.dayGroups(for: appState.selectedYearMonth)
    }

    var body: some View {
        NavigationStack {
            List {
                // Monthly Summary Header Card
                Section {
                    VStack(spacing: 14) {
                        HStack {
                            Button {
                                appState.selectedYearMonth = appState.selectedYearMonth.addingMonths(-1)
                            } label: {
                                Image(systemName: "chevron.left")
                                    .padding(6)
                            }
                            .buttonStyle(.plain)

                            Spacer()
                            Text(appState.selectedYearMonth.displayTitle)
                                .font(.headline)
                            Spacer()

                            Button {
                                appState.selectedYearMonth = appState.selectedYearMonth.addingMonths(1)
                            } label: {
                                Image(systemName: "chevron.right")
                                    .padding(6)
                            }
                            .buttonStyle(.plain)
                        }

                        HStack(spacing: 12) {
                            summaryColumn(title: "本月支出", cents: summary.totalExpenseCents, color: SaifuTheme.expenseColor)
                            Divider().frame(height: 32)
                            summaryColumn(title: "本月收入", cents: summary.totalIncomeCents, color: SaifuTheme.incomeColor)
                            Divider().frame(height: 32)
                            summaryColumn(title: "本月结余", cents: summary.balanceCents, color: .primary)
                        }
                    }
                    .padding(.vertical, 6)
                }

                if groups.isEmpty {
                    Section {
                        VStack(spacing: 12) {
                            Image(systemName: "tray")
                                .font(.largeTitle)
                                .foregroundStyle(.secondary)
                            Text("本月暂无账单")
                                .font(.headline)
                            Text("点击底部「+」按钮 3 秒快记一笔，或在「我的」中加载演示数据。")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                                .multilineTextAlignment(.center)
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 32)
                    }
                } else {
                    ForEach(groups) { group in
                        Section {
                            ForEach(group.items) { detail in
                                TransactionRowView(detail: detail)
                                    .contentShape(Rectangle())
                                    .onTapGesture {
                                        editingTransaction = detail.transaction
                                    }
                            }
                            .onDelete { offsets in
                                for idx in offsets {
                                    appState.deleteTransaction(id: group.items[idx].transaction.id)
                                }
                            }
                        } header: {
                            HStack {
                                Text(dayHeaderText(group.date))
                                    .font(.caption.weight(.semibold))
                                Spacer()
                                if group.totalExpenseCents > 0 {
                                    Text("支 \(MoneyFormatter.formatPlainYuan(group.totalExpenseCents))")
                                        .font(.caption)
                                }
                                if group.totalIncomeCents > 0 {
                                    Text("收 \(MoneyFormatter.formatPlainYuan(group.totalIncomeCents))")
                                        .font(.caption)
                                }
                            }
                        }
                    }
                }
            }
            .listStyle(.insetGrouped)
            .navigationTitle("财簿")
            .toolbar {
                ToolbarItemGroup(placement: .topBarTrailing) {
                    Button { showingCalendar = true } label: {
                        Image(systemName: "calendar")
                    }
                    Button { showingSearch = true } label: {
                        Image(systemName: "magnifyingglass")
                    }
                }
            }
            .sheet(item: $editingTransaction) { tx in
                AddTransactionView(editingTransaction: tx)
            }
            .sheet(isPresented: $showingCalendar) {
                CalendarView()
            }
            .sheet(isPresented: $showingSearch) {
                SearchView()
            }
        }
    }

    private func summaryColumn(title: String, cents: Int64, color: Color) -> some View {
        VStack(spacing: 4) {
            Text(title)
                .font(.caption)
                .foregroundStyle(.secondary)
            Text(MoneyFormatter.formatCents(cents))
                .font(.subheadline.weight(.semibold).monospacedDigit())
                .foregroundStyle(color)
                .lineLimit(1)
                .minimumScaleFactor(0.75)
        }
        .frame(maxWidth: .infinity)
    }

    private func dayHeaderText(_ date: Date) -> String {
        let fmt = DateFormatter()
        fmt.locale = Locale(identifier: "zh_CN")
        fmt.dateFormat = "M月d日 EEEE"
        return fmt.string(from: date)
    }
}

struct TransactionRowView: View {
    let detail: TransactionDetail

    private var iconKey: String {
        if detail.transaction.type == .transfer { return "wallet" }
        return detail.category?.iconKey ?? "other"
    }

    private var iconColor: Color {
        if detail.transaction.type == .transfer { return SaifuTheme.transferColor }
        return Color(hex: detail.category?.colorHex ?? "#64748B")
    }

    private var amountText: String {
        switch detail.transaction.type {
        case .expense:
            return "-" + MoneyFormatter.formatCents(detail.transaction.amountCents)
        case .income, .refund:
            return "+" + MoneyFormatter.formatCents(detail.transaction.amountCents)
        case .transfer:
            return MoneyFormatter.formatCents(detail.transaction.amountCents)
        }
    }

    private var amountColor: Color {
        switch detail.transaction.type {
        case .expense: return SaifuTheme.expenseColor
        case .income, .refund: return SaifuTheme.incomeColor
        case .transfer: return SaifuTheme.transferColor
        }
    }

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: SaifuTheme.sfSymbol(for: iconKey))
                .font(.callout)
                .foregroundStyle(.white)
                .frame(width: 36, height: 36)
                .background(iconColor)
                .clipShape(Circle())

            VStack(alignment: .leading, spacing: 3) {
                Text(detail.categoryDisplayName)
                    .font(.body.weight(.medium))
                HStack(spacing: 6) {
                    if let acc = detail.account {
                        if detail.transaction.type == .transfer, let toAcc = detail.toAccount {
                            Text("\(acc.name) → \(toAcc.name)")
                        } else {
                            Text(acc.name)
                        }
                    }
                    if !detail.transaction.note.isEmpty {
                        Text("· \(detail.transaction.note)")
                            .lineLimit(1)
                    }
                }
                .font(.caption)
                .foregroundStyle(.secondary)
            }

            Spacer()

            Text(amountText)
                .font(.body.weight(.semibold).monospacedDigit())
                .foregroundStyle(amountColor)
        }
        .padding(.vertical, 2)
    }
}
