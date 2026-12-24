import SwiftUI
import SaifuCore

struct WebDavSyncView: View {
    @Environment(SaifuAppState.self) private var appState

    @State private var serverUrl: String = ""
    @State private var username: String = ""
    @State private var password: String = ""
    @State private var remoteFolder: String = "/Saifu"
    @State private var syncAttachments: Bool = true
    @State private var showPassword: Bool = false
    @State private var e2eeEnabled: Bool = false
    @State private var e2eeSecret: String = ""
    @State private var showE2eePassphrase: Bool = false

    @State private var isBusy: Bool = false
    @State private var statusMessage: String?
    @State private var statusIsError: Bool = false
    @State private var showingPullConfirm: Bool = false
    @State private var showingClearConfirm: Bool = false
    @State private var didClearConfig: Bool = false

    private static let syncTimeFormatter: DateFormatter = {
        let df = DateFormatter()
        df.dateFormat = "yyyy-MM-dd HH:mm:ss"
        return df
    }()

    private var draftConfig: WebDavConfig {
        WebDavConfig(
            serverUrl: serverUrl,
            username: username,
            password: password,
            remoteFolder: remoteFolder,
            lastSyncEpochMs: appState.webDavConfig.lastSyncEpochMs,
            syncAttachments: syncAttachments,
            e2eeEnabled: e2eeEnabled,
            e2eePassphrase: e2eeSecret
        )
    }

    private var normalizedTargetPreview: String {
        let trimmed = remoteFolder.trimmingCharacters(in: .whitespacesAndNewlines)
        let folder = trimmed.isEmpty ? "/Saifu" : (trimmed.hasPrefix("/") ? trimmed : "/\(trimmed)")
        let cleanFolder = folder.hasSuffix("/") ? String(folder.dropLast()) : folder
        return "\(cleanFolder)/\(WebDavSyncClient.backupFileName)"
    }

