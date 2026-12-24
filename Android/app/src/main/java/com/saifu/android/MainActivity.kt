package com.saifu.android

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.saifu.android.system.AppLocaleHelper
import com.saifu.android.ui.navigation.SaifuAppRoot
import com.saifu.android.ui.screens.AppLockScreen
import com.saifu.android.ui.theme.LocalAppLanguage
import com.saifu.android.ui.theme.LocalSaifuStrings
import com.saifu.android.ui.theme.SaifuTheme
import com.saifu.android.ui.theme.stringsForLanguage
import com.saifu.domain.model.AppLanguage
import com.saifu.domain.model.ThemeMode
import com.saifu.domain.model.TransactionType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private data class LockPreferencesSnapshot(
    val enabled: Boolean,
    val pinHash: String?,
    val biometricEnabled: Boolean
)

class MainActivity : FragmentActivity() {

    private val lockBootstrapReady = MutableStateFlow(false)
    private val pendingQuickAddType = MutableStateFlow<TransactionType?>(null)
    private val pendingOpenRoute = MutableStateFlow<String?>(null)

    private fun extractIntentDeepLinks(intent: Intent?) {
        val raw = intent?.getStringExtra(EXTRA_QUICK_TYPE)
        if (!raw.isNullOrBlank()) {
            runCatching { TransactionType.valueOf(raw) }.getOrNull()?.let {
                pendingQuickAddType.value = it
            }
            intent.removeExtra(EXTRA_QUICK_TYPE)
        }
        val route = intent?.getStringExtra(EXTRA_OPEN_ROUTE)
        if (!route.isNullOrBlank()) {
            pendingOpenRoute.value = route
            intent.removeExtra(EXTRA_OPEN_ROUTE)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractIntentDeepLinks(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        extractIntentDeepLinks(intent)
        val container = (application as SaifuApplication).container

        lifecycleScope.launch {
            val enabled = container.themePreferences.appLockEnabled.first()
            val pinHash = container.themePreferences.appLockPinHash.first()
            container.appLockController.handleColdStartIfNeeded(enabled, !pinHash.isNullOrBlank())
            lockBootstrapReady.value = true
        }

        setContent {
            val themeMode by container.themePreferences.themeMode.collectAsStateWithLifecycle(
                initialValue = ThemeMode.SYSTEM
            )
            // Collect as nullable so DataStore's synthetic initial value never overwrites a persisted
            // locale on Android 13+ (which previously caused an infinite Activity recreation loop).
            val persistedLanguage by container.themePreferences.appLanguage.collectAsStateWithLifecycle(
                initialValue = null
            )
            val appLanguage = persistedLanguage ?: AppLanguage.SYSTEM
            LaunchedEffect(persistedLanguage) {
                val target = persistedLanguage ?: return@LaunchedEffect
                AppLocaleHelper.applyAppLanguage(this@MainActivity, target)
            }
            val localizedStrings = remember(appLanguage) { stringsForLanguage(appLanguage) }
            val isDark = when (themeMode) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            DisposableEffect(isDark) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    }
                )
                onDispose {}
            }

            val lockPrefsFlow = remember(container) {
                combine(
                    container.themePreferences.appLockEnabled,
                    container.themePreferences.appLockPinHash,
                    container.themePreferences.biometricUnlockEnabled
                ) { enabled, pinHash, biometricEnabled ->
                    LockPreferencesSnapshot(
                        enabled = enabled,
                        pinHash = pinHash,
                        biometricEnabled = biometricEnabled
                    )
                }
            }

            val bootstrapReady by lockBootstrapReady.collectAsStateWithLifecycle()
            val lockPrefs by lockPrefsFlow.collectAsStateWithLifecycle(initialValue = null)
            val isLocked by container.appLockController.isLocked.collectAsStateWithLifecycle()

            DisposableEffect(lockPrefs?.enabled) {
                if (lockPrefs?.enabled == true) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                onDispose {}
            }

            CompositionLocalProvider(
                LocalAppLanguage provides appLanguage,
                LocalSaifuStrings provides localizedStrings
            ) {
                SaifuTheme(themeMode = themeMode) {
                    val prefs = lockPrefs
                    if (!bootstrapReady || prefs == null) {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.background
                        ) {}
                    } else {
                        val quickAddType by pendingQuickAddType.collectAsStateWithLifecycle()
                        val openRoute by pendingOpenRoute.collectAsStateWithLifecycle()
                        val showLockScreen = isLocked && prefs.enabled && !prefs.pinHash.isNullOrBlank()
                        Box(modifier = Modifier.fillMaxSize()) {
                            if (showLockScreen) {
                                AppLockScreen(
                                    pinHash = prefs.pinHash,
                                    biometricEnabled = prefs.biometricEnabled,
                                    appLockController = container.appLockController,
                                    onUpgradePinHash = { upgradedHash ->
                                        lifecycleScope.launch {
                                            container.themePreferences.setAppLock(
                                                enabled = true,
                                                pinHash = upgradedHash
                                            )
                                        }
                                    },
                                    onUnlocked = { container.appLockController.unlock() }
                                )
                            } else {
                                SaifuAppRoot(
                                    container = container,
                                    pendingQuickAddType = quickAddType,
                                    onConsumeQuickAdd = { pendingQuickAddType.value = null },
                                    pendingOpenRoute = openRoute,
                                    onConsumeOpenRoute = { pendingOpenRoute.value = null }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val container = (application as SaifuApplication).container
        lifecycleScope.launch {
            val enabled = container.themePreferences.appLockEnabled.first()
            val pinHash = container.themePreferences.appLockPinHash.first()
            val hasPin = !pinHash.isNullOrBlank()
            container.appLockController.handleColdStartIfNeeded(enabled, hasPin)
            container.appLockController.onActivityStarted(enabled, hasPin)
            lockBootstrapReady.value = true
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            val container = (application as SaifuApplication).container
            container.appLockController.onActivityStopped()
        }
    }

    companion object {
        const val EXTRA_QUICK_TYPE = "extra_quick_type"
        const val EXTRA_OPEN_ROUTE = "extra_open_route"
        const val ROUTE_AUTO_BOOKKEEPING = "auto_bookkeeping"
    }
}
