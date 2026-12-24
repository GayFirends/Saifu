import SwiftUI
import UniformTypeIdentifiers
import SaifuCore

struct SettingsView: View {
    @Environment(SaifuAppState.self) private var appState

    @State private var exportDocument: SaifuTextDocument?
    @State private var exportContentType: UTType = .json
    @State private var exportFilename: String = "saifu-backup.json"
    @State private var showingExporter = false
    @State private var showingImporter = false
    @State private var showingEncryptedExportSheet = false
    @State private var pendingExportAfterSheetDismiss = false
    @State private var showingDemoDataConfirm = false
    @State private var pendingEncryptedImportRaw: String?
    @State private var alertMessage: String?

    private var reminderTimeBinding: Binding<Date> {
        Binding(
            get: {
                var comps = Calendar.current.dateComponents([.year, .month, .day], from: Date())
                comps.hour = appState.dailyReminderHour
                comps.minute = appState.dailyReminderMinute
                return Calendar.current.date(from: comps) ?? Date()
            },
            set: { newDate in
                let comps = Calendar.current.dateComponents([.hour, .minute], from: newDate)
                appState.dailyReminderHour = comps.hour ?? 21
                appState.dailyReminderMinute = comps.minute ?? 0
            }
        )
    }

    var body: some View {
        @Bindable var state = appState
        let s = appState.strings

        NavigationStack {
            Form {
                Section(s.sectionLedgersAndCurrencies) {
                    NavigationLink {
                        LedgerManagementView()
                    } label: {
                        LabeledContent {
                            Text(appState.activeLedger.name)
                                .font(.caption)
                                .foregroundStyle(SaifuTheme.brandPrimary)
                        } label: {
                            Label(s.ledgersManagementTitle, systemImage: "books.vertical")
                        }
                    }

                    NavigationLink {
                        SharedLedgerView(ledgerId: appState.activeLedger.id)
                    } label: {
                        LabeledContent {
                            let members = appState.activeMembers(forLedgerId: appState.activeLedger.id)
                            Text(appState.activeLedger.isShared ? "\(s.statusEnabled) · \(members.count)" : s.statusDisabled)
                                .font(.caption)
                                .foregroundStyle(appState.activeLedger.isShared ? Color(hex: "#7C3AED") : .secondary)
                        } label: {
                            Label(s.sharedLedgerTitle, systemImage: "person.2")
                        }
                    }

                    NavigationLink {
                        CurrencyManagementView()
                    } label: {
                        LabeledContent {
                            Text("\(appState.baseCurrencyCode) · \(appState.currencyRates.count)")
                                .font(.caption.monospacedDigit())
                                .foregroundStyle(.secondary)
                        } label: {
                            Label(s.currenciesTitle, systemImage: "coloncurrencysign.arrow.circlepath")
                        }
                    }
                }

                Section(s.sectionImportAndSync) {
                    NavigationLink {
                        BillImportView()
                    } label: {
                        Label(s.billImportTitle, systemImage: "doc.text.viewfinder")
                    }

                    NavigationLink {
                        WebDavSyncView()
                    } label: {
                        LabeledContent {
                            let labelText = appState.webDavConfig.isConfigured
                                ? (appState.webDavConfig.isE2eeReady ? "\(s.statusConfigured) · E2EE" : s.statusConfigured)
                                : s.statusNotConfigured
                            Text(labelText)
                                .font(.caption)
                                .foregroundStyle(appState.webDavConfig.isConfigured ? SaifuTheme.incomeColor : .secondary)
                        } label: {
                            Label(s.webDavTitle, systemImage: "icloud")
                        }
                    }

                    NavigationLink {
                        ShortcutsGuideView()
                    } label: {
                        Label(s.shortcutsTitle, systemImage: "bolt.horizontal.circle")
                    }
                }

                Section(s.sectionFinancialTools) {
                    #if !os(macOS)
                    NavigationLink {
                        BudgetView()
                    } label: {
                        Label(s.budgetTitle, systemImage: "chart.bar.doc.horizontal")
                    }
                    #endif

                    NavigationLink {
                        SavingsGoalsView()
                    } label: {
                        LabeledContent {
                            let activeGoals = appState.savingsGoalsSummary.activeGoalCount
                            if activeGoals > 0 {
                                Text("\(activeGoals)")
                                    .font(.caption.monospacedDigit())
                                    .foregroundStyle(SaifuTheme.incomeColor)
                            }
                        } label: {
                            Label(s.savingsGoalsTitle, systemImage: "target")
                        }
                    }

                    NavigationLink {
                        RecurringRulesView()
                    } label: {
                        LabeledContent {
                            Text("\(appState.recurringRules.filter(\.isEnabled).count)")
                                .font(.caption.monospacedDigit())
                                .foregroundStyle(.secondary)
                        } label: {
                            Label(s.recurringTitle, systemImage: "repeat")
                        }
                    }

                    NavigationLink {
                        CategoriesAndTagsView()
                    } label: {
                        Label(s.categoriesAndTagsTitle, systemImage: "folder.badge.gearshape")
                    }

                    NavigationLink {
                        ReimbursementsView()
                    } label: {
                        LabeledContent {
                            let pending = appState.reimbursementSummary.pendingCount
                            if pending > 0 {
                                Text("\(pending)")
                                    .font(.caption.monospacedDigit())
                                    .foregroundStyle(SaifuTheme.warningColor)
                            }
                        } label: {
                            Label(s.reimbursementsTitle, systemImage: "doc.text.magnifyingglass")
                        }
                    }

                    NavigationLink {
                        InstallmentsView()
                    } label: {
                        LabeledContent {
                            let active = appState.installmentSummary.activePlanCount
                            if active > 0 {
                                Text("\(active)")
                                    .font(.caption.monospacedDigit())
                                    .foregroundStyle(.secondary)
                            }
                        } label: {
                            Label(s.installmentsTitle, systemImage: "calendar.badge.clock")
                        }
                    }
                }

                Section(s.sectionSecurityAndReminders) {
                    Toggle(isOn: $state.dailyReminderEnabled) {
                        Label(s.dailyReminderTitle, systemImage: "bell.badge")
                    }

                    if appState.dailyReminderEnabled {
                        DatePicker(s.reminderTimeTitle, selection: reminderTimeBinding, displayedComponents: .hourAndMinute)
                    }

                    NavigationLink {
                        AppLockSettingsView()
                    } label: {
                        LabeledContent {
                            Text(appState.appLock.isLockEnabled ? s.statusEnabled : s.statusDisabled)
                                .font(.caption)
                                .foregroundStyle(appState.appLock.isLockEnabled ? SaifuTheme.incomeColor : .secondary)
                        } label: {
                            Label(s.appLockTitle, systemImage: "lock.shield")
                        }
                    }
                }

                Section(s.appearanceSection) {
                    Picker(s.themeModeTitle, selection: $state.themeMode) {
                        ForEach(ThemeMode.allCases, id: \.self) { mode in
                            Text(s.themeModeLabel(mode)).tag(mode)
                        }
                    }

                    Picker(s.languageTitle, selection: $state.appLanguage) {
                        Text(s.languageSystem).tag(AppLanguage.system)
                        Text(s.languageZhCn).tag(AppLanguage.zhCN)
                        Text(s.languageEn).tag(AppLanguage.en)
                        Text(s.languageJa).tag(AppLanguage.ja)
                    }
                }

                Section {
                    Button {
                        do {
                            let json = try appState.exportJsonBackup()
                            exportDocument = SaifuTextDocument(text: json)
                            exportContentType = .json
                            exportFilename = "saifu-backup-\(dateStamp()).json"
                            showingExporter = true
                        } catch {
                            alertMessage = error.localizedDescription
                        }
                    } label: {
                        Label(s.exportJsonTitle, systemImage: "square.and.arrow.up")
                    }

                    Button {
                        showingEncryptedExportSheet = true
                    } label: {
                        Label(s.exportEncryptedJsonTitle, systemImage: "lock.doc")
                    }

                    Button {
                        showingImporter = true
                    } label: {
                        Label(s.restoreJsonTitle, systemImage: "square.and.arrow.down")
                    }

                    Button {
                        exportDocument = SaifuTextDocument(text: appState.exportCsv())
                        exportContentType = .commaSeparatedText
                        exportFilename = "saifu-transactions-\(dateStamp()).csv"
                        showingExporter = true
                    } label: {
                        Label(s.exportCsvTitle, systemImage: "tablecells")
                    }
                } header: {
                    Text(s.sectionBackupAndExport)
                } footer: {
                    Text("JSON Schema v1–v\(BackupSnapshot.currentSchemaVersion) · SAIFU_E2EE_V1")
                }

                Section(s.sectionDemoAndReset) {
                    Button {
                        showingDemoDataConfirm = true
                    } label: {
                        Label(s.loadDemoDataTitle, systemImage: "sparkles")
                    }
                }

                Section(s.sectionAbout) {
                    LabeledContent(s.versionLabel, value: "5.0.0 (Phase 5)")
                    LabeledContent(s.schemaLabel, value: "Schema v\(BackupSnapshot.currentSchemaVersion)")
                }
            }
            .formStyle(.grouped)
            .navigationTitle(s.settingsTitle)
            .fileExporter(
                isPresented: $showingExporter,
                document: exportDocument ?? SaifuTextDocument(),
                contentType: exportContentType,
                defaultFilename: exportFilename
            ) { result in
                switch result {
                case .success:
                    alertMessage = "文件导出成功"
                case .failure(let error):
                    alertMessage = "导出失败：\(error.localizedDescription)"
                }
            }
            .fileImporter(
                isPresented: $showingImporter,
                allowedContentTypes: [.json]
            ) { result in
                switch result {
                case .success(let url):
                    let accessing = url.startAccessingSecurityScopedResource()
                    defer { if accessing { url.stopAccessingSecurityScopedResource() } }
                    do {
                        let raw = try String(contentsOf: url, encoding: .utf8)
                        if appState.isEncryptedBackupPayload(raw) {
                            pendingEncryptedImportRaw = raw
                        } else {
                            try appState.restoreJsonBackup(raw)
                            alertMessage = "备份恢复成功"
                        }
                    } catch {
                        alertMessage = "恢复失败：\(error.localizedDescription)"
                    }
                case .failure(let error):
                    alertMessage = "选择文件失败：\(error.localizedDescription)"
                }
            }
            .sheet(isPresented: $showingEncryptedExportSheet, onDismiss: {
                if pendingExportAfterSheetDismiss {
                    pendingExportAfterSheetDismiss = false
                    showingExporter = true
                }
            }) {
                EncryptedBackupPassphraseSheet(
                    mode: .export,
                    initialPassphrase: appState.webDavConfig.isE2eeReady ? appState.webDavConfig.e2eePassphrase : ""
                ) { secret in
                    do {
                        let encryptedJson = try appState.exportJsonBackup(passphrase: secret)
                        exportDocument = SaifuTextDocument(text: encryptedJson)
                        exportContentType = .json
                        exportFilename = "saifu-backup-e2ee-\(dateStamp()).json"
                        pendingExportAfterSheetDismiss = true
                    } catch {
                        alertMessage = error.localizedDescription
                    }
                }
            }
            .confirmationDialog("确认加载演示账单数据？", isPresented: $showingDemoDataConfirm, titleVisibility: .visible) {
                Button("替换当前本地数据并加载演示数据", role: .destructive) {
                    appState.loadDemoData()
                    alertMessage = "已加载演示账单数据（含周期记账、分期、二级分类与待报销样本）"
                }
                Button("取消", role: .cancel) {}
            } message: {
                Text("此操作将清空并替换当前设备上的所有本地账本、账户与账单记录。若您已有真实记账数据，请先导出 JSON 备份。")
            }
            .sheet(isPresented: Binding(
                get: { pendingEncryptedImportRaw != nil },
                set: { if !$0 { pendingEncryptedImportRaw = nil } }
            )) {
                EncryptedBackupPassphraseSheet(
                    mode: .decrypt,
                    initialPassphrase: appState.webDavConfig.isE2eeReady ? appState.webDavConfig.e2eePassphrase : ""
                ) { secret in
                    guard let raw = pendingEncryptedImportRaw else { return }
                    do {
                        try appState.restoreJsonBackup(raw, passphrase: secret)
                        pendingEncryptedImportRaw = nil
                        alertMessage = "加密备份解密并恢复成功"
                    } catch {
                        pendingEncryptedImportRaw = nil
                        alertMessage = "解密恢复失败：\(error.localizedDescription)"
                    }
                }
            }
            .alert("提示", isPresented: Binding(
                get: { alertMessage != nil },
                set: { if !$0 { alertMessage = nil } }
            )) {
                Button("好", role: .cancel) {}
            } message: {
                Text(alertMessage ?? "")
            }
        }
    }

