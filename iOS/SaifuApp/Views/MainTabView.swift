import SwiftUI
import SaifuCore

/// Adaptive Apple HIG root navigation shell:
/// - iPhone (compact width): Native 4-tab `TabView` with primary toolbar "+" action (no Android FAB).
/// - iPad (regular width) & macOS: Native `NavigationSplitView` with translucent sidebar.
struct MainTabView: View {
    @Environment(SaifuAppState.self) private var appState
    #if os(iOS)
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass
    #endif
    @State private var selectedTab: SaifuSection = .ledger

    private var useSidebarNavigation: Bool {
        #if os(macOS)
        return true
        #else
        return horizontalSizeClass == .regular
        #endif
    }

    private var primarySidebarSections: [SaifuSection] {
        [.ledger, .calendar, .statistics, .accounts, .budget, .savingsGoals]
    }

    private var advancedSidebarSections: [SaifuSection] {
        #if os(macOS)
        // On macOS, Settings lives in the standard app menu (⌘,)
        return [.recurring, .reimbursement]
        #else
        return [.recurring, .reimbursement, .settings]
        #endif
    }

    var body: some View {
        @Bindable var state = appState

        Group {
            if useSidebarNavigation {
                splitViewShell
            } else {
                compactTabShell
            }
        }
        .sheet(isPresented: $state.showingAddSheet, onDismiss: {
            appState.addSheetPrefill = nil
        }) {
            AddTransactionView(
                initialDate: appState.addSheetInitialDate,
                initialType: appState.addSheetInitialType,
                initialPrefill: appState.addSheetPrefill
            )
        }
    }

    // MARK: - iPhone Compact Shell (Native iOS TabView)

    private var compactTabShell: some View {
        let s = appState.strings
        return TabView(selection: $selectedTab) {
            LedgerView()
                .tabItem {
                    Label(s.tabLedger, systemImage: "list.bullet.rectangle.portrait")
                }
                .tag(SaifuSection.ledger)

            StatisticsView()
                .tabItem {
                    Label(s.tabStats, systemImage: "chart.pie")
                }
                .tag(SaifuSection.statistics)

            AccountsView()
                .tabItem {
                    Label(s.tabAssets, systemImage: "creditcard")
                }
                .tag(SaifuSection.accounts)

            SettingsView()
                .tabItem {
                    Label(s.tabSettings, systemImage: "gearshape")
                }
                .tag(SaifuSection.settings)
        }
    }

    // MARK: - iPadOS & macOS Regular Shell (Native NavigationSplitView)

    private var splitViewShell: some View {
        @Bindable var state = appState
        let s = appState.strings

        return NavigationSplitView {
            List(selection: $state.selectedSection) {
                Section(s.sidebarCurrentLedger) {
                    Menu {
                        ForEach(appState.ledgers) { ledger in
                            Button {
                                appState.switchLedger(id: ledger.id)
                            } label: {
                                if ledger.id == appState.activeLedger.id {
                                    Label("\(ledger.name) (\(ledger.baseCurrencyCode))", systemImage: "checkmark")
                                } else {
                                    Label("\(ledger.name) (\(ledger.baseCurrencyCode))", systemImage: SaifuTheme.sfSymbol(for: ledger.iconKey))
                                }
                            }
                        }
                    } label: {
                        HStack(spacing: 8) {
                            Image(systemName: SaifuTheme.sfSymbol(for: appState.activeLedger.iconKey))
                                .foregroundStyle(Color(hex: appState.activeLedger.colorHex))
                            VStack(alignment: .leading, spacing: 1) {
                                Text(appState.activeLedger.name)
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(.primary)
                                HStack(spacing: 4) {
                                    Text(appState.baseCurrencyCode)
                                        .font(.caption2)
                                        .foregroundStyle(.secondary)
                                    if appState.activeLedger.isShared {
                                        Text(s.sharedBadge)
                                            .font(.system(size: 9, weight: .semibold))
                                            .padding(.horizontal, 5)
                                            .padding(.vertical, 1)
                                            .background(Color(hex: "#7C3AED").opacity(0.14), in: Capsule())
                                            .foregroundStyle(Color(hex: "#7C3AED"))
                                    }
                                }
                            }
                            Spacer()
                            Image(systemName: "chevron.up.chevron.down")
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                        }
                        .padding(.vertical, 2)
                    }
                    .buttonStyle(.plain)
                }

                Section(s.sidebarBookkeeping) {
                    ForEach(primarySidebarSections) { section in
                        Label(section.localizedTitle(using: s), systemImage: section.systemImage)
                            .tag(section)
                    }
                }
                Section(s.sidebarTools) {
                    ForEach(advancedSidebarSections) { section in
                        Label(section.localizedTitle(using: s), systemImage: section.systemImage)
                            .badge(section == .reimbursement ? appState.reimbursementSummary.pendingCount : 0)
                            .tag(section)
                    }
                }
            }
            .navigationTitle(s.appName)
            #if os(macOS)
            .navigationSplitViewColumnWidth(min: 190, ideal: 220, max: 260)
            #endif
        } detail: {
            switch appState.selectedSection ?? .ledger {
            case .ledger:
                LedgerView(embeddedInSplitView: true)
            case .calendar:
                CalendarView(embeddedInSplitView: true)
            case .statistics:
                StatisticsView()
            case .accounts:
                AccountsView()
            case .budget:
                NavigationStack {
                    BudgetView()
                }
            case .savingsGoals:
                NavigationStack {
                    SavingsGoalsView()
                }
            case .recurring:
                NavigationStack {
                    RecurringRulesView()
                }
            case .reimbursement:
                NavigationStack {
                    ReimbursementsView()
                }
            case .settings:
                SettingsView()
            }
        }
    }
}
