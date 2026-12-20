package com.saifu.domain.repository

import com.saifu.domain.model.ThemeMode
import com.saifu.domain.model.WebDavConfig
import kotlinx.coroutines.flow.Flow

interface SaifuPreferences {
    val themeMode: Flow<ThemeMode>
    val budgetStartDay: Flow<Int>

    // Phase 2: Daily bookkeeping reminder
    val dailyReminderEnabled: Flow<Boolean>
    val dailyReminderHour: Flow<Int>
    val dailyReminderMinute: Flow<Int>

    // Phase 2: App lock (PIN + Biometric)
    val appLockEnabled: Flow<Boolean>
    val appLockPinHash: Flow<String?>
    val biometricUnlockEnabled: Flow<Boolean>

    // Phase 3: Active ledger & WebDAV sync
    val activeLedgerId: Flow<Long>
    val webDavConfig: Flow<WebDavConfig>

    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setBudgetStartDay(day: Int)

    suspend fun setDailyReminder(enabled: Boolean, hour: Int, minute: Int)
    suspend fun setAppLock(enabled: Boolean, pinHash: String?)
    suspend fun setBiometricUnlockEnabled(enabled: Boolean)

    suspend fun setActiveLedgerId(ledgerId: Long)
    suspend fun saveWebDavConfig(config: WebDavConfig)
    suspend fun updateWebDavLastSync(epochMs: Long)
}
