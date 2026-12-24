import Foundation
import SwiftUI
import Observation
import SaifuCore
#if os(iOS)
import UIKit
#endif

enum SaifuSection: String, CaseIterable, Identifiable, Hashable {
    case ledger = "明细"
    case calendar = "日历"
    case statistics = "统计"
    case accounts = "资产"
    case budget = "预算"
    case savingsGoals = "存钱目标"
    case recurring = "周期"
    case reimbursement = "报销"
    case settings = "设置"

    var id: String { rawValue }

    var systemImage: String {
        switch self {
        case .ledger: return "list.bullet.rectangle.portrait"
        case .calendar: return "calendar"
        case .statistics: return "chart.pie"
        case .accounts: return "creditcard"
        case .budget: return "chart.bar.doc.horizontal"
        case .savingsGoals: return "target"
        case .recurring: return "repeat"
        case .reimbursement: return "doc.text.magnifyingglass"
        case .settings: return "gearshape"
        }
    }

    func localizedTitle(using strings: SaifuStrings) -> String {
        switch self {
        case .ledger: return strings.tabLedger
        case .calendar: return strings.tabCalendar
        case .statistics: return strings.tabStats
        case .accounts: return strings.tabAssets
        case .budget: return strings.tabBudget
        case .savingsGoals: return strings.tabSavings
        case .recurring: return strings.tabRecurring
        case .reimbursement: return strings.tabReimbursement
        case .settings: return strings.tabSettings
        }
    }
}

@Observable
final class SaifuAppState {
    private let store: SaifuDataStore
    private let themeStorageKey = "saifu_theme_mode"
    private let languageStorageKey = "saifu_app_language"
    private let autoRefreshFxKey = "saifu_auto_refresh_fx"
    private let lastFxRefreshKey = "saifu_last_fx_refresh_ms"
    private let reminderEnabledKey = "saifu_daily_reminder_enabled"
    private let reminderHourKey = "saifu_daily_reminder_hour"
    private let reminderMinuteKey = "saifu_daily_reminder_minute"
    private let activeLedgerStorageKey = "saifu_active_ledger_id"

    let appLock = AppLockController()

    var selectedYearMonth: YearMonthKey = YearMonthKey.from(date: Date())
    var selectedSection: SaifuSection? = .ledger
    var showingAddSheet: Bool = false
    var addSheetInitialDate: Date = Date()
    var addSheetInitialType: TransactionType = .expense
    var addSheetPrefill: SmartCapturePrefill? = nil
    var pendingDeepLinkType: TransactionType?
    var csvTemplates: [CustomCsvMappingTemplate] = []

    var activeLedgerId: Int64 {
        didSet {
            UserDefaults.standard.set(activeLedgerId, forKey: activeLedgerStorageKey)
            syncWidgetSnapshot()
        }
    }

    var webDavConfig: WebDavConfig
    var webDavAutoSyncEnabled: Bool {
        didSet { WebDavConfigStore.saveAutoSyncEnabled(webDavAutoSyncEnabled) }
    }

    var themeMode: ThemeMode {
        didSet { UserDefaults.standard.set(themeMode.rawValue, forKey: themeStorageKey) }
    }

    var appLanguage: AppLanguage {
        didSet { UserDefaults.standard.set(appLanguage.rawValue, forKey: languageStorageKey) }
    }

    var autoRefreshExchangeRates: Bool {
        didSet { UserDefaults.standard.set(autoRefreshExchangeRates, forKey: autoRefreshFxKey) }
    }

    var lastExchangeRateRefreshEpochMs: Int64? {
        didSet {
            if let ts = lastExchangeRateRefreshEpochMs {
                UserDefaults.standard.set(ts, forKey: lastFxRefreshKey)
            } else {
                UserDefaults.standard.removeObject(forKey: lastFxRefreshKey)
            }
        }
    }

    var isRefreshingExchangeRates: Bool = false

    var dailyReminderEnabled: Bool {
        didSet {
            UserDefaults.standard.set(dailyReminderEnabled, forKey: reminderEnabledKey)
            syncDailyReminder()
        }
    }

    var dailyReminderHour: Int {
        didSet {
            UserDefaults.standard.set(dailyReminderHour, forKey: reminderHourKey)
            if dailyReminderEnabled { syncDailyReminder() }
        }
    }

    var dailyReminderMinute: Int {
        didSet {
            UserDefaults.standard.set(dailyReminderMinute, forKey: reminderMinuteKey)
            if dailyReminderEnabled { syncDailyReminder() }
        }
    }

    /// Incrementing revision forces SwiftUI views to refresh after store mutations.
    private(set) var revision: Int = 0
    private(set) var isWebDavSyncInFlight: Bool = false
    var toastMessage: String?
    var storageAlertMessage: String?

    init() {
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first
        let fileURL = docs?.appendingPathComponent("saifu_v3.json")
        self.store = SaifuDataStore(storageURL: fileURL)
        self.storageAlertMessage = self.store.loadError ?? self.store.lastPersistenceError

        let savedTheme = UserDefaults.standard.string(forKey: themeStorageKey)
        self.themeMode = savedTheme.flatMap(ThemeMode.init(rawValue:)) ?? .system
        let savedLang = UserDefaults.standard.string(forKey: languageStorageKey)
        self.appLanguage = savedLang.flatMap(AppLanguage.init(rawValue:)) ?? .system
        self.autoRefreshExchangeRates = UserDefaults.standard.bool(forKey: autoRefreshFxKey)
        self.lastExchangeRateRefreshEpochMs = UserDefaults.standard.object(forKey: lastFxRefreshKey) as? Int64
        self.dailyReminderEnabled = UserDefaults.standard.bool(forKey: reminderEnabledKey)
        let savedHour = UserDefaults.standard.object(forKey: reminderHourKey) as? Int
        self.dailyReminderHour = savedHour ?? 21
        let savedMinute = UserDefaults.standard.object(forKey: reminderMinuteKey) as? Int
        self.dailyReminderMinute = savedMinute ?? 0

        self.webDavConfig = WebDavConfigStore.loadConfig()
        self.webDavAutoSyncEnabled = WebDavConfigStore.loadAutoSyncEnabled()
        self.csvTemplates = CsvTemplateStore.load()

        let savedLedgerId = Int64(UserDefaults.standard.integer(forKey: activeLedgerStorageKey))
        let defaultId = store.snapshot.ledgers.first(where: { $0.isDefault && !$0.isArchived })?.id
            ?? store.snapshot.ledgers.first(where: { !$0.isArchived })?.id
            ?? Transaction.defaultLedgerId
        if savedLedgerId > 0, store.snapshot.ledgers.contains(where: { $0.id == savedLedgerId && !$0.isArchived }) {
            self.activeLedgerId = savedLedgerId
        } else {
            self.activeLedgerId = defaultId
        }

        // Catch up any due recurring rules & auto-post installments on launch
        let recPosted = store.processDueRecurringRules()
        let instPosted = store.processDueInstallments()
        if recPosted + instPosted > 0 {
            self.revision += 1
        }
        syncCreditCardReminders()
        syncWidgetSnapshot()
        triggerAutoExchangeRateRefreshIfNeeded()

        NotificationCenter.default.addObserver(
            forName: .saifuExternalStoreDidChange,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            self?.reloadFromExternalChange()
        }
    }

