package com.saifu.domain.usecase

import com.saifu.domain.model.Account
import com.saifu.domain.model.AccountType
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class BalanceDeltaCalculatorTest {

    @Test
    fun `validates transactions across types`() {
        val validExpense = Transaction(type = TransactionType.EXPENSE, amountCents = 100L, categoryId = 1L, accountId = 1L, occurredAtEpochMs = 1L)
        assertNull(BalanceDeltaCalculator.validateTransaction(validExpense))

        val zeroAmount = validExpense.copy(amountCents = 0L)
        assertNotNull(BalanceDeltaCalculator.validateTransaction(zeroAmount))

        val missingCategory = validExpense.copy(categoryId = null)
        assertNotNull(BalanceDeltaCalculator.validateTransaction(missingCategory))

        val sameAccountTransfer = Transaction(type = TransactionType.TRANSFER, amountCents = 500L, accountId = 1L, toAccountId = 1L, occurredAtEpochMs = 1L)
        assertNotNull(BalanceDeltaCalculator.validateTransaction(sameAccountTransfer))

        val validTransfer = sameAccountTransfer.copy(toAccountId = 2L)
        assertNull(BalanceDeltaCalculator.validateTransaction(validTransfer))
    }

    @Test
    fun `computes exact deltas for insert delete and update across type changes`() {
        val expense = Transaction(id = 1L, type = TransactionType.EXPENSE, amountCents = 2000L, categoryId = 1L, accountId = 1L, occurredAtEpochMs = 1L)
        assertEquals(mapOf(1L to -2000L), BalanceDeltaCalculator.deltasForInsert(expense))
        assertEquals(mapOf(1L to 2000L), BalanceDeltaCalculator.deltasForDelete(expense))

        // Change expense ¥20 from acc 1 into transfer ¥50 from acc 2 to acc 3
        val updatedTransfer = Transaction(id = 1L, type = TransactionType.TRANSFER, amountCents = 5000L, accountId = 2L, toAccountId = 3L, occurredAtEpochMs = 1L)
        val diff = BalanceDeltaCalculator.deltasForUpdate(expense, updatedTransfer)
        assertEquals(mapOf(1L to 2000L, 2L to -5000L, 3L to 5000L), diff)
    }

    @Test
    fun `computes net worth separating positive assets liabilities and excluding archived or opted out accounts`() {
        val accounts = listOf(
            Account(id = 1L, name = "银行卡", type = AccountType.DEBIT_CARD, balanceCents = 500_000L),
            Account(id = 2L, name = "微信", type = AccountType.DIGITAL_WALLET, balanceCents = 50_000L),
            Account(id = 3L, name = "信用卡", type = AccountType.CREDIT_CARD, balanceCents = -120_000L),
            Account(id = 4L, name = "归档账户", type = AccountType.CASH, balanceCents = 99_900L, isArchived = true),
            Account(id = 5L, name = "公积金(不计入)", type = AccountType.OTHER, balanceCents = 300_000L, includeInNetWorth = false)
        )
        val nw = BalanceDeltaCalculator.computeNetWorth(accounts)
        assertEquals(550_000L, nw.totalAssetsCents)
        assertEquals(120_000L, nw.totalLiabilitiesCents)
        assertEquals(430_000L, nw.netWorthCents)
    }
}
