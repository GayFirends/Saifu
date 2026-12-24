import SwiftUI
import SaifuCore

struct LedgerView: View {
    @Environment(SaifuAppState.self) private var appState
    var embeddedInSplitView: Bool = false

    @State private var editingTransaction: SaifuCore.Transaction?
    @State private var refundingDetail: TransactionDetail?
    @State private var showingCalendar = false
    @State private var showingSearch = false
    @State private var showingLedgerManager = false
    @State private var showingVoiceQuickInput = false
    @State private var showingReceiptOcr = false

    private var summary: LedgerSummary {
        appState.monthlySummary(for: appState.selectedYearMonth)
    }

    private var groups: [DayTransactionGroup] {
        appState.dayGroups(for: appState.selectedYearMonth)
    }

    private var totalBudgetProgress: BudgetProgress? {
        let period = appState.currentBudgetPeriod()
        guard period.periodKey == appState.selectedYearMonth.isoString else { return nil }
        return appState.budgetProgressList(for: period).first(where: { $0.budget.categoryId == nil })
    }

    var body: some View {
        let s = appState.strings
        NavigationStack {
            List {
                // Monthly Cashflow Overview
                Section {
                    VStack(alignment: .leading, spacing: 14) {
                        HStack {
                            Button {
                                appState.selectedYearMonth = appState.selectedYearMonth.addingMonths(-1)
                            } label: {
                                Image(systemName: "chevron.left")
                                    .font(.subheadline.weight(.semibold))
                                    .frame(width: 28, height: 28)
                                    .background(SaifuTheme.subtleFill)
                                    .clipShape(Circle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel("上个月")

                            Spacer()

                            Text(appState.selectedYearMonth.displayTitle)
                                .font(.headline)

                            Spacer()

                            Button {
                                appState.selectedYearMonth = appState.selectedYearMonth.addingMonths(1)
                            } label: {
                                Image(systemName: "chevron.right")
                                    .font(.subheadline.weight(.semibold))
                                    .frame(width: 28, height: 28)
                                    .background(SaifuTheme.subtleFill)
                                    .clipShape(Circle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel("下个月")
                        }

                        Divider()

                        HStack(alignment: .top, spacing: 12) {
                            metricColumn(
                                title: s.netExpense,
                                cents: summary.totalExpenseCents,
                                color: SaifuTheme.expenseColor,
                                alignment: .leading
                            )
                            metricColumn(
                                title: s.monthlyIncome,
                                cents: summary.totalIncomeCents,
                                color: SaifuTheme.incomeColor,
                                alignment: .center
                            )
                            metricColumn(
                                title: s.monthlyBalance,
                                cents: summary.balanceCents,
                                color: .primary,
                                alignment: .trailing
                            )
                        }

                        if summary.totalRefundOffsetCents > 0 {
                            Text("-\(appState.formatBaseCents(summary.totalRefundOffsetCents))")
                                .font(.caption2.monospacedDigit())
                                .foregroundStyle(.secondary)
                        }

                        if let budget = totalBudgetProgress {
                            VStack(alignment: .leading, spacing: 6) {
                                Divider()
                                HStack {
                                    Text(s.monthlyBudget)
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                    Spacer()
                                    Text(appState.formatBaseCents(budget.remainingCents))
                                        .font(.caption.monospacedDigit())
                                        .foregroundStyle(budget.alertLevel == .exceeded ? SaifuTheme.expenseColor : .secondary)
                                }
                                ProgressView(value: min(budget.usageRatio, 1.0))
                                    .tint(budget.alertLevel == .exceeded ? SaifuTheme.expenseColor : (budget.alertLevel == .warning ? SaifuTheme.warningColor : SaifuTheme.brandPrimary))
                            }
                        }

                        Divider()

                        HStack(spacing: 10) {
                            Button {
                                showingVoiceQuickInput = true
                            } label: {
                                Label(s.voiceQuickAdd, systemImage: "mic.fill")
                                    .font(.caption.weight(.semibold))
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 8)
                                    .background(SaifuTheme.brandPrimary.opacity(0.11), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                                    .foregroundStyle(SaifuTheme.brandPrimary)
                            }
                            .buttonStyle(.plain)

                            Button {
                                showingReceiptOcr = true
                            } label: {
                                Label(s.ocrQuickAdd, systemImage: "doc.viewfinder")
                                    .font(.caption.weight(.semibold))
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 8)
                                    .background(SaifuTheme.transferColor.opacity(0.11), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                                    .foregroundStyle(SaifuTheme.transferColor)
                            }
                            .buttonStyle(.plain)
                        }

                        if let toast = appState.toastMessage {
                            HStack(spacing: 6) {
                                Image(systemName: "checkmark.circle.fill")
                                    .foregroundStyle(SaifuTheme.incomeColor)
                                Text(toast)
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                    .lineLimit(2)
                                Spacer()
                                Button {
                                    appState.toastMessage = nil
                                } label: {
                                    Image(systemName: "xmark")
                                        .font(.caption2)
                                        .foregroundStyle(.tertiary)
                                }
                                .buttonStyle(.plain)
                            }
                            .padding(.horizontal, 10)
                            .padding(.vertical, 6)
                            .background(SaifuTheme.incomeColor.opacity(0.08), in: RoundedRectangle(cornerRadius: 8, style: .continuous))
                        }
                    }
                    .padding(.vertical, 6)
                }

                if groups.isEmpty {
                    Section {
                        ContentUnavailableView {
                            Label(s.emptyLedgerTitle, systemImage: "tray")
                        } description: {
                            Text(s.emptyLedgerSubtitle)
                        } actions: {
                            HStack(spacing: 12) {
                                Button(s.addNow) {
                                    appState.presentQuickAdd()
                                }
                                .buttonStyle(.borderedProminent)

                                if appState.transactions.isEmpty {
                                    Button(s.loadDemoDataTitle) {
                                        appState.loadDemoData()
                                    }
                                    .buttonStyle(.bordered)
                                }
                            }
                        }
                        .padding(.vertical, 16)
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
                                    .swipeActions(edge: .trailing, allowsFullSwipe: true) {
                                        Button(role: .destructive) {
                                            appState.deleteTransaction(id: detail.transaction.id)
                                        } label: {
                                            Label(s.delete, systemImage: "trash")
                                        }
                                        Button {
                                            editingTransaction = detail.transaction
                                        } label: {
                                            Label(s.edit, systemImage: "pencil")
                                        }
                                        .tint(SaifuTheme.brandPrimary)
                                    }
                                    .swipeActions(edge: .leading, allowsFullSwipe: false) {
                                        if detail.transaction.type == .expense && detail.netExpenseCents > 0 {
                                            Button {
                                                refundingDetail = detail
                                            } label: {
                                                Label(s.refund, systemImage: "arrow.uturn.backward")
                                            }
                                            .tint(.orange)
                                        }
                                    }
                                    .contextMenu {
                                        Button {
                                            editingTransaction = detail.transaction
                                        } label: {
                                            Label("编辑账单", systemImage: "pencil")
                                        }
                                        if detail.transaction.type == .expense && detail.netExpenseCents > 0 {
                                            Button {
                                                refundingDetail = detail
                                            } label: {
                                                Label("发起退款", systemImage: "arrow.uturn.backward")
                                            }
                                        }
                                        Button(role: .destructive) {
                                            appState.deleteTransaction(id: detail.transaction.id)
                                        } label: {
                                            Label("删除账单", systemImage: "trash")
                                        }
                                    }
                            }
                        } header: {
                            HStack {
                                Text(dayHeaderText(group.date))
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(.secondary)
                                Spacer()
                                HStack(spacing: 10) {
                                    if group.totalExpenseCents > 0 {
                                        Text("支 \(appState.formatBaseCents(group.totalExpenseCents))")
                                            .font(.caption.monospacedDigit())
                                            .foregroundStyle(.secondary)
                                    }
                                    if group.totalIncomeCents > 0 {
                                        Text("收 \(appState.formatBaseCents(group.totalIncomeCents))")
                                            .font(.caption.monospacedDigit())
                                            .foregroundStyle(.secondary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            .saifuGroupedListStyle()
            .navigationTitle(appState.activeLedger.name)
            .toolbar {
                if !embeddedInSplitView {
                    #if os(iOS)
                    ToolbarItem(placement: .topBarLeading) {
                        ledgerSwitcherMenu
                    }
                    #else
                    ToolbarItem(placement: .navigation) {
                        ledgerSwitcherMenu
                    }
                    #endif
                }
                ToolbarItemGroup(placement: .automatic) {
                    if !embeddedInSplitView {
                        Button { showingCalendar = true } label: {
                            Label(s.calendar, systemImage: "calendar")
                        }
                    }
                    Button { showingSearch = true } label: {
                        Label(s.search, systemImage: "magnifyingglass")
                    }
                }
                ToolbarItem(placement: .primaryAction) {
                    Button {
                        appState.presentQuickAdd()
                    } label: {
                        Label(s.quickAdd, systemImage: "plus")
                    }
                }
            }
            .sheet(item: $editingTransaction) { tx in
                AddTransactionView(editingTransaction: tx)
            }
            .sheet(item: $refundingDetail) { detail in
                RefundSheetView(detail: detail)
            }
            .sheet(isPresented: $showingCalendar) {
                CalendarView()
            }
            .sheet(isPresented: $showingSearch) {
                SearchView()
            }
            .sheet(isPresented: $showingVoiceQuickInput) {
                VoiceQuickInputSheet(
                    onFillForm: { prefill in
                        appState.presentQuickAdd(prefill: prefill)
                    }
                )
            }
            .sheet(isPresented: $showingReceiptOcr) {
                ReceiptOcrSheet(
                    onFillForm: { prefill in
                        appState.presentQuickAdd(prefill: prefill)
                    }
                )
            }
            .sheet(isPresented: $showingLedgerManager) {
                NavigationStack {
                    LedgerManagementView()
                        .toolbar {
                            ToolbarItem(placement: .confirmationAction) {
                                Button(s.done) { showingLedgerManager = false }
                            }
                        }
                }
                .environment(appState)
                .saifuMacSheetFrame(width: 480, height: 560)
            }
        }
    }

    private var ledgerSwitcherMenu: some View {
        Menu {
            ForEach(appState.ledgers) { ledger in
                Button {
                    appState.switchLedger(id: ledger.id)
                } label: {
                    if ledger.id == appState.activeLedger.id {
                        Label("\(ledger.name) (\(ledger.baseCurrencyCode))", systemImage: "checkmark")
                    } else {
                        Label("\(ledger.name) (\(ledger.baseCurrencyCode))", systemImage: SaifuTheme.sfSymbol(for: ledger.iconKey))
                    }
                }
            }
            Divider()
            Button {
                showingLedgerManager = true
            } label: {
                Label("管理多账本…", systemImage: "books.vertical")
            }
        } label: {
            HStack(spacing: 4) {
                Image(systemName: SaifuTheme.sfSymbol(for: appState.activeLedger.iconKey))
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(Color(hex: appState.activeLedger.colorHex))
                Text(appState.baseCurrencyCode)
                    .font(.caption2.weight(.semibold))
                    .foregroundStyle(.secondary)
                Image(systemName: "chevron.down")
                    .font(.system(size: 9, weight: .bold))
                    .foregroundStyle(.secondary)
            }
            .padding(.horizontal, 8)
            .padding(.vertical, 4)
            .background(SaifuTheme.controlFill, in: Capsule())
        }
    }

    private func metricColumn(title: String, cents: Int64, color: Color, alignment: HorizontalAlignment) -> some View {
        VStack(alignment: alignment, spacing: 4) {
            Text(title)
                .font(.caption)
                .foregroundStyle(.secondary)
            Text(appState.formatBaseCents(cents))
                .font(.headline.monospacedDigit())
                .foregroundStyle(color)
                .lineLimit(1)
                .minimumScaleFactor(0.75)
        }
        .frame(maxWidth: .infinity, alignment: Alignment(horizontal: alignment, vertical: .center))
    }

    private func dayHeaderText(_ date: Date) -> String {
        let fmt = DateFormatter()
        fmt.locale = Locale(identifier: "zh_CN")
        fmt.dateFormat = "M月d日 EEEE"
        return fmt.string(from: date)
    }
}

struct TransactionRowView: View {
    @Environment(SaifuAppState.self) private var appState
    let detail: TransactionDetail

    private var iconKey: String {
        if detail.transaction.type == .transfer { return "arrow.left.arrow.right" }
        if detail.transaction.type == .refund { return "arrow.uturn.backward" }
        return SaifuTheme.sfSymbol(for: detail.category?.iconKey ?? "other")
    }

    private var iconColor: Color {
        if detail.transaction.type == .transfer { return SaifuTheme.transferColor }
        if detail.transaction.type == .refund { return SaifuTheme.incomeColor }
        return Color(hex: detail.category?.colorHex ?? "#64748B")
    }

    private var txCurrency: String {
        detail.transaction.currencyCode.uppercased()
    }

    private var isForeignCurrency: Bool {
        txCurrency != appState.baseCurrencyCode.uppercased()
    }

    private var amountText: String {
        let formatted = appState.formatCents(detail.transaction.amountCents, currencyCode: txCurrency)
        switch detail.transaction.type {
        case .expense:
            return "-" + formatted
        case .income, .refund:
            return "+" + formatted
        case .transfer:
            return formatted
        }
    }

    private var amountColor: Color {
        switch detail.transaction.type {
        case .expense: return .primary
        case .income, .refund: return SaifuTheme.incomeColor
        case .transfer: return SaifuTheme.transferColor
        }
    }

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: iconKey)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(iconColor)
                .frame(width: 36, height: 36)
                .background(iconColor.opacity(0.14))
                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))

            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: 6) {
                    Text(detail.categoryDisplayName)
                        .font(.body.weight(.medium))
                        .lineLimit(1)

                    if detail.transaction.type == .refund {
                        rowBadge(
                            detail.transaction.isReimbursementInflow ? "报销入账" : "退款",
                            color: SaifuTheme.incomeColor
                        )
                    } else if detail.transaction.reimbursementStatus == .pending {
                        rowBadge("待报销", color: SaifuTheme.warningColor)
                    } else if detail.transaction.reimbursementStatus == .reimbursed {
                        rowBadge("已报销", color: SaifuTheme.incomeColor)
                    }

                    if let payerId = detail.transaction.paidByMemberId,
                       let payer = appState.allMembers(forLedgerId: detail.transaction.ledgerId).first(where: { $0.id == payerId }) {
                        rowBadge(
                            detail.transaction.type == .transfer ? "结算 · \(payer.name)" : "AA · \(payer.name)",
                            color: Color(hex: "#7C3AED")
                        )
                    }

                    if !detail.transaction.attachmentPaths.isEmpty {
                        Image(systemName: "paperclip")
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                    }
                }

                HStack(spacing: 4) {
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

                if !detail.tags.isEmpty {
                    HStack(spacing: 4) {
                        ForEach(detail.tags.prefix(3)) { tag in
                            Text("#\(tag.name)")
                                .font(.caption2.weight(.medium))
                                .foregroundStyle(Color(hex: tag.colorHex))
                        }
                    }
                }
            }

            Spacer(minLength: 8)

            VStack(alignment: .trailing, spacing: 2) {
                Text(amountText)
                    .font(.body.weight(.semibold).monospacedDigit())
                    .foregroundStyle(amountColor)

                if isForeignCurrency {
                    let converted = appState.convertToBaseCents(detail.transaction.amountCents, fromCurrency: txCurrency)
                    Text("≈ \(appState.formatBaseCents(converted))")
                        .font(.caption2.monospacedDigit())
                        .foregroundStyle(.secondary)
                }

                if detail.refundedCents > 0 {
                    Text("已退 \(appState.formatCents(detail.refundedCents, currencyCode: txCurrency))")
                        .font(.caption2.monospacedDigit())
                        .foregroundStyle(SaifuTheme.incomeColor)
                }
            }
        }
        .padding(.vertical, 3)
    }

    private func rowBadge(_ text: String, color: Color) -> some View {
        Text(text)
            .font(.caption2.weight(.medium))
            .foregroundStyle(color)
            .padding(.horizontal, 6)
            .padding(.vertical, 1.5)
            .background(color.opacity(0.14))
            .clipShape(Capsule())
    }
}
