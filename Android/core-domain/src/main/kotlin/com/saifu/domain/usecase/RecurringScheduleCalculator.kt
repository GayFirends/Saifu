package com.saifu.domain.usecase

import com.saifu.domain.model.RecurrenceFrequency
import com.saifu.domain.model.RecurringRule
import com.saifu.domain.model.TransactionType
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

data class DueRecurringBatch(
    val dueDates: List<LocalDate>,
    val nextRunDateAfterBatch: LocalDate?,
    val shouldDisable: Boolean
)

object RecurringScheduleCalculator {

    private const val MAX_CATCH_UP_OCCURRENCES = 36

    fun validateRule(rule: RecurringRule): String? {
        if (rule.name.isBlank()) return "请输入规则名称"
        if (rule.amountCents <= 0L) return "金额必须大于 0"
        if (rule.accountId <= 0L) return "请选择账户"
        if (rule.interval < 1) return "重复间隔必须大于等于 1"
        when (rule.type) {
            TransactionType.EXPENSE, TransactionType.INCOME -> {
                if (rule.categoryId == null || rule.categoryId <= 0L) return "请选择分类"
            }
            TransactionType.TRANSFER -> {
                if (rule.toAccountId == null || rule.toAccountId <= 0L) return "请选择转入账户"
                if (rule.toAccountId == rule.accountId) return "转出和转入账户不能相同"
            }
            TransactionType.REFUND -> return "周期记账不支持退款类型"
        }
        val start = runCatching { LocalDate.parse(rule.startDateIso) }.getOrNull()
            ?: return "开始日期格式无效"
        val end = rule.endDateIso?.takeIf { it.isNotBlank() }?.let {
            runCatching { LocalDate.parse(it) }.getOrNull() ?: return "结束日期格式无效"
        }
        if (end != null && end.isBefore(start)) return "结束日期不能早于开始日期"
        return null
    }

    fun computeInitialNextRunDate(
        frequency: RecurrenceFrequency,
        startDate: LocalDate,
        dayOfMonth: Int? = null,
        dayOfWeek: Int? = null
    ): LocalDate {
        return when (frequency) {
            RecurrenceFrequency.DAILY -> startDate
            RecurrenceFrequency.WORKDAYS -> nextWorkdayOnOrAfter(startDate)
            RecurrenceFrequency.WEEKLY -> {
                val targetDow = DayOfWeek.of((dayOfWeek ?: startDate.dayOfWeek.value).coerceIn(1, 7))
                var d = startDate
                while (d.dayOfWeek != targetDow) {
                    d = d.plusDays(1)
                }
                d
            }
            RecurrenceFrequency.MONTHLY -> {
                val targetDay = (dayOfMonth ?: startDate.dayOfMonth).coerceIn(1, 31)
                val ym = YearMonth.from(startDate)
                val candidate = ym.atDay(minOf(targetDay, ym.lengthOfMonth()))
                if (!candidate.isBefore(startDate)) {
                    candidate
                } else {
                    val nextYm = ym.plusMonths(1)
                    nextYm.atDay(minOf(targetDay, nextYm.lengthOfMonth()))
                }
            }
            RecurrenceFrequency.YEARLY -> {
                val targetDay = (dayOfMonth ?: startDate.dayOfMonth).coerceIn(1, 31)
                val ym = YearMonth.of(startDate.year, startDate.month)
                val candidate = ym.atDay(minOf(targetDay, ym.lengthOfMonth()))
                if (!candidate.isBefore(startDate)) {
                    candidate
                } else {
                    val nextYm = ym.plusYears(1)
                    nextYm.atDay(minOf(targetDay, nextYm.lengthOfMonth()))
                }
            }
        }
    }

