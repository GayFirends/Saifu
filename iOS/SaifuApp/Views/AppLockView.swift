import SwiftUI
import SaifuCore

struct AppLockOverlayView: View {
    @Environment(SaifuAppState.self) private var appState
    @State private var pinInput: String = ""
    @State private var isVerifying: Bool = false
    @State private var lockoutSecondsRemaining: Int = 0

    private var lock: AppLockController { appState.appLock }
    private var isInputDisabled: Bool { isVerifying || lockoutSecondsRemaining > 0 }

    var body: some View {
        let s = appState.strings
        ZStack {
            SaifuTheme.windowBackground
                .ignoresSafeArea()

            VStack(spacing: 24) {
                Spacer()

                VStack(spacing: 10) {
                    Image(systemName: "lock.shield.fill")
                        .font(.system(size: 44))
                        .foregroundStyle(SaifuTheme.brandPrimary)
                    Text(s.appLockedTitle)
                        .font(.title2.weight(.bold))
                    Text(s.formatAppLockedPrompt(biometricLabel: lock.biometricLabel))
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                }

                // PIN Indicator Dots
                HStack(spacing: 14) {
                    ForEach(0..<6, id: \.self) { idx in
                        Circle()
                            .fill(idx < pinInput.count ? SaifuTheme.brandPrimary : SaifuTheme.controlFill)
                            .frame(width: 14, height: 14)
                    }
                }
                .padding(.vertical, 4)

                if lockoutSecondsRemaining > 0 {
                    Text(s.formatPinLockout(seconds: lockoutSecondsRemaining))
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(SaifuTheme.expenseColor)
                } else if isVerifying {
                    HStack(spacing: 6) {
                        ProgressView()
                            .controlSize(.small)
                        Text(s.verifyingPin)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                } else if let err = lock.lockErrorMessage {
                    Text(err)
                        .font(.caption)
                        .foregroundStyle(SaifuTheme.expenseColor)
                } else {
                    Text(" ")
                        .font(.caption)
                }

                #if os(macOS)
                VStack(spacing: 12) {
                    SecureField("4–6 PIN", text: $pinInput)
                        .textFieldStyle(.roundedBorder)
                        .frame(width: 220)
                        .disabled(isInputDisabled)
                        .onSubmit { submitPin() }

                    HStack(spacing: 12) {
                        Button(s.unlockConfirm) { submitPin() }
                            .buttonStyle(.borderedProminent)
                            .disabled(pinInput.count < 4 || isInputDisabled)

                        if lock.biometricEnabled && lock.isBiometricAvailable {
                            Button {
                                lock.unlockWithBiometrics()
                            } label: {
                                Label(lock.biometricLabel, systemImage: "touchid")
                            }
                            .buttonStyle(.bordered)
                        }
                    }
                }
                #else
                numericPad
                    .frame(maxWidth: 280)

                Button(s.unlockConfirm) {
                    submitPin()
                }
                .buttonStyle(.borderedProminent)
                .controlSize(.large)
                .disabled(pinInput.count < 4 || isInputDisabled)
                #endif

                Spacer()
            }
            .padding(24)
        }
        .onAppear {
            lockoutSecondsRemaining = lock.remainingLockoutSeconds
            if lock.biometricEnabled && lock.isBiometricAvailable {
                lock.unlockWithBiometrics()
            }
        }
        .task(id: lockoutSecondsRemaining > 0) {
            while lockoutSecondsRemaining > 0 {
                try? await Task.sleep(for: .seconds(1))
                lockoutSecondsRemaining = lock.remainingLockoutSeconds
                if lockoutSecondsRemaining == 0 {
                    lock.lockErrorMessage = nil
                }
            }
        }
    }

    private var numericPad: some View {
        let rows: [[String]] = [
            ["1", "2", "3"],
            ["4", "5", "6"],
            ["7", "8", "9"],
            ["BIO", "0", "DEL"]
        ]
        return VStack(spacing: 14) {
            ForEach(rows, id: \.self) { row in
                HStack(spacing: 22) {
                    ForEach(row, id: \.self) { key in
                        padButton(key)
                    }
                }
            }
        }
    }

    @ViewBuilder
    private func padButton(_ key: String) -> some View {
        switch key {
        case "BIO":
            if lock.biometricEnabled && lock.isBiometricAvailable {
                Button {
                    lock.unlockWithBiometrics()
                } label: {
                    Image(systemName: lock.biometricLabel == "面容 ID" ? "faceid" : "touchid")
                        .font(.title2)
                        .foregroundStyle(SaifuTheme.brandPrimary)
                        .frame(width: 68, height: 68)
                        .background(SaifuTheme.cardSurface)
                        .clipShape(Circle())
                }
                .buttonStyle(.plain)
            } else {
                Color.clear.frame(width: 68, height: 68)
            }
        case "DEL":
            Button {
                if !pinInput.isEmpty { pinInput.removeLast() }
            } label: {
                Image(systemName: "delete.left")
                    .font(.title3)
                    .foregroundStyle(.primary)
                    .frame(width: 68, height: 68)
                    .background(SaifuTheme.subtleFill)
                    .clipShape(Circle())
            }
            .buttonStyle(.plain)
            .disabled(isInputDisabled)
            .opacity(isInputDisabled ? 0.45 : 1)
        default:
            Button {
                guard !isInputDisabled, pinInput.count < 6 else { return }
                pinInput.append(key)
                if pinInput.count == 6 {
                    submitPin()
                }
            } label: {
                Text(key)
                    .font(.title2.weight(.medium).monospacedDigit())
                    .foregroundStyle(.primary)
                    .frame(width: 68, height: 68)
                    .background(SaifuTheme.cardSurface)
                    .clipShape(Circle())
            }
            .buttonStyle(.plain)
            .disabled(isInputDisabled)
            .opacity(isInputDisabled ? 0.45 : 1)
        }
    }

    private func submitPin() {
        guard !isInputDisabled, pinInput.count >= 4 else { return }
        let candidate = pinInput
        isVerifying = true
        Task { @MainActor in
            _ = await lock.unlockWithPinAsync(candidate)
            pinInput = ""
            isVerifying = false
            lockoutSecondsRemaining = lock.remainingLockoutSeconds
        }
    }
}

struct AppLockSettingsView: View {
    @Environment(SaifuAppState.self) private var appState

