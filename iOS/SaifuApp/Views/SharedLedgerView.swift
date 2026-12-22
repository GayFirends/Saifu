import SwiftUI
import SaifuCore

struct SharedLedgerView: View {
    @Environment(SaifuAppState.self) private var appState

    let ledgerId: Int64

    @State private var isSharedDraft: Bool = false
    @State private var roomCodeDraft: String = ""
    @State private var showingAddMember = false
    @State private var editingMember: LedgerMember?
    @State private var isSyncingRoom = false
    @State private var statusMessage: String?
    @State private var statusIsError: Bool = false

    private var ledger: Ledger? {
        appState.ledger(byId: ledgerId)
    }

    private var activeMembers: [LedgerMember] {
        appState.activeMembers(forLedgerId: ledgerId)
    }

    private var archivedMembers: [LedgerMember] {
        appState.allMembers(forLedgerId: ledgerId).filter(\.isArchived)
    }

    private var balances: [MemberBalance] {
        appState.memberBalances(forLedgerId: ledgerId)
    }

    private var settlements: [SettlementTransfer] {
        appState.settlementTransfers(forLedgerId: ledgerId)
    }

    private var expenseStats: (count: Int, totalBaseCents: Int64) {
        appState.sharedExpenseStats(forLedgerId: ledgerId)
    }

    private var currencyCode: String {
        ledger?.baseCurrencyCode ?? appState.baseCurrencyCode
    }

