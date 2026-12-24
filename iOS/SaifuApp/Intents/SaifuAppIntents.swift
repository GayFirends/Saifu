import Foundation
import AppIntents
import SaifuCore

extension Notification.Name {
    static let saifuExternalStoreDidChange = Notification.Name("com.saifu.externalStoreDidChange")
}

// MARK: - Shared Persistence Helper for App Intents

enum SaifuIntentStoreHelper {
    private static let activeLedgerStorageKey = "saifu_active_ledger_id"

    static var defaultStoreURL: URL? {
        FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first?
            .appendingPathComponent("saifu_v3.json")
    }

    static func loadStore() -> SaifuDataStore {
        SaifuDataStore(storageURL: defaultStoreURL)
    }

    static func resolveActiveLedger(in store: SaifuDataStore) -> Ledger {
        let savedId = Int64(UserDefaults.standard.integer(forKey: activeLedgerStorageKey))
        if savedId > 0,
           let matched = store.snapshot.ledgers.first(where: { $0.id == savedId && !$0.isArchived }) {
            return matched
        }
        return store.snapshot.ledgers.first(where: { $0.isDefault && !$0.isArchived })
            ?? store.snapshot.ledgers.first(where: { !$0.isArchived })
            ?? Ledger(id: Transaction.defaultLedgerId, name: "日常账本", isDefault: true)
    }

    static func publishUpdates(store: SaifuDataStore, ledger: Ledger) {
        let ratesMap = Dictionary(
            uniqueKeysWithValues: store.snapshot.currencyRates.map { ($0.currencyCode.uppercased(), $0) }
        )
        let nowYM = YearMonthKey.from(date: Date())
        let cal = Calendar.current
        let startMs = Int64(nowYM.date(day: 1, calendar: cal).timeIntervalSince1970 * 1000)
        let endMs = Int64(nowYM.addingMonths(1).date(day: 1, calendar: cal).timeIntervalSince1970 * 1000)

        let ledgerTxs = store.snapshot.transactions.filter { $0.ledgerId == ledger.id }
        let monthTxs = ledgerTxs.filter { $0.occurredAtEpochMs >= startMs && $0.occurredAtEpochMs < endMs }
        let summary = LedgerAnalytics.summarize(
            monthTxs,
            baseCurrencyCode: ledger.baseCurrencyCode,
            rates: ratesMap
        )
        let reimb = LedgerAnalytics.summarizeReimbursements(
            ledgerTxs,
            baseCurrencyCode: ledger.baseCurrencyCode,
            rates: ratesMap
        )
        let symbol = CurrencyConverter.symbol(for: ledger.baseCurrencyCode, rates: ratesMap)
        let snap = WidgetLedgerSnapshot(
            ledgerName: ledger.name,
            baseCurrencyCode: ledger.baseCurrencyCode,
            currencySymbol: symbol,
            monthTitle: nowYM.displayTitle,
            monthlyExpenseCents: summary.totalExpenseCents,
            monthlyIncomeCents: summary.totalIncomeCents,
            monthlyBalanceCents: summary.balanceCents,
            pendingReimbursementCount: reimb.pendingCount,
            updatedAtEpochMs: Int64(Date().timeIntervalSince1970 * 1000)
        )
        WidgetSnapshotBridge.write(snap)
        DispatchQueue.main.async {
            NotificationCenter.default.post(name: .saifuExternalStoreDidChange, object: nil)
        }
    }
}

// MARK: - AppEnum

enum QuickIntentTransactionType: String, AppEnum {
    case expense
    case income

    static var typeDisplayRepresentation: TypeDisplayRepresentation {
        TypeDisplayRepresentation(name: "收支类型")
    }

    static var caseDisplayRepresentations: [QuickIntentTransactionType: DisplayRepresentation] {
        [
            .expense: DisplayRepresentation(title: "支出", image: .init(systemName: "arrow.up.circle")),
            .income: DisplayRepresentation(title: "收入", image: .init(systemName: "arrow.down.circle"))
        ]
    }

