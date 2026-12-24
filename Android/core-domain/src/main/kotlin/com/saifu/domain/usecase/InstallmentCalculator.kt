package com.saifu.domain.usecase

import com.saifu.domain.model.Account
import com.saifu.domain.model.CurrencyRate
import com.saifu.domain.model.InstallmentPlan
import com.saifu.domain.model.InstallmentStatus
import com.saifu.domain.model.InstallmentSummary
import com.saifu.domain.util.CurrencyConverter
import java.time.LocalDate
import java.time.YearMonth

object InstallmentCalculator {

    fun validatePlan(plan: InstallmentPlan): String? {
        if (plan.name.isBlank()) return "请输入分期名称"
        if (plan.accountId <= 0L) return "请选择关联账户"
        if (plan.categoryId <= 0L) return "请选择支出分类"
        if (plan.totalPrincipalCents <= 0L) return "分期本金必须大于 0"
        if (plan.totalPeriods !in 2..120) return "分期期数需在 2 至 120 期之间"
        if (plan.completedPeriods < 0 || plan.completedPeriods > plan.totalPeriods) return "已还期数无效"
        if (plan.feePerPeriodCents < 0L) return "每期手续费不能为负"
        if (runCatching { LocalDate.parse(plan.startDateIso) }.isFailure) return "首期日期格式无效"
        if (runCatching { LocalDate.parse(plan.nextDueDateIso) }.isFailure) return "下期日期格式无效"
        return null
    }

    /**
     * Exact integer-cent principal for 1-indexed [periodNumber].
     * Any integer-division remainder is added to period 1 so sum(1..totalPeriods) == totalPrincipalCents.
     */
    fun periodPrincipalCents(plan: InstallmentPlan, periodNumber: Int): Long {
        if (plan.totalPeriods <= 0 || periodNumber !in 1..plan.totalPeriods) return 0L
        val base = plan.totalPrincipalCents / plan.totalPeriods
        val remainder = plan.totalPrincipalCents % plan.totalPeriods
        return if (periodNumber == 1) base + remainder else base
    }

    fun periodTotalCents(plan: InstallmentPlan, periodNumber: Int): Long {
        if (plan.totalPeriods <= 0 || periodNumber !in 1..plan.totalPeriods) return 0L
        return periodPrincipalCents(plan, periodNumber) + plan.feePerPeriodCents
    }

    fun nextPeriodNumber(plan: InstallmentPlan): Int? {
        if (plan.status != InstallmentStatus.ACTIVE || plan.totalPeriods <= 0) return null
        val next = plan.completedPeriods.coerceAtLeast(0) + 1
        return if (next <= plan.totalPeriods) next else null
    }

    fun remainingPeriods(plan: InstallmentPlan): Int {
        if (plan.status != InstallmentStatus.ACTIVE || plan.totalPeriods <= 0) return 0
        return (plan.totalPeriods - plan.completedPeriods.coerceAtLeast(0)).coerceAtLeast(0)
    }

    fun remainingPrincipalCents(plan: InstallmentPlan): Long {
        if (plan.status != InstallmentStatus.ACTIVE || plan.totalPeriods <= 0) return 0L
        val start = plan.completedPeriods.coerceAtLeast(0) + 1
        if (start > plan.totalPeriods) return 0L
        var sum = 0L
        for (p in start..plan.totalPeriods) {
            sum += periodPrincipalCents(plan, p)
        }
        return sum
    }

    fun remainingTotalWithFeesCents(plan: InstallmentPlan): Long {
        val rem = remainingPeriods(plan)
        if (rem <= 0) return 0L
        return remainingPrincipalCents(plan) + plan.feePerPeriodCents * rem
    }

    fun dueDateForPeriod(startDateIso: String, periodNumber: Int): LocalDate {
        val start = runCatching { LocalDate.parse(startDateIso) }.getOrElse { LocalDate.now() }
        val anchorDay = start.dayOfMonth
        val targetYm = YearMonth.from(start).plusMonths((periodNumber - 1).toLong())
        return targetYm.atDay(minOf(anchorDay, targetYm.lengthOfMonth()))
    }

    fun summarize(plans: List<InstallmentPlan>): InstallmentSummary {
        return summarize(
            plans = plans,
            accountsById = emptyMap(),
            rates = emptyMap(),
            baseCurrencyCode = CurrencyConverter.DEFAULT_CURRENCY
        )
    }

    fun summarize(
        plans: List<InstallmentPlan>,
        accountsById: Map<Long, Account>,
        rates: Map<String, CurrencyRate> = emptyMap(),
        baseCurrencyCode: String = CurrencyConverter.DEFAULT_CURRENCY
    ): InstallmentSummary {
        val active = plans.filter { it.status == InstallmentStatus.ACTIVE && remainingPeriods(it) > 0 }
        fun convertForPlan(plan: InstallmentPlan, amountCents: Long): Long {
            val fromCurrency = accountsById[plan.accountId]?.currencyCode ?: baseCurrencyCode
            return CurrencyConverter.convertCents(amountCents, fromCurrency, baseCurrencyCode, rates)
        }
        val remPrincipal = active.sumOf { convertForPlan(it, remainingPrincipalCents(it)) }
        val remTotal = active.sumOf { convertForPlan(it, remainingTotalWithFeesCents(it)) }
        val nextPeriodSum = active.sumOf { plan ->
            val p = nextPeriodNumber(plan) ?: return@sumOf 0L
            convertForPlan(plan, periodTotalCents(plan, p))
        }
        return InstallmentSummary(
            activePlanCount = active.size,
            remainingPrincipalCents = remPrincipal,
            remainingTotalWithFeesCents = remTotal,
            nextPeriodTotalCents = nextPeriodSum
        )
    }
}
