import SwiftUI
import SaifuCore

struct SavingsGoalsView: View {
    @Environment(SaifuAppState.self) private var appState

    @State private var showingCreateSheet = false
    @State private var editingGoal: SavingsGoal?
    @State private var contributingGoal: SavingsGoalProgress?
    @State private var historyGoal: SavingsGoal?
    @State private var errorMessage: String?

    private var allProgress: [SavingsGoalProgress] {
        appState.savingsGoalProgressList
    }

    private var activeGoals: [SavingsGoalProgress] {
        allProgress.filter { $0.goal.status == .active }
    }

    private var completedGoals: [SavingsGoalProgress] {
        allProgress.filter { $0.goal.status == .completed }
    }

    private var archivedGoals: [SavingsGoalProgress] {
        allProgress.filter { $0.goal.status == .archived }
    }

    private var summary: SavingsGoalsSummary {
        appState.savingsGoalsSummary
    }

    var body: some View {
        List {
            // Overview Card
            Section {
                VStack(alignment: .leading, spacing: 14) {
                    HStack(alignment: .top) {
                        VStack(alignment: .leading, spacing: 4) {
                            HStack(spacing: 6) {
                                Text("已累计存入")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                Text(summary.baseCurrencyCode)
                                    .font(.caption2.weight(.semibold))
                                    .padding(.horizontal, 6)
                                    .padding(.vertical, 1.5)
                                    .background(SaifuTheme.controlFill, in: Capsule())
                                    .foregroundStyle(.secondary)
                            }
                            Text(appState.formatBaseCents(summary.totalSavedCents))
                                .font(.system(size: 30, weight: .bold, design: .rounded).monospacedDigit())
                                .foregroundStyle(.primary)
                        }
                        Spacer()
                        VStack(alignment: .trailing, spacing: 4) {
                            Text("总进度")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                            Text(String(format: "%.0f%%", summary.overallProgressRatio * 100))
                                .font(.title2.weight(.bold).monospacedDigit())
                                .foregroundStyle(SaifuTheme.brandPrimary)
                        }
                    }

                    ProgressView(value: summary.overallProgressRatio)
                        .tint(SaifuTheme.brandPrimary)

                    HStack {
                        Label("进行中 \(summary.activeGoalCount)", systemImage: "target")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        Spacer()
                        Label("已达成 \(summary.completedGoalCount)", systemImage: "checkmark.seal.fill")
                            .font(.caption)
                            .foregroundStyle(SaifuTheme.incomeColor)
                        Spacer()
                        Text("目标 \(appState.formatBaseCents(summary.totalTargetCents))")
                            .font(.caption.monospacedDigit())
                            .foregroundStyle(.secondary)
                    }
                }
                .padding(.vertical, 6)
            }

            if allProgress.isEmpty {
                Section {
                    ContentUnavailableView {
                        Label("还没有存钱目标", systemImage: "target")
                    } description: {
                        Text("创建应急备用金、旅行基金或心愿单，支持手动存取或自动追踪指定账户余额，并预测达成日期。")
                    } actions: {
                        Button("新建存钱目标") {
                            showingCreateSheet = true
                        }
                        .buttonStyle(.borderedProminent)
                    }
                    .listRowBackground(Color.clear)
                }
            } else {
                if !activeGoals.isEmpty {
                    Section("进行中（\(activeGoals.count)）") {
                        ForEach(activeGoals) { progress in
                            goalRow(progress)
                        }
                    }
                }

                if !completedGoals.isEmpty {
                    Section("已达成（\(completedGoals.count)）") {
                        ForEach(completedGoals) { progress in
                            goalRow(progress)
                        }
                    }
                }

                if !archivedGoals.isEmpty {
                    Section("已归档（\(archivedGoals.count)）") {
                        ForEach(archivedGoals) { progress in
                            goalRow(progress)
                                .opacity(0.7)
                        }
                    }
                }
            }
        }
        .saifuGroupedListStyle()
        .navigationTitle(appState.strings.savingsGoalsTitle)
        .saifuInlineNavigationTitle()
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                Button {
                    showingCreateSheet = true
                } label: {
                    Label("新建目标", systemImage: "plus")
                }
            }
        }
        .sheet(isPresented: $showingCreateSheet) {
            SavingsGoalEditorSheet(existing: nil)
                .environment(appState)
        }
        .sheet(item: $editingGoal) { goal in
            SavingsGoalEditorSheet(existing: goal)
                .environment(appState)
        }
        .sheet(item: $contributingGoal) { progress in
            SavingsContributionSheet(progress: progress)
                .environment(appState)
        }
        .sheet(item: $historyGoal) { goal in
            SavingsContributionsHistorySheet(goal: goal)
                .environment(appState)
        }
        .alert("操作提示", isPresented: Binding(
            get: { errorMessage != nil },
            set: { if !$0 { errorMessage = nil } }
        )) {
            Button("确定", role: .cancel) {}
        } message: {
            Text(errorMessage ?? "")
        }
    }

    @ViewBuilder
    private func goalRow(_ progress: SavingsGoalProgress) -> some View {
        let goal = progress.goal
        let tint = Color(hex: goal.colorHex)
        let isCompleted = goal.status == .completed || progress.remainingCents == 0

        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 12) {
                ZStack {
                    RoundedRectangle(cornerRadius: 10, style: .continuous)
                        .fill(tint.opacity(0.15))
                        .frame(width: 40, height: 40)
                    Image(systemName: SaifuTheme.sfSymbol(for: goal.iconKey))
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(tint)
                }

                VStack(alignment: .leading, spacing: 3) {
                    HStack(spacing: 6) {
                        Text(goal.name)
                            .font(.body.weight(.semibold))
                            .foregroundStyle(.primary)
                            .lineLimit(1)
                        if isCompleted {
                            Text("已达成")
                                .font(.caption2.weight(.semibold))
                                .padding(.horizontal, 6)
                                .padding(.vertical, 1.5)
                                .background(SaifuTheme.incomeColor.opacity(0.15), in: Capsule())
                                .foregroundStyle(SaifuTheme.incomeColor)
                        } else if goal.status == .active {
                            Text(progress.isOnTrack ? "按计划" : "需加速")
                                .font(.caption2.weight(.semibold))
                                .padding(.horizontal, 6)
                                .padding(.vertical, 1.5)
                                .background((progress.isOnTrack ? SaifuTheme.brandPrimary : SaifuTheme.warningColor).opacity(0.15), in: Capsule())
                                .foregroundStyle(progress.isOnTrack ? SaifuTheme.brandPrimary : SaifuTheme.warningColor)
                        }
                    }

                    HStack(spacing: 6) {
                        if let accName = progress.linkedAccountName {
                            Label("绑定：\(accName)", systemImage: "link")
                                .font(.caption)
                                .foregroundStyle(SaifuTheme.transferColor)
                        } else {
                            Text("手动存取 · \(goal.currencyCode)")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                        if let targetDate = goal.targetDateIso, !targetDate.isEmpty {
                            Text("· 截止 \(targetDate)")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                    }
                }

                Spacer()

                Text(String(format: "%.0f%%", progress.progressRatio * 100))
                    .font(.headline.weight(.bold).monospacedDigit())
                    .foregroundStyle(isCompleted ? SaifuTheme.incomeColor : tint)
            }

            ProgressView(value: progress.progressRatio)
                .tint(isCompleted ? SaifuTheme.incomeColor : tint)

            HStack {
                Text("\(appState.formatCents(progress.effectiveSavedCents, currencyCode: goal.currencyCode)) / \(appState.formatCents(goal.targetAmountCents, currencyCode: goal.currencyCode))")
                    .font(.caption.weight(.medium).monospacedDigit())
                    .foregroundStyle(.primary)
                Spacer()
                if progress.remainingCents > 0 {
                    Text("还差 \(appState.formatCents(progress.remainingCents, currencyCode: goal.currencyCode))")
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(.secondary)
                }
            }

            if !isCompleted && (progress.estimatedCompletionDateIso != nil || progress.requiredMonthlyCents != nil || goal.monthlyPlanCents > 0) {
                HStack(spacing: 12) {
                    if let est = progress.estimatedCompletionDateIso {
                        Label("预计 \(est)", systemImage: "calendar.badge.clock")
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                    }
                    if let req = progress.requiredMonthlyCents, req > 0 {
                        Label("需月存 \(appState.formatCents(req, currencyCode: goal.currencyCode))", systemImage: "chart.line.uptrend.xyaxis")
                            .font(.caption2.monospacedDigit())
                            .foregroundStyle(.secondary)
                    } else if goal.monthlyPlanCents > 0 {
                        Label("定投 \(appState.formatCents(goal.monthlyPlanCents, currencyCode: goal.currencyCode))/月", systemImage: "repeat")
                            .font(.caption2.monospacedDigit())
                            .foregroundStyle(.secondary)
                    }
                }
            }

            if !progress.isLinkedToAccount && goal.status != .archived {
                HStack(spacing: 8) {
                    Button {
                        contributingGoal = progress
                    } label: {
                        Label("\(appState.strings.deposit) / \(appState.strings.withdraw)", systemImage: "plus.forwardslash.minus")
                            .font(.caption.weight(.medium))
                    }
                    .buttonStyle(.bordered)
                    .controlSize(.small)
                    .tint(tint)

                    Button {
                        historyGoal = goal
                    } label: {
                        let count = appState.contributions(forGoalId: goal.id).count
                        Label("记录 (\(count))", systemImage: "clock.arrow.circlepath")
                            .font(.caption.weight(.medium))
                    }
                    .buttonStyle(.bordered)
                    .controlSize(.small)

                    Spacer()
                }
                .padding(.top, 2)
            }
        }
        .padding(.vertical, 4)
        .contentShape(Rectangle())
        .onTapGesture {
            editingGoal = goal
        }
        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
            Button(role: .destructive) {
                appState.deleteSavingsGoal(id: goal.id)
            } label: {
                Label("删除", systemImage: "trash")
            }

            if goal.status != .archived {
                Button {
                    try? appState.setSavingsGoalStatus(goalId: goal.id, status: .archived)
                } label: {
                    Label("归档", systemImage: "archivebox")
                }
                .tint(.orange)
            } else {
                Button {
                    try? appState.setSavingsGoalStatus(goalId: goal.id, status: .active)
                } label: {
                    Label("恢复", systemImage: "arrow.uturn.backward")
                }
                .tint(SaifuTheme.brandPrimary)
            }
        }
        .contextMenu {
            Button {
                editingGoal = goal
            } label: {
                Label("编辑目标", systemImage: "pencil")
            }
            if !progress.isLinkedToAccount {
                Button {
                    contributingGoal = progress
                } label: {
                    Label("存入 / 取出", systemImage: "plus.forwardslash.minus")
                }
                Button {
                    historyGoal = goal
                } label: {
                    Label("存取流水", systemImage: "clock.arrow.circlepath")
                }
            }
            if goal.status == .active {
                Button {
                    try? appState.setSavingsGoalStatus(goalId: goal.id, status: .completed)
                } label: {
                    Label("标记为已达成", systemImage: "checkmark.seal")
                }
                Button {
                    try? appState.setSavingsGoalStatus(goalId: goal.id, status: .archived)
                } label: {
                    Label("归档目标", systemImage: "archivebox")
                }
            } else {
                Button {
                    try? appState.setSavingsGoalStatus(goalId: goal.id, status: .active)
                } label: {
                    Label("恢复为进行中", systemImage: "arrow.uturn.backward")
                }
            }
            Divider()
            Button(role: .destructive) {
                appState.deleteSavingsGoal(id: goal.id)
            } label: {
                Label("删除目标", systemImage: "trash")
            }
        }
    }
}

