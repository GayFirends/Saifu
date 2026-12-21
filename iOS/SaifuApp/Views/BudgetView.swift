import SwiftUI
import SaifuCore

struct BudgetView: View {
    @Environment(SaifuAppState.self) private var appState

    @State private var showingEditor = false
    @State private var editingCategoryId: Int64?
    @State private var limitInput: String = ""

    private var period: BudgetPeriod { appState.currentBudgetPeriod() }
    private var progressList: [BudgetProgress] { appState.budgetProgressList(for: period) }
    private var remainingDays: Int? { BudgetCycleCalculator.remainingDaysInclusive(period: period) }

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
                    Text("\(formatShortDate(period.startDate)) – \(formatShortDate(period.endDateInclusive))")
                        .font(.subheadline.monospacedDigit())
                        .foregroundStyle(.secondary)
                }
                if let days = remainingDays {
                    HStack {
                        Text("本周期剩余")
                        Spacer()
                        Text("\(days) 天")
                            .font(.subheadline.monospacedDigit())
                            .foregroundStyle(.secondary)
                    }
                }
            }

            Section("当前周期预算") {
                if progressList.isEmpty {
                    ContentUnavailableView {
                        Label("暂未设置预算", systemImage: "chart.bar.doc.horizontal")
                    } description: {
                        Text("为月度总支出或常用分类设置上限，超支前及时提醒。")
                    } actions: {
                        Button("添加预算") {
                            editingCategoryId = nil
                            limitInput = ""
                            showingEditor = true
                        }
                        .buttonStyle(.borderedProminent)
                    }
                    .padding(.vertical, 12)
                } else {
                    ForEach(progressList) { item in
                        VStack(alignment: .leading, spacing: 8) {
                            HStack(spacing: 6) {
                                Text(item.category?.name ?? "月度总预算")
                                    .font(.headline)
                                if item.isInherited {
                                    Text("沿用")
                                        .font(.caption2.weight(.medium))
                                        .padding(.horizontal, 6)
                                        .padding(.vertical, 2)
                                        .background(SaifuTheme.controlFill)
                                        .foregroundStyle(.secondary)
                                        .clipShape(Capsule())
                                }
                                Spacer()
                                Text(alertLabel(item.alertLevel))
                                    .font(.caption.weight(.semibold))
                                    .padding(.horizontal, 8)
                                    .padding(.vertical, 2)
                                    .background(alertColor(item.alertLevel).opacity(0.14))
                                    .foregroundStyle(alertColor(item.alertLevel))
                                    .clipShape(Capsule())
                            }

                            ProgressView(value: min(item.usageRatio, 1.0))
                                .tint(alertColor(item.alertLevel))

                            HStack {
                                Text("已用 \(appState.formatBaseCents(item.spentCents))")
                                Spacer()
                                Text("剩余 \(appState.formatBaseCents(item.remainingCents)) / 限额 \(appState.formatBaseCents(item.budget.limitCents))")
                            }
                            .font(.caption.monospacedDigit())
                            .foregroundStyle(.secondary)
                        }
                        .padding(.vertical, 4)
                        .contentShape(Rectangle())
                        .onTapGesture {
                            editingCategoryId = item.budget.categoryId
                            limitInput = MoneyFormatter.formatEditableYuan(item.budget.limitCents)
                            showingEditor = true
                        }
                    }
                }
            }
        }
        .saifuGroupedListStyle()
        .navigationTitle("预算")
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                Button {
                    editingCategoryId = nil
                    limitInput = ""
                    showingEditor = true
                } label: {
                    Label("设置预算", systemImage: "plus")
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
                        .saifuDecimalKeyboard()
                }
                .formStyle(.grouped)
                .navigationTitle("设置预算")
                .saifuInlineNavigationTitle()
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
            .saifuMacSheetFrame(width: 420, height: 260)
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
        case .warning: return "达 80%"
        case .exceeded: return "已超支"
        }
    }

    private func formatShortDate(_ date: Date) -> String {
        let fmt = DateFormatter()
        fmt.dateFormat = "M/d"
        return fmt.string(from: date)
    }
}
