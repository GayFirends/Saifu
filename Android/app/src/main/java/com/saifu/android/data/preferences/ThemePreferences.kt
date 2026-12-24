package com.saifu.android.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.saifu.android.system.SecretBox
import com.saifu.domain.model.AppLanguage
import com.saifu.domain.model.ThemeMode
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.WebDavConfig
import com.saifu.domain.repository.SaifuPreferences
import com.saifu.domain.usecase.BudgetCycleCalculator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.saifuPrefsDataStore: DataStore<Preferences> by preferencesDataStore(name = "saifu_preferences")

class ThemePreferences(private val context: Context) : SaifuPreferences {

    private val themeKey = stringPreferencesKey("theme_mode")
    private val budgetStartDayKey = intPreferencesKey("budget_start_day")
    private val dailyReminderEnabledKey = booleanPreferencesKey("daily_reminder_enabled")
    private val dailyReminderHourKey = intPreferencesKey("daily_reminder_hour")
    private val dailyReminderMinuteKey = intPreferencesKey("daily_reminder_minute")
    private val appLockEnabledKey = booleanPreferencesKey("app_lock_enabled")
    private val appLockPinHashKey = stringPreferencesKey("app_lock_pin_hash")
    private val biometricUnlockEnabledKey = booleanPreferencesKey("biometric_unlock_enabled")
    private val lastCreditCardReminderDateKey = stringPreferencesKey("last_credit_card_reminder_date")
    private val activeLedgerIdKey = longPreferencesKey("active_ledger_id")
    private val webDavServerUrlKey = stringPreferencesKey("webdav_server_url")
    private val webDavUsernameKey = stringPreferencesKey("webdav_username")
    private val webDavPasswordKey = stringPreferencesKey("webdav_password")
    private val webDavRemoteFolderKey = stringPreferencesKey("webdav_remote_folder")
    private val webDavLastSyncEpochMsKey = longPreferencesKey("webdav_last_sync_epoch_ms")
    private val webDavSyncAttachmentsKey = booleanPreferencesKey("webdav_sync_attachments")
    private val webDavE2eeEnabledKey = booleanPreferencesKey("webdav_e2ee_enabled")
    private val webDavE2eePassphraseKey = stringPreferencesKey("webdav_e2ee_passphrase")
    private val appLanguageKey = stringPreferencesKey("app_language")
    private val autoRefreshExchangeRatesKey = booleanPreferencesKey("auto_refresh_exchange_rates")
    private val lastExchangeRateRefreshEpochMsKey = longPreferencesKey("last_exchange_rate_refresh_epoch_ms")

    override val themeMode: Flow<ThemeMode> = context.saifuPrefsDataStore.data.map { prefs ->
        val raw = prefs[themeKey] ?: ThemeMode.SYSTEM.name
        runCatching { ThemeMode.valueOf(raw) }.getOrDefault(ThemeMode.SYSTEM)
    }

    override val budgetStartDay: Flow<Int> = context.saifuPrefsDataStore.data.map { prefs ->
        BudgetCycleCalculator.normalizeStartDay(prefs[budgetStartDayKey] ?: BudgetCycleCalculator.MIN_START_DAY)
    }

    override val dailyReminderEnabled: Flow<Boolean> = context.saifuPrefsDataStore.data.map { prefs ->
        prefs[dailyReminderEnabledKey] ?: false
    }

    override val dailyReminderHour: Flow<Int> = context.saifuPrefsDataStore.data.map { prefs ->
        (prefs[dailyReminderHourKey] ?: 21).coerceIn(0, 23)
    }

    override val dailyReminderMinute: Flow<Int> = context.saifuPrefsDataStore.data.map { prefs ->
        (prefs[dailyReminderMinuteKey] ?: 0).coerceIn(0, 59)
    }

    override val appLockEnabled: Flow<Boolean> = context.saifuPrefsDataStore.data.map { prefs ->
        prefs[appLockEnabledKey] ?: false
    }

    override val appLockPinHash: Flow<String?> = context.saifuPrefsDataStore.data.map { prefs ->
        prefs[appLockPinHashKey]?.let { SecretBox.decrypt(it) }?.takeIf { it.isNotBlank() }
    }

    override val biometricUnlockEnabled: Flow<Boolean> = context.saifuPrefsDataStore.data.map { prefs ->
        prefs[biometricUnlockEnabledKey] ?: false
    }

    override val activeLedgerId: Flow<Long> = context.saifuPrefsDataStore.data.map { prefs ->
        prefs[activeLedgerIdKey] ?: Transaction.DEFAULT_LEDGER_ID
    }

    override val webDavConfig: Flow<WebDavConfig> = context.saifuPrefsDataStore.data.map { prefs ->
        WebDavConfig(
            serverUrl = prefs[webDavServerUrlKey].orEmpty(),
            username = prefs[webDavUsernameKey].orEmpty(),
            password = SecretBox.decrypt(prefs[webDavPasswordKey]),
            remoteFolder = prefs[webDavRemoteFolderKey]?.takeIf { it.isNotBlank() } ?: "/Saifu",
            lastSyncEpochMs = prefs[webDavLastSyncEpochMsKey],
            syncAttachments = prefs[webDavSyncAttachmentsKey] ?: true,
            e2eeEnabled = prefs[webDavE2eeEnabledKey] ?: false,
            e2eePassphrase = SecretBox.decrypt(prefs[webDavE2eePassphraseKey])
        )
    }

    override val appLanguage: Flow<AppLanguage> = context.saifuPrefsDataStore.data.map { prefs ->
        AppLanguage.fromCode(prefs[appLanguageKey])
    }

