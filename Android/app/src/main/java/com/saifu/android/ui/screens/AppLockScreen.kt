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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.saifu.android.system.BiometricAuthHelper
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.domain.util.PinSecurityHelper

@Composable
fun AppLockScreen(
    pinHash: String?,
    biometricEnabled: Boolean,
    onUnlocked: () -> Unit
) {
    // Prevent hardware/gesture back from bypassing the lock screen
    BackHandler(enabled = true) {}

    val context = LocalContext.current
    val activity = remember(context) { context.findFragmentActivity() }
    val biometricAvailable = remember(context) { BiometricAuthHelper.isBiometricAvailable(context) }
    val canUseBiometric = biometricEnabled && biometricAvailable && activity != null
    val colors = LocalSaifuColors.current

    var pin by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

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
        if (pin.length >= PinSecurityHelper.MAX_PIN_LENGTH) return
        val next = pin + digit
        pin = next
        errorMessage = null

        if (next.length >= PinSecurityHelper.MIN_PIN_LENGTH && PinSecurityHelper.verifyPin(next, pinHash)) {
            onUnlocked()
            return
        }
        if (next.length == PinSecurityHelper.MAX_PIN_LENGTH) {
            errorMessage = "PIN 密码错误，请重试"
            pin = ""
        }
    }

    fun verifyCurrentPin() {
        if (pin.length < PinSecurityHelper.MIN_PIN_LENGTH) {
            errorMessage = "请输入至少 ${PinSecurityHelper.MIN_PIN_LENGTH} 位 PIN 密码"
            return
        }
        if (PinSecurityHelper.verifyPin(pin, pinHash)) {
            onUnlocked()
        } else {
            errorMessage = "PIN 密码错误，请重试"
            pin = ""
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
                    text = "Saifu 财簿已锁定",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (canUseBiometric) "输入 PIN 密码或使用生物识别解锁" else "请输入 PIN 密码解锁",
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
                    if (errorMessage != null) {
                        Text(
                            text = errorMessage!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }

                if (pin.length in PinSecurityHelper.MIN_PIN_LENGTH until PinSecurityHelper.MAX_PIN_LENGTH) {
                    FilledTonalButton(
                        onClick = { verifyCurrentPin() },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("确认解锁")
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
                                contentDescription = "生物识别解锁",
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
                                text = "清空",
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
                            contentDescription = "删除",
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
