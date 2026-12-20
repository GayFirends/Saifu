import SwiftUI
import SaifuCore

struct AccountsView: View {
    @Environment(SaifuAppState.self) private var appState
    @State private var showingAddAccount = false
    @State private var editingAccount: Account?

    private var netWorth: NetWorthSummary { appState.netWorthSummary }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    VStack(alignment: .leading, spacing: 12) {
                        Text("净资产")
                            .font(.caption)
                            .foregroundStyle(.white.opacity(0.85))
                        Text(MoneyFormatter.formatCents(netWorth.netWorthCents))
                            .font(.system(size: 30, weight: .bold, design: .rounded).monospacedDigit())
                            .foregroundStyle(.white)

                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text("总资产").font(.caption2).foregroundStyle(.white.opacity(0.8))
                                Text(MoneyFormatter.formatCents(netWorth.totalAssetsCents))
                                    .font(.subheadline.weight(.semibold).monospacedDigit())
                                    .foregroundStyle(.white)
                            }
                            Spacer()
                            VStack(alignment: .trailing, spacing: 2) {
                                Text("总负债").font(.caption2).foregroundStyle(.white.opacity(0.8))
                                Text(MoneyFormatter.formatCents(netWorth.totalLiabilitiesCents))
                                    .font(.subheadline.weight(.semibold).monospacedDigit())
                                    .foregroundStyle(.white)
                            }
                        }
                    }
                    .padding()
                    .background(
                        LinearGradient(
                            colors: [SaifuTheme.brandPrimary, Color(hex: "#115E59")],
                            startPoint: .topLeading,
                            endPoint: .bottomTrailing
                        )
                    )
                    .clipShape(RoundedRectangle(cornerRadius: 16))
                    .listRowInsets(EdgeInsets(top: 8, leading: 16, bottom: 8, trailing: 16))
                    .listRowBackground(Color.clear)
                }

                Section("账户列表") {
                    ForEach(appState.accounts) { acc in
                        HStack(spacing: 12) {
                            Image(systemName: SaifuTheme.sfSymbol(for: acc.iconKey))
                                .foregroundStyle(.white)
                                .frame(width: 36, height: 36)
                                .background(Color(hex: acc.colorHex))
                                .clipShape(Circle())

                            VStack(alignment: .leading, spacing: 2) {
                                Text(acc.name).font(.body.weight(.medium))
                                Text(acc.type.displayName)
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }

                            Spacer()
                            Text(MoneyFormatter.formatCents(acc.balanceCents))
                                .font(.body.weight(.semibold).monospacedDigit())
                                .foregroundStyle(acc.balanceCents < 0 ? SaifuTheme.expenseColor : .primary)
                        }
                        .contentShape(Rectangle())
                        .onTapGesture { editingAccount = acc }
                    }
                }
            }
            .listStyle(.insetGrouped)
            .navigationTitle("资产")
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button { showingAddAccount = true } label: {
                        Image(systemName: "plus")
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
}

struct AccountEditorView: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    let account: Account?

    @State private var name: String = ""
    @State private var type: AccountType = .digitalWallet
    @State private var balanceText: String = "0"
    @State private var includeInNetWorth: Bool = true

    var body: some View {
        NavigationStack {
            Form {
                TextField("账户名称", text: $name)
                Picker("账户类型", selection: $type) {
                    ForEach(AccountType.allCases, id: \.self) { t in
                        Text(t.displayName).tag(t)
                    }
                }
                TextField("当前余额（元，负债可填负数）", text: $balanceText)
                    .keyboardType(.numbersAndPunctuation)
                Toggle("计入净资产", isOn: $includeInNetWorth)
            }
            .navigationTitle(account == nil ? "新增账户" : "编辑账户")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !trimmed.isEmpty else { return }
                        let cents = MoneyFormatter.parseYuanToCents(balanceText) ?? 0
                        var updated = account ?? Account(name: trimmed, type: type)
                        updated.name = trimmed
                        updated.type = type
                        updated.balanceCents = cents
                        if account == nil { updated.initialBalanceCents = cents }
                        updated.includeInNetWorth = includeInNetWorth
                        appState.saveAccount(updated)
                        dismiss()
                    }
                }
            }
            .onAppear {
                if let account {
                    name = account.name
                    type = account.type
                    balanceText = MoneyFormatter.formatPlainYuan(account.balanceCents)
                    includeInNetWorth = account.includeInNetWorth
                }
            }
        }
    }
}
