package com.saifu.domain.usecase

import com.saifu.domain.model.Account
import com.saifu.domain.model.AnnualHeatmapData
import com.saifu.domain.model.Budget
import com.saifu.domain.model.BudgetAlertLevel
import com.saifu.domain.model.BudgetProgress
import com.saifu.domain.model.CashFlowSankeyData
import com.saifu.domain.model.Category
import com.saifu.domain.model.CategoryStat
import com.saifu.domain.model.CurrencyRate
import com.saifu.domain.model.DailySummary
import com.saifu.domain.model.DayTransactionGroup
import com.saifu.domain.model.HeatmapDayCell
import com.saifu.domain.model.LedgerSummary
import com.saifu.domain.model.NetWorthPoint
import com.saifu.domain.model.ReimbursementStatus
import com.saifu.domain.model.ReimbursementSummary
import com.saifu.domain.model.SankeyLink
import com.saifu.domain.model.SankeyNode
import com.saifu.domain.model.SearchFilter
import com.saifu.domain.model.StatisticsReport
import com.saifu.domain.model.Tag
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionDetail
import com.saifu.domain.model.TransactionType
import com.saifu.domain.model.TrendBucket
import com.saifu.domain.util.CurrencyConverter
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.max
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

    private fun convertTxCents(
        tx: Transaction,
        baseCurrencyCode: String,
        rates: Map<String, CurrencyRate>
    ): Long {
        if (rates.isEmpty() && tx.currencyCode.equals(baseCurrencyCode, ignoreCase = true)) {
            return tx.amountCents
        }
        return CurrencyConverter.convertCents(
            amountCents = tx.amountCents,
            fromCurrency = tx.currencyCode,
            toCurrency = baseCurrencyCode,
            rates = rates
        )
    }

    fun summarize(
        transactions: List<Transaction>,
        baseCurrencyCode: String = CurrencyConverter.DEFAULT_CURRENCY,
        rates: Map<String, CurrencyRate> = emptyMap()
    ): LedgerSummary {
        var rawExpense = 0L
        var refundOffset = 0L
        var income = 0L
        for (tx in transactions) {
            val cents = convertTxCents(tx, baseCurrencyCode, rates)
            when (tx.type) {
                TransactionType.EXPENSE -> rawExpense += cents
                TransactionType.REFUND -> refundOffset += cents
                TransactionType.INCOME -> income += cents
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
        groupByParentCategory: Boolean = true,
        baseCurrencyCode: String = CurrencyConverter.DEFAULT_CURRENCY,
        rates: Map<String, CurrencyRate> = emptyMap()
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

        val categoryStats = buildCategoryStats(primary, refunds, categories, groupByParentCategory, baseCurrencyCode, rates)
        val total = (primary.sumOf { convertTxCents(it, baseCurrencyCode, rates) } -
            refunds.sumOf { convertTxCents(it, baseCurrencyCode, rates) }).coerceAtLeast(0L)
        val daysInMonth = yearMonth.lengthOfMonth()
        val average = if (daysInMonth > 0) total / daysInMonth else 0L

        val byDay = LongArray(daysInMonth + 1)
        for (tx in primary) {
            val day = Instant.ofEpochMilli(tx.occurredAtEpochMs).atZone(zoneId).dayOfMonth
            byDay[day] += convertTxCents(tx, baseCurrencyCode, rates)
        }
        for (ref in refunds) {
            val day = Instant.ofEpochMilli(ref.occurredAtEpochMs).atZone(zoneId).dayOfMonth
            byDay[day] -= convertTxCents(ref, baseCurrencyCode, rates)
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

    fun buildQuarterlyStatistics(
        transactions: List<Transaction>,
        categories: List<Category>,
        year: Int,
        quarter: Int, // 1..4
        targetType: TransactionType,
        zoneId: ZoneId = ZoneId.systemDefault(),
        groupByParentCategory: Boolean = true,
        baseCurrencyCode: String = CurrencyConverter.DEFAULT_CURRENCY,
        rates: Map<String, CurrencyRate> = emptyMap()
    ): StatisticsReport {
        require(targetType == TransactionType.EXPENSE || targetType == TransactionType.INCOME)
        val safeQuarter = quarter.coerceIn(1, 4)
        val startMonth = (safeQuarter - 1) * 3 + 1
        val endMonth = startMonth + 2

        val inQuarter = transactions.filter { tx ->
            val date = Instant.ofEpochMilli(tx.occurredAtEpochMs).atZone(zoneId).toLocalDate()
            date.year == year && date.monthValue in startMonth..endMonth
        }
        val primary = inQuarter.filter { it.type == targetType }
        val refunds = if (targetType == TransactionType.EXPENSE) {
            inQuarter.filter { it.type == TransactionType.REFUND }
        } else {
            emptyList()
        }

        val categoryStats = buildCategoryStats(primary, refunds, categories, groupByParentCategory, baseCurrencyCode, rates)
        val total = (primary.sumOf { convertTxCents(it, baseCurrencyCode, rates) } -
            refunds.sumOf { convertTxCents(it, baseCurrencyCode, rates) }).coerceAtLeast(0L)
        val average = total / 3L

        val byMonth = LongArray(13)
        for (tx in primary) {
            val month = Instant.ofEpochMilli(tx.occurredAtEpochMs).atZone(zoneId).monthValue
            byMonth[month] += convertTxCents(tx, baseCurrencyCode, rates)
        }
        for (ref in refunds) {
            val month = Instant.ofEpochMilli(ref.occurredAtEpochMs).atZone(zoneId).monthValue
            byMonth[month] -= convertTxCents(ref, baseCurrencyCode, rates)
        }
        val buckets = (startMonth..endMonth).map { m ->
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

    fun buildYearlyStatistics(
        transactions: List<Transaction>,
        categories: List<Category>,
        year: Int,
        targetType: TransactionType,
        zoneId: ZoneId = ZoneId.systemDefault(),
        groupByParentCategory: Boolean = true,
        baseCurrencyCode: String = CurrencyConverter.DEFAULT_CURRENCY,
        rates: Map<String, CurrencyRate> = emptyMap()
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

        val categoryStats = buildCategoryStats(primary, refunds, categories, groupByParentCategory, baseCurrencyCode, rates)
        val total = (primary.sumOf { convertTxCents(it, baseCurrencyCode, rates) } -
            refunds.sumOf { convertTxCents(it, baseCurrencyCode, rates) }).coerceAtLeast(0L)
        val average = total / 12L

        val byMonth = LongArray(13)
        for (tx in primary) {
            val month = Instant.ofEpochMilli(tx.occurredAtEpochMs).atZone(zoneId).monthValue
            byMonth[month] += convertTxCents(tx, baseCurrencyCode, rates)
        }
        for (ref in refunds) {
            val month = Instant.ofEpochMilli(ref.occurredAtEpochMs).atZone(zoneId).monthValue
            byMonth[month] -= convertTxCents(ref, baseCurrencyCode, rates)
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

    fun buildRangeStatistics(
        transactions: List<Transaction>,
        categories: List<Category>,
        startDate: LocalDate,
        endDateInclusive: LocalDate,
        targetType: TransactionType,
        zoneId: ZoneId = ZoneId.systemDefault(),
        groupByParentCategory: Boolean = true,
        baseCurrencyCode: String = CurrencyConverter.DEFAULT_CURRENCY,
        rates: Map<String, CurrencyRate> = emptyMap()
    ): StatisticsReport {
        require(targetType == TransactionType.EXPENSE || targetType == TransactionType.INCOME)
        val safeStart = if (startDate.isAfter(endDateInclusive)) endDateInclusive else startDate
        val safeEnd = if (startDate.isAfter(endDateInclusive)) startDate else endDateInclusive

        val inRange = transactions.filter { tx ->
            val date = Instant.ofEpochMilli(tx.occurredAtEpochMs).atZone(zoneId).toLocalDate()
            !date.isBefore(safeStart) && !date.isAfter(safeEnd)
        }
        val primary = inRange.filter { it.type == targetType }
        val refunds = if (targetType == TransactionType.EXPENSE) {
            inRange.filter { it.type == TransactionType.REFUND }
        } else {
            emptyList()
        }

        val categoryStats = buildCategoryStats(primary, refunds, categories, groupByParentCategory, baseCurrencyCode, rates)
        val total = (primary.sumOf { convertTxCents(it, baseCurrencyCode, rates) } -
            refunds.sumOf { convertTxCents(it, baseCurrencyCode, rates) }).coerceAtLeast(0L)

        val totalDays = (ChronoUnit.DAYS.between(safeStart, safeEnd) + 1L).coerceAtLeast(1L)
        val average = total / totalDays

        val buckets: List<TrendBucket> = when {
            totalDays <= 45L -> {
                val dailyMap = mutableMapOf<LocalDate, Long>()
                for (tx in primary) {
                    val d = Instant.ofEpochMilli(tx.occurredAtEpochMs).atZone(zoneId).toLocalDate()
                    dailyMap[d] = (dailyMap[d] ?: 0L) + convertTxCents(tx, baseCurrencyCode, rates)
                }
                for (ref in refunds) {
                    val d = Instant.ofEpochMilli(ref.occurredAtEpochMs).atZone(zoneId).toLocalDate()
                    dailyMap[d] = (dailyMap[d] ?: 0L) - convertTxCents(ref, baseCurrencyCode, rates)
                }
                (0 until totalDays.toInt()).map { offset ->
                    val d = safeStart.plusDays(offset.toLong())
                    TrendBucket(
                        key = d.toString(),
                        label = "${d.monthValue}/${d.dayOfMonth}",
                        amountCents = (dailyMap[d] ?: 0L).coerceAtLeast(0L)
                    )
                }
            }
            totalDays <= 180L -> {
                val weeksCount = ((totalDays + 6L) / 7L).toInt()
                val weekTotals = LongArray(weeksCount)
                for (tx in primary) {
                    val d = Instant.ofEpochMilli(tx.occurredAtEpochMs).atZone(zoneId).toLocalDate()
                    val idx = (ChronoUnit.DAYS.between(safeStart, d) / 7L).toInt().coerceIn(0, weeksCount - 1)
                    weekTotals[idx] += convertTxCents(tx, baseCurrencyCode, rates)
                }
                for (ref in refunds) {
                    val d = Instant.ofEpochMilli(ref.occurredAtEpochMs).atZone(zoneId).toLocalDate()
                    val idx = (ChronoUnit.DAYS.between(safeStart, d) / 7L).toInt().coerceIn(0, weeksCount - 1)
                    weekTotals[idx] -= convertTxCents(ref, baseCurrencyCode, rates)
                }
                (0 until weeksCount).map { w ->
                    val weekStart = safeStart.plusDays(w * 7L)
                    TrendBucket(
                        key = weekStart.toString(),
                        label = "${weekStart.monthValue}/${weekStart.dayOfMonth}",
                        amountCents = weekTotals[w].coerceAtLeast(0L)
                    )
                }
            }
            else -> {
                val months = mutableListOf<YearMonth>()
                var cursor = YearMonth.from(safeStart)
                val endYm = YearMonth.from(safeEnd)
                while (!cursor.isAfter(endYm)) {
                    months.add(cursor)
                    cursor = cursor.plusMonths(1)
                }
                val monthMap = mutableMapOf<YearMonth, Long>()
                for (tx in primary) {
                    val ym = YearMonth.from(Instant.ofEpochMilli(tx.occurredAtEpochMs).atZone(zoneId).toLocalDate())
                    monthMap[ym] = (monthMap[ym] ?: 0L) + convertTxCents(tx, baseCurrencyCode, rates)
                }
                for (ref in refunds) {
                    val ym = YearMonth.from(Instant.ofEpochMilli(ref.occurredAtEpochMs).atZone(zoneId).toLocalDate())
                    monthMap[ym] = (monthMap[ym] ?: 0L) - convertTxCents(ref, baseCurrencyCode, rates)
                }
                months.map { ym ->
                    TrendBucket(
                        key = ym.toString(),
                        label = if (months.size > 12) "${ym.year % 100}/${ym.monthValue}" else "${ym.monthValue}月",
                        amountCents = (monthMap[ym] ?: 0L).coerceAtLeast(0L)
                    )
                }
            }
        }

        return StatisticsReport(
            totalAmountCents = total,
            transactionCount = primary.size,
            averageCents = average,
            categoryStats = categoryStats,
            trendBuckets = buckets
        )
    }

    fun buildAnnualHeatmap(
        year: Int,
        transactions: List<Transaction>,
        zoneId: ZoneId = ZoneId.systemDefault(),
        baseCurrencyCode: String = CurrencyConverter.DEFAULT_CURRENCY,
        rates: Map<String, CurrencyRate> = emptyMap()
    ): AnnualHeatmapData {
        val rawExpByDay = mutableMapOf<LocalDate, Long>()
        val refByDay = mutableMapOf<LocalDate, Long>()
        val incByDay = mutableMapOf<LocalDate, Long>()
        val countByDay = mutableMapOf<LocalDate, Int>()

        for (tx in transactions) {
            val d = Instant.ofEpochMilli(tx.occurredAtEpochMs).atZone(zoneId).toLocalDate()
            if (d.year != year) continue
            val cents = convertTxCents(tx, baseCurrencyCode, rates)
            countByDay[d] = (countByDay[d] ?: 0) + 1
            when (tx.type) {
                TransactionType.EXPENSE -> rawExpByDay[d] = (rawExpByDay[d] ?: 0L) + cents
                TransactionType.REFUND -> refByDay[d] = (refByDay[d] ?: 0L) + cents
                TransactionType.INCOME -> incByDay[d] = (incByDay[d] ?: 0L) + cents
                TransactionType.TRANSFER -> Unit
            }
        }

        val start = LocalDate.of(year, 1, 1)
        val end = LocalDate.of(year, 12, 31)
        val days = mutableListOf<LocalDate>()
        var cursor = start
        while (!cursor.isAfter(end)) {
            days.add(cursor)
            cursor = cursor.plusDays(1)
        }

        val netExpenseByDay = days.associateWith { d ->
            ((rawExpByDay[d] ?: 0L) - (refByDay[d] ?: 0L)).coerceAtLeast(0L)
        }
        val incomeByDay = days.associateWith { d -> incByDay[d] ?: 0L }

        val positiveExpenses = netExpenseByDay.values.filter { it > 0L }.sorted()
        val positiveIncomes = incomeByDay.values.filter { it > 0L }.sorted()

        fun quantileLevel(value: Long, sortedPositives: List<Long>): Int {
            if (value <= 0L || sortedPositives.isEmpty()) return 0
            if (sortedPositives.size < 4) {
                val maxVal = sortedPositives.last().toDouble()
                val ratio = value.toDouble() / maxVal
                return when {
                    ratio <= 0.25 -> 1
                    ratio <= 0.50 -> 2
                    ratio <= 0.75 -> 3
                    else -> 4
                }
            }
            val q1 = sortedPositives[(sortedPositives.size * 0.25).toInt().coerceIn(0, sortedPositives.lastIndex)]
            val q2 = sortedPositives[(sortedPositives.size * 0.50).toInt().coerceIn(0, sortedPositives.lastIndex)]
            val q3 = sortedPositives[(sortedPositives.size * 0.75).toInt().coerceIn(0, sortedPositives.lastIndex)]
            return when {
                value <= q1 -> 1
                value <= q2 -> 2
                value <= q3 -> 3
                else -> 4
            }
        }

        var totalExpense = 0L
        var totalIncome = 0L
        var maxExpense = 0L
        var maxIncome = 0L
        var activeDays = 0

        val cells = days.map { d ->
            val exp = netExpenseByDay[d] ?: 0L
            val inc = incomeByDay[d] ?: 0L
            val cnt = countByDay[d] ?: 0
            totalExpense += exp
            totalIncome += inc
            if (exp > maxExpense) maxExpense = exp
            if (inc > maxIncome) maxIncome = inc
            if (cnt > 0) activeDays++
            HeatmapDayCell(
                dateIso = d.toString(),
                month = d.monthValue,
                dayOfMonth = d.dayOfMonth,
                dayOfWeek = d.dayOfWeek.value, // 1=Mon..7=Sun
                expenseCents = exp,
                incomeCents = inc,
                expenseLevel = quantileLevel(exp, positiveExpenses),
                incomeLevel = quantileLevel(inc, positiveIncomes),
                count = cnt
            )
        }

        return AnnualHeatmapData(
            year = year,
            cells = cells,
            maxDailyExpenseCents = maxExpense,
            maxDailyIncomeCents = maxIncome,
            totalExpenseCents = totalExpense,
            totalIncomeCents = totalIncome,
            activeDaysCount = activeDays
        )
    }

    /**
     * Reconstructs month-end Net Worth / Assets / Liabilities across [monthsCount] months ending at [endYearMonth],
     * rolling back live balances using [BalanceDeltaCalculator.deltasForDelete] for exact historical accuracy.
     */
    fun buildNetWorthTrend(
        accounts: List<Account>,
        allTransactions: List<Transaction>,
        endYearMonth: YearMonth,
        monthsCount: Int = 12,
        zoneId: ZoneId = ZoneId.systemDefault(),
        baseCurrencyCode: String = CurrencyConverter.DEFAULT_CURRENCY,
        rates: Map<String, CurrencyRate> = emptyMap()
    ): List<NetWorthPoint> {
        val count = monthsCount.coerceIn(1, 36)
        val includedAccounts = accounts.filter { !it.isArchived && it.includeInNetWorth }
        val accountMeta = includedAccounts.associateBy { it.id }

        // Start from current live balance per included account
        val runningBalances = includedAccounts.associate { it.id to it.balanceCents }.toMutableMap()

        // Sort transactions newest -> oldest so we can roll back monotonically
        val sortedTxs = allTransactions.sortedByDescending { it.occurredAtEpochMs }
        var txCursor = 0

        val pointsNewestFirst = mutableListOf<NetWorthPoint>()
        for (i in 0 until count) {
            val ym = endYearMonth.minusMonths(i.toLong())
            val cutoffExclusiveMs = ym.plusMonths(1).atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli()

            // Roll back all transactions occurring at or after cutoffExclusiveMs
            while (txCursor < sortedTxs.size && sortedTxs[txCursor].occurredAtEpochMs >= cutoffExclusiveMs) {
                val tx = sortedTxs[txCursor]
                for ((accId, reverseDelta) in BalanceDeltaCalculator.deltasForDelete(tx, accountMeta, rates)) {
                    if (runningBalances.containsKey(accId)) {
                        runningBalances[accId] = (runningBalances[accId] ?: 0L) + reverseDelta
                    }
                }
                txCursor++
            }

            var assets = 0L
            var liabilities = 0L
            for ((accId, balCents) in runningBalances) {
                val currency = accountMeta[accId]?.currencyCode ?: CurrencyConverter.DEFAULT_CURRENCY
                val converted = CurrencyConverter.convertCents(
                    amountCents = balCents,
                    fromCurrency = currency,
                    toCurrency = baseCurrencyCode,
                    rates = rates
                )
                if (converted >= 0L) {
                    assets += converted
                } else {
                    liabilities += -converted
                }
            }

            pointsNewestFirst.add(
                NetWorthPoint(
                    key = ym.toString(),
                    label = if (count > 12) "${ym.year % 100}/${ym.monthValue}" else "${ym.monthValue}月",
                    assetsCents = assets,
                    liabilitiesCents = liabilities,
                    netWorthCents = assets - liabilities
                )
            )
        }

        return pointsNewestFirst.reversed()
    }

    /**
     * Builds a 3-column Cash Flow Sankey diagram:
     * Column 0 (Income categories + optional Deficit) -> Column 1 (Central Pool) -> Column 2 (Top Expense categories + optional Surplus).
     */
    fun buildCashFlowSankey(
        transactions: List<Transaction>,
        categories: List<Category>,
        maxCategories: Int = 6,
        baseCurrencyCode: String = CurrencyConverter.DEFAULT_CURRENCY,
        rates: Map<String, CurrencyRate> = emptyMap()
    ): CashFlowSankeyData {
        val categoryMap = categories.associateBy { it.id }

        val incomeByCat = mutableMapOf<Long?, Long>()
        val expenseByCat = mutableMapOf<Long?, Long>()

        for (tx in transactions) {
            val cents = convertTxCents(tx, baseCurrencyCode, rates)
            val topCatId = resolveBucketCategoryId(tx.categoryId, categoryMap, groupByParentCategory = true)
            when (tx.type) {
                TransactionType.INCOME -> {
                    incomeByCat[topCatId] = (incomeByCat[topCatId] ?: 0L) + cents
                }
                TransactionType.EXPENSE -> {
                    expenseByCat[topCatId] = (expenseByCat[topCatId] ?: 0L) + cents
                }
                TransactionType.REFUND -> {
                    expenseByCat[topCatId] = (expenseByCat[topCatId] ?: 0L) - cents
                }
                TransactionType.TRANSFER -> Unit
            }
        }

        val cleanIncomes = incomeByCat.entries
            .map { it.key to it.value.coerceAtLeast(0L) }
            .filter { it.second > 0L }
            .sortedByDescending { it.second }

        val cleanExpenses = expenseByCat.entries
            .map { it.key to it.value.coerceAtLeast(0L) }
            .filter { it.second > 0L }
            .sortedByDescending { it.second }

        val totalIncome = cleanIncomes.sumOf { it.second }
        val totalExpense = cleanExpenses.sumOf { it.second }
        val netSurplus = totalIncome - totalExpense

        if (totalIncome == 0L && totalExpense == 0L) {
            return CashFlowSankeyData(0L, 0L, 0L, emptyList(), emptyList())
        }

        val nodes = mutableListOf<SankeyNode>()
        val links = mutableListOf<SankeyLink>()
        val poolId = "pool"
        val poolAmount = max(totalIncome, totalExpense)

        val limit = maxCategories.coerceIn(2, 10)

        // Left column: Income sources
        val topIncomes = cleanIncomes.take(limit)
        val restIncome = cleanIncomes.drop(limit).sumOf { it.second }
        for ((catId, amt) in topIncomes) {
            val cat = catId?.let { categoryMap[it] }
            val nodeId = "in_${catId ?: 0L}"
            val color = cat?.colorHex ?: "#10B981"
            nodes.add(SankeyNode(id = nodeId, label = cat?.name ?: "其他收入", column = 0, amountCents = amt, colorHex = color))
            links.add(SankeyLink(fromId = nodeId, toId = poolId, amountCents = amt, colorHex = color))
        }
        if (restIncome > 0L) {
            nodes.add(SankeyNode(id = "in_other", label = "其余收入", column = 0, amountCents = restIncome, colorHex = "#0EA5E9"))
            links.add(SankeyLink(fromId = "in_other", toId = poolId, amountCents = restIncome, colorHex = "#0EA5E9"))
        }
        if (totalExpense > totalIncome) {
            val deficit = totalExpense - totalIncome
            nodes.add(SankeyNode(id = "in_deficit", label = "动用存量", column = 0, amountCents = deficit, colorHex = "#F59E0B"))
            links.add(SankeyLink(fromId = "in_deficit", toId = poolId, amountCents = deficit, colorHex = "#F59E0B"))
        }

        // Middle column: Central Pool
        nodes.add(SankeyNode(id = poolId, label = "总资金池", column = 1, amountCents = poolAmount, colorHex = "#0F766E"))

        // Right column: Expense sinks + Surplus
        val topExpenses = cleanExpenses.take(limit)
        val restExpense = cleanExpenses.drop(limit).sumOf { it.second }
        for ((catId, amt) in topExpenses) {
            val cat = catId?.let { categoryMap[it] }
            val nodeId = "out_${catId ?: 0L}"
            val color = cat?.colorHex ?: "#F97316"
            nodes.add(SankeyNode(id = nodeId, label = cat?.name ?: "其他支出", column = 2, amountCents = amt, colorHex = color))
            links.add(SankeyLink(fromId = poolId, toId = nodeId, amountCents = amt, colorHex = color))
        }
        if (restExpense > 0L) {
            nodes.add(SankeyNode(id = "out_other", label = "其余支出", column = 2, amountCents = restExpense, colorHex = "#64748B"))
            links.add(SankeyLink(fromId = poolId, toId = "out_other", amountCents = restExpense, colorHex = "#64748B"))
        }
        if (totalIncome > totalExpense) {
            val surplus = totalIncome - totalExpense
            nodes.add(SankeyNode(id = "out_surplus", label = "本期结余", column = 2, amountCents = surplus, colorHex = "#10B981"))
            links.add(SankeyLink(fromId = poolId, toId = "out_surplus", amountCents = surplus, colorHex = "#10B981"))
        }

        return CashFlowSankeyData(
            totalIncomeCents = totalIncome,
            totalExpenseCents = totalExpense,
            netSurplusCents = netSurplus,
            nodes = nodes,
            links = links
        )
    }

    fun calculateBudgetProgresses(
        budgets: List<Budget>,
        transactionsInMonth: List<Transaction>,
        categories: List<Category>,
        baseCurrencyCode: String = CurrencyConverter.DEFAULT_CURRENCY,
        rates: Map<String, CurrencyRate> = emptyMap()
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
        return calculateResolvedBudgetProgresses(
            resolvedBudgets = resolved,
            transactionsInPeriod = transactionsInMonth,
            categories = categories,
            baseCurrencyCode = baseCurrencyCode,
            rates = rates
        )
    }

    fun calculateResolvedBudgetProgresses(
        resolvedBudgets: List<ResolvedBudget>,
        transactionsInPeriod: List<Transaction>,
        categories: List<Category>,
        baseCurrencyCode: String = CurrencyConverter.DEFAULT_CURRENCY,
        rates: Map<String, CurrencyRate> = emptyMap()
    ): List<BudgetProgress> {
        val categoryMap = categories.associateBy { it.id }
        val expenses = transactionsInPeriod.filter { it.type == TransactionType.EXPENSE }
        val refunds = transactionsInPeriod.filter { it.type == TransactionType.REFUND }

        fun txCents(tx: Transaction): Long =
            CurrencyConverter.convertCents(tx.amountCents, tx.currencyCode, baseCurrencyCode, rates)

        val totalSpent = (expenses.sumOf(::txCents) - refunds.sumOf(::txCents))
            .coerceAtLeast(0L)

        // Accumulate exact category net spending AND roll up child categories into parent categories
        val rawSpentByCat = mutableMapOf<Long, Long>()
        for (tx in expenses) {
            val cid = tx.categoryId ?: continue
            val cents = txCents(tx)
            rawSpentByCat[cid] = (rawSpentByCat[cid] ?: 0L) + cents
            val parentId = categoryMap[cid]?.parentId
            if (parentId != null) {
                rawSpentByCat[parentId] = (rawSpentByCat[parentId] ?: 0L) + cents
            }
        }
        for (ref in refunds) {
            val cid = ref.categoryId ?: continue
            val cents = txCents(ref)
            rawSpentByCat[cid] = (rawSpentByCat[cid] ?: 0L) - cents
            val parentId = categoryMap[cid]?.parentId
            if (parentId != null) {
                rawSpentByCat[parentId] = (rawSpentByCat[parentId] ?: 0L) - cents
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
        groupByParentCategory: Boolean,
        baseCurrencyCode: String = CurrencyConverter.DEFAULT_CURRENCY,
        rates: Map<String, CurrencyRate> = emptyMap()
    ): List<CategoryStat> {
        if (primary.isEmpty()) return emptyList()
        val categoryMap = categories.associateBy { it.id }

        val amountByKey = mutableMapOf<Long?, Long>()
        val countByKey = mutableMapOf<Long?, Int>()

        for (tx in primary) {
            val key = resolveBucketCategoryId(tx.categoryId, categoryMap, groupByParentCategory)
            amountByKey[key] = (amountByKey[key] ?: 0L) + convertTxCents(tx, baseCurrencyCode, rates)
            countByKey[key] = (countByKey[key] ?: 0) + 1
        }
        for (ref in refunds) {
            val key = resolveBucketCategoryId(ref.categoryId, categoryMap, groupByParentCategory)
            amountByKey[key] = (amountByKey[key] ?: 0L) - convertTxCents(ref, baseCurrencyCode, rates)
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