    func dismissStorageAlert() {
        storageAlertMessage = nil
    }

    func reloadFromExternalChange() {
        if store.reloadFromDisk() {
            ensureValidActiveLedger()
            afterMutation(refreshCardReminders: true)
        }
    }

    var preferredColorScheme: ColorScheme? {
        switch themeMode {
        case .system: return nil
        case .light: return .light
        case .dark: return .dark
        }
    }

    var effectiveLocale: Locale {
        SaifuStrings.locale(for: appLanguage)
    }

    var strings: SaifuStrings {
        SaifuStrings.strings(for: appLanguage)
    }

    func presentQuickAdd(
        date: Date = Date(),
        type: TransactionType = .expense,
        prefill: SmartCapturePrefill? = nil
    ) {
        addSheetInitialDate = date
        addSheetInitialType = prefill?.parsed.type ?? type
        addSheetPrefill = prefill
        showingAddSheet = true
    }

    /// Handles `saifu://quick-add?type=expense|income|transfer` URL deep links from Widgets or Shortcuts.
    func handleDeepLink(_ url: URL) {
        guard url.scheme?.lowercased() == "saifu" else { return }
        let host = url.host?.lowercased() ?? ""
        if host == "quick-add" || url.path.lowercased().contains("quick-add") {
            let comps = URLComponents(url: url, resolvingAgainstBaseURL: false)
            let typeParam = comps?.queryItems?.first(where: { $0.name == "type" })?.value?.lowercased()
            let txType: TransactionType
            switch typeParam {
            case "income": txType = .income
            case "transfer": txType = .transfer
            default: txType = .expense
            }
            if appLock.isLocked {
                pendingDeepLinkType = txType
            } else {
                presentQuickAdd(date: Date(), type: txType)
            }
        }
    }

    func consumePendingDeepLinkIfUnlocked() {
        guard !appLock.isLocked, let pending = pendingDeepLinkType else { return }
        pendingDeepLinkType = nil
        presentQuickAdd(date: Date(), type: pending)
    }

    // MARK: - Phase 3: Multi-Ledger & Multi-Currency Accessors

    var ledgers: [Ledger] {
        _ = revision
        return store.snapshot.ledgers
            .filter { !$0.isArchived }
            .sorted {
                if $0.isDefault != $1.isDefault { return $0.isDefault }
                if $0.sortOrder != $1.sortOrder { return $0.sortOrder < $1.sortOrder }
                return $0.id < $1.id
            }
    }

    var allLedgers: [Ledger] {
        _ = revision
        return store.snapshot.ledgers.sorted {
            if $0.isArchived != $1.isArchived { return !$0.isArchived }
            if $0.isDefault != $1.isDefault { return $0.isDefault }
            return $0.sortOrder < $1.sortOrder
        }
    }

    var activeLedger: Ledger {
        _ = revision
        if let found = store.snapshot.ledgers.first(where: { $0.id == activeLedgerId && !$0.isArchived }) {
            return found
        }
        return ledgers.first ?? Ledger(id: Transaction.defaultLedgerId, name: "日常账本", isDefault: true)
    }

    var baseCurrencyCode: String {
        activeLedger.baseCurrencyCode
    }

    var currencyRates: [CurrencyRate] {
        _ = revision
        return store.snapshot.currencyRates.sorted { lhs, rhs in
            if lhs.currencyCode == CurrencyConverter.defaultCurrency { return true }
            if rhs.currencyCode == CurrencyConverter.defaultCurrency { return false }
            return lhs.currencyCode < rhs.currencyCode
        }
    }

    var currencyRateMap: [String: CurrencyRate] {
        Dictionary(uniqueKeysWithValues: currencyRates.map { ($0.currencyCode.uppercased(), $0) })
    }

    func formatBaseCents(_ cents: Int64, showPlus: Bool = false) -> String {
        CurrencyConverter.formatCents(cents, currencyCode: baseCurrencyCode, rates: currencyRateMap, showPlus: showPlus)
    }

    func formatCents(_ cents: Int64, currencyCode: String, showPlus: Bool = false) -> String {
        CurrencyConverter.formatCents(cents, currencyCode: currencyCode, rates: currencyRateMap, showPlus: showPlus)
    }

    func convertToBaseCents(_ cents: Int64, fromCurrency: String) -> Int64 {
        CurrencyConverter.convertCents(
            amountCents: cents,
            fromCurrency: fromCurrency,
            toCurrency: baseCurrencyCode,
            rates: currencyRateMap
        )
    }

    func transactionCount(forLedgerId ledgerId: Int64) -> Int {
        _ = revision
        return store.snapshot.transactions.filter { $0.ledgerId == ledgerId }.count
    }

    // MARK: - Snapshot Accessors (Scoped to Active Ledger)

    var accounts: [Account] {
        _ = revision
        return store.snapshot.accounts.filter { !$0.isArchived }.sorted { $0.sortOrder < $1.sortOrder }
    }

    var allAccountsIncludingArchived: [Account] {
        _ = revision
        return store.snapshot.accounts.sorted {
            if $0.isArchived != $1.isArchived { return !$0.isArchived }
            return $0.sortOrder < $1.sortOrder
        }
    }

