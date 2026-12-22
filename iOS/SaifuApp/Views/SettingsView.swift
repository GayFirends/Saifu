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

        NavigationStack {
            Form {
                Section("多账本与多币种") {
                    NavigationLink {
                        LedgerManagementView()
                    } label: {
                        LabeledContent {
                            Text(appState.activeLedger.name)
                                .font(.caption)
                                .foregroundStyle(SaifuTheme.brandPrimary)
                        } label: {
                            Label("多账本管理", systemImage: "books.vertical")
                        }
                    }

                    NavigationLink {
                        CurrencyManagementView()
                    } label: {
                        LabeledContent {
                            Text("\(appState.baseCurrencyCode) · \(appState.currencyRates.count) 币种")
                                .font(.caption.monospacedDigit())
                                .foregroundStyle(.secondary)
                        } label: {
                            Label("多币种与汇率", systemImage: "coloncurrencysign.arrow.circlepath")
                        }
                    }
                }

                Section("账单导入与云同步") {
                    NavigationLink {
                        BillImportView()
                    } label: {
                        Label("多源账单导入（CSV / PDF）", systemImage: "doc.text.viewfinder")
                    }

                    NavigationLink {
                        WebDavSyncView()
                    } label: {
                        LabeledContent {
                            Text(appState.webDavConfig.isConfigured ? "已配置" : "未配置")
                                .font(.caption)
                                .foregroundStyle(appState.webDavConfig.isConfigured ? SaifuTheme.incomeColor : .secondary)
                        } label: {
                            Label("WebDAV 云同步", systemImage: "icloud")
                        }
                    }

                    NavigationLink {
                        ShortcutsGuideView()
                    } label: {
                        Label("快捷指令与 Siri 快记", systemImage: "bolt.horizontal.circle")
                    }
                }

                Section("记账工具与管理") {
                    #if !os(macOS)
                    NavigationLink {
                        BudgetView()
                    } label: {
                        Label("预算与发薪日", systemImage: "chart.bar.doc.horizontal")
                    }
                    #endif

                    NavigationLink {
                        RecurringRulesView()
                    } label: {
                        LabeledContent {
                            Text("\(appState.recurringRules.filter(\.isEnabled).count) 条启用")
                                .font(.caption.monospacedDigit())
                                .foregroundStyle(.secondary)
                        } label: {
                            Label("周期记账", systemImage: "repeat")
                        }
                    }

                    NavigationLink {
                        CategoriesAndTagsView()
                    } label: {
                        Label("分类与标签管理", systemImage: "folder.badge.gearshape")
                    }

                    NavigationLink {
                        ReimbursementsView()
                    } label: {
                        LabeledContent {
                            let pending = appState.reimbursementSummary.pendingCount
                            if pending > 0 {
                                Text("\(pending) 笔待报销")
                                    .font(.caption.monospacedDigit())
                                    .foregroundStyle(SaifuTheme.warningColor)
                            }
                        } label: {
                            Label("报销管理", systemImage: "doc.text.magnifyingglass")
                        }
                    }

                    NavigationLink {
                        InstallmentsView()
                    } label: {
                        LabeledContent {
                            let active = appState.installmentSummary.activePlanCount
                            if active > 0 {
                                Text("\(active) 笔进行中")
                                    .font(.caption.monospacedDigit())
                                    .foregroundStyle(.secondary)
                            }
                        } label: {
                            Label("信用卡分期管理", systemImage: "calendar.badge.clock")
                        }
                    }
                }

                Section("提醒与安全") {
                    Toggle(isOn: $state.dailyReminderEnabled) {
                        Label("每日记账提醒", systemImage: "bell.badge")
                    }

                    if appState.dailyReminderEnabled {
                        DatePicker("提醒时间", selection: reminderTimeBinding, displayedComponents: .hourAndMinute)
                    }

                    NavigationLink {
                        AppLockSettingsView()
                    } label: {
                        LabeledContent {
                            Text(appState.appLock.isLockEnabled ? "已开启" : "未开启")
                                .font(.caption)
                                .foregroundStyle(appState.appLock.isLockEnabled ? SaifuTheme.incomeColor : .secondary)
                        } label: {
                            Label("应用锁与生物识别", systemImage: "lock.shield")
                        }
                    }
                }

                Section("外观") {
                    Picker("主题模式", selection: $state.themeMode) {
                        ForEach(ThemeMode.allCases, id: \.self) { mode in
                            Text(mode.displayName).tag(mode)
                        }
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
                        Label("导出 JSON 全量备份", systemImage: "square.and.arrow.up")
                    }

                    Button {
                        showingImporter = true
                    } label: {
                        Label("从 JSON 文件恢复备份", systemImage: "square.and.arrow.down")
                    }

                    Button {
                        exportDocument = SaifuTextDocument(text: appState.exportCsv())
                        exportContentType = .commaSeparatedText
                        exportFilename = "saifu-transactions-\(dateStamp()).csv"
                        showingExporter = true
                    } label: {
                        Label("导出 CSV 账单（UTF-8 BOM）", systemImage: "tablecells")
                    }
                } header: {
                    Text("数据备份与导出")
                } footer: {
                    Text("JSON 备份与 Android 端 Schema v1–v4 完全互通，可直接通过「文件」或「访达」跨端迁移。")
                }

                Section("体验数据") {
                    Button {
                        appState.loadDemoData()
                        alertMessage = "已加载演示账单数据（含周期记账、分期、二级分类与待报销样本）"
                    } label: {
                        Label("加载演示账单数据", systemImage: "sparkles")
                    }
                }

                Section("关于财簿") {
                    LabeledContent("版本", value: "4.2.0 (Phase 4.2)")
                    LabeledContent("数据契约", value: "Schema v\(BackupSnapshot.currentSchemaVersion)")
                }
            }
            .formStyle(.grouped)
            .navigationTitle("设置")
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
                        try appState.restoreJsonBackup(raw)
                        alertMessage = "备份恢复成功"
                    } catch {
                        alertMessage = "恢复失败：\(error.localizedDescription)"
                    }
                case .failure(let error):
                    alertMessage = "选择文件失败：\(error.localizedDescription)"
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
