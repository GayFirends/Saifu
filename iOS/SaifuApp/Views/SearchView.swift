import SwiftUI
import SaifuCore

struct SearchView: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    @State private var filter = SearchFilter()

    private var results: [TransactionDetail] {
        LedgerAnalytics.filterDetails(appState.allDetails(), filter: filter)
            .sorted { $0.transaction.occurredAtEpochMs > $1.transaction.occurredAtEpochMs }
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        typeChip(title: "全部", type: nil)
                        typeChip(title: "支出", type: .expense)
                        typeChip(title: "收入", type: .income)
                        typeChip(title: "转账", type: .transfer)

                        Menu {
                            Button("全部账户") { filter.accountId = nil }
                            ForEach(appState.accounts) { acc in
                                Button(acc.name) { filter.accountId = acc.id }
                            }
                        } label: {
                            let accName = appState.accounts.first(where: { $0.id == filter.accountId })?.name ?? "账户"
                            Label(accName, systemImage: "chevron.down")
                                .font(.caption)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 6)
                                .background(filter.accountId == nil ? Color(.secondarySystemFill) : SaifuTheme.brandPrimary.opacity(0.15))
                                .clipShape(Capsule())
                        }
                    }
                    .padding(.horizontal)
                    .padding(.vertical, 8)
                }

                List {
                    if results.isEmpty {
                        Text("未找到匹配的账单")
                            .foregroundStyle(.secondary)
                    } else {
                        Section("共 \(results.count) 笔记录") {
                            ForEach(results) { detail in
                                TransactionRowView(detail: detail)
                            }
                        }
                    }
                }
                .listStyle(.insetGrouped)
            }
            .navigationTitle("多维搜索")
            .navigationBarTitleDisplayMode(.inline)
            .searchable(text: $filter.query, prompt: "搜索备注、分类、账户或金额")
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") { dismiss() }
                }
            }
        }
    }

    private func typeChip(title: String, type: TransactionType?) -> some View {
        let selected = filter.type == type
        return Button {
            filter.type = type
        } label: {
            Text(title)
                .font(.caption.weight(.medium))
                .padding(.horizontal, 12)
                .padding(.vertical, 6)
                .background(selected ? SaifuTheme.brandPrimary : Color(.secondarySystemFill))
                .foregroundStyle(selected ? .white : .primary)
                .clipShape(Capsule())
        }
        .buttonStyle(.plain)
    }
}
