import SwiftUI
import SaifuCore

struct InstallmentsView: View {
    @Environment(SaifuAppState.self) private var appState

    @State private var showingEditor = false
    @State private var editingPlan: InstallmentPlan?
    @State private var settlingPlan: InstallmentPlan?
    @State private var alertMessage: String?

    private var summary: InstallmentSummary {
        appState.installmentSummary
    }

    private var activePlans: [InstallmentPlan] {
        appState.installmentPlans.filter { $0.status == .active }
    }

    private var finishedPlans: [InstallmentPlan] {
        appState.installmentPlans.filter { $0.status != .active }
    }

    var body: some View {
        List {
            Section {
                VStack(alignment: .leading, spacing: 12) {
                    HStack {
                        VStack(alignment: .leading, spacing: 4) {
                            Text("待还剩余本金（\(summary.activePlanCount) 笔进行中）")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                            Text(appState.formatBaseCents(summary.remainingPrincipalCents))
                                .font(.title2.weight(.bold).monospacedDigit())
                        }
                        Spacer()
                        VStack(alignment: .trailing, spacing: 4) {
                            Text("下期应还合计")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                            Text(appState.formatBaseCents(summary.nextPeriodTotalCents))
                                .font(.headline.monospacedDigit())
                                .foregroundStyle(SaifuTheme.expenseColor)
                        }
                    }

                    if summary.remainingTotalWithFeesCents > summary.remainingPrincipalCents {
                        Divider()
                        HStack {
                            Text("含未来手续费总待还")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                            Spacer()
                            Text(appState.formatBaseCents(summary.remainingTotalWithFeesCents))
                                .font(.caption.weight(.semibold).monospacedDigit())
                                .foregroundStyle(.secondary)
                        }
                    }
                }
                .padding(.vertical, 6)
            }

            if appState.installmentPlans.isEmpty {
                Section {
                    ContentUnavailableView {
                        Label("暂无分期计划", systemImage: "calendar.badge.clock")
                    } description: {
                        Text("创建信用卡账单分期或商品分期，自动按期分摊本金与手续费（首期吸收余数分）。")
                    } actions: {
                        Button("新增分期计划") {
                            showingEditor = true
                        }
                        .buttonStyle(.borderedProminent)
                    }
                    .padding(.vertical, 16)
                }
            } else {
                if !activePlans.isEmpty {
                    Section("进行中分期") {
                        ForEach(activePlans) { plan in
                            planCard(plan)
                        }
                    }
                }

                if !finishedPlans.isEmpty {
                    Section("已结清 / 已取消") {
                        ForEach(finishedPlans) { plan in
                            planCard(plan)
                        }
                    }
                }
            }
        }
        .saifuGroupedListStyle()
        .navigationTitle("分期管理")
        .saifuInlineNavigationTitle()
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                Button {
                    showingEditor = true
                } label: {
                    Label("新增分期", systemImage: "plus")
                }
            }
        }
        .sheet(isPresented: $showingEditor) {
            InstallmentPlanEditorView(plan: nil)
        }
        .sheet(item: $editingPlan) { plan in
            InstallmentPlanEditorView(plan: plan)
        }
        .alert("确认提前结清", isPresented: Binding(
            get: { settlingPlan != nil },
            set: { if !$0 { settlingPlan = nil } }
        ), presenting: settlingPlan) { plan in
            Button("取消", role: .cancel) {}
            Button("按剩余本金结清", role: .destructive) {
                do {
                    try appState.settleInstallmentEarly(planId: plan.id)
                    alertMessage = "已按剩余本金提前结清「\(plan.name)」"
                } catch {
                    alertMessage = error.localizedDescription
                }
            }
        } message: { plan in
            let rem = InstallmentCalculator.remainingPrincipalCents(plan: plan)
            let code = appState.allAccountsIncludingArchived.first(where: { $0.id == plan.accountId })?.currencyCode ?? appState.baseCurrencyCode
            Text("将一次性入账剩余本金 \(appState.formatCents(rem, currencyCode: code))，免除剩余未出账期数的手续费。")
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

    private func planCard(_ plan: InstallmentPlan) -> some View {
        let acc = appState.allAccountsIncludingArchived.first(where: { $0.id == plan.accountId })
        let planCurrency = acc?.currencyCode ?? appState.baseCurrencyCode
        let cat = appState.allCategoriesIncludingArchived.first(where: { $0.id == plan.categoryId })
        let progress = plan.totalPeriods > 0 ? Double(plan.completedPeriods) / Double(plan.totalPeriods) : 0
        let nextPeriod = InstallmentCalculator.nextPeriodNumber(plan: plan)
        let nextTotal = nextPeriod.map { InstallmentCalculator.periodTotalCents(plan: plan, periodNumber: $0) }
        let remPrincipal = InstallmentCalculator.remainingPrincipalCents(plan: plan)

        return VStack(alignment: .leading, spacing: 10) {
            HStack {
                VStack(alignment: .leading, spacing: 3) {
                    HStack(spacing: 6) {
                        Text(plan.name)
                            .font(.body.weight(.semibold))
                        statusBadge(plan.status)
                    }
                    HStack(spacing: 6) {
                        if let acc { Text(acc.name) }
                        if let cat { Text("· \(cat.name)") }
                        if plan.autoPost && plan.status == .active {
                            Text("· 自动入账")
                        }
                    }
                    .font(.caption)
                    .foregroundStyle(.secondary)
                }

                Spacer()

                VStack(alignment: .trailing, spacing: 2) {
                    Text(appState.formatCents(plan.totalPrincipalCents, currencyCode: planCurrency))
                        .font(.subheadline.weight(.semibold).monospacedDigit())
                    Text("\(plan.completedPeriods)/\(plan.totalPeriods) 期")
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(.secondary)
                }
            }

            ProgressView(value: min(max(progress, 0), 1))
                .tint(plan.status == .active ? SaifuTheme.brandPrimary : .secondary)

            if plan.status == .active {
                HStack {
                    if let nextPeriod, let nextTotal {
                        Text("第 \(nextPeriod) 期 \(appState.formatCents(nextTotal, currencyCode: planCurrency)) · \(plan.nextDueDateIso)")
                            .font(.caption.monospacedDigit())
                            .foregroundStyle(.secondary)
                    }
                    Spacer()
                    Text("余本 \(appState.formatCents(remPrincipal, currencyCode: planCurrency))")
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(.secondary)
                }

                HStack(spacing: 10) {
                    Button {
                        do {
                            try appState.postNextInstallmentPeriod(planId: plan.id)
                            alertMessage = "已入账「\(plan.name)」第 \(plan.completedPeriods + 1) 期"
                        } catch {
                            alertMessage = error.localizedDescription
                        }
                    } label: {
                        Label("入账下一期", systemImage: "checkmark.circle")
                            .font(.caption.weight(.medium))
                    }
                    .buttonStyle(.borderedProminent)
                    .controlSize(.small)

                    Button {
                        settlingPlan = plan
                    } label: {
                        Text("提前结清")
                            .font(.caption.weight(.medium))
                    }
                    .buttonStyle(.bordered)
                    .controlSize(.small)

                    Spacer()
                }
            }
        }
        .padding(.vertical, 4)
        .contextMenu {
            if plan.status == .active {
                Button {
                    do {
                        try appState.postNextInstallmentPeriod(planId: plan.id)
                        alertMessage = "已入账「\(plan.name)」第 \(plan.completedPeriods + 1) 期"
                    } catch {
                        alertMessage = error.localizedDescription
                    }
                } label: {
                    Label("入账下一期", systemImage: "checkmark.circle")
                }
                Button {
                    settlingPlan = plan
                } label: {
                    Label("按剩余本金提前结清", systemImage: "bolt.circle")
                }
                Button {
                    editingPlan = plan
                } label: {
                    Label("编辑分期", systemImage: "pencil")
                }
                Button(role: .destructive) {
                    appState.cancelInstallmentPlan(planId: plan.id)
                } label: {
                    Label("取消分期", systemImage: "xmark.circle")
                }
            }
            Button(role: .destructive) {
                appState.deleteInstallmentPlan(planId: plan.id)
            } label: {
                Label("删除记录", systemImage: "trash")
            }
        }
    }

    @ViewBuilder
    private func statusBadge(_ status: InstallmentStatus) -> some View {
        let (title, color): (String, Color) = {
            switch status {
            case .active: return ("进行中", SaifuTheme.brandPrimary)
            case .completed: return ("已结清", SaifuTheme.incomeColor)
            case .cancelled: return ("已取消", .secondary)
            }
        }()
        Text(title)
            .font(.caption2.weight(.medium))
            .foregroundStyle(color)
            .padding(.horizontal, 6)
            .padding(.vertical, 2)
            .background(color.opacity(0.14))
            .clipShape(Capsule())
    }
}