    var categories: [SaifuCore.Category] {
        _ = revision
        return store.snapshot.categories.filter { !$0.isArchived && $0.parentId == nil }.sorted { $0.sortOrder < $1.sortOrder }
    }

    func subCategories(for parentId: Int64) -> [SaifuCore.Category] {
        _ = revision
        return store.snapshot.categories
            .filter { !$0.isArchived && $0.parentId == parentId }
            .sorted { $0.sortOrder < $1.sortOrder }
    }

    var allCategories: [SaifuCore.Category] {
        _ = revision
        return store.snapshot.categories.filter { !$0.isArchived }
    }

    var allCategoriesIncludingArchived: [SaifuCore.Category] {
        _ = revision
        return store.snapshot.categories.sorted {
            if $0.isArchived != $1.isArchived { return !$0.isArchived }
            return $0.sortOrder < $1.sortOrder
        }
    }

    var tags: [Tag] {
        _ = revision
        return store.snapshot.tags.filter { !$0.isArchived }.sorted { $0.sortOrder < $1.sortOrder }
    }

    var allTagsIncludingArchived: [Tag] {
        _ = revision
        return store.snapshot.tags.sorted {
            if $0.isArchived != $1.isArchived { return !$0.isArchived }
            return $0.sortOrder < $1.sortOrder
        }
    }

    /// All transactions across every ledger (used for global dedup during CSV bill import).
    var allTransactions: [SaifuCore.Transaction] {
        _ = revision
        return store.snapshot.transactions
    }

    /// Transactions isolated to the currently active ledger.
    var transactions: [SaifuCore.Transaction] {
        _ = revision
        let currentId = activeLedger.id
        return store.snapshot.transactions.filter { $0.ledgerId == currentId }
    }

    /// Budgets isolated to the currently active ledger.
    var budgets: [Budget] {
        _ = revision
        let currentId = activeLedger.id
        return store.snapshot.budgets.filter { $0.ledgerId == currentId }
    }

    var recurringRules: [RecurringRule] {
        _ = revision
        let currentId = activeLedger.id
        return store.snapshot.recurringRules
            .filter { $0.ledgerId == currentId }
            .sorted { $0.id > $1.id }
    }

    var installmentPlans: [InstallmentPlan] {
        _ = revision
        let currentId = activeLedger.id
        return store.snapshot.installmentPlans
            .filter { $0.ledgerId == currentId }
            .sorted {
                if $0.status != $1.status { return $0.status == .active }
                return $0.id > $1.id
            }
    }

    var budgetStartDay: Int {
        _ = revision
        return store.snapshot.budgetStartDay
    }

    // MARK: - Derived Data (Multi-Currency Aware)

    var netWorthSummary: NetWorthSummary {
        BalanceDeltaCalculator.computeNetWorth(
            accounts: accounts,
            rates: currencyRateMap,
            baseCurrencyCode: baseCurrencyCode
        )
    }

    var creditCardStatuses: [CreditCardStatus] {
        accounts
            .filter { $0.type == .creditCard }
            .map { CreditCardCalculator.computeStatus(account: $0) }
    }

    var installmentSummary: InstallmentSummary {
        let accountsById = Dictionary(uniqueKeysWithValues: store.snapshot.accounts.map { ($0.id, $0) })
        return InstallmentCalculator.summarize(
            installmentPlans,
            accountsById: accountsById,
            rates: currencyRateMap,
            baseCurrencyCode: baseCurrencyCode
        )
    }

    var reimbursementSummary: ReimbursementSummary {
        LedgerAnalytics.summarizeReimbursements(
            transactions,
            baseCurrencyCode: baseCurrencyCode,
            rates: currencyRateMap
        )
    }

    func transactions(in yearMonth: YearMonthKey) -> [SaifuCore.Transaction] {
        let cal = Calendar.current
        let start = yearMonth.date(day: 1, calendar: cal)
        let nextMonth = yearMonth.addingMonths(1).date(day: 1, calendar: cal)
        let startMs = Int64(start.timeIntervalSince1970 * 1000)
        let endMs = Int64(nextMonth.timeIntervalSince1970 * 1000)
        return transactions.filter { $0.occurredAtEpochMs >= startMs && $0.occurredAtEpochMs < endMs }
    }

    func transactions(inYear year: Int) -> [SaifuCore.Transaction] {
        let cal = Calendar.current
        let start = YearMonthKey(year: year, month: 1).date(day: 1, calendar: cal)
        let end = YearMonthKey(year: year + 1, month: 1).date(day: 1, calendar: cal)
        let startMs = Int64(start.timeIntervalSince1970 * 1000)
        let endMs = Int64(end.timeIntervalSince1970 * 1000)
        return transactions.filter { $0.occurredAtEpochMs >= startMs && $0.occurredAtEpochMs < endMs }
    }

    func transactions(inYear year: Int, quarter: Int) -> [SaifuCore.Transaction] {
        let cal = Calendar.current
        let safeQ = min(max(quarter, 1), 4)
        let startMonth = (safeQ - 1) * 3 + 1
        let start = YearMonthKey(year: year, month: startMonth).date(day: 1, calendar: cal)
        let endYm = YearMonthKey(year: year, month: startMonth).addingMonths(3)
        let end = endYm.date(day: 1, calendar: cal)
        let startMs = Int64(start.timeIntervalSince1970 * 1000)
        let endMs = Int64(end.timeIntervalSince1970 * 1000)
        return transactions.filter { $0.occurredAtEpochMs >= startMs && $0.occurredAtEpochMs < endMs }
    }

    func transactions(from startDate: Date, to endDateInclusive: Date) -> [SaifuCore.Transaction] {
        let cal = Calendar.current
        let s0 = cal.startOfDay(for: min(startDate, endDateInclusive))
        let e0 = cal.startOfDay(for: max(startDate, endDateInclusive))
        let endExclusive = cal.date(byAdding: .day, value: 1, to: e0) ?? e0
        let startMs = Int64(s0.timeIntervalSince1970 * 1000)
        let endMs = Int64(endExclusive.timeIntervalSince1970 * 1000)
        return transactions.filter { $0.occurredAtEpochMs >= startMs && $0.occurredAtEpochMs < endMs }
    }

