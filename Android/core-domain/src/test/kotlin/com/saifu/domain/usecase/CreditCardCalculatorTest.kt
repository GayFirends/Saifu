package com.saifu.domain.usecase

import com.saifu.domain.model.Account
import com.saifu.domain.model.AccountType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CreditCardCalculatorTest {

    private fun card(
        balanceCents: Long = -320_000L,
        creditLimitCents: Long? = 1_000_000L,
        billingDay: Int? = 5,
        repaymentDay: Int? = 23,
        reminderEnabled: Boolean = true,
        reminderDaysBefore: Int = 3
    ) = Account(
        id = 4L,
        name = "招行信用卡",
        type = AccountType.CREDIT_CARD,
        balanceCents = balanceCents,
        creditLimitCents = creditLimitCents,
        billingDay = billingDay,
        repaymentDay = repaymentDay,
        reminderEnabled = reminderEnabled,
        reminderDaysBefore = reminderDaysBefore
    )

    @Test
    fun `computes used credit available credit utilization and repayment reminder window`() {
        val status = CreditCardCalculator.computeStatus(
            account = card(balanceCents = -320_000L, creditLimitCents = 1_000_000L, billingDay = 5, repaymentDay = 23),
            today = LocalDate.of(2026, 12, 20)
        )
        assertEquals(320_000L, status.usedCreditCents)
        assertEquals(680_000L, status.availableCreditCents)
        assertEquals(0.32f, status.utilizationRatio!!, 0.001f)
        assertEquals(LocalDate.of(2027, 1, 5), status.nextBillingDate)
        assertEquals(LocalDate.of(2026, 12, 23), status.nextRepaymentDate)
        assertEquals(3, status.daysUntilRepayment)
        assertTrue(status.shouldRemindToday)
    }

    @Test
    fun `does not trigger repayment reminder when balance is zero or outside reminder window`() {
        val zeroDebt = CreditCardCalculator.computeStatus(
            account = card(balanceCents = 0L),
            today = LocalDate.of(2026, 12, 22)
        )
        assertFalse(zeroDebt.shouldRemindToday)

        val farFromDue = CreditCardCalculator.computeStatus(
            account = card(balanceCents = -100_000L, repaymentDay = 23, reminderDaysBefore = 3),
            today = LocalDate.of(2026, 12, 15)
        )
        assertEquals(8, farFromDue.daysUntilRepayment)
        assertFalse(farFromDue.shouldRemindToday)
    }

    @Test
    fun `computes interest free days across month boundary accurately`() {
        // Billing day 5, repayment day 23.
        // Purchase on Dec 6 -> enters Jan 5 statement -> due Jan 23 => 48 days interest-free
        val maxFree = CreditCardCalculator.computeInterestFreeDaysForPurchase(
            purchaseDate = LocalDate.of(2026, 12, 6),
            billingDay = 5,
            repaymentDay = 23
        )
        assertEquals(48, maxFree)

        // Purchase on Dec 5 -> enters Dec 5 statement -> due Dec 23 => 18 days interest-free
        val minFree = CreditCardCalculator.computeInterestFreeDaysForPurchase(
            purchaseDate = LocalDate.of(2026, 12, 5),
            billingDay = 5,
            repaymentDay = 23
        )
        assertEquals(18, minFree)

        // Cross-month case: billing day 25, repayment day 13.
        // Purchase on Dec 25 -> Dec 25 statement -> due Jan 13 => 19 days
        val crossMonth = CreditCardCalculator.computeInterestFreeDaysForPurchase(
            purchaseDate = LocalDate.of(2026, 12, 25),
            billingDay = 25,
            repaymentDay = 13
        )
        assertEquals(19, crossMonth)
    }
}
