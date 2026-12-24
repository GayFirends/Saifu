import Foundation

public enum InstallmentCalculator {

    public static func validatePlan(_ plan: InstallmentPlan) -> String? {
        if plan.name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return "请输入分期名称" }
        if plan.accountId <= 0 { return "请选择关联账户" }
        if plan.categoryId <= 0 { return "请选择支出分类" }
        if plan.totalPrincipalCents <= 0 { return "分期本金必须大于 0" }
        if !(2...120).contains(plan.totalPeriods) { return "分期期数需在 2 至 120 期之间" }
        if plan.completedPeriods < 0 || plan.completedPeriods > plan.totalPeriods { return "已还期数无效" }
        if plan.feePerPeriodCents < 0 { return "每期手续费不能为负" }
        if CalendarDate(isoString: plan.startDateIso) == nil { return "首期日期格式无效" }
        if CalendarDate(isoString: plan.nextDueDateIso) == nil { return "下期日期格式无效" }
        return nil
    }

    /// Exact integer-cent principal for 1-indexed `periodNumber`.
    /// Period 1 absorbs any remainder so sum(1...totalPeriods) == totalPrincipalCents.
    public static func periodPrincipalCents(plan: InstallmentPlan, periodNumber: Int) -> Int64 {
        guard plan.totalPeriods > 0, periodNumber >= 1, periodNumber <= plan.totalPeriods else { return 0 }
        let base = plan.totalPrincipalCents / Int64(plan.totalPeriods)
        let remainder = plan.totalPrincipalCents % Int64(plan.totalPeriods)
        return periodNumber == 1 ? base + remainder : base
    }

    public static func periodTotalCents(plan: InstallmentPlan, periodNumber: Int) -> Int64 {
        guard plan.totalPeriods > 0, periodNumber >= 1, periodNumber <= plan.totalPeriods else { return 0 }
        return periodPrincipalCents(plan: plan, periodNumber: periodNumber) + plan.feePerPeriodCents
    }

    public static func nextPeriodNumber(plan: InstallmentPlan) -> Int? {
        guard plan.status == .active, plan.totalPeriods > 0 else { return nil }
        let next = max(plan.completedPeriods, 0) + 1
        return next <= plan.totalPeriods ? next : nil
    }

    public static func remainingPeriods(plan: InstallmentPlan) -> Int {
        guard plan.status == .active, plan.totalPeriods > 0 else { return 0 }
        return max(plan.totalPeriods - max(plan.completedPeriods, 0), 0)
    }

    public static func remainingPrincipalCents(plan: InstallmentPlan) -> Int64 {
        guard plan.status == .active, plan.totalPeriods > 0 else { return 0 }
        let start = max(plan.completedPeriods, 0) + 1
        guard start <= plan.totalPeriods else { return 0 }
        var sum: Int64 = 0
        for p in start...plan.totalPeriods {
            sum += periodPrincipalCents(plan: plan, periodNumber: p)
        }
        return sum
    }

    public static func remainingTotalWithFeesCents(plan: InstallmentPlan) -> Int64 {
        let rem = remainingPeriods(plan: plan)
        guard rem > 0 else { return 0 }
        return remainingPrincipalCents(plan: plan) + plan.feePerPeriodCents * Int64(rem)
    }

    public static func dueDateForPeriod(startDateIso: String, periodNumber: Int) -> CalendarDate {
        let start = CalendarDate(isoString: startDateIso) ?? .today()
        return start.addingMonthsClamped(periodNumber - 1, anchorDay: start.day)
    }

    public static func summarize(_ plans: [InstallmentPlan]) -> InstallmentSummary {
        summarize(
            plans,
            accountsById: [:],
            rates: [:],
            baseCurrencyCode: CurrencyConverter.defaultCurrency
        )
    }

    public static func summarize(
        _ plans: [InstallmentPlan],
        accountsById: [Int64: Account],
        rates: [String: CurrencyRate] = [:],
        baseCurrencyCode: String = CurrencyConverter.defaultCurrency
    ) -> InstallmentSummary {
        let active = plans.filter { $0.status == .active && remainingPeriods(plan: $0) > 0 }
        func convertForPlan(_ plan: InstallmentPlan, _ amountCents: Int64) -> Int64 {
            let fromCurrency = accountsById[plan.accountId]?.currencyCode ?? baseCurrencyCode
            return CurrencyConverter.convertCents(
                amountCents: amountCents,
                fromCurrency: fromCurrency,
                toCurrency: baseCurrencyCode,
                rates: rates
            )
        }
        let remPrincipal = active.reduce(Int64(0)) { $0 + convertForPlan($1, remainingPrincipalCents(plan: $1)) }
        let remTotal = active.reduce(Int64(0)) { $0 + convertForPlan($1, remainingTotalWithFeesCents(plan: $1)) }
        let nextSum = active.reduce(Int64(0)) { acc, plan in
            guard let p = nextPeriodNumber(plan: plan) else { return acc }
            return acc + convertForPlan(plan, periodTotalCents(plan: plan, periodNumber: p))
        }
        return InstallmentSummary(
            activePlanCount: active.count,
            remainingPrincipalCents: remPrincipal,
            remainingTotalWithFeesCents: remTotal,
            nextPeriodTotalCents: nextSum
        )
    }
}
