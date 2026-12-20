package com.saifu.domain.usecase

import com.saifu.domain.model.Account
import com.saifu.domain.model.Budget
import com.saifu.domain.model.BudgetAlertLevel
import com.saifu.domain.model.BudgetProgress
import com.saifu.domain.model.Category
import com.saifu.domain.model.CategoryStat
import com.saifu.domain.model.DailySummary
import com.saifu.domain.model.DayTransactionGroup
import com.saifu.domain.model.LedgerSummary
import com.saifu.domain.model.ReimbursementStatus
import com.saifu.domain.model.ReimbursementSummary
import com.saifu.domain.model.SearchFilter
import com.saifu.domain.model.StatisticsReport
import com.saifu.domain.model.Tag
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionDetail
import com.saifu.domain.model.TransactionType
import com.saifu.domain.model.TrendBucket
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.roundToInt

object LedgerAnalytics {

    fun toDetails(
        transactions: List<Transaction>,
        categories: List<Category>,
        accounts: List<Account>,
        tags: List<Tag> = emptyList(),
        allTransactionsForLinking: List<Transaction> = transactions
    ): List<TransactionDetail> {
        val categoryMap = categories.associateBy { it.id }
        val accountMap = accounts.associateBy { it.id }
        val tagMap = tags.associateBy { it.id }
        val txById = allTransactionsForLinking.associateBy { it.id }
        val refundSumByOriginalId = allTransactionsForLinking
            .filter { it.type == TransactionType.REFUND && it.relatedTransactionId != null }
            .groupBy { it.relatedTransactionId!! }
            .mapValues { (_, list) -> list.sumOf { it.amountCents } }

        return transactions.map { tx ->
            val cat = tx.categoryId?.let { categoryMap[it] }
            val parentCat = cat?.parentId?.let { categoryMap[it] }
            val resolvedTags = tx.tagIds.mapNotNull { tagMap[it] }
            val refunded = if (tx.type == TransactionType.EXPENSE) {
                refundSumByOriginalId[tx.id] ?: 0L
            } else {
                0L
            }
            val relatedOrig = tx.relatedTransactionId?.let { txById[it] }
            TransactionDetail(
                transaction = tx,
                category = cat,
                parentCategory = parentCat,
                account = accountMap[tx.accountId],
                toAccount = tx.toAccountId?.let { accountMap[it] },
                tags = resolvedTags,
                refundedCents = refunded,
                relatedOriginalTransaction = relatedOrig
            )
        }
    }

    fun summarize(transactions: List<Transaction>): LedgerSummary {
        var rawExpense = 0L
        var refundOffset = 0L
        var income = 0L
        for (tx in transactions) {
            when (tx.type) {
                TransactionType.EXPENSE -> rawExpense += tx.amountCents
                TransactionType.REFUND -> refundOffset += tx.amountCents
                TransactionType.INCOME -> income += tx.amountCents
                TransactionType.TRANSFER -> Unit
            }
        }
        val netExpense = (rawExpense - refundOffset).coerceAtLeast(0L)
        return LedgerSummary(
            totalExpenseCents = netExpense,
            totalIncomeCents = income,
            balanceCents = income - netExpense,
            transactionCount = transactions.size,
            totalRefundOffsetCents = refundOffset
        )
    }

    fun summarizeReimbursements(transactions: List<Transaction>): ReimbursementSummary {
        val offsetsByOrig = transactions
            .filter { it.type == TransactionType.REFUND && it.relatedTransactionId != null }
            .groupBy { it.relatedTransactionId!! }
            .mapValues { (_, list) -> list.sumOf { it.amountCents } }

        var pendingCount = 0
        var pendingTotal = 0L
        var reimbursedCount = 0
        var reimbursedTotal = 0L

        for (tx in transactions) {
            if (tx.type != TransactionType.EXPENSE) continue
            when (tx.reimbursementStatus) {
                ReimbursementStatus.PENDING -> {
                    pendingCount++
                    val alreadyRefunded = offsetsByOrig[tx.id] ?: 0L
                    pendingTotal += (tx.amountCents - alreadyRefunded).coerceAtLeast(0L)
                }
                ReimbursementStatus.REIMBURSED -> {
                    reimbursedCount++
                    reimbursedTotal += tx.amountCents
                }
                ReimbursementStatus.NONE -> Unit
            }
        }
        return ReimbursementSummary(
            pendingCount = pendingCount,
            pendingTotalCents = pendingTotal,
            reimbursedCount = reimbursedCount,
            reimbursedTotalCents = reimbursedTotal
        )
    }

