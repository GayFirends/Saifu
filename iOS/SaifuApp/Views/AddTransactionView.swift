import SwiftUI
import SaifuCore

struct AddTransactionView: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    let editingTransaction: Transaction?
    let initialDate: Date

    @State private var txType: TransactionType = .expense
    @State private var expression: String = ""
    @State private var selectedCategoryId: Int64?
    @State private var selectedAccountId: Int64 = 1
    @State private var selectedToAccountId: Int64 = 2
    @State private var occurredAt: Date = Date()
    @State private var note: String = ""
    @State private var errorMessage: String?

    init(editingTransaction: Transaction? = nil, initialDate: Date = Date()) {
        self.editingTransaction = editingTransaction
        self.initialDate = initialDate
    }

    private var filteredCategories: [Category] {
        let target: CategoryType = txType == .income ? .income : .expense
        return appState.categories.filter { $0.type == target }
    }

    private var accentColor: Color {
        switch txType {
        case .expense: return SaifuTheme.expenseColor
        case .income: return SaifuTheme.incomeColor
        case .transfer: return SaifuTheme.transferColor
        case .refund: return SaifuTheme.incomeColor
        }
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                Picker("类型", selection: $txType) {
                    Text("支出").tag(TransactionType.expense)
                    Text("收入").tag(TransactionType.income)
                    Text("转账").tag(TransactionType.transfer)
                }
                .pickerStyle(.segmented)
                .padding(.horizontal)
                .padding(.top, 8)
                .onChange(of: txType) { _, _ in
                    if txType != .transfer {
                        selectedCategoryId = filteredCategories.first?.id
                    }
                }

                // Amount Display
                HStack {
                    Text("¥")
                        .font(.title2.weight(.semibold))
                        .foregroundStyle(accentColor)
                    Spacer()
                    Text(expression.isEmpty ? "0.00" : expression)
                        .font(.system(size: 36, weight: .bold, design: .rounded).monospacedDigit())
                        .foregroundStyle(accentColor)
                        .lineLimit(1)
                        .minimumScaleFactor(0.5)
                }
                .padding(.horizontal, 20)
                .padding(.vertical, 12)

                if let errorMessage {
                    Text(errorMessage)
                        .font(.caption)
                        .foregroundStyle(.red)
                        .padding(.bottom, 6)
                }

                // Category Grid or Transfer Account Selector
                ScrollView {
                    if txType == .transfer {
                        VStack(spacing: 12) {
                            accountPickerRow(title: "转出账户", selection: $selectedAccountId)
                            accountPickerRow(title: "转入账户", selection: $selectedToAccountId)
                        }
                        .padding()
                    } else {
                        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 10), count: 4), spacing: 12) {
                            ForEach(filteredCategories) { cat in
                                let isSelected = selectedCategoryId == cat.id
                                Button {
                                    selectedCategoryId = cat.id
                                } label: {
                                    VStack(spacing: 6) {
                                        Image(systemName: SaifuTheme.sfSymbol(for: cat.iconKey))
                                            .font(.callout)
                                            .foregroundStyle(isSelected ? .white : Color(hex: cat.colorHex))
                                            .frame(width: 42, height: 42)
                                            .background(isSelected ? Color(hex: cat.colorHex) : Color(hex: cat.colorHex).opacity(0.14))
                                            .clipShape(Circle())
                                        Text(cat.name)
                                            .font(.caption)
                                            .foregroundStyle(isSelected ? .primary : .secondary)
                                    }
                                }
                                .buttonStyle(.plain)
                            }
                        }
                        .padding()
                    }

                    // Metadata Bar: Account, Date, Note
                    VStack(spacing: 10) {
                        if txType != .transfer {
                            accountPickerRow(title: "账户", selection: $selectedAccountId)
                        }
                        DatePicker("日期", selection: $occurredAt, displayedComponents: [.date, .hourAndMinute])
                            .padding(.horizontal, 14)
                            .padding(.vertical, 8)
                            .background(Color(.secondarySystemGroupedBackground))
                            .clipShape(RoundedRectangle(cornerRadius: 12))

                        TextField("添加备注（可选）", text: $note)
                            .padding(.horizontal, 14)
                            .padding(.vertical, 10)
                            .background(Color(.secondarySystemGroupedBackground))
                            .clipShape(RoundedRectangle(cornerRadius: 12))
                    }
                    .padding(.horizontal)
                    .padding(.bottom, 12)
                }

                CalculatorKeypadView(
                    expression: $expression,
                    accentColor: accentColor,
                    onSaveAndContinue: { save(dismissAfter: false) },
                    onSave: { save(dismissAfter: true) }
                )
            }
            .navigationTitle(editingTransaction == nil ? "记一笔" : "编辑账单")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
            }
            .onAppear(perform: loadInitialValues)
        }
    }

    private func accountPickerRow(title: String, selection: Binding<Int64>) -> some View {
        HStack {
            Text(title)
                .foregroundStyle(.secondary)
            Spacer()
            Picker(title, selection: selection) {
                ForEach(appState.accounts) { acc in
                    Text(acc.name).tag(acc.id)
                }
            }
            .pickerStyle(.menu)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 8)
        .background(Color(.secondarySystemGroupedBackground))
        .clipShape(RoundedRectangle(cornerRadius: 12))
    }

    private func loadInitialValues() {
        if let tx = editingTransaction {
            txType = tx.type == .refund ? .expense : tx.type
            expression = MoneyFormatter.formatEditableYuan(tx.amountCents)
            selectedCategoryId = tx.categoryId
            selectedAccountId = tx.accountId
            if let toId = tx.toAccountId { selectedToAccountId = toId }
            occurredAt = Date(timeIntervalSince1970: Double(tx.occurredAtEpochMs) / 1000.0)
            note = tx.note
        } else {
            occurredAt = initialDate
            selectedCategoryId = filteredCategories.first?.id
            if let firstAcc = appState.accounts.first {
                selectedAccountId = firstAcc.id
            }
            if appState.accounts.count > 1 {
                selectedToAccountId = appState.accounts[1].id
            }
        }
    }

    private func save(dismissAfter: Bool) {
        guard let cents = ExpressionEvaluator.evaluateToCents(expression), cents > 0 else {
            errorMessage = "请输入大于 0 的金额"
            return
        }
        let tx = Transaction(
            id: editingTransaction?.id ?? 0,
            type: txType,
            amountCents: cents,
            categoryId: txType == .transfer ? nil : selectedCategoryId,
            accountId: selectedAccountId,
            toAccountId: txType == .transfer ? selectedToAccountId : nil,
            occurredAtEpochMs: Int64(occurredAt.timeIntervalSince1970 * 1000),
            note: note.trimmingCharacters(in: .whitespacesAndNewlines),
            createdAtEpochMs: editingTransaction?.createdAtEpochMs ?? 0
        )
        do {
            try appState.saveTransaction(tx)
            errorMessage = nil
            if dismissAfter {
                dismiss()
            } else {
                expression = ""
                note = ""
            }
        } catch {
            errorMessage = error.localizedDescription
        }
    }
}