    func dayGroups(for yearMonth: YearMonthKey) -> [DayTransactionGroup] {
        let txs = transactions(in: yearMonth)
        let details = LedgerAnalytics.toDetails(
            transactions: txs,
            categories: store.snapshot.categories,
            accounts: store.snapshot.accounts,
            tags: store.snapshot.tags,
            allTransactionsForLinking: transactions
        )
        return LedgerAnalytics.groupByDay(
            details: details,
            baseCurrencyCode: baseCurrencyCode,
            rates: currencyRateMap
        )
    }

    func monthlySummary(for yearMonth: YearMonthKey) -> LedgerSummary {
        LedgerAnalytics.summarize(
            transactions(in: yearMonth),
            baseCurrencyCode: baseCurrencyCode,
            rates: currencyRateMap
        )
    }

    func dailySummaries(for yearMonth: YearMonthKey) -> [Date: DailySummary] {
        LedgerAnalytics.dailySummaries(
            transactions: transactions(in: yearMonth),
            baseCurrencyCode: baseCurrencyCode,
            rates: currencyRateMap
        )
    }

    func allDetails() -> [TransactionDetail] {
        LedgerAnalytics.toDetails(
            transactions: transactions,
            categories: store.snapshot.categories,
            accounts: store.snapshot.accounts,
            tags: store.snapshot.tags,
            allTransactionsForLinking: transactions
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
            categories: store.snapshot.categories,
            baseCurrencyCode: baseCurrencyCode,
            rates: currencyRateMap
        )
    }

    // MARK: - Phase 1 & Phase 2 Mutations

    func saveTransaction(_ tx: SaifuCore.Transaction) throws {
        var prepared = tx
        if prepared.id <= 0 {
            prepared.ledgerId = activeLedger.id
        }
        if prepared.id > 0 {
            try store.updateTransaction(prepared)
        } else {
            try store.addTransaction(prepared)
        }
        afterMutation(refreshCardReminders: true)
    }

    func deleteTransaction(id: Int64) {
        try? store.deleteTransaction(id: id)
        afterMutation(refreshCardReminders: true)
    }

    func saveAccount(_ account: Account) {
        store.upsertAccount(account)
        afterMutation(refreshCardReminders: true)
    }

    func updateBudgetStartDay(_ day: Int) {
        store.setBudgetStartDay(day)
        afterMutation()
    }

    func saveBudget(yearMonth: String, categoryId: Int64?, limitCents: Int64) {
        store.upsertBudget(
            yearMonth: yearMonth,
            categoryId: categoryId,
            limitCents: limitCents,
            ledgerId: activeLedger.id
        )
        afterMutation()
    }

    // Categories & Tags
    @discardableResult
    func saveCategory(_ category: SaifuCore.Category) -> SaifuCore.Category {
        let saved = store.upsertCategory(category)
        afterMutation()
        return saved
    }

    func archiveCategory(id: Int64) {
        store.archiveCategory(id: id)
        afterMutation()
    }

    @discardableResult
    func saveTag(_ tag: Tag) -> Tag {
        let saved = store.upsertTag(tag)
        afterMutation()
        return saved
    }

    func archiveTag(id: Int64) {
        store.archiveTag(id: id)
        afterMutation()
    }

    // Refunds & Reimbursements
    func recordRefund(
        originalExpenseId: Int64,
        amountCents: Int64,
        accountId: Int64,
        date: Date,
        note: String
    ) throws {
        _ = try store.recordRefund(
            originalExpenseId: originalExpenseId,
            amountCents: amountCents,
            accountId: accountId,
            occurredAtEpochMs: Int64(date.timeIntervalSince1970 * 1000),
            note: note
        )
        afterMutation(refreshCardReminders: true)
    }

    @discardableResult
    func reimburseExpenses(expenseIds: [Int64], receiveAccountId: Int64, note: String = "报销入账") throws -> Int {
        let count = try store.reimburseExpenses(
            expenseIds: expenseIds,
            receiveAccountId: receiveAccountId,
            note: note
        )
        afterMutation(refreshCardReminders: true)
        return count
    }

    // Recurring Rules
    func saveRecurringRule(_ rule: RecurringRule) throws {
        var prepared = rule
        if prepared.id <= 0 {
            prepared.ledgerId = activeLedger.id
        }
        _ = try store.upsertRecurringRule(prepared)
        afterMutation()
    }

    func deleteRecurringRule(id: Int64) {
        store.deleteRecurringRule(id: id)
        afterMutation()
    }

    func runRecurringRuleNow(id: Int64) throws {
        _ = try store.executeRecurringRuleNow(ruleId: id)
        afterMutation(refreshCardReminders: true)
    }

    // Installment Plans
    func saveInstallmentPlan(_ plan: InstallmentPlan) throws {
        var prepared = plan
        if prepared.id <= 0 {
            prepared.ledgerId = activeLedger.id
        }
        _ = try store.upsertInstallmentPlan(prepared)
        afterMutation()
    }

    func postNextInstallmentPeriod(planId: Int64) throws {
        _ = try store.postNextInstallmentPeriod(planId: planId)
        afterMutation(refreshCardReminders: true)
    }

    func settleInstallmentEarly(planId: Int64) throws {
        _ = try store.settleInstallmentEarly(planId: planId)
        afterMutation(refreshCardReminders: true)
    }

    func cancelInstallmentPlan(planId: Int64) {
        store.cancelInstallmentPlan(planId: planId)
        afterMutation()
    }

    func deleteInstallmentPlan(planId: Int64) {
        store.deleteInstallmentPlan(planId: planId)
        afterMutation()
    }

    // MARK: - Phase 3 Mutations: Ledgers, Currencies, Bill Import, WebDAV

    func switchLedger(id: Int64) {
        guard store.snapshot.ledgers.contains(where: { $0.id == id && !$0.isArchived }) else { return }
        activeLedgerId = id
        revision += 1
        syncWidgetSnapshot()
    }

    @discardableResult
    func saveLedger(_ ledger: Ledger) throws -> Ledger {
        let saved = try store.upsertLedger(ledger)
        ensureValidActiveLedger()
        afterMutation()
        return saved
    }

    func archiveLedger(id: Int64) throws {
        try store.archiveLedger(id: id)
        ensureValidActiveLedger()
        afterMutation()
    }

    func unarchiveLedger(id: Int64) {
        store.unarchiveLedger(id: id)
        afterMutation()
    }

