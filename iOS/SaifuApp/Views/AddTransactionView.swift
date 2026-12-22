import SwiftUI
import PhotosUI
import SaifuCore

struct AddTransactionView: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    let editingTransaction: SaifuCore.Transaction?
    let initialDate: Date
    let initialType: TransactionType
    let initialPrefill: SmartCapturePrefill?

    @State private var txType: TransactionType = .expense
    @State private var expression: String = ""
    @State private var selectedCurrencyCode: String = CurrencyConverter.defaultCurrency
    @State private var selectedParentCategoryId: Int64?
    @State private var selectedCategoryId: Int64?
    @State private var selectedAccountId: Int64 = 1
    @State private var selectedToAccountId: Int64 = 2
    @State private var occurredAt: Date = Date()
    @State private var note: String = ""
    @State private var selectedTagIds: Set<Int64> = []
    @State private var markPendingReimbursement: Bool = false
    @State private var attachmentPaths: [String] = []
    @State private var pickedPhotoItems: [PhotosPickerItem] = []
    @State private var previewAttachmentPath: String?
    @State private var showingNewTagSheet = false
    @State private var showingRefundSheet = false
    @State private var showingVoiceSheet = false
    @State private var showingOcrSheet = false
    @State private var isApplyingPrefill = false
    @State private var errorMessage: String?

    init(
        editingTransaction: SaifuCore.Transaction? = nil,
        initialDate: Date = Date(),
        initialType: TransactionType = .expense,
        initialPrefill: SmartCapturePrefill? = nil
    ) {
        self.editingTransaction = editingTransaction
        self.initialDate = initialDate
        self.initialType = initialType
        self.initialPrefill = initialPrefill
    }

    private var filteredParentCategories: [SaifuCore.Category] {
        let target: CategoryType = txType == .income ? .income : .expense
        return appState.categories.filter { $0.type == target }
    }

    private var activeSubCategories: [SaifuCore.Category] {
        guard let parentId = selectedParentCategoryId else { return [] }
        return appState.subCategories(for: parentId)
    }

    private var editingDetail: TransactionDetail? {
        guard let tx = editingTransaction else { return nil }
        return appState.allDetails().first(where: { $0.id == tx.id })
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
                if editingTransaction?.type == .refund {
                    HStack(spacing: 6) {
                        Image(systemName: "arrow.uturn.backward.circle.fill")
                        Text(editingTransaction?.isReimbursementInflow == true ? "报销入账记录" : "退款冲减记录")
                            .font(.subheadline.weight(.medium))
                    }
                    .foregroundStyle(SaifuTheme.incomeColor)
                    .padding(.top, 10)
                } else {
                    Picker("类型", selection: $txType) {
                        Text("支出").tag(TransactionType.expense)
                        Text("收入").tag(TransactionType.income)
                        Text("转账").tag(TransactionType.transfer)
                    }
                    .pickerStyle(.segmented)
                    .padding(.horizontal, 16)
                    .padding(.top, 10)
                    .onChange(of: txType) { _, _ in
                        guard !isApplyingPrefill else { return }
                        if txType != .transfer {
                            let firstParent = filteredParentCategories.first?.id
                            selectedParentCategoryId = firstParent
                            selectedCategoryId = firstParent
                        }
                        if txType != .expense {
                            markPendingReimbursement = false
                        }
                    }

                    if editingTransaction == nil {
                        HStack(spacing: 8) {
                            Button {
                                showingVoiceSheet = true
                            } label: {
                                Label("语音 / 一句话", systemImage: "mic.fill")
                                    .font(.caption.weight(.semibold))
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 7)
                                    .background(SaifuTheme.brandPrimary.opacity(0.11), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                                    .foregroundStyle(SaifuTheme.brandPrimary)
                            }
                            .buttonStyle(.plain)

                            Button {
                                showingOcrSheet = true
                            } label: {
                                Label("扫小票 / 截图 OCR", systemImage: "doc.viewfinder")
                                    .font(.caption.weight(.semibold))
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 7)
                                    .background(SaifuTheme.transferColor.opacity(0.11), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                                    .foregroundStyle(SaifuTheme.transferColor)
                            }
                            .buttonStyle(.plain)
                        }
                        .padding(.horizontal, 16)
                        .padding(.top, 8)
                    }
                }

                // Hero Amount Display with Currency Selector
                VStack(spacing: 4) {
                    HStack(alignment: .firstTextBaseline, spacing: 6) {
                        Menu {
                            ForEach(appState.currencyRates) { rate in
                                Button {
                                    selectedCurrencyCode = rate.currencyCode
                                } label: {
                                    if rate.currencyCode == selectedCurrencyCode {
                                        Label("\(rate.currencyCode) · \(rate.displayName) (\(rate.symbol))", systemImage: "checkmark")
                                    } else {
                                        Text("\(rate.currencyCode) · \(rate.displayName) (\(rate.symbol))")
                                    }
                                }
                            }
                        } label: {
                            HStack(spacing: 3) {
                                Text(CurrencyConverter.symbol(for: selectedCurrencyCode, rates: appState.currencyRateMap))
                                    .font(.title2.weight(.semibold))
                                Image(systemName: "chevron.down")
                                    .font(.system(size: 10, weight: .bold))
                            }
                            .foregroundStyle(accentColor)
                            .padding(.horizontal, 8)
                            .padding(.vertical, 4)
                            .background(accentColor.opacity(0.1), in: Capsule())
                        }
                        #if os(macOS)
                        TextField("0.00", text: $expression)
                            .textFieldStyle(.plain)
                            .multilineTextAlignment(.trailing)
                            .font(.system(size: 36, weight: .bold, design: .rounded).monospacedDigit())
                            .foregroundStyle(accentColor)
                            .onSubmit { save(dismissAfter: true) }
                        #else
                        Spacer()
                        Text(expression.isEmpty ? "0.00" : expression)
                            .font(.system(size: 38, weight: .bold, design: .rounded).monospacedDigit())
                            .foregroundStyle(accentColor)
                            .lineLimit(1)
                            .minimumScaleFactor(0.5)
                        #endif
                    }

                    if selectedCurrencyCode.uppercased() != appState.baseCurrencyCode.uppercased(),
                       let cents = ExpressionEvaluator.evaluateToCents(expression), cents > 0 {
                        HStack {
                            Spacer()
                            let converted = appState.convertToBaseCents(cents, fromCurrency: selectedCurrencyCode)
                            Text("折合 \(appState.baseCurrencyCode) ≈ \(appState.formatBaseCents(converted))")
                                .font(.caption.monospacedDigit())
                                .foregroundStyle(.secondary)
                        }
                    }
                }
                .padding(.horizontal, 20)
                .padding(.vertical, 12)
                .onChange(of: selectedAccountId) { _, newAccId in
                    guard !isApplyingPrefill else { return }
                    if editingTransaction == nil,
                       let acc = appState.accounts.first(where: { $0.id == newAccId }) {
                        selectedCurrencyCode = acc.currencyCode
                    }
                }

                if let errorMessage {
                    Text(errorMessage)
                        .font(.caption)
                        .foregroundStyle(SaifuTheme.expenseColor)
                        .padding(.bottom, 6)
                }

                Divider()

                ScrollView {
                    VStack(spacing: 14) {
                        if txType == .transfer {
                            VStack(spacing: 10) {
                                accountPickerRow(title: "转出账户", selection: $selectedAccountId)
                                accountPickerRow(title: "转入账户", selection: $selectedToAccountId)
                            }
                        } else {
                            // Top-level Category Grid
                            LazyVGrid(
                                columns: [GridItem(.adaptive(minimum: 68), spacing: 10)],
                                spacing: 14
                            ) {
                                ForEach(filteredParentCategories) { cat in
                                    let isSelected = selectedParentCategoryId == cat.id
                                    let color = Color(hex: cat.colorHex)
                                    Button {
                                        selectedParentCategoryId = cat.id
                                        selectedCategoryId = cat.id
                                    } label: {
                                        VStack(spacing: 6) {
                                            Image(systemName: SaifuTheme.sfSymbol(for: cat.iconKey))
                                                .font(.callout.weight(.semibold))
                                                .foregroundStyle(isSelected ? .white : color)
                                                .frame(width: 44, height: 44)
                                                .background(isSelected ? color : color.opacity(0.13))
                                                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                                                .overlay(
                                                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                                                        .strokeBorder(isSelected ? color : .clear, lineWidth: 1.5)
                                                )
                                            Text(cat.name)
                                                .font(.caption)
                                                .fontWeight(isSelected ? .semibold : .regular)
                                                .foregroundStyle(isSelected ? .primary : .secondary)
                                                .lineLimit(1)
                                        }
                                        .frame(maxWidth: .infinity)
                                    }
                                    .buttonStyle(.plain)
                                }
                            }

                            // Sub-category Strip (when parent has children)
                            if !activeSubCategories.isEmpty, let parentId = selectedParentCategoryId {
                                ScrollView(.horizontal, showsIndicators: false) {
                                    HStack(spacing: 8) {
                                        subCategoryChip(
                                            title: "不细分",
                                            selected: selectedCategoryId == parentId
                                        ) {
                                            selectedCategoryId = parentId
                                        }
                                        ForEach(activeSubCategories) { sub in
                                            subCategoryChip(
                                                title: sub.name,
                                                selected: selectedCategoryId == sub.id
                                            ) {
                                                selectedCategoryId = sub.id
                                            }
                                        }
                                    }
                                    .padding(.vertical, 2)
                                }
                            }
                        }

                        // Metadata Card Group
                        VStack(spacing: 10) {
                            if txType != .transfer {
                                accountPickerRow(title: "账户", selection: $selectedAccountId)
                            }

                            DatePicker("日期时间", selection: $occurredAt, displayedComponents: [.date, .hourAndMinute])
                                .padding(.horizontal, 14)
                                .padding(.vertical, 9)
                                .background(SaifuTheme.cardSurface)
                                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                            TextField("备注（可选）", text: $note)
                                .textFieldStyle(.plain)
                                .padding(.horizontal, 14)
                                .padding(.vertical, 11)
                                .background(SaifuTheme.cardSurface)
                                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                            // Tags Row
                            VStack(alignment: .leading, spacing: 8) {
                                HStack {
                                    Label("标签", systemImage: "tag")
                                        .font(.caption.weight(.medium))
                                        .foregroundStyle(.secondary)
                                    Spacer()
                                    Button {
                                        showingNewTagSheet = true
                                    } label: {
                                        Label("新标签", systemImage: "plus")
                                            .font(.caption.weight(.medium))
                                    }
                                    .buttonStyle(.plain)
                                    .foregroundStyle(SaifuTheme.brandPrimary)
                                }

                                if appState.tags.isEmpty {
                                    Text("暂无标签，可点击右上角快速新建")
                                        .font(.caption2)
                                        .foregroundStyle(.tertiary)
                                } else {
                                    ScrollView(.horizontal, showsIndicators: false) {
                                        HStack(spacing: 8) {
                                            ForEach(appState.tags) { tag in
                                                let selected = selectedTagIds.contains(tag.id)
                                                let tint = Color(hex: tag.colorHex)
                                                Button {
                                                    if selected {
                                                        selectedTagIds.remove(tag.id)
                                                    } else {
                                                        selectedTagIds.insert(tag.id)
                                                    }
                                                } label: {
                                                    Text("#\(tag.name)")
                                                        .font(.caption.weight(.medium))
                                                        .padding(.horizontal, 10)
                                                        .padding(.vertical, 5)
                                                        .background(selected ? tint : tint.opacity(0.12))
                                                        .foregroundStyle(selected ? .white : tint)
                                                        .clipShape(Capsule())
                                                }
                                                .buttonStyle(.plain)
                                            }
                                        }
                                    }
                                }
                            }
                            .padding(.horizontal, 14)
                            .padding(.vertical, 10)
                            .background(SaifuTheme.cardSurface)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                            // Pending Reimbursement Toggle (Expenses only)
                            if txType == .expense && editingTransaction?.reimbursementStatus != .reimbursed {
                                Toggle(isOn: $markPendingReimbursement) {
                                    Label("标记为待报销", systemImage: "doc.text.magnifyingglass")
                                        .font(.subheadline)
                                }
                                .padding(.horizontal, 14)
                                .padding(.vertical, 9)
                                .background(SaifuTheme.cardSurface)
                                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                            }

                            // Receipt Photo Attachments
                            VStack(alignment: .leading, spacing: 8) {
                                HStack {
                                    Label("票据图片（\(attachmentPaths.count)/4）", systemImage: "paperclip")
                                        .font(.caption.weight(.medium))
                                        .foregroundStyle(.secondary)
                                    Spacer()
                                    if attachmentPaths.count < 4 {
                                        PhotosPicker(
                                            selection: $pickedPhotoItems,
                                            maxSelectionCount: max(1, 4 - attachmentPaths.count),
                                            matching: .images
                                        ) {
                                            Label("添加图片", systemImage: "photo.badge.plus")
                                                .font(.caption.weight(.medium))
                                                .foregroundStyle(SaifuTheme.brandPrimary)
                                        }
                                    }
                                }

                                if !attachmentPaths.isEmpty {
                                    ScrollView(.horizontal, showsIndicators: false) {
                                        HStack(spacing: 10) {
                                            ForEach(attachmentPaths, id: \.self) { path in
                                                ZStack(alignment: .topTrailing) {
                                                    Group {
                                                        if let img = AttachmentStorage.loadSwiftUIImage(for: path) {
                                                            img
                                                                .resizable()
                                                                .scaledToFill()
                                                        } else {
                                                            Image(systemName: "photo")
                                                                .foregroundStyle(.secondary)
                                                                .frame(maxWidth: .infinity, maxHeight: .infinity)
                                                                .background(SaifuTheme.subtleFill)
                                                        }
                                                    }
                                                    .frame(width: 66, height: 66)
                                                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                                                    .onTapGesture {
                                                        previewAttachmentPath = path
                                                    }

                                                    Button {
                                                        attachmentPaths.removeAll { $0 == path }
                                                    } label: {
                                                        Image(systemName: "xmark.circle.fill")
                                                            .font(.caption)
                                                            .foregroundStyle(.white, .black.opacity(0.65))
                                                    }
                                                    .buttonStyle(.plain)
                                                    .offset(x: 4, y: -4)
                                                }
                                            }
                                        }
                                        .padding(.top, 4)
                                    }
                                }
                            }
                            .padding(.horizontal, 14)
                            .padding(.vertical, 10)
                            .background(SaifuTheme.cardSurface)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                            // Partial / Full Refund Entry when editing an expense
                            if let detail = editingDetail,
                               detail.transaction.type == .expense,
                               detail.netExpenseCents > 0 {
                                Button {
                                    showingRefundSheet = true
                                } label: {
                                    HStack {
                                        Label("对该笔支出发起退款", systemImage: "arrow.uturn.backward.circle")
                                        Spacer()
                                        Text("可退 \(MoneyFormatter.formatCents(detail.netExpenseCents))")
                                            .font(.caption.monospacedDigit())
                                            .foregroundStyle(.secondary)
                                        Image(systemName: "chevron.right")
                                            .font(.caption2)
                                            .foregroundStyle(.tertiary)
                                    }
                                    .font(.subheadline.weight(.medium))
                                    .foregroundStyle(SaifuTheme.brandPrimary)
                                    .padding(.horizontal, 14)
                                    .padding(.vertical, 11)
                                    .background(SaifuTheme.cardSurface)
                                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                    .padding(16)
                }
                .background(SaifuTheme.windowBackground)

                CalculatorKeypadView(
                    expression: $expression,
                    accentColor: accentColor,
                    onSaveAndContinue: { save(dismissAfter: false) },
                    onSave: { save(dismissAfter: true) }
                )
            }
            .navigationTitle(editingTransaction == nil ? "记一笔" : "编辑账单")
            .saifuInlineNavigationTitle()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                #if os(macOS)
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") { save(dismissAfter: true) }
                        .keyboardShortcut(.return, modifiers: .command)
                }
                #endif
            }
            .onAppear(perform: loadInitialValues)
            .onChange(of: pickedPhotoItems) { _, newItems in
                guard !newItems.isEmpty else { return }
                Task {
                    for item in newItems {
                        if attachmentPaths.count >= 4 { break }
                        if let data = try? await item.loadTransferable(type: Data.self),
                           let saved = AttachmentStorage.saveImageData(data) {
                            await MainActor.run {
                                attachmentPaths.append(saved)
                            }
                        }
                    }
                    await MainActor.run {
                        pickedPhotoItems = []
                    }
                }
            }
            .sheet(isPresented: $showingNewTagSheet) {
                TagEditorView(tag: nil)
            }
            .sheet(isPresented: $showingVoiceSheet) {
                VoiceQuickInputSheet(
                    onFillForm: { prefill in
                        applySmartPrefill(prefill)
                    },
                    onSaved: { _ in
                        dismiss()
                    }
                )
            }
            .sheet(isPresented: $showingOcrSheet) {
                ReceiptOcrSheet(
                    onFillForm: { prefill in
                        applySmartPrefill(prefill)
                    },
                    onSaved: { _ in
                        dismiss()
                    }
                )
            }
            .sheet(isPresented: $showingRefundSheet) {
                if let detail = editingDetail {
                    RefundSheetView(detail: detail) {
                        dismiss()
                    }
                }
            }
            .sheet(item: Binding(
                get: { previewAttachmentPath.map { AttachmentPreviewItem(path: $0) } },
                set: { previewAttachmentPath = $0?.path }
            )) { item in
                AttachmentPreviewSheet(path: item.path)
            }
        }
        .saifuMacSheetFrame(width: 500, height: 700)
    }

    private func subCategoryChip(title: String, selected: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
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
            .labelsHidden()
            .pickerStyle(.menu)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 8)
        .background(SaifuTheme.cardSurface)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    private func loadInitialValues() {
        if let tx = editingTransaction {
            txType = tx.type
            expression = MoneyFormatter.formatEditableYuan(tx.amountCents)
            selectedCurrencyCode = tx.currencyCode
            selectedCategoryId = tx.categoryId
            if let catId = tx.categoryId,
               let cat = appState.allCategories.first(where: { $0.id == catId }) {
                selectedParentCategoryId = cat.parentId ?? cat.id
            } else {
                selectedParentCategoryId = filteredParentCategories.first?.id
            }
            selectedAccountId = tx.accountId
            if let toId = tx.toAccountId { selectedToAccountId = toId }
            occurredAt = Date(timeIntervalSince1970: Double(tx.occurredAtEpochMs) / 1000.0)
            note = tx.note
            selectedTagIds = Set(tx.tagIds)
            markPendingReimbursement = tx.reimbursementStatus == .pending
            attachmentPaths = tx.attachmentPaths
        } else {
            txType = initialType
            occurredAt = initialDate
            let firstParent = filteredParentCategories.first?.id
            selectedParentCategoryId = firstParent
            selectedCategoryId = firstParent
            if let firstAcc = appState.accounts.first {
                selectedAccountId = firstAcc.id
                selectedCurrencyCode = firstAcc.currencyCode
            } else {
                selectedCurrencyCode = appState.baseCurrencyCode
            }
            if appState.accounts.count > 1 {
                selectedToAccountId = appState.accounts[1].id
            }
            if let initialPrefill {
                applySmartPrefill(initialPrefill)
            }
        }
    }

    private func applySmartPrefill(_ prefill: SmartCapturePrefill) {
        let parsed = prefill.parsed
        isApplyingPrefill = true

        txType = parsed.type
        if prefill.effectiveAmountCents > 0 {
            expression = MoneyFormatter.formatEditableYuan(prefill.effectiveAmountCents)
        }

        if let accId = parsed.suggestedAccountId,
           appState.accounts.contains(where: { $0.id == accId }) {
            selectedAccountId = accId
        } else if let firstAcc = appState.accounts.first {
            selectedAccountId = firstAcc.id
        }

        if parsed.type == .transfer {
            if let toId = parsed.suggestedToAccountId,
               toId != selectedAccountId,
               appState.accounts.contains(where: { $0.id == toId }) {
                selectedToAccountId = toId
            } else if let alt = appState.accounts.first(where: { $0.id != selectedAccountId }) {
                selectedToAccountId = alt.id
            }
        } else {
            if let catId = parsed.suggestedCategoryId,
               let cat = appState.allCategories.first(where: { $0.id == catId }) {
                selectedParentCategoryId = cat.parentId ?? cat.id
                selectedCategoryId = cat.id
            } else {
                let targetCatType: CategoryType = parsed.type == .income ? .income : .expense
                let fallbackParent = appState.categories.first(where: { $0.type == targetCatType })?.id
                selectedParentCategoryId = fallbackParent
                selectedCategoryId = fallbackParent
            }
        }

        let trimmedCurrency = parsed.currencyCode.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        if !trimmedCurrency.isEmpty {
            selectedCurrencyCode = trimmedCurrency
        } else if let acc = appState.accounts.first(where: { $0.id == selectedAccountId }) {
            selectedCurrencyCode = acc.currencyCode
        }

        if let ms = parsed.occurredAtEpochMs {
            occurredAt = Date(timeIntervalSince1970: Double(ms) / 1000.0)
        }
        note = parsed.note

        var resolvedTagIds = Set(parsed.suggestedTagIds)
        for tagName in parsed.suggestedTagNames {
            let trimmed = tagName.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty else { continue }
            if let existing = appState.tags.first(where: { $0.name.caseInsensitiveCompare(trimmed) == .orderedSame }) {
                resolvedTagIds.insert(existing.id)
            } else {
                let created = appState.saveTag(Tag(name: trimmed, colorHex: "#0D7A6F"))
                resolvedTagIds.insert(created.id)
            }
        }
        if !resolvedTagIds.isEmpty {
            selectedTagIds = resolvedTagIds
        }

        if let path = prefill.attachmentPath,
           !path.isEmpty,
           !attachmentPaths.contains(path),
           attachmentPaths.count < 4 {
            attachmentPaths.append(path)
        }

        errorMessage = nil
        DispatchQueue.main.async {
            isApplyingPrefill = false
        }
    }

    private func save(dismissAfter: Bool) {
        guard let cents = ExpressionEvaluator.evaluateToCents(expression), cents > 0 else {
            errorMessage = "请输入大于 0 的金额"
            return
        }

        let resolvedReimbStatus: ReimbursementStatus = {
            if let orig = editingTransaction, orig.reimbursementStatus == .reimbursed {
                return .reimbursed
            }
            if txType == .expense && markPendingReimbursement {
                return .pending
            }
            return .none
        }()

        let tx = SaifuCore.Transaction(
            id: editingTransaction?.id ?? 0,
            ledgerId: editingTransaction?.ledgerId ?? appState.activeLedger.id,
            type: txType,
            amountCents: cents,
            currencyCode: selectedCurrencyCode,
            categoryId: txType == .transfer ? nil : selectedCategoryId,
            accountId: selectedAccountId,
            toAccountId: txType == .transfer ? selectedToAccountId : nil,
            occurredAtEpochMs: Int64(occurredAt.timeIntervalSince1970 * 1000),
            note: note.trimmingCharacters(in: .whitespacesAndNewlines),
            createdAtEpochMs: editingTransaction?.createdAtEpochMs ?? 0,
            tagIds: Array(selectedTagIds).sorted(),
            attachmentPaths: attachmentPaths,
            reimbursementStatus: resolvedReimbStatus,
            reimbursedAtEpochMs: editingTransaction?.reimbursedAtEpochMs,
            reimbursedAccountId: editingTransaction?.reimbursedAccountId,
            relatedTransactionId: editingTransaction?.relatedTransactionId,
            recurringRuleId: editingTransaction?.recurringRuleId,
            installmentPlanId: editingTransaction?.installmentPlanId,
            externalId: editingTransaction?.externalId
        )

        do {
            try appState.saveTransaction(tx)
            errorMessage = nil
            if dismissAfter {
                dismiss()
            } else {
                expression = ""
                note = ""
                selectedTagIds = []
                markPendingReimbursement = false
                attachmentPaths = []
            }
        } catch {
            errorMessage = error.localizedDescription
        }
    }
}

