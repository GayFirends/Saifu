import Foundation

public enum SavingsGoalCalculator {

    public static func validateGoal(_ goal: SavingsGoal) -> String? {
        if goal.name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return "目标名称不能为空"
        }
        if goal.targetAmountCents <= 0 {
            return "目标金额必须大于 0"
        }
        if goal.monthlyPlanCents < 0 {
            return "每月定投计划不能为负数"
        }
        if let rawDate = goal.targetDateIso?.trimmingCharacters(in: .whitespacesAndNewlines),
           !rawDate.isEmpty,
           CalendarDate(isoString: rawDate) == nil {
            return "目标日期格式无效（应为 YYYY-MM-DD）"
        }
        return nil
    }

    public static func computeProgress(
        goal: SavingsGoal,
        accountsById: [Int64: Account],
        contributions: [SavingsContribution],
        rates: [String: CurrencyRate] = [:],
        today: CalendarDate = .today(),
        calendar: Calendar = .current
    ) -> SavingsGoalProgress {
        let linkedAccount = goal.linkedAccountId.flatMap { accountsById[$0] }
        let effectiveSavedCents: Int64
        if let linkedAccount = linkedAccount {
            let converted = CurrencyConverter.convertCents(
                amountCents: linkedAccount.balanceCents,
                fromCurrency: linkedAccount.currencyCode,
                toCurrency: goal.currencyCode,
                rates: rates
            )
            effectiveSavedCents = max(converted, 0)
        } else {
            effectiveSavedCents = max(goal.savedAmountCents, 0)
        }

        let remainingCents = max(goal.targetAmountCents - effectiveSavedCents, 0)
        let progressRatio: Double = goal.targetAmountCents > 0
            ? min(max(Double(effectiveSavedCents) / Double(goal.targetAmountCents), 0.0), 1.0)
            : 0.0

        let targetDate: CalendarDate? = goal.targetDateIso
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .flatMap { $0.isEmpty ? nil : CalendarDate(isoString: $0) }
        let daysRemaining: Int? = targetDate.map { today.daysUntil($0) }

        let effectiveMonthlyPaceCents: Int64
        if goal.monthlyPlanCents > 0 {
            effectiveMonthlyPaceCents = goal.monthlyPlanCents
        } else {
            let ninetyDaysAgoDate = today.addingDays(-90).toDate(calendar: calendar, hour: 0)
            let ninetyDaysAgoMs = Int64(ninetyDaysAgoDate.timeIntervalSince1970 * 1000)
            let recentNetCents = contributions
                .filter { $0.goalId == goal.id && $0.occurredAtEpochMs >= ninetyDaysAgoMs }
                .reduce(Int64(0)) { $0 + $1.amountCents }
            effectiveMonthlyPaceCents = recentNetCents > 0 ? recentNetCents / 3 : 0
        }

        let estimatedCompletionDate: CalendarDate?
        if remainingCents == 0 {
            estimatedCompletionDate = today
        } else if effectiveMonthlyPaceCents > 0 {
            let monthsNeeded = min(Int(ceil(Double(remainingCents) / Double(effectiveMonthlyPaceCents))), 1_200)
            estimatedCompletionDate = today.addingMonthsClamped(monthsNeeded)
        } else {
            estimatedCompletionDate = nil
        }

        let requiredMonthlyCents: Int64?
        if remainingCents == 0 {
            requiredMonthlyCents = 0
        } else if targetDate == nil {
            requiredMonthlyCents = nil
        } else if let days = daysRemaining, days <= 0 {
            requiredMonthlyCents = remainingCents
        } else {
            let monthsLeft = max(1.0, Double(daysRemaining ?? 30) / 30.4375)
            requiredMonthlyCents = Int64(ceil(Double(remainingCents) / monthsLeft))
        }

        let isOnTrack: Bool
        if remainingCents == 0 {
            isOnTrack = true
        } else if let targetDate = targetDate {
            if let days = daysRemaining, days < 0 {
                isOnTrack = false
            } else if let est = estimatedCompletionDate {
                isOnTrack = est <= targetDate
            } else {
                isOnTrack = false
            }
        } else {
            isOnTrack = effectiveMonthlyPaceCents > 0 || effectiveSavedCents > 0
        }

        return SavingsGoalProgress(
            goal: goal,
            effectiveSavedCents: effectiveSavedCents,
            remainingCents: remainingCents,
            progressRatio: progressRatio,
            estimatedCompletionDateIso: estimatedCompletionDate?.isoString,
            requiredMonthlyCents: requiredMonthlyCents,
            daysRemaining: daysRemaining,
            isOnTrack: isOnTrack,
            isLinkedToAccount: linkedAccount != nil,
            linkedAccountName: linkedAccount?.name
        )
    }

    public static func computeSummary(
        progressList: [SavingsGoalProgress],
        rates: [String: CurrencyRate] = [:],
        baseCurrencyCode: String = CurrencyConverter.defaultCurrency
    ) -> SavingsGoalsSummary {
        let visible = progressList.filter { $0.goal.status != .archived }
        var activeCount = 0
        var completedCount = 0
        var totalTarget: Int64 = 0
        var totalSaved: Int64 = 0

        for p in visible {
            let isCompleted = p.goal.status == .completed || p.remainingCents == 0
            if isCompleted { completedCount += 1 } else { activeCount += 1 }
            totalTarget += CurrencyConverter.convertCents(
                amountCents: p.goal.targetAmountCents,
                fromCurrency: p.goal.currencyCode,
                toCurrency: baseCurrencyCode,
                rates: rates
            )
            totalSaved += CurrencyConverter.convertCents(
                amountCents: min(p.effectiveSavedCents, p.goal.targetAmountCents),
                fromCurrency: p.goal.currencyCode,
                toCurrency: baseCurrencyCode,
                rates: rates
            )
        }

        let ratio = totalTarget > 0
            ? min(max(Double(totalSaved) / Double(totalTarget), 0.0), 1.0)
            : 0.0

        return SavingsGoalsSummary(
            activeGoalCount: activeCount,
            completedGoalCount: completedCount,
            totalTargetCents: totalTarget,
            totalSavedCents: totalSaved,
            overallProgressRatio: ratio,
            baseCurrencyCode: baseCurrencyCode
        )
    }

    public static func recentContributionsForGoal(
        goalId: Int64,
        contributions: [SavingsContribution]
    ) -> [SavingsContribution] {
        contributions
            .filter { $0.goalId == goalId }
            .sorted { $0.occurredAtEpochMs > $1.occurredAtEpochMs }
    }
}