    func setDefaultLedger(id: Int64) {
        store.setDefaultLedger(id: id)
        afterMutation()
    }

    @discardableResult
    func saveCurrencyRate(_ rate: CurrencyRate) throws -> CurrencyRate {
        let saved = try store.upsertCurrencyRate(rate)
        afterMutation()
        return saved
    }

    func deleteCurrencyRate(code: String) throws {
        try store.deleteCurrencyRate(code: code)
        afterMutation()
    }

    func resetDefaultCurrencyRates() {
        store.resetDefaultCurrencyRates()
        afterMutation()
    }

    // MARK: - Phase 5: Online Live Exchange Rate Refresh

    @MainActor
    @discardableResult
    func refreshOnlineExchangeRates() async throws -> ExchangeRateRefreshResult {
        isRefreshingExchangeRates = true
        defer { isRefreshingExchangeRates = false }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let result = try await ExchangeRateSyncClient.fetchAndMerge(
            existingRates: store.snapshot.currencyRates,
            nowEpochMs: nowMs
        )
        store.upsertCurrencyRatesBatch(result.mergedRates)
        lastExchangeRateRefreshEpochMs = result.refreshedAtEpochMs
        afterMutation()
        return result
    }

    func triggerAutoExchangeRateRefreshIfNeeded() {
        guard autoRefreshExchangeRates, !isRefreshingExchangeRates else { return }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let twentyFourHoursMs: Int64 = 24 * 60 * 60 * 1000
        if let last = lastExchangeRateRefreshEpochMs, (nowMs - last) < twentyFourHoursMs {
            return
        }
        Task {
            _ = try? await refreshOnlineExchangeRates()
        }
    }

    // MARK: - Phase 5: Savings Goals & Wishlist

    var savingsGoals: [SavingsGoal] {
        _ = revision
        let currentId = activeLedger.id
        return store.snapshot.savingsGoals
            .filter { $0.ledgerId == currentId }
            .sorted { lhs, rhs in
                if lhs.status != rhs.status {
                    let order: (SavingsGoalStatus) -> Int = { s in
                        switch s {
                        case .active: return 0
                        case .completed: return 1
                        case .archived: return 2
                        }
                    }
                    return order(lhs.status) < order(rhs.status)
                }
                return lhs.id > rhs.id
            }
    }

    var savingsGoalProgressList: [SavingsGoalProgress] {
        _ = revision
        let accountsById = Dictionary(uniqueKeysWithValues: store.snapshot.accounts.map { ($0.id, $0) })
        let contributions = store.snapshot.savingsContributions
        let rates = currencyRateMap
        return savingsGoals.map { goal in
            SavingsGoalCalculator.computeProgress(
                goal: goal,
                accountsById: accountsById,
                contributions: contributions,
                rates: rates
            )
        }
    }

    var savingsGoalsSummary: SavingsGoalsSummary {
        SavingsGoalCalculator.computeSummary(
            progressList: savingsGoalProgressList,
            rates: currencyRateMap,
            baseCurrencyCode: baseCurrencyCode
        )
    }

    func contributions(forGoalId goalId: Int64) -> [SavingsContribution] {
        _ = revision
        return SavingsGoalCalculator.recentContributionsForGoal(
            goalId: goalId,
            contributions: store.snapshot.savingsContributions
        )
    }

    @discardableResult
    func saveSavingsGoal(_ goal: SavingsGoal) throws -> SavingsGoal {
        var prepared = goal
        if prepared.id <= 0 {
            prepared.ledgerId = activeLedger.id
        }
        let saved = try store.upsertSavingsGoal(prepared)
        afterMutation()
        return saved
    }

    func deleteSavingsGoal(id: Int64) {
        store.deleteSavingsGoal(id: id)
        afterMutation()
    }

    @discardableResult
    func recordSavingsContribution(
        goalId: Int64,
        amountCents: Int64,
        note: String,
        date: Date = Date()
    ) throws -> SavingsContribution {
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let occurredMs = Int64(date.timeIntervalSince1970 * 1000)
        let item = SavingsContribution(
            goalId: goalId,
            amountCents: amountCents,
            occurredAtEpochMs: occurredMs,
            note: note.trimmingCharacters(in: .whitespacesAndNewlines),
            createdAtEpochMs: nowMs,
            updatedAtEpochMs: nowMs
        )
        let created = try store.addSavingsContribution(item)
        afterMutation()
        return created
    }

    func deleteSavingsContribution(id: Int64) {
        store.deleteSavingsContribution(id: id)
        afterMutation()
    }

    func setSavingsGoalStatus(goalId: Int64, status: SavingsGoalStatus) throws {
        guard var goal = store.snapshot.savingsGoals.first(where: { $0.id == goalId }) else {
            throw SaifuStoreError.validationFailed("未找到对应存钱目标")
        }
        goal.status = status
        _ = try store.upsertSavingsGoal(goal)
        afterMutation()
    }

    // MARK: - Phase 5: Shared Ledgers, Members & AA Splits

    func ledger(byId id: Int64) -> Ledger? {
        _ = revision
        return store.snapshot.ledgers.first(where: { $0.id == id })
    }

    func allMembers(forLedgerId ledgerId: Int64) -> [LedgerMember] {
        _ = revision
        return store.snapshot.ledgerMembers
            .filter { $0.ledgerId == ledgerId }
            .sorted { lhs, rhs in
                if lhs.isArchived != rhs.isArchived { return !lhs.isArchived }
                if lhs.isOwner != rhs.isOwner { return lhs.isOwner }
                return lhs.id < rhs.id
            }
    }

    func activeMembers(forLedgerId ledgerId: Int64) -> [LedgerMember] {
        allMembers(forLedgerId: ledgerId).filter { !$0.isArchived }
    }

    func memberBalances(forLedgerId ledgerId: Int64) -> [MemberBalance] {
        _ = revision
        guard let ledger = store.snapshot.ledgers.first(where: { $0.id == ledgerId }) else { return [] }
        return SharedLedgerCalculator.computeMemberBalances(
            ledger: ledger,
            members: store.snapshot.ledgerMembers,
            transactions: store.snapshot.transactions,
            rates: currencyRateMap
        )
    }

