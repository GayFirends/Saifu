package com.saifu.domain.usecase

import com.saifu.domain.model.Budget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class BudgetCycleCalculatorTest {

    @Test
    fun `start day 1 maps directly to natural calendar months`() {
        val period = BudgetCycleCalculator.periodForAnchor(YearMonth.of(2026, 12), 1)
        assertEquals("2026-12", period.periodKey)
        assertEquals(LocalDate.of(2026, 12, 1), period.startDate)
        assertEquals(LocalDate.of(2026, 12, 31), period.endDateInclusive)
        assertFalse(period.isCustomCycle)
    }

    @Test
    fun `payday start day 15 splits month across payday boundary`() {
        val decPeriod = BudgetCycleCalculator.periodForAnchor(YearMonth.of(2026, 12), 15)
        assertEquals("2026-12", decPeriod.periodKey)
        assertEquals(LocalDate.of(2026, 12, 15), decPeriod.startDate)
        assertEquals(LocalDate.of(2027, 1, 14), decPeriod.endDateInclusive)
        assertTrue(decPeriod.isCustomCycle)

        // Day before payday belongs to previous anchor cycle
        val beforePayday = BudgetCycleCalculator.periodContaining(LocalDate.of(2026, 12, 14), 15)
        assertEquals("2026-11", beforePayday.periodKey)
        assertEquals(LocalDate.of(2026, 11, 15), beforePayday.startDate)
        assertEquals(LocalDate.of(2026, 12, 14), beforePayday.endDateInclusive)

        // Payday itself starts new cycle
        val onPayday = BudgetCycleCalculator.periodContaining(LocalDate.of(2026, 12, 15), 15)
        assertEquals("2026-12", onPayday.periodKey)
        assertEquals(LocalDate.of(2026, 12, 15), onPayday.startDate)
        assertEquals(LocalDate.of(2027, 1, 14), onPayday.endDateInclusive)
    }

    @Test
    fun `short months and leap years clamp cleanly with zero gaps or overlaps`() {
        // Non-leap year 2026 with startDay = 31
        val jan26 = BudgetCycleCalculator.periodForAnchor(YearMonth.of(2026, 1), 31)
        val feb26 = BudgetCycleCalculator.periodForAnchor(YearMonth.of(2026, 2), 31)
        val mar26 = BudgetCycleCalculator.periodForAnchor(YearMonth.of(2026, 3), 31)
        val apr26 = BudgetCycleCalculator.periodForAnchor(YearMonth.of(2026, 4), 31)

        assertEquals(LocalDate.of(2026, 1, 31), jan26.startDate)
        assertEquals(LocalDate.of(2026, 2, 27), jan26.endDateInclusive)
        assertEquals(LocalDate.of(2026, 2, 28), feb26.startDate)
        assertEquals(LocalDate.of(2026, 3, 30), feb26.endDateInclusive)
        assertEquals(LocalDate.of(2026, 3, 31), mar26.startDate)
        assertEquals(LocalDate.of(2026, 4, 29), mar26.endDateInclusive)
        assertEquals(LocalDate.of(2026, 4, 30), apr26.startDate)
        assertEquals(LocalDate.of(2026, 5, 30), apr26.endDateInclusive)

        // Leap year 2024 with startDay = 30
        val jan24 = BudgetCycleCalculator.periodForAnchor(YearMonth.of(2024, 1), 30)
        val feb24 = BudgetCycleCalculator.periodForAnchor(YearMonth.of(2024, 2), 30)
        assertEquals(LocalDate.of(2024, 1, 30), jan24.startDate)
        assertEquals(LocalDate.of(2024, 2, 28), jan24.endDateInclusive)
        assertEquals(LocalDate.of(2024, 2, 29), feb24.startDate)
        assertEquals(LocalDate.of(2024, 3, 29), feb24.endDateInclusive)

        // Exhaustive partition check across full leap year (2024) & non-leap year (2026)
        val startDays = listOf(1, 5, 10, 15, 28, 29, 30, 31)
        for (year in listOf(2024, 2026)) {
            for (startDay in startDays) {
                // Consecutive periods touch with zero gaps or overlaps
                var anchor = YearMonth.of(year - 1, 12)
                repeat(14) {
                    val curr = BudgetCycleCalculator.periodForAnchor(anchor, startDay)
                    val next = BudgetCycleCalculator.periodForAnchor(anchor.plusMonths(1), startDay)
                    assertEquals(
                        "Gap/overlap for year=$year startDay=$startDay anchor=$anchor",
                        curr.endDateInclusive.plusDays(1),
                        next.startDate
                    )
                    anchor = anchor.plusMonths(1)
                }

                // Every calendar date maps to a period that strictly contains it
                var day = LocalDate.of(year, 1, 1)
                val endOfYear = LocalDate.of(year, 12, 31)
                while (!day.isAfter(endOfYear)) {
                    val p = BudgetCycleCalculator.periodContaining(day, startDay)
                    assertFalse(day.isBefore(p.startDate))
                    assertFalse(day.isAfter(p.endDateInclusive))
                    day = day.plusDays(1)
                }
            }
        }
    }

    @Test
    fun `remainingDaysInclusive computes inclusive remaining days only inside active period`() {
        val period = BudgetCycleCalculator.periodForAnchor(YearMonth.of(2026, 12), 15)
        assertNull(BudgetCycleCalculator.remainingDaysInclusive(period, LocalDate.of(2026, 12, 14)))
        assertEquals(31, BudgetCycleCalculator.remainingDaysInclusive(period, LocalDate.of(2026, 12, 15)))
        assertEquals(26, BudgetCycleCalculator.remainingDaysInclusive(period, LocalDate.of(2026, 12, 20)))
        assertEquals(1, BudgetCycleCalculator.remainingDaysInclusive(period, LocalDate.of(2027, 1, 14)))
        assertNull(BudgetCycleCalculator.remainingDaysInclusive(period, LocalDate.of(2027, 1, 15)))
    }

    @Test
    fun `resolveEffectiveBudgets supports carryover, per-period override, tombstone clear, and reactivation`() {
        val budgets = listOf(
            // Total budget: set 5000 in 2026-10, overridden to 6000 in 2026-12, cleared in 2027-02, re-enabled in 2027-04
            Budget(id = 1L, yearMonth = "2026-10", categoryId = null, limitCents = 500_000L),
            Budget(id = 2L, yearMonth = "2026-12", categoryId = null, limitCents = 600_000L),
            Budget(id = 3L, yearMonth = "2027-02", categoryId = null, limitCents = 0L),
            Budget(id = 4L, yearMonth = "2027-04", categoryId = null, limitCents = 450_000L),
            // Food category budget: set 1500 in 2026-10 only -> should carry indefinitely
            Budget(id = 5L, yearMonth = "2026-10", categoryId = 1L, limitCents = 150_000L)
        )

        // Before any budget exists
        assertTrue(BudgetCycleCalculator.resolveEffectiveBudgets(budgets, "2026-09").isEmpty())

        // 2026-10: direct definitions
        val oct = BudgetCycleCalculator.resolveEffectiveBudgets(budgets, "2026-10")
        assertEquals(2, oct.size)
        val octTotal = oct.first { it.effectiveBudget.categoryId == null }
        assertEquals(500_000L, octTotal.effectiveBudget.limitCents)
        assertFalse(octTotal.isInherited)
        assertNull(octTotal.previousActiveLimitCents)

        // 2026-11: inherited from 2026-10
        val nov = BudgetCycleCalculator.resolveEffectiveBudgets(budgets, "2026-11")
        val novTotal = nov.first { it.effectiveBudget.categoryId == null }
        assertEquals(500_000L, novTotal.effectiveBudget.limitCents)
        assertEquals("2026-11", novTotal.effectiveBudget.yearMonth)
        assertTrue(novTotal.isInherited)
        assertEquals("2026-10", novTotal.sourceYearMonth)

        // 2026-12: overridden to 6000, knows fallback from 2026-10 was 5000
        val dec = BudgetCycleCalculator.resolveEffectiveBudgets(budgets, "2026-12")
        val decTotal = dec.first { it.effectiveBudget.categoryId == null }
        assertEquals(600_000L, decTotal.effectiveBudget.limitCents)
        assertFalse(decTotal.isInherited)
        assertEquals(500_000L, decTotal.previousActiveLimitCents)

        // 2027-01: inherits overridden 6000 from 2026-12
        val jan = BudgetCycleCalculator.resolveEffectiveBudgets(budgets, "2027-01")
        val janTotal = jan.first { it.effectiveBudget.categoryId == null }
        assertEquals(600_000L, janTotal.effectiveBudget.limitCents)
        assertTrue(janTotal.isInherited)
        assertEquals("2026-12", janTotal.sourceYearMonth)

        // 2027-02 and 2027-03: total budget disabled via tombstone, food still active
        val feb = BudgetCycleCalculator.resolveEffectiveBudgets(budgets, "2027-02")
        assertNull(feb.firstOrNull { it.effectiveBudget.categoryId == null })
        assertEquals(150_000L, feb.first { it.effectiveBudget.categoryId == 1L }.effectiveBudget.limitCents)

        val mar = BudgetCycleCalculator.resolveEffectiveBudgets(budgets, "2027-03")
        assertNull(mar.firstOrNull { it.effectiveBudget.categoryId == null })

        // 2027-04: re-enabled to 4500, previous entry (2027-02) was 0 so fallback is null
        val apr = BudgetCycleCalculator.resolveEffectiveBudgets(budgets, "2027-04")
        val aprTotal = apr.first { it.effectiveBudget.categoryId == null }
        assertEquals(450_000L, aprTotal.effectiveBudget.limitCents)
        assertFalse(aprTotal.isInherited)
        assertNull(aprTotal.previousActiveLimitCents)
    }
}