    override val autoRefreshExchangeRates: Flow<Boolean> = context.saifuPrefsDataStore.data.map { prefs ->
        prefs[autoRefreshExchangeRatesKey] ?: false
    }

    override val lastExchangeRateRefreshEpochMs: Flow<Long?> = context.saifuPrefsDataStore.data.map { prefs ->
        prefs[lastExchangeRateRefreshEpochMsKey]
    }

    override suspend fun setThemeMode(mode: ThemeMode) {
        context.saifuPrefsDataStore.edit { prefs ->
            prefs[themeKey] = mode.name
        }
    }

    override suspend fun setBudgetStartDay(day: Int) {
        val normalized = BudgetCycleCalculator.normalizeStartDay(day)
        context.saifuPrefsDataStore.edit { prefs ->
            prefs[budgetStartDayKey] = normalized
        }
    }

    override suspend fun setDailyReminder(enabled: Boolean, hour: Int, minute: Int) {
        context.saifuPrefsDataStore.edit { prefs ->
            prefs[dailyReminderEnabledKey] = enabled
            prefs[dailyReminderHourKey] = hour.coerceIn(0, 23)
            prefs[dailyReminderMinuteKey] = minute.coerceIn(0, 59)
        }
    }

    override suspend fun setAppLock(enabled: Boolean, pinHash: String?) {
        val encryptedPinHash = pinHash?.takeIf { it.isNotBlank() }?.let { SecretBox.encrypt(it) }
        context.saifuPrefsDataStore.edit { prefs ->
            prefs[appLockEnabledKey] = enabled
            if (encryptedPinHash != null) {
                prefs[appLockPinHashKey] = encryptedPinHash
            } else if (!enabled) {
                prefs.remove(appLockPinHashKey)
                prefs[biometricUnlockEnabledKey] = false
            }
        }
    }

    override suspend fun setBiometricUnlockEnabled(enabled: Boolean) {
        context.saifuPrefsDataStore.edit { prefs ->
            prefs[biometricUnlockEnabledKey] = enabled
        }
    }

    override suspend fun setActiveLedgerId(ledgerId: Long) {
        context.saifuPrefsDataStore.edit { prefs ->
            prefs[activeLedgerIdKey] = ledgerId
        }
    }

    override suspend fun saveWebDavConfig(config: WebDavConfig) {
        val encryptedPassword = SecretBox.encrypt(config.password)
        val encryptedPassphrase = SecretBox.encrypt(config.e2eePassphrase)
        context.saifuPrefsDataStore.edit { prefs ->
            prefs[webDavServerUrlKey] = config.serverUrl.trim()
            prefs[webDavUsernameKey] = config.username.trim()
            prefs[webDavPasswordKey] = encryptedPassword
            prefs[webDavRemoteFolderKey] = config.remoteFolder.trim().ifBlank { "/Saifu" }
            prefs[webDavSyncAttachmentsKey] = config.syncAttachments
            prefs[webDavE2eeEnabledKey] = config.e2eeEnabled
            prefs[webDavE2eePassphraseKey] = encryptedPassphrase
        }
    }

    /**
     * One-time transparent upgrade: encrypts any legacy plaintext secrets left in DataStore
     * from earlier app versions using Android Keystore AES-256-GCM.
     */
    suspend fun migrateLegacyPlaintextSecretsIfNeeded() {
        runCatching {
            context.saifuPrefsDataStore.edit { prefs ->
                val rawPin = prefs[appLockPinHashKey]
                if (!rawPin.isNullOrEmpty() && !SecretBox.isEncrypted(rawPin)) {
                    prefs[appLockPinHashKey] = SecretBox.encrypt(rawPin)
                }
                val rawPwd = prefs[webDavPasswordKey]
                if (!rawPwd.isNullOrEmpty() && !SecretBox.isEncrypted(rawPwd)) {
                    prefs[webDavPasswordKey] = SecretBox.encrypt(rawPwd)
                }
                val rawPassphrase = prefs[webDavE2eePassphraseKey]
                if (!rawPassphrase.isNullOrEmpty() && !SecretBox.isEncrypted(rawPassphrase)) {
                    prefs[webDavE2eePassphraseKey] = SecretBox.encrypt(rawPassphrase)
                }
            }
        }
    }

    override suspend fun updateWebDavLastSync(epochMs: Long) {
        context.saifuPrefsDataStore.edit { prefs ->
            prefs[webDavLastSyncEpochMsKey] = epochMs
        }
    }

    override suspend fun setAppLanguage(language: AppLanguage) {
        context.saifuPrefsDataStore.edit { prefs ->
            prefs[appLanguageKey] = language.code
        }
    }

    override suspend fun setAutoRefreshExchangeRates(enabled: Boolean) {
        context.saifuPrefsDataStore.edit { prefs ->
            prefs[autoRefreshExchangeRatesKey] = enabled
        }
    }

    override suspend fun updateLastExchangeRateRefresh(epochMs: Long) {
        context.saifuPrefsDataStore.edit { prefs ->
            prefs[lastExchangeRateRefreshEpochMsKey] = epochMs
        }
    }

    suspend fun getLastCreditCardReminderDate(): String? {
        return context.saifuPrefsDataStore.data.first()[lastCreditCardReminderDateKey]
    }

    suspend fun setLastCreditCardReminderDate(dateIso: String) {
        context.saifuPrefsDataStore.edit { prefs ->
            prefs[lastCreditCardReminderDateKey] = dateIso
        }
    }
}