    enum PinSheetMode: Identifiable {
        case enable
        case change
        case disable

        var id: Int { hashValue }
    }

    @State private var sheetMode: PinSheetMode?
    @State private var statusBanner: String?

    private var lock: AppLockController { appState.appLock }

    var body: some View {
        @Bindable var lockBindable = appState.appLock

        Form {
            Section {
                HStack(spacing: 12) {
                    Image(systemName: lock.isLockEnabled ? "lock.fill" : "lock.open")
                        .font(.title3)
                        .foregroundStyle(lock.isLockEnabled ? SaifuTheme.incomeColor : .secondary)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(lock.isLockEnabled ? "应用锁已开启" : "应用锁未开启")
                            .font(.headline)
                        Text("采用 PBKDF2-HMAC-SHA256 哈希保存于系统钥匙串，切入后台超过 10 秒自动重新锁定。")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                }
                .padding(.vertical, 4)
            }

            if !lock.isLockEnabled {
                Section {
                    Button {
                        sheetMode = .enable
                    } label: {
                        Label("设置 4–6 位 PIN 码", systemImage: "key.fill")
                    }
                }
            } else {
                Section("解锁方式") {
                    if lock.isBiometricAvailable {
                        Toggle("启用\(lock.biometricLabel)解锁", isOn: $lockBindable.biometricEnabled)
                    } else {
                        LabeledContent(lock.biometricLabel, value: "当前设备未配置")
                            .foregroundStyle(.secondary)
                    }

                    Button {
                        sheetMode = .change
                    } label: {
                        Label("修改 PIN 码", systemImage: "key.horizontal")
                    }
                }

                Section {
                    Button(role: .destructive) {
                        sheetMode = .disable
                    } label: {
                        Label("关闭应用锁", systemImage: "lock.slash")
                    }
                }
            }

            if let statusBanner {
                Section {
                    Text(statusBanner)
                        .font(.caption)
                        .foregroundStyle(SaifuTheme.brandPrimary)
                }
            }
        }
        .formStyle(.grouped)
        .navigationTitle("应用锁与隐私")
        .saifuInlineNavigationTitle()
        .sheet(item: $sheetMode) { mode in
            PinSetupSheet(mode: mode) { msg in
                statusBanner = msg
            }
        }
    }
}

struct PinSetupSheet: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    let mode: AppLockSettingsView.PinSheetMode
    let onCompleted: (String) -> Void

