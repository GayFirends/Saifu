package com.saifu.domain.usecase

import com.saifu.domain.model.Budget
import com.saifu.domain.model.BudgetPeriod
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class ResolvedBudget(
    val effectiveBudget: Budget,
    val isInherited: Boolean,
    val sourceYearMonth: String,
    val previousActiveLimitCents: Long?
)

object BudgetCycleCalculator {

    const val MIN_START_DAY = 1
    const val MAX_START_DAY = 31

    fun normalizeStartDay(day: Int): Int = day.coerceIn(MIN_START_DAY, MAX_START_DAY)

    fun periodForAnchor(anchorMonth: YearMonth, startDay: Int): BudgetPeriod {
        val normalizedDay = normalizeStartDay(startDay)
        val startDate = anchorMonth.atDay(minOf(normalizedDay, anchorMonth.lengthOfMonth()))
        val nextAnchor = anchorMonth.plusMonths(1)
        val nextStartDate = nextAnchor.atDay(minOf(normalizedDay, nextAnchor.lengthOfMonth()))
        val endDateInclusive = nextStartDate.minusDays(1)
        return BudgetPeriod(
            periodKey = anchorMonth.toString(),
            startDate = startDate,
            endDateInclusive = endDateInclusive,
            startDaySetting = normalizedDay
        )
    }

    fun periodContaining(date: LocalDate, startDay: Int): BudgetPeriod {
        val normalizedDay = normalizeStartDay(startDay)
        val currentMonth = YearMonth.from(date)
        val thisMonthStart = currentMonth.atDay(minOf(normalizedDay, currentMonth.lengthOfMonth()))
        val anchor = if (!date.isBefore(thisMonthStart)) {
            currentMonth
        } else {
            currentMonth.minusMonths(1)
        }
        return periodForAnchor(anchor, normalizedDay)
    }

    fun periodRangeEpochMs(
        period: BudgetPeriod,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Pair<Long, Long> {
        val startMs = period.startDate.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val endExclusiveMs = period.endDateInclusive.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        return startMs to endExclusiveMs
    }

    fun remainingDaysInclusive(period: BudgetPeriod, today: LocalDate): Int? {
        if (today.isBefore(period.startDate) || today.isAfter(period.endDateInclusive)) {
            return null
        }
        return (ChronoUnit.DAYS.between(today, period.endDateInclusive) + 1L).toInt()
    }

    /**
     * Resolves active budgets for [targetPeriodKey] ("YYYY-MM") with automatic carryover:
     * for each category (or null for total budget), selects the most recent budget entry with
     * `yearMonth <= targetPeriodKey`. Entries with `limitCents <= 0` act as clear/disable markers
     * starting from their period onward without erasing historical records.
     */
    fun resolveEffectiveBudgets(
        allBudgets: List<Budget>,
        targetPeriodKey: String
    ): List<ResolvedBudget> {
        return allBudgets
            .groupBy { it.categoryId }
            .values
            .mapNotNull { group ->
                val eligible = group
                    .filter { it.yearMonth <= targetPeriodKey }
                    .sortedWith(compareBy<Budget> { it.yearMonth }.thenBy { it.updatedAtEpochMs }.thenBy { it.id })
                val latest = eligible.lastOrNull() ?: return@mapNotNull null
                if (latest.limitCents <= 0L) return@mapNotNull null

                val previousActive = eligible
                    .filter { it.yearMonth < targetPeriodKey }
                    .lastOrNull()
                    ?.limitCents
                    ?.takeIf { it > 0L }

                val isInherited = latest.yearMonth != targetPeriodKey
                ResolvedBudget(
                    effectiveBudget = latest.copy(yearMonth = targetPeriodKey),
                    isInherited = isInherited,
                    sourceYearMonth = latest.yearMonth,
                    previousActiveLimitCents = previousActive
                )
            }
            .sortedWith(compareBy<ResolvedBudget> { it.effectiveBudget.categoryId != null }
                .thenBy { it.effectiveBudget.categoryId ?: 0L })
    }
}
