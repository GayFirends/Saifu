import SwiftUI
import SaifuCore

struct LedgerManagementView: View {
    @Environment(SaifuAppState.self) private var appState

    @State private var editingLedger: Ledger?
    @State private var showingNewSheet = false
    @State private var errorMessage: String?

    private var activeLedgers: [Ledger] {
        appState.allLedgers.filter { !$0.isArchived }
    }

    private var archivedLedgers: [Ledger] {
        appState.allLedgers.filter { $0.isArchived }
    }

    var body: some View {
        List {
            Section {
                ForEach(activeLedgers) { ledger in
                    ledgerRow(ledger)
                }
            } header: {
                Text("启用中的账本（\(activeLedgers.count)）")
            } footer: {
                Text("点击任意账本即可立即切换。不同账本之间的明细、预算、周期规则与分期计划完全隔离；账户余额全局共享并按当前账本基准币种折算。")
            }

            if !archivedLedgers.isEmpty {
                Section("已归档账本") {
                    ForEach(archivedLedgers) { ledger in
                        HStack(spacing: 12) {
                            ledgerIcon(ledger)
                                .opacity(0.6)
                            VStack(alignment: .leading, spacing: 3) {
                                Text(ledger.name)
                                    .font(.body)
                                    .foregroundStyle(.secondary)
                                Text("\(ledger.baseCurrencyCode) · \(appState.transactionCount(forLedgerId: ledger.id)) 笔账单")
                                    .font(.caption)
                                    .foregroundStyle(.tertiary)
                            }
                            Spacer()
                            Button("恢复") {
                                appState.unarchiveLedger(id: ledger.id)
                            }
                            .buttonStyle(.bordered)
                            .controlSize(.small)
                        }
                        .padding(.vertical, 2)
                    }
                }
            }
        }
        .saifuGroupedListStyle()
        .navigationTitle("多账本管理")
        .saifuInlineNavigationTitle()
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                Button {
                    showingNewSheet = true
                } label: {
                    Label("新建账本", systemImage: "plus")
                }
            }
        }
        .sheet(isPresented: $showingNewSheet) {
            LedgerEditorSheet(existing: nil)
                .environment(appState)
        }
        .sheet(item: $editingLedger) { ledger in
            LedgerEditorSheet(existing: ledger)
                .environment(appState)
        }
        .alert("操作提示", isPresented: Binding(
            get: { errorMessage != nil },
            set: { if !$0 { errorMessage = nil } }
        )) {
            Button("确定", role: .cancel) {}
        } message: {
            Text(errorMessage ?? "")
        }
    }

    @ViewBuilder
    private func ledgerRow(_ ledger: Ledger) -> some View {
        let isActive = ledger.id == appState.activeLedger.id
        let txCount = appState.transactionCount(forLedgerId: ledger.id)
        let sym = CurrencyConverter.symbol(for: ledger.baseCurrencyCode, rates: appState.currencyRateMap)

        Button {
            appState.switchLedger(id: ledger.id)
        } label: {
            HStack(spacing: 12) {
                ledgerIcon(ledger)

                VStack(alignment: .leading, spacing: 3) {
                    HStack(spacing: 6) {
                        Text(ledger.name)
                            .font(.body.weight(.medium))
                            .foregroundStyle(.primary)
                        if ledger.isDefault {
                            Text("默认")
                                .font(.caption2.weight(.semibold))
                                .padding(.horizontal, 6)
                                .padding(.vertical, 2)
                                .background(SaifuTheme.brandPrimary.opacity(0.14), in: Capsule())
                                .foregroundStyle(SaifuTheme.brandPrimary)
                        }
                    }
                    Text("基准币种：\(ledger.baseCurrencyCode) (\(sym.trimmingCharacters(in: .whitespaces))) · \(txCount) 笔账单")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }

                Spacer()

                if isActive {
                    Label("当前", systemImage: "checkmark.circle.fill")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(SaifuTheme.brandPrimary)
                }
            }
            .padding(.vertical, 2)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
            if activeLedgers.count > 1 {
                Button(role: .destructive) {
                    do {
                        try appState.archiveLedger(id: ledger.id)
                    } catch {
                        errorMessage = error.localizedDescription
                    }
                } label: {
                    Label("归档", systemImage: "archivebox")
                }
            }
            Button {
                editingLedger = ledger
            } label: {
                Label("编辑", systemImage: "pencil")
            }
            .tint(.blue)
        }
        .contextMenu {
            Button {
                appState.switchLedger(id: ledger.id)
            } label: {
                Label("切换至此账本", systemImage: "checkmark.circle")
            }
            Button {
                editingLedger = ledger
            } label: {
                Label("编辑账本", systemImage: "pencil")
            }
            if !ledger.isDefault {
                Button {
                    appState.setDefaultLedger(id: ledger.id)
                } label: {
                    Label("设为默认账本", systemImage: "star")
                }
            }
            if activeLedgers.count > 1 {
                Divider()
                Button(role: .destructive) {
                    do {
                        try appState.archiveLedger(id: ledger.id)
                    } catch {
                        errorMessage = error.localizedDescription
                    }
                } label: {
                    Label("归档账本", systemImage: "archivebox")
                }
            }
        }
    }

    private func ledgerIcon(_ ledger: Ledger) -> some View {
        let accent = Color(hex: ledger.colorHex)
        return ZStack {
            RoundedRectangle(cornerRadius: 10, style: .continuous)
                .fill(accent.opacity(0.16))
                .frame(width: 38, height: 38)
            Image(systemName: SaifuTheme.sfSymbol(for: ledger.iconKey))
                .font(.system(size: 16, weight: .semibold))
                .foregroundStyle(accent)
        }
    }
}

