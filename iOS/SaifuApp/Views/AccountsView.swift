import SwiftUI
import SaifuCore

struct AccountsView: View {
    @Environment(SaifuAppState.self) private var appState
    @State private var showingAddAccount = false
    @State private var editingAccount: Account?

    private var netWorth: NetWorthSummary { appState.netWorthSummary }

    private var assetAccounts: [Account] {
        appState.accounts.filter { $0.type != .creditCard }
    }

    private var creditCardStatuses: [CreditCardStatus] {
        appState.creditCardStatuses
    }

    private var instSummary: InstallmentSummary {
        appState.installmentSummary
    }

    private var goalsSummary: SavingsGoalsSummary {
        appState.savingsGoalsSummary
    }

    var body: some View {
        let s = appState.strings
        NavigationStack {
            List {
                // Restrained Apple Finance Net Worth Overview
                Section {
                    VStack(alignment: .leading, spacing: 14) {
                        VStack(alignment: .leading, spacing: 4) {
                            HStack(spacing: 6) {
                                Text(s.netWorth)
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                Text(appState.baseCurrencyCode)
                                    .font(.caption2.weight(.semibold))
                                    .padding(.horizontal, 6)
                                    .padding(.vertical, 1.5)
                                    .background(SaifuTheme.controlFill, in: Capsule())
                                    .foregroundStyle(.secondary)
                            }
                            Text(appState.formatBaseCents(netWorth.netWorthCents))
                                .font(.system(size: 32, weight: .bold, design: .rounded).monospacedDigit())
                                .foregroundStyle(.primary)
                        }

                        Divider()

                        HStack {
                            VStack(alignment: .leading, spacing: 3) {
                                Text(s.totalAssets)
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                Text(appState.formatBaseCents(netWorth.totalAssetsCents))
                                    .font(.subheadline.weight(.semibold).monospacedDigit())
                                    .foregroundStyle(SaifuTheme.incomeColor)
                            }
                            Spacer()
                            VStack(alignment: .trailing, spacing: 3) {
                                Text(s.totalLiabilities)
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                Text(appState.formatBaseCents(netWorth.totalLiabilitiesCents))
                                    .font(.subheadline.weight(.semibold).monospacedDigit())
                                    .foregroundStyle(netWorth.totalLiabilitiesCents > 0 ? SaifuTheme.expenseColor : .secondary)
                            }
                        }
                    }
                    .padding(.vertical, 6)
                }

                if !assetAccounts.isEmpty {
                    Section(s.cashAccountsSection) {
                        ForEach(assetAccounts) { acc in
                            accountRow(acc)
                        }
                    }
                }

                if !creditCardStatuses.isEmpty {
                    Section(s.creditCardsSection) {
                        ForEach(creditCardStatuses) { status in
                            creditCardRow(status)
                        }
                    }
                }

                Section(s.savingsGoalsTitle) {
                    NavigationLink {
                        SavingsGoalsView()
                    } label: {
                        VStack(alignment: .leading, spacing: 8) {
                            HStack(spacing: 12) {
                                Image(systemName: "target")
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(SaifuTheme.incomeColor)
                                    .frame(width: 36, height: 36)
                                    .background(SaifuTheme.incomeColor.opacity(0.14))
                                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))

                                VStack(alignment: .leading, spacing: 2) {
                                    Text(s.savingsGoalsTitle)
                                        .font(.body.weight(.medium))
                                    if goalsSummary.activeGoalCount > 0 {
                                        Text("\(goalsSummary.activeGoalCount) · \(appState.formatBaseCents(goalsSummary.totalSavedCents)) / \(appState.formatBaseCents(goalsSummary.totalTargetCents))")
                                            .font(.caption.monospacedDigit())
                                            .foregroundStyle(.secondary)
                                    } else {
                                        Text(s.savingsGoalsSubtitle)
                                            .font(.caption)
                                            .foregroundStyle(.secondary)
                                    }
                                }
                            }
                            if goalsSummary.activeGoalCount > 0 && goalsSummary.totalTargetCents > 0 {
                                ProgressView(value: min(max(goalsSummary.overallProgressRatio, 0), 1))
                                    .tint(SaifuTheme.incomeColor)
                            }
                        }
                        .padding(.vertical, 2)
                    }
                }

                Section(s.installmentsSection) {
                    NavigationLink {
                        InstallmentsView()
                    } label: {
                        HStack(spacing: 12) {
                            Image(systemName: "calendar.badge.clock")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(SaifuTheme.brandPrimary)
                                .frame(width: 36, height: 36)
                                .background(SaifuTheme.brandPrimary.opacity(0.14))
                                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))

                            VStack(alignment: .leading, spacing: 2) {
                                Text(s.installmentsTitle)
                                    .font(.body.weight(.medium))
                                Text(instSummary.activePlanCount > 0
                                     ? "\(instSummary.activePlanCount) · \(appState.formatBaseCents(instSummary.remainingPrincipalCents))"
                                     : s.installmentsSubtitle)
                                    .font(.caption.monospacedDigit())
                                    .foregroundStyle(.secondary)
                            }
                        }
                        .padding(.vertical, 2)
                    }
                }
            }
            .saifuGroupedListStyle()
            .navigationTitle(s.tabAssets)
            .toolbar {
                ToolbarItem(placement: .primaryAction) {
                    Button { showingAddAccount = true } label: {
                        Label(s.addAccount, systemImage: "plus")
                    }
                }
            }
            .sheet(isPresented: $showingAddAccount) {
                AccountEditorView(account: nil)
            }
            .sheet(item: $editingAccount) { acc in
                AccountEditorView(account: acc)
            }
        }
    }

    private func accountRow(_ acc: Account) -> some View {
        let color = Color(hex: acc.colorHex)
        return HStack(spacing: 12) {
            Image(systemName: SaifuTheme.sfSymbol(for: acc.iconKey))
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(color)
                .frame(width: 36, height: 36)
                .background(color.opacity(0.14))
                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))

            VStack(alignment: .leading, spacing: 2) {
                Text(acc.name)
                    .font(.body.weight(.medium))
                HStack(spacing: 6) {
                    Text(acc.type.displayName)
                    if !acc.includeInNetWorth {
                        Text("· 不计入净资产")
                    }
                }
                .font(.caption)
                .foregroundStyle(.secondary)
            }

            Spacer()

            VStack(alignment: .trailing, spacing: 2) {
                Text(appState.formatCents(acc.balanceCents, currencyCode: acc.currencyCode))
                    .font(.body.weight(.semibold).monospacedDigit())
                    .foregroundStyle(acc.balanceCents < 0 ? SaifuTheme.expenseColor : .primary)
                if acc.currencyCode.uppercased() != appState.baseCurrencyCode.uppercased() {
                    let converted = appState.convertToBaseCents(acc.balanceCents, fromCurrency: acc.currencyCode)
                    Text("≈ \(appState.formatBaseCents(converted))")
                        .font(.caption2.monospacedDigit())
                        .foregroundStyle(.secondary)
                }
            }
        }
        .padding(.vertical, 2)
        .contentShape(Rectangle())
        .onTapGesture { editingAccount = acc }
        .contextMenu {
            Button {
                editingAccount = acc
            } label: {
                Label("编辑账户", systemImage: "pencil")
            }
        }
    }

    private func creditCardRow(_ status: CreditCardStatus) -> some View {
        let acc = status.account
        let color = Color(hex: acc.colorHex)
        let ratio = min(max(status.utilizationRatio ?? 0, 0), 1)
        let barColor: Color = ratio >= 0.85 ? SaifuTheme.expenseColor : (ratio >= 0.6 ? SaifuTheme.warningColor : color)

        return VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 12) {
                Image(systemName: SaifuTheme.sfSymbol(for: acc.iconKey))
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(color)
                    .frame(width: 36, height: 36)
                    .background(color.opacity(0.14))
                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))

                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 6) {
                        Text(acc.name)
                            .font(.body.weight(.medium))
                        if status.shouldRemindToday {
                            Text("临近还款")
                                .font(.caption2.weight(.semibold))
                                .foregroundStyle(SaifuTheme.expenseColor)
                                .padding(.horizontal, 6)
                                .padding(.vertical, 1.5)
                                .background(SaifuTheme.expenseColor.opacity(0.14))
                                .clipShape(Capsule())
                        }
                    }
                    HStack(spacing: 6) {
                        if let bill = acc.billingDay { Text("账单日 \(bill)日") }
                        if let repay = acc.repaymentDay { Text("· 还款日 \(repay)日") }
                        if acc.billingDay == nil && acc.repaymentDay == nil {
                            Text("点击配置额度与账单日")
                        }
                    }
                    .font(.caption)
                    .foregroundStyle(.secondary)
                }

                Spacer()

                VStack(alignment: .trailing, spacing: 2) {
                    Text(appState.formatCents(acc.balanceCents, currencyCode: acc.currencyCode))
                        .font(.body.weight(.semibold).monospacedDigit())
                        .foregroundStyle(acc.balanceCents < 0 ? SaifuTheme.expenseColor : .primary)
                    if let avail = status.availableCreditCents {
                        Text("可用 \(appState.formatCents(avail, currencyCode: acc.currencyCode))")
                            .font(.caption2.monospacedDigit())
                            .foregroundStyle(.secondary)
                    }
                }
            }

            if let limit = acc.creditLimitCents, limit > 0 {
                VStack(alignment: .leading, spacing: 4) {
                    ProgressView(value: ratio)
                        .tint(barColor)
                    HStack {
                        Text("已用 \(appState.formatCents(status.usedCreditCents, currencyCode: acc.currencyCode)) / 额度 \(appState.formatCents(limit, currencyCode: acc.currencyCode))")
                            .font(.caption2.monospacedDigit())
                            .foregroundStyle(.secondary)
                        Spacer()
                        Text(String(format: "%.0f%%", ratio * 100))
                            .font(.caption2.weight(.medium).monospacedDigit())
                            .foregroundStyle(barColor)
                    }
                }
            }

            if status.daysUntilRepayment != nil || status.interestFreeDaysToday != nil {
                HStack(spacing: 12) {
                    if let days = status.daysUntilRepayment {
                        Label(days == 0 ? "今日为还款日" : "距还款日 \(days) 天", systemImage: "clock")
                            .font(.caption2.monospacedDigit())
                            .foregroundStyle(days <= acc.reminderDaysBefore ? SaifuTheme.warningColor : .secondary)
                    }
                    if let freeDays = status.interestFreeDaysToday {
                        Label("今日刷卡享 \(freeDays) 天免息", systemImage: "sparkles")
                            .font(.caption2.monospacedDigit())
                            .foregroundStyle(SaifuTheme.brandPrimary)
                    }
                }
            }
        }
        .padding(.vertical, 4)
        .contentShape(Rectangle())
        .onTapGesture { editingAccount = acc }
        .contextMenu {
            Button {
                editingAccount = acc
            } label: {
                Label("编辑信用卡配置", systemImage: "pencil")
            }
        }
    }
}

