package com.saifu.android.system

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Coordinates cold-start and background-return app lock state while avoiding false locks
 * when launching internal system pickers (Photo Picker, SAF, BiometricPrompt).
 */
class AppLockController {

    private val _isLocked = MutableStateFlow(false)
    val isLocked: StateFlow<Boolean> = _isLocked.asStateFlow()

    private var coldStartHandled = false
    private var backgroundedAtMs: Long? = null
    private var suppressNextBackground = false

    fun handleColdStartIfNeeded(lockEnabled: Boolean, hasPin: Boolean) {
        if (!coldStartHandled) {
            coldStartHandled = true
            if (lockEnabled && hasPin) {
                _isLocked.value = true
            }
        }
    }

    fun suppressNextAutoLock() {
        suppressNextBackground = true
    }

    fun onActivityStopped() {
        if (suppressNextBackground) {
            suppressNextBackground = false
            backgroundedAtMs = null
            return
        }
        backgroundedAtMs = System.currentTimeMillis()
    }

    fun onActivityStarted(lockEnabled: Boolean, hasPin: Boolean) {
        val bgAt = backgroundedAtMs
        backgroundedAtMs = null
        if (!lockEnabled || !hasPin) {
            _isLocked.value = false
            return
        }
        if (bgAt != null) {
            val elapsedMs = System.currentTimeMillis() - bgAt
            if (elapsedMs >= AUTO_LOCK_GRACE_MS) {
                _isLocked.value = true
            }
        }
    }

    fun lockNow() {
        _isLocked.value = true
    }

    fun unlock() {
        _isLocked.value = false
        backgroundedAtMs = null
    }

    companion object {
        private const val AUTO_LOCK_GRACE_MS = 10_000L
    }
}