    func settlementTransfers(forLedgerId ledgerId: Int64) -> [SettlementTransfer] {
        guard let ledger = store.snapshot.ledgers.first(where: { $0.id == ledgerId }) else { return [] }
        let balances = memberBalances(forLedgerId: ledgerId)
        return SharedLedgerCalculator.computeMinimalSettlements(
            balances: balances,
            currencyCode: ledger.baseCurrencyCode
        )
    }

    func sharedExpenseStats(forLedgerId ledgerId: Int64) -> (count: Int, totalBaseCents: Int64) {
        _ = revision
        guard let ledger = store.snapshot.ledgers.first(where: { $0.id == ledgerId }) else { return (0, 0) }
        let sharedTxs = store.snapshot.transactions.filter {
            $0.ledgerId == ledgerId && $0.type == .expense && $0.paidByMemberId != nil
        }
        let rates = currencyRateMap
        let total = sharedTxs.reduce(Int64(0)) { acc, tx in
            acc + CurrencyConverter.convertCents(
                amountCents: tx.amountCents,
                fromCurrency: tx.currencyCode,
                toCurrency: ledger.baseCurrencyCode,
                rates: rates
            )
        }
        return (sharedTxs.count, total)
    }

    @discardableResult
    func saveLedgerMember(_ member: LedgerMember) throws -> LedgerMember {
        let saved = try store.upsertLedgerMember(member)
        afterMutation()
        return saved
    }

    func archiveLedgerMember(id: Int64, archived: Bool) {
        store.archiveLedgerMember(id: id, archived: archived)
        afterMutation()
    }

    func deleteLedgerMember(id: Int64) {
        store.deleteLedgerMember(id: id)
        afterMutation()
    }

    func updateSharedLedgerSettings(ledgerId: Int64, isShared: Bool, roomCode: String?) throws {
        guard var ledger = store.snapshot.ledgers.first(where: { $0.id == ledgerId }) else {
            throw SaifuStoreError.validationFailed("未找到账本 #\(ledgerId)")
        }
        let trimmed = roomCode?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let resolvedCode: String?
        if isShared {
            if !trimmed.isEmpty {
                resolvedCode = WebDavSyncClient.sanitizeRoomCode(trimmed)
            } else {
                let suffix = String(format: "%04d", Int(Date().timeIntervalSince1970) % 10_000)
                resolvedCode = "family-\(ledger.id)-\(suffix)"
            }
        } else {
            resolvedCode = nil
        }
        ledger.isShared = isShared
        ledger.sharedRoomCode = resolvedCode
        _ = try store.upsertLedger(ledger)
        afterMutation()
    }

    func recordSettlementTransfer(
        ledgerId: Int64,
        transfer: SettlementTransfer,
        fromAccountId: Int64? = nil,
        toAccountId: Int64? = nil
    ) throws {
        let activeAccounts = accounts
        guard let anchorAccount = activeAccounts.first else {
            throw SaifuStoreError.validationFailed("请先在资产页创建至少一个账户")
        }
        // Default one-tap AA settlement uses the same anchor account for source & destination:
        // BalanceDeltaCalculator allows same-account transfers when paidByMemberId + splits are set,
        // ensuring zero personal account balance distortion while settling member balances accurately.
        let sourceId = fromAccountId ?? anchorAccount.id
        let destId = toAccountId ?? sourceId
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let tx = SaifuCore.Transaction(
            ledgerId: ledgerId,
            type: .transfer,
            amountCents: transfer.amountCents,
            currencyCode: transfer.currencyCode,
            categoryId: nil,
            accountId: sourceId,
            toAccountId: destId,
            occurredAtEpochMs: nowMs,
            note: "成员结算：\(transfer.fromMember.name) → \(transfer.toMember.name)",
            createdAtEpochMs: nowMs,
            updatedAtEpochMs: nowMs,
            paidByMemberId: transfer.fromMember.id,
            splitMethod: .exact,
            splits: [TransactionSplit(memberId: transfer.toMember.id, amountCents: transfer.amountCents)]
        )
        _ = try store.addTransaction(tx)
        afterMutation(refreshCardReminders: true)
    }

    @MainActor
    func syncSharedLedgerRoom(ledgerId: Int64) async throws -> String {
        guard !isWebDavSyncInFlight else {
            throw WebDavSyncError.networkError("云同步正在进行中，请稍候再试")
        }
        guard let ledger = store.snapshot.ledgers.first(where: { $0.id == ledgerId }) else {
            throw SaifuStoreError.validationFailed("未找到共享账本")
        }
        isWebDavSyncInFlight = true
        defer { isWebDavSyncInFlight = false }
        let fallbackSnapshot = store.snapshot
        let report = try await WebDavSyncClient.syncSharedLedgerRoom(
            config: webDavConfig,
            ledger: ledger,
            latestLocalFullSnapshot: { [weak self] in
                self?.store.snapshot ?? fallbackSnapshot
            }
        )
        if !report.remoteCreatedFresh {
            store.applyMergedSnapshot(report.mergedFullSnapshot)
            ensureValidActiveLedger()
            afterMutation(refreshCardReminders: true)
        }
        return report.displayMessage
    }

    @discardableResult
    func importBillItems(
        _ items: [ImportedBillItem],
        accountId: Int64,
        categoryOverrides: [String: Int64] = [:]
    ) throws -> Int {
        let count = try store.importBillItems(
            items,
            accountId: accountId,
            ledgerId: activeLedger.id,
            categoryOverrides: categoryOverrides
        )
        afterMutation(refreshCardReminders: true)
        return count
    }

    // MARK: - Phase 4.2: Custom CSV Mapping Templates & Smart Capture Quick Save

    func saveCsvTemplate(_ template: CustomCsvMappingTemplate) {
        csvTemplates = CsvTemplateStore.upsert(template)
    }

    func deleteCsvTemplate(id: String) {
        csvTemplates = CsvTemplateStore.delete(id: id)
    }

