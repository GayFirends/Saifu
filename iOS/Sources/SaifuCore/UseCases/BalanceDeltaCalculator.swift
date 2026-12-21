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
            guard let toId = tx.toAccountId, toId > 0 else {
                return "请选择转入账户"
            }
            if toId == tx.accountId {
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
            return "累计退款/报销金额不能超过原支出（剩余可退/可报销 \(MoneyFormatter.formatCents(max(remaining, 0)))）"
        }
        return nil
    }

    public static func deltasForInsert(_ tx: Transaction) -> [Int64: Int64] {
        switch tx.type {
        case .expense:
            return [tx.accountId: -tx.amountCents]
        case .income, .refund:
            return [tx.accountId: tx.amountCents]
        case .transfer:
            guard let targetId = tx.toAccountId, targetId != tx.accountId else {
                return [:]
            }
            return [
                tx.accountId: -tx.amountCents,
                targetId: tx.amountCents
            ]
        }
    }

    public static func deltasForDelete(_ tx: Transaction) -> [Int64: Int64] {
        deltasForInsert(tx).mapValues { -$0 }
    }

    public static func deltasForUpdate(oldTx: Transaction, newTx: Transaction) -> [Int64: Int64] {
        var merged: [Int64: Int64] = [:]
        for (accountId, delta) in deltasForDelete(oldTx) {
            merged[accountId, default: 0] += delta
        }
        for (accountId, delta) in deltasForInsert(newTx) {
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
