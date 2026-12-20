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

/// Offline-first local repository persisting the full Schema v3 state atomically as JSON.
/// Guarantees transactional balance updates on every transaction insert/update/delete.
public final class SaifuDataStore {
    public private(set) var snapshot: BackupSnapshot
    private let storageURL: URL?

    public init(storageURL: URL? = nil) {
        self.storageURL = storageURL
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)

        if let url = storageURL,
           FileManager.default.fileExists(atPath: url.path),
           let raw = try? String(contentsOf: url, encoding: .utf8),
           let decoded = try? JsonBackupCodec.decode(raw) {
            self.snapshot = decoded
        } else {
            self.snapshot = BackupSnapshot(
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
            persistIfNeeded()
        }
    }

    // MARK: - Transactions (Atomic Balance Linkage)

    @discardableResult
    public func addTransaction(_ tx: Transaction) throws -> Transaction {
        if let error = BalanceDeltaCalculator.validateTransaction(tx) {
            throw SaifuStoreError.validationFailed(error)
        }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let nextId = (snapshot.transactions.map(\.id).max() ?? 0) + 1
        var created = tx
        created.id = nextId
        if created.createdAtEpochMs == 0 { created.createdAtEpochMs = nowMs }
        created.updatedAtEpochMs = nowMs

        applyAccountDeltas(BalanceDeltaCalculator.deltasForInsert(created), nowMs: nowMs)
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

        applyAccountDeltas(BalanceDeltaCalculator.deltasForUpdate(oldTx: oldTx, newTx: newTx), nowMs: nowMs)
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
        applyAccountDeltas(BalanceDeltaCalculator.deltasForDelete(oldTx), nowMs: nowMs)
        snapshot.transactions.remove(at: index)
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
            persistIfNeeded()
            return updated
        } else {
            let nextId = (snapshot.accounts.map(\.id).max() ?? 0) + 1
            var created = account
            created.id = nextId
            created.sortOrder = snapshot.accounts.count + 1
            created.createdAtEpochMs = nowMs
            created.updatedAtEpochMs = nowMs
            snapshot.accounts.append(created)
            persistIfNeeded()
            return created
        }
    }

    // MARK: - Budgets & Payday Setting

    public func setBudgetStartDay(_ day: Int) {
        snapshot.budgetStartDay = BudgetCycleCalculator.normalizeStartDay(day)
        persistIfNeeded()
    }

    public func upsertBudget(yearMonth: String, categoryId: Int64?, limitCents: Int64) {
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        if let idx = snapshot.budgets.firstIndex(where: { $0.yearMonth == yearMonth && $0.categoryId == categoryId }) {
            snapshot.budgets[idx].limitCents = max(limitCents, 0)
            snapshot.budgets[idx].updatedAtEpochMs = nowMs
        } else {
            let nextId = (snapshot.budgets.map(\.id).max() ?? 0) + 1
            snapshot.budgets.append(Budget(
                id: nextId,
                yearMonth: yearMonth,
                categoryId: categoryId,
                limitCents: max(limitCents, 0),
                updatedAtEpochMs: nowMs
            ))
        }
        persistIfNeeded()
    }

    // MARK: - Backup & Demo Data

    public func exportJson() throws -> String {
        var copy = snapshot
        copy.schemaVersion = BackupSnapshot.currentSchemaVersion
        copy.exportedAtEpochMs = Int64(Date().timeIntervalSince1970 * 1000)
        return try JsonBackupCodec.encode(copy)
    }

    public func restoreFromJson(_ rawJson: String) throws {
        let decoded = try JsonBackupCodec.decode(rawJson)
        self.snapshot = decoded
        persistIfNeeded()
    }

    public func loadDemoData() {
        self.snapshot = DefaultSeedData.createDemoSnapshot()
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

    private func applyAccountDeltas(_ deltas: [Int64: Int64], nowMs: Int64) {
        for (accountId, delta) in deltas {
            if let idx = snapshot.accounts.firstIndex(where: { $0.id == accountId }) {
                snapshot.accounts[idx].balanceCents += delta
                snapshot.accounts[idx].updatedAtEpochMs = nowMs
            }
        }
    }

    private func persistIfNeeded() {
        guard let url = storageURL else { return }
        do {
            let dir = url.deletingLastPathComponent()
            try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            let json = try JsonBackupCodec.encode(snapshot)
            try json.write(to: url, atomically: true, encoding: .utf8)
        } catch {
            // Best-effort persistence in offline store
        }
    }
}
