package com.saifu.android.system

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Coordinates cold-start and background-return app lock state while avoiding false locks
 * when launching internal system pickers (Photo Picker, SAF, BiometricPrompt).
 * Uses a monotonic clock (`SystemClock.elapsedRealtime()`) so wall-clock adjustments cannot
 * bypass auto-lock grace windows or PIN brute-force cooldowns.
 */
class AppLockController(
    private val elapsedRealtimeProvider: () -> Long = { defaultElapsedRealtimeMs() }
) {

    private val _isLocked = MutableStateFlow(false)
    val isLocked: StateFlow<Boolean> = _isLocked.asStateFlow()

    private var coldStartHandled = false
    private var backgroundedAtElapsedMs: Long? = null
    private var suppressNextBackground = false

    private var failedPinAttempts: Int = 0
    private var lockoutUntilElapsedMs: Long = 0L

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
            backgroundedAtElapsedMs = null
            return
        }
        backgroundedAtElapsedMs = elapsedRealtimeProvider()
    }

    fun onActivityStarted(lockEnabled: Boolean, hasPin: Boolean) {
        val bgAt = backgroundedAtElapsedMs
        backgroundedAtElapsedMs = null
        if (!lockEnabled || !hasPin) {
            _isLocked.value = false
            return
        }
        if (bgAt != null) {
            val elapsedMs = elapsedRealtimeProvider() - bgAt
            if (elapsedMs >= AUTO_LOCK_GRACE_MS) {
                _isLocked.value = true
            }
        }
    }

    fun remainingLockoutSeconds(): Long {
        val remainingMs = lockoutUntilElapsedMs - elapsedRealtimeProvider()
        if (remainingMs <= 0L) return 0L
        return (remainingMs + 999L) / 1000L
    }

    fun failedAttemptsCount(): Int = failedPinAttempts

    /**
     * Records a failed PIN verification attempt and applies escalating cooldowns:
     * 5..9 failures -> 30s, 10..14 -> 120s, 15+ -> 300s.
     * Returns the newly triggered cooldown duration in seconds (0 if not yet locked out).
     */
    fun recordPinFailure(): Long {
        failedPinAttempts += 1
        val cooldownSec = when {
            failedPinAttempts >= 15 -> 300L
            failedPinAttempts >= 10 -> 120L
            failedPinAttempts >= 5 -> 30L
            else -> 0L
        }
        if (cooldownSec > 0L) {
            lockoutUntilElapsedMs = elapsedRealtimeProvider() + cooldownSec * 1000L
        }
        return cooldownSec
    }

    fun resetPinFailures() {
        failedPinAttempts = 0
        lockoutUntilElapsedMs = 0L
    }

    fun lockNow() {
        _isLocked.value = true
    }

    fun unlock() {
        _isLocked.value = false
        backgroundedAtElapsedMs = null
        resetPinFailures()
    }

    companion object {
        internal const val AUTO_LOCK_GRACE_MS = 10_000L

        private fun defaultElapsedRealtimeMs(): Long {
            return runCatching { SystemClock.elapsedRealtime() }
                .getOrNull()
                ?.takeIf { it > 0L }
                ?: (System.nanoTime() / 1_000_000L)
        }
    }
}
