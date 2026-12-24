package com.saifu.android

import android.app.Application
import com.saifu.android.di.AppContainer
import com.saifu.android.system.SaifuNotificationHelper
import com.saifu.android.system.SaifuWorkScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate

class SaifuApplication : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        SaifuNotificationHelper.createChannels(this)
        SaifuWorkScheduler.ensureBackgroundWorkersScheduled(this)

        appScope.launch {
            container.themePreferences.migrateLegacyPlaintextSecretsIfNeeded()

            val nowMs = System.currentTimeMillis()
            val today = LocalDate.now()
            container.repository.ensureDefaultSeedData(nowMs)
            container.repository.executeDueRecurringRules(today, nowMs)
            container.repository.executeDueInstallments(today, nowMs)

            val reminderEnabled = container.themePreferences.dailyReminderEnabled.first()
            if (reminderEnabled) {
                val h = container.themePreferences.dailyReminderHour.first()
                val m = container.themePreferences.dailyReminderMinute.first()
                SaifuWorkScheduler.scheduleDailyReminder(
                    context = this@SaifuApplication,
                    enabled = true,
                    hour = h,
                    minute = m,
                    keepExisting = true
                )
            }

            val autoRefreshFx = container.themePreferences.autoRefreshExchangeRates.first()
            if (autoRefreshFx) {
                SaifuWorkScheduler.scheduleExchangeRateAutoRefresh(
                    context = this@SaifuApplication,
                    enabled = true,
                    keepExisting = true
                )
            }
        }
    }
}
