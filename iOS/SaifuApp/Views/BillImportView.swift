import SwiftUI
import UniformTypeIdentifiers
import SaifuCore

struct BillImportView: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    @State private var showingFileImporter = false
    @State private var parseResult: BillParseResult?
    @State private var loadedFileName: String = ""
    @State private var selectedIds: Set<String> = []
    @State private var categoryOverrides: [String: Int64] = [:]
    @State private var targetAccountId: Int64 = 1
    @State private var hideDuplicates: Bool = true
    @State private var alertTitle: String = ""
    @State private var alertMessage: String = ""
    @State private var showingAlert: Bool = false
    @State private var importCompleted: Bool = false

    private static let rowDateFormatter: DateFormatter = {
        let df = DateFormatter()
        df.dateFormat = "MM-dd HH:mm"
        return df
    }()

    private var displayedItems: [ImportedBillItem] {
        guard let result = parseResult else { return [] }
        if hideDuplicates {
            return result.items.filter { !$0.isDuplicate }
        }
        return result.items
    }

    private var selectedItems: [ImportedBillItem] {
        guard let result = parseResult else { return [] }
        return result.items.filter { selectedIds.contains($0.externalId) }
    }

    private var selectedExpenseCents: Int64 {
        selectedItems.filter { $0.type == .expense }.reduce(0) { $0 + $1.amountCents }
    }

    private var selectedIncomeCents: Int64 {
        selectedItems.filter { $0.type == .income }.reduce(0) { $0 + $1.amountCents }
    }

    var body: some View {
        VStack(spacing: 0) {
            if let result = parseResult {
                parsedListView(result)
                bottomImportBar
            } else {
                emptyPickerView
            }
        }
        .background(SaifuTheme.windowBackground)
        .navigationTitle("微信 / 支付宝账单导入")
        .saifuInlineNavigationTitle()
        .toolbar {
            if parseResult != nil {
                ToolbarItem(placement: .primaryAction) {
                    Button("重选文件") {
                        showingFileImporter = true
                    }
                }
            }
        }
        .fileImporter(
            isPresented: $showingFileImporter,
            allowedContentTypes: [.commaSeparatedText, .plainText],
            allowsMultipleSelection: false
        ) { outcome in
            handleFileSelection(outcome)
        }
        .alert(alertTitle, isPresented: $showingAlert) {
            Button("确定", role: .cancel) {
                if importCompleted {
                    dismiss()
                }
            }
        } message: {
            Text(alertMessage)
        }
        .onAppear {
            if let first = appState.accounts.first {
                targetAccountId = first.id
            }
        }
    }

    private var emptyPickerView: some View {
        List {
            Section {
                VStack(spacing: 14) {
                    Image(systemName: "doc.text.fill.viewfinder")
                        .font(.system(size: 44))
                        .foregroundStyle(SaifuTheme.brandPrimary)
                        .padding(.top, 8)

                    Text("导入第三方支付账单 CSV")
                        .font(.headline)

                    Text("支持微信支付（UTF-8）与支付宝（GB18030 / GBK）官方导出的 CSV 明细文件。系统会自动识别表头、过滤已退款/关闭订单、按关键字智能匹配分类，并基于交易单号自动去重。")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 8)

                    Button {
                        showingFileImporter = true
                    } label: {
                        Label("选择账单 CSV 文件", systemImage: "folder.badge.plus")
                            .font(.body.weight(.semibold))
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 6)
                    }
                    .buttonStyle(.borderedProminent)
                    .padding(.top, 4)
                }
                .padding(.vertical, 12)
            }

            Section("导入目标") {
                HStack {
                    Text("当前账本")
                    Spacer()
                    Text(appState.activeLedger.name)
                        .foregroundStyle(.secondary)
                }
                Picker("入账账户", selection: $targetAccountId) {
                    ForEach(appState.accounts) { acc in
                        Text("\(acc.name) (\(acc.currencyCode))").tag(acc.id)
                    }
                }
            }

            Section("导出指引") {
                Label("微信：我 → 服务 → 钱包 → 账单 → 常见问题 → 下载账单（用于个人对账）", systemImage: "message.fill")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                Label("支付宝：我的 → 账单 → 右上角「开具交易流水证明」→ 用于个人对账", systemImage: "qrcode")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
        .saifuGroupedListStyle()
    }

    @ViewBuilder
    private func parsedListView(_ result: BillParseResult) -> some View {
        List {
            Section("解析概览") {
                HStack(spacing: 10) {
                    let badgeColor: Color = result.source == .wechat ? SaifuTheme.incomeColor : SaifuTheme.transferColor
                    Text(result.source.displayName)
                        .font(.caption.weight(.bold))
                        .padding(.horizontal, 8)
                        .padding(.vertical, 4)
                        .background(badgeColor.opacity(0.15), in: Capsule())
                        .foregroundStyle(badgeColor)

                    Text(loadedFileName)
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .lineLimit(1)
                    Spacer()
                }

                HStack {
                    statMetric(title: "解析有效", value: "\(result.items.count) 笔", tint: .primary)
                    Divider()
                    statMetric(title: "疑似重复", value: "\(result.duplicateCount) 笔", tint: SaifuTheme.warningColor)
                    Divider()
                    statMetric(title: "已跳过", value: "\(result.skippedCount) 行", tint: .secondary)
                }
                .padding(.vertical, 2)

                Picker("入账账户", selection: $targetAccountId) {
                    ForEach(appState.accounts) { acc in
                        Text("\(acc.name) (\(acc.currencyCode))").tag(acc.id)
                    }
                }

                Toggle("仅显示未导入项（隐藏重复）", isOn: $hideDuplicates)

                HStack(spacing: 12) {
                    Button("全选未重复") {
                        selectedIds = Set(result.items.filter { !$0.isDuplicate }.map(\.externalId))
                    }
                    .buttonStyle(.bordered)
                    .controlSize(.small)

                    Button("清空已选") {
                        selectedIds.removeAll()
                    }
                    .buttonStyle(.bordered)
                    .controlSize(.small)

                    Spacer()
                    Text("已选 \(selectedIds.count) 笔")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(SaifuTheme.brandPrimary)
                }
            }

            Section("账单明细（点击分类标签可快速调整）") {
                if displayedItems.isEmpty {
                    ContentUnavailableView(
                        "无待导入项",
                        systemImage: "checkmark.seal",
                        description: Text(result.duplicateCount > 0 ? "文件中的账单均已导入过，可关闭上方开关查看重复项。" : "未解析到有效收支记录。")
                    )
                } else {
                    ForEach(displayedItems) { item in
                        billItemRow(item)
                    }
                }
            }
        }
        .saifuGroupedListStyle()
    }

    private func statMetric(title: String, value: String, tint: Color) -> some View {
        VStack(spacing: 3) {
            Text(title)
                .font(.caption2)
                .foregroundStyle(.secondary)
            Text(value)
                .font(.subheadline.weight(.semibold).monospacedDigit())
                .foregroundStyle(tint)
        }
        .frame(maxWidth: .infinity)
    }

    @ViewBuilder
    private func billItemRow(_ item: ImportedBillItem) -> some View {
        let isSelected = selectedIds.contains(item.externalId)
        let resolvedCatId = categoryOverrides[item.externalId] ?? item.suggestedCategoryId
        let resolvedCat = resolvedCatId.flatMap { id in appState.allCategories.first(where: { $0.id == id }) }
        let matchingCats = appState.allCategories.filter {
            $0.type == (item.type == .income ? .income : .expense)
        }
        let date = Date(timeIntervalSince1970: Double(item.occurredAtEpochMs) / 1000.0)

        HStack(alignment: .top, spacing: 10) {
            Button {
                if isSelected {
                    selectedIds.remove(item.externalId)
                } else {
                    selectedIds.insert(item.externalId)
                }
            } label: {
                Image(systemName: isSelected ? "checkmark.circle.fill" : "circle")
                    .font(.title3)
                    .foregroundStyle(isSelected ? SaifuTheme.brandPrimary : .secondary)
                    .padding(.top, 2)
            }
            .buttonStyle(.plain)

            VStack(alignment: .leading, spacing: 4) {
                HStack(spacing: 6) {
                    Text(item.counterparty.isEmpty ? (item.description.isEmpty ? "账单记录" : item.description) : item.counterparty)
                        .font(.subheadline.weight(.medium))
                        .lineLimit(1)
                    if item.isDuplicate {
                        Text("疑似重复")
                            .font(.caption2.weight(.semibold))
                            .padding(.horizontal, 5)
                            .padding(.vertical, 1)
                            .background(SaifuTheme.warningColor.opacity(0.16), in: Capsule())
                            .foregroundStyle(SaifuTheme.warningColor)
                    }
                    Spacer()
                    Text(MoneyFormatter.formatCents(item.amountCents, showPlus: item.type == .income))
                        .font(.subheadline.weight(.semibold).monospacedDigit())
                        .foregroundStyle(item.type == .expense ? SaifuTheme.expenseColor : SaifuTheme.incomeColor)
                }

                HStack(spacing: 8) {
                    Text(Self.rowDateFormatter.string(from: date))
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    if !item.description.isEmpty && item.description != item.counterparty {
                        Text(item.description)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                    }
                    Spacer()

                    Menu {
                        ForEach(matchingCats) { cat in
                            Button {
                                categoryOverrides[item.externalId] = cat.id
                            } label: {
                                Label(cat.name, systemImage: SaifuTheme.sfSymbol(for: cat.iconKey))
                            }
                        }
                    } label: {
                        HStack(spacing: 4) {
                            Image(systemName: SaifuTheme.sfSymbol(for: resolvedCat?.iconKey ?? "other"))
                                .font(.caption2)
                            Text(resolvedCat?.name ?? item.suggestedCategoryName)
                                .font(.caption.weight(.medium))
                            Image(systemName: "chevron.down")
                                .font(.system(size: 8, weight: .bold))
                        }
                        .padding(.horizontal, 8)
                        .padding(.vertical, 3)
                        .background(SaifuTheme.controlFill, in: Capsule())
                        .foregroundStyle(.primary)
                    }
                }
            }
        }
        .padding(.vertical, 2)
    }

    private var bottomImportBar: some View {
        VStack(spacing: 0) {
            Divider()
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("导入至「\(appState.activeLedger.name)」")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    HStack(spacing: 10) {
                        Text("支出 \(MoneyFormatter.formatCents(selectedExpenseCents))")
                            .font(.caption.weight(.semibold).monospacedDigit())
                            .foregroundStyle(SaifuTheme.expenseColor)
                        if selectedIncomeCents > 0 {
                            Text("收入 \(MoneyFormatter.formatCents(selectedIncomeCents))")
                                .font(.caption.weight(.semibold).monospacedDigit())
                                .foregroundStyle(SaifuTheme.incomeColor)
                        }
                    }
                }

                Spacer()

                Button {
                    performImport()
                } label: {
                    Text("导入 \(selectedIds.count) 笔")
                        .font(.subheadline.weight(.semibold))
                        .padding(.horizontal, 12)
                }
                .buttonStyle(.borderedProminent)
                .disabled(selectedIds.isEmpty)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
            .background(.regularMaterial)
        }
    }

    private func handleFileSelection(_ outcome: Result<[URL], Error>) {
        switch outcome {
        case .failure(let err):
            alertTitle = "选择文件失败"
            alertMessage = err.localizedDescription
            importCompleted = false
            showingAlert = true
        case .success(let urls):
            guard let url = urls.first else { return }
            do {
                let rawText = try BillFileDecoder.readFile(at: url)
                let parsed = BillImportParser.parseCsv(
                    rawText: rawText,
                    categories: appState.allCategories,
                    existingTransactions: appState.allTransactions
                )
                if let errMsg = parsed.errorMessage {
                    alertTitle = "解析失败"
                    alertMessage = errMsg
                    importCompleted = false
                    showingAlert = true
                    return
                }
                loadedFileName = url.lastPathComponent
                parseResult = parsed
                categoryOverrides = [:]
                selectedIds = Set(parsed.items.filter { !$0.isDuplicate }.map(\.externalId))

                // Auto-select matching WeChat or Alipay account if available
                if parsed.source == .wechat,
                   let wxAcc = appState.accounts.first(where: { $0.iconKey == "wechat" || $0.name.contains("微信") }) {
                    targetAccountId = wxAcc.id
                } else if parsed.source == .alipay,
                          let aliAcc = appState.accounts.first(where: { $0.iconKey == "alipay" || $0.name.contains("支付宝") }) {
                    targetAccountId = aliAcc.id
                }
            } catch {
                alertTitle = "读取文件失败"
                alertMessage = error.localizedDescription
                importCompleted = false
                showingAlert = true
            }
        }
    }

    private func performImport() {
        let itemsToImport = selectedItems
        guard !itemsToImport.isEmpty else { return }
        do {
            let count = try appState.importBillItems(
                itemsToImport,
                accountId: targetAccountId,
                categoryOverrides: categoryOverrides
            )
            importCompleted = true
            alertTitle = "导入成功"
            alertMessage = "已成功导入 \(count) 笔账单至「\(appState.activeLedger.name)」，并已自动同步账户余额。"
            showingAlert = true
        } catch {
            importCompleted = false
            alertTitle = "导入失败"
            alertMessage = error.localizedDescription
            showingAlert = true
        }
    }
}