    /// Saves a parsed voice / NLP / OCR transaction into the active ledger,
    /// preserving currency, date, transfer destination, #tags, attachment, and optional installment plan.
    @discardableResult
    func quickSaveParsed(
        _ parsed: QuickParsedTransaction,
        overrideAmountCents: Int64? = nil,
        attachmentPath: String? = nil,
        createInstallmentPlan: Bool = false
    ) throws -> String {
        let amountCents = overrideAmountCents ?? parsed.amountCents
        guard amountCents > 0 else {
            throw SaifuStoreError.validationFailed("金额必须大于 0")
        }
        guard let primaryAccount = accounts.first(where: { $0.id == parsed.suggestedAccountId }) ?? accounts.first else {
            throw SaifuStoreError.validationFailed("请先在资产页创建一个账户")
        }

        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let occurredMs = parsed.occurredAtEpochMs ?? nowMs
        let currency = parsed.currencyCode.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? primaryAccount.currencyCode
            : parsed.currencyCode.uppercased()

        // Resolve existing tag IDs and auto-create any new #hashtag labels
        var resolvedTagIds = Set(parsed.suggestedTagIds)
        for tagName in parsed.suggestedTagNames {
            let trimmed = tagName.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty else { continue }
            if let existing = tags.first(where: { $0.name.caseInsensitiveCompare(trimmed) == .orderedSame }) {
                resolvedTagIds.insert(existing.id)
            } else {
                let created = store.upsertTag(Tag(name: trimmed, colorHex: "#0D7A6F"))
                resolvedTagIds.insert(created.id)
            }
        }

        // Optional installment plan creation for phrases like "买电脑 6000 分12期"
        if createInstallmentPlan,
           let periods = parsed.installmentPeriods,
           periods >= 2,
           parsed.type == .expense {
            let startDate = CalendarDate.from(date: Date(timeIntervalSince1970: Double(occurredMs) / 1000.0))
            let firstDue = InstallmentCalculator.dueDateForPeriod(startDateIso: startDate.isoString, periodNumber: 1)
            let fallbackCatId = parsed.suggestedCategoryId
                ?? categories.first(where: { $0.type == .expense })?.id
                ?? 1
            let plan = InstallmentPlan(
                ledgerId: activeLedger.id,
                name: parsed.note.isEmpty ? "分期消费" : parsed.note,
                accountId: primaryAccount.id,
                categoryId: fallbackCatId,
                totalPrincipalCents: amountCents,
                totalPeriods: periods,
                completedPeriods: 0,
                feePerPeriodCents: parsed.installmentFeePerPeriodCents,
                startDateIso: startDate.isoString,
                nextDueDateIso: firstDue.isoString,
                autoPost: true,
                status: .active,
                note: parsed.sourceLabel
            )
            _ = try store.upsertInstallmentPlan(plan)
            afterMutation(refreshCardReminders: true)
            let formatted = formatCents(amountCents, currencyCode: currency)
            let msg = "已创建 \(periods) 期分期计划「\(plan.name)」（总本金 \(formatted)）"
            toastMessage = msg
            return msg
        }

        // Standalone quick-capture refunds without an original expense ID are recorded as income (1:1 with Android)
        let effectiveType: TransactionType = (parsed.type == .refund) ? .income : parsed.type

        let toAccountId: Int64?
        if effectiveType == .transfer {
            let dest = accounts.first(where: { $0.id == parsed.suggestedToAccountId && $0.id != primaryAccount.id })
                ?? accounts.first(where: { $0.id != primaryAccount.id })
            guard let dest else {
                throw SaifuStoreError.validationFailed("转账需要至少两个不同账户")
            }
            toAccountId = dest.id
        } else {
            toAccountId = nil
        }

        let resolvedCategoryId: Int64?
        if effectiveType == .transfer {
            resolvedCategoryId = nil
        } else {
            let targetCatType: CategoryType = (effectiveType == .income) ? .income : .expense
            if let suggestedId = parsed.suggestedCategoryId,
               allCategories.contains(where: { $0.id == suggestedId && $0.type == targetCatType }) {
                resolvedCategoryId = suggestedId
            } else {
                resolvedCategoryId = categories.first(where: { $0.type == targetCatType })?.id
                    ?? allCategories.first(where: { $0.type == targetCatType })?.id
            }
        }

        let attachments = attachmentPath.map { [$0] } ?? []
        let tx = SaifuCore.Transaction(
            ledgerId: activeLedger.id,
            type: effectiveType,
            amountCents: amountCents,
            currencyCode: currency,
            categoryId: resolvedCategoryId,
            accountId: primaryAccount.id,
            toAccountId: toAccountId,
            occurredAtEpochMs: occurredMs,
            note: parsed.note,
            createdAtEpochMs: nowMs,
            updatedAtEpochMs: nowMs,
            tagIds: Array(resolvedTagIds).sorted(),
            attachmentPaths: attachments,
            externalId: parsed.dedupKey
        )
        _ = try store.addTransaction(tx)
        afterMutation(refreshCardReminders: true)

        let formatted = formatCents(amountCents, currencyCode: currency)
        let msg = "已入账 \(formatted)（\(parsed.note)）"
        toastMessage = msg
        return msg
    }

    func saveWebDavConfig(_ config: WebDavConfig) {
        webDavConfig = config
        WebDavConfigStore.saveConfig(config)
    }

    func testWebDavConnection(_ config: WebDavConfig) async throws -> String {
        saveWebDavConfig(config)
        return try await WebDavSyncClient.testConnection(config: config)
    }

    @MainActor
    func syncWebDavIncremental(_ config: WebDavConfig) async throws -> String {
        guard !isWebDavSyncInFlight else {
            throw WebDavSyncError.networkError("云同步正在进行中，请稍候再试")
        }
        saveWebDavConfig(config)
        isWebDavSyncInFlight = true
        defer { isWebDavSyncInFlight = false }
        let fallbackSnapshot = store.snapshot
        let report = try await WebDavSyncClient.syncIncremental(
            config: config,
            latestLocalSnapshot: { [weak self] in
                self?.store.snapshot ?? fallbackSnapshot
            }
        )
        store.applyMergedSnapshot(report.mergedSnapshot)
        ensureValidActiveLedger()
        afterMutation(refreshCardReminders: true)
        var updated = config
        updated.lastSyncEpochMs = Int64(Date().timeIntervalSince1970 * 1000)
        saveWebDavConfig(updated)
        return report.displayMessage
    }

    @MainActor
    func uploadBackupToWebDav(_ config: WebDavConfig) async throws -> String {
        guard !isWebDavSyncInFlight else {
            throw WebDavSyncError.networkError("云同步正在进行中，请稍候再试")
        }
        saveWebDavConfig(config)
        isWebDavSyncInFlight = true
        defer { isWebDavSyncInFlight = false }
        let msg = try await WebDavSyncClient.uploadBackupJson(
            config: config,
            snapshot: store.snapshot
        )
        var updated = config
        updated.lastSyncEpochMs = Int64(Date().timeIntervalSince1970 * 1000)
        saveWebDavConfig(updated)
        return msg
    }

