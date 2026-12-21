import Foundation

public enum CreditCardCalculator {

    public static func computeStatus(account: Account, today: CalendarDate = .today()) -> CreditCardStatus {
        let used = max(-account.balanceCents, 0)
        let limit = (account.creditLimitCents ?? 0) > 0 ? account.creditLimitCents : nil
        let available = limit.map { $0 - used }
        let ratio = limit.map { Double(used) / Double($0) }

        let nextBill = account.billingDay.map { nextOccurrenceOfDay(from: today, targetDay: $0) }
        let nextRepay = account.repaymentDay.map { nextOccurrenceOfDay(from: today, targetDay: $0) }
        let daysUntilRepay = nextRepay.map { today.daysUntil($0) }

        let interestFreeDays: Int?
        if let bill = account.billingDay, let repay = account.repaymentDay {
            interestFreeDays = computeInterestFreeDaysForPurchase(
                purchaseDate: today,
                billingDay: bill,
                repaymentDay: repay
            )
        } else {
            interestFreeDays = nil
        }

        let remindWindow = min(max(account.reminderDaysBefore, 0), 15)
        let shouldRemind = account.reminderEnabled &&
            !account.isArchived &&
            used > 0 &&
            (daysUntilRepay.map { (0...remindWindow).contains($0) } ?? false)

        return CreditCardStatus(
            account: account,
            usedCreditCents: used,
            availableCreditCents: available,
            utilizationRatio: ratio,
            nextBillingDate: nextBill,
            nextRepaymentDate: nextRepay,
            daysUntilRepayment: daysUntilRepay,
            interestFreeDaysToday: interestFreeDays,
            shouldRemindToday: shouldRemind
        )
    }

    public static func nextOccurrenceOfDay(from date: CalendarDate, targetDay: Int) -> CalendarDate {
        let clamped = min(max(targetDay, 1), 31)
        let thisMonth = CalendarDate(year: date.year, month: date.month, day: clamped)
        if thisMonth >= date {
            return thisMonth
        }
        return date.addingMonthsClamped(1, anchorDay: clamped)
    }

    public static func computeInterestFreeDaysForPurchase(
        purchaseDate: CalendarDate,
        billingDay: Int,
        repaymentDay: Int
    ) -> Int {
        let statementDate = nextOccurrenceOfDay(from: purchaseDate, targetDay: billingDay)
        let dueDate = nextOccurrenceOfDay(from: statementDate.addingDays(1), targetDay: repaymentDay)
        return max(purchaseDate.daysUntil(dueDate), 0)
    }
}
