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
    // Phase 5: Shared Ledger AA Split state
    @State private var paidByMemberId: Int64? = nil
    @State private var splitMethod: SplitMethod = .equal
    @State private var splitParticipantIds: Set<Int64> = []
    @State private var splitPercentageInputs: [Int64: String] = [:]
    @State private var splitExactInputs: [Int64: String] = [:]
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

    private var preservedCategoryIds: Set<Int64> {
        guard let catId = editingTransaction?.categoryId else { return [] }
        var ids: Set<Int64> = [catId]
        if let cat = appState.allCategoriesIncludingArchived.first(where: { $0.id == catId }),
           let parentId = cat.parentId {
            ids.insert(parentId)
        }
        return ids
    }

    private var preservedAccountIds: Set<Int64> {
        guard let tx = editingTransaction else { return [] }
        var ids: Set<Int64> = [tx.accountId]
        if let toId = tx.toAccountId { ids.insert(toId) }
        return ids
    }

    private var selectableAccounts: [Account] {
        let preserved = preservedAccountIds
        return appState.allAccountsIncludingArchived.filter { !$0.isArchived || preserved.contains($0.id) }
    }

    private var selectableTags: [Tag] {
        let preserved = Set(editingTransaction?.tagIds ?? [])
        return appState.allTagsIncludingArchived.filter { !$0.isArchived || preserved.contains($0.id) }
    }

    private var filteredParentCategories: [SaifuCore.Category] {
        let target: CategoryType = txType == .income ? .income : .expense
        let preserved = preservedCategoryIds
        return appState.allCategoriesIncludingArchived.filter {
            $0.parentId == nil && $0.type == target && (!$0.isArchived || preserved.contains($0.id))
        }
    }

    private var activeSubCategories: [SaifuCore.Category] {
        guard let parentId = selectedParentCategoryId else { return [] }
        let preserved = preservedCategoryIds
        return appState.allCategoriesIncludingArchived.filter {
            $0.parentId == parentId && (!$0.isArchived || preserved.contains($0.id))
        }
    }

    private var editingDetail: TransactionDetail? {
        guard let tx = editingTransaction else { return nil }
        return appState.allDetails().first(where: { $0.id == tx.id })
    }

    private var targetLedgerId: Int64 {
        editingTransaction?.ledgerId ?? appState.activeLedger.id
    }

    private var targetLedger: Ledger? {
        appState.ledger(byId: targetLedgerId)
    }

    private var ledgerActiveMembers: [LedgerMember] {
        appState.activeMembers(forLedgerId: targetLedgerId)
    }

    private var currentAmountCents: Int64 {
        ExpressionEvaluator.evaluateToCents(expression) ?? 0
    }

    private var shouldShowSplitSection: Bool {
        guard txType == .expense else { return false }
        return targetLedger?.isShared == true || ledgerActiveMembers.count >= 2 || paidByMemberId != nil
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
        let s = appState.strings
        NavigationStack {
            VStack(spacing: 0) {
                if editingTransaction?.type == .refund {
                    HStack(spacing: 6) {
                        Image(systemName: "arrow.uturn.backward.circle.fill")
                        Text(editingTransaction?.isReimbursementInflow == true ? s.reimbursementsTitle : s.refund)
                            .font(.subheadline.weight(.medium))
                    }
                    .foregroundStyle(SaifuTheme.incomeColor)
                    .padding(.top, 10)
                } else {
                    Picker("Type", selection: $txType) {
                        Text(s.expense).tag(TransactionType.expense)
                        Text(s.income).tag(TransactionType.income)
                        Text(s.transfer).tag(TransactionType.transfer)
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
                            paidByMemberId = nil
                            splitExactInputs = [:]
                            splitPercentageInputs = [:]
                        }
                    }

                    if editingTransaction == nil {
                        HStack(spacing: 8) {
                            Button {
                                showingVoiceSheet = true
                            } label: {
                                Label(s.voiceQuickAdd, systemImage: "mic.fill")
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
                                Label(s.ocrQuickAdd, systemImage: "doc.viewfinder")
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

                                if selectableTags.isEmpty {
                                    Text("暂无标签，可点击右上角快速新建")
                                        .font(.caption2)
                                        .foregroundStyle(.tertiary)
                                } else {
                                    ScrollView(.horizontal, showsIndicators: false) {
                                        HStack(spacing: 8) {
                                            ForEach(selectableTags) { tag in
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

                            // Phase 5: Shared Ledger AA Split Card (Expenses only)
                            if shouldShowSplitSection {
                                sharedSplitCard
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
                                        Text("可退 \(appState.formatCents(detail.netExpenseCents, currencyCode: detail.transaction.currencyCode))")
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

    private var sharedSplitCard: some View {
        let members = ledgerActiveMembers
        let purple = Color(hex: "#7C3AED")

        return VStack(alignment: .leading, spacing: 10) {
            if members.isEmpty {
                HStack(spacing: 8) {
                    Image(systemName: "person.2")
                        .foregroundStyle(purple)
                    Text("当前共享账本暂无成员，请先在「设置 → 共享账本」添加成员即可启用 AA 分摊。")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            } else {
                HStack {
                    Label("垫付人与 AA 分摊", systemImage: "person.2")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(purple)
                    Spacer()
                    Picker("垫付人", selection: $paidByMemberId) {
                        Text("不分摊").tag(Optional<Int64>.none)
                        ForEach(members) { member in
                            Text("\(member.name) 垫付").tag(Optional<Int64>.some(member.id))
                        }
                    }
                    .labelsHidden()
                    .pickerStyle(.menu)
                }

                if paidByMemberId != nil {
                    Picker("分摊方式", selection: $splitMethod) {
                        Text("均摊").tag(SplitMethod.equal)
                        Text("按比例").tag(SplitMethod.percentage)
                        Text("自定义金额").tag(SplitMethod.exact)
                    }
                    .pickerStyle(.segmented)
                    .onChange(of: splitMethod) { _, newMethod in
                        seedSplitInputsIfNeeded(for: newMethod, members: members)
                    }

                    switch splitMethod {
                    case .equal:
                        equalSplitEditor(members: members, accent: purple)
                    case .percentage:
                        percentageSplitEditor(members: members, accent: purple)
                    case .exact:
                        exactSplitEditor(members: members, accent: purple)
                    }
                }
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .background(SaifuTheme.cardSurface)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    private func equalSplitEditor(members: [LedgerMember], accent: Color) -> some View {
        let selectedIds = splitParticipantIds.isEmpty ? Set(members.map(\.id)) : splitParticipantIds
        let previewSplits = currentAmountCents > 0
            ? SharedLedgerCalculator.buildEqualSplits(totalCents: currentAmountCents, memberIds: Array(selectedIds))
            : []
        let previewByMember = Dictionary(uniqueKeysWithValues: previewSplits.map { ($0.memberId, $0.amountCents) })

        return VStack(alignment: .leading, spacing: 8) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(members) { member in
                        let isSelected = selectedIds.contains(member.id)
                        let memberColor = Color(hex: member.avatarColorHex)
                        Button {
                            var updated = selectedIds
                            if updated.contains(member.id) {
                                if updated.count > 1 {
                                    updated.remove(member.id)
                                }
                            } else {
                                updated.insert(member.id)
                            }
                            splitParticipantIds = updated
                        } label: {
                            HStack(spacing: 5) {
                                Circle()
                                    .fill(isSelected ? .white : memberColor)
                                    .frame(width: 7, height: 7)
                                Text(member.name)
                                    .font(.caption.weight(.medium))
                                if let share = previewByMember[member.id], share > 0 {
                                    Text(appState.formatCents(share, currencyCode: selectedCurrencyCode))
                                        .font(.caption2.monospacedDigit())
                                        .opacity(0.9)
                                }
                            }
                            .padding(.horizontal, 10)
                            .padding(.vertical, 6)
                            .background(isSelected ? accent : SaifuTheme.controlFill)
                            .foregroundStyle(isSelected ? .white : .primary)
                            .clipShape(Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                }
            }

            Text("已选 \(selectedIds.count) 位成员均摊（剩余尾差按 1 分精确分配）")
                .font(.caption2)
                .foregroundStyle(.secondary)
        }
    }

    private func percentageSplitEditor(members: [LedgerMember], accent: Color) -> some View {
        let ratios: [Int64: Double] = Dictionary(uniqueKeysWithValues: members.compactMap { member in
            let raw = (splitPercentageInputs[member.id] ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            guard let val = Double(raw), val > 0 else { return nil }
            return (member.id, val)
        })
        let previewSplits = currentAmountCents > 0
            ? SharedLedgerCalculator.buildPercentageSplits(totalCents: currentAmountCents, ratiosByMember: ratios)
            : []
        let previewByMember = Dictionary(uniqueKeysWithValues: previewSplits.map { ($0.memberId, $0.amountCents) })
        let totalPct = ratios.values.reduce(0, +)

        return VStack(alignment: .leading, spacing: 8) {
            ForEach(members) { member in
                HStack(spacing: 8) {
                    Circle()
                        .fill(Color(hex: member.avatarColorHex))
                        .frame(width: 8, height: 8)
                    Text(member.name)
                        .font(.caption.weight(.medium))
                    Spacer()
                    if let share = previewByMember[member.id], share > 0 {
                        Text(appState.formatCents(share, currencyCode: selectedCurrencyCode))
                            .font(.caption2.monospacedDigit())
                            .foregroundStyle(.secondary)
                    }
                    TextField("0", text: Binding(
                        get: { splitPercentageInputs[member.id] ?? "" },
                        set: { splitPercentageInputs[member.id] = $0 }
                    ))
                    .multilineTextAlignment(.trailing)
                    .font(.caption.weight(.semibold).monospacedDigit())
                    .saifuDecimalKeyboard()
                    .frame(width: 58)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 4)
                    .background(SaifuTheme.controlFill, in: RoundedRectangle(cornerRadius: 7, style: .continuous))
                    Text("%")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            }

            HStack {
                Text(String(format: "比例合计 %.1f%%（自动归一化）", totalPct))
                    .font(.caption2.monospacedDigit())
                    .foregroundStyle(totalPct > 0 ? .secondary : SaifuTheme.warningColor)
                Spacer()
                Button("均分比例") {
                    fillEqualPercentages(members: members)
                }
                .font(.caption2.weight(.semibold))
                .foregroundStyle(accent)
                .buttonStyle(.plain)
            }
        }
    }

    private func exactSplitEditor(members: [LedgerMember], accent: Color) -> some View {
        let enteredSum: Int64 = members.reduce(0) { acc, member in
            let raw = splitExactInputs[member.id] ?? ""
            return acc + max(MoneyFormatter.parseYuanToCents(raw) ?? 0, 0)
        }
        let diff = currentAmountCents - enteredSum

        return VStack(alignment: .leading, spacing: 8) {
            ForEach(members) { member in
                HStack(spacing: 8) {
                    Circle()
                        .fill(Color(hex: member.avatarColorHex))
                        .frame(width: 8, height: 8)
                    Text(member.name)
                        .font(.caption.weight(.medium))
                    Spacer()
                    Text(CurrencyConverter.symbol(for: selectedCurrencyCode, rates: appState.currencyRateMap))
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    TextField("0.00", text: Binding(
                        get: { splitExactInputs[member.id] ?? "" },
                        set: { splitExactInputs[member.id] = $0 }
                    ))
                    .multilineTextAlignment(.trailing)
                    .font(.caption.weight(.semibold).monospacedDigit())
                    .saifuDecimalKeyboard()
                    .frame(width: 84)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 4)
                    .background(SaifuTheme.controlFill, in: RoundedRectangle(cornerRadius: 7, style: .continuous))
                }
            }

            HStack {
                if currentAmountCents <= 0 {
                    Text("请先输入账单总金额")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                } else if diff == 0 {
                    Label("分摊合计已与总金额一致", systemImage: "checkmark.circle.fill")
                        .font(.caption2)
                        .foregroundStyle(SaifuTheme.incomeColor)
                } else {
                    Text(diff > 0
                         ? "还差 \(appState.formatCents(diff, currencyCode: selectedCurrencyCode))"
                         : "超出 \(appState.formatCents(-diff, currencyCode: selectedCurrencyCode))")
                        .font(.caption2.monospacedDigit())
                        .foregroundStyle(SaifuTheme.warningColor)
                }
                Spacer()
                if currentAmountCents > 0 {
                    Button("一键均填") {
                        fillEqualExactAmounts(totalCents: currentAmountCents, members: members)
                    }
                    .font(.caption2.weight(.semibold))
                    .foregroundStyle(accent)
                    .buttonStyle(.plain)
                }
            }
        }
    }

    private func seedSplitInputsIfNeeded(for method: SplitMethod, members: [LedgerMember]) {
        guard !members.isEmpty else { return }
        switch method {
        case .equal:
            if splitParticipantIds.isEmpty {
                splitParticipantIds = Set(members.map(\.id))
            }
        case .percentage:
            let hasAny = members.contains { !(splitPercentageInputs[$0.id] ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
            if !hasAny {
                fillEqualPercentages(members: members)
            }
        case .exact:
            let hasAny = members.contains { !(splitExactInputs[$0.id] ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
            if !hasAny && currentAmountCents > 0 {
                fillEqualExactAmounts(totalCents: currentAmountCents, members: members)
            }
        }
    }

    private func fillEqualPercentages(members: [LedgerMember]) {
        guard !members.isEmpty else { return }
        let share = 100.0 / Double(members.count)
        let formatted = share.truncatingRemainder(dividingBy: 1) == 0
            ? String(format: "%.0f", share)
            : String(format: "%.1f", share)
        var next: [Int64: String] = [:]
        for m in members {
            next[m.id] = formatted
        }
        splitPercentageInputs = next
    }

    private func fillEqualExactAmounts(totalCents: Int64, members: [LedgerMember]) {
        let splits = SharedLedgerCalculator.buildEqualSplits(totalCents: totalCents, memberIds: members.map(\.id))
        var next: [Int64: String] = [:]
        for s in splits {
            next[s.memberId] = MoneyFormatter.formatEditableYuan(s.amountCents)
        }
        splitExactInputs = next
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
                ForEach(selectableAccounts) { acc in
                    Text(acc.isArchived ? "\(acc.name)（已归档）" : acc.name).tag(acc.id)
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
               let cat = appState.allCategoriesIncludingArchived.first(where: { $0.id == catId }) {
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
            paidByMemberId = tx.paidByMemberId
            splitMethod = tx.splitMethod ?? .equal
            if !tx.splits.isEmpty {
                splitParticipantIds = Set(tx.splits.map(\.memberId))
                var pctMap: [Int64: String] = [:]
                var exactMap: [Int64: String] = [:]
                for s in tx.splits {
                    if let ratio = s.shareRatio, ratio > 0 {
                        let pct = ratio * 100.0
                        pctMap[s.memberId] = pct.truncatingRemainder(dividingBy: 1) == 0
                            ? String(format: "%.0f", pct)
                            : String(format: "%.1f", pct)
                    }
                    exactMap[s.memberId] = MoneyFormatter.formatEditableYuan(s.amountCents)
                }
                splitPercentageInputs = pctMap
                splitExactInputs = exactMap
            } else {
                splitParticipantIds = Set(ledgerActiveMembers.map(\.id))
            }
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
            let members = ledgerActiveMembers
            splitParticipantIds = Set(members.map(\.id))
            if targetLedger?.isShared == true, let defaultPayer = members.first?.id {
                paidByMemberId = defaultPayer
                splitMethod = .equal
            }
            if let initialPrefill {
                applySmartPrefill(initialPrefill)
            }
        }
    }

    private func applySmartPrefill(_ prefill: SmartCapturePrefill) {
        let parsed = prefill.parsed
        isApplyingPrefill = true

        // Standalone smart capture has no related original expense ID; record refunds as income
        let effectiveType: TransactionType = (parsed.type == .refund) ? .income : parsed.type
        txType = effectiveType
        if prefill.effectiveAmountCents > 0 {
            expression = MoneyFormatter.formatEditableYuan(prefill.effectiveAmountCents)
        }

        if let accId = parsed.suggestedAccountId,
           appState.accounts.contains(where: { $0.id == accId }) {
            selectedAccountId = accId
        } else if let firstAcc = appState.accounts.first {
            selectedAccountId = firstAcc.id
        }

        if effectiveType == .transfer {
            if let toId = parsed.suggestedToAccountId,
               toId != selectedAccountId,
               appState.accounts.contains(where: { $0.id == toId }) {
                selectedToAccountId = toId
            } else if let alt = appState.accounts.first(where: { $0.id != selectedAccountId }) {
                selectedToAccountId = alt.id
            }
        } else {
            let targetCatType: CategoryType = effectiveType == .income ? .income : .expense
            if let catId = parsed.suggestedCategoryId,
               let cat = appState.allCategories.first(where: { $0.id == catId && $0.type == targetCatType }) {
                selectedParentCategoryId = cat.parentId ?? cat.id
                selectedCategoryId = cat.id
            } else {
                let fallbackParent = appState.categories.first(where: { $0.type == targetCatType })?.id
                    ?? appState.allCategories.first(where: { $0.type == targetCatType })?.id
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

        // Phase 5: Resolve & validate AA split fields
        var resolvedPaidByMemberId: Int64? = nil
        var resolvedSplitMethod: SplitMethod? = nil
        var resolvedSplits: [TransactionSplit] = []

        if txType == .expense {
            if let payerId = paidByMemberId {
                let members = ledgerActiveMembers
                resolvedPaidByMemberId = payerId
                resolvedSplitMethod = splitMethod
                switch splitMethod {
                case .equal:
                    let participantIds = splitParticipantIds.isEmpty
                        ? members.map(\.id)
                        : Array(splitParticipantIds).sorted()
                    resolvedSplits = SharedLedgerCalculator.buildEqualSplits(
                        totalCents: cents,
                        memberIds: participantIds
                    )
                case .percentage:
                    var ratios: [Int64: Double] = [:]
                    for member in members {
                        let raw = (splitPercentageInputs[member.id] ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                        if let val = Double(raw), val > 0 {
                            ratios[member.id] = val
                        }
                    }
                    guard !ratios.isEmpty else {
                        errorMessage = "请至少为一位成员填写大于 0 的分摊比例"
                        return
                    }
                    resolvedSplits = SharedLedgerCalculator.buildPercentageSplits(
                        totalCents: cents,
                        ratiosByMember: ratios
                    )
                case .exact:
                    var items: [TransactionSplit] = []
                    for member in members {
                        let raw = (splitExactInputs[member.id] ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                        if raw.isEmpty { continue }
                        guard let memberCents = MoneyFormatter.parseYuanToCents(raw) else {
                            errorMessage = "成员「\(member.name)」的分摊金额格式无效"
                            return
                        }
                        items.append(TransactionSplit(memberId: member.id, amountCents: memberCents))
                    }
                    guard !items.isEmpty else {
                        errorMessage = "请填写各成员的分摊金额"
                        return
                    }
                    if let err = SharedLedgerCalculator.validateSplits(totalCents: cents, splits: items) {
                        errorMessage = err
                        return
                    }
                    resolvedSplits = items
                }
            }
        } else if let existing = editingTransaction, existing.type == txType {
            // Preserve existing settlement/refund member attribution when editing non-expense records
            resolvedPaidByMemberId = existing.paidByMemberId
            resolvedSplitMethod = existing.splitMethod
            resolvedSplits = existing.splits
        }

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
            externalId: editingTransaction?.externalId,
            paidByMemberId: resolvedPaidByMemberId,
            splitMethod: resolvedSplitMethod,
            splits: resolvedSplits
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
                splitExactInputs = [:]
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

    private var selectableReceiveAccounts: [Account] {
        let origId = detail.transaction.accountId
        return appState.allAccountsIncludingArchived.filter { !$0.isArchived || $0.id == origId }
    }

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
                    LabeledContent("原支出金额", value: appState.formatCents(detail.transaction.amountCents, currencyCode: detail.transaction.currencyCode))
                    if detail.refundedCents > 0 {
                        LabeledContent("累计已退", value: appState.formatCents(detail.refundedCents, currencyCode: detail.transaction.currencyCode))
                    }
                    LabeledContent("剩余可退上限") {
                        Text(appState.formatCents(detail.netExpenseCents, currencyCode: detail.transaction.currencyCode))
                            .font(.subheadline.weight(.semibold).monospacedDigit())
                            .foregroundStyle(SaifuTheme.brandPrimary)
                    }
                }

                Section("退款入账") {
                    TextField("退款金额（\(detail.transaction.currencyCode)）", text: $amountText)
                        .saifuDecimalKeyboard()

                    Picker("退回账户", selection: $receiveAccountId) {
                        ForEach(selectableReceiveAccounts) { acc in
                            Text(acc.isArchived ? "\(acc.name)（已归档）" : acc.name).tag(acc.id)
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
