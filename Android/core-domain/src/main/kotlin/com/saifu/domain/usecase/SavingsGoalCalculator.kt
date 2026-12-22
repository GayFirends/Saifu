package com.saifu.domain.usecase

import com.saifu.domain.model.Account
import com.saifu.domain.model.CurrencyRate
import com.saifu.domain.model.SavingsContribution
import com.saifu.domain.model.SavingsGoal
import com.saifu.domain.model.SavingsGoalProgress
import com.saifu.domain.model.SavingsGoalStatus
import com.saifu.domain.model.SavingsGoalsSummary
import com.saifu.domain.util.CurrencyConverter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.ceil

object SavingsGoalCalculator {

    fun validateGoal(goal: SavingsGoal): String? {
        if (goal.name.trim().isEmpty()) return "目标名称不能为空"
        if (goal.targetAmountCents <= 0L) return "目标金额必须大于 0"
        if (goal.monthlyPlanCents < 0L) return "每月定投计划不能为负数"
        if (!goal.targetDateIso.isNullOrBlank()) {
            val parsed = runCatching { LocalDate.parse(goal.targetDateIso.trim()) }.getOrNull()
            if (parsed == null) return "目标日期格式无效（应为 YYYY-MM-DD）"
        }
        return null
    }

    fun computeProgress(
        goal: SavingsGoal,
        accountsById: Map<Long, Account>,
        contributions: List<SavingsContribution>,
        rates: Map<String, CurrencyRate> = emptyMap(),
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): SavingsGoalProgress {
        val linkedAccount = goal.linkedAccountId?.let { accountsById[it] }
        val effectiveSavedCents = if (linkedAccount != null) {
            val converted = CurrencyConverter.convertCents(
                amountCents = linkedAccount.balanceCents,
                fromCurrency = linkedAccount.currencyCode,
                toCurrency = goal.currencyCode,
                rates = rates
            )
            converted.coerceAtLeast(0L)
        } else {
            goal.savedAmountCents.coerceAtLeast(0L)
        }

        val remainingCents = (goal.targetAmountCents - effectiveSavedCents).coerceAtLeast(0L)
        val progressRatio = if (goal.targetAmountCents > 0L) {
            (effectiveSavedCents.toDouble() / goal.targetAmountCents.toDouble())
                .coerceIn(0.0, 1.0)
                .toFloat()
        } else {
            0f
        }

        val targetDate = goal.targetDateIso?.trim()?.takeIf { it.isNotEmpty() }?.let {
            runCatching { LocalDate.parse(it) }.getOrNull()
        }
        val daysRemaining = targetDate?.let {
            ChronoUnit.DAYS.between(today, it).toInt()
        }

        // Compute recent 90-day contribution pace (in cents/month) as fallback when monthlyPlanCents == 0
        val effectiveMonthlyPaceCents: Long = when {
            goal.monthlyPlanCents > 0L -> goal.monthlyPlanCents
            else -> {
                val ninetyDaysAgoMs = today.minusDays(90)
                    .atStartOfDay(zoneId)
                    .toInstant()
                    .toEpochMilli()
                val recentNetCents = contributions
                    .asSequence()
                    .filter { it.goalId == goal.id && it.occurredAtEpochMs >= ninetyDaysAgoMs }
                    .sumOf { it.amountCents }
                if (recentNetCents > 0L) recentNetCents / 3L else 0L
            }
        }

        val estimatedCompletionDate: LocalDate? = when {
            remainingCents == 0L -> today
            effectiveMonthlyPaceCents > 0L -> {
                val monthsNeeded = ceil(remainingCents.toDouble() / effectiveMonthlyPaceCents.toDouble())
                    .toLong()
                    .coerceAtMost(1_200L) // cap at 100 years
                today.plusMonths(monthsNeeded)
            }
            else -> null
        }

        val requiredMonthlyCents: Long? = when {
            remainingCents == 0L -> 0L
            targetDate == null -> null
            daysRemaining != null && daysRemaining <= 0 -> remainingCents
            else -> {
                val monthsLeft = maxOf(1.0, (daysRemaining ?: 30).toDouble() / 30.4375)
                ceil(remainingCents.toDouble() / monthsLeft).toLong()
            }
        }

        val isOnTrack: Boolean = when {
            remainingCents == 0L -> true
            targetDate == null -> effectiveMonthlyPaceCents > 0L || effectiveSavedCents > 0L
            daysRemaining != null && daysRemaining < 0 -> false
            estimatedCompletionDate != null -> !estimatedCompletionDate.isAfter(targetDate)
            else -> false
        }

        return SavingsGoalProgress(
            goal = goal,
            effectiveSavedCents = effectiveSavedCents,
            remainingCents = remainingCents,
            progressRatio = progressRatio,
            estimatedCompletionDateIso = estimatedCompletionDate?.toString(),
            requiredMonthlyCents = requiredMonthlyCents,
            daysRemaining = daysRemaining,
            isOnTrack = isOnTrack,
            isLinkedToAccount = linkedAccount != null,
            linkedAccountName = linkedAccount?.name
        )
    }

    fun computeSummary(
        progressList: List<SavingsGoalProgress>,
        rates: Map<String, CurrencyRate> = emptyMap(),
        baseCurrencyCode: String = CurrencyConverter.DEFAULT_CURRENCY
    ): SavingsGoalsSummary {
        val visible = progressList.filter { it.goal.status != SavingsGoalStatus.ARCHIVED }
        var activeCount = 0
        var completedCount = 0
        var totalTarget = 0L
        var totalSaved = 0L

        for (p in visible) {
            val isCompleted = p.goal.status == SavingsGoalStatus.COMPLETED || p.remainingCents == 0L
            if (isCompleted) completedCount++ else activeCount++
            val targetConverted = CurrencyConverter.convertCents(
                amountCents = p.goal.targetAmountCents,
                fromCurrency = p.goal.currencyCode,
                toCurrency = baseCurrencyCode,
                rates = rates
            )
            val savedConverted = CurrencyConverter.convertCents(
                amountCents = minOf(p.effectiveSavedCents, p.goal.targetAmountCents),
                fromCurrency = p.goal.currencyCode,
                toCurrency = baseCurrencyCode,
                rates = rates
            )
            totalTarget += targetConverted
            totalSaved += savedConverted
        }

        val ratio = if (totalTarget > 0L) {
            (totalSaved.toDouble() / totalTarget.toDouble()).coerceIn(0.0, 1.0).toFloat()
        } else {
            0f
        }

        return SavingsGoalsSummary(
            activeGoalCount = activeCount,
            completedGoalCount = completedCount,
            totalTargetCents = totalTarget,
            totalSavedCents = totalSaved,
            overallProgressRatio = ratio,
            baseCurrencyCode = baseCurrencyCode
        )
    }

    fun recentContributionsForGoal(
        goalId: Long,
        contributions: List<SavingsContribution>
    ): List<SavingsContribution> {
        return contributions
            .filter { it.goalId == goalId }
            .sortedByDescending { it.occurredAtEpochMs }
    }
}