    var body: some View {
        List {
            if let ledger {
                // Shared Room & WebDAV Sync Section
                Section {
                    Toggle("开启家庭 / 伴侣共享模式", isOn: $isSharedDraft)

                    if isSharedDraft {
                        HStack {
                            Text("共享房间码")
                                .foregroundStyle(.secondary)
                            TextField("例如 family-2026", text: $roomCodeDraft)
                                .multilineTextAlignment(.trailing)
                                .autocorrectionDisabled()
                                #if os(iOS)
                                .textInputAutocapitalization(.never)
                                #endif
                        }
                    }

                    Button {
                        do {
                            try appState.updateSharedLedgerSettings(
                                ledgerId: ledgerId,
                                isShared: isSharedDraft,
                                roomCode: roomCodeDraft
                            )
                            if let updated = appState.ledger(byId: ledgerId) {
                                roomCodeDraft = updated.sharedRoomCode ?? ""
                            }
                            statusMessage = isSharedDraft ? "已保存共享配置（房间码：\(roomCodeDraft)）" : "已关闭共享模式"
                            statusIsError = false
                        } catch {
                            statusMessage = error.localizedDescription
                            statusIsError = true
                        }
                    } label: {
                        Label("保存共享设置", systemImage: "checkmark.circle")
                    }

                    if ledger.isShared {
                        if appState.webDavConfig.isConfigured {
                            Button {
                                syncRoom()
                            } label: {
                                HStack {
                                    Label(appState.strings.syncRoomNow, systemImage: "arrow.triangle.2.circlepath.icloud")
                                        .fontWeight(.semibold)
                                    Spacer()
                                    if appState.webDavConfig.isE2eeReady {
                                        Label("E2EE", systemImage: "lock.fill")
                                            .font(.caption2.weight(.semibold))
                                            .foregroundStyle(SaifuTheme.incomeColor)
                                    }
                                    if isSyncingRoom {
                                        ProgressView().controlSize(.small)
                                    }
                                }
                            }
                            .disabled(isSyncingRoom || (ledger.sharedRoomCode ?? "").isEmpty)
                        } else {
                            NavigationLink {
                                WebDavSyncView()
                            } label: {
                                Label("前往配置 WebDAV 以启用房间同步", systemImage: "icloud.slash")
                                    .foregroundStyle(SaifuTheme.warningColor)
                            }
                        }
                    }
                } header: {
                    Text("共享房间与 WebDAV 隔离同步")
                } footer: {
                    Text("共享账本会同步至 WebDAV 的 shared/<房间码>/saifu-shared-v5.json，与私人账本完全隔离；若开启 E2EE，双方填写相同房间码与加密口令即可安全互通。")
                }

                if let msg = statusMessage {
                    Section {
                        HStack(alignment: .top, spacing: 8) {
                            Image(systemName: statusIsError ? "exclamationmark.triangle.fill" : "checkmark.circle.fill")
                                .foregroundStyle(statusIsError ? SaifuTheme.expenseColor : SaifuTheme.incomeColor)
                            Text(msg)
                                .font(.subheadline)
                                .foregroundStyle(statusIsError ? SaifuTheme.expenseColor : .primary)
                        }
                    }
                }

                // Shared Expense Overview
                Section("AA 分摊概览") {
                    LabeledContent("已分摊支出笔数", value: "\(expenseStats.count) 笔")
                    LabeledContent("累计共享支出") {
                        Text(appState.formatCents(expenseStats.totalBaseCents, currencyCode: currencyCode))
                            .font(.body.weight(.semibold).monospacedDigit())
                            .foregroundStyle(.primary)
                    }
                }

                // Minimal Settlement Plan
                Section("极简结算方案") {
                    if activeMembers.count < 2 {
                        Text("至少添加 2 位成员并在记账时指定付款人与分摊方式后，自动计算最少笔数结算方案。")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    } else if settlements.isEmpty {
                        HStack(spacing: 10) {
                            Image(systemName: "checkmark.seal.fill")
                                .foregroundStyle(SaifuTheme.incomeColor)
                            Text("所有成员账目已结清，无需转账")
                                .font(.subheadline.weight(.medium))
                        }
                    } else {
                        ForEach(settlements) { transfer in
                            HStack(spacing: 10) {
                                VStack(alignment: .leading, spacing: 3) {
                                    HStack(spacing: 6) {
                                        Text(transfer.fromMember.name)
                                            .fontWeight(.semibold)
                                        Image(systemName: "arrow.right")
                                            .font(.caption)
                                            .foregroundStyle(.secondary)
                                        Text(transfer.toMember.name)
                                            .fontWeight(.semibold)
                                    }
                                    .font(.subheadline)

                                    Text("需支付 \(appState.formatCents(transfer.amountCents, currencyCode: transfer.currencyCode))")
                                        .font(.caption.monospacedDigit())
                                        .foregroundStyle(SaifuTheme.expenseColor)
                                }

                                Spacer()

                                Button(appState.strings.settleNow) {
                                    do {
                                        try appState.recordSettlementTransfer(ledgerId: ledgerId, transfer: transfer)
                                        statusMessage = "已记录结算：\(transfer.fromMember.name) → \(transfer.toMember.name) \(appState.formatCents(transfer.amountCents, currencyCode: transfer.currencyCode))"
                                        statusIsError = false
                                    } catch {
                                        statusMessage = error.localizedDescription
                                        statusIsError = true
                                    }
                                }
                                .buttonStyle(.borderedProminent)
                                .controlSize(.small)
                            }
                            .padding(.vertical, 2)
                        }
                    }
                }

                // Member Balances
                if !balances.isEmpty {
                    Section("成员垫付与净额") {
                        ForEach(balances) { item in
                            HStack(spacing: 12) {
                                memberAvatar(item.member)

                                VStack(alignment: .leading, spacing: 3) {
                                    HStack(spacing: 6) {
                                        Text(item.member.name)
                                            .font(.body.weight(.medium))
                                        if item.member.isOwner {
                                            Text("创建者")
                                                .font(.caption2.weight(.semibold))
                                                .padding(.horizontal, 6)
                                                .padding(.vertical, 1.5)
                                                .background(SaifuTheme.brandPrimary.opacity(0.14), in: Capsule())
                                                .foregroundStyle(SaifuTheme.brandPrimary)
                                        }
                                    }
                                    Text("垫付 \(appState.formatCents(item.totalPaidCents, currencyCode: currencyCode)) · 应付 \(appState.formatCents(item.totalOwedCents, currencyCode: currencyCode))")
                                        .font(.caption.monospacedDigit())
                                        .foregroundStyle(.secondary)
                                }

                                Spacer()

                                VStack(alignment: .trailing, spacing: 2) {
                                    Text(appState.formatCents(item.netBalanceCents, currencyCode: currencyCode, showPlus: true))
                                        .font(.subheadline.weight(.bold).monospacedDigit())
                                        .foregroundStyle(
                                            item.netBalanceCents > 0
                                                ? SaifuTheme.incomeColor
                                                : (item.netBalanceCents < 0 ? SaifuTheme.expenseColor : .secondary)
                                        )
                                    Text(item.netBalanceCents > 0 ? "应收" : (item.netBalanceCents < 0 ? "应付" : "已平"))
                                        .font(.caption2)
                                        .foregroundStyle(.secondary)
                                }
                            }
                            .padding(.vertical, 2)
                        }
                    }
                }

                // Members Management
                Section("活跃成员（\(activeMembers.count)）") {
                    if activeMembers.isEmpty {
                        Text("点击右上角「+」添加参与分摊的家庭成员或伴侣。")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    } else {
                        ForEach(activeMembers) { member in
                            Button {
                                editingMember = member
                            } label: {
                                HStack(spacing: 12) {
                                    memberAvatar(member)
                                    Text(member.name)
                                        .foregroundStyle(.primary)
                                    if member.isOwner {
                                        Text("创建者")
                                            .font(.caption2.weight(.semibold))
                                            .padding(.horizontal, 6)
                                            .padding(.vertical, 1.5)
                                            .background(SaifuTheme.brandPrimary.opacity(0.14), in: Capsule())
                                            .foregroundStyle(SaifuTheme.brandPrimary)
                                    }
                                    Spacer()
                                    Image(systemName: "chevron.right")
                                        .font(.caption.weight(.semibold))
                                        .foregroundStyle(.tertiary)
                                }
                            }
                            .buttonStyle(.plain)
                            .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                                Button(role: .destructive) {
                                    appState.deleteLedgerMember(id: member.id)
                                } label: {
                                    Label("删除", systemImage: "trash")
                                }
                                Button {
                                    appState.archiveLedgerMember(id: member.id, archived: true)
                                } label: {
                                    Label("归档", systemImage: "archivebox")
                                }
                                .tint(.orange)
                            }
                        }
                    }
                }

                if !archivedMembers.isEmpty {
                    Section("已归档成员") {
                        ForEach(archivedMembers) { member in
                            HStack(spacing: 12) {
                                memberAvatar(member)
                                    .opacity(0.55)
                                Text(member.name)
                                    .foregroundStyle(.secondary)
                                Spacer()
                                Button("恢复") {
                                    appState.archiveLedgerMember(id: member.id, archived: false)
                                }
                                .buttonStyle(.bordered)
                                .controlSize(.small)
                            }
                        }
                    }
                }
            } else {
                ContentUnavailableView("未找到账本", systemImage: "book.closed")
            }
        }
        .saifuGroupedListStyle()
        .navigationTitle(ledger.map { "\($0.name) · 共享与分摊" } ?? appState.strings.sharedLedgerTitle)
        .saifuInlineNavigationTitle()
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                Button {
                    showingAddMember = true
                } label: {
                    Label("添加成员", systemImage: "person.badge.plus")
                }
            }
        }
        .onAppear {
            if let l = ledger {
                isSharedDraft = l.isShared
                roomCodeDraft = l.sharedRoomCode ?? ""
            }
        }
        .sheet(isPresented: $showingAddMember) {
            LedgerMemberEditorSheet(ledgerId: ledgerId, existing: nil)
                .environment(appState)
        }
        .sheet(item: $editingMember) { member in
            LedgerMemberEditorSheet(ledgerId: ledgerId, existing: member)
                .environment(appState)
        }
    }

    private func memberAvatar(_ member: LedgerMember) -> some View {
        let color = Color(hex: member.avatarColorHex)
        let initial = String(member.name.trimmingCharacters(in: .whitespacesAndNewlines).prefix(1))
        return ZStack {
            Circle()
                .fill(color.opacity(0.18))
                .frame(width: 34, height: 34)
            Text(initial.isEmpty ? "?" : initial)
                .font(.subheadline.weight(.bold))
                .foregroundStyle(color)
        }
    }

    private func syncRoom() {
        isSyncingRoom = true
        statusMessage = nil
        statusIsError = false
        Task {
            do {
                let msg = try await appState.syncSharedLedgerRoom(ledgerId: ledgerId)
                await MainActor.run {
                    statusMessage = msg
                    statusIsError = false
                    isSyncingRoom = false
                }
            } catch {
                await MainActor.run {
                    statusMessage = error.localizedDescription
                    statusIsError = true
                    isSyncingRoom = false
                }
            }
        }
    }
}

