import SwiftUI
import SaifuCore

struct ReimbursementsView: View {
    @Environment(SaifuAppState.self) private var appState

    enum StatusFilter: String, CaseIterable {
        case pending = "待报销"
        case reimbursed = "已报销"
    }

    @State private var statusFilter: StatusFilter = .pending
    @State private var selectedIds: Set<Int64> = []
    @State private var showingSettleSheet = false
    @State private var settlingIds: [Int64] = []
    @State private var alertMessage: String?

    private var summary: ReimbursementSummary {
        appState.reimbursementSummary
    }

    private var filteredDetails: [TransactionDetail] {
        let target: ReimbursementStatus = statusFilter == .pending ? .pending : .reimbursed
        return appState.allDetails()
            .filter { $0.transaction.type == .expense && $0.transaction.reimbursementStatus == target }
            .sorted { $0.transaction.occurredAtEpochMs > $1.transaction.occurredAtEpochMs }
    }

    private var selectedTotalCents: Int64 {
        filteredDetails
            .filter { selectedIds.contains($0.id) }
            .reduce(0) { $0 + appState.convertToBaseCents($1.netExpenseCents, fromCurrency: $1.transaction.currencyCode) }
    }

    var body: some View {
        List {
            Section {
                HStack(spacing: 16) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("待报销总额（\(summary.pendingCount) 笔）")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        Text(appState.formatBaseCents(summary.pendingTotalCents))
                            .font(.title2.weight(.bold).monospacedDigit())
                            .foregroundStyle(summary.pendingTotalCents > 0 ? SaifuTheme.warningColor : .primary)
                    }
                    Spacer()
                    VStack(alignment: .trailing, spacing: 4) {
                        Text("已报销累计（\(summary.reimbursedCount) 笔）")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        Text(appState.formatBaseCents(summary.reimbursedTotalCents))
                            .font(.headline.monospacedDigit())
                            .foregroundStyle(SaifuTheme.incomeColor)
                    }
                }
                .padding(.vertical, 6)
            }

            Section {
                Picker("报销状态", selection: $statusFilter) {
                    ForEach(StatusFilter.allCases, id: \.self) { tab in
                        Text(tab.rawValue).tag(tab)
                    }
                }
                .pickerStyle(.segmented)
                .listRowBackground(Color.clear)
                .listRowInsets(EdgeInsets(top: 4, leading: 0, bottom: 4, trailing: 0))
                .onChange(of: statusFilter) { _, _ in
                    selectedIds.removeAll()
                }
            }

