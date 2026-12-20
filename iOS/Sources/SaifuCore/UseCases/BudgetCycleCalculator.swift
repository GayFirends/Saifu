import Foundation

public struct ResolvedBudget: Equatable, Sendable {
    public let effectiveBudget: Budget
    public let isInherited: Bool
    public let sourceYearMonth: String
    public let previousActiveLimitCents: Int64?
}

public enum BudgetCycleCalculator {
    public static let minStartDay = 1
    public static let maxStartDay = 31

    public static func normalizeStartDay(_ day: Int) -> Int {
        min(max(day, minStartDay), maxStartDay)
    }

    public static func periodForAnchor(
        _ anchorMonth: YearMonthKey,
        startDay: Int,
        calendar: Calendar = .current
    ) -> BudgetPeriod {
        let normalizedDay = normalizeStartDay(startDay)
        let startDate = calendar.startOfDay(for: anchorMonth.date(day: normalizedDay, calendar: calendar))
        let nextAnchor = anchorMonth.addingMonths(1)
        let nextStartDate = calendar.startOfDay(for: nextAnchor.date(day: normalizedDay, calendar: calendar))
        let endDateInclusive = calendar.date(byAdding: .day, value: -1, to: nextStartDate) ?? startDate
        return BudgetPeriod(
            periodKey: anchorMonth.isoString,
            startDate: startDate,
            endDateInclusive: endDateInclusive,
            startDaySetting: normalizedDay
        )
    }

    public static func periodContaining(
        _ date: Date,
        startDay: Int,
        calendar: Calendar = .current
    ) -> BudgetPeriod {
        let normalizedDay = normalizeStartDay(startDay)
        let dayStart = calendar.startOfDay(for: date)
        let currentMonth = YearMonthKey.from(date: dayStart, calendar: calendar)
        let thisMonthStart = calendar.startOfDay(for: currentMonth.date(day: normalizedDay, calendar: calendar))
        let anchor = dayStart >= thisMonthStart ? currentMonth : currentMonth.addingMonths(-1)
        return periodForAnchor(anchor, startDay: normalizedDay, calendar: calendar)
    }

    public static func periodRangeEpochMs(
        _ period: BudgetPeriod,
        calendar: Calendar = .current
    ) -> (startMs: Int64, endExclusiveMs: Int64) {
        let start = calendar.startOfDay(for: period.startDate)
        let nextDay = calendar.date(byAdding: .day, value: 1, to: calendar.startOfDay(for: period.endDateInclusive)) ?? start
        return (
            Int64(start.timeIntervalSince1970 * 1000),
            Int64(nextDay.timeIntervalSince1970 * 1000)
        )
    }

    public static func remainingDaysInclusive(
        period: BudgetPeriod,
        today: Date = Date(),
        calendar: Calendar = .current
    ) -> Int? {
        let todayStart = calendar.startOfDay(for: today)
        let start = calendar.startOfDay(for: period.startDate)
        let end = calendar.startOfDay(for: period.endDateInclusive)
        if todayStart < start || todayStart > end {
            return nil
        }
        let diff = calendar.dateComponents([.day], from: todayStart, to: end).day ?? 0
        return diff + 1
    }

    public static func resolveEffectiveBudgets(
        allBudgets: [Budget],
        targetPeriodKey: String
    ) -> [ResolvedBudget] {
        let grouped = Dictionary(grouping: allBudgets, by: { $0.categoryId })
        var results: [ResolvedBudget] = []

        for (_, group) in grouped {
            let eligible = group
                .filter { $0.yearMonth <= targetPeriodKey }
                .sorted { lhs, rhs in
                    if lhs.yearMonth != rhs.yearMonth { return lhs.yearMonth < rhs.yearMonth }
                    if lhs.updatedAtEpochMs != rhs.updatedAtEpochMs { return lhs.updatedAtEpochMs < rhs.updatedAtEpochMs }
                    return lhs.id < rhs.id
                }

            guard let latest = eligible.last, latest.limitCents > 0 else { continue }

            let previousActive = eligible
                .filter { $0.yearMonth < targetPeriodKey }
                .last
                .flatMap { $0.limitCents > 0 ? $0.limitCents : nil }

            var effective = latest
            effective.yearMonth = targetPeriodKey

            results.append(ResolvedBudget(
                effectiveBudget: effective,
                isInherited: latest.yearMonth != targetPeriodKey,
                sourceYearMonth: latest.yearMonth,
                previousActiveLimitCents: previousActive
            ))
        }

        return results.sorted { lhs, rhs in
            let lIsCategory = lhs.effectiveBudget.categoryId != nil
            let rIsCategory = rhs.effectiveBudget.categoryId != nil
            if lIsCategory != rIsCategory { return !lIsCategory }
            return (lhs.effectiveBudget.categoryId ?? 0) < (rhs.effectiveBudget.categoryId ?? 0)
        }
    }
}
