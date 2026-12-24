import SwiftUI
import SaifuCore

@main
struct SaifuApp: App {
    @State private var appState = SaifuAppState()
    @Environment(\.scenePhase) private var scenePhase

    private var showPrivacyShield: Bool {
        appState.appLock.isLockEnabled && !appState.appLock.isLocked && scenePhase != .active
    }

    var body: some Scene {
        WindowGroup {
            ZStack {
                if appState.appLock.isLocked {
                    AppLockOverlayView()
                        .environment(appState)
                        .transition(.opacity)
                        .zIndex(100)
                } else {
                    MainTabView()
                        .environment(appState)
                        .blur(radius: showPrivacyShield ? 18 : 0)

                    if showPrivacyShield {
                        ZStack {
                            SaifuTheme.windowBackground.opacity(0.92)
                                .ignoresSafeArea()
                            VStack(spacing: 12) {
                                Image(systemName: "lock.shield.fill")
                                    .font(.system(size: 40))
                                    .foregroundStyle(SaifuTheme.brandPrimary)
                                Text("财簿隐私保护中")
                                    .font(.headline)
                                    .foregroundStyle(.secondary)
                            }
                        }
                        .transition(.opacity)
                        .zIndex(90)
                    }
                }
            }
            .animation(.easeInOut(duration: 0.2), value: appState.appLock.isLocked)
            .preferredColorScheme(appState.preferredColorScheme)
            .environment(\.locale, appState.effectiveLocale)
            .tint(SaifuTheme.brandPrimary)
            #if os(macOS)
            .frame(minWidth: 900, minHeight: 620)
            #endif
            .onOpenURL { url in
                appState.handleDeepLink(url)
            }
            .onChange(of: appState.appLock.isLocked) { _, isLocked in
                if !isLocked {
                    appState.consumePendingDeepLinkIfUnlocked()
                }
            }
            .onChange(of: scenePhase) { _, newPhase in
                switch newPhase {
                case .background:
                    appState.appLock.handleBackgroundTransition()
                    appState.triggerAutoWebDavSyncIfNeeded()
                case .active:
                    appState.appLock.handleForegroundTransition()
                    appState.reloadFromExternalChange()
                    appState.triggerAutoExchangeRateRefreshIfNeeded()
                default:
                    break
                }
            }
            .alert("本地存储提醒", isPresented: Binding(
                get: { appState.storageAlertMessage != nil },
                set: { if !$0 { appState.dismissStorageAlert() } }
            )) {
                Button("好", role: .cancel) {
                    appState.dismissStorageAlert()
                }
            } message: {
                Text(appState.storageAlertMessage ?? "")
            }
        }
        #if os(macOS)
        .defaultSize(width: 1080, height: 740)
        #endif
        .commands {
            CommandGroup(replacing: .newItem) {
                Button(appState.strings.quickAdd) {
                    if !appState.appLock.isLocked {
                        appState.presentQuickAdd()
                    }
                }
                .keyboardShortcut("n", modifiers: .command)
            }
        }

        #if os(macOS)
        Settings {
            ZStack {
                if appState.appLock.isLocked {
                    AppLockOverlayView()
                        .environment(appState)
                } else {
                    SettingsView()
                        .environment(appState)
                }
            }
            .preferredColorScheme(appState.preferredColorScheme)
            .environment(\.locale, appState.effectiveLocale)
            .tint(SaifuTheme.brandPrimary)
            .frame(width: 540, height: 560)
        }
        #endif
    }
}
