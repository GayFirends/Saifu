package com.saifu.android.system

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import com.saifu.domain.model.PendingAutoCapture
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Local-only store for Android payment notification semi-auto bookkeeping.
 * All captured notifications stay strictly on device and require explicit user confirmation
 * before becoming ledger transactions.
 */
class AutoBookkeepingStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val lock = Any()

    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, false))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _pendingCaptures = MutableStateFlow<List<PendingAutoCapture>>(loadPendingLocked())
    val pendingCaptures: StateFlow<List<PendingAutoCapture>> = _pendingCaptures.asStateFlow()

    fun setEnabled(enabled: Boolean) {
        synchronized(lock) {
            prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
            _enabled.value = enabled
        }
    }

    /**
     * Enqueues a newly parsed capture if its dedupKey has not been seen recently.
     * Returns true when enqueued, false when skipped as duplicate.
     */
    fun enqueue(capture: PendingAutoCapture): Boolean {
        synchronized(lock) {
            val current = _pendingCaptures.value
            val handledKeys = loadHandledKeysLocked()
            if (current.any { it.dedupKey == capture.dedupKey } || handledKeys.contains(capture.dedupKey)) {
                return false
            }
            val updated = (listOf(capture) + current)
                .sortedByDescending { it.capturedAtEpochMs }
                .take(MAX_PENDING_ITEMS)
            savePendingLocked(updated)
            _pendingCaptures.value = updated
            return true
        }
    }

    fun remove(captureId: String) {
        synchronized(lock) {
            val current = _pendingCaptures.value
            val removed = current.firstOrNull { it.id == captureId }
            val updated = current.filterNot { it.id == captureId }
            if (removed != null) {
                recordHandledKeyLocked(removed.dedupKey)
            }
            savePendingLocked(updated)
            _pendingCaptures.value = updated
        }
    }

    fun clearAll() {
        synchronized(lock) {
            _pendingCaptures.value.forEach { recordHandledKeyLocked(it.dedupKey) }
            savePendingLocked(emptyList())
            _pendingCaptures.value = emptyList()
        }
    }

    private fun loadPendingLocked(): List<PendingAutoCapture> {
        val raw = prefs.getString(KEY_PENDING_JSON, null) ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<PendingAutoCapture>>(raw)
        }.getOrDefault(emptyList())
            .sortedByDescending { it.capturedAtEpochMs }
    }

    private fun savePendingLocked(items: List<PendingAutoCapture>) {
        val encoded = runCatching { json.encodeToString(items) }.getOrDefault("[]")
        prefs.edit().putString(KEY_PENDING_JSON, encoded).apply()
    }

    private fun loadHandledKeysLocked(): List<String> {
        val raw = prefs.getString(KEY_HANDLED_KEYS_JSON, null) ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<String>>(raw)
        }.getOrDefault(emptyList())
    }

    private fun recordHandledKeyLocked(dedupKey: String) {
        val existing = loadHandledKeysLocked().filterNot { it == dedupKey }
        val updated = (listOf(dedupKey) + existing).take(MAX_HANDLED_KEYS)
        val encoded = runCatching { json.encodeToString(updated) }.getOrDefault("[]")
        prefs.edit().putString(KEY_HANDLED_KEYS_JSON, encoded).apply()
    }

    companion object {
        private const val PREFS_NAME = "saifu_auto_bookkeeping"
        private const val KEY_ENABLED = "auto_bookkeeping_enabled"
        private const val KEY_PENDING_JSON = "pending_captures_json"
        private const val KEY_HANDLED_KEYS_JSON = "handled_dedup_keys_json"
        private const val MAX_PENDING_ITEMS = 50
        private const val MAX_HANDLED_KEYS = 120

        fun isNotificationListenerGranted(context: Context): Boolean {
            return runCatching {
                NotificationManagerCompat.getEnabledListenerPackages(context.applicationContext)
                    .contains(context.packageName)
            }.getOrDefault(false)
        }
    }
}