    fun nextOccurrenceAfter(rule: RecurringRule, currentDate: LocalDate): LocalDate? {
        val step = rule.interval.coerceAtLeast(1).toLong()
        val endDate = rule.endDateIso?.takeIf { it.isNotBlank() }?.let {
            runCatching { LocalDate.parse(it) }.getOrNull()
        }
        val next = when (rule.frequency) {
            RecurrenceFrequency.DAILY -> currentDate.plusDays(step)
            RecurrenceFrequency.WEEKLY -> currentDate.plusWeeks(step)
            RecurrenceFrequency.MONTHLY -> {
                val anchorDay = (rule.dayOfMonth
                    ?: runCatching { LocalDate.parse(rule.startDateIso).dayOfMonth }.getOrDefault(currentDate.dayOfMonth))
                    .coerceIn(1, 31)
                val targetYm = YearMonth.from(currentDate).plusMonths(step)
                targetYm.atDay(minOf(anchorDay, targetYm.lengthOfMonth()))
            }
            RecurrenceFrequency.YEARLY -> {
                val startParsed = runCatching { LocalDate.parse(rule.startDateIso) }.getOrDefault(currentDate)
                val anchorDay = (rule.dayOfMonth ?: startParsed.dayOfMonth).coerceIn(1, 31)
                val targetYm = YearMonth.of(currentDate.year + step.toInt(), startParsed.month)
                targetYm.atDay(minOf(anchorDay, targetYm.lengthOfMonth()))
            }
            RecurrenceFrequency.WORKDAYS -> {
                var d = currentDate
                var remaining = step
                while (remaining > 0L) {
                    d = nextWorkdayOnOrAfter(d.plusDays(1))
                    remaining--
                }
                d
            }
        }
        return if (endDate != null && next.isAfter(endDate)) null else next
    }

    fun computeDueBatch(
        rule: RecurringRule,
        today: LocalDate,
        maxCatchUp: Int = MAX_CATCH_UP_OCCURRENCES
    ): DueRecurringBatch {
        if (!rule.isEnabled) {
            return DueRecurringBatch(emptyList(), runCatching { LocalDate.parse(rule.nextRunDateIso) }.getOrNull(), false)
        }
        val endDate = rule.endDateIso?.takeIf { it.isNotBlank() }?.let {
            runCatching { LocalDate.parse(it) }.getOrNull()
        }
        var cursor = runCatching { LocalDate.parse(rule.nextRunDateIso) }.getOrNull()
            ?: return DueRecurringBatch(emptyList(), null, true)

        if (endDate != null && cursor.isAfter(endDate)) {
            return DueRecurringBatch(emptyList(), null, true)
        }

        val due = mutableListOf<LocalDate>()
        var nextAfter: LocalDate? = cursor
        while (nextAfter != null && !nextAfter.isAfter(today) && due.size < maxCatchUp) {
            if (endDate != null && nextAfter.isAfter(endDate)) {
                nextAfter = null
                break
            }
            due.add(nextAfter)
            nextAfter = nextOccurrenceAfter(rule, nextAfter)
        }
        val shouldDisable = nextAfter == null
        return DueRecurringBatch(
            dueDates = due,
            nextRunDateAfterBatch = nextAfter,
            shouldDisable = shouldDisable
        )
    }

    fun frequencyLabel(rule: RecurringRule): String = when (rule.frequency) {
        RecurrenceFrequency.DAILY -> if (rule.interval == 1) "每天" else "每 ${rule.interval} 天"
        RecurrenceFrequency.WORKDAYS -> "每个工作日 (周一至周五)"
        RecurrenceFrequency.WEEKLY -> {
            val dow = when (rule.dayOfWeek ?: runCatching { LocalDate.parse(rule.startDateIso).dayOfWeek.value }.getOrDefault(1)) {
                1 -> "周一"
                2 -> "周二"
                3 -> "周三"
                4 -> "周四"
                5 -> "周五"
                6 -> "周六"
                else -> "周日"
            }
            if (rule.interval == 1) "每周$dow" else "每 ${rule.interval} 周$dow"
        }
        RecurrenceFrequency.MONTHLY -> {
            val day = rule.dayOfMonth ?: runCatching { LocalDate.parse(rule.startDateIso).dayOfMonth }.getOrDefault(1)
            if (rule.interval == 1) "每月 ${day} 日" else "每 ${rule.interval} 个月 ${day} 日"
        }
        RecurrenceFrequency.YEARLY -> {
            val start = runCatching { LocalDate.parse(rule.startDateIso) }.getOrNull()
            val m = start?.monthValue ?: 1
            val d = rule.dayOfMonth ?: start?.dayOfMonth ?: 1
            if (rule.interval == 1) "每年 ${m}月${d}日" else "每 ${rule.interval} 年 ${m}月${d}日"
        }
    }

    private fun nextWorkdayOnOrAfter(date: LocalDate): LocalDate {
        var d = date
        while (d.dayOfWeek == DayOfWeek.SATURDAY || d.dayOfWeek == DayOfWeek.SUNDAY) {
            d = d.plusDays(1)
        }
        return d
    }
}
