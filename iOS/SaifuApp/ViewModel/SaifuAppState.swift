import Foundation
import SwiftUI
import Observation
import SaifuCore

enum SaifuSection: String, CaseIterable, Identifiable, Hashable {
    case ledger = "明细"
    case calendar = "日历"
    case statistics = "统计"
    case accounts = "资产"
    case budget = "预算"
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
        case .recurring: return "repeat"
        case .reimbursement: return "doc.text.magnifyingglass"
        case .settings: return "gearshape"
        }
    }
}

@Observable
final class SaifuAppState {
    private let store: SaifuDataStore
    private let themeStorageKey = "saifu_theme_mode"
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
    var toastMessage: String?

    init() {
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first
        let fileURL = docs?.appendingPathComponent("saifu_v3.json")
        self.store = SaifuDataStore(storageURL: fileURL)

        let savedTheme = UserDefaults.standard.string(forKey: themeStorageKey)
        self.themeMode = savedTheme.flatMap(ThemeMode.init(rawValue:)) ?? .system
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

        NotificationCenter.default.addObserver(
            forName: .saifuExternalStoreDidChange,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            self?.reloadFromExternalChange()
        }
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

    var tags: [Tag] {
        _ = revision
        return store.snapshot.tags.filter { !$0.isArchived }.sorted { $0.sortOrder < $1.sortOrder }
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
        InstallmentCalculator.summarize(installmentPlans)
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

        let toAccountId: Int64?
        if parsed.type == .transfer {
            let dest = accounts.first(where: { $0.id == parsed.suggestedToAccountId && $0.id != primaryAccount.id })
                ?? accounts.first(where: { $0.id != primaryAccount.id })
            guard let dest else {
                throw SaifuStoreError.validationFailed("转账需要至少两个不同账户")
            }
            toAccountId = dest.id
        } else {
            toAccountId = nil
        }

        let attachments = attachmentPath.map { [$0] } ?? []
        let tx = SaifuCore.Transaction(
            ledgerId: activeLedger.id,
            type: parsed.type,
            amountCents: amountCents,
            currencyCode: currency,
            categoryId: parsed.type == .transfer ? nil : parsed.suggestedCategoryId,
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
        saveWebDavConfig(config)
        let report = try await WebDavSyncClient.syncIncremental(
            config: config,
            localSnapshot: store.snapshot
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
        saveWebDavConfig(config)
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
        saveWebDavConfig(config)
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

    func triggerAutoWebDavSyncIfNeeded() {
        guard webDavAutoSyncEnabled, webDavConfig.isConfigured else { return }
        let config = webDavConfig
        let localSnapshot = store.snapshot
        Task {
            if let report = try? await WebDavSyncClient.syncIncremental(config: config, localSnapshot: localSnapshot) {
                await MainActor.run {
                    self.store.applyMergedSnapshot(report.mergedSnapshot)
                    self.ensureValidActiveLedger()
                    self.afterMutation(refreshCardReminders: true)
                    var updated = self.webDavConfig
                    updated.lastSyncEpochMs = Int64(Date().timeIntervalSince1970 * 1000)
                    self.saveWebDavConfig(updated)
                }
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

    func exportJsonBackup() throws -> String {
        try store.exportJson()
    }

    func restoreJsonBackup(_ rawJson: String) throws {
        try store.restoreFromJson(rawJson)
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
        Task {
            await NotificationManager.scheduleCreditCardReminders(statuses: statuses)
        }
    }
}
