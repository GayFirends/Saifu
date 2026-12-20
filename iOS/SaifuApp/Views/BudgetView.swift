import SwiftUI
import SaifuCore

struct BudgetView: View {
    @Environment(SaifuAppState.self) private var appState

    @State private var showingEditor = false
    @State private var editingCategoryId: Int64?
    @State private var limitInput: String = ""

    private var period: BudgetPeriod { appState.currentBudgetPeriod() }
    private var progressList: [BudgetProgress] { appState.budgetProgressList(for: period) }

    var body: some View {
        List {
            Section("预算周期与发薪日") {
                Stepper(
                    "每月起始日：\(appState.budgetStartDay) 日",
                    value: Binding(
                        get: { appState.budgetStartDay },
                        set: { appState.updateBudgetStartDay($0) }
                    ),
                    in: 1...31
                )
                HStack {
                    Text("当前周期")
                    Spacer()
                    Text("\(formatShortDate(period.startDate)) ~ \(formatShortDate(period.endDateInclusive))")
                        .foregroundStyle(.secondary)
                }
            }

            Section("当前周期预算") {
                if progressList.isEmpty {
                    Text("暂未设置预算，点击右上角「+」添加月度总预算或分类预算。")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                } else {
                    ForEach(progressList) { item in
                        VStack(alignment: .leading, spacing: 8) {
                            HStack {
                                Text(item.category?.name ?? "月度总预算")
                                    .font(.headline)
                                if item.isInherited {
                                    Text("沿用")
                                        .font(.caption2)
                                        .padding(.horizontal, 6)
                                        .padding(.vertical, 2)
                                        .background(Color(.secondarySystemFill))
                                        .clipShape(Capsule())
                                }
                                Spacer()
                                Text(alertLabel(item.alertLevel))
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(alertColor(item.alertLevel))
                            }

                            ProgressView(value: min(item.usageRatio, 1.0))
                                .tint(alertColor(item.alertLevel))

                            HStack {
                                Text("已用 \(MoneyFormatter.formatCents(item.spentCents))")
                                Spacer()
                                Text("限额 \(MoneyFormatter.formatCents(item.budget.limitCents))")
                            }
                            .font(.caption.monospacedDigit())
                            .foregroundStyle(.secondary)
                        }
                        .padding(.vertical, 4)
                    }
                }
            }
        }
        .listStyle(.insetGrouped)
        .navigationTitle("预算管理")
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    editingCategoryId = nil
                    limitInput = ""
                    showingEditor = true
                } label: {
                    Image(systemName: "plus")
                }
            }
        }
        .sheet(isPresented: $showingEditor) {
            NavigationStack {
                Form {
                    Picker("预算对象", selection: $editingCategoryId) {
                        Text("月度总预算").tag(Int64?.none)
                        ForEach(appState.categories.filter { $0.type == .expense }) { cat in
                            Text(cat.name).tag(Int64?.some(cat.id))
                        }
                    }
                    TextField("预算上限（元，填 0 表示清除）", text: $limitInput)
                        .keyboardType(.decimalPad)
                }
                .navigationTitle("设置预算")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("取消") { showingEditor = false }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("保存") {
                            let cents = MoneyFormatter.parseYuanToCents(limitInput) ?? 0
                            appState.saveBudget(
                                yearMonth: period.periodKey,
                                categoryId: editingCategoryId,
                                limitCents: cents
                            )
                            showingEditor = false
                        }
                    }
                }
            }
        }
    }

    private func alertColor(_ level: BudgetAlertLevel) -> Color {
        switch level {
        case .normal: return SaifuTheme.brandPrimary
        case .warning: return SaifuTheme.warningColor
        case .exceeded: return SaifuTheme.expenseColor
        }
    }

    private func alertLabel(_ level: BudgetAlertLevel) -> String {
        switch level {
        case .normal: return "正常"
        case .warning: return "已达 80%"
        case .exceeded: return "已超支"
        }
    }

    private func formatShortDate(_ date: Date) -> String {
        let fmt = DateFormatter()
        fmt.dateFormat = "M/d"
        return fmt.string(from: date)
    }
}
