import SwiftUI
import SaifuCore

@main
struct SaifuApp: App {
    @State private var appState = SaifuAppState()

    var body: some Scene {
        WindowGroup {
            MainTabView()
                .environment(appState)
                .preferredColorScheme(appState.preferredColorScheme)
                .tint(SaifuTheme.brandPrimary)
        }
    }
}
