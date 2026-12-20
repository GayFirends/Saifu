package com.saifu.domain.usecase

import com.saifu.domain.model.InstallmentPlan
import com.saifu.domain.model.InstallmentStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class InstallmentCalculatorTest {

    private fun plan(
        totalPrincipalCents: Long = 100_000L, // ¥1,000.00
        totalPeriods: Int = 3,
        completedPeriods: Int = 0,
        feePerPeriodCents: Long = 500L, // ¥5.00
        status: InstallmentStatus = InstallmentStatus.ACTIVE,
        startDateIso: String = "2026-01-31"
    ) = InstallmentPlan(
        id = 1L,
        name = "笔记本分期",
        accountId = 4L,
        categoryId = 3L,
        totalPrincipalCents = totalPrincipalCents,
        totalPeriods = totalPeriods,
        completedPeriods = completedPeriods,
        feePerPeriodCents = feePerPeriodCents,
        startDateIso = startDateIso,
        nextDueDateIso = startDateIso,
        status = status
    )

    @Test
    fun `splits integer cents cleanly across periods so total equals exact principal`() {
        val p = plan(totalPrincipalCents = 100_000L, totalPeriods = 3, feePerPeriodCents = 500L)
        // 100000 / 3 = 33333 rem 1 -> period 1 = 33334, period 2 = 33333, period 3 = 33333
        assertEquals(33_334L, InstallmentCalculator.periodPrincipalCents(p, 1))
        assertEquals(33_333L, InstallmentCalculator.periodPrincipalCents(p, 2))
        assertEquals(33_333L, InstallmentCalculator.periodPrincipalCents(p, 3))
        assertEquals(
            100_000L,
            (1..3).sumOf { InstallmentCalculator.periodPrincipalCents(p, it) }
        )
        assertEquals(33_834L, InstallmentCalculator.periodTotalCents(p, 1))
        assertEquals(33_833L, InstallmentCalculator.periodTotalCents(p, 2))
    }

    @Test
    fun `tracks remaining principal fees and clamps monthly due dates`() {
        val p = plan(totalPrincipalCents = 100_000L, totalPeriods = 3, completedPeriods = 1, feePerPeriodCents = 500L)
        assertEquals(2, InstallmentCalculator.nextPeriodNumber(p))
        assertEquals(2, InstallmentCalculator.remainingPeriods(p))
        assertEquals(66_666L, InstallmentCalculator.remainingPrincipalCents(p))
        assertEquals(67_666L, InstallmentCalculator.remainingTotalWithFeesCents(p))

        assertEquals(LocalDate.of(2026, 1, 31), InstallmentCalculator.dueDateForPeriod("2026-01-31", 1))
        assertEquals(LocalDate.of(2026, 2, 28), InstallmentCalculator.dueDateForPeriod("2026-01-31", 2))
        assertEquals(LocalDate.of(2026, 3, 31), InstallmentCalculator.dueDateForPeriod("2026-01-31", 3))
    }

    @Test
    fun `summarizes active plans only and validates bounds`() {
        val active1 = plan(totalPrincipalCents = 120_000L, totalPeriods = 12, completedPeriods = 2, feePerPeriodCents = 0L)
        val settled = plan(totalPrincipalCents = 60_000L, totalPeriods = 6, completedPeriods = 6, status = InstallmentStatus.COMPLETED)
        val cancelled = plan(totalPrincipalCents = 50_000L, totalPeriods = 5, completedPeriods = 1, status = InstallmentStatus.CANCELLED)

        val summary = InstallmentCalculator.summarize(listOf(active1, settled, cancelled))
        assertEquals(1, summary.activePlanCount)
        assertEquals(100_000L, summary.remainingPrincipalCents)
        assertEquals(100_000L, summary.remainingTotalWithFeesCents)
        assertEquals(10_000L, summary.nextPeriodTotalCents)

        assertNull(InstallmentCalculator.validatePlan(active1))
        assertNotNull(InstallmentCalculator.validatePlan(active1.copy(totalPeriods = 1)))
        assertNotNull(InstallmentCalculator.validatePlan(active1.copy(totalPeriods = 121)))
        assertNotNull(InstallmentCalculator.validatePlan(active1.copy(feePerPeriodCents = -1L)))
    }
}