private struct LedgerEditorSheet: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    let existing: Ledger?

    @State private var name: String = ""
    @State private var iconKey: String = "book"
    @State private var colorHex: String = "#0F766E"
    @State private var baseCurrencyCode: String = CurrencyConverter.defaultCurrency
    @State private var isDefault: Bool = false
    @State private var errorMessage: String?

    private let iconOptions: [(String, String)] = [
        ("book", "账本"),
        ("housing", "家庭"),
        ("travel", "旅行"),
        ("business", "副业"),
        ("heart", "恋爱"),
        ("car", "爱车"),
        ("pet", "宠物"),
        ("shopping", "消费"),
        ("star", "专项")
    ]

    private let colorOptions: [String] = [
        "#0F766E", "#2563EB", "#7C3AED", "#DB2777",
        "#EA580C", "#D97706", "#16A34A", "#475569"
    ]

    var body: some View {
        NavigationStack {
            Form {
                Section("基本信息") {
                    TextField("账本名称（如：家庭账本、日本旅行）", text: $name)
                    Picker("基准币种", selection: $baseCurrencyCode) {
                        ForEach(appState.currencyRates) { rate in
                            Text("\(rate.currencyCode) · \(rate.displayName) (\(rate.symbol))")
                                .tag(rate.currencyCode)
                        }
                    }
                    Toggle("设为默认账本", isOn: $isDefault)
                }

                Section("图标") {
                    LazyVGrid(columns: Array(repeating: GridItem(.flexible()), count: 5), spacing: 12) {
                        ForEach(iconOptions, id: \.0) { key, label in
                            let selected = iconKey == key
                            Button {
                                iconKey = key
                            } label: {
                                VStack(spacing: 4) {
                                    ZStack {
                                        RoundedRectangle(cornerRadius: 10, style: .continuous)
                                            .fill(selected ? Color(hex: colorHex).opacity(0.2) : SaifuTheme.subtleFill)
                                            .frame(width: 42, height: 42)
                                        Image(systemName: SaifuTheme.sfSymbol(for: key))
                                            .font(.system(size: 16, weight: .semibold))
                                            .foregroundStyle(selected ? Color(hex: colorHex) : .secondary)
                                    }
                                    .overlay(
                                        RoundedRectangle(cornerRadius: 10, style: .continuous)
                                            .strokeBorder(selected ? Color(hex: colorHex) : .clear, lineWidth: 1.5)
                                    )
                                    Text(label)
                                        .font(.caption2)
                                        .foregroundStyle(selected ? .primary : .secondary)
                                }
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.vertical, 4)
                }

                Section("主题色") {
                    HStack(spacing: 12) {
                        ForEach(colorOptions, id: \.self) { hex in
                            let selected = colorHex.uppercased() == hex.uppercased()
                            Button {
                                colorHex = hex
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
            .navigationTitle(existing == nil ? "新建账本" : "编辑账本")
            .saifuInlineNavigationTitle()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") { save() }
                        .disabled(name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            }
            .onAppear {
                if let e = existing {
                    name = e.name
                    iconKey = e.iconKey
                    colorHex = e.colorHex
                    baseCurrencyCode = e.baseCurrencyCode
                    isDefault = e.isDefault
                }
            }
        }
        .saifuMacSheetFrame(width: 440, height: 560)
    }

    private func save() {
        let ledger = Ledger(
            id: existing?.id ?? 0,
            name: name,
            iconKey: iconKey,
            colorHex: colorHex,
            baseCurrencyCode: baseCurrencyCode,
            isDefault: isDefault,
            isArchived: existing?.isArchived ?? false,
            sortOrder: existing?.sortOrder ?? 0,
            createdAtEpochMs: existing?.createdAtEpochMs ?? 0
        )
        do {
            let saved = try appState.saveLedger(ledger)
            if existing == nil {
                appState.switchLedger(id: saved.id)
            }
            dismiss()
        } catch {
            errorMessage = error.localizedDescription
        }
    }
}
