package com.saifu.android.system

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.saifu.android.SaifuApplication
import com.saifu.domain.codec.JsonBackupCodec
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

class WebDavAutoSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? SaifuApplication ?: return Result.success()
        val container = app.container
        val config = container.themePreferences.webDavConfig.first()
        if (!config.isConfigured) return Result.success()

        val syncResult = WebDavSyncClient.syncIncremental(
            config = config,
            repository = container.repository,
            preferences = container.themePreferences,
            attachmentStorage = container.attachmentStorage
        )
        return if (syncResult.isSuccess) {
            Result.success()
        } else {
            val error = syncResult.exceptionOrNull()
            if (isPermanentFailure(error) || runAttemptCount >= MAX_RETRY_ATTEMPTS) {
                Result.failure()
            } else {
                Result.retry()
            }
        }
    }

    private fun isPermanentFailure(error: Throwable?): Boolean {
        if (error == null) return false
        if (error is IllegalArgumentException || error is IllegalStateException) return true
        val msg = error.message.orEmpty()
        return msg.contains("HTTP 401") ||
            msg.contains("HTTP 403") ||
            msg.contains("HTTP 404") ||
            msg.contains("加密口令") ||
            msg.contains("解密失败") ||
            msg.contains("请先配置")
    }

    companion object {
        private const val MAX_RETRY_ATTEMPTS = 3
        private const val WORK_NAME = "saifu_webdav_daily_auto_sync"
        private const val PREFS_NAME = "saifu_webdav_auto_sync"
        private const val KEY_ENABLED = "auto_sync_enabled"

        fun isEnabled(context: Context): Boolean {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_ENABLED, false)
        }

        fun setEnabled(context: Context, enabled: Boolean) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ENABLED, enabled)
                .apply()
            val wm = WorkManager.getInstance(context)
            if (enabled) {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                val req = PeriodicWorkRequestBuilder<WebDavAutoSyncWorker>(24, TimeUnit.HOURS)
                    .setConstraints(constraints)
                    .build()
                wm.enqueueUniquePeriodicWork(
                    WORK_NAME,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    req
                )
            } else {
                wm.cancelUniqueWork(WORK_NAME)
            }
        }
    }
}