    var domainType: TransactionType {
        switch self {
        case .expense: return .expense
        case .income: return .income
        }
    }

    var label: String {
        switch self {
        case .expense: return "支出"
        case .income: return "收入"
        }
    }
}

// MARK: - Intent 1: One-Line Quick Phrase Bookkeeping

struct QuickPhraseBookkeepingIntent: AppIntent {
    static var title: LocalizedStringResource = "一句话记账"
    static var description = IntentDescription("输入或说出如「午饭 35 微信」「收到工资 15000 银行卡」，本地智能解析并自动入账。")
    static var openAppWhenRun: Bool = false

    @Parameter(
        title: "记账内容",
        description: "包含金额与关键词的一句话，例如：瑞幸咖啡 19.9 微信",
        requestValueDialog: IntentDialog("请说出或输入要记录的账单，例如：午饭 35 微信")
    )
    var phrase: String

    static var parameterSummary: some ParameterSummary {
        Summary("一句话记账 \(\.$phrase)")
    }

    func perform() async throws -> some IntentResult & ProvidesDialog & ReturnsValue<String> {
        let store = SaifuIntentStoreHelper.loadStore()
        if let loadErr = store.loadError {
            return .result(value: loadErr, dialog: IntentDialog(stringLiteral: loadErr))
        }
        let ledger = SaifuIntentStoreHelper.resolveActiveLedger(in: store)
        let activeCategories = store.snapshot.categories.filter { !$0.isArchived }
        let activeAccounts = store.snapshot.accounts.filter { !$0.isArchived }
        let activeTags = store.snapshot.tags.filter { !$0.isArchived }

        guard let defaultAccount = activeAccounts.first else {
            let msg = "未找到可用账户，请先在财簿中创建账户。"
            return .result(value: msg, dialog: IntentDialog(stringLiteral: msg))
        }

        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        guard let parsed = QuickBookkeepingParser.parseQuickPhrase(
            phrase: phrase,
            categories: activeCategories,
            accounts: activeAccounts,
            source: .shortcutIntent,
            nowEpochMs: nowMs,
            tags: activeTags,
            currencyRates: store.snapshot.currencyRates
        ) else {
            let msg = "未在「\(phrase)」中识别到有效金额，请尝试如「午饭 35 微信」。"
            return .result(value: msg, dialog: IntentDialog(stringLiteral: msg))
        }

        let account = activeAccounts.first(where: { $0.id == parsed.suggestedAccountId }) ?? defaultAccount
        let effectiveCurrency = parsed.currencyCode.isEmpty ? account.currencyCode : parsed.currencyCode
        let occurredMs = parsed.occurredAtEpochMs ?? nowMs

        var resolvedTagIds = Set(parsed.suggestedTagIds)
        for name in parsed.suggestedTagNames where !name.isEmpty {
            if let existing = activeTags.first(where: { $0.name.caseInsensitiveCompare(name) == .orderedSame }) {
                resolvedTagIds.insert(existing.id)
            } else {
                let created = store.upsertTag(Tag(name: name, colorHex: "#0D7A6F"))
                resolvedTagIds.insert(created.id)
            }
        }

        let ratesMap = Dictionary(
            uniqueKeysWithValues: store.snapshot.currencyRates.map { ($0.currencyCode.uppercased(), $0) }
        )
        let formatted = CurrencyConverter.formatCents(parsed.amountCents, currencyCode: effectiveCurrency, rates: ratesMap)

        if let periods = parsed.installmentPeriods, periods >= 2, parsed.type == .expense {
            let startDate = CalendarDate.from(date: Date(timeIntervalSince1970: Double(occurredMs) / 1000.0))
            let firstDue = InstallmentCalculator.dueDateForPeriod(startDateIso: startDate.isoString, periodNumber: 1)
            let fallbackCat = parsed.suggestedCategoryId
                ?? activeCategories.first(where: { $0.type == .expense && $0.parentId == nil })?.id
                ?? 1
            let plan = InstallmentPlan(
                ledgerId: ledger.id,
                name: parsed.note.isEmpty ? "分期消费" : parsed.note,
                accountId: account.id,
                categoryId: fallbackCat,
                totalPrincipalCents: parsed.amountCents,
                totalPeriods: periods,
                feePerPeriodCents: parsed.installmentFeePerPeriodCents,
                startDateIso: startDate.isoString,
                nextDueDateIso: firstDue.isoString,
                autoPost: true,
                status: .active,
                note: parsed.sourceLabel
            )
            _ = try store.upsertInstallmentPlan(plan)
            SaifuIntentStoreHelper.publishUpdates(store: store, ledger: ledger)
            let msg = "已在「\(ledger.name)」创建 \(periods) 期分期计划「\(plan.name)」（\(formatted)）"
            return .result(value: msg, dialog: IntentDialog(stringLiteral: msg))
        }

        let effectiveType: TransactionType = (parsed.type == .refund) ? .income : parsed.type
        let toAccountId: Int64?
        if effectiveType == .transfer {
            guard let destId = activeAccounts.first(where: { $0.id == parsed.suggestedToAccountId && $0.id != account.id })?.id
                ?? activeAccounts.first(where: { $0.id != account.id })?.id else {
                let msg = "转账需要至少两个不同账户，请先在财簿中添加账户。"
                return .result(value: msg, dialog: IntentDialog(stringLiteral: msg))
            }
            toAccountId = destId
        } else {
            toAccountId = nil
        }

        let resolvedCategoryId: Int64?
        if effectiveType == .transfer {
            resolvedCategoryId = nil
        } else {
            let targetCatType: CategoryType = (effectiveType == .income) ? .income : .expense
            if let suggestedId = parsed.suggestedCategoryId,
               activeCategories.contains(where: { $0.id == suggestedId && $0.type == targetCatType }) {
                resolvedCategoryId = suggestedId
            } else {
                resolvedCategoryId = activeCategories.first(where: { $0.type == targetCatType && $0.parentId == nil })?.id
                    ?? activeCategories.first(where: { $0.type == targetCatType })?.id
            }
        }

        let tx = Transaction(
            ledgerId: ledger.id,
            type: effectiveType,
            amountCents: parsed.amountCents,
            currencyCode: effectiveCurrency,
            categoryId: resolvedCategoryId,
            accountId: account.id,
            toAccountId: toAccountId,
            occurredAtEpochMs: occurredMs,
            note: parsed.note,
            createdAtEpochMs: nowMs,
            updatedAtEpochMs: nowMs,
            tagIds: Array(resolvedTagIds).sorted(),
            externalId: parsed.dedupKey
        )
        _ = try store.addTransaction(tx)
        SaifuIntentStoreHelper.publishUpdates(store: store, ledger: ledger)

        let typeLabel: String
        switch effectiveType {
        case .income: typeLabel = "收入"
        case .transfer: typeLabel = "转账"
        case .refund: typeLabel = "退款"
        case .expense: typeLabel = "支出"
        }
        let msg = "已在「\(ledger.name)」记录\(typeLabel) \(formatted)（\(parsed.suggestedCategoryName) · \(account.name)）"
        return .result(value: msg, dialog: IntentDialog(stringLiteral: msg))
    }
}