struct AccountEditorView: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    let account: Account?

    @State private var name: String = ""
    @State private var type: AccountType = .digitalWallet
    @State private var currencyCode: String = CurrencyConverter.defaultCurrency
    @State private var balanceText: String = "0"
    @State private var includeInNetWorth: Bool = true

    // Phase 2 Credit Card Fields
    @State private var creditLimitText: String = ""
    @State private var billingDay: Int = 5
    @State private var repaymentDay: Int = 25
    @State private var reminderEnabled: Bool = true
    @State private var reminderDaysBefore: Int = 3

    var body: some View {
        NavigationStack {
            Form {
                Section("基本信息") {
                    TextField("账户名称", text: $name)
                    Picker("账户类型", selection: $type) {
                        ForEach(AccountType.allCases, id: \.self) { t in
                            Text(t.displayName).tag(t)
                        }
                    }
                    Picker("账户币种", selection: $currencyCode) {
                        ForEach(appState.currencyRates) { rate in
                            Text("\(rate.currencyCode) · \(rate.displayName) (\(rate.symbol))")
                                .tag(rate.currencyCode)
                        }
                    }
                }

                Section("余额设置") {
                    TextField("当前余额（元，负债可填负数）", text: $balanceText)
                        .saifuNumericPunctuationKeyboard()
                    Toggle("计入净资产", isOn: $includeInNetWorth)
                }

                if type == .creditCard {
                    Section("信用卡专属配置") {
                        TextField("信用额度（元）", text: $creditLimitText)
                            .saifuDecimalKeyboard()
                        Stepper("账单日：每月 \(billingDay) 日", value: $billingDay, in: 1...31)
                        Stepper("还款日：每月 \(repaymentDay) 日", value: $repaymentDay, in: 1...31)
                        Toggle("开启还款日通知提醒", isOn: $reminderEnabled)
                        if reminderEnabled {
                            Stepper("提前 \(reminderDaysBefore) 天提醒", value: $reminderDaysBefore, in: 0...15)
                        }
                    }
                }
            }
            .formStyle(.grouped)
            .navigationTitle(account == nil ? "新增账户" : "编辑账户")
            .saifuInlineNavigationTitle()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !trimmed.isEmpty else { return }
                        let cents = MoneyFormatter.parseYuanToCents(balanceText) ?? 0
                        var updated = account ?? Account(
                            name: trimmed,
                            type: type,
                            iconKey: type == .creditCard ? "credit_card" : "wallet"
                        )
                        updated.name = trimmed
                        updated.type = type
                        updated.currencyCode = currencyCode
                        updated.balanceCents = cents
                        if account == nil { updated.initialBalanceCents = cents }
                        updated.includeInNetWorth = includeInNetWorth

                        if type == .creditCard {
                            updated.creditLimitCents = MoneyFormatter.parseYuanToCents(creditLimitText).flatMap { $0 > 0 ? $0 : nil }
                            updated.billingDay = billingDay
                            updated.repaymentDay = repaymentDay
                            updated.reminderEnabled = reminderEnabled
                            updated.reminderDaysBefore = reminderDaysBefore
                        } else {
                            updated.creditLimitCents = nil
                            updated.billingDay = nil
                            updated.repaymentDay = nil
                            updated.reminderEnabled = false
                        }
                        appState.saveAccount(updated)
                        dismiss()
                    }
                }
            }
            .onAppear {
                if let account {
                    name = account.name
                    type = account.type
                    currencyCode = account.currencyCode
                    balanceText = MoneyFormatter.formatPlainYuan(account.balanceCents)
                    includeInNetWorth = account.includeInNetWorth
                    if let limit = account.creditLimitCents, limit > 0 {
                        creditLimitText = MoneyFormatter.formatEditableYuan(limit)
                    }
                    billingDay = account.billingDay ?? 5
                    repaymentDay = account.repaymentDay ?? 25
                    reminderEnabled = account.reminderEnabled
                    reminderDaysBefore = account.reminderDaysBefore
                }
            }
        }
        .saifuMacSheetFrame(width: 440, height: 500)
    }
}