struct InstallmentPlanEditorView: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    let plan: InstallmentPlan?

    @State private var name: String = ""
    @State private var accountId: Int64 = 1
    @State private var categoryId: Int64 = 3
    @State private var principalText: String = ""
    @State private var totalPeriods: Int = 12
    @State private var completedPeriods: Int = 0
    @State private var feeText: String = "0"
    @State private var startDate: Date = Date()
    @State private var autoPost: Bool = true
    @State private var note: String = ""
    @State private var errorMessage: String?

    private var selectableAccounts: [Account] {
        let preservedId = plan?.accountId
        return appState.allAccountsIncludingArchived.filter { !$0.isArchived || $0.id == preservedId }
    }

    private var selectedAccountCurrency: String {
        appState.allAccountsIncludingArchived.first(where: { $0.id == accountId })?.currencyCode
            ?? appState.baseCurrencyCode
    }

    private var expenseCategories: [(id: Int64, label: String)] {
        var result: [(id: Int64, label: String)] = []
        for parent in appState.categories where parent.type == .expense {
            result.append((id: parent.id, label: parent.name))
            for child in appState.subCategories(for: parent.id) {
                result.append((id: child.id, label: "\(parent.name) · \(child.name)"))
            }
        }
        if let preservedCatId = plan?.categoryId,
           !result.contains(where: { $0.id == preservedCatId }),
           let archivedCat = appState.allCategoriesIncludingArchived.first(where: { $0.id == preservedCatId }) {
            result.append((id: archivedCat.id, label: "\(archivedCat.name)（已归档）"))
        }
        return result
    }

    private var previewPlan: InstallmentPlan? {
        guard let cents = MoneyFormatter.parseYuanToCents(principalText), cents > 0 else { return nil }
        let fee = MoneyFormatter.parseYuanToCents(feeText) ?? 0
        let iso = CalendarDate.from(date: startDate).isoString
        return InstallmentPlan(
            name: name.isEmpty ? "预览" : name,
            accountId: accountId,
            categoryId: categoryId,
            totalPrincipalCents: cents,
            totalPeriods: totalPeriods,
            completedPeriods: min(completedPeriods, totalPeriods - 1),
            feePerPeriodCents: max(fee, 0),
            startDateIso: iso,
            nextDueDateIso: iso
        )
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

                Section("分期信息") {
                    TextField("分期名称（如：MacBook Pro 分期）", text: $name)

                    Picker("关联账户", selection: $accountId) {
                        ForEach(selectableAccounts) { acc in
                            Text(acc.isArchived ? "\(acc.name)（已归档）" : acc.name).tag(acc.id)
                        }
                    }

                    Picker("支出分类", selection: $categoryId) {
                        ForEach(expenseCategories, id: \.id) { item in
                            Text(item.label).tag(item.id)
                        }
                    }

                    TextField("分期总本金（元）", text: $principalText)
                        .saifuDecimalKeyboard()

                    TextField("每期手续费（元，免息填 0）", text: $feeText)
                        .saifuDecimalKeyboard()
                }

                Section("期数与时间") {
                    Stepper("总期数：\(totalPeriods) 期", value: $totalPeriods, in: 2...120)
                        .onChange(of: totalPeriods) { _, newValue in
                            if completedPeriods >= newValue {
                                completedPeriods = max(newValue - 1, 0)
                            }
                        }

                    HStack(spacing: 8) {
                        ForEach([3, 6, 12, 24, 36], id: \.self) { preset in
                            Button("\(preset)期") {
                                totalPeriods = preset
                            }
                            .buttonStyle(.bordered)
                            .controlSize(.small)
                            .tint(totalPeriods == preset ? SaifuTheme.brandPrimary : .secondary)
                        }
                    }

                    Stepper("已还期数：\(completedPeriods) 期", value: $completedPeriods, in: 0...max(totalPeriods - 1, 0))

                    DatePicker("首期账单日", selection: $startDate, displayedComponents: .date)
                    Toggle("到期自动入账", isOn: $autoPost)
                    TextField("备注（可选）", text: $note)
                }

                if let preview = previewPlan {
                    let p1 = InstallmentCalculator.periodPrincipalCents(plan: preview, periodNumber: 1)
                    let p2 = InstallmentCalculator.periodPrincipalCents(plan: preview, periodNumber: 2)
                    let t1 = InstallmentCalculator.periodTotalCents(plan: preview, periodNumber: 1)
                    Section("分摊预览（首期吸收余数分）") {
                        LabeledContent("首期应还", value: appState.formatCents(t1, currencyCode: selectedAccountCurrency))
                        if p1 != p2 {
                            LabeledContent("首期本金 / 后续每期本金", value: "\(appState.formatCents(p1, currencyCode: selectedAccountCurrency)) / \(appState.formatCents(p2, currencyCode: selectedAccountCurrency))")
                        } else {
                            LabeledContent("每期本金", value: appState.formatCents(p2, currencyCode: selectedAccountCurrency))
                        }
                    }
                }
            }
            .formStyle(.grouped)
            .navigationTitle(plan == nil ? "新增分期计划" : "编辑分期计划")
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
        if let plan {
            name = plan.name
            accountId = plan.accountId
            categoryId = plan.categoryId
            principalText = MoneyFormatter.formatEditableYuan(plan.totalPrincipalCents)
            totalPeriods = plan.totalPeriods
            completedPeriods = plan.completedPeriods
            feeText = MoneyFormatter.formatEditableYuan(plan.feePerPeriodCents)
            startDate = CalendarDate(isoString: plan.startDateIso)?.toDate() ?? Date()
            autoPost = plan.autoPost
            note = plan.note
        } else {
            accountId = appState.accounts.first(where: { $0.type == .creditCard })?.id
                ?? appState.accounts.first?.id ?? 1
            categoryId = expenseCategories.first(where: { $0.id == 3 })?.id
                ?? expenseCategories.first?.id ?? 1
        }
    }

    private func save() {
        guard let principalCents = MoneyFormatter.parseYuanToCents(principalText), principalCents > 0 else {
            errorMessage = "请输入大于 0 的分期本金"
            return
        }
        let feeCents = max(MoneyFormatter.parseYuanToCents(feeText) ?? 0, 0)
        let startIso = CalendarDate.from(date: startDate).isoString
        let nextDue = InstallmentCalculator.dueDateForPeriod(startDateIso: startIso, periodNumber: completedPeriods + 1).isoString

        let scheduleChanged = plan == nil
            || plan?.startDateIso != startIso
            || plan?.completedPeriods != completedPeriods
        let resolvedNextDue = scheduleChanged ? nextDue : (plan?.nextDueDateIso ?? nextDue)

        let model = InstallmentPlan(
            id: plan?.id ?? 0,
            ledgerId: plan?.ledgerId ?? appState.activeLedger.id,
            name: name.trimmingCharacters(in: .whitespacesAndNewlines),
            accountId: accountId,
            categoryId: categoryId,
            totalPrincipalCents: principalCents,
            totalPeriods: totalPeriods,
            completedPeriods: completedPeriods,
            feePerPeriodCents: feeCents,
            startDateIso: startIso,
            nextDueDateIso: resolvedNextDue,
            autoPost: autoPost,
            status: plan?.status ?? .active,
            note: note.trimmingCharacters(in: .whitespacesAndNewlines),
            createdAtEpochMs: plan?.createdAtEpochMs ?? 0
        )

        do {
            try appState.saveInstallmentPlan(model)
            dismiss()
        } catch {
            errorMessage = error.localizedDescription
        }
    }
}
