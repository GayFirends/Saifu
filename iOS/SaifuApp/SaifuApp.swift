import SwiftUI
import SaifuCore

@main
struct SaifuApp: App {
    @State private var appState = SaifuAppState()
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            ZStack {
                MainTabView()
                    .environment(appState)

                if appState.appLock.isLocked {
                    AppLockOverlayView()
                        .environment(appState)
                        .transition(.opacity)
                        .zIndex(100)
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
            SettingsView()
                .environment(appState)
                .preferredColorScheme(appState.preferredColorScheme)
                .environment(\.locale, appState.effectiveLocale)
                .tint(SaifuTheme.brandPrimary)
                .frame(width: 540, height: 560)
        }
        #endif
    }
}