    var body: some View {
        @Bindable var state = appState

        List {
            Section("快捷预设") {
                HStack(spacing: 10) {
                    Button {
                        serverUrl = "https://dav.jianguoyun.com/dav/"
                        if remoteFolder.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                            remoteFolder = "/Saifu"
                        }
                    } label: {
                        Label("坚果云", systemImage: "icloud.fill")
                    }
                    .buttonStyle(.bordered)
                    .controlSize(.small)

                    Button {
                        if serverUrl.isEmpty || serverUrl.contains("jianguoyun") {
                            serverUrl = "https://your-server.com/remote.php/dav/files/username/"
                        }
                    } label: {
                        Label("Nextcloud / 自建", systemImage: "server.rack")
                    }
                    .buttonStyle(.bordered)
                    .controlSize(.small)
                }
            }

            Section {
                TextField("服务器地址（https://...）", text: $serverUrl)
                    .autocorrectionDisabled()
                    #if os(iOS)
                    .textInputAutocapitalization(.never)
                    .keyboardType(.URL)
                    #endif

                TextField("用户名 / 邮箱", text: $username)
                    .autocorrectionDisabled()
                    #if os(iOS)
                    .textInputAutocapitalization(.never)
                    #endif

                HStack {
                    if showPassword {
                        TextField("应用专用密码", text: $password)
                            .autocorrectionDisabled()
                            #if os(iOS)
                            .textInputAutocapitalization(.never)
                            #endif
                    } else {
                        SecureField("应用专用密码", text: $password)
                    }
                    Button {
                        showPassword.toggle()
                    } label: {
                        Image(systemName: showPassword ? "eye.slash" : "eye")
                            .foregroundStyle(.secondary)
                    }
                    .buttonStyle(.plain)
                }

                TextField("远端同步目录（默认 /Saifu）", text: $remoteFolder)
                    .autocorrectionDisabled()
                    #if os(iOS)
                    .textInputAutocapitalization(.never)
                    #endif
            } header: {
                Text("WebDAV 服务器配置")
            } footer: {
                Text("密码使用系统钥匙串加密保存。采用 Schema v5（\(normalizedTargetPreview)）按时间双向增量合并并支持 Tombstone 删改同步、存钱目标与共享账本，小票图片按 SHA-256 增量同步至 attachments/ 目录，与 Android 端 1:1 互通（兼容 v4 / v3 备份）。")
            }

            Section {
                Toggle(isOn: $e2eeEnabled) {
                    HStack(spacing: 8) {
                        Label("启用端到端加密（E2EE）", systemImage: "lock.shield")
                        if draftConfig.isE2eeReady {
                            Text("已就绪")
                                .font(.caption2.weight(.semibold))
                                .padding(.horizontal, 6)
                                .padding(.vertical, 1.5)
                                .background(SaifuTheme.incomeColor.opacity(0.14), in: Capsule())
                                .foregroundStyle(SaifuTheme.incomeColor)
                        } else if e2eeEnabled {
                            Text("需至少 6 位")
                                .font(.caption2.weight(.semibold))
                                .padding(.horizontal, 6)
                                .padding(.vertical, 1.5)
                                .background(SaifuTheme.warningColor.opacity(0.14), in: Capsule())
                                .foregroundStyle(SaifuTheme.warningColor)
                        }
                    }
                }

                if e2eeEnabled {
                    HStack {
                        if showE2eePassphrase {
                            TextField("端到端加密口令（至少 6 位）", text: $e2eeSecret)
                                .autocorrectionDisabled()
                                #if os(iOS)
                                .textInputAutocapitalization(.never)
                                #endif
                        } else {
                            SecureField("端到端加密口令（至少 6 位）", text: $e2eeSecret)
                        }
                        Button {
                            showE2eePassphrase.toggle()
                        } label: {
                            Image(systemName: showE2eePassphrase ? "eye.slash" : "eye")
                                .foregroundStyle(.secondary)
                        }
                        .buttonStyle(.plain)
                    }
                }
            } header: {
                Text(appState.strings.e2eeTitle)
            } footer: {
                Text("启用后，本地使用 PBKDF2-HMAC-SHA256（120,000 次迭代）+ AES-256-GCM 加密快照后再上传至云端与共享房间；与 Android 端完全互通。口令仅保存在本机钥匙串，遗失无法恢复云端密文。")
            }

            Section("同步操作") {
                Toggle("同步小票图片附件（SHA-256 去重）", isOn: $syncAttachments)
                Toggle("切至后台时自动双向增量同步", isOn: $state.webDavAutoSyncEnabled)

                Button {
                    runTask {
                        try await appState.syncWebDavIncremental(draftConfig)
                    }
                } label: {
                    HStack {
                        Label("双向增量合并同步（推荐）", systemImage: "arrow.triangle.2.circlepath.icloud")
                            .fontWeight(.semibold)
                        Spacer()
                        if isBusy { ProgressView().controlSize(.small) }
                    }
                }
                .disabled(isBusy || !draftConfig.isConfigured)

                Button {
                    appState.saveWebDavConfig(draftConfig)
                    didClearConfig = false
                    statusMessage = "已保存 WebDAV 与加密配置"
                    statusIsError = false
                } label: {
                    Label("保存当前配置", systemImage: "square.and.arrow.down.on.square")
                }
                .disabled(isBusy)

                Button {
                    runTask {
                        try await appState.testWebDavConnection(draftConfig)
                    }
                } label: {
                    Label("测试连接并保存配置", systemImage: "antenna.radiowaves.left.and.right")
                }
                .disabled(isBusy || !draftConfig.isConfigured)

                Button {
                    runTask {
                        try await appState.uploadBackupToWebDav(draftConfig)
                    }
                } label: {
                    Label("覆盖上传至云端 (Push)", systemImage: "icloud.and.arrow.up")
                }
                .disabled(isBusy || !draftConfig.isConfigured)

                Button {
                    showingPullConfirm = true
                } label: {
                    Label("从云端覆盖拉取到本地 (Pull)", systemImage: "icloud.and.arrow.down")
                }
                .disabled(isBusy || !draftConfig.isConfigured)
            }

            if let msg = statusMessage {
                Section("执行结果") {
                    HStack(alignment: .top, spacing: 10) {
                        Image(systemName: statusIsError ? "exclamationmark.triangle.fill" : "checkmark.circle.fill")
                            .foregroundStyle(statusIsError ? SaifuTheme.expenseColor : SaifuTheme.incomeColor)
                        Text(msg)
                            .font(.subheadline)
                            .foregroundStyle(statusIsError ? SaifuTheme.expenseColor : .primary)
                    }
                }
            }

            Section("同步状态") {
                HStack {
                    Text("上次同步时间")
                    Spacer()
                    if let ts = appState.webDavConfig.lastSyncEpochMs {
                        Text(Self.syncTimeFormatter.string(from: Date(timeIntervalSince1970: Double(ts) / 1000.0)))
                            .font(.subheadline.monospacedDigit())
                            .foregroundStyle(.secondary)
                    } else {
                        Text("尚未同步")
                            .foregroundStyle(.secondary)
                    }
                }

                if appState.webDavConfig.isConfigured {
                    Button(role: .destructive) {
                        showingClearConfirm = true
                    } label: {
                        Label("清除本地保存的 WebDAV 凭据", systemImage: "trash")
                    }
                }
            }
        }
        .saifuGroupedListStyle()
        .navigationTitle(appState.strings.webDavTitle)
        .saifuInlineNavigationTitle()
        .onAppear {
            didClearConfig = false
            let cfg = appState.webDavConfig
            serverUrl = cfg.serverUrl
            username = cfg.username
            password = cfg.password
            remoteFolder = cfg.remoteFolder
            syncAttachments = cfg.syncAttachments
            e2eeEnabled = cfg.e2eeEnabled
            e2eeSecret = cfg.e2eePassphrase
        }
        .onDisappear {
            if !didClearConfig {
                appState.saveWebDavConfig(draftConfig)
            }
        }
        .confirmationDialog("确认从云端恢复数据？", isPresented: $showingPullConfirm, titleVisibility: .visible) {
            Button("拉取并覆盖本地数据", role: .destructive) {
                runTask {
                    try await appState.downloadAndRestoreFromWebDav(draftConfig)
                }
            }
            Button("取消", role: .cancel) {}
        } message: {
            Text("拉取云端 \(WebDavSyncClient.backupFileName) 将覆盖当前设备上的所有本地账本与明细，请确认云端数据是最新的。")
        }
        .confirmationDialog("清除 WebDAV 凭据？", isPresented: $showingClearConfirm, titleVisibility: .visible) {
            Button("清除配置", role: .destructive) {
                didClearConfig = true
                WebDavConfigStore.clearAll()
                let empty = WebDavConfig()
                appState.saveWebDavConfig(empty)
                appState.webDavAutoSyncEnabled = false
                serverUrl = ""
                username = ""
                password = ""
                remoteFolder = "/Saifu"
                syncAttachments = true
                e2eeEnabled = false
                e2eeSecret = ""
                statusMessage = "已清除本地 WebDAV 配置"
                statusIsError = false
            }
            Button("取消", role: .cancel) {}
        }
    }

    private func runTask(_ operation: @escaping () async throws -> String) {
        isBusy = true
        statusMessage = nil
        statusIsError = false
        Task {
            do {
                let msg = try await operation()
                await MainActor.run {
                    statusMessage = msg
                    statusIsError = false
                    isBusy = false
                }
            } catch {
                await MainActor.run {
                    statusMessage = error.localizedDescription
                    statusIsError = true
                    isBusy = false
                }
            }
        }
    }
}
