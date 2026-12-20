import SwiftUI
import SaifuCore

struct MainTabView: View {
    @Environment(SaifuAppState.self) private var appState
    @State private var selectedTab: Int = 0
    @State private var showingAddSheet: Bool = false

    var body: some View {
        ZStack(alignment: .bottom) {
            TabView(selection: $selectedTab) {
                LedgerView()
                    .tabItem {
                        Label("明细", systemImage: "list.bullet.rectangle.portrait")
                    }
                    .tag(0)

                StatisticsView()
                    .tabItem {
                        Label("统计", systemImage: "chart.pie.fill")
                    }
                    .tag(1)

                AccountsView()
                    .tabItem {
                        Label("资产", systemImage: "creditcard.fill")
                    }
                    .tag(2)

                SettingsView()
                    .tabItem {
                        Label("我的", systemImage: "person.crop.circle")
                    }
                    .tag(3)
            }

            // Floating Quick-Add Button
            Button {
                showingAddSheet = true
            } label: {
                Image(systemName: "plus")
                    .font(.title2.weight(.bold))
                    .foregroundStyle(.white)
                    .frame(width: 56, height: 56)
                    .background(SaifuTheme.brandPrimary)
                    .clipShape(Circle())
                    .shadow(color: SaifuTheme.brandPrimary.opacity(0.35), radius: 8, y: 4)
            }
            .padding(.bottom, 26)
            .accessibilityLabel("记一笔")
        }
        .sheet(isPresented: $showingAddSheet) {
            AddTransactionView()
        }
    }
}
