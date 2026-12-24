import SwiftUI
import SaifuCore

struct RecurringRulesView: View {
    @Environment(SaifuAppState.self) private var appState

    @State private var showingEditor = false
    @State private var editingRule: RecurringRule?
    @State private var alertMessage: String?

    private var activeRules: [RecurringRule] {
        appState.recurringRules.filter { $0.isEnabled }
    }

    private var pausedRules: [RecurringRule] {
        appState.recurringRules.filter { !$0.isEnabled }
    }

    var body: some View {
        List {
            if appState.recurringRules.isEmpty {
                Section {
                    ContentUnavailableView {
                        Label("暂无周期记账规则", systemImage: "repeat")
                    } description: {
                        Text("设置房租、工资、会员订阅等周期规则，应用启动时将自动补记到期账单。")
                    } actions: {
                        Button("新增周期规则") {
                            showingEditor = true
                        }
                        .buttonStyle(.borderedProminent)
                    }
                    .padding(.vertical, 16)
                }
            } else {
                if !activeRules.isEmpty {
                    Section("启用中（\(activeRules.count)）") {
                        ForEach(activeRules) { rule in
                            ruleRow(rule)
                        }
                    }
                }

                if !pausedRules.isEmpty {
                    Section("已暂停 / 已结束（\(pausedRules.count)）") {
                        ForEach(pausedRules) { rule in
                            ruleRow(rule)
                        }
                    }
                }
            }
        }
        .saifuGroupedListStyle()
        .navigationTitle("周期记账")
        .saifuInlineNavigationTitle()
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                Button {
                    showingEditor = true
                } label: {
                    Label("新增规则", systemImage: "plus")
                }
            }
        }
        .sheet(isPresented: $showingEditor) {
            RecurringRuleEditorView(rule: nil)
        }
        .sheet(item: $editingRule) { rule in
            RecurringRuleEditorView(rule: rule)
        }
        .alert("提示", isPresented: Binding(
            get: { alertMessage != nil },
            set: { if !$0 { alertMessage = nil } }
        )) {
            Button("好", role: .cancel) {}
        } message: {
            Text(alertMessage ?? "")
        }
    }

    private func ruleRow(_ rule: RecurringRule) -> some View {
        let cat = rule.categoryId.flatMap { id in appState.allCategoriesIncludingArchived.first(where: { $0.id == id }) }
        let acc = appState.allAccountsIncludingArchived.first(where: { $0.id == rule.accountId })
        let toAcc = rule.toAccountId.flatMap { id in appState.allAccountsIncludingArchived.first(where: { $0.id == id }) }
        let iconName = rule.type == .transfer ? "arrow.left.arrow.right" : SaifuTheme.sfSymbol(for: cat?.iconKey ?? "other")
        let iconColor = rule.type == .transfer ? SaifuTheme.transferColor : Color(hex: cat?.colorHex ?? "#0D7A6F")

        return HStack(spacing: 12) {
            Image(systemName: iconName)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(iconColor)
                .frame(width: 36, height: 36)
                .background(iconColor.opacity(0.14))
                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))

            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: 6) {
                    Text(rule.name)
                        .font(.body.weight(.medium))
                    Text(RecurringScheduleCalculator.frequencyLabel(rule))
                        .font(.caption2.weight(.medium))
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(SaifuTheme.controlFill)
                        .clipShape(Capsule())
                }

                HStack(spacing: 6) {
                    if let acc {
                        if rule.type == .transfer, let toAcc {
                            Text("\(acc.name) → \(toAcc.name)")
                        } else {
                            Text(acc.name)
                        }
                    }
                    Text("· 下次 \(rule.nextRunDateIso)")
                }
                .font(.caption)
                .foregroundStyle(.secondary)
            }

            Spacer(minLength: 8)

            VStack(alignment: .trailing, spacing: 4) {
                Text(formattedAmount(rule))
                    .font(.subheadline.weight(.semibold).monospacedDigit())
                    .foregroundStyle(amountColor(rule.type))

                Toggle("", isOn: Binding(
                    get: { rule.isEnabled },
                    set: { newValue in
                        var updated = rule
                        updated.isEnabled = newValue
                        do {
                            try appState.saveRecurringRule(updated)
                        } catch {
                            alertMessage = error.localizedDescription
                        }
                    }
                ))
                .labelsHidden()
                .controlSize(.small)
            }
        }
        .padding(.vertical, 3)
        .contentShape(Rectangle())
        .onTapGesture {
            editingRule = rule
        }
        .swipeActions(edge: .leading, allowsFullSwipe: false) {
            Button {
                executeNow(rule)
            } label: {
                Label("立即入账", systemImage: "play.fill")
            }
            .tint(SaifuTheme.brandPrimary)
        }
        .swipeActions(edge: .trailing, allowsFullSwipe: true) {
            Button(role: .destructive) {
                appState.deleteRecurringRule(id: rule.id)
            } label: {
                Label("删除", systemImage: "trash")
            }
            Button {
                editingRule = rule
            } label: {
                Label("编辑", systemImage: "pencil")
            }
            .tint(.orange)
        }
        .contextMenu {
            Button {
                executeNow(rule)
            } label: {
                Label("立即入账一笔", systemImage: "play.circle")
            }
            Button {
                editingRule = rule
            } label: {
                Label("编辑规则", systemImage: "pencil")
            }
            Button(role: .destructive) {
                appState.deleteRecurringRule(id: rule.id)
            } label: {
                Label("删除规则", systemImage: "trash")
            }
        }
    }

    private func executeNow(_ rule: RecurringRule) {
        do {
            try appState.runRecurringRuleNow(id: rule.id)
            alertMessage = "已立即入账「\(rule.name)」"
        } catch {
            alertMessage = error.localizedDescription
        }
    }

    private func formattedAmount(_ rule: RecurringRule) -> String {
        let code = appState.allAccountsIncludingArchived.first(where: { $0.id == rule.accountId })?.currencyCode ?? appState.baseCurrencyCode
        let formatted = appState.formatCents(rule.amountCents, currencyCode: code)
        switch rule.type {
        case .expense: return "-" + formatted
        case .income, .refund: return "+" + formatted
        case .transfer: return formatted
        }
    }

    private func amountColor(_ type: TransactionType) -> Color {
        switch type {
        case .expense: return .primary
        case .income, .refund: return SaifuTheme.incomeColor
        case .transfer: return SaifuTheme.transferColor
        }
    }
}