    fun groupByDay(
        details: List<TransactionDetail>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<DayTransactionGroup> {
        return details
            .sortedByDescending { it.transaction.occurredAtEpochMs }
            .groupBy { detail ->
                Instant.ofEpochMilli(detail.transaction.occurredAtEpochMs)
                    .atZone(zoneId)
                    .toLocalDate()
            }
            .entries
            .sortedByDescending { it.key }
            .map { (date, items) ->
                var dayRawExpense = 0L
                var dayRefund = 0L
                var dayIncome = 0L
                for (item in items) {
                    when (item.transaction.type) {
                        TransactionType.EXPENSE -> dayRawExpense += item.transaction.amountCents
                        TransactionType.REFUND -> dayRefund += item.transaction.amountCents
                        TransactionType.INCOME -> dayIncome += item.transaction.amountCents
                        TransactionType.TRANSFER -> Unit
                    }
                }
                DayTransactionGroup(
                    date = date,
                    totalExpenseCents = (dayRawExpense - dayRefund).coerceAtLeast(0L),
                    totalIncomeCents = dayIncome,
                    items = items
                )
            }
    }

    fun dailySummariesForMonth(
        transactions: List<Transaction>,
        yearMonth: YearMonth,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Map<LocalDate, DailySummary> {
        val rawExpenses = mutableMapOf<LocalDate, Long>()
        val refunds = mutableMapOf<LocalDate, Long>()
        val incomes = mutableMapOf<LocalDate, Long>()
        val counts = mutableMapOf<LocalDate, Int>()

        for (tx in transactions) {
            val date = Instant.ofEpochMilli(tx.occurredAtEpochMs).atZone(zoneId).toLocalDate()
            if (YearMonth.from(date) != yearMonth) continue
            counts[date] = (counts[date] ?: 0) + 1
            when (tx.type) {
                TransactionType.EXPENSE -> rawExpenses[date] = (rawExpenses[date] ?: 0L) + tx.amountCents
                TransactionType.REFUND -> refunds[date] = (refunds[date] ?: 0L) + tx.amountCents
                TransactionType.INCOME -> incomes[date] = (incomes[date] ?: 0L) + tx.amountCents
                TransactionType.TRANSFER -> Unit
            }
        }
        return counts.keys.associateWith { date ->
            val netExp = ((rawExpenses[date] ?: 0L) - (refunds[date] ?: 0L)).coerceAtLeast(0L)
            DailySummary(
                date = date,
                expenseCents = netExp,
                incomeCents = incomes[date] ?: 0L,
                count = counts[date] ?: 0
            )
        }
    }

    fun filterTransactions(
        details: List<TransactionDetail>,
        filter: SearchFilter
    ): List<TransactionDetail> {
        val q = filter.query.trim().lowercase()
        return details.filter { detail ->
            val tx = detail.transaction
            if (filter.type != null && tx.type != filter.type) return@filter false
            if (filter.categoryId != null) {
                val matchesExact = tx.categoryId == filter.categoryId
                val matchesParent = detail.category?.parentId == filter.categoryId
                if (!matchesExact && !matchesParent) return@filter false
            }
            if (filter.accountId != null && tx.accountId != filter.accountId && tx.toAccountId != filter.accountId) {
                return@filter false
            }
            if (filter.tagId != null && filter.tagId !in tx.tagIds) {
                return@filter false
            }
            if (filter.reimbursementStatus != null && tx.reimbursementStatus != filter.reimbursementStatus) {
                return@filter false
            }
            if (q.isNotEmpty()) {
                val matchesNote = tx.note.lowercase().contains(q)
                val matchesCategory = detail.category?.name?.lowercase()?.contains(q) == true
                val matchesParentCat = detail.parentCategory?.name?.lowercase()?.contains(q) == true
                val matchesAccount = detail.account?.name?.lowercase()?.contains(q) == true
                val matchesToAccount = detail.toAccount?.name?.lowercase()?.contains(q) == true
                val matchesTag = detail.tags.any { it.name.lowercase().contains(q) }
                if (!matchesNote && !matchesCategory && !matchesParentCat && !matchesAccount && !matchesToAccount && !matchesTag) {
                    return@filter false
                }
            }
            true
        }.sortedByDescending { it.transaction.occurredAtEpochMs }
    }

    fun buildMonthlyStatistics(
        transactions: List<Transaction>,
        categories: List<Category>,
        yearMonth: YearMonth,
        targetType: TransactionType,
        zoneId: ZoneId = ZoneId.systemDefault(),
        groupByParentCategory: Boolean = true
    ): StatisticsReport {
        require(targetType == TransactionType.EXPENSE || targetType == TransactionType.INCOME)
        val inMonth = transactions.filter { tx ->
            val date = Instant.ofEpochMilli(tx.occurredAtEpochMs).atZone(zoneId).toLocalDate()
            YearMonth.from(date) == yearMonth
        }
        val primary = inMonth.filter { it.type == targetType }
        val refunds = if (targetType == TransactionType.EXPENSE) {
            inMonth.filter { it.type == TransactionType.REFUND }
        } else {
            emptyList()
        }

        val categoryStats = buildCategoryStats(primary, refunds, categories, groupByParentCategory)
        val total = (primary.sumOf { it.amountCents } - refunds.sumOf { it.amountCents }).coerceAtLeast(0L)
        val daysInMonth = yearMonth.lengthOfMonth()
        val average = if (daysInMonth > 0) total / daysInMonth else 0L

        val byDay = LongArray(daysInMonth + 1)
        for (tx in primary) {
            val day = Instant.ofEpochMilli(tx.occurredAtEpochMs).atZone(zoneId).dayOfMonth
            byDay[day] += tx.amountCents
        }
        for (ref in refunds) {
            val day = Instant.ofEpochMilli(ref.occurredAtEpochMs).atZone(zoneId).dayOfMonth
            byDay[day] -= ref.amountCents
        }
        val buckets = (1..daysInMonth).map { day ->
            TrendBucket(
                key = "$yearMonth-${day.toString().padStart(2, '0')}",
                label = "${day}日",
                amountCents = byDay[day].coerceAtLeast(0L)
            )
        }
        return StatisticsReport(
            totalAmountCents = total,
            transactionCount = primary.size,
            averageCents = average,
            categoryStats = categoryStats,
            trendBuckets = buckets
        )
    }

    fun buildYearlyStatistics(
        transactions: List<Transaction>,
        categories: List<Category>,
        year: Int,
        targetType: TransactionType,
        zoneId: ZoneId = ZoneId.systemDefault(),
        groupByParentCategory: Boolean = true
    ): StatisticsReport {
        require(targetType == TransactionType.EXPENSE || targetType == TransactionType.INCOME)
        val inYear = transactions.filter { tx ->
            val date = Instant.ofEpochMilli(tx.occurredAtEpochMs).atZone(zoneId).toLocalDate()
            date.year == year
        }
        val primary = inYear.filter { it.type == targetType }
        val refunds = if (targetType == TransactionType.EXPENSE) {
            inYear.filter { it.type == TransactionType.REFUND }
        } else {
            emptyList()
        }

        val categoryStats = buildCategoryStats(primary, refunds, categories, groupByParentCategory)
        val total = (primary.sumOf { it.amountCents } - refunds.sumOf { it.amountCents }).coerceAtLeast(0L)
        val average = total / 12L

        val byMonth = LongArray(13)
        for (tx in primary) {
            val month = Instant.ofEpochMilli(tx.occurredAtEpochMs).atZone(zoneId).monthValue
            byMonth[month] += tx.amountCents
        }
        for (ref in refunds) {
            val month = Instant.ofEpochMilli(ref.occurredAtEpochMs).atZone(zoneId).monthValue
            byMonth[month] -= ref.amountCents
        }
        val buckets = (1..12).map { m ->
            TrendBucket(
                key = "$year-${m.toString().padStart(2, '0')}",
                label = "${m}月",
                amountCents = byMonth[m].coerceAtLeast(0L)
            )
        }
        return StatisticsReport(
            totalAmountCents = total,
            transactionCount = primary.size,
            averageCents = average,
            categoryStats = categoryStats,
            trendBuckets = buckets
        )
    }

    fun calculateBudgetProgresses(
        budgets: List<Budget>,
        transactionsInMonth: List<Transaction>,
        categories: List<Category>
    ): List<BudgetProgress> {
        val resolved = budgets
            .filter { it.limitCents > 0L }
            .sortedWith(compareBy<Budget> { it.categoryId != null }.thenBy { it.categoryId ?: 0L })
            .map {
                ResolvedBudget(
                    effectiveBudget = it,
                    isInherited = false,
                    sourceYearMonth = it.yearMonth,
                    previousActiveLimitCents = null
                )
            }
        return calculateResolvedBudgetProgresses(resolved, transactionsInMonth, categories)
    }

    fun calculateResolvedBudgetProgresses(
        resolvedBudgets: List<ResolvedBudget>,
        transactionsInPeriod: List<Transaction>,
        categories: List<Category>
    ): List<BudgetProgress> {
        val categoryMap = categories.associateBy { it.id }
        val expenses = transactionsInPeriod.filter { it.type == TransactionType.EXPENSE }
        val refunds = transactionsInPeriod.filter { it.type == TransactionType.REFUND }

        val totalSpent = (expenses.sumOf { it.amountCents } - refunds.sumOf { it.amountCents })
            .coerceAtLeast(0L)

        // Accumulate exact category net spending AND roll up child categories into parent categories
        val rawSpentByCat = mutableMapOf<Long, Long>()
        for (tx in expenses) {
            val cid = tx.categoryId ?: continue
            rawSpentByCat[cid] = (rawSpentByCat[cid] ?: 0L) + tx.amountCents
            val parentId = categoryMap[cid]?.parentId
            if (parentId != null) {
                rawSpentByCat[parentId] = (rawSpentByCat[parentId] ?: 0L) + tx.amountCents
            }
        }
        for (ref in refunds) {
            val cid = ref.categoryId ?: continue
            rawSpentByCat[cid] = (rawSpentByCat[cid] ?: 0L) - ref.amountCents
            val parentId = categoryMap[cid]?.parentId
            if (parentId != null) {
                rawSpentByCat[parentId] = (rawSpentByCat[parentId] ?: 0L) - ref.amountCents
            }
        }

        return resolvedBudgets
            .sortedWith(compareBy<ResolvedBudget> { it.effectiveBudget.categoryId != null }
                .thenBy { it.effectiveBudget.categoryId ?: 0L })
            .map { resolved ->
                val budget = resolved.effectiveBudget
                val spent = if (budget.categoryId == null) {
                    totalSpent
                } else {
                    (rawSpentByCat[budget.categoryId] ?: 0L).coerceAtLeast(0L)
                }
                val ratio = if (budget.limitCents > 0L) {
                    spent.toFloat() / budget.limitCents.toFloat()
                } else {
                    0f
                }
                val alert = when {
                    ratio >= 1.0f -> BudgetAlertLevel.EXCEEDED
                    ratio >= 0.8f -> BudgetAlertLevel.WARNING
                    else -> BudgetAlertLevel.NORMAL
                }
                BudgetProgress(
                    budget = budget,
                    category = budget.categoryId?.let { categoryMap[it] },
                    spentCents = spent,
                    remainingCents = budget.limitCents - spent,
                    usageRatio = ratio,
                    alertLevel = alert,
                    isInherited = resolved.isInherited,
                    sourceYearMonth = resolved.sourceYearMonth,
                    inheritedFallbackLimitCents = resolved.previousActiveLimitCents
                )
            }
    }

    fun monthRangeEpochMs(
        yearMonth: YearMonth,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Pair<Long, Long> {
        val start = yearMonth.atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val end = yearMonth.plusMonths(1).atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        return start to end
    }

    fun yearRangeEpochMs(
        year: Int,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Pair<Long, Long> {
        val start = LocalDate.of(year, 1, 1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val end = LocalDate.of(year + 1, 1, 1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        return start to end
    }

    fun resolveBucketCategoryId(
        categoryId: Long?,
        categoryMap: Map<Long, Category>,
        groupByParentCategory: Boolean
    ): Long? {
        if (categoryId == null) return null
        if (!groupByParentCategory) return categoryId
        val cat = categoryMap[categoryId] ?: return categoryId
        return cat.parentId ?: cat.id
    }

    private fun buildCategoryStats(
        primary: List<Transaction>,
        refunds: List<Transaction>,
        categories: List<Category>,
        groupByParentCategory: Boolean
    ): List<CategoryStat> {
        if (primary.isEmpty()) return emptyList()
        val categoryMap = categories.associateBy { it.id }

        val amountByKey = mutableMapOf<Long?, Long>()
        val countByKey = mutableMapOf<Long?, Int>()

        for (tx in primary) {
            val key = resolveBucketCategoryId(tx.categoryId, categoryMap, groupByParentCategory)
            amountByKey[key] = (amountByKey[key] ?: 0L) + tx.amountCents
            countByKey[key] = (countByKey[key] ?: 0) + 1
        }
        for (ref in refunds) {
            val key = resolveBucketCategoryId(ref.categoryId, categoryMap, groupByParentCategory)
            amountByKey[key] = (amountByKey[key] ?: 0L) - ref.amountCents
        }

        val positiveEntries = amountByKey.entries
            .map { (k, v) -> k to v.coerceAtLeast(0L) }
            .filter { (_, v) -> v > 0L }

        val totalPositive = positiveEntries.sumOf { it.second }
        if (totalPositive <= 0L) return emptyList()

        return positiveEntries
            .map { (catId, sum) ->
                val cat = catId?.let { categoryMap[it] }
                val parent = cat?.parentId?.let { categoryMap[it] }
                val displayName = when {
                    !groupByParentCategory && parent != null -> "${parent.name} · ${cat.name}"
                    cat != null -> cat.name
                    else -> "未分类"
                }
                val rawPct = (sum.toDouble() / totalPositive.toDouble()) * 100.0
                val roundedPct = (rawPct * 10.0).roundToInt() / 10.0f
                CategoryStat(
                    categoryId = catId,
                    categoryName = displayName,
                    iconKey = cat?.iconKey ?: "other",
                    colorHex = cat?.colorHex ?: "#64748B",
                    amountCents = sum,
                    percentage = roundedPct,
                    count = countByKey[catId] ?: 0
                )
            }
            .sortedByDescending { it.amountCents }
    }
}