// MARK: - Intent 2: Structured Quick Transaction (Great for Apple Pay / Back-Tap / Action Button)

struct AddQuickTransactionIntent: AppIntent {
    static var title: LocalizedStringResource = "快速记一笔"
    static var description = IntentDescription("按类型、金额、分类、账户和备注快速记录一笔收支，适合配合 Apple Pay 交易自动化或操作按钮使用。")
    static var openAppWhenRun: Bool = false

    @Parameter(title: "类型", default: .expense)
    var type: QuickIntentTransactionType

    @Parameter(
        title: "金额",
        requestValueDialog: IntentDialog("请输入这笔账单的金额（元）")
    )
    var amount: Double

    @Parameter(title: "分类名称")
    var categoryName: String?

    @Parameter(title: "账户名称")
    var accountName: String?

    @Parameter(title: "备注")
    var note: String?

    static var parameterSummary: some ParameterSummary {
        Summary("记录一笔 \(\.$type) \(\.$amount) 元") {
            \.$categoryName
            \.$accountName
            \.$note
        }
    }

    func perform() async throws -> some IntentResult & ProvidesDialog & ReturnsValue<String> {
        guard amount.isFinite, amount > 0, amount <= 99_999_999_999.0 else {
            let msg = "请输入有效的正数金额。"
            return .result(value: msg, dialog: IntentDialog(stringLiteral: msg))
        }
        let amountCents = Int64((amount * 100.0).rounded())
        guard amountCents > 0 else {
            let msg = "金额必须大于 0。"
            return .result(value: msg, dialog: IntentDialog(stringLiteral: msg))
        }

        let store = SaifuIntentStoreHelper.loadStore()
        if let loadErr = store.loadError {
            return .result(value: loadErr, dialog: IntentDialog(stringLiteral: loadErr))
        }
        let ledger = SaifuIntentStoreHelper.resolveActiveLedger(in: store)
        let activeCategories = store.snapshot.categories.filter { !$0.isArchived }
        let activeAccounts = store.snapshot.accounts.filter { !$0.isArchived }

        guard let fallbackAccount = activeAccounts.first else {
            let msg = "未找到可用账户，请先在财簿中创建账户。"
            return .result(value: msg, dialog: IntentDialog(stringLiteral: msg))
        }

        let matchedAccount: Account = {
            if let q = accountName?.trimmingCharacters(in: .whitespacesAndNewlines), !q.isEmpty {
                if let exact = activeAccounts.first(where: { $0.name.localizedCaseInsensitiveContains(q) }) {
                    return exact
                }
            }
            return fallbackAccount
        }()

        let targetCatType: CategoryType = (type == .income) ? .income : .expense
        let scopedCategories = activeCategories.filter { $0.type == targetCatType }
        let matchedCategory: SaifuCore.Category? = {
            if let q = categoryName?.trimmingCharacters(in: .whitespacesAndNewlines), !q.isEmpty {
                if let exact = scopedCategories.first(where: { $0.name.localizedCaseInsensitiveContains(q) }) {
                    return exact
                }
            }
            if let n = note, !n.isEmpty,
               let parsed = QuickBookkeepingParser.parseQuickPhrase(
                phrase: "\(n) \(amount)",
                categories: activeCategories,
                accounts: activeAccounts
               ),
               let suggestedId = parsed.suggestedCategoryId {
                return scopedCategories.first(where: { $0.id == suggestedId })
            }
            return scopedCategories.first(where: { $0.parentId == nil }) ?? scopedCategories.first
        }()

        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let cleanNote = note?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let tx = Transaction(
            ledgerId: ledger.id,
            type: type.domainType,
            amountCents: amountCents,
            currencyCode: matchedAccount.currencyCode,
            categoryId: matchedCategory?.id,
            accountId: matchedAccount.id,
            occurredAtEpochMs: nowMs,
            note: cleanNote,
            createdAtEpochMs: nowMs,
            updatedAtEpochMs: nowMs
        )
        _ = try store.addTransaction(tx)
        SaifuIntentStoreHelper.publishUpdates(store: store, ledger: ledger)

        let ratesMap = Dictionary(
            uniqueKeysWithValues: store.snapshot.currencyRates.map { ($0.currencyCode.uppercased(), $0) }
        )
        let formatted = CurrencyConverter.formatCents(amountCents, currencyCode: matchedAccount.currencyCode, rates: ratesMap)
        let catLabel = matchedCategory?.name ?? "默认分类"
        let msg = "已记录\(type.label) \(formatted)（\(catLabel) · \(matchedAccount.name)）"
        return .result(value: msg, dialog: IntentDialog(stringLiteral: msg))
    }
}