struct RecurringRuleEditorView: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    let rule: RecurringRule?

    @State private var name: String = ""
    @State private var type: TransactionType = .expense
    @State private var amountText: String = ""
    @State private var categoryId: Int64 = 1
    @State private var accountId: Int64 = 1
    @State private var toAccountId: Int64 = 2
    @State private var frequency: RecurrenceFrequency = .monthly
    @State private var interval: Int = 1
    @State private var dayOfMonth: Int = CalendarDate.today().day
    @State private var dayOfWeek: Int = CalendarDate.today().isoWeekday
    @State private var startDate: Date = Date()
    @State private var hasEndDate: Bool = false
    @State private var endDate: Date = Calendar.current.date(byAdding: .year, value: 1, to: Date()) ?? Date()
    @State private var note: String = ""
    @State private var isEnabled: Bool = true
    @State private var errorMessage: String?

    private var selectableAccounts: [Account] {
        var preserved: Set<Int64> = []
        if let rule {
            preserved.insert(rule.accountId)
            if let toId = rule.toAccountId { preserved.insert(toId) }
        }
        return appState.allAccountsIncludingArchived.filter { !$0.isArchived || preserved.contains($0.id) }
    }

    private var selectableCategories: [(id: Int64, label: String)] {
        let target: CategoryType = type == .income ? .income : .expense
        var items: [(id: Int64, label: String)] = []
        for parent in appState.categories where parent.type == target {
            items.append((id: parent.id, label: parent.name))
            for child in appState.subCategories(for: parent.id) {
                items.append((id: child.id, label: "\(parent.name) · \(child.name)"))
            }
        }
        if let preservedCatId = rule?.categoryId,
           !items.contains(where: { $0.id == preservedCatId }),
           let archivedCat = appState.allCategoriesIncludingArchived.first(where: { $0.id == preservedCatId && $0.type == target }) {
            items.append((id: archivedCat.id, label: "\(archivedCat.name)（已归档）"))
        }
        return items
    }

    private var weekdayNames: [(Int, String)] {
        [(1, "周一"), (2, "周二"), (3, "周三"), (4, "周四"), (5, "周五"), (6, "周六"), (7, "周日")]
    }

    var body: some View {
        NavigationStack {
            Form {
                if let errorMessage {
                    Section {
                        Text(errorMessage)
                            .font(.caption)
                            .foregroundStyle(SaifuTheme.expenseColor)
                    }
                }

                Section("基本信息") {
                    TextField("规则名称（如：房租、发工资）", text: $name)

                    Picker("交易类型", selection: $type) {
                        Text("支出").tag(TransactionType.expense)
                        Text("收入").tag(TransactionType.income)
                        Text("转账").tag(TransactionType.transfer)
                    }
                    .pickerStyle(.segmented)
                    .onChange(of: type) { _, _ in
                        if type != .transfer, !selectableCategories.contains(where: { $0.id == categoryId }) {
                            categoryId = selectableCategories.first?.id ?? 1
                        }
                    }

                    TextField("金额（元）", text: $amountText)
                        .saifuDecimalKeyboard()

                    if type != .transfer {
                        Picker("分类", selection: $categoryId) {
                            ForEach(selectableCategories, id: \.id) { item in
                                Text(item.label).tag(item.id)
                            }
                        }
                    }

                    Picker(type == .transfer ? "转出账户" : "账户", selection: $accountId) {
                        ForEach(selectableAccounts) { acc in
                            Text(acc.isArchived ? "\(acc.name)（已归档）" : acc.name).tag(acc.id)
                        }
                    }

                    if type == .transfer {
                        Picker("转入账户", selection: $toAccountId) {
                            ForEach(selectableAccounts) { acc in
                                Text(acc.isArchived ? "\(acc.name)（已归档）" : acc.name).tag(acc.id)
                            }
                        }
                    }
                }

                Section("重复周期") {
                    Picker("重复频率", selection: $frequency) {
                        Text("按天").tag(RecurrenceFrequency.daily)
                        Text("每个工作日").tag(RecurrenceFrequency.workdays)
                        Text("按周").tag(RecurrenceFrequency.weekly)
                        Text("按月").tag(RecurrenceFrequency.monthly)
                        Text("按年").tag(RecurrenceFrequency.yearly)
                    }

                    if frequency != .workdays {
                        Stepper("重复间隔：每 \(interval) 个周期", value: $interval, in: 1...24)
                    }

                    if frequency == .weekly {
                        Picker("每周几执行", selection: $dayOfWeek) {
                            ForEach(weekdayNames, id: \.0) { item in
                                Text(item.1).tag(item.0)
                            }
                        }
                    } else if frequency == .monthly || frequency == .yearly {
                        Stepper("每月 \(dayOfMonth) 日执行", value: $dayOfMonth, in: 1...31)
                    }

                    DatePicker("开始日期", selection: $startDate, displayedComponents: .date)

                    Toggle("设置结束日期", isOn: $hasEndDate)
                    if hasEndDate {
                        DatePicker("结束日期", selection: $endDate, displayedComponents: .date)
                    }
                }

                Section("备注与状态") {
                    TextField("备注（可选）", text: $note)
                    Toggle("启用该周期规则", isOn: $isEnabled)
                }
            }
            .formStyle(.grouped)
            .navigationTitle(rule == nil ? "新增周期规则" : "编辑周期规则")
            .saifuInlineNavigationTitle()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") { save() }
                }
            }
            .onAppear(perform: loadInitial)
        }
        .saifuMacSheetFrame(width: 480, height: 600)
    }

    private func loadInitial() {
        if let rule {
            name = rule.name
            type = rule.type == .refund ? .expense : rule.type
            amountText = MoneyFormatter.formatEditableYuan(rule.amountCents)
            categoryId = rule.categoryId ?? selectableCategories.first?.id ?? 1
            accountId = rule.accountId
            toAccountId = rule.toAccountId ?? appState.accounts.last?.id ?? 1
            frequency = rule.frequency
            interval = rule.interval
            dayOfMonth = rule.dayOfMonth ?? CalendarDate(isoString: rule.startDateIso)?.day ?? 1
            dayOfWeek = rule.dayOfWeek ?? CalendarDate(isoString: rule.startDateIso)?.isoWeekday ?? 1
            startDate = CalendarDate(isoString: rule.startDateIso)?.toDate() ?? Date()
            if let endIso = rule.endDateIso, let parsed = CalendarDate(isoString: endIso) {
                hasEndDate = true
                endDate = parsed.toDate()
            }
            note = rule.note
            isEnabled = rule.isEnabled
        } else {
            categoryId = selectableCategories.first?.id ?? 1
            accountId = appState.accounts.first?.id ?? 1
            toAccountId = appState.accounts.count > 1 ? appState.accounts[1].id : accountId
        }
    }

    private func save() {
        guard let cents = MoneyFormatter.parseYuanToCents(amountText), cents > 0 else {
            errorMessage = "请输入大于 0 的金额"
            return
        }
        let startCal = CalendarDate.from(date: startDate)
        let endCal = hasEndDate ? CalendarDate.from(date: endDate) : nil
        let initialNext = RecurringScheduleCalculator.computeInitialNextRunDate(
            frequency: frequency,
            startDate: startCal,
            dayOfMonth: (frequency == .monthly || frequency == .yearly) ? dayOfMonth : nil,
            dayOfWeek: frequency == .weekly ? dayOfWeek : nil
        )

        let effectiveInterval = frequency == .workdays ? 1 : interval
        let effectiveDom = (frequency == .monthly || frequency == .yearly) ? dayOfMonth : nil
        let effectiveDow = frequency == .weekly ? dayOfWeek : nil
        let scheduleChanged = rule == nil
            || rule?.frequency != frequency
            || rule?.interval != effectiveInterval
            || rule?.dayOfMonth != effectiveDom
            || rule?.dayOfWeek != effectiveDow
            || rule?.startDateIso != startCal.isoString
        let resolvedNextRun = scheduleChanged ? initialNext.isoString : (rule?.nextRunDateIso ?? initialNext.isoString)

        let updated = RecurringRule(
            id: rule?.id ?? 0,
            ledgerId: rule?.ledgerId ?? appState.activeLedger.id,
            name: name.trimmingCharacters(in: .whitespacesAndNewlines),
            type: type,
            amountCents: cents,
            categoryId: type == .transfer ? nil : categoryId,
            accountId: accountId,
            toAccountId: type == .transfer ? toAccountId : nil,
            note: note.trimmingCharacters(in: .whitespacesAndNewlines),
            tagIds: rule?.tagIds ?? [],
            frequency: frequency,
            interval: effectiveInterval,
            dayOfMonth: effectiveDom,
            dayOfWeek: effectiveDow,
            startDateIso: startCal.isoString,
            endDateIso: endCal?.isoString,
            nextRunDateIso: resolvedNextRun,
            lastRunDateIso: rule?.lastRunDateIso,
            isEnabled: isEnabled,
            createdAtEpochMs: rule?.createdAtEpochMs ?? 0
        )

        do {
            try appState.saveRecurringRule(updated)
            dismiss()
        } catch {
            errorMessage = error.localizedDescription
        }
    }
}
