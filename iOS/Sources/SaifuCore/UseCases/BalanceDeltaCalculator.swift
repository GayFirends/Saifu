import Foundation

public enum BalanceDeltaCalculator {

    public static func validateTransaction(_ tx: Transaction) -> String? {
        if tx.amountCents <= 0 { return "金额必须大于 0" }
        if tx.accountId <= 0 { return "请选择账户" }
        switch tx.type {
        case .expense, .income:
            if tx.categoryId == nil || (tx.categoryId ?? 0) <= 0 {
                return "请选择分类"
            }
            return nil
        case .transfer:
            let isSharedSettlement = tx.paidByMemberId != nil && !tx.splits.isEmpty
            guard let toId = tx.toAccountId, toId > 0 else {
                return "请选择转入账户"
            }
            if toId == tx.accountId && !isSharedSettlement {
                return "转出账户和转入账户不能相同"
            }
            return nil
        case .refund:
            guard let relatedId = tx.relatedTransactionId, relatedId > 0 else {
                return "退款必须关联原支出账单"
            }
            return nil
        }
    }

    public static func validateRefundOffset(
        originalExpense: Transaction,
        existingOffsets: [Transaction],
        newOffsetAmountCents: Int64,
        excludeOffsetId: Int64? = nil
    ) -> String? {
        if originalExpense.type != .expense {
            return "仅支持对支出账单进行退款或报销关联"
        }
        if newOffsetAmountCents <= 0 {
            return "金额必须大于 0"
        }
        let alreadyOffset = existingOffsets
            .filter { $0.id != excludeOffsetId && $0.type == .refund && $0.relatedTransactionId == originalExpense.id }
            .reduce(Int64(0)) { $0 + $1.amountCents }
        let remaining = originalExpense.amountCents - alreadyOffset
        if newOffsetAmountCents > remaining {
            let formatted = CurrencyConverter.formatCents(max(remaining, 0), currencyCode: originalExpense.currencyCode)
            return "累计退款/报销金额不能超过原支出（剩余可退/可报销 \(formatted)）"
        }
        return nil
    }

    private static func convertForAccount(
        amountCents: Int64,
        txCurrency: String,
        accountId: Int64,
        accountsById: [Int64: Account],
        rates: [String: CurrencyRate]
    ) -> Int64 {
        guard let accountCurrency = accountsById[accountId]?.currencyCode else {
            return amountCents
        }
        if accountCurrency.caseInsensitiveCompare(txCurrency) == .orderedSame {
            return amountCents
        }
        return CurrencyConverter.convertCents(
            amountCents: amountCents,
            fromCurrency: txCurrency,
            toCurrency: accountCurrency,
            rates: rates
        )
    }

    public static func deltasForInsert(
        _ tx: Transaction,
        accountsById: [Int64: Account] = [:],
        rates: [String: CurrencyRate] = [:]
    ) -> [Int64: Int64] {
        switch tx.type {
        case .expense:
            let delta = convertForAccount(
                amountCents: tx.amountCents,
                txCurrency: tx.currencyCode,
                accountId: tx.accountId,
                accountsById: accountsById,
                rates: rates
            )
            return [tx.accountId: -delta]
        case .income, .refund:
            let delta = convertForAccount(
                amountCents: tx.amountCents,
                txCurrency: tx.currencyCode,
                accountId: tx.accountId,
                accountsById: accountsById,
                rates: rates
            )
            return [tx.accountId: delta]
        case .transfer:
            guard let targetId = tx.toAccountId, targetId != tx.accountId else {
                return [:]
            }
            let outDelta = convertForAccount(
                amountCents: tx.amountCents,
                txCurrency: tx.currencyCode,
                accountId: tx.accountId,
                accountsById: accountsById,
                rates: rates
            )
            let inDelta = convertForAccount(
                amountCents: tx.amountCents,
                txCurrency: tx.currencyCode,
                accountId: targetId,
                accountsById: accountsById,
                rates: rates
            )
            return [
                tx.accountId: -outDelta,
                targetId: inDelta
            ]
        }
    }

    public static func deltasForDelete(
        _ tx: Transaction,
        accountsById: [Int64: Account] = [:],
        rates: [String: CurrencyRate] = [:]
    ) -> [Int64: Int64] {
        deltasForInsert(tx, accountsById: accountsById, rates: rates).mapValues { -$0 }
    }

    public static func deltasForUpdate(
        oldTx: Transaction,
        newTx: Transaction,
        accountsById: [Int64: Account] = [:],
        rates: [String: CurrencyRate] = [:]
    ) -> [Int64: Int64] {
        var merged: [Int64: Int64] = [:]
        for (accountId, delta) in deltasForDelete(oldTx, accountsById: accountsById, rates: rates) {
            merged[accountId, default: 0] += delta
        }
        for (accountId, delta) in deltasForInsert(newTx, accountsById: accountsById, rates: rates) {
            merged[accountId, default: 0] += delta
        }
        return merged.filter { $0.value != 0 }
    }

    public static func computeNetWorth(
        accounts: [Account],
        rates: [String: CurrencyRate] = [:],
        baseCurrencyCode: String = CurrencyConverter.defaultCurrency
    ) -> NetWorthSummary {
        var totalAssets: Int64 = 0
        var totalLiabilities: Int64 = 0
        for account in accounts where !account.isArchived && account.includeInNetWorth {
            let converted = CurrencyConverter.convertCents(
                amountCents: account.balanceCents,
                fromCurrency: account.currencyCode,
                toCurrency: baseCurrencyCode,
                rates: rates
            )
            if converted >= 0 {
                totalAssets += converted
            } else {
                totalLiabilities += -converted
            }
        }
        return NetWorthSummary(
            totalAssetsCents: totalAssets,
            totalLiabilitiesCents: totalLiabilities,
            netWorthCents: totalAssets - totalLiabilities
        )
    }
}