// MARK: - Intent 3: Query Monthly Summary

struct QueryMonthlySummaryIntent: AppIntent {
    static var title: LocalizedStringResource = "查询本月收支"
    static var description = IntentDescription("快速播报或返回当前账本本月的总支出、总收入与结余。")
    static var openAppWhenRun: Bool = false

    func perform() async throws -> some IntentResult & ProvidesDialog & ReturnsValue<String> {
        let store = SaifuIntentStoreHelper.loadStore()
        if let loadErr = store.loadError {
            return .result(value: loadErr, dialog: IntentDialog(stringLiteral: loadErr))
        }
        let ledger = SaifuIntentStoreHelper.resolveActiveLedger(in: store)
        let ratesMap = Dictionary(
            uniqueKeysWithValues: store.snapshot.currencyRates.map { ($0.currencyCode.uppercased(), $0) }
        )
        let nowYM = YearMonthKey.from(date: Date())
        let cal = Calendar.current
        let startMs = Int64(nowYM.date(day: 1, calendar: cal).timeIntervalSince1970 * 1000)
        let endMs = Int64(nowYM.addingMonths(1).date(day: 1, calendar: cal).timeIntervalSince1970 * 1000)

        let monthTxs = store.snapshot.transactions.filter {
            $0.ledgerId == ledger.id && $0.occurredAtEpochMs >= startMs && $0.occurredAtEpochMs < endMs
        }
        let summary = LedgerAnalytics.summarize(
            monthTxs,
            baseCurrencyCode: ledger.baseCurrencyCode,
            rates: ratesMap
        )

        let exp = CurrencyConverter.formatCents(summary.totalExpenseCents, currencyCode: ledger.baseCurrencyCode, rates: ratesMap)
        let inc = CurrencyConverter.formatCents(summary.totalIncomeCents, currencyCode: ledger.baseCurrencyCode, rates: ratesMap)
        let bal = CurrencyConverter.formatCents(summary.balanceCents, currencyCode: ledger.baseCurrencyCode, rates: ratesMap)
        let msg = "【\(ledger.name)】\(nowYM.displayTitle)：支出 \(exp)，收入 \(inc)，结余 \(bal)（共 \(summary.transactionCount) 笔）。"
        return .result(value: msg, dialog: IntentDialog(stringLiteral: msg))
    }
}

// MARK: - AppShortcutsProvider (Siri, Spotlight, Action Button, Shortcuts App)

struct SaifuShortcutsProvider: AppShortcutsProvider {
    static var shortcutTileColor: ShortcutTileColor = .teal

    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: QuickPhraseBookkeepingIntent(),
            phrases: [
                "用\(.applicationName)一句话记账",
                "用\(.applicationName)记一笔",
                "在\(.applicationName)快速记账"
            ],
            shortTitle: "一句话记账",
            systemImageName: "text.bubble.fill"
        )
        AppShortcut(
            intent: AddQuickTransactionIntent(),
            phrases: [
                "用\(.applicationName)快速记一笔",
                "在\(.applicationName)添加账单"
            ],
            shortTitle: "快速记一笔",
            systemImageName: "plus.circle.fill"
        )
        AppShortcut(
            intent: QueryMonthlySummaryIntent(),
            phrases: [
                "用\(.applicationName)查本月收支",
                "查看\(.applicationName)本月支出"
            ],
            shortTitle: "本月收支汇总",
            systemImageName: "chart.pie.fill"
        )
    }
}
