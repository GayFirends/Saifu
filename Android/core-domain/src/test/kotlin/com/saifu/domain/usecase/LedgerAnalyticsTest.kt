package com.saifu.domain.usecase

import com.saifu.domain.model.Account
import com.saifu.domain.model.AccountType
import com.saifu.domain.model.Budget
import com.saifu.domain.model.BudgetAlertLevel
import com.saifu.domain.model.Category
import com.saifu.domain.model.CategoryType
import com.saifu.domain.model.SearchFilter
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

class LedgerAnalyticsTest {

    private val utc = ZoneOffset.UTC

    private val categories = listOf(
        Category(1L, "餐饮", CategoryType.EXPENSE, "food", "#F97316"),
        Category(2L, "交通", CategoryType.EXPENSE, "transport", "#3B82F6"),
        Category(101L, "工资", CategoryType.INCOME, "salary", "#059669")
    )

    private val accounts = listOf(
        Account(1L, "微信", AccountType.DIGITAL_WALLET, balanceCents = 100_000L),
        Account(2L, "银行卡", AccountType.DEBIT_CARD, balanceCents = 500_000L)
    )

    private fun epoch(year: Int, month: Int, day: Int, hour: Int = 12): Long =
        LocalDate.of(year, month, day).atTime(hour, 0).toInstant(utc).toEpochMilli()

    @Test
    fun `summarizes expenses incomes transfers and groups by day`() {
        val txs = listOf(
            Transaction(1L, type = TransactionType.EXPENSE, amountCents = 3000L, categoryId = 1L, accountId = 1L, occurredAtEpochMs = epoch(2026, 12, 10, 12), note = "午饭"),
            Transaction(2L, type = TransactionType.EXPENSE, amountCents = 1000L, categoryId = 2L, accountId = 1L, occurredAtEpochMs = epoch(2026, 12, 10, 18), note = "地铁"),
            Transaction(3L, type = TransactionType.INCOME, amountCents = 100_000L, categoryId = 101L, accountId = 2L, occurredAtEpochMs = epoch(2026, 12, 5, 9), note = "工资"),
            Transaction(4L, type = TransactionType.TRANSFER, amountCents = 20_000L, accountId = 2L, toAccountId = 1L, occurredAtEpochMs = epoch(2026, 12, 6, 10), note = "转账")
        )
        val summary = LedgerAnalytics.summarize(txs)
        assertEquals(4000L, summary.totalExpenseCents)
        assertEquals(100_000L, summary.totalIncomeCents)
        assertEquals(96_000L, summary.balanceCents)
        assertEquals(4, summary.transactionCount)

        val details = LedgerAnalytics.toDetails(txs, categories, accounts)
        val groups = LedgerAnalytics.groupByDay(details, utc)
        assertEquals(3, groups.size)
        assertEquals(LocalDate.of(2026, 12, 10), groups[0].date)
        assertEquals(4000L, groups[0].totalExpenseCents)
        assertEquals(2, groups[0].items.size)
    }

    @Test
    fun `calculates monthly statistics and budget alert levels accurately`() {
        val txs = listOf(
            Transaction(1L, type = TransactionType.EXPENSE, amountCents = 85_000L, categoryId = 1L, accountId = 1L, occurredAtEpochMs = epoch(2026, 12, 10)),
            Transaction(2L, type = TransactionType.EXPENSE, amountCents = 15_000L, categoryId = 2L, accountId = 1L, occurredAtEpochMs = epoch(2026, 12, 15))
        )

        val stats = LedgerAnalytics.buildMonthlyStatistics(
            transactions = txs,
            categories = categories,
            yearMonth = YearMonth.of(2026, 12),
            targetType = TransactionType.EXPENSE,
            zoneId = utc
        )
        assertEquals(100_000L, stats.totalAmountCents)
        assertEquals(2, stats.categoryStats.size)
        assertEquals(85.0f, stats.categoryStats[0].percentage, 0.01f)
        assertEquals(15.0f, stats.categoryStats[1].percentage, 0.01f)
        assertEquals(31, stats.trendBuckets.size)

        val budgets = listOf(
            Budget(1L, yearMonth = "2026-12", categoryId = null, limitCents = 200_000L), // 50% -> NORMAL
            Budget(2L, yearMonth = "2026-12", categoryId = 1L, limitCents = 100_000L),   // 85% -> WARNING
            Budget(3L, yearMonth = "2026-12", categoryId = 2L, limitCents = 10_000L)     // 150% -> EXCEEDED
        )
        val progresses = LedgerAnalytics.calculateBudgetProgresses(budgets, txs, categories)
        assertEquals(BudgetAlertLevel.NORMAL, progresses[0].alertLevel)
        assertEquals(BudgetAlertLevel.WARNING, progresses[1].alertLevel)
        assertEquals(BudgetAlertLevel.EXCEEDED, progresses[2].alertLevel)
        assertEquals(-5_000L, progresses[2].remainingCents)
    }

    @Test
    fun `filters transactions by query type category and account`() {
        val txs = listOf(
            Transaction(1L, type = TransactionType.EXPENSE, amountCents = 3500L, categoryId = 1L, accountId = 1L, occurredAtEpochMs = epoch(2026, 12, 10), note = "拉面"),
            Transaction(2L, type = TransactionType.INCOME, amountCents = 100_000L, categoryId = 101L, accountId = 2L, occurredAtEpochMs = epoch(2026, 12, 5), note = "十二月薪资")
        )
        val details = LedgerAnalytics.toDetails(txs, categories, accounts)
        val matched = LedgerAnalytics.filterTransactions(
            details,
            SearchFilter(query = "拉面", type = TransactionType.EXPENSE, categoryId = 1L, accountId = 1L)
        )
        assertEquals(1, matched.size)
        assertEquals(1L, matched[0].transaction.id)
    }
}
