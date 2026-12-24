package com.saifu.android.system

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.saifu.android.SaifuApplication
import com.saifu.domain.model.AccountType
import com.saifu.domain.usecase.CreditCardCalculator
import com.saifu.domain.util.MoneyFormatter
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit

class RecurringAndInstallmentWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as? SaifuApplication)?.container ?: return Result.success()
        val today = LocalDate.now()
        val nowMs = System.currentTimeMillis()
        val recurringPosted = container.repository.executeDueRecurringRules(today, nowMs)
        val installmentPosted = container.repository.executeDueInstallments(today, nowMs)
        if (recurringPosted > 0 || installmentPosted > 0) {
            SaifuNotificationHelper.showAutoPostSummary(applicationContext, recurringPosted, installmentPosted)
        }
        return Result.success()
    }
}

class DailyReminderWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as? SaifuApplication)?.container ?: return Result.success()
        val prefs = container.themePreferences
        val enabled = prefs.dailyReminderEnabled.first()
        if (!enabled) return Result.success()

        SaifuNotificationHelper.showDailyReminder(applicationContext)

        // Reschedule accurately for tomorrow using APPEND_OR_REPLACE so we never self-cancel
        // this currently running worker instance.
        val hour = prefs.dailyReminderHour.first()
        val minute = prefs.dailyReminderMinute.first()
        SaifuWorkScheduler.scheduleDailyReminder(
            context = applicationContext,
            enabled = true,
            hour = hour,
            minute = minute,
            forceNextDay = true,
            fromRunningWorker = true
        )
        return Result.success()
    }
}

class CreditCardReminderWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as? SaifuApplication)?.container ?: return Result.success()
        val today = LocalDate.now()
        val todayIso = today.toString()
        val lastSent = container.themePreferences.getLastCreditCardReminderDate()
        if (lastSent == todayIso) return Result.success()

        val accounts = container.repository.observeAccounts(includeArchived = false).first()
        val dueCards = accounts
            .filter { it.type == AccountType.CREDIT_CARD }
            .map { CreditCardCalculator.computeStatus(it, today) }
            .filter { it.shouldRemindToday }

        if (dueCards.isNotEmpty()) {
            val summaryLines = dueCards.joinToString("；") { status ->
                val dayHint = when (val d = status.daysUntilRepayment ?: 0) {
                    0 -> "今天到期"
                    else -> "${d}天后到期"
                }
                "${status.account.name}（$dayHint，待还 ${MoneyFormatter.formatCents(status.usedCreditCents)}）"
            }
            SaifuNotificationHelper.showCreditCardReminder(
                context = applicationContext,
                title = "信用卡还款提醒 (${dueCards.size} 张卡)",
                body = summaryLines
            )
            container.themePreferences.setLastCreditCardReminderDate(todayIso)
        }
        return Result.success()
    }
}

class ExchangeRateAutoRefreshWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as? SaifuApplication)?.container ?: return Result.success()
        val enabled = container.themePreferences.autoRefreshExchangeRates.first()
        if (!enabled) return Result.success()

        val result = ExchangeRateSyncClient.fetchAndPersist(
            repository = container.repository,
            preferences = container.themePreferences
        )
        return if (result.isSuccess) Result.success() else Result.retry()
    }
}

object SaifuWorkScheduler {

    private const val WORK_RECURRING_SYNC = "saifu_recurring_sync"
    private const val WORK_DAILY_REMINDER = "saifu_daily_reminder"
    private const val WORK_CREDIT_CARD_REMINDER = "saifu_credit_card_reminder"
    private const val WORK_EXCHANGE_RATE_REFRESH = "saifu_exchange_rate_auto_refresh"

    fun ensureBackgroundWorkersScheduled(context: Context) {
        val wm = WorkManager.getInstance(context)

        val recurringRequest = PeriodicWorkRequestBuilder<RecurringAndInstallmentWorker>(
            6, TimeUnit.HOURS
        ).build()
        wm.enqueueUniquePeriodicWork(
            WORK_RECURRING_SYNC,
            ExistingPeriodicWorkPolicy.KEEP,
            recurringRequest
        )

        val creditCardRequest = PeriodicWorkRequestBuilder<CreditCardReminderWorker>(
            12, TimeUnit.HOURS
        ).build()
        wm.enqueueUniquePeriodicWork(
            WORK_CREDIT_CARD_REMINDER,
            ExistingPeriodicWorkPolicy.KEEP,
            creditCardRequest
        )
    }

    fun scheduleDailyReminder(
        context: Context,
        enabled: Boolean,
        hour: Int,
        minute: Int,
        forceNextDay: Boolean = false,
        keepExisting: Boolean = false,
        fromRunningWorker: Boolean = false
    ) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) {
            wm.cancelUniqueWork(WORK_DAILY_REMINDER)
            return
        }
        val now = LocalDateTime.now()
        var target = LocalDateTime.of(now.toLocalDate(), LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59)))
        if (forceNextDay || !target.isAfter(now.plusSeconds(15))) {
            target = target.plusDays(1)
        }
        val delayMs = Duration.between(now, target).toMillis().coerceAtLeast(60_000L)
        val req = OneTimeWorkRequestBuilder<DailyReminderWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .build()
        val policy = when {
            fromRunningWorker -> ExistingWorkPolicy.APPEND_OR_REPLACE
            keepExisting -> ExistingWorkPolicy.KEEP
            else -> ExistingWorkPolicy.REPLACE
        }
        wm.enqueueUniqueWork(
            WORK_DAILY_REMINDER,
            policy,
            req
        )
    }

    fun scheduleExchangeRateAutoRefresh(
        context: Context,
        enabled: Boolean,
        keepExisting: Boolean = false
    ) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) {
            wm.cancelUniqueWork(WORK_EXCHANGE_RATE_REFRESH)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val req = PeriodicWorkRequestBuilder<ExchangeRateAutoRefreshWorker>(
            24, TimeUnit.HOURS
        ).setConstraints(constraints).build()
        wm.enqueueUniquePeriodicWork(
            WORK_EXCHANGE_RATE_REFRESH,
            if (keepExisting) ExistingPeriodicWorkPolicy.KEEP else ExistingPeriodicWorkPolicy.UPDATE,
            req
        )
    }
}