    @MainActor
    func downloadAndRestoreFromWebDav(_ config: WebDavConfig) async throws -> String {
        guard !isWebDavSyncInFlight else {
            throw WebDavSyncError.networkError("云同步正在进行中，请稍候再试")
        }
        saveWebDavConfig(config)
        isWebDavSyncInFlight = true
        defer { isWebDavSyncInFlight = false }
        let (remoteSnapshot, downloadedAttachments) = try await WebDavSyncClient.downloadBackupSnapshot(config: config)
        store.applyMergedSnapshot(remoteSnapshot)
        ensureValidActiveLedger()
        afterMutation(refreshCardReminders: true)
        var updated = config
        updated.lastSyncEpochMs = Int64(Date().timeIntervalSince1970 * 1000)
        saveWebDavConfig(updated)
        let attSuffix = downloadedAttachments > 0 ? "，同步下载图片 \(downloadedAttachments) 张" : ""
        return "已从云端覆盖恢复数据（\(store.snapshot.transactions.count) 笔账单\(attSuffix)）"
    }

    @MainActor
    func triggerAutoWebDavSyncIfNeeded() {
        guard webDavAutoSyncEnabled,
              webDavConfig.isConfigured,
              !isWebDavSyncInFlight,
              !store.isPersistenceSuspendedDueToLoadError else {
            return
        }
        if webDavConfig.e2eeEnabled && !webDavConfig.isE2eeReady {
            return
        }
        let config = webDavConfig
        isWebDavSyncInFlight = true

        #if os(iOS)
        var bgTaskId: UIBackgroundTaskIdentifier = .invalid
        bgTaskId = UIApplication.shared.beginBackgroundTask(withName: "SaifuWebDavAutoSync") {
            if bgTaskId != .invalid {
                UIApplication.shared.endBackgroundTask(bgTaskId)
                bgTaskId = .invalid
            }
        }
        #endif

        Task { @MainActor [weak self] in
            defer {
                self?.isWebDavSyncInFlight = false
                #if os(iOS)
                if bgTaskId != .invalid {
                    UIApplication.shared.endBackgroundTask(bgTaskId)
                    bgTaskId = .invalid
                }
                #endif
            }
            guard let self else { return }
            let fallbackSnapshot = self.store.snapshot
            if let report = try? await WebDavSyncClient.syncIncremental(
                config: config,
                latestLocalSnapshot: { [weak self] in
                    self?.store.snapshot ?? fallbackSnapshot
                }
            ) {
                self.store.applyMergedSnapshot(report.mergedSnapshot)
                self.ensureValidActiveLedger()
                self.afterMutation(refreshCardReminders: true)
                var updated = self.webDavConfig
                updated.lastSyncEpochMs = Int64(Date().timeIntervalSince1970 * 1000)
                self.saveWebDavConfig(updated)
            }
        }
    }

    // MARK: - Backup & Demo Data

    func loadDemoData() {
        store.loadDemoData()
        ensureValidActiveLedger()
        afterMutation(refreshCardReminders: true)
        toastMessage = "已加载演示账单数据"
    }

    func exportJsonBackup(passphrase: String? = nil) throws -> String {
        try store.exportJson(passphrase: passphrase)
    }

    func isEncryptedBackupPayload(_ rawJson: String) -> Bool {
        SnapshotCryptoCodec.isEncryptedEnvelope(rawJson)
    }

    func restoreJsonBackup(_ rawJson: String, passphrase: String? = nil) throws {
        try store.restoreFromJson(rawJson, passphrase: passphrase)
        ensureValidActiveLedger()
        afterMutation(refreshCardReminders: true)
        toastMessage = "备份恢复成功"
    }

    func exportCsv() -> String {
        store.exportCsv()
    }

    // MARK: - Internal Sync Helpers

    private func ensureValidActiveLedger() {
        if !store.snapshot.ledgers.contains(where: { $0.id == activeLedgerId && !$0.isArchived }) {
            let fallback = store.snapshot.ledgers.first(where: { $0.isDefault && !$0.isArchived })?.id
                ?? store.snapshot.ledgers.first(where: { !$0.isArchived })?.id
                ?? Transaction.defaultLedgerId
            activeLedgerId = fallback
        }
    }

    private func afterMutation(refreshCardReminders: Bool = false) {
        revision += 1
        if let err = store.lastPersistenceError {
            storageAlertMessage = err
        }
        if refreshCardReminders {
            syncCreditCardReminders()
        }
        syncWidgetSnapshot()
    }

    func syncWidgetSnapshot() {
        let nowYM = YearMonthKey.from(date: Date())
        let summary = monthlySummary(for: nowYM)
        let reimb = reimbursementSummary
        let ledger = activeLedger
        let sym = CurrencyConverter.symbol(for: ledger.baseCurrencyCode, rates: currencyRateMap)
        let snap = WidgetLedgerSnapshot(
            ledgerName: ledger.name,
            baseCurrencyCode: ledger.baseCurrencyCode,
            currencySymbol: sym,
            monthTitle: nowYM.displayTitle,
            monthlyExpenseCents: summary.totalExpenseCents,
            monthlyIncomeCents: summary.totalIncomeCents,
            monthlyBalanceCents: summary.balanceCents,
            pendingReimbursementCount: reimb.pendingCount,
            updatedAtEpochMs: Int64(Date().timeIntervalSince1970 * 1000)
        )
        WidgetSnapshotBridge.write(snap)
    }

    // MARK: - Notifications Sync

    private func syncDailyReminder() {
        let enabled = dailyReminderEnabled
        let hour = dailyReminderHour
        let minute = dailyReminderMinute
        Task {
            _ = await NotificationManager.scheduleDailyReminder(enabled: enabled, hour: hour, minute: minute)
        }
    }

    private func syncCreditCardReminders() {
        let statuses = creditCardStatuses
        let rates = currencyRateMap
        Task {
            await NotificationManager.scheduleCreditCardReminders(statuses: statuses, rates: rates)
        }
    }
}
