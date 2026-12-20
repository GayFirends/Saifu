package com.saifu.domain.usecase

import com.saifu.domain.codec.CsvBackupCodec
import com.saifu.domain.codec.JsonBackupCodec
import com.saifu.domain.model.Account
import com.saifu.domain.model.AccountType
import com.saifu.domain.model.BackupSnapshot
import com.saifu.domain.model.Budget
import com.saifu.domain.model.Category
import com.saifu.domain.model.CategoryType
import com.saifu.domain.model.InstallmentPlan
import com.saifu.domain.model.RecurrenceFrequency
import com.saifu.domain.model.RecurringRule
import com.saifu.domain.model.ReimbursementStatus
import com.saifu.domain.model.SearchFilter
import com.saifu.domain.model.Tag
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

class Phase2AnalyticsAndBackupTest {

    private val utc = ZoneOffset.UTC

    private val categories = listOf(
        Category(1L, "餐饮", CategoryType.EXPENSE, "food", "#F97316", parentId = null),
        Category(11L, "外卖", CategoryType.EXPENSE, "food", "#FB923C", parentId = 1L),
        Category(12L, "咖啡饮品", CategoryType.EXPENSE, "coffee", "#D97706", parentId = 1L),
        Category(2L, "交通", CategoryType.EXPENSE, "transport", "#3B82F6", parentId = null),
        Category(101L, "工资", CategoryType.INCOME, "salary", "#059669", parentId = null)
    )

    private val accounts = listOf(
        Account(1L, "微信", AccountType.DIGITAL_WALLET, balanceCents = 100_000L),
        Account(2L, "招行储蓄卡", AccountType.DEBIT_CARD, balanceCents = 500_000L),
        Account(
            id = 4L,
            name = "招行信用卡",
            type = AccountType.CREDIT_CARD,
            balanceCents = -120_000L,
            creditLimitCents = 1_000_000L,
            billingDay = 5,
            repaymentDay = 23,
            reminderEnabled = true,
            reminderDaysBefore = 3
        )
    )

    private val tags = listOf(
        Tag(1L, "公司报销", "#2563EB"),
        Tag(2L, "出差", "#7C3AED")
    )

    private fun epoch(year: Int, month: Int, day: Int): Long =
        LocalDate.of(year, month, day).atTime(12, 0).toInstant(utc).toEpochMilli()

    @Test
    fun `refunds offset expense and category budgets without inflating income`() {
        val txs = listOf(
            // Sub-category 外卖 ¥100
            Transaction(1L, type = TransactionType.EXPENSE, amountCents = 10_000L, categoryId = 11L, accountId = 1L, occurredAtEpochMs = epoch(2026, 12, 10)),
            // Sub-category 咖啡 ¥50
            Transaction(2L, type = TransactionType.EXPENSE, amountCents = 5_000L, categoryId = 12L, accountId = 1L, occurredAtEpochMs = epoch(2026, 12, 11)),
            // Partial refund ¥30 linked to 外卖
            Transaction(3L, type = TransactionType.REFUND, amountCents = 3_000L, categoryId = 11L, accountId = 1L, relatedTransactionId = 1L, occurredAtEpochMs = epoch(2026, 12, 12)),
            // Income ¥1,000
            Transaction(4L, type = TransactionType.INCOME, amountCents = 100_000L, categoryId = 101L, accountId = 2L, occurredAtEpochMs = epoch(2026, 12, 5))
        )

        val summary = LedgerAnalytics.summarize(txs)
        // Net expense = 10000 + 5000 - 3000 = 12000; income stays 100000
        assertEquals(12_000L, summary.totalExpenseCents)
        assertEquals(100_000L, summary.totalIncomeCents)
        assertEquals(3_000L, summary.totalRefundOffsetCents)
        assertEquals(88_000L, summary.balanceCents)

        // Parent category budget (餐饮 id=1) rolls up sub-categories (11 & 12) minus refund (3000) = 12000
        val budgets = listOf(
            Budget(1L, yearMonth = "2026-12", categoryId = 1L, limitCents = 20_000L)
        )
        val progresses = LedgerAnalytics.calculateBudgetProgresses(budgets, txs, categories)
        assertEquals(12_000L, progresses.single().spentCents)
        assertEquals(8_000L, progresses.single().remainingCents)

        // Monthly stats with parent rollup vs sub-category breakdown
        val rolledUp = LedgerAnalytics.buildMonthlyStatistics(
            transactions = txs,
            categories = categories,
            yearMonth = YearMonth.of(2026, 12),
            targetType = TransactionType.EXPENSE,
            zoneId = utc,
            groupByParentCategory = true
        )
        assertEquals(12_000L, rolledUp.totalAmountCents)
        assertEquals(1, rolledUp.categoryStats.size)
        assertEquals(1L, rolledUp.categoryStats[0].categoryId)
        assertEquals(12_000L, rolledUp.categoryStats[0].amountCents)

        val breakdown = LedgerAnalytics.buildMonthlyStatistics(
            transactions = txs,
            categories = categories,
            yearMonth = YearMonth.of(2026, 12),
            targetType = TransactionType.EXPENSE,
            zoneId = utc,
            groupByParentCategory = false
        )
        assertEquals(12_000L, breakdown.totalAmountCents)
        assertEquals(2, breakdown.categoryStats.size)
        assertEquals(11L, breakdown.categoryStats[0].categoryId)
        assertEquals(7_000L, breakdown.categoryStats[0].amountCents)
        assertEquals(12L, breakdown.categoryStats[1].categoryId)
        assertEquals(5_000L, breakdown.categoryStats[1].amountCents)
    }