// MARK: - Goal Editor Sheet

private struct SavingsGoalEditorSheet: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    let existing: SavingsGoal?

    @State private var name: String = ""
    @State private var iconKey: String = "savings"
    @State private var colorHex: String = "#0F766E"
    @State private var targetAmountText: String = ""
    @State private var savedAmountText: String = "0"
    @State private var monthlyPlanText: String = ""
    @State private var currencyCode: String = CurrencyConverter.defaultCurrency
    @State private var linkedAccountId: Int64? = nil
    @State private var hasTargetDate: Bool = false
    @State private var targetDate: Date = Calendar.current.date(byAdding: .month, value: 6, to: Date()) ?? Date()
    @State private var note: String = ""
    @State private var errorMessage: String?

    private let iconOptions: [(String, String)] = [
        ("savings", "存款"),
        ("wishlist", "心愿"),
        ("travel", "旅行"),
        ("laptop", "数码"),
        ("car", "爱车"),
        ("housing", "购房"),
        ("education", "教育"),
        ("gift", "礼物"),
        ("star", "应急")
    ]

    private let colorOptions: [String] = [
        "#0F766E", "#2563EB", "#7C3AED", "#DB2777",
        "#EA580C", "#D97706", "#16A34A", "#475569"
    ]

    var body: some View {
        NavigationStack {
            Form {
                Section("目标信息") {
                    TextField("目标名称（如：应急基金、日本旅行）", text: $name)
                    Picker("币种", selection: $currencyCode) {
                        ForEach(appState.currencyRates) { rate in
                            Text("\(rate.currencyCode) · \(rate.displayName) (\(rate.symbol))")
                                .tag(rate.currencyCode)
                        }
                    }
                    HStack {
                        Text("目标金额")
                        Spacer()
                        TextField("例如 10000", text: $targetAmountText)
                            .saifuDecimalKeyboard()
                            .multilineTextAlignment(.trailing)
                    }
                    HStack {
                        Text("每月定投计划（可选）")
                        Spacer()
                        TextField("例如 1500", text: $monthlyPlanText)
                            .saifuDecimalKeyboard()
                            .multilineTextAlignment(.trailing)
                    }
                }

                Section {
                    Picker("绑定账户", selection: $linkedAccountId) {
                        Text("不绑定（手动记录存取）").tag(Optional<Int64>.none)
                        ForEach(appState.accounts) { acc in
                            Text("\(acc.name)（\(appState.formatCents(acc.balanceCents, currencyCode: acc.currencyCode))）")
                                .tag(Optional(acc.id))
                        }
                    }
                    if linkedAccountId == nil {
                        HStack {
                            Text("当前已存金额")
                            Spacer()
                            TextField("0", text: $savedAmountText)
                                .saifuDecimalKeyboard()
                                .multilineTextAlignment(.trailing)
                        }
                    }
                } header: {
                    Text("进度来源")
                } footer: {
                    Text(linkedAccountId == nil
                         ? "手动模式下可随时存入/取出并查看历史流水。"
                         : "绑定账户后，目标进度将自动读取该账户实时余额并按汇率折算。")
                }

                Section("达成日期与备注") {
                    Toggle("设定目标达成日期", isOn: $hasTargetDate)
                    if hasTargetDate {
                        DatePicker("目标日期", selection: $targetDate, displayedComponents: .date)
                    }
                    TextField("备注（可选）", text: $note)
                }

                Section("图标与主题色") {
                    LazyVGrid(columns: Array(repeating: GridItem(.flexible()), count: 5), spacing: 10) {
                        ForEach(iconOptions, id: \.0) { key, label in
                            let selected = iconKey == key
                            Button {
                                iconKey = key
                            } label: {
                                VStack(spacing: 4) {
                                    ZStack {
                                        RoundedRectangle(cornerRadius: 10, style: .continuous)
                                            .fill(selected ? Color(hex: colorHex).opacity(0.2) : SaifuTheme.subtleFill)
                                            .frame(width: 40, height: 40)
                                        Image(systemName: SaifuTheme.sfSymbol(for: key))
                                            .font(.system(size: 16, weight: .semibold))
                                            .foregroundStyle(selected ? Color(hex: colorHex) : .secondary)
                                    }
                                    Text(label)
                                        .font(.caption2)
                                        .foregroundStyle(selected ? .primary : .secondary)
                                }
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.vertical, 4)

                    HStack(spacing: 12) {
                        ForEach(colorOptions, id: \.self) { hex in
                            let selected = colorHex.uppercased() == hex.uppercased()
                            Button {
                                colorHex = hex
                            } label: {
                                Circle()
                                    .fill(Color(hex: hex))
                                    .frame(width: 26, height: 26)
                                    .overlay {
                                        if selected {
                                            Image(systemName: "checkmark")
                                                .font(.caption2.bold())
                                                .foregroundStyle(.white)
                                        }
                                    }
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.vertical, 4)
                }

                if let err = errorMessage {
                    Section {
                        Text(err)
                            .font(.footnote)
                            .foregroundStyle(SaifuTheme.expenseColor)
                    }
                }
            }
            .formStyle(.grouped)
            .navigationTitle(existing == nil ? "新建存钱目标" : "编辑存钱目标")
            .saifuInlineNavigationTitle()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(appState.strings.cancel) { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(appState.strings.save) { save() }
                }
            }
            .onAppear {
                if let e = existing {
                    name = e.name
                    iconKey = e.iconKey
                    colorHex = e.colorHex
                    targetAmountText = MoneyFormatter.formatEditableYuan(e.targetAmountCents)
                    savedAmountText = MoneyFormatter.formatEditableYuan(e.savedAmountCents)
                    monthlyPlanText = e.monthlyPlanCents > 0 ? MoneyFormatter.formatEditableYuan(e.monthlyPlanCents) : ""
                    currencyCode = e.currencyCode
                    linkedAccountId = e.linkedAccountId
                    note = e.note
                    if let iso = e.targetDateIso, let calDate = CalendarDate(isoString: iso) {
                        hasTargetDate = true
                        targetDate = calDate.toDate()
                    }
                } else {
                    currencyCode = appState.baseCurrencyCode
                }
            }
        }
        .saifuMacSheetFrame(width: 460, height: 620)
    }

    private func save() {
        guard let targetCents = MoneyFormatter.parseYuanToCents(targetAmountText), targetCents > 0 else {
            errorMessage = "请输入大于 0 的目标金额"
            return
        }
        let savedCents = max(MoneyFormatter.parseYuanToCents(savedAmountText) ?? 0, 0)
        let monthlyCents = max(MoneyFormatter.parseYuanToCents(monthlyPlanText) ?? 0, 0)
        let dateIso = hasTargetDate ? CalendarDate.from(date: targetDate).isoString : nil

        let status: SavingsGoalStatus = {
            if let e = existing, e.status == .archived { return .archived }
            if linkedAccountId == nil && savedCents >= targetCents { return .completed }
            return existing?.status ?? .active
        }()

        let goal = SavingsGoal(
            id: existing?.id ?? 0,
            ledgerId: existing?.ledgerId ?? appState.activeLedger.id,
            name: name,
            iconKey: iconKey,
            colorHex: colorHex,
            targetAmountCents: targetCents,
            savedAmountCents: linkedAccountId == nil ? savedCents : (existing?.savedAmountCents ?? 0),
            currencyCode: currencyCode,
            linkedAccountId: linkedAccountId,
            targetDateIso: dateIso,
            monthlyPlanCents: monthlyCents,
            status: status,
            note: note.trimmingCharacters(in: .whitespacesAndNewlines),
            createdAtEpochMs: existing?.createdAtEpochMs ?? 0
        )

        do {
            _ = try appState.saveSavingsGoal(goal)
            dismiss()
        } catch {
            errorMessage = error.localizedDescription
        }
    }
}

// MARK: - Deposit / Withdraw Sheet

private struct SavingsContributionSheet: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    let progress: SavingsGoalProgress

    @State private var isWithdraw: Bool = false
    @State private var amountText: String = ""
    @State private var occurredAt: Date = Date()
    @State private var note: String = ""
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            Form {
                Section("目标：\(progress.goal.name)") {
                    Picker("操作类型", selection: $isWithdraw) {
                        Text(appState.strings.deposit).tag(false)
                        Text(appState.strings.withdraw).tag(true)
                    }
                    .pickerStyle(.segmented)

                    HStack {
                        Text("金额 (\(progress.goal.currencyCode))")
                        Spacer()
                        TextField("例如 500", text: $amountText)
                            .saifuDecimalKeyboard()
                            .multilineTextAlignment(.trailing)
                    }

                    DatePicker("日期", selection: $occurredAt, displayedComponents: [.date, .hourAndMinute])
                    TextField("备注（如：本月发薪定投）", text: $note)
                }

                Section {
                    LabeledContent("当前已存", value: appState.formatCents(progress.effectiveSavedCents, currencyCode: progress.goal.currencyCode))
                    LabeledContent("目标金额", value: appState.formatCents(progress.goal.targetAmountCents, currencyCode: progress.goal.currencyCode))
                }

                if let err = errorMessage {
                    Section {
                        Text(err)
                            .font(.footnote)
                            .foregroundStyle(SaifuTheme.expenseColor)
                    }
                }
            }
            .formStyle(.grouped)
            .navigationTitle(isWithdraw ? "目标取出" : "存入目标")
            .saifuInlineNavigationTitle()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(appState.strings.cancel) { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(appState.strings.confirm) { submit() }
                }
            }
        }
        .saifuMacSheetFrame(width: 400, height: 420)
    }

    private func submit() {
        guard let cents = MoneyFormatter.parseYuanToCents(amountText), cents > 0 else {
            errorMessage = "请输入大于 0 的金额"
            return
        }
        let signed = isWithdraw ? -cents : cents
        do {
            _ = try appState.recordSavingsContribution(
                goalId: progress.goal.id,
                amountCents: signed,
                note: note,
                date: occurredAt
            )
            dismiss()
        } catch {
            errorMessage = error.localizedDescription
        }
    }
}

