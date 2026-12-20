import Foundation
import SwiftUI
import Observation
import SaifuCore

@Observable
final class SaifuAppState {
    private let store: SaifuDataStore
    private let themeStorageKey = "saifu_theme_mode"

    var selectedYearMonth: YearMonthKey = YearMonthKey.from(date: Date())
    var themeMode: ThemeMode {
        didSet {
            UserDefaults.standard.set(themeMode.rawValue, forKey: themeStorageKey)
        }
    }

    /// Incrementing revision forces SwiftUI views to refresh after store mutations.
    private(set) var revision: Int = 0
    var toastMessage: String?

    init() {
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first
        let fileURL = docs?.appendingPathComponent("saifu_v3.json")
        self.store = SaifuDataStore(storageURL: fileURL)
        let savedTheme = UserDefaults.standard.string(forKey: themeStorageKey)
        self.themeMode = savedTheme.flatMap(ThemeMode.init(rawValue:)) ?? .system
    }

    var preferredColorScheme: ColorScheme? {
        switch themeMode {
        case .system: return nil
        case .light: return .light
        case .dark: return .dark
        }
    }

    // MARK: - Snapshot Accessors

    var accounts: [Account] {
        _ = revision
        return store.snapshot.accounts.filter { !$0.isArchived }.sorted { $0.sortOrder < $1.sortOrder }
    }

    var categories: [Category] {
        _ = revision
        return store.snapshot.categories.filter { !$0.isArchived && $0.parentId == nil }.sorted { $0.sortOrder < $1.sortOrder }
    }

    var allCategories: [Category] {
        _ = revision
        return store.snapshot.categories
    }

    var transactions: [Transaction] {
        _ = revision
        return store.snapshot.transactions
    }

    var budgets: [Budget] {
        _ = revision
        return store.snapshot.budgets
    }

    var budgetStartDay: Int {
        _ = revision
        return store.snapshot.budgetStartDay
    }

    // MARK: - Derived Data

    var netWorthSummary: NetWorthSummary {
        BalanceDeltaCalculator.computeNetWorth(accounts: accounts)
    }

    func transactions(in yearMonth: YearMonthKey) -> [Transaction] {
        let cal = Calendar.current
        let start = yearMonth.date(day: 1, calendar: cal)
        let nextMonth = yearMonth.addingMonths(1).date(day: 1, calendar: cal)
        let startMs = Int64(start.timeIntervalSince1970 * 1000)
        let endMs = Int64(nextMonth.timeIntervalSince1970 * 1000)
        return transactions.filter { $0.occurredAtEpochMs >= startMs && $0.occurredAtEpochMs < endMs }
    }

    func transactions(inYear year: Int) -> [Transaction] {
        let cal = Calendar.current
        let start = YearMonthKey(year: year, month: 1).date(day: 1, calendar: cal)
        let end = YearMonthKey(year: year + 1, month: 1).date(day: 1, calendar: cal)
        let startMs = Int64(start.timeIntervalSince1970 * 1000)
        let endMs = Int64(end.timeIntervalSince1970 * 1000)
        return transactions.filter { $0.occurredAtEpochMs >= startMs && $0.occurredAtEpochMs < endMs }
    }

    func dayGroups(for yearMonth: YearMonthKey) -> [DayTransactionGroup] {
        let txs = transactions(in: yearMonth)
        let details = LedgerAnalytics.toDetails(
            transactions: txs,
            categories: allCategories,
            accounts: store.snapshot.accounts,
            tags: store.snapshot.tags,
            allTransactionsForLinking: transactions
        )
        return LedgerAnalytics.groupByDay(details: details)
    }

    func monthlySummary(for yearMonth: YearMonthKey) -> LedgerSummary {
        LedgerAnalytics.summarize(transactions(in: yearMonth))
    }

    func allDetails() -> [TransactionDetail] {
        LedgerAnalytics.toDetails(
            transactions: transactions,
            categories: allCategories,
            accounts: store.snapshot.accounts,
            tags: store.snapshot.tags
        )
    }

    func currentBudgetPeriod() -> BudgetPeriod {
        BudgetCycleCalculator.periodContaining(Date(), startDay: budgetStartDay)
    }

    func budgetProgressList(for period: BudgetPeriod) -> [BudgetProgress] {
        let (startMs, endMs) = BudgetCycleCalculator.periodRangeEpochMs(period)
        let periodTxs = transactions.filter { $0.occurredAtEpochMs >= startMs && $0.occurredAtEpochMs < endMs }
        let resolved = BudgetCycleCalculator.resolveEffectiveBudgets(
            allBudgets: budgets,
            targetPeriodKey: period.periodKey
        )
        return LedgerAnalytics.computeBudgetProgress(
            resolvedBudgets: resolved,
            periodTransactions: periodTxs,
            categories: allCategories
        )
    }

    // MARK: - Mutations

    func saveTransaction(_ tx: Transaction) throws {
        if tx.id > 0 {
            try store.updateTransaction(tx)
        } else {
            try store.addTransaction(tx)
        }
        revision += 1
    }

    func deleteTransaction(id: Int64) {
        try? store.deleteTransaction(id: id)
        revision += 1
    }

    func saveAccount(_ account: Account) {
        store.upsertAccount(account)
        revision += 1
    }

    func updateBudgetStartDay(_ day: Int) {
        store.setBudgetStartDay(day)
        revision += 1
    }

    func saveBudget(yearMonth: String, categoryId: Int64?, limitCents: Int64) {
        store.upsertBudget(yearMonth: yearMonth, categoryId: categoryId, limitCents: limitCents)
        revision += 1
    }

    func loadDemoData() {
        store.loadDemoData()
        revision += 1
        toastMessage = "已加载演示账单数据"
    }

    func exportJsonBackup() throws -> String {
        try store.exportJson()
    }

    func restoreJsonBackup(_ rawJson: String) throws {
        try store.restoreFromJson(rawJson)
        revision += 1
        toastMessage = "备份恢复成功"
    }

    func exportCsv() -> String {
        store.exportCsv()
    }
}