// MARK: - Refund Sheet (F12)

struct RefundSheetView: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    let detail: TransactionDetail
    var onRefunded: (() -> Void)? = nil

    @State private var amountText: String = ""
    @State private var receiveAccountId: Int64 = 1
    @State private var refundDate: Date = Date()
    @State private var note: String = ""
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

                Section("原支出信息") {
                    LabeledContent("分类", value: detail.categoryDisplayName)
                    LabeledContent("原支出金额", value: MoneyFormatter.formatCents(detail.transaction.amountCents))
                    if detail.refundedCents > 0 {
                        LabeledContent("累计已退", value: MoneyFormatter.formatCents(detail.refundedCents))
                    }
                    LabeledContent("剩余可退上限") {
                        Text(MoneyFormatter.formatCents(detail.netExpenseCents))
                            .font(.subheadline.weight(.semibold).monospacedDigit())
                            .foregroundStyle(SaifuTheme.brandPrimary)
                    }
                }

                Section("退款入账") {
                    TextField("退款金额（元）", text: $amountText)
                        .saifuDecimalKeyboard()

                    Picker("退回账户", selection: $receiveAccountId) {
                        ForEach(appState.accounts) { acc in
                            Text(acc.name).tag(acc.id)
                        }
                    }

                    DatePicker("退款日期", selection: $refundDate, displayedComponents: [.date, .hourAndMinute])
                    TextField("备注（可选）", text: $note)
                }
            }
            .formStyle(.grouped)
            .navigationTitle("发起退款")
            .saifuInlineNavigationTitle()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("确认退款") { submitRefund() }
                }
            }
            .onAppear {
                amountText = MoneyFormatter.formatEditableYuan(detail.netExpenseCents)
                receiveAccountId = detail.transaction.accountId
                note = detail.transaction.note.isEmpty ? "退款" : "退款：\(detail.transaction.note)"
            }
        }
        .saifuMacSheetFrame(width: 440, height: 460)
    }

    private func submitRefund() {
        guard let cents = MoneyFormatter.parseYuanToCents(amountText), cents > 0 else {
            errorMessage = "请输入大于 0 的退款金额"
            return
        }
        do {
            try appState.recordRefund(
                originalExpenseId: detail.id,
                amountCents: cents,
                accountId: receiveAccountId,
                date: refundDate,
                note: note.trimmingCharacters(in: .whitespacesAndNewlines)
            )
            onRefunded?()
            dismiss()
        } catch {
            errorMessage = error.localizedDescription
        }
    }
}

// MARK: - Attachment Preview

private struct AttachmentPreviewItem: Identifiable {
    let path: String
    var id: String { path }
}

private struct AttachmentPreviewSheet: View {
    @Environment(\.dismiss) private var dismiss
    let path: String

    var body: some View {
        NavigationStack {
            ZStack {
                Color.black.ignoresSafeArea()
                if let img = AttachmentStorage.loadSwiftUIImage(for: path) {
                    img
                        .resizable()
                        .scaledToFit()
                        .padding()
                } else {
                    ContentUnavailableView("无法加载票据图片", systemImage: "photo.badge.exclamationmark")
                }
            }
            .navigationTitle("票据预览")
            .saifuInlineNavigationTitle()
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") { dismiss() }
                }
            }
        }
        .saifuMacSheetFrame(width: 560, height: 560)
    }
}
