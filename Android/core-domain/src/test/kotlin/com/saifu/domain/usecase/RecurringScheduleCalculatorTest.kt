package com.saifu.domain.usecase

import com.saifu.domain.model.RecurrenceFrequency
import com.saifu.domain.model.RecurringRule
import com.saifu.domain.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class RecurringScheduleCalculatorTest {

    private fun sampleRule(
        frequency: RecurrenceFrequency = RecurrenceFrequency.MONTHLY,
        interval: Int = 1,
        dayOfMonth: Int? = 31,
        dayOfWeek: Int? = null,
        startDateIso: String = "2026-01-31",
        endDateIso: String? = null,
        nextRunDateIso: String = "2026-01-31",
        isEnabled: Boolean = true
    ) = RecurringRule(
        id = 1L,
        name = "房租",
        type = TransactionType.EXPENSE,
        amountCents = 300_000L,
        categoryId = 4L,
        accountId = 3L,
        frequency = frequency,
        interval = interval,
        dayOfMonth = dayOfMonth,
        dayOfWeek = dayOfWeek,
        startDateIso = startDateIso,
        endDateIso = endDateIso,
        nextRunDateIso = nextRunDateIso,
        isEnabled = isEnabled
    )

    @Test
    fun `monthly schedule clamps day 31 cleanly to Feb 28 and restores 31 in March`() {
        val rule = sampleRule(dayOfMonth = 31, startDateIso = "2026-01-31", nextRunDateIso = "2026-01-31")
        val feb = RecurringScheduleCalculator.nextOccurrenceAfter(rule, LocalDate.of(2026, 1, 31))
        assertEquals(LocalDate.of(2026, 2, 28), feb)

        val mar = RecurringScheduleCalculator.nextOccurrenceAfter(rule, feb!!)
        assertEquals(LocalDate.of(2026, 3, 31), mar)

        val apr = RecurringScheduleCalculator.nextOccurrenceAfter(rule, mar!!)
        assertEquals(LocalDate.of(2026, 4, 30), apr)
    }

    @Test
    fun `workdays schedule skips weekends`() {
        // 2026-12-19 is Saturday -> initial next run should move to Monday 2026-12-21
        val initial = RecurringScheduleCalculator.computeInitialNextRunDate(
            frequency = RecurrenceFrequency.WORKDAYS,
            startDate = LocalDate.of(2026, 12, 19)
        )
        assertEquals(LocalDate.of(2026, 12, 21), initial)

        // Friday 2026-12-18 -> next occurrence is Monday 2026-12-21
        val rule = sampleRule(
            frequency = RecurrenceFrequency.WORKDAYS,
            dayOfMonth = null,
            startDateIso = "2026-12-18",
            nextRunDateIso = "2026-12-18"
        )
        assertEquals(
            LocalDate.of(2026, 12, 21),
            RecurringScheduleCalculator.nextOccurrenceAfter(rule, LocalDate.of(2026, 12, 18))
        )
    }

    @Test
    fun `computeDueBatch catches up missed dates and disables once endDateIso is exceeded`() {
        val rule = sampleRule(
            frequency = RecurrenceFrequency.MONTHLY,
            dayOfMonth = 15,
            startDateIso = "2026-10-15",
            endDateIso = "2026-12-15",
            nextRunDateIso = "2026-10-15"
        )
        val batch = RecurringScheduleCalculator.computeDueBatch(rule, today = LocalDate.of(2026, 12, 20))
        assertEquals(
            listOf(
                LocalDate.of(2026, 10, 15),
                LocalDate.of(2026, 11, 15),
                LocalDate.of(2026, 12, 15)
            ),
            batch.dueDates
        )
        assertNull(batch.nextRunDateAfterBatch)
        assertTrue(batch.shouldDisable)
    }

    @Test
    fun `disabled rule produces empty batch without mutating schedule`() {
        val rule = sampleRule(isEnabled = false, nextRunDateIso = "2026-01-31")
        val batch = RecurringScheduleCalculator.computeDueBatch(rule, today = LocalDate.of(2026, 12, 20))
        assertTrue(batch.dueDates.isEmpty())
        assertFalse(batch.shouldDisable)
        assertEquals(LocalDate.of(2026, 1, 31), batch.nextRunDateAfterBatch)
    }

    @Test
    fun `validates invalid rules cleanly`() {
        assertNull(RecurringScheduleCalculator.validateRule(sampleRule()))
        assertNotNull(RecurringScheduleCalculator.validateRule(sampleRule().copy(name = " ")))
        assertNotNull(RecurringScheduleCalculator.validateRule(sampleRule().copy(amountCents = 0L)))
        assertNotNull(RecurringScheduleCalculator.validateRule(sampleRule().copy(type = TransactionType.REFUND)))
        assertNotNull(
            RecurringScheduleCalculator.validateRule(
                sampleRule().copy(type = TransactionType.TRANSFER, toAccountId = 3L)
            )
        )
        assertNotNull(
            RecurringScheduleCalculator.validateRule(
                sampleRule(startDateIso = "2026-05-10", endDateIso = "2026-05-01")
            )
        )
    }
}