// MARK: - Contribution History Sheet

private struct SavingsContributionsHistorySheet: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    let goal: SavingsGoal

    private static let dateFormatter: DateFormatter = {
        let df = DateFormatter()
        df.dateFormat = "yyyy-MM-dd HH:mm"
        return df
    }()

    private var contributions: [SavingsContribution] {
        appState.contributions(forGoalId: goal.id)
    }

    var body: some View {
        NavigationStack {
            List {
                if contributions.isEmpty {
                    ContentUnavailableView(
                        "暂无存取流水",
                        systemImage: "clock.arrow.circlepath",
                        description: Text("存入或取出记录会显示在这里，删除记录会自动回滚已存进度。")
                    )
                    .listRowBackground(Color.clear)
                } else {
                    ForEach(contributions) { item in
                        HStack {
                            VStack(alignment: .leading, spacing: 3) {
                                Text(item.note.isEmpty ? (item.amountCents >= 0 ? "存入" : "取出") : item.note)
                                    .font(.body.weight(.medium))
                                Text(Self.dateFormatter.string(from: Date(timeIntervalSince1970: Double(item.occurredAtEpochMs) / 1000.0)))
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                            Spacer()
                            Text(appState.formatCents(item.amountCents, currencyCode: goal.currencyCode, showPlus: true))
                                .font(.body.weight(.semibold).monospacedDigit())
                                .foregroundStyle(item.amountCents >= 0 ? SaifuTheme.incomeColor : SaifuTheme.expenseColor)
                        }
                        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                            Button(role: .destructive) {
                                appState.deleteSavingsContribution(id: item.id)
                            } label: {
                                Label("删除回滚", systemImage: "trash")
                            }
                        }
                    }
                }
            }
            .saifuGroupedListStyle()
            .navigationTitle("\(goal.name) · 存取流水")
            .saifuInlineNavigationTitle()
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") { dismiss() }
                }
            }
        }
        .saifuMacSheetFrame(width: 440, height: 500)
    }
}
