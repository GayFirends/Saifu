import Foundation

public struct DueRecurringBatch: Equatable, Sendable {
    public let dueDates: [CalendarDate]
    public let nextRunDateAfterBatch: CalendarDate?
    public let shouldDisable: Bool
}

public enum RecurringScheduleCalculator {
    public static let maxCatchUpOccurrences = 36

    public static func validateRule(_ rule: RecurringRule) -> String? {
        if rule.name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return "请输入规则名称" }
        if rule.amountCents <= 0 { return "金额必须大于 0" }
        if rule.accountId <= 0 { return "请选择账户" }
        if rule.interval < 1 { return "重复间隔必须大于等于 1" }
        switch rule.type {
        case .expense, .income:
            if (rule.categoryId ?? 0) <= 0 { return "请选择分类" }
        case .transfer:
            guard let toId = rule.toAccountId, toId > 0 else { return "请选择转入账户" }
            if toId == rule.accountId { return "转出和转入账户不能相同" }
        case .refund:
            return "周期记账不支持退款类型"
        }
        guard let start = CalendarDate(isoString: rule.startDateIso) else {
            return "开始日期格式无效"
        }
        if let endStr = rule.endDateIso, !endStr.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            guard let end = CalendarDate(isoString: endStr) else {
                return "结束日期格式无效"
            }
            if end < start { return "结束日期不能早于开始日期" }
        }
        return nil
    }

    public static func computeInitialNextRunDate(
        frequency: RecurrenceFrequency,
        startDate: CalendarDate,
        dayOfMonth: Int? = nil,
        dayOfWeek: Int? = nil
    ) -> CalendarDate {
        switch frequency {
        case .daily:
            return startDate
        case .workdays:
            return nextWorkdayOnOrAfter(startDate)
        case .weekly:
            let targetDow = min(max(dayOfWeek ?? startDate.isoWeekday, 1), 7)
            var d = startDate
            while d.isoWeekday != targetDow {
                d = d.addingDays(1)
            }
            return d
        case .monthly:
            let targetDay = min(max(dayOfMonth ?? startDate.day, 1), 31)
            let candidate = CalendarDate(year: startDate.year, month: startDate.month, day: targetDay)
            if candidate >= startDate {
                return candidate
            }
            return startDate.addingMonthsClamped(1, anchorDay: targetDay)
        case .yearly:
            let targetDay = min(max(dayOfMonth ?? startDate.day, 1), 31)
            let candidate = CalendarDate(year: startDate.year, month: startDate.month, day: targetDay)
            if candidate >= startDate {
                return candidate
            }
            return CalendarDate(year: startDate.year + 1, month: startDate.month, day: targetDay)
        }
    }

    public static func nextOccurrenceAfter(rule: RecurringRule, currentDate: CalendarDate) -> CalendarDate? {
        let step = max(rule.interval, 1)
        let endDate = rule.endDateIso.flatMap { CalendarDate(isoString: $0) }
        let startParsed = CalendarDate(isoString: rule.startDateIso) ?? currentDate

        let next: CalendarDate
        switch rule.frequency {
        case .daily:
            next = currentDate.addingDays(step)
        case .weekly:
            next = currentDate.addingDays(step * 7)
        case .monthly:
            let anchorDay = min(max(rule.dayOfMonth ?? startParsed.day, 1), 31)
            next = currentDate.addingMonthsClamped(step, anchorDay: anchorDay)
        case .yearly:
            let anchorDay = min(max(rule.dayOfMonth ?? startParsed.day, 1), 31)
            next = CalendarDate(year: currentDate.year + step, month: startParsed.month, day: anchorDay)
        case .workdays:
            var d = currentDate
            for _ in 0..<step {
                d = nextWorkdayOnOrAfter(d.addingDays(1))
            }
            next = d
        }

        if let endDate, next > endDate { return nil }
        return next
    }

    public static func computeDueBatch(
        rule: RecurringRule,
        today: CalendarDate = .today(),
        maxCatchUp: Int = maxCatchUpOccurrences
    ) -> DueRecurringBatch {
        if !rule.isEnabled {
            return DueRecurringBatch(
                dueDates: [],
                nextRunDateAfterBatch: CalendarDate(isoString: rule.nextRunDateIso),
                shouldDisable: false
            )
        }
        let endDate = rule.endDateIso.flatMap { CalendarDate(isoString: $0) }
        guard let cursor = CalendarDate(isoString: rule.nextRunDateIso) else {
            return DueRecurringBatch(dueDates: [], nextRunDateAfterBatch: nil, shouldDisable: true)
        }
        if let endDate, cursor > endDate {
            return DueRecurringBatch(dueDates: [], nextRunDateAfterBatch: nil, shouldDisable: true)
        }

        var due: [CalendarDate] = []
        var nextAfter: CalendarDate? = cursor
        while let current = nextAfter, current <= today, due.count < maxCatchUp {
            if let endDate, current > endDate {
                nextAfter = nil
                break
            }
            due.append(current)
            nextAfter = nextOccurrenceAfter(rule: rule, currentDate: current)
        }

        return DueRecurringBatch(
            dueDates: due,
            nextRunDateAfterBatch: nextAfter,
            shouldDisable: nextAfter == nil
        )
    }

    public static func frequencyLabel(_ rule: RecurringRule) -> String {
        let start = CalendarDate(isoString: rule.startDateIso)
        switch rule.frequency {
        case .daily:
            return rule.interval == 1 ? "每天" : "每 \(rule.interval) 天"
        case .workdays:
            return "每个工作日（周一至周五）"
        case .weekly:
            let dowNames = [1: "周一", 2: "周二", 3: "周三", 4: "周四", 5: "周五", 6: "周六", 7: "周日"]
            let dow = dowNames[rule.dayOfWeek ?? start?.isoWeekday ?? 1] ?? "周一"
            return rule.interval == 1 ? "每\(dow)" : "每 \(rule.interval) 周\(dow)"
        case .monthly:
            let day = rule.dayOfMonth ?? start?.day ?? 1
            return rule.interval == 1 ? "每月 \(day) 日" : "每 \(rule.interval) 个月 \(day) 日"
        case .yearly:
            let m = start?.month ?? 1
            let d = rule.dayOfMonth ?? start?.day ?? 1
            return rule.interval == 1 ? "每年 \(m)月\(d)日" : "每 \(rule.interval) 年 \(m)月\(d)日"
        }
    }

    private static func nextWorkdayOnOrAfter(_ date: CalendarDate) -> CalendarDate {
        var d = date
        while d.isoWeekday == 6 || d.isoWeekday == 7 {
            d = d.addingDays(1)
        }
        return d
    }
}
