import Foundation

public enum SaifuStoreError: Error, LocalizedError {
    case validationFailed(String)
    case transactionNotFound(Int64)
    case accountNotFound(Int64)

    public var errorDescription: String? {
        switch self {
        case .validationFailed(let msg): return msg
        case .transactionNotFound(let id): return "未找到账单 #\(id)"
        case .accountNotFound(let id): return "未找到账户 #\(id)"
        }
    }
}

/// Offline-first local repository persisting the full Schema v5 state atomically as JSON.
/// Guarantees transactional balance updates on every transaction insert/update/delete,
/// tracks deletion tombstones for bidirectional WebDAV incremental sync, and never overwrites
/// an existing unreadable/corrupted data file on startup.
public final class SaifuDataStore {
    public private(set) var snapshot: BackupSnapshot
    public private(set) var loadError: String? = nil
    public private(set) var lastPersistenceError: String? = nil
    public var isPersistenceSuspendedDueToLoadError: Bool { persistenceSuspended }

    private let storageURL: URL?
    private var persistenceSuspended: Bool = false

    public init(storageURL: URL? = nil) {
        self.storageURL = storageURL
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)

        if let url = storageURL, FileManager.default.fileExists(atPath: url.path) {
            do {
                let raw = try String(contentsOf: url, encoding: .utf8)
                let decoded = try JsonBackupCodec.decode(raw)
                self.snapshot = decoded
                ensurePhase3Defaults(nowMs: nowMs)
            } catch {
                // Never overwrite an existing unreadable/corrupt file on startup!
                // Preserve a timestamped backup copy if bytes are readable and suspend writes until explicit recovery.
                let backupUrl = url.deletingLastPathComponent()
                    .appendingPathComponent("saifu_v3.corrupt-\(nowMs).json")
                if !FileManager.default.fileExists(atPath: backupUrl.path) {
                    try? FileManager.default.copyItem(at: url, to: backupUrl)
                }
                self.persistenceSuspended = true
                self.loadError = "读取本地账本文件失败（\(error.localizedDescription)）。已保护原数据文件不被覆盖，请通过备份或云同步恢复。"
                self.snapshot = Self.makeDefaultSeedSnapshot(nowMs: nowMs)
            }
        } else {
            self.snapshot = Self.makeDefaultSeedSnapshot(nowMs: nowMs)
            persistIfNeeded()
        }
    }

    private static func makeDefaultSeedSnapshot(nowMs: Int64) -> BackupSnapshot {
        BackupSnapshot(
            schemaVersion: BackupSnapshot.currentSchemaVersion,
            exportedAtEpochMs: nowMs,
            budgetStartDay: 1,
            accounts: DefaultSeedData.defaultAccounts(nowEpochMs: nowMs),
            categories: DefaultSeedData.defaultCategories(),
            budgets: [],
            transactions: [],
            tags: DefaultSeedData.defaultTags(),
            ledgers: DefaultSeedData.defaultLedgers(nowEpochMs: nowMs),
            currencyRates: CurrencyConverter.defaultCurrencies(nowEpochMs: nowMs)
        )
    }

    /// Reloads snapshot from disk if another process (e.g. App Intents / Shortcuts) wrote updates.
    @discardableResult
    public func reloadFromDisk() -> Bool {
        guard let url = storageURL,
              FileManager.default.fileExists(atPath: url.path) else {
            return false
        }
        do {
            let raw = try String(contentsOf: url, encoding: .utf8)
            let decoded = try JsonBackupCodec.decode(raw)
            let changed = decoded != self.snapshot
            self.snapshot = decoded
            self.loadError = nil
            self.persistenceSuspended = false
            ensurePhase3Defaults(nowMs: Int64(Date().timeIntervalSince1970 * 1000))
            return changed
        } catch {
            return false
        }
    }

    public func applyMergedSnapshot(_ merged: BackupSnapshot) {
        var normalized = merged
        normalized.schemaVersion = BackupSnapshot.currentSchemaVersion
        self.snapshot = normalized
        self.loadError = nil
        self.persistenceSuspended = false
        ensurePhase3Defaults(nowMs: Int64(Date().timeIntervalSince1970 * 1000))
        persistIfNeeded()
    }

    // MARK: - Transactions (Atomic Balance Linkage)

    @discardableResult
    public func addTransaction(_ tx: Transaction) throws -> Transaction {
        if let error = BalanceDeltaCalculator.validateTransaction(tx) {
            throw SaifuStoreError.validationFailed(error)
        }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let nextId = nextEntityId(existingIds: snapshot.transactions.map(\.id), entityType: .transaction)
        var created = tx
        created.id = nextId
        if created.createdAtEpochMs == 0 { created.createdAtEpochMs = nowMs }
        created.updatedAtEpochMs = nowMs

        let deltas = BalanceDeltaCalculator.deltasForInsert(
            created,
            accountsById: accountsByIdMap,
            rates: currencyRatesMap
        )
        applyAccountDeltas(deltas, nowMs: nowMs)
        snapshot.transactions.append(created)
        snapshot.exportedAtEpochMs = nowMs
        persistIfNeeded()
        return created
    }

    @discardableResult
    public func updateTransaction(_ updated: Transaction) throws -> Transaction {
        if let error = BalanceDeltaCalculator.validateTransaction(updated) {
            throw SaifuStoreError.validationFailed(error)
        }
        guard let index = snapshot.transactions.firstIndex(where: { $0.id == updated.id }) else {
            throw SaifuStoreError.transactionNotFound(updated.id)
        }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let oldTx = snapshot.transactions[index]
        var newTx = updated
        newTx.updatedAtEpochMs = nowMs

        let deltas = BalanceDeltaCalculator.deltasForUpdate(
            oldTx: oldTx,
            newTx: newTx,
            accountsById: accountsByIdMap,
            rates: currencyRatesMap
        )
        applyAccountDeltas(deltas, nowMs: nowMs)
        snapshot.transactions[index] = newTx
        snapshot.exportedAtEpochMs = nowMs
        persistIfNeeded()
        return newTx
    }

    public func deleteTransaction(id: Int64) throws {
        guard let index = snapshot.transactions.firstIndex(where: { $0.id == id }) else {
            throw SaifuStoreError.transactionNotFound(id)
        }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let oldTx = snapshot.transactions[index]
        let accountsMap = accountsByIdMap
        let ratesMap = currencyRatesMap
        applyAccountDeltas(
            BalanceDeltaCalculator.deltasForDelete(oldTx, accountsById: accountsMap, rates: ratesMap),
            nowMs: nowMs
        )
        snapshot.transactions.remove(at: index)
        recordTombstone(entityType: .transaction, entityKey: String(id), deletedAtEpochMs: nowMs, ledgerId: oldTx.ledgerId)

        // Also cascade-delete linked refund transactions when deleting an original expense
        if oldTx.type == .expense {
            let linkedRefunds = snapshot.transactions.filter { $0.relatedTransactionId == id }
            for refund in linkedRefunds {
                applyAccountDeltas(
                    BalanceDeltaCalculator.deltasForDelete(refund, accountsById: accountsMap, rates: ratesMap),
                    nowMs: nowMs
                )
                recordTombstone(entityType: .transaction, entityKey: String(refund.id), deletedAtEpochMs: nowMs, ledgerId: refund.ledgerId)
            }
            snapshot.transactions.removeAll { $0.relatedTransactionId == id }
        }

        // If deleting a reimbursement inflow, roll back the original expense to .pending when no other reimbursement inflow remains
        if oldTx.isReimbursementInflow, let origId = oldTx.relatedTransactionId {
            let stillHasOtherReimb = snapshot.transactions.contains {
                $0.relatedTransactionId == origId && $0.isReimbursementInflow
            }
            if !stillHasOtherReimb,
               let origIdx = snapshot.transactions.firstIndex(where: { $0.id == origId }),
               snapshot.transactions[origIdx].type == .expense,
               snapshot.transactions[origIdx].reimbursementStatus == .reimbursed {
                snapshot.transactions[origIdx].reimbursementStatus = .pending
                snapshot.transactions[origIdx].reimbursedAtEpochMs = nil
                snapshot.transactions[origIdx].reimbursedAccountId = nil
                snapshot.transactions[origIdx].updatedAtEpochMs = nowMs
            }
        }

        snapshot.exportedAtEpochMs = nowMs
        persistIfNeeded()
    }

    // MARK: - Accounts

    @discardableResult
    public func upsertAccount(_ account: Account) -> Account {
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        if let idx = snapshot.accounts.firstIndex(where: { $0.id == account.id && account.id > 0 }) {
            var updated = account
            updated.updatedAtEpochMs = nowMs
            snapshot.accounts[idx] = updated
            snapshot.exportedAtEpochMs = nowMs
            persistIfNeeded()
            return updated
        } else {
            let nextId = nextEntityId(existingIds: snapshot.accounts.map(\.id), entityType: .account)
            var created = account
            created.id = nextId
            created.sortOrder = snapshot.accounts.count + 1
            created.createdAtEpochMs = nowMs
            created.updatedAtEpochMs = nowMs
            snapshot.accounts.append(created)
            snapshot.exportedAtEpochMs = nowMs
            persistIfNeeded()
            return created
        }
    }

    // MARK: - Budgets & Payday Setting

    public func setBudgetStartDay(_ day: Int) {
        snapshot.budgetStartDay = BudgetCycleCalculator.normalizeStartDay(day)
        snapshot.exportedAtEpochMs = Int64(Date().timeIntervalSince1970 * 1000)
        persistIfNeeded()
    }

    public func upsertBudget(
        yearMonth: String,
        categoryId: Int64?,
        limitCents: Int64,
        ledgerId: Int64 = Transaction.defaultLedgerId
    ) {
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        if let idx = snapshot.budgets.firstIndex(where: {
            $0.ledgerId == ledgerId && $0.yearMonth == yearMonth && $0.categoryId == categoryId
        }) {
            snapshot.budgets[idx].limitCents = max(limitCents, 0)
            snapshot.budgets[idx].updatedAtEpochMs = nowMs
        } else {
            let nextId = nextEntityId(existingIds: snapshot.budgets.map(\.id), entityType: .budget)
            snapshot.budgets.append(Budget(
                id: nextId,
                ledgerId: ledgerId,
                yearMonth: yearMonth,
                categoryId: categoryId,
                limitCents: max(limitCents, 0),
                updatedAtEpochMs: nowMs
            ))
        }
        snapshot.exportedAtEpochMs = nowMs
        persistIfNeeded()
    }

    // MARK: - Phase 2: Categories & Tags

    @discardableResult
    public func upsertCategory(_ category: Category) -> Category {
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        if let idx = snapshot.categories.firstIndex(where: { $0.id == category.id && category.id > 0 }) {
            var updated = category
            updated.updatedAtEpochMs = nowMs
            snapshot.categories[idx] = updated
            snapshot.exportedAtEpochMs = nowMs
            persistIfNeeded()
            return updated
        } else {
            let nextId = max(nextEntityId(existingIds: snapshot.categories.map(\.id), entityType: .category), 301)
            var created = category
            created.id = nextId
            created.sortOrder = snapshot.categories.count + 1
            created.updatedAtEpochMs = nowMs
            snapshot.categories.append(created)
            snapshot.exportedAtEpochMs = nowMs
            persistIfNeeded()
            return created
        }
    }

    public func archiveCategory(id: Int64) {
        if let idx = snapshot.categories.firstIndex(where: { $0.id == id }) {
            let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
            snapshot.categories[idx].isArchived = true
            snapshot.categories[idx].updatedAtEpochMs = nowMs
            snapshot.exportedAtEpochMs = nowMs
            persistIfNeeded()
        }
    }

    @discardableResult
    public func upsertTag(_ tag: Tag) -> Tag {
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        if let idx = snapshot.tags.firstIndex(where: { $0.id == tag.id && tag.id > 0 }) {
            var updated = tag
            updated.updatedAtEpochMs = nowMs
            snapshot.tags[idx] = updated
            snapshot.exportedAtEpochMs = nowMs
            persistIfNeeded()
            return updated
        } else {
            let nextId = nextEntityId(existingIds: snapshot.tags.map(\.id), entityType: .tag)
            var created = tag
            created.id = nextId
            created.sortOrder = snapshot.tags.count + 1
            created.updatedAtEpochMs = nowMs
            snapshot.tags.append(created)
            snapshot.exportedAtEpochMs = nowMs
            persistIfNeeded()
            return created
        }
    }

    public func archiveTag(id: Int64) {
        if let idx = snapshot.tags.firstIndex(where: { $0.id == id }) {
            let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
            snapshot.tags[idx].isArchived = true
            snapshot.tags[idx].updatedAtEpochMs = nowMs
            snapshot.exportedAtEpochMs = nowMs
            persistIfNeeded()
        }
    }

    // MARK: - Phase 2: Refund & Reimbursement

    @discardableResult
    public func recordRefund(
        originalExpenseId: Int64,
        amountCents: Int64,
        accountId: Int64,
        occurredAtEpochMs: Int64,
        note: String = ""
    ) throws -> Transaction {
        guard let original = snapshot.transactions.first(where: { $0.id == originalExpenseId }) else {
            throw SaifuStoreError.transactionNotFound(originalExpenseId)
        }
        if let err = BalanceDeltaCalculator.validateRefundOffset(
            originalExpense: original,
            existingOffsets: snapshot.transactions,
            newOffsetAmountCents: amountCents
        ) {
            throw SaifuStoreError.validationFailed(err)
        }
        let refundTx = Transaction(
            ledgerId: original.ledgerId,
            type: .refund,
            amountCents: amountCents,
            currencyCode: original.currencyCode,
            categoryId: original.categoryId,
            accountId: accountId,
            occurredAtEpochMs: occurredAtEpochMs,
            note: note.isEmpty ? "退款（原账单 #\(original.id)）" : note,
            tagIds: original.tagIds,
            reimbursementStatus: .none,
            relatedTransactionId: original.id
        )
        return try addTransaction(refundTx)
    }

    @discardableResult
    public func reimburseExpenses(
        expenseIds: [Int64],
        receiveAccountId: Int64,
        occurredAtEpochMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000),
        note: String = "报销入账"
    ) throws -> Int {
        guard snapshot.accounts.contains(where: { $0.id == receiveAccountId }) else {
            throw SaifuStoreError.accountNotFound(receiveAccountId)
        }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let accountsMap = accountsByIdMap
        let ratesMap = currencyRatesMap

        // Stage & validate all reimbursements before mutating snapshot so the batch is atomic
        var matchedIndices: [(index: Int, inflow: Transaction?)] = []
        var nextId = nextEntityId(existingIds: snapshot.transactions.map(\.id), entityType: .transaction)
        var totalDeltas: [Int64: Int64] = [:]

        for expenseId in expenseIds {
            guard let idx = snapshot.transactions.firstIndex(where: { $0.id == expenseId }) else { continue }
            let original = snapshot.transactions[idx]
            guard original.type == .expense, original.reimbursementStatus == .pending else { continue }

            let alreadyRefunded = snapshot.transactions
                .filter { $0.type == .refund && $0.relatedTransactionId == original.id }
                .reduce(Int64(0)) { $0 + $1.amountCents }
            let remaining = max(original.amountCents - alreadyRefunded, 0)
            if remaining > 0 {
                let inflow = Transaction(
                    id: nextId,
                    ledgerId: original.ledgerId,
                    type: .refund,
                    amountCents: remaining,
                    currencyCode: original.currencyCode,
                    categoryId: original.categoryId,
                    accountId: receiveAccountId,
                    occurredAtEpochMs: occurredAtEpochMs,
                    note: note.isEmpty ? "报销入账：\(original.note)" : note,
                    createdAtEpochMs: nowMs,
                    updatedAtEpochMs: nowMs,
                    tagIds: original.tagIds,
                    reimbursementStatus: .reimbursed,
                    relatedTransactionId: original.id
                )
                if let err = BalanceDeltaCalculator.validateTransaction(inflow) {
                    throw SaifuStoreError.validationFailed(err)
                }
                for (accId, delta) in BalanceDeltaCalculator.deltasForInsert(inflow, accountsById: accountsMap, rates: ratesMap) {
                    totalDeltas[accId, default: 0] += delta
                }
                matchedIndices.append((idx, inflow))
                nextId += 1
            } else {
                matchedIndices.append((idx, nil))
            }
        }

        guard !matchedIndices.isEmpty else { return 0 }
        applyAccountDeltas(totalDeltas, nowMs: nowMs)
        for item in matchedIndices {
            if let inflow = item.inflow {
                snapshot.transactions.append(inflow)
            }
            snapshot.transactions[item.index].reimbursementStatus = .reimbursed
            snapshot.transactions[item.index].reimbursedAtEpochMs = occurredAtEpochMs
            snapshot.transactions[item.index].reimbursedAccountId = receiveAccountId
            snapshot.transactions[item.index].updatedAtEpochMs = nowMs
        }
        snapshot.exportedAtEpochMs = nowMs
        persistIfNeeded()
        return matchedIndices.count
    }

    // MARK: - Phase 2: Recurring Rules

    @discardableResult
    public func upsertRecurringRule(_ rule: RecurringRule) throws -> RecurringRule {
        if let err = RecurringScheduleCalculator.validateRule(rule) {
            throw SaifuStoreError.validationFailed(err)
        }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        if let idx = snapshot.recurringRules.firstIndex(where: { $0.id == rule.id && rule.id > 0 }) {
            var updated = rule
            updated.updatedAtEpochMs = nowMs
            snapshot.recurringRules[idx] = updated
            snapshot.exportedAtEpochMs = nowMs
            persistIfNeeded()
            return updated
        } else {
            let nextId = nextEntityId(existingIds: snapshot.recurringRules.map(\.id), entityType: .recurringRule)
            var created = rule
            created.id = nextId
            created.createdAtEpochMs = nowMs
            created.updatedAtEpochMs = nowMs
            snapshot.recurringRules.append(created)
            snapshot.exportedAtEpochMs = nowMs
            persistIfNeeded()
            return created
        }
    }

    public func deleteRecurringRule(id: Int64) {
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        if let existing = snapshot.recurringRules.first(where: { $0.id == id }) {
            snapshot.recurringRules.removeAll { $0.id == id }
            recordTombstone(entityType: .recurringRule, entityKey: String(id), deletedAtEpochMs: nowMs, ledgerId: existing.ledgerId)
            snapshot.exportedAtEpochMs = nowMs
            persistIfNeeded()
        }
    }

    @discardableResult
    public func executeRecurringRuleNow(ruleId: Int64, date: CalendarDate = .today()) throws -> Transaction {
        guard let idx = snapshot.recurringRules.firstIndex(where: { $0.id == ruleId }) else {
            throw SaifuStoreError.validationFailed("未找到周期规则")
        }
        let rule = snapshot.recurringRules[idx]
        let accountCurrency = snapshot.accounts.first(where: { $0.id == rule.accountId })?.currencyCode ?? CurrencyConverter.defaultCurrency
        let tx = Transaction(
            ledgerId: rule.ledgerId,
            type: rule.type,
            amountCents: rule.amountCents,
            currencyCode: accountCurrency,
            categoryId: rule.categoryId,
            accountId: rule.accountId,
            toAccountId: rule.toAccountId,
            occurredAtEpochMs: Int64(date.toDate().timeIntervalSince1970 * 1000),
            note: rule.note.isEmpty ? rule.name : rule.note,
            tagIds: rule.tagIds,
            recurringRuleId: rule.id
        )
        let created = try addTransaction(tx)
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        snapshot.recurringRules[idx].lastRunDateIso = date.isoString
        if let next = RecurringScheduleCalculator.nextOccurrenceAfter(rule: rule, currentDate: date) {
            snapshot.recurringRules[idx].nextRunDateIso = next.isoString
        } else {
            snapshot.recurringRules[idx].isEnabled = false
        }
        snapshot.recurringRules[idx].updatedAtEpochMs = nowMs
        snapshot.exportedAtEpochMs = nowMs
        persistIfNeeded()
        return created
    }

    @discardableResult
    public func processDueRecurringRules(today: CalendarDate = .today()) -> Int {
        var postedCount = 0
        var anyMutated = false
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        for idx in snapshot.recurringRules.indices {
            let rule = snapshot.recurringRules[idx]
            guard rule.isEnabled else { continue }
            let batch = RecurringScheduleCalculator.computeDueBatch(rule: rule, today: today)
            guard !batch.dueDates.isEmpty || batch.shouldDisable else { continue }

            let accountCurrency = snapshot.accounts.first(where: { $0.id == rule.accountId })?.currencyCode ?? CurrencyConverter.defaultCurrency
            for dueDate in batch.dueDates {
                let tx = Transaction(
                    ledgerId: rule.ledgerId,
                    type: rule.type,
                    amountCents: rule.amountCents,
                    currencyCode: accountCurrency,
                    categoryId: rule.categoryId,
                    accountId: rule.accountId,
                    toAccountId: rule.toAccountId,
                    occurredAtEpochMs: Int64(dueDate.toDate().timeIntervalSince1970 * 1000),
                    note: rule.note.isEmpty ? rule.name : rule.note,
                    tagIds: rule.tagIds,
                    recurringRuleId: rule.id
                )
                if (try? addTransaction(tx)) != nil {
                    postedCount += 1
                    anyMutated = true
                    snapshot.recurringRules[idx].lastRunDateIso = dueDate.isoString
                }
            }
            if let next = batch.nextRunDateAfterBatch {
                snapshot.recurringRules[idx].nextRunDateIso = next.isoString
                anyMutated = true
            }
            if batch.shouldDisable {
                snapshot.recurringRules[idx].isEnabled = false
                anyMutated = true
            }
            if anyMutated {
                snapshot.recurringRules[idx].updatedAtEpochMs = nowMs
            }
        }
        if anyMutated {
            snapshot.exportedAtEpochMs = nowMs
            persistIfNeeded()
        }
        return postedCount
    }

    // MARK: - Phase 2: Installment Plans

    @discardableResult
    public func upsertInstallmentPlan(_ plan: InstallmentPlan) throws -> InstallmentPlan {
        if let err = InstallmentCalculator.validatePlan(plan) {
            throw SaifuStoreError.validationFailed(err)
        }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        if let idx = snapshot.installmentPlans.firstIndex(where: { $0.id == plan.id && plan.id > 0 }) {
            var updated = plan
            updated.updatedAtEpochMs = nowMs
            snapshot.installmentPlans[idx] = updated
            snapshot.exportedAtEpochMs = nowMs
            persistIfNeeded()
            return updated
        } else {
            let nextId = nextEntityId(existingIds: snapshot.installmentPlans.map(\.id), entityType: .installmentPlan)
            var created = plan
            created.id = nextId
            created.createdAtEpochMs = nowMs
            created.updatedAtEpochMs = nowMs
            snapshot.installmentPlans.append(created)
            snapshot.exportedAtEpochMs = nowMs
            persistIfNeeded()
            return created
        }
    }

    @discardableResult
    public func postNextInstallmentPeriod(planId: Int64, date: CalendarDate = .today()) throws -> Transaction {
        guard let idx = snapshot.installmentPlans.firstIndex(where: { $0.id == planId }) else {
            throw SaifuStoreError.validationFailed("未找到分期计划")
        }
        let plan = snapshot.installmentPlans[idx]
        guard let periodNum = InstallmentCalculator.nextPeriodNumber(plan: plan) else {
            throw SaifuStoreError.validationFailed("该分期计划已全部入账或未处于进行中")
        }
        let amount = InstallmentCalculator.periodTotalCents(plan: plan, periodNumber: periodNum)
        let accountCurrency = snapshot.accounts.first(where: { $0.id == plan.accountId })?.currencyCode ?? CurrencyConverter.defaultCurrency
        let tx = Transaction(
            ledgerId: plan.ledgerId,
            type: .expense,
            amountCents: amount,
            currencyCode: accountCurrency,
            categoryId: plan.categoryId,
            accountId: plan.accountId,
            occurredAtEpochMs: Int64(date.toDate().timeIntervalSince1970 * 1000),
            note: "\(plan.name)（第 \(periodNum)/\(plan.totalPeriods) 期）",
            installmentPlanId: plan.id
        )
        let created = try addTransaction(tx)
        let nowMs = monotonicNowMs(after: plan.updatedAtEpochMs)
        snapshot.installmentPlans[idx].completedPeriods = periodNum
        if periodNum >= plan.totalPeriods {
            snapshot.installmentPlans[idx].status = .completed
        } else {
            snapshot.installmentPlans[idx].nextDueDateIso =
                InstallmentCalculator.dueDateForPeriod(startDateIso: plan.startDateIso, periodNumber: periodNum + 1).isoString
        }
        snapshot.installmentPlans[idx].updatedAtEpochMs = nowMs
        snapshot.exportedAtEpochMs = nowMs
        persistIfNeeded()
        return created
    }

    @discardableResult
    public func settleInstallmentEarly(planId: Int64, date: CalendarDate = .today()) throws -> Transaction {
        guard let idx = snapshot.installmentPlans.firstIndex(where: { $0.id == planId }) else {
            throw SaifuStoreError.validationFailed("未找到分期计划")
        }
        let plan = snapshot.installmentPlans[idx]
        let remainingPrincipal = InstallmentCalculator.remainingPrincipalCents(plan: plan)
        guard remainingPrincipal > 0 else {
            throw SaifuStoreError.validationFailed("无剩余本金可提前结清")
        }
        let accountCurrency = snapshot.accounts.first(where: { $0.id == plan.accountId })?.currencyCode ?? CurrencyConverter.defaultCurrency
        let tx = Transaction(
            ledgerId: plan.ledgerId,
            type: .expense,
            amountCents: remainingPrincipal,
            currencyCode: accountCurrency,
            categoryId: plan.categoryId,
            accountId: plan.accountId,
            occurredAtEpochMs: Int64(date.toDate().timeIntervalSince1970 * 1000),
            note: "\(plan.name)（提前结清剩余本金）",
            installmentPlanId: plan.id
        )
        let created = try addTransaction(tx)
        let nowMs = monotonicNowMs(after: plan.updatedAtEpochMs)
        snapshot.installmentPlans[idx].completedPeriods = plan.totalPeriods
        snapshot.installmentPlans[idx].status = .completed
        snapshot.installmentPlans[idx].updatedAtEpochMs = nowMs
        snapshot.exportedAtEpochMs = nowMs
        persistIfNeeded()
        return created
    }

    public func cancelInstallmentPlan(planId: Int64) {
        if let idx = snapshot.installmentPlans.firstIndex(where: { $0.id == planId }) {
            let nowMs = monotonicNowMs(after: snapshot.installmentPlans[idx].updatedAtEpochMs)
            snapshot.installmentPlans[idx].status = .cancelled
            snapshot.installmentPlans[idx].updatedAtEpochMs = nowMs
            snapshot.exportedAtEpochMs = nowMs
            persistIfNeeded()
        }
    }

    public func deleteInstallmentPlan(planId: Int64) {
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        if let existing = snapshot.installmentPlans.first(where: { $0.id == planId }) {
            snapshot.installmentPlans.removeAll { $0.id == planId }
            recordTombstone(entityType: .installmentPlan, entityKey: String(planId), deletedAtEpochMs: nowMs, ledgerId: existing.ledgerId)
            snapshot.exportedAtEpochMs = nowMs
            persistIfNeeded()
        }
    }

    @discardableResult
    public func processDueInstallments(today: CalendarDate = .today()) -> Int {
        var postedCount = 0
        for idx in snapshot.installmentPlans.indices {
            while true {
                let plan = snapshot.installmentPlans[idx]
                guard plan.status == .active, plan.autoPost,
                      let dueDate = CalendarDate(isoString: plan.nextDueDateIso),
                      dueDate <= today,
                      InstallmentCalculator.nextPeriodNumber(plan: plan) != nil else {
                    break
                }
                if (try? postNextInstallmentPeriod(planId: plan.id, date: dueDate)) != nil {
                    postedCount += 1
                } else {
                    break
                }
            }
        }
        return postedCount
    }

    // MARK: - Phase 3: Multi-Ledger (F15)

    @discardableResult
    public func upsertLedger(_ ledger: Ledger) throws -> Ledger {
        let trimmedName = ledger.name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedName.isEmpty else {
            throw SaifuStoreError.validationFailed("账本名称不能为空")
        }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        var sanitized = ledger
        sanitized.name = trimmedName
        sanitized.baseCurrencyCode = sanitized.baseCurrencyCode.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        if sanitized.baseCurrencyCode.isEmpty {
            sanitized.baseCurrencyCode = CurrencyConverter.defaultCurrency
        }

        if sanitized.isDefault {
            for i in snapshot.ledgers.indices where snapshot.ledgers[i].isDefault {
                snapshot.ledgers[i].isDefault = false
                snapshot.ledgers[i].updatedAtEpochMs = nowMs
            }
            sanitized.isArchived = false
        }

        let result: Ledger
        sanitized.updatedAtEpochMs = nowMs
        if let idx = snapshot.ledgers.firstIndex(where: { $0.id == sanitized.id && sanitized.id > 0 }) {
            sanitized.createdAtEpochMs = snapshot.ledgers[idx].createdAtEpochMs
            snapshot.ledgers[idx] = sanitized
            result = sanitized
        } else {
            let nextId = nextEntityId(existingIds: snapshot.ledgers.map(\.id), entityType: .ledger)
            sanitized.id = nextId
            sanitized.sortOrder = snapshot.ledgers.count + 1
            sanitized.createdAtEpochMs = nowMs
            snapshot.ledgers.append(sanitized)
            result = sanitized
        }

        ensurePhase3Defaults(nowMs: nowMs)
        snapshot.exportedAtEpochMs = nowMs
        persistIfNeeded()
        return result
    }

    public func archiveLedger(id: Int64) throws {
        guard let idx = snapshot.ledgers.firstIndex(where: { $0.id == id }) else {
            throw SaifuStoreError.validationFailed("未找到账本 #\(id)")
        }
        let activeOthers = snapshot.ledgers.filter { !$0.isArchived && $0.id != id }
        guard !activeOthers.isEmpty else {
            throw SaifuStoreError.validationFailed("至少需要保留一个启用中的账本")
        }
        let nowMs = monotonicNowMs(after: snapshot.ledgers[idx].updatedAtEpochMs)
        let wasDefault = snapshot.ledgers[idx].isDefault
        snapshot.ledgers[idx].isArchived = true
        snapshot.ledgers[idx].isDefault = false
        snapshot.ledgers[idx].updatedAtEpochMs = nowMs
        if wasDefault, let nextIdx = snapshot.ledgers.firstIndex(where: { !$0.isArchived }) {
            snapshot.ledgers[nextIdx].isDefault = true
            snapshot.ledgers[nextIdx].updatedAtEpochMs = monotonicNowMs(after: snapshot.ledgers[nextIdx].updatedAtEpochMs)
        }
        snapshot.exportedAtEpochMs = nowMs
        persistIfNeeded()
    }

    public func unarchiveLedger(id: Int64) {
        guard let idx = snapshot.ledgers.firstIndex(where: { $0.id == id }) else { return }
        let nowMs = monotonicNowMs(after: snapshot.ledgers[idx].updatedAtEpochMs)
        snapshot.ledgers[idx].isArchived = false
        snapshot.ledgers[idx].updatedAtEpochMs = nowMs
        snapshot.exportedAtEpochMs = nowMs
        persistIfNeeded()
    }

    public func setDefaultLedger(id: Int64) {
        guard snapshot.ledgers.contains(where: { $0.id == id }) else { return }
        var maxTs = Int64(Date().timeIntervalSince1970 * 1000)
        for i in snapshot.ledgers.indices {
            let isTarget = snapshot.ledgers[i].id == id
            let changed = snapshot.ledgers[i].isDefault != isTarget || (isTarget && snapshot.ledgers[i].isArchived)
            snapshot.ledgers[i].isDefault = isTarget
            if isTarget {
                snapshot.ledgers[i].isArchived = false
            }
            if changed {
                let ts = monotonicNowMs(after: snapshot.ledgers[i].updatedAtEpochMs)
                snapshot.ledgers[i].updatedAtEpochMs = ts
                maxTs = max(maxTs, ts)
            }
        }
        snapshot.exportedAtEpochMs = maxTs
        persistIfNeeded()
    }

    private func monotonicNowMs(after previous: Int64 = 0) -> Int64 {
        max(Int64(Date().timeIntervalSince1970 * 1000), previous + 1)
    }

    // MARK: - Phase 3: Multi-Currency Rates (F16)

    @discardableResult
    public func upsertCurrencyRate(_ rate: CurrencyRate) throws -> CurrencyRate {
        let code = rate.currencyCode.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        guard code.count >= 2 && code.count <= 6 else {
            throw SaifuStoreError.validationFailed("币种代码需为 2-6 位字母（如 USD、EUR）")
        }
        let displayName = rate.displayName.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !displayName.isEmpty else {
            throw SaifuStoreError.validationFailed("币种名称不能为空")
        }
        let symbol = rate.symbol.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !symbol.isEmpty else {
            throw SaifuStoreError.validationFailed("币种符号不能为空")
        }
        let effectiveRate = code == CurrencyConverter.defaultCurrency ? 1.0 : rate.rateToCny
        guard effectiveRate > 0 else {
            throw SaifuStoreError.validationFailed("兑人民币汇率必须大于 0")
        }

        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let normalized = CurrencyRate(
            currencyCode: code,
            displayName: displayName,
            symbol: symbol,
            rateToCny: effectiveRate,
            updatedAtEpochMs: nowMs
        )
        if let idx = snapshot.currencyRates.firstIndex(where: { $0.currencyCode.uppercased() == code }) {
            snapshot.currencyRates[idx] = normalized
        } else {
            snapshot.currencyRates.append(normalized)
        }
        snapshot.exportedAtEpochMs = nowMs
        persistIfNeeded()
        return normalized
    }

    public func deleteCurrencyRate(code: String) throws {
        let upper = code.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        if upper == CurrencyConverter.defaultCurrency {
            throw SaifuStoreError.validationFailed("基准货币 CNY 不可删除")
        }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        snapshot.currencyRates.removeAll { $0.currencyCode.uppercased() == upper }
        recordTombstone(entityType: .currencyRate, entityKey: upper, deletedAtEpochMs: nowMs)
        snapshot.exportedAtEpochMs = nowMs
        persistIfNeeded()
    }

    public func resetDefaultCurrencyRates() {
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        snapshot.currencyRates = CurrencyConverter.defaultCurrencies(nowEpochMs: nowMs)
        snapshot.exportedAtEpochMs = nowMs
        persistIfNeeded()
    }

    public func upsertCurrencyRatesBatch(_ rates: [CurrencyRate]) {
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        for rate in rates {
            let code = rate.currencyCode.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
            let effectiveRate = code == CurrencyConverter.defaultCurrency ? 1.0 : rate.rateToCny
            guard !code.isEmpty, effectiveRate > 0 else { continue }
            let normalized = CurrencyRate(
                currencyCode: code,
                displayName: rate.displayName,
                symbol: rate.symbol,
                rateToCny: effectiveRate,
                updatedAtEpochMs: rate.updatedAtEpochMs > 0 ? rate.updatedAtEpochMs : nowMs
            )
            if let idx = snapshot.currencyRates.firstIndex(where: { $0.currencyCode.uppercased() == code }) {
                snapshot.currencyRates[idx] = normalized
            } else {
                snapshot.currencyRates.append(normalized)
            }
        }
        snapshot.exportedAtEpochMs = nowMs
        persistIfNeeded()
    }

    // MARK: - Phase 5: Savings Goals & Contributions

    @discardableResult
    public func upsertSavingsGoal(_ goal: SavingsGoal) throws -> SavingsGoal {
        if let err = SavingsGoalCalculator.validateGoal(goal) {
            throw SaifuStoreError.validationFailed(err)
        }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        var sanitized = goal
        sanitized.name = goal.name.trimmingCharacters(in: .whitespacesAndNewlines)
        sanitized.currencyCode = goal.currencyCode.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        if sanitized.currencyCode.isEmpty { sanitized.currencyCode = CurrencyConverter.defaultCurrency }
        sanitized.updatedAtEpochMs = nowMs

        if let idx = snapshot.savingsGoals.firstIndex(where: { $0.id == sanitized.id && sanitized.id > 0 }) {
            sanitized.createdAtEpochMs = snapshot.savingsGoals[idx].createdAtEpochMs
            if sanitized.linkedAccountId == nil && sanitized.status != .archived {
                sanitized.status = sanitized.savedAmountCents >= sanitized.targetAmountCents ? .completed : .active
            }
            snapshot.savingsGoals[idx] = sanitized
        } else {
            let nextId = nextEntityId(existingIds: snapshot.savingsGoals.map(\.id), entityType: .savingsGoal)
            sanitized.id = nextId
            sanitized.createdAtEpochMs = nowMs
            snapshot.savingsGoals.append(sanitized)
        }
        snapshot.exportedAtEpochMs = nowMs
        persistIfNeeded()
        return sanitized
    }

    public func deleteSavingsGoal(id: Int64) {
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        if let existing = snapshot.savingsGoals.first(where: { $0.id == id }) {
            snapshot.savingsGoals.removeAll { $0.id == id }
            recordTombstone(entityType: .savingsGoal, entityKey: String(id), deletedAtEpochMs: nowMs, ledgerId: existing.ledgerId)
            let related = snapshot.savingsContributions.filter { $0.goalId == id }
            for c in related {
                recordTombstone(entityType: .savingsContribution, entityKey: String(c.id), deletedAtEpochMs: nowMs, ledgerId: existing.ledgerId)
            }
            snapshot.savingsContributions.removeAll { $0.goalId == id }
            snapshot.exportedAtEpochMs = nowMs
            persistIfNeeded()
        }
    }

    @discardableResult
    public func addSavingsContribution(_ contribution: SavingsContribution) throws -> SavingsContribution {
        guard contribution.amountCents != 0 else {
            throw SaifuStoreError.validationFailed("存取金额不能为 0")
        }
        guard let goalIdx = snapshot.savingsGoals.firstIndex(where: { $0.id == contribution.goalId }) else {
            throw SaifuStoreError.validationFailed("未找到对应存钱目标")
        }
        if snapshot.savingsGoals[goalIdx].linkedAccountId == nil,
           contribution.amountCents < 0,
           snapshot.savingsGoals[goalIdx].savedAmountCents + contribution.amountCents < 0 {
            throw SaifuStoreError.validationFailed("取出金额不能超过当前已存金额")
        }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let nextId = nextEntityId(existingIds: snapshot.savingsContributions.map(\.id), entityType: .savingsContribution)
        var created = contribution
        created.id = nextId
        if created.createdAtEpochMs == 0 { created.createdAtEpochMs = nowMs }
        created.updatedAtEpochMs = nowMs
        snapshot.savingsContributions.append(created)

        if snapshot.savingsGoals[goalIdx].linkedAccountId == nil {
            let updatedSaved = max(snapshot.savingsGoals[goalIdx].savedAmountCents + created.amountCents, 0)
            snapshot.savingsGoals[goalIdx].savedAmountCents = updatedSaved
            if updatedSaved >= snapshot.savingsGoals[goalIdx].targetAmountCents {
                snapshot.savingsGoals[goalIdx].status = .completed
            } else if snapshot.savingsGoals[goalIdx].status == .completed {
                snapshot.savingsGoals[goalIdx].status = .active
            }
            snapshot.savingsGoals[goalIdx].updatedAtEpochMs = nowMs
        }
        snapshot.exportedAtEpochMs = nowMs
        persistIfNeeded()
        return created
    }

    public func deleteSavingsContribution(id: Int64) {
        guard let idx = snapshot.savingsContributions.firstIndex(where: { $0.id == id }) else { return }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let item = snapshot.savingsContributions.remove(at: idx)
        let goalLedgerId = snapshot.savingsGoals.first(where: { $0.id == item.goalId })?.ledgerId
        recordTombstone(entityType: .savingsContribution, entityKey: String(id), deletedAtEpochMs: nowMs, ledgerId: goalLedgerId)
        if let gIdx = snapshot.savingsGoals.firstIndex(where: { $0.id == item.goalId }),
           snapshot.savingsGoals[gIdx].linkedAccountId == nil {
            let updatedSaved = max(snapshot.savingsGoals[gIdx].savedAmountCents - item.amountCents, 0)
            snapshot.savingsGoals[gIdx].savedAmountCents = updatedSaved
            if updatedSaved >= snapshot.savingsGoals[gIdx].targetAmountCents {
                snapshot.savingsGoals[gIdx].status = .completed
            } else if snapshot.savingsGoals[gIdx].status == .completed {
                snapshot.savingsGoals[gIdx].status = .active
            }
            snapshot.savingsGoals[gIdx].updatedAtEpochMs = nowMs
        }
        snapshot.exportedAtEpochMs = nowMs
        persistIfNeeded()
    }

    // MARK: - Phase 5: Shared Ledger Members

    @discardableResult
    public func upsertLedgerMember(_ member: LedgerMember) throws -> LedgerMember {
        let trimmed = member.name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            throw SaifuStoreError.validationFailed("成员名称不能为空")
        }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        var sanitized = member
        sanitized.name = trimmed
        sanitized.updatedAtEpochMs = nowMs
        if let idx = snapshot.ledgerMembers.firstIndex(where: { $0.id == sanitized.id && sanitized.id > 0 }) {
            sanitized.createdAtEpochMs = snapshot.ledgerMembers[idx].createdAtEpochMs
            snapshot.ledgerMembers[idx] = sanitized
        } else {
            let nextId = nextEntityId(existingIds: snapshot.ledgerMembers.map(\.id), entityType: .ledgerMember)
            sanitized.id = nextId
            sanitized.createdAtEpochMs = nowMs
            snapshot.ledgerMembers.append(sanitized)
        }
        snapshot.exportedAtEpochMs = nowMs
        persistIfNeeded()
        return sanitized
    }

    public func archiveLedgerMember(id: Int64, archived: Bool) {
        guard let idx = snapshot.ledgerMembers.firstIndex(where: { $0.id == id }) else { return }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        snapshot.ledgerMembers[idx].isArchived = archived
        snapshot.ledgerMembers[idx].updatedAtEpochMs = nowMs
        snapshot.exportedAtEpochMs = nowMs
        persistIfNeeded()
    }

    public func deleteLedgerMember(id: Int64) {
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        if let existing = snapshot.ledgerMembers.first(where: { $0.id == id }) {
            snapshot.ledgerMembers.removeAll { $0.id == id }
            recordTombstone(entityType: .ledgerMember, entityKey: String(id), deletedAtEpochMs: nowMs, ledgerId: existing.ledgerId)
            snapshot.exportedAtEpochMs = nowMs
            persistIfNeeded()
        }
    }

    // MARK: - Phase 3: Batch Bill Import (F17)

    @discardableResult
    public func importBillItems(
        _ items: [ImportedBillItem],
        accountId: Int64,
        ledgerId: Int64 = Transaction.defaultLedgerId,
        categoryOverrides: [String: Int64] = [:]
    ) throws -> Int {
        guard let account = snapshot.accounts.first(where: { $0.id == accountId }) else {
            throw SaifuStoreError.accountNotFound(accountId)
        }
        guard !items.isEmpty else { return 0 }

        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let fallbackExpenseCatId = snapshot.categories
            .first(where: { $0.type == .expense && !$0.isArchived && $0.parentId == nil })?.id ?? 1
        let fallbackIncomeCatId = snapshot.categories
            .first(where: { $0.type == .income && !$0.isArchived && $0.parentId == nil })?.id ?? 101

        let accountsMap = accountsByIdMap
        let ratesMap = currencyRatesMap
        var nextId = nextEntityId(existingIds: snapshot.transactions.map(\.id), entityType: .transaction)
        var staged: [Transaction] = []
        var totalDeltas: [Int64: Int64] = [:]

        for item in items {
            guard item.type == .expense || item.type == .income else { continue }
            let resolvedCatId = categoryOverrides[item.externalId]
                ?? item.suggestedCategoryId
                ?? (item.type == .expense ? fallbackExpenseCatId : fallbackIncomeCatId)

            let effectiveCurrency = item.currencyCode.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                ? account.currencyCode
                : item.currencyCode.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
            let tx = Transaction(
                id: nextId,
                ledgerId: ledgerId,
                type: item.type,
                amountCents: item.amountCents,
                currencyCode: effectiveCurrency,
                categoryId: resolvedCatId,
                accountId: accountId,
                occurredAtEpochMs: item.occurredAtEpochMs,
                note: item.note,
                createdAtEpochMs: nowMs,
                updatedAtEpochMs: nowMs,
                externalId: item.externalId
            )
            if let err = BalanceDeltaCalculator.validateTransaction(tx) {
                throw SaifuStoreError.validationFailed(err)
            }
            for (accId, delta) in BalanceDeltaCalculator.deltasForInsert(tx, accountsById: accountsMap, rates: ratesMap) {
                totalDeltas[accId, default: 0] += delta
            }
            staged.append(tx)
            nextId += 1
        }

        guard !staged.isEmpty else { return 0 }
        applyAccountDeltas(totalDeltas, nowMs: nowMs)
        snapshot.transactions.append(contentsOf: staged)
        snapshot.exportedAtEpochMs = nowMs
        persistIfNeeded()
        return staged.count
    }

    // MARK: - Backup & Demo Data

    public func exportJson(passphrase: String? = nil) throws -> String {
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        var copy = snapshot
        copy.schemaVersion = BackupSnapshot.currentSchemaVersion
        copy.exportedAtEpochMs = nowMs
        let trimmedSecret = passphrase?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !trimmedSecret.isEmpty {
            return try SnapshotCryptoCodec.encryptSnapshot(copy, passphrase: trimmedSecret, nowEpochMs: nowMs)
        }
        return try JsonBackupCodec.encode(copy)
    }

    public func restoreFromJson(_ rawJson: String, passphrase: String? = nil) throws {
        let trimmedSecret = passphrase?.trimmingCharacters(in: .whitespacesAndNewlines)
        let decoded = try SnapshotCryptoCodec.decryptSnapshot(
            rawJson,
            passphrase: (trimmedSecret?.isEmpty == false) ? trimmedSecret : nil
        )
        self.snapshot = decoded
        self.loadError = nil
        self.persistenceSuspended = false
        ensurePhase3Defaults(nowMs: Int64(Date().timeIntervalSince1970 * 1000))
        persistIfNeeded()
    }

    public func loadDemoData() {
        self.snapshot = DefaultSeedData.createDemoSnapshot()
        self.loadError = nil
        self.persistenceSuspended = false
        persistIfNeeded()
    }

    public func exportCsv() -> String {
        CsvBackupCodec.exportTransactionsCsv(
            transactions: snapshot.transactions,
            categories: snapshot.categories,
            accounts: snapshot.accounts,
            tags: snapshot.tags
        )
    }

    // MARK: - Helpers

    private var accountsByIdMap: [Int64: Account] {
        Dictionary(uniqueKeysWithValues: snapshot.accounts.map { ($0.id, $0) })
    }

    private var currencyRatesMap: [String: CurrencyRate] {
        Dictionary(uniqueKeysWithValues: snapshot.currencyRates.map { ($0.currencyCode.uppercased(), $0) })
    }

    private func ensurePhase3Defaults(nowMs: Int64) {
        if snapshot.ledgers.isEmpty {
            snapshot.ledgers = DefaultSeedData.defaultLedgers(nowEpochMs: nowMs)
        }
        if !snapshot.ledgers.contains(where: { !$0.isArchived }) {
            snapshot.ledgers[0].isArchived = false
        }
        if !snapshot.ledgers.contains(where: { $0.isDefault && !$0.isArchived }) {
            if let firstActiveIdx = snapshot.ledgers.firstIndex(where: { !$0.isArchived }) {
                for i in snapshot.ledgers.indices {
                    snapshot.ledgers[i].isDefault = (i == firstActiveIdx)
                }
            }
        }
        if snapshot.currencyRates.isEmpty {
            snapshot.currencyRates = CurrencyConverter.defaultCurrencies(nowEpochMs: nowMs)
        } else if !snapshot.currencyRates.contains(where: { $0.currencyCode.uppercased() == CurrencyConverter.defaultCurrency }) {
            snapshot.currencyRates.insert(
                CurrencyRate(
                    currencyCode: CurrencyConverter.defaultCurrency,
                    displayName: "人民币",
                    symbol: "¥",
                    rateToCny: 1.0,
                    updatedAtEpochMs: nowMs
                ),
                at: 0
            )
        }
    }

    private func nextEntityId(existingIds: [Int64], entityType: SyncEntityType) -> Int64 {
        let maxExisting = existingIds.max() ?? 0
        let maxTombstone = snapshot.tombstones
            .filter { $0.entityType == entityType }
            .compactMap { Int64($0.entityKey) }
            .max() ?? 0
        return max(maxExisting, maxTombstone) + 1
    }

    private func recordTombstone(
        entityType: SyncEntityType,
        entityKey: String,
        deletedAtEpochMs: Int64,
        ledgerId: Int64? = nil
    ) {
        if let idx = snapshot.tombstones.firstIndex(where: {
            $0.entityType == entityType && $0.entityKey == entityKey
        }) {
            if deletedAtEpochMs >= snapshot.tombstones[idx].deletedAtEpochMs {
                snapshot.tombstones[idx].deletedAtEpochMs = deletedAtEpochMs
                if let ledgerId {
                    snapshot.tombstones[idx].ledgerId = ledgerId
                }
            }
        } else {
            snapshot.tombstones.append(SyncTombstone(
                entityType: entityType,
                entityKey: entityKey,
                deletedAtEpochMs: deletedAtEpochMs,
                ledgerId: ledgerId
            ))
        }
    }

    private func applyAccountDeltas(_ deltas: [Int64: Int64], nowMs: Int64) {
        for (accountId, delta) in deltas {
            if let idx = snapshot.accounts.firstIndex(where: { $0.id == accountId }) {
                snapshot.accounts[idx].balanceCents += delta
                snapshot.accounts[idx].updatedAtEpochMs = nowMs
            }
        }
    }

    private func persistIfNeeded() {
        guard let url = storageURL, !persistenceSuspended else { return }
        do {
            let dir = url.deletingLastPathComponent()
            try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            let json = try JsonBackupCodec.encode(snapshot)
            try json.write(to: url, atomically: true, encoding: .utf8)
            lastPersistenceError = nil
        } catch {
            lastPersistenceError = "本地数据保存失败：\(error.localizedDescription)"
        }
    }
}
