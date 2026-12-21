import SwiftUI
import SaifuCore

struct SearchView: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    @State private var filter = SearchFilter()
    @State private var editingTransaction: SaifuCore.Transaction?

    private var results: [TransactionDetail] {
        LedgerAnalytics.filterDetails(appState.allDetails(), filter: filter)
            .sorted { $0.transaction.occurredAtEpochMs > $1.transaction.occurredAtEpochMs }
    }

    private var summary: LedgerSummary {
        LedgerAnalytics.summarize(
            results.map(\.transaction),
            baseCurrencyCode: appState.baseCurrencyCode,
            rates: appState.currencyRateMap
        )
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
                        typeChip(title: "退款", type: .refund)

                        Menu {
                            Button("全部账户") { filter.accountId = nil }
                            ForEach(appState.accounts) { acc in
                                Button(acc.name) { filter.accountId = acc.id }
                            }
                        } label: {
                            filterMenuLabel(
                                title: appState.accounts.first(where: { $0.id == filter.accountId })?.name ?? "账户",
                                isActive: filter.accountId != nil
                            )
                        }
                        .buttonStyle(.plain)

                        Menu {
                            Button("全部分类") { filter.categoryId = nil }
                            ForEach(appState.categories) { cat in
                                Button(cat.name) { filter.categoryId = cat.id }
                            }
                        } label: {
                            filterMenuLabel(
                                title: appState.categories.first(where: { $0.id == filter.categoryId })?.name ?? "分类",
                                isActive: filter.categoryId != nil
                            )
                        }
                        .buttonStyle(.plain)

                        if !appState.tags.isEmpty {
                            Menu {
                                Button("全部标签") { filter.tagId = nil }
                                ForEach(appState.tags) { tag in
                                    Button("#\(tag.name)") { filter.tagId = tag.id }
                                }
                            } label: {
                                let tagTitle = appState.tags.first(where: { $0.id == filter.tagId }).map { "#\($0.name)" } ?? "标签"
                                filterMenuLabel(title: tagTitle, isActive: filter.tagId != nil)
                            }
                            .buttonStyle(.plain)
                        }

                        Menu {
                            Button("全部报销状态") { filter.reimbursementStatus = nil }
                            Button("待报销") { filter.reimbursementStatus = .pending }
                            Button("已报销") { filter.reimbursementStatus = .reimbursed }
                        } label: {
                            let statusTitle: String = {
                                switch filter.reimbursementStatus {
                                case .pending: return "待报销"
                                case .reimbursed: return "已报销"
                                default: return "报销"
                                }
                            }()
                            filterMenuLabel(title: statusTitle, isActive: filter.reimbursementStatus != nil)
                        }
                        .buttonStyle(.plain)
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                }

                Divider()

                List {
                    if results.isEmpty {
                        ContentUnavailableView.search(text: filter.query)
                            .padding(.vertical, 20)
                    } else {
                        Section {
                            ForEach(results) { detail in
                                TransactionRowView(detail: detail)
                                    .contentShape(Rectangle())
                                    .onTapGesture {
                                        editingTransaction = detail.transaction
                                    }
                            }
                        } header: {
                            HStack {
                                Text("共 \(results.count) 笔")
                                Spacer()
                                Text("支 \(appState.formatBaseCents(summary.totalExpenseCents)) · 收 \(appState.formatBaseCents(summary.totalIncomeCents))")
                                    .font(.caption.monospacedDigit())
                            }
                        }
                    }
                }
                .saifuGroupedListStyle()
            }
            .navigationTitle("搜索账单")
            .saifuInlineNavigationTitle()
            .searchable(text: $filter.query, prompt: "搜索备注、分类、账户或金额")
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") { dismiss() }
                }
            }
            .sheet(item: $editingTransaction) { tx in
                AddTransactionView(editingTransaction: tx)
            }
        }
        .saifuMacSheetFrame(width: 560, height: 620)
    }

    private func filterMenuLabel(title: String, isActive: Bool) -> some View {
        Label(title, systemImage: "chevron.down")
            .font(.caption.weight(.medium))
            .padding(.horizontal, 12)
            .padding(.vertical, 6)
            .background(isActive ? SaifuTheme.brandPrimary.opacity(0.16) : SaifuTheme.controlFill)
            .foregroundStyle(isActive ? SaifuTheme.brandPrimary : Color.primary)
            .clipShape(Capsule())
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
                .background(selected ? SaifuTheme.brandPrimary : SaifuTheme.controlFill)
                .foregroundStyle(selected ? .white : .primary)
                .clipShape(Capsule())
        }
        .buttonStyle(.plain)
    }
}
