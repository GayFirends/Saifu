package com.saifu.android.ui.screens

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.saifu.android.system.AppLockController
import com.saifu.android.system.BiometricAuthHelper
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.theme.LocalSaifuStrings
import com.saifu.domain.util.PinSecurityHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AppLockScreen(
    pinHash: String?,
    biometricEnabled: Boolean,
    onUnlocked: () -> Unit,
    appLockController: AppLockController? = null,
    onUpgradePinHash: ((String) -> Unit)? = null
) {
    // Prevent hardware/gesture back from bypassing the lock screen
    BackHandler(enabled = true) {}

    val context = LocalContext.current
    val activity = remember(context) { context.findFragmentActivity() }
    val biometricAvailable = remember(context) { BiometricAuthHelper.isBiometricAvailable(context) }
    val canUseBiometric = biometricEnabled && biometricAvailable && activity != null
    val colors = LocalSaifuColors.current
    val strings = LocalSaifuStrings.current
    val scope = rememberCoroutineScope()

    var pin by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isVerifying by remember { mutableStateOf(false) }
    var lockoutSeconds by remember {
        mutableLongStateOf(appLockController?.remainingLockoutSeconds() ?: 0L)
    }

    LaunchedEffect(lockoutSeconds) {
        if (lockoutSeconds > 0L) {
            delay(1_000L)
            lockoutSeconds = appLockController?.remainingLockoutSeconds()
                ?: (lockoutSeconds - 1L).coerceAtLeast(0L)
            if (lockoutSeconds == 0L) {
                errorMessage = null
            }
        }
    }

    suspend fun handleSuccessfulPin(matchedPin: String) {
        if (PinSecurityHelper.needsRehash(pinHash) && onUpgradePinHash != null) {
            val upgraded = withContext(Dispatchers.Default) { PinSecurityHelper.hashPin(matchedPin) }
            onUpgradePinHash(upgraded)
        }
        onUnlocked()
    }

    fun handleFailedAttempt() {
        val cooldown = appLockController?.recordPinFailure() ?: 0L
        pin = ""
        if (cooldown > 0L) {
            lockoutSeconds = cooldown
            errorMessage = strings.formatPinLockout(cooldown)
        } else {
            val attempts = appLockController?.failedAttemptsCount() ?: 0
            errorMessage = if (attempts >= 3) {
                "${strings.pinIncorrect} ($attempts)"
            } else {
                strings.pinIncorrect
            }
        }
    }

    fun launchBiometric() {
        val host = activity ?: return
        if (!canUseBiometric) return
        BiometricAuthHelper.authenticate(
            activity = host,
            onSuccess = { onUnlocked() },
            onError = { msg -> errorMessage = msg }
        )
    }

    fun submitDigit(digit: String) {
        if (lockoutSeconds > 0L || isVerifying) return
        if (pin.length >= PinSecurityHelper.MAX_PIN_LENGTH) return
        pin += digit
        errorMessage = null
    }

    // Automatically check PIN asynchronously on Dispatchers.Default when length >= MIN_PIN_LENGTH;
    // LaunchedEffect(pin) automatically cancels prior checks if the user continues typing quickly.
    LaunchedEffect(pin, pinHash) {
        if (pin.length < PinSecurityHelper.MIN_PIN_LENGTH || lockoutSeconds > 0L) return@LaunchedEffect
        val candidate = pin
        val matched = withContext(Dispatchers.Default) {
            PinSecurityHelper.verifyPin(candidate, pinHash)
        }
        if (matched) {
            handleSuccessfulPin(candidate)
        } else if (candidate.length == PinSecurityHelper.MAX_PIN_LENGTH) {
            handleFailedAttempt()
        }
    }

    fun verifyCurrentPin() {
        if (lockoutSeconds > 0L || isVerifying) return
        if (pin.length < PinSecurityHelper.MIN_PIN_LENGTH) {
            errorMessage = "请输入至少 ${PinSecurityHelper.MIN_PIN_LENGTH} 位 PIN 密码"
            return
        }
        val candidate = pin
        scope.launch {
            isVerifying = true
            try {
                val matched = withContext(Dispatchers.Default) {
                    PinSecurityHelper.verifyPin(candidate, pinHash)
                }
                if (matched) {
                    handleSuccessfulPin(candidate)
                } else {
                    handleFailedAttempt()
                }
            } finally {
                isVerifying = false
            }
        }
    }

    LaunchedEffect(canUseBiometric) {
        if (canUseBiometric) {
            launchBiometric()
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 28.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Spacer(modifier = Modifier.height(12.dp))

            // Header + PIN dots
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(64.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
                Text(
                    text = strings.appLockedTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (canUseBiometric) strings.appLockedPromptBio else strings.appLockedPromptPin,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.subtleText
                )

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    repeat(PinSecurityHelper.MAX_PIN_LENGTH) { idx ->
                        val filled = idx < pin.length
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(
                                    if (filled) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.background
                                )
                                .border(
                                    width = 1.5.dp,
                                    color = if (filled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    shape = CircleShape
                                )
                        )
                    }
                }

                Box(
                    modifier = Modifier.height(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val displayError = when {
                        lockoutSeconds > 0L -> strings.formatPinLockout(lockoutSeconds)
                        else -> errorMessage
                    }
                    if (displayError != null) {
                        Text(
                            text = displayError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }

                if (lockoutSeconds == 0L && pin.length in PinSecurityHelper.MIN_PIN_LENGTH until PinSecurityHelper.MAX_PIN_LENGTH) {
                    FilledTonalButton(
                        onClick = { verifyCurrentPin() },
                        enabled = !isVerifying,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(strings.unlockConfirm)
                    }
                } else {
                    Spacer(modifier = Modifier.height(40.dp))
                }
            }

            // 3x4 Numeric Keypad
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val rows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9")
                )
                rows.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        row.forEach { digit ->
                            PinKeypadCircle(
                                onClick = { submitDigit(digit) }
                            ) {
                                Text(
                                    text = digit,
                                    fontSize = 26.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    if (canUseBiometric) {
                        PinKeypadCircle(
                            onClick = { launchBiometric() }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Fingerprint,
                                contentDescription = strings.biometricUnlock,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    } else {
                        PinKeypadCircle(
                            onClick = {
                                pin = ""
                                errorMessage = null
                            }
                        ) {
                            Text(
                                text = strings.clear,
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.subtleText
                            )
                        }
                    }

                    PinKeypadCircle(onClick = { submitDigit("0") }) {
                        Text(
                            text = "0",
                            fontSize = 26.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    PinKeypadCircle(
                        onClick = {
                            if (pin.isNotEmpty()) {
                                pin = pin.dropLast(1)
                                errorMessage = null
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Backspace,
                            contentDescription = strings.delete,
                            tint = colors.subtleText,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun PinKeypadCircle(
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .size(72.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
        }
    }
}

private tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}