// MARK: - Member Editor Sheet

private struct LedgerMemberEditorSheet: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    let ledgerId: Int64
    let existing: LedgerMember?

    @State private var name: String = ""
    @State private var avatarColorHex: String = "#0F766E"
    @State private var isOwner: Bool = false
    @State private var errorMessage: String?

    private let colorOptions: [String] = [
        "#0F766E", "#2563EB", "#7C3AED", "#DB2777",
        "#EA580C", "#D97706", "#16A34A", "#475569"
    ]

    var body: some View {
        NavigationStack {
            Form {
                Section("成员信息") {
                    TextField("成员昵称（如：我、伴侣、室友 A）", text: $name)
                    Toggle("设为账本创建者", isOn: $isOwner)
                }

                Section("头像颜色") {
                    HStack(spacing: 12) {
                        ForEach(colorOptions, id: \.self) { hex in
                            let selected = avatarColorHex.uppercased() == hex.uppercased()
                            Button {
                                avatarColorHex = hex
                            } label: {
                                Circle()
                                    .fill(Color(hex: hex))
                                    .frame(width: 28, height: 28)
                                    .overlay {
                                        if selected {
                                            Image(systemName: "checkmark")
                                                .font(.caption.bold())
                                                .foregroundStyle(.white)
                                        }
                                    }
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.vertical, 4)
                }

                if let err = errorMessage {
                    Section {
                        Text(err)
                            .font(.footnote)
                            .foregroundStyle(SaifuTheme.expenseColor)
                    }
                }
            }
            .formStyle(.grouped)
            .navigationTitle(existing == nil ? "添加成员" : "编辑成员")
            .saifuInlineNavigationTitle()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(appState.strings.cancel) { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(appState.strings.save) { save() }
                }
            }
            .onAppear {
                if let e = existing {
                    name = e.name
                    avatarColorHex = e.avatarColorHex
                    isOwner = e.isOwner
                } else {
                    isOwner = appState.activeMembers(forLedgerId: ledgerId).isEmpty
                }
            }
        }
        .saifuMacSheetFrame(width: 400, height: 340)
    }

    private func save() {
        let member = LedgerMember(
            id: existing?.id ?? 0,
            ledgerId: ledgerId,
            name: name,
            avatarColorHex: avatarColorHex,
            isOwner: isOwner,
            isArchived: existing?.isArchived ?? false,
            createdAtEpochMs: existing?.createdAtEpochMs ?? 0
        )
        do {
            _ = try appState.saveLedgerMember(member)
            dismiss()
        } catch {
            errorMessage = error.localizedDescription
        }
    }
}
