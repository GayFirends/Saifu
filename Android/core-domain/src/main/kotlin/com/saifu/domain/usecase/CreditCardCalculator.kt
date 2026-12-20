package com.saifu.domain.usecase

import com.saifu.domain.model.Account
import com.saifu.domain.model.AccountType
import com.saifu.domain.model.CreditCardStatus
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

object CreditCardCalculator {

    fun computeStatus(account: Account, today: LocalDate): CreditCardStatus {
        require(account.type == AccountType.CREDIT_CARD) { "Account must be CREDIT_CARD" }
        val used = (-account.balanceCents).coerceAtLeast(0L)
        val limit = account.creditLimitCents?.takeIf { it > 0L }
        val available = limit?.let { it - used }
        val ratio = limit?.let { used.toFloat() / it.toFloat() }

        val nextBill = account.billingDay?.let { nextOccurrenceOfDay(today, it) }
        val nextRepay = account.repaymentDay?.let { nextOccurrenceOfDay(today, it) }
        val daysUntilRepay = nextRepay?.let { ChronoUnit.DAYS.between(today, it).toInt() }

        val interestFreeDays = if (account.billingDay != null && account.repaymentDay != null) {
            computeInterestFreeDaysForPurchase(today, account.billingDay, account.repaymentDay)
        } else {
            null
        }

        val remindWindow = account.reminderDaysBefore.coerceIn(0, 15)
        val shouldRemind = account.reminderEnabled &&
            !account.isArchived &&
            daysUntilRepay != null &&
            daysUntilRepay in 0..remindWindow &&
            used > 0L

        return CreditCardStatus(
            account = account,
            usedCreditCents = used,
            availableCreditCents = available,
            utilizationRatio = ratio,
            nextBillingDate = nextBill,
            nextRepaymentDate = nextRepay,
            daysUntilRepayment = daysUntilRepay,
            interestFreeDaysToday = interestFreeDays,
            shouldRemindToday = shouldRemind
        )
    }

    fun nextOccurrenceOfDay(from: LocalDate, targetDay: Int): LocalDate {
        val clampedDay = targetDay.coerceIn(1, 31)
        val thisYm = YearMonth.from(from)
        val thisMonthDate = thisYm.atDay(minOf(clampedDay, thisYm.lengthOfMonth()))
        return if (!thisMonthDate.isBefore(from)) {
            thisMonthDate
        } else {
            val nextYm = thisYm.plusMonths(1)
            nextYm.atDay(minOf(clampedDay, nextYm.lengthOfMonth()))
        }
    }

    /**
     * Calculates how many interest-free days a purchase made on [purchaseDate] enjoys:
     * it enters the next billing statement strictly after [purchaseDate] (or on [purchaseDate] if today <= billingDay),
     * and is due on the first repayment day after that statement date.
     */
    fun computeInterestFreeDaysForPurchase(
        purchaseDate: LocalDate,
        billingDay: Int,
        repaymentDay: Int
    ): Int {
        val statementDate = nextOccurrenceOfDay(purchaseDate, billingDay)
        val dueDate = nextOccurrenceOfDay(statementDate.plusDays(1), repaymentDay)
        return ChronoUnit.DAYS.between(purchaseDate, dueDate).toInt().coerceAtLeast(0)
    }
}
