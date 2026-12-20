package com.saifu.domain.usecase

import com.saifu.domain.model.Account
import com.saifu.domain.model.CurrencyRate
import com.saifu.domain.model.NetWorthSummary
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionType
import com.saifu.domain.util.CurrencyConverter

object BalanceDeltaCalculator {

    fun validateTransaction(tx: Transaction): String? {
        if (tx.amountCents <= 0L) return "金额必须大于 0"
        if (tx.accountId <= 0L) return "请选择账户"
        return when (tx.type) {
            TransactionType.EXPENSE, TransactionType.INCOME -> {
                if (tx.categoryId == null || tx.categoryId <= 0L) "请选择分类" else null
            }
            TransactionType.TRANSFER -> {
                if (tx.toAccountId == null || tx.toAccountId <= 0L) {
                    "请选择转入账户"
                } else if (tx.toAccountId == tx.accountId) {
                    "转出账户和转入账户不能相同"
                } else {
                    null
                }
            }
            TransactionType.REFUND -> {
                if (tx.relatedTransactionId == null || tx.relatedTransactionId <= 0L) {
                    "退款必须关联原支出账单"
                } else {
                    null
                }
            }
        }
    }

    fun validateRefundOffset(
        originalExpense: Transaction,
        existingOffsets: List<Transaction>,
        newOffsetAmountCents: Long,
        excludeOffsetId: Long? = null
    ): String? {
        if (originalExpense.type != TransactionType.EXPENSE) {
            return "仅支持对支出账单进行退款或报销关联"
        }
        if (newOffsetAmountCents <= 0L) {
            return "金额必须大于 0"
        }
        val alreadyOffset = existingOffsets
            .filter { it.id != excludeOffsetId && it.type == TransactionType.REFUND && it.relatedTransactionId == originalExpense.id }
            .sumOf { it.amountCents }
        val remaining = originalExpense.amountCents - alreadyOffset
        if (newOffsetAmountCents > remaining) {
            return "累计退款/报销金额不能超过原支出（剩余可退/可报销 ${com.saifu.domain.util.MoneyFormatter.formatCents(remaining.coerceAtLeast(0L))}）"
        }
        return null
    }

    fun deltasForInsert(tx: Transaction): Map<Long, Long> {
        return when (tx.type) {
            TransactionType.EXPENSE -> mapOf(tx.accountId to -tx.amountCents)
            TransactionType.INCOME -> mapOf(tx.accountId to tx.amountCents)
            TransactionType.REFUND -> mapOf(tx.accountId to tx.amountCents)
            TransactionType.TRANSFER -> {
                val targetId = requireNotNull(tx.toAccountId) { "Transfer requires toAccountId" }
                if (targetId == tx.accountId) emptyMap()
                else mapOf(
                    tx.accountId to -tx.amountCents,
                    targetId to tx.amountCents
                )
            }
        }
    }

    fun deltasForDelete(tx: Transaction): Map<Long, Long> {
        return deltasForInsert(tx).mapValues { (_, delta) -> -delta }
    }

    fun deltasForUpdate(oldTx: Transaction, newTx: Transaction): Map<Long, Long> {
        val merged = mutableMapOf<Long, Long>()
        for ((accountId, delta) in deltasForDelete(oldTx)) {
            merged[accountId] = (merged[accountId] ?: 0L) + delta
        }
        for ((accountId, delta) in deltasForInsert(newTx)) {
            merged[accountId] = (merged[accountId] ?: 0L) + delta
        }
        return merged.filterValues { it != 0L }
    }

    fun computeNetWorth(
        accounts: List<Account>,
        rates: Map<String, CurrencyRate> = emptyMap(),
        baseCurrencyCode: String = CurrencyConverter.DEFAULT_CURRENCY
    ): NetWorthSummary {
        var totalAssets = 0L
        var totalLiabilities = 0L
        for (account in accounts) {
            if (account.isArchived || !account.includeInNetWorth) continue
            val converted = CurrencyConverter.convertCents(
                amountCents = account.balanceCents,
                fromCurrency = account.currencyCode,
                toCurrency = baseCurrencyCode,
                rates = rates
            )
            if (converted >= 0L) {
                totalAssets += converted
            } else {
                totalLiabilities += -converted
            }
        }
        return NetWorthSummary(
            totalAssetsCents = totalAssets,
            totalLiabilitiesCents = totalLiabilities,
            netWorthCents = totalAssets - totalLiabilities
        )
    }
}