    @State private var currentPin: String = ""
    @State private var newPin: String = ""
    @State private var confirmPin: String = ""
    @State private var errorMessage: String?
    @State private var isSubmitting: Bool = false

    private var title: String {
        switch mode {
        case .enable: return "设置 PIN 码"
        case .change: return "修改 PIN 码"
        case .disable: return "关闭应用锁"
        }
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

                if mode == .change || mode == .disable {
                    Section("验证当前 PIN 码") {
                        SecureField("输入当前 PIN 码", text: $currentPin)
                            .saifuNumericPunctuationKeyboard()
                    }
                }

                if mode == .enable || mode == .change {
                    Section("新 PIN 码（4–6 位数字）") {
                        SecureField("输入新 PIN 码", text: $newPin)
                            .saifuNumericPunctuationKeyboard()
                        SecureField("再次确认新 PIN 码", text: $confirmPin)
                            .saifuNumericPunctuationKeyboard()
                    }
                }
            }
            .formStyle(.grouped)
            .navigationTitle(title)
            .saifuInlineNavigationTitle()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(isSubmitting ? "处理中…" : "确认") { submit() }
                        .disabled(isSubmitting)
                }
            }
        }
        .saifuMacSheetFrame(width: 400, height: 320)
    }

    private func submit() {
        guard !isSubmitting else { return }
        let lock = appState.appLock
        let cur = currentPin
        let next = newPin
        let conf = confirmPin
        switch mode {
        case .disable:
            if lock.remainingLockoutSeconds > 0 {
                errorMessage = "尝试次数过多，请 \(lock.remainingLockoutSeconds) 秒后再试"
                return
            }
            isSubmitting = true
            Task { @MainActor in
                defer { isSubmitting = false }
                if await lock.disableLockAsync(currentPin: cur) {
                    onCompleted("已关闭应用锁")
                    dismiss()
                } else {
                    errorMessage = lock.remainingLockoutSeconds > 0
                        ? "尝试次数过多，请 \(lock.remainingLockoutSeconds) 秒后再试"
                        : "当前 PIN 码不正确"
                }
            }
        case .enable:
            guard PinSecurityHelper.isValidPinFormat(next) else {
                errorMessage = "PIN 码需为 4 至 6 位纯数字"
                return
            }
            guard next == conf else {
                errorMessage = "两次输入的 PIN 码不一致"
                return
            }
            isSubmitting = true
            Task { @MainActor in
                defer { isSubmitting = false }
                if await lock.enablePinAsync(next) {
                    onCompleted("已开启 PIN 应用锁")
                    dismiss()
                } else {
                    errorMessage = "设置失败，请重试"
                }
            }
        case .change:
            if lock.remainingLockoutSeconds > 0 {
                errorMessage = "尝试次数过多，请 \(lock.remainingLockoutSeconds) 秒后再试"
                return
            }
            guard PinSecurityHelper.isValidPinFormat(next) else {
                errorMessage = "新 PIN 码需为 4 至 6 位纯数字"
                return
            }
            guard next == conf else {
                errorMessage = "两次输入的新 PIN 码不一致"
                return
            }
            isSubmitting = true
            Task { @MainActor in
                defer { isSubmitting = false }
                guard await lock.verifyCurrentPinAsync(cur) else {
                    errorMessage = lock.remainingLockoutSeconds > 0
                        ? "尝试次数过多，请 \(lock.remainingLockoutSeconds) 秒后再试"
                        : "当前 PIN 码不正确"
                    return
                }
                if await lock.enablePinAsync(next) {
                    onCompleted("PIN 码修改成功")
                    dismiss()
                } else {
                    errorMessage = "修改失败，请重试"
                }
            }
        }
    }
}
