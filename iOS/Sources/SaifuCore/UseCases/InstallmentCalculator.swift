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
        guard (1...plan.totalPeriods).contains(periodNumber) else { return 0 }
        let base = plan.totalPrincipalCents / Int64(plan.totalPeriods)
        let remainder = plan.totalPrincipalCents % Int64(plan.totalPeriods)
        return periodNumber == 1 ? base + remainder : base
    }

    public static func periodTotalCents(plan: InstallmentPlan, periodNumber: Int) -> Int64 {
        periodPrincipalCents(plan: plan, periodNumber: periodNumber) + plan.feePerPeriodCents
    }

    public static func nextPeriodNumber(plan: InstallmentPlan) -> Int? {
        guard plan.status == .active else { return nil }
        let next = plan.completedPeriods + 1
        return next <= plan.totalPeriods ? next : nil
    }

    public static func remainingPeriods(plan: InstallmentPlan) -> Int {
        guard plan.status == .active else { return 0 }
        return max(plan.totalPeriods - plan.completedPeriods, 0)
    }

    public static func remainingPrincipalCents(plan: InstallmentPlan) -> Int64 {
        guard plan.status == .active, plan.completedPeriods < plan.totalPeriods else { return 0 }
        var sum: Int64 = 0
        for p in (plan.completedPeriods + 1)...plan.totalPeriods {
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
        let active = plans.filter { $0.status == .active && remainingPeriods(plan: $0) > 0 }
        let remPrincipal = active.reduce(Int64(0)) { $0 + remainingPrincipalCents(plan: $1) }
        let remTotal = active.reduce(Int64(0)) { $0 + remainingTotalWithFeesCents(plan: $1) }
        let nextSum = active.reduce(Int64(0)) { acc, plan in
            guard let p = nextPeriodNumber(plan: plan) else { return acc }
            return acc + periodTotalCents(plan: plan, periodNumber: p)
        }
        return InstallmentSummary(
            activePlanCount: active.count,
            remainingPrincipalCents: remPrincipal,
            remainingTotalWithFeesCents: remTotal,
            nextPeriodTotalCents: nextSum
        )
    }
}