    @Test
    fun `filters by tag and reimbursement status and summarizes pending reimbursements`() {
        val txs = listOf(
            Transaction(
                id = 1L,
                type = TransactionType.EXPENSE,
                amountCents = 45_000L,
                categoryId = 2L,
                accountId = 4L,
                occurredAtEpochMs = epoch(2026, 12, 8),
                note = "高铁票",
                tagIds = listOf(1L, 2L),
                reimbursementStatus = ReimbursementStatus.PENDING
            ),
            Transaction(
                id = 2L,
                type = TransactionType.EXPENSE,
                amountCents = 20_000L,
                categoryId = 11L,
                accountId = 1L,
                occurredAtEpochMs = epoch(2026, 12, 9),
                note = "客户午餐",
                tagIds = listOf(1L),
                reimbursementStatus = ReimbursementStatus.REIMBURSED
            ),
            Transaction(
                id = 3L,
                type = TransactionType.REFUND,
                amountCents = 20_000L,
                categoryId = 11L,
                accountId = 2L,
                occurredAtEpochMs = epoch(2026, 12, 12),
                note = "报销入账",
                relatedTransactionId = 2L,
                reimbursementStatus = ReimbursementStatus.REIMBURSED
            )
        )

        val reimbSummary = LedgerAnalytics.summarizeReimbursements(txs)
        assertEquals(1, reimbSummary.pendingCount)
        assertEquals(45_000L, reimbSummary.pendingTotalCents)
        assertEquals(1, reimbSummary.reimbursedCount)
        assertEquals(20_000L, reimbSummary.reimbursedTotalCents)

        val details = LedgerAnalytics.toDetails(txs, categories, accounts, tags, txs)
        val byTag = LedgerAnalytics.filterTransactions(details, SearchFilter(tagId = 2L))
        assertEquals(1, byTag.size)
        assertEquals(1L, byTag.single().transaction.id)

        val byReimb = LedgerAnalytics.filterTransactions(details, SearchFilter(reimbursementStatus = ReimbursementStatus.PENDING))
        assertEquals(1, byReimb.size)
        assertEquals(1L, byReimb.single().transaction.id)

        // Text query matches tag name and parent category name
        val byTagQuery = LedgerAnalytics.filterTransactions(details, SearchFilter(query = "出差"))
        assertEquals(1, byTagQuery.size)
        assertEquals(1L, byTagQuery.single().transaction.id)
    }

    @Test
    fun `json backup v2 round-trips all phase 2 entities and CSV exports tags and reimbursement`() {
        val snapshot = BackupSnapshot(
            schemaVersion = BackupSnapshot.CURRENT_SCHEMA_VERSION,
            exportedAtEpochMs = epoch(2026, 12, 20),
            budgetStartDay = 15,
            accounts = accounts,
            categories = categories,
            budgets = listOf(Budget(1L, yearMonth = "2026-12", categoryId = 1L, limitCents = 200_000L)),
            tags = tags,
            recurringRules = listOf(
                RecurringRule(
                    id = 1L,
                    name = "月租",
                    type = TransactionType.EXPENSE,
                    amountCents = 300_000L,
                    categoryId = 2L,
                    accountId = 2L,
                    frequency = RecurrenceFrequency.MONTHLY,
                    dayOfMonth = 1,
                    startDateIso = "2026-12-01",
                    nextRunDateIso = "2027-01-01"
                )
            ),
            installmentPlans = listOf(
                InstallmentPlan(
                    id = 1L,
                    name = "耳机分期",
                    accountId = 4L,
                    categoryId = 1L,
                    totalPrincipalCents = 120_000L,
                    totalPeriods = 6,
                    completedPeriods = 1,
                    feePerPeriodCents = 0L,
                    startDateIso = "2026-11-10",
                    nextDueDateIso = "2026-12-10"
                )
            ),
            transactions = listOf(
                Transaction(
                    id = 1L,
                    type = TransactionType.EXPENSE,
                    amountCents = 15_000L,
                    categoryId = 11L,
                    accountId = 1L,
                    occurredAtEpochMs = epoch(2026, 12, 10),
                    note = "加班晚餐",
                    tagIds = listOf(1L, 2L),
                    reimbursementStatus = ReimbursementStatus.PENDING,
                    attachmentPaths = listOf("/files/attachments/receipt_1.jpg")
                )
            )
        )

        val encoded = JsonBackupCodec.encode(snapshot)
        val decoded = JsonBackupCodec.decode(encoded).getOrThrow()
        assertEquals(snapshot, decoded)
        assertEquals(BackupSnapshot.CURRENT_SCHEMA_VERSION, decoded.schemaVersion)
        assertEquals(2, decoded.tags.size)
        assertEquals(1, decoded.recurringRules.size)
        assertEquals(1, decoded.installmentPlans.size)

        val csv = CsvBackupCodec.exportTransactionsCsv(snapshot.transactions, categories, accounts, utc, tags)
        assertTrue(csv.contains("餐饮/外卖"))
        assertTrue(csv.contains("公司报销|出差"))
        assertTrue(csv.contains("待报销"))
    }
}
