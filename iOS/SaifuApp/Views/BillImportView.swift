import SwiftUI
import UniformTypeIdentifiers
import SaifuCore

struct BillImportView: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    @State private var showingFileImporter = false
    @State private var parseResult: BillParseResult?
    @State private var loadedFileName: String = ""
    @State private var rawCsvText: String = ""
    @State private var activeTemplateName: String? = nil
    @State private var isProcessingPdf: Bool = false
    @State private var showingTemplateEditor: Bool = false
    @State private var editingTemplate: CustomCsvMappingTemplate? = nil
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

    private var singleSelectedCurrency: String? {
        let codes = Set(selectedItems.map { $0.currencyCode.uppercased() })
        return codes.count == 1 ? codes.first : nil
    }

    private var selectedExpenseSummaryText: String {
        let expenses = selectedItems.filter { $0.type == .expense }
        if let code = singleSelectedCurrency {
            let sum = expenses.reduce(Int64(0)) { $0 + $1.amountCents }
            return appState.formatCents(sum, currencyCode: code)
        }
        let sumBase = expenses.reduce(Int64(0)) {
            $0 + appState.convertToBaseCents($1.amountCents, fromCurrency: $1.currencyCode)
        }
        return appState.formatBaseCents(sumBase)
    }

    private var selectedIncomeSummaryCents: Int64 {
        let incomes = selectedItems.filter { $0.type == .income }
        if singleSelectedCurrency != nil {
            return incomes.reduce(Int64(0)) { $0 + $1.amountCents }
        }
        return incomes.reduce(Int64(0)) {
            $0 + appState.convertToBaseCents($1.amountCents, fromCurrency: $1.currencyCode)
        }
    }

    private var selectedIncomeSummaryText: String {
        if let code = singleSelectedCurrency {
            return appState.formatCents(selectedIncomeSummaryCents, currencyCode: code)
        }
        return appState.formatBaseCents(selectedIncomeSummaryCents)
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
        .navigationTitle("多源账单导入（CSV / PDF）")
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
            allowedContentTypes: [.commaSeparatedText, .plainText, .pdf],
            allowsMultipleSelection: false
        ) { outcome in
            handleFileSelection(outcome)
        }
        .sheet(isPresented: $showingTemplateEditor) {
            CustomCsvTemplateEditorSheet(
                rawCsvText: rawCsvText,
                existingTemplate: editingTemplate
            ) { savedTemplate in
                appState.saveCsvTemplate(savedTemplate)
                if !rawCsvText.isEmpty {
                    applyCustomTemplate(savedTemplate)
                }
            }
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

                    Text("导入多源账单 CSV / 银行 PDF")
                        .font(.headline)

                    Text("自动识别微信支付（UTF-8）、支付宝（GB18030/GBK）、Apple Card（USD）、主流银行对账单 CSV 与银行 PDF（含扫描版 Apple Vision 本地 OCR），并支持自定义 CSV 列映射模板。")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 8)

                    if isProcessingPdf {
                        HStack(spacing: 10) {
                            ProgressView()
                            Text("正在本地提取 PDF 账单文本（扫描件将自动启用 Vision OCR）…")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                        .padding(.vertical, 6)
                    } else {
                        Button {
                            showingFileImporter = true
                        } label: {
                            Label("选择账单 CSV 或 PDF 文件", systemImage: "folder.badge.plus")
                                .font(.body.weight(.semibold))
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 6)
                        }
                        .buttonStyle(.borderedProminent)
                        .padding(.top, 4)
                    }

                    if !rawCsvText.isEmpty {
                        Button {
                            editingTemplate = nil
                            showingTemplateEditor = true
                        } label: {
                            Label("用自定义列映射解析「\(loadedFileName)」", systemImage: "tablecells.badge.ellipsis")
                                .font(.subheadline.weight(.medium))
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 4)
                        }
                        .buttonStyle(.bordered)
                    }
                }
                .padding(.vertical, 12)
            }

            Section {
                if appState.csvTemplates.isEmpty {
                    Text("针对冷门银行或信用卡导出的 CSV，可创建并保存自定义列映射模板，后续一键复用。")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                } else {
                    ForEach(appState.csvTemplates) { tpl in
                        HStack(spacing: 10) {
                            VStack(alignment: .leading, spacing: 3) {
                                Text(tpl.name)
                                    .font(.subheadline.weight(.medium))
                                Text("表头行 \(tpl.headerRowIndex + 1) · 日期列 \(tpl.dateColumnIndex + 1) · 金额列 \(tpl.amountColumnIndex + 1) · \(tpl.defaultCurrencyCode)")
                                    .font(.caption2.monospacedDigit())
                                    .foregroundStyle(.secondary)
                            }
                            Spacer()
                            if !rawCsvText.isEmpty {
                                Button("应用") {
                                    applyCustomTemplate(tpl)
                                }
                                .buttonStyle(.borderedProminent)
                                .controlSize(.small)
                            }
                            Button {
                                editingTemplate = tpl
                                showingTemplateEditor = true
                            } label: {
                                Image(systemName: "pencil")
                                    .font(.caption)
                            }
                            .buttonStyle(.bordered)
                            .controlSize(.small)
                        }
                        .swipeActions(edge: .trailing, allowsFullSwipe: true) {
                            Button(role: .destructive) {
                                appState.deleteCsvTemplate(id: tpl.id)
                            } label: {
                                Label("删除", systemImage: "trash")
                            }
                        }
                    }
                }

                Button {
                    editingTemplate = nil
                    showingTemplateEditor = true
                } label: {
                    Label("新建自定义 CSV 列映射模板", systemImage: "plus.circle")
                }
            } header: {
                Text("自定义 CSV 映射模板（\(appState.csvTemplates.count)）")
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

            Section("支持格式与导出指引") {
                Label("微信支付：我 → 服务 → 钱包 → 账单 → 常见问题 → 下载账单（CSV）", systemImage: "message.fill")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                Label("支付宝：我的 → 账单 → 右上角「开具交易流水证明」（CSV）", systemImage: "qrcode")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                Label("Apple Card：Wallet → Apple Card → Card Balance → Export Transactions（CSV）", systemImage: "creditcard.fill")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                Label("银行账单（招行/工行/建行/农行/中行/平安等）：手机银行导出交易流水 CSV 或 PDF 电子对账单", systemImage: "building.columns.fill")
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
                    let badgeColor = sourceBadgeColor(result.source)
                    let badgeText = activeTemplateName.map { "模板：\($0)" } ?? result.source.displayName
                    Text(badgeText)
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

                if !rawCsvText.isEmpty {
                    HStack(spacing: 8) {
                        Button {
                            editingTemplate = nil
                            showingTemplateEditor = true
                        } label: {
                            Label("自定义列映射", systemImage: "tablecells.badge.ellipsis")
                                .font(.caption.weight(.medium))
                        }
                        .buttonStyle(.bordered)
                        .controlSize(.small)

                        if !appState.csvTemplates.isEmpty {
                            Menu {
                                ForEach(appState.csvTemplates) { tpl in
                                    Button(tpl.name) {
                                        applyCustomTemplate(tpl)
                                    }
                                }
                            } label: {
                                Label("切换模板", systemImage: "line.3.horizontal.decrease.circle")
                                    .font(.caption.weight(.medium))
                            }
                            .buttonStyle(.bordered)
                            .controlSize(.small)
                        }
                        Spacer()
                    }
                }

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

    private func sourceBadgeColor(_ source: BillImportSource) -> Color {
        switch source {
        case .wechat: return SaifuTheme.incomeColor
        case .alipay: return SaifuTheme.transferColor
        case .appleCard: return .primary
        case .bankCsv: return SaifuTheme.brandPrimary
        case .bankPdf: return .purple
        case .customCsv: return SaifuTheme.warningColor
        case .unknown: return .secondary
        }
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
        let itemCurrency = item.currencyCode.uppercased()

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
                    if itemCurrency != appState.baseCurrencyCode.uppercased() {
                        Text(itemCurrency)
                            .font(.caption2.weight(.semibold))
                            .padding(.horizontal, 5)
                            .padding(.vertical, 1)
                            .background(SaifuTheme.controlFill, in: Capsule())
                            .foregroundStyle(.secondary)
                    }
                    if item.isDuplicate {
                        Text("疑似重复")
                            .font(.caption2.weight(.semibold))
                            .padding(.horizontal, 5)
                            .padding(.vertical, 1)
                            .background(SaifuTheme.warningColor.opacity(0.16), in: Capsule())
                            .foregroundStyle(SaifuTheme.warningColor)
                    }
                    Spacer()
                    Text(appState.formatCents(item.amountCents, currencyCode: itemCurrency, showPlus: item.type == .income))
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
                        Text("支出 \(selectedExpenseSummaryText)")
                            .font(.caption.weight(.semibold).monospacedDigit())
                            .foregroundStyle(SaifuTheme.expenseColor)
                        if selectedIncomeSummaryCents > 0 {
                            Text("收入 \(selectedIncomeSummaryText)")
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
            let ext = url.pathExtension.lowercased()
            if ext == "pdf" {
                handlePdfSelection(url)
            } else {
                handleCsvSelection(url)
            }
        }
    }

    private func handlePdfSelection(_ url: URL) {
        loadedFileName = url.lastPathComponent
        rawCsvText = ""
        activeTemplateName = nil
        parseResult = nil
        isProcessingPdf = true

        Task {
            defer {
                Task { @MainActor in isProcessingPdf = false }
            }
            do {
                let extractedText = try await VisionReceiptOcrService.extractPdfText(at: url)
                await MainActor.run {
                    let parsed = BillImportParser.parseBankPdfText(
                        rawText: extractedText,
                        categories: appState.allCategories,
                        existingTransactions: appState.allTransactions,
                        defaultCurrency: appState.baseCurrencyCode
                    )
                    if let errMsg = parsed.errorMessage, parsed.items.isEmpty {
                        alertTitle = "PDF 解析提示"
                        alertMessage = errMsg
                        importCompleted = false
                        showingAlert = true
                        return
                    }
                    applyParseResult(parsed, templateName: nil)
                }
            } catch {
                await MainActor.run {
                    alertTitle = "读取 PDF 失败"
                    alertMessage = error.localizedDescription
                    importCompleted = false
                    showingAlert = true
                }
            }
        }
    }

    private func handleCsvSelection(_ url: URL) {
        do {
            let text = try BillFileDecoder.readFile(at: url)
            loadedFileName = url.lastPathComponent
            rawCsvText = text
            let parsed = BillImportParser.parseCsv(
                rawText: text,
                categories: appState.allCategories,
                existingTransactions: appState.allTransactions
            )
            if let errMsg = parsed.errorMessage, parsed.items.isEmpty {
                parseResult = nil
                activeTemplateName = nil
                // Open custom CSV template editor directly when header auto-detection fails
                editingTemplate = nil
                showingTemplateEditor = true
                alertTitle = "需要列映射"
                alertMessage = errMsg
                return
            }
            applyParseResult(parsed, templateName: nil)
        } catch {
            alertTitle = "读取文件失败"
            alertMessage = error.localizedDescription
            importCompleted = false
            showingAlert = true
        }
    }

    private func applyCustomTemplate(_ template: CustomCsvMappingTemplate) {
        guard !rawCsvText.isEmpty else { return }
        let parsed = BillImportParser.parseWithCustomTemplate(
            rawText: rawCsvText,
            template: template,
            categories: appState.allCategories,
            existingTransactions: appState.allTransactions
        )
        if let errMsg = parsed.errorMessage, parsed.items.isEmpty {
            alertTitle = "模板解析失败"
            alertMessage = errMsg
            importCompleted = false
            showingAlert = true
            return
        }
        applyParseResult(parsed, templateName: template.name)
    }

    private func applyParseResult(_ parsed: BillParseResult, templateName: String?) {
        activeTemplateName = templateName
        parseResult = parsed
        categoryOverrides = [:]
        selectedIds = Set(parsed.items.filter { !$0.isDuplicate }.map(\.externalId))

        // Auto-select best matching account
        switch parsed.source {
        case .wechat:
            if let wx = appState.accounts.first(where: { $0.iconKey == "wechat" || $0.name.contains("微信") }) {
                targetAccountId = wx.id
            }
        case .alipay:
            if let ali = appState.accounts.first(where: { $0.iconKey == "alipay" || $0.name.contains("支付宝") }) {
                targetAccountId = ali.id
            }
        case .appleCard:
            if let cc = appState.accounts.first(where: { $0.name.localizedCaseInsensitiveContains("apple") || ($0.type == .creditCard && $0.currencyCode.uppercased() == "USD") })
                ?? appState.accounts.first(where: { $0.type == .creditCard }) {
                targetAccountId = cc.id
            }
        case .bankCsv, .bankPdf:
            if let bank = appState.accounts.first(where: { $0.type == .debitCard || $0.type == .creditCard }) {
                targetAccountId = bank.id
            }
        default:
            break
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

// MARK: - Phase 4.2: Custom CSV Column Mapping Template Editor

private struct CustomCsvTemplateEditorSheet: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    let rawCsvText: String
    let existingTemplate: CustomCsvMappingTemplate?
    let onSaveAndApply: (CustomCsvMappingTemplate) -> Void

    @State private var name: String = ""
    @State private var headerRowIndex: Int = 0
    @State private var dateColumnIndex: Int = 0
    @State private var amountColumnIndex: Int = 1
    @State private var incomeColumnSentinel: Int = -1
    @State private var directionColumnSentinel: Int = -1
    @State private var counterpartyColumnSentinel: Int = -1
    @State private var descriptionColumnSentinel: Int = -1
    @State private var categoryColumnSentinel: Int = -1
    @State private var noteColumnSentinel: Int = -1
    @State private var currencyColumnSentinel: Int = -1
    @State private var defaultCurrencyCode: String = "CNY"
    @State private var positiveAmountIsExpense: Bool = false

    private var tablePreview: CsvTablePreview? {
        guard !rawCsvText.isEmpty else { return nil }
        return BillImportParser.inspectCsvTable(rawText: rawCsvText, maxSampleRows: 4)
    }

    private var columnChoices: [(index: Int, label: String)] {
        if let preview = tablePreview, !preview.headers.isEmpty {
            return preview.headers.enumerated().map { idx, title in
                (idx, "列 \(idx + 1)：\(title)")
            }
        }
        return (0..<12).map { ($0, "第 \($0 + 1) 列") }
    }

    private var draftTemplate: CustomCsvMappingTemplate {
        CustomCsvMappingTemplate(
            id: existingTemplate?.id ?? UUID().uuidString,
            name: name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "自定义 CSV 模板" : name.trimmingCharacters(in: .whitespacesAndNewlines),
            headerRowIndex: max(headerRowIndex, 0),
            dateColumnIndex: max(dateColumnIndex, 0),
            amountColumnIndex: max(amountColumnIndex, 0),
            directionColumnIndex: directionColumnSentinel >= 0 ? directionColumnSentinel : nil,
            incomeAmountColumnIndex: incomeColumnSentinel >= 0 ? incomeColumnSentinel : nil,
            counterpartyColumnIndex: counterpartyColumnSentinel >= 0 ? counterpartyColumnSentinel : nil,
            descriptionColumnIndex: descriptionColumnSentinel >= 0 ? descriptionColumnSentinel : nil,
            categoryColumnIndex: categoryColumnSentinel >= 0 ? categoryColumnSentinel : nil,
            noteColumnIndex: noteColumnSentinel >= 0 ? noteColumnSentinel : nil,
            currencyColumnIndex: currencyColumnSentinel >= 0 ? currencyColumnSentinel : nil,
            defaultCurrencyCode: defaultCurrencyCode,
            positiveAmountIsExpense: positiveAmountIsExpense
        )
    }

    private var liveTestResult: BillParseResult? {
        guard !rawCsvText.isEmpty else { return nil }
        return BillImportParser.parseWithCustomTemplate(
            rawText: rawCsvText,
            template: draftTemplate,
            categories: appState.allCategories,
            existingTransactions: appState.allTransactions
        )
    }

    var body: some View {
        NavigationStack {
            Form {
                if let preview = tablePreview, !preview.headers.isEmpty {
                    Section("CSV 表格预览（共 \(preview.totalDataRows) 行数据）") {
                        ScrollView(.horizontal, showsIndicators: true) {
                            VStack(alignment: .leading, spacing: 6) {
                                HStack(spacing: 8) {
                                    ForEach(Array(preview.headers.enumerated()), id: \.offset) { idx, h in
                                        Text("\(idx + 1). \(h)")
                                            .font(.caption2.weight(.bold))
                                            .padding(.horizontal, 6)
                                            .padding(.vertical, 3)
                                            .background(SaifuTheme.brandPrimary.opacity(0.14), in: RoundedRectangle(cornerRadius: 6))
                                            .frame(minWidth: 82, alignment: .leading)
                                    }
                                }
                                ForEach(Array(preview.sampleRows.prefix(3).enumerated()), id: \.offset) { _, row in
                                    HStack(spacing: 8) {
                                        ForEach(0..<preview.headers.count, id: \.self) { cIdx in
                                            let cell = cIdx < row.count ? row[cIdx] : ""
                                            Text(cell.isEmpty ? "—" : cell)
                                                .font(.caption2.monospacedDigit())
                                                .foregroundStyle(.secondary)
                                                .lineLimit(1)
                                                .frame(minWidth: 82, alignment: .leading)
                                        }
                                    }
                                }
                            }
                            .padding(.vertical, 4)
                        }
                    }
                }

                if let test = liveTestResult {
                    Section("实时试解析预览") {
                        HStack {
                            Label(
                                test.items.isEmpty ? "尚未匹配到有效账单" : "成功识别 \(test.items.count) 笔（重复 \(test.duplicateCount) · 跳过 \(test.skippedCount)）",
                                systemImage: test.items.isEmpty ? "exclamationmark.triangle.fill" : "checkmark.circle.fill"
                            )
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(test.items.isEmpty ? SaifuTheme.warningColor : SaifuTheme.incomeColor)
                        }
                        ForEach(test.items.prefix(2)) { sample in
                            HStack {
                                Text(sample.counterparty.isEmpty ? sample.description : sample.counterparty)
                                    .font(.caption)
                                    .lineLimit(1)
                                Spacer()
                                Text(appState.formatCents(sample.amountCents, currencyCode: sample.currencyCode, showPlus: sample.type == .income))
                                    .font(.caption.weight(.semibold).monospacedDigit())
                                    .foregroundStyle(sample.type == .expense ? SaifuTheme.expenseColor : SaifuTheme.incomeColor)
                            }
                        }
                    }
                }

                Section("模板基础信息") {
                    TextField("模板名称（如：招行信用卡 CSV）", text: $name)
                    Stepper("表头所在行：第 \(headerRowIndex + 1) 行", value: $headerRowIndex, in: 0...40)
                    Picker("默认币种", selection: $defaultCurrencyCode) {
                        ForEach(appState.currencyRates) { rate in
                            Text("\(rate.currencyCode) · \(rate.displayName)").tag(rate.currencyCode)
                        }
                    }
                }

                Section("核心必填列映射") {
                    Picker("日期列", selection: $dateColumnIndex) {
                        ForEach(columnChoices, id: \.index) { choice in
                            Text(choice.label).tag(choice.index)
                        }
                    }
                    Picker(incomeColumnSentinel >= 0 ? "支出金额列" : "交易金额列", selection: $amountColumnIndex) {
                        ForEach(columnChoices, id: \.index) { choice in
                            Text(choice.label).tag(choice.index)
                        }
                    }
                    optionalColumnPicker(title: "收入金额列（双列模式）", selection: $incomeColumnSentinel)
                    optionalColumnPicker(title: "收支方向列（单列模式）", selection: $directionColumnSentinel)

                    if incomeColumnSentinel < 0 && directionColumnSentinel < 0 {
                        Toggle("正数表示支出（如美卡/信用卡账单）", isOn: $positiveAmountIsExpense)
                    }
                }

                Section("可选辅助列映射") {
                    optionalColumnPicker(title: "商户 / 交易对方列", selection: $counterpartyColumnSentinel)
                    optionalColumnPicker(title: "商品 / 摘要列", selection: $descriptionColumnSentinel)
                    optionalColumnPicker(title: "分类列", selection: $categoryColumnSentinel)
                    optionalColumnPicker(title: "备注列", selection: $noteColumnSentinel)
                    optionalColumnPicker(title: "币种列", selection: $currencyColumnSentinel)
                }
            }
            .formStyle(.grouped)
            .navigationTitle(existingTemplate == nil ? "新建 CSV 映射模板" : "编辑 CSV 映射模板")
            .saifuInlineNavigationTitle()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(rawCsvText.isEmpty ? "保存" : "保存并解析") {
                        onSaveAndApply(draftTemplate)
                        dismiss()
                    }
                }
            }
            .onAppear(perform: populateInitialValues)
        }
        .saifuMacSheetFrame(width: 540, height: 680)
    }

    private func optionalColumnPicker(title: String, selection: Binding<Int>) -> some View {
        Picker(title, selection: selection) {
            Text("不使用").tag(-1)
            ForEach(columnChoices, id: \.index) { choice in
                Text(choice.label).tag(choice.index)
            }
        }
    }

    private func populateInitialValues() {
        if let tpl = existingTemplate {
            name = tpl.name
            headerRowIndex = tpl.headerRowIndex
            dateColumnIndex = tpl.dateColumnIndex
            amountColumnIndex = tpl.amountColumnIndex
            incomeColumnSentinel = tpl.incomeAmountColumnIndex ?? -1
            directionColumnSentinel = tpl.directionColumnIndex ?? -1
            counterpartyColumnSentinel = tpl.counterpartyColumnIndex ?? -1
            descriptionColumnSentinel = tpl.descriptionColumnIndex ?? -1
            categoryColumnSentinel = tpl.categoryColumnIndex ?? -1
            noteColumnSentinel = tpl.noteColumnIndex ?? -1
            currencyColumnSentinel = tpl.currencyColumnIndex ?? -1
            defaultCurrencyCode = tpl.defaultCurrencyCode
            positiveAmountIsExpense = tpl.positiveAmountIsExpense
        } else if let preview = tablePreview {
            headerRowIndex = preview.headerRowIndex
            defaultCurrencyCode = appState.baseCurrencyCode
            // Smart initial guess from detected headers
            for (idx, h) in preview.headers.enumerated() {
                let lower = h.lowercased()
                if lower.contains("日期") || lower.contains("时间") || lower.contains("date") {
                    dateColumnIndex = idx
                } else if lower.contains("支出") || lower.contains("借方") || lower.contains("debit") {
                    amountColumnIndex = idx
                } else if lower.contains("收入") || lower.contains("贷方") || lower.contains("credit") {
                    incomeColumnSentinel = idx
                } else if lower.contains("金额") || lower.contains("amount") {
                    amountColumnIndex = idx
                } else if lower.contains("收/支") || lower.contains("收支") || lower.contains("方向") || lower.contains("type") {
                    directionColumnSentinel = idx
                } else if lower.contains("商户") || lower.contains("对方") || lower.contains("merchant") {
                    counterpartyColumnSentinel = idx
                } else if lower.contains("摘要") || lower.contains("商品") || lower.contains("description") {
                    descriptionColumnSentinel = idx
                } else if lower.contains("分类") || lower.contains("category") {
                    categoryColumnSentinel = idx
                } else if lower.contains("备注") || lower.contains("note") || lower.contains("memo") {
                    noteColumnSentinel = idx
                } else if lower.contains("币种") || lower.contains("currency") {
                    currencyColumnSentinel = idx
                }
            }
        } else {
            defaultCurrencyCode = appState.baseCurrencyCode
        }
    }
}
