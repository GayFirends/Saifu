import SwiftUI
import SaifuCore

struct SettingsView: View {
    @Environment(SaifuAppState.self) private var appState
    @State private var exportedText: String?
    @State private var exportTitle: String = ""
    @State private var showingRestoreSheet = false
    @State private var restoreInput = ""
    @State private var alertMessage: String?

    var body: some View {
        @Bindable var state = appState
        NavigationStack {
            List {
                Section("财务规划") {
                    NavigationLink {
                        BudgetView()
                    } label: {
                        Label("预算与发薪日", systemImage: "chart.bar.doc.horizontal")
                    }
                }

                Section("外观主题") {
                    Picker("主题模式", selection: $state.themeMode) {
                        ForEach(ThemeMode.allCases, id: \.self) { mode in
                            Text(mode.displayName).tag(mode)
                        }
                    }
                }

                Section("数据备份与互通（兼容 Android Schema v1-v3）") {
                    Button {
                        do {
                            exportedText = try appState.exportJsonBackup()
                            exportTitle = "JSON v3 备份快照"
                        } catch {
                            alertMessage = error.localizedDescription
                        }
                    } label: {
                        Label("导出 JSON 全量备份", systemImage: "square.and.arrow.up")
                    }

                    Button {
                        showingRestoreSheet = true
                    } label: {
                        Label("从 JSON 恢复备份", systemImage: "square.and.arrow.down")
                    }

                    Button {
                        exportedText = appState.exportCsv()
                        exportTitle = "CSV 账单导出"
                    } label: {
                        Label("导出 CSV 账单（UTF-8 BOM）", systemImage: "tablecells")
                    }
                }

                Section("体验数据") {
                    Button {
                        appState.loadDemoData()
                        alertMessage = "已加载演示数据"
                    } label: {
                        Label("加载演示账单数据", systemImage: "sparkles")
                    }
                }

                Section("关于") {
                    HStack {
                        Text("版本")
                        Spacer()
                        Text("iOS Phase 1 MVP (v1.0.0)")
                            .foregroundStyle(.secondary)
                    }
                }
            }
            .listStyle(.insetGrouped)
            .navigationTitle("我的")
            .sheet(isPresented: Binding(
                get: { exportedText != nil },
                set: { if !$0 { exportedText = nil } }
            )) {
                NavigationStack {
                    ScrollView {
                        Text(exportedText ?? "")
                            .font(.system(.caption, design: .monospaced))
                            .textSelection(.enabled)
                            .padding()
                    }
                    .navigationTitle(exportTitle)
                    .navigationBarTitleDisplayMode(.inline)
                    .toolbar {
                        ToolbarItem(placement: .confirmationAction) {
                            Button("完成") { exportedText = nil }
                        }
                    }
                }
            }
            .sheet(isPresented: $showingRestoreSheet) {
                NavigationStack {
                    VStack(spacing: 12) {
                        Text("粘贴来自 Android 或 iOS 导出的 JSON 备份内容：")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        TextEditor(text: $restoreInput)
                            .font(.system(.caption, design: .monospaced))
                            .overlay(RoundedRectangle(cornerRadius: 8).stroke(Color(.separator)))
                    }
                    .padding()
                    .navigationTitle("恢复 JSON 备份")
                    .navigationBarTitleDisplayMode(.inline)
                    .toolbar {
                        ToolbarItem(placement: .cancellationAction) {
                            Button("取消") { showingRestoreSheet = false }
                        }
                        ToolbarItem(placement: .confirmationAction) {
                            Button("恢复") {
                                do {
                                    try appState.restoreJsonBackup(restoreInput)
                                    showingRestoreSheet = false
                                    restoreInput = ""
                                    alertMessage = "恢复成功"
                                } catch {
                                    alertMessage = error.localizedDescription
                                }
                            }
                        }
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
}