            if statusFilter == .pending && !selectedIds.isEmpty {
                Section {
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("已勾选 \(selectedIds.count) 笔待报销")
                                .font(.subheadline.weight(.medium))
                            Text("预计入账 \(appState.formatBaseCents(selectedTotalCents))")
                                .font(.caption.monospacedDigit())
                                .foregroundStyle(.secondary)
                        }
                        Spacer()
                        Button("批量报销入账") {
                            settlingIds = Array(selectedIds)
                            showingSettleSheet = true
                        }
                        .buttonStyle(.borderedProminent)
                    }
                    .padding(.vertical, 4)
                }
            }

            if filteredDetails.isEmpty {
                Section {
                    ContentUnavailableView {
                        Label(statusFilter == .pending ? "暂无待报销账单" : "暂无已报销记录", systemImage: "doc.text.magnifyingglass")
                    } description: {
                        Text(statusFilter == .pending
                             ? "在记账或编辑支出时开启「标记为待报销」，即可在此统一汇总与批量报销入账。"
                             : "报销入账后会冲减原支出统计，不虚增收入。")
                    }
                    .padding(.vertical, 14)
                }
            } else {
                Section {
                    ForEach(filteredDetails) { detail in
                        reimbursementRow(detail)
                    }
                } header: {
                    HStack {
                        Text(statusFilter == .pending ? "待报销明细" : "已报销明细")
                        Spacer()
                        if statusFilter == .pending {
                            Button(selectedIds.count == filteredDetails.count ? "取消全选" : "全选") {
                                if selectedIds.count == filteredDetails.count {
                                    selectedIds.removeAll()
                                } else {
                                    selectedIds = Set(filteredDetails.map(\.id))
                                }
                            }
                            .font(.caption.weight(.medium))
                        }
                    }
                }
            }
        }
        .saifuGroupedListStyle()
        .navigationTitle("报销管理")
        .saifuInlineNavigationTitle()
        .sheet(isPresented: $showingSettleSheet) {
            ReimbursementSettleSheet(
                expenseIds: settlingIds,
                totalCents: filteredDetails
                    .filter { settlingIds.contains($0.id) }
                    .reduce(0) { $0 + appState.convertToBaseCents($1.netExpenseCents, fromCurrency: $1.transaction.currencyCode) }
            ) { settledCount in
                selectedIds.subtract(settlingIds)
                alertMessage = "已完成 \(settledCount) 笔报销入账"
            }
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

    private func reimbursementRow(_ detail: TransactionDetail) -> some View {
        let isSelected = selectedIds.contains(detail.id)
        let color = Color(hex: detail.category?.colorHex ?? "#0D7A6F")

        return HStack(spacing: 12) {
            if statusFilter == .pending {
                Image(systemName: isSelected ? "checkmark.circle.fill" : "circle")
                    .font(.title3)
                    .foregroundStyle(isSelected ? SaifuTheme.brandPrimary : .secondary)
            }

            Image(systemName: SaifuTheme.sfSymbol(for: detail.category?.iconKey ?? "other"))
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(color)
                .frame(width: 34, height: 34)
                .background(color.opacity(0.14))
                .clipShape(RoundedRectangle(cornerRadius: 9, style: .continuous))

            VStack(alignment: .leading, spacing: 3) {
                Text(detail.categoryDisplayName)
                    .font(.body.weight(.medium))
                HStack(spacing: 6) {
                    Text(shortDate(detail.transaction.occurredAtEpochMs))
                    if let acc = detail.account {
                        Text("· \(acc.name)")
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

            VStack(alignment: .trailing, spacing: 2) {
                let rawAmount = statusFilter == .pending ? detail.netExpenseCents : detail.transaction.amountCents
                Text(appState.formatCents(rawAmount, currencyCode: detail.transaction.currencyCode))
                    .font(.subheadline.weight(.semibold).monospacedDigit())
                    .foregroundStyle(statusFilter == .pending ? SaifuTheme.warningColor : SaifuTheme.incomeColor)
                if detail.transaction.currencyCode.uppercased() != appState.baseCurrencyCode.uppercased() {
                    let converted = appState.convertToBaseCents(rawAmount, fromCurrency: detail.transaction.currencyCode)
                    Text("≈ \(appState.formatBaseCents(converted))")
                        .font(.caption2.monospacedDigit())
                        .foregroundStyle(.secondary)
                } else if detail.refundedCents > 0 && statusFilter == .pending {
                    Text("已退 \(appState.formatCents(detail.refundedCents, currencyCode: detail.transaction.currencyCode))")
                        .font(.caption2.monospacedDigit())
                        .foregroundStyle(.secondary)
                }
            }
        }
        .padding(.vertical, 3)
        .contentShape(Rectangle())
        .onTapGesture {
            guard statusFilter == .pending else { return }
            if isSelected {
                selectedIds.remove(detail.id)
            } else {
                selectedIds.insert(detail.id)
            }
        }
        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
            if statusFilter == .pending {
                Button {
                    settlingIds = [detail.id]
                    showingSettleSheet = true
                } label: {
                    Label("报销入账", systemImage: "checkmark.seal.fill")
                }
                .tint(SaifuTheme.incomeColor)
            }
        }
        .contextMenu {
            if statusFilter == .pending {
                Button {
                    settlingIds = [detail.id]
                    showingSettleSheet = true
                } label: {
                    Label("立即报销入账", systemImage: "checkmark.seal")
                }
            }
        }
    }

    private func shortDate(_ epochMs: Int64) -> String {
        let fmt = DateFormatter()
        fmt.dateFormat = "MM-dd"
        return fmt.string(from: Date(timeIntervalSince1970: Double(epochMs) / 1000.0))
    }
}

struct ReimbursementSettleSheet: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    let expenseIds: [Int64]
    let totalCents: Int64
    let onSuccess: (Int) -> Void

    @State private var receiveAccountId: Int64 = 1
    @State private var note: String = "报销入账"
    @State private var errorMessage: String?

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

                Section("报销汇总") {
                    LabeledContent("报销笔数", value: "\(expenseIds.count) 笔")
                    LabeledContent("入账金额") {
                        Text(appState.formatBaseCents(totalCents))
                            .font(.headline.monospacedDigit())
                            .foregroundStyle(SaifuTheme.incomeColor)
                    }
                }

                Section("收款设置") {
                    Picker("入账账户", selection: $receiveAccountId) {
                        ForEach(appState.accounts) { acc in
                            Text(acc.name).tag(acc.id)
                        }
                    }
                    TextField("备注", text: $note)
                }
            }
            .formStyle(.grouped)
            .navigationTitle("确认报销入账")
            .saifuInlineNavigationTitle()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("确认入账") {
                        do {
                            let count = try appState.reimburseExpenses(
                                expenseIds: expenseIds,
                                receiveAccountId: receiveAccountId,
                                note: note.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "报销入账" : note
                            )
                            onSuccess(count)
                            dismiss()
                        } catch {
                            errorMessage = error.localizedDescription
                        }
                    }
                }
            }
            .onAppear {
                receiveAccountId = appState.accounts.first(where: { $0.type != .creditCard })?.id
                    ?? appState.accounts.first?.id ?? 1
            }
        }
        .saifuMacSheetFrame(width: 420, height: 340)
    }
}