    private func dateStamp() -> String {
        let fmt = DateFormatter()
        fmt.dateFormat = "yyyyMMdd"
        return fmt.string(from: Date())
    }
}

private struct EncryptedBackupPassphraseSheet: View {
    enum Mode {
        case export
        case decrypt
    }

    @Environment(\.dismiss) private var dismiss

    let mode: Mode
    let initialPassphrase: String
    let onConfirm: (String) -> Void

    @State private var secret: String = ""
    @State private var confirmSecret: String = ""
    @State private var showSecret: Bool = false
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    HStack {
                        if showSecret {
                            TextField("加密口令（至少 6 位）", text: $secret)
                                .autocorrectionDisabled()
                                #if os(iOS)
                                .textInputAutocapitalization(.never)
                                #endif
                        } else {
                            SecureField("加密口令（至少 6 位）", text: $secret)
                        }
                        Button {
                            showSecret.toggle()
                        } label: {
                            Image(systemName: showSecret ? "eye.slash" : "eye")
                                .foregroundStyle(.secondary)
                        }
                        .buttonStyle(.plain)
                    }

                    if mode == .export {
                        if showSecret {
                            TextField("再次输入加密口令", text: $confirmSecret)
                                .autocorrectionDisabled()
                                #if os(iOS)
                                .textInputAutocapitalization(.never)
                                #endif
                        } else {
                            SecureField("再次输入加密口令", text: $confirmSecret)
                        }
                    }
                } header: {
                    Text(mode == .export ? "设置本地加密口令" : "输入解密口令")
                } footer: {
                    Text(mode == .export
                         ? "使用 PBKDF2-HMAC-SHA256 + AES-256-GCM 本地加密。请妥善保管口令，遗失后无法解密备份文件。"
                         : "检测到该文件为 SAIFU_E2EE_V1 加密备份信封，请输入导出或同步时使用的口令。")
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
            .navigationTitle(mode == .export ? "加密 JSON 导出" : "解密 E2EE 备份")
            .saifuInlineNavigationTitle()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(mode == .export ? "加密并导出" : "解密恢复") {
                        submit()
                    }
                }
            }
            .onAppear {
                if !initialPassphrase.isEmpty {
                    secret = initialPassphrase
                    if mode == .export {
                        confirmSecret = initialPassphrase
                    }
                }
            }
        }
        .saifuMacSheetFrame(width: 420, height: 320)
    }

    private func submit() {
        guard secret.count >= 6 else {
            errorMessage = "加密口令长度至少需要 6 位"
            return
        }
        if mode == .export && secret != confirmSecret {
            errorMessage = "两次输入的口令不一致"
            return
        }
        let chosen = secret
        dismiss()
        DispatchQueue.main.async {
            onConfirm(chosen)
        }
    }
}
