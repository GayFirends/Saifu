package com.saifu.android.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhonelinkLock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saifu.android.system.BiometricAuthHelper
import com.saifu.android.system.SaifuWorkScheduler
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.viewmodel.SecurityAndRemindersViewModel
import com.saifu.domain.util.PinSecurityHelper
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SecurityAndRemindersScreen(
    viewModel: SecurityAndRemindersViewModel,
    onNavigateBack: () -> Unit,
    onOpenAssets: () -> Unit,
    onLockNow: () -> Unit,
    onSuppressAutoLock: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = LocalSaifuColors.current
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val biometricAvailable = remember(context) { BiometricAuthHelper.isBiometricAvailable(context) }

    var showTimeDialog by remember { mutableStateOf(false) }
    var showSetPinDialog by remember { mutableStateOf(false) }
    var showDisablePinDialog by remember { mutableStateOf(false) }
    var showChangePinDialog by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.updateDailyReminder(true, state.dailyReminderHour, state.dailyReminderMinute)
            SaifuWorkScheduler.scheduleDailyReminder(
                context = context,
                enabled = true,
                hour = state.dailyReminderHour,
                minute = state.dailyReminderMinute
            )
        } else {
            scope.launch {
                snackbarHostState.showSnackbar("未授予通知权限，无法发送本地提醒，请在系统设置中开启")
            }
        }
    }

    LaunchedEffect(state.message) {
        val msg = state.message
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessage()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text("提醒与隐私安全", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Section 1: Daily Bookkeeping Reminder (F14)
            item {
                SecuritySectionHeader("每日记账提醒")
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.NotificationsActive,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("开启每日记账提醒", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "每天定时发送本地通知，培养记账习惯",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.subtleText
                                )
                            }
                            Switch(
                                checked = state.dailyReminderEnabled,
                                onCheckedChange = { enable ->
                                    if (!enable) {
                                        viewModel.updateDailyReminder(
                                            enabled = false,
                                            hour = state.dailyReminderHour,
                                            minute = state.dailyReminderMinute
                                        )
                                        SaifuWorkScheduler.scheduleDailyReminder(
                                            context = context,
                                            enabled = false,
                                            hour = state.dailyReminderHour,
                                            minute = state.dailyReminderMinute
                                        )
                                    } else {
                                        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                            ContextCompat.checkSelfPermission(
                                                context,
                                                Manifest.permission.POST_NOTIFICATIONS
                                            ) != PackageManager.PERMISSION_GRANTED
                                        if (needsPermission) {
                                            onSuppressAutoLock()
                                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            viewModel.updateDailyReminder(
                                                enabled = true,
                                                hour = state.dailyReminderHour,
                                                minute = state.dailyReminderMinute
                                            )
                                            SaifuWorkScheduler.scheduleDailyReminder(
                                                context = context,
                                                enabled = true,
                                                hour = state.dailyReminderHour,
                                                minute = state.dailyReminderMinute
                                            )
                                        }
                                    }
                                }
                            )
                        }
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showTimeDialog = true }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.AccessTime,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("每日提醒时间", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "当前设定：每日 %02d:%02d".format(
                                        state.dailyReminderHour,
                                        state.dailyReminderMinute
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.subtleText
                                )
                            }
                            Icon(
                                Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = colors.subtleText
                            )
                        }
                    }
                }
            }

            // Section 2: Credit Card Repayment Reminder Overview (F13)
            item {
                SecuritySectionHeader("信用卡还款提醒")
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenAssets)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.CreditCard,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("信用卡账单日与还款日提醒", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "已开启 ${state.creditCardReminderEnabledCount} 张卡 · 近期临近还款 ${state.creditCardsDueSoonCount} 张（前往资产页配置）",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.subtleText
                            )
                        }
                        Icon(
                            Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = colors.subtleText
                        )
                    }
                }
            }

            // Section 3: App Lock & Biometrics (F14)
            item {
                SecuritySectionHeader("应用锁与隐私保护")
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("PIN 密码应用锁", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = if (state.appLockEnabled) {
                                        "已开启保护 · 启动或切入后台超 10 秒自动锁定"
                                    } else {
                                        "设置 4-6 位数字 PIN，防止他人查看个人账本"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.subtleText
                                )
                            }
                            Switch(
                                checked = state.appLockEnabled,
                                onCheckedChange = { enable ->
                                    if (enable) {
                                        showSetPinDialog = true
                                    } else {
                                        showDisablePinDialog = true
                                    }
                                }
                            )
                        }

                        if (state.appLockEnabled) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showChangePinDialog = true }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.Key,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("修改 PIN 密码", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "验证当前密码后更换为新的 4-6 位数字 PIN",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.subtleText
                                    )
                                }
                                Icon(
                                    Icons.Rounded.ChevronRight,
                                    contentDescription = null,
                                    tint = colors.subtleText
                                )
                            }

                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.Fingerprint,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("指纹 / 面容生物识别解锁", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = if (biometricAvailable) {
                                            "支持使用系统生物识别快速解锁，失败时可切换 PIN"
                                        } else {
                                            "当前设备未检测到已录入的指纹或面容"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.subtleText
                                    )
                                }
                                Switch(
                                    checked = state.biometricUnlockEnabled && biometricAvailable,
                                    enabled = biometricAvailable,
                                    onCheckedChange = { enabled ->
                                        viewModel.setBiometricUnlockEnabled(enabled)
                                    }
                                )
                            }

                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(onClick = onLockNow)
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.PhonelinkLock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("立即锁定应用", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "马上进入解锁验证界面，测试 PIN 或生物识别",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.subtleText
                                    )
                                }
                                Icon(
                                    Icons.Rounded.ChevronRight,
                                    contentDescription = null,
                                    tint = colors.subtleText
                                )
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    text = "隐私说明：PIN 密码仅以随机加盐 SHA-256 哈希保存在本机，Saifu 不会向任何服务器上传你的密码或账单。",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.subtleText,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }
    }

    if (showTimeDialog) {
        ReminderTimePickerDialog(
            initialHour = state.dailyReminderHour,
            initialMinute = state.dailyReminderMinute,
            onDismiss = { showTimeDialog = false },
            onConfirm = { hour, minute ->
                showTimeDialog = false
                viewModel.updateDailyReminder(state.dailyReminderEnabled, hour, minute)
                if (state.dailyReminderEnabled) {
                    SaifuWorkScheduler.scheduleDailyReminder(
                        context = context,
                        enabled = true,
                        hour = hour,
                        minute = minute
                    )
                }
            }
        )
    }

    if (showSetPinDialog) {
        SetPinDialog(
            onDismiss = { showSetPinDialog = false },
            onConfirm = { pin ->
                val error = viewModel.enableAppLock(pin)
                if (error == null) {
                    showSetPinDialog = false
                }
                error
            }
        )
    }

    if (showDisablePinDialog) {
        VerifyPinDialog(
            title = "关闭应用锁",
            subtitle = "请输入当前 PIN 密码以确认关闭应用锁",
            confirmText = "确认关闭",
            onDismiss = { showDisablePinDialog = false },
            onVerify = { pin ->
                val error = viewModel.disableAppLock(pin)
                if (error == null) {
                    showDisablePinDialog = false
                }
                error
            }
        )
    }

    if (showChangePinDialog) {
        ChangePinDialog(
            onDismiss = { showChangePinDialog = false },
            onConfirm = { currentPin, newPin ->
                val error = viewModel.changePin(currentPin, newPin)
                if (error == null) {
                    showChangePinDialog = false
                }
                error
            }
        )
    }
}

@Composable
private fun SecuritySectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = LocalSaifuColors.current.subtleText,
        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
    )
}

@Composable
private fun ReminderTimePickerDialog(
    initialHour: Int,
    initialMinute: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int) -> Unit
) {
    var hourText by remember { mutableStateOf("%02d".format(initialHour)) }
    var minuteText by remember { mutableStateOf("%02d".format(initialMinute)) }
    var errorText by remember { mutableStateOf<String?>(null) }

    val presets = listOf(20 to 0, 21 to 0, 21 to 30, 22 to 0)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("设置每日提醒时间") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presets.forEach { (h, m) ->
                        val selected = hourText.toIntOrNull() == h && minuteText.toIntOrNull() == m
                        FilterChip(
                            selected = selected,
                            onClick = {
                                hourText = "%02d".format(h)
                                minuteText = "%02d".format(m)
                                errorText = null
                            },
                            label = { Text("%02d:%02d".format(h, m)) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = hourText,
                        onValueChange = { value ->
                            hourText = value.filter { it.isDigit() }.take(2)
                            errorText = null
                        },
                        label = { Text("小时 (0-23)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    Text(":", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = minuteText,
                        onValueChange = { value ->
                            minuteText = value.filter { it.isDigit() }.take(2)
                            errorText = null
                        },
                        label = { Text("分钟 (0-59)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val h = hourText.toIntOrNull()
                    val m = minuteText.toIntOrNull()
                    if (h == null || h !in 0..23 || m == null || m !in 0..59) {
                        errorText = "请输入合法的时间（00:00 - 23:59）"
                    } else {
                        onConfirm(h, m)
                    }
                }
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun SetPinDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> String?
) {
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("设置应用锁 PIN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "请输入 ${PinSecurityHelper.MIN_PIN_LENGTH}-${PinSecurityHelper.MAX_PIN_LENGTH} 位数字作为解锁密码",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalSaifuColors.current.subtleText
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = {
                        pin = it.filter { ch -> ch.isDigit() }.take(PinSecurityHelper.MAX_PIN_LENGTH)
                        errorText = null
                    },
                    label = { Text("新 PIN 密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = {
                        confirmPin = it.filter { ch -> ch.isDigit() }.take(PinSecurityHelper.MAX_PIN_LENGTH)
                        errorText = null
                    },
                    label = { Text("再次确认 PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (!PinSecurityHelper.isValidPinFormat(pin)) {
                        errorText = "PIN 需为 ${PinSecurityHelper.MIN_PIN_LENGTH}-${PinSecurityHelper.MAX_PIN_LENGTH} 位数字"
                        return@TextButton
                    }
                    if (pin != confirmPin) {
                        errorText = "两次输入的 PIN 密码不一致"
                        return@TextButton
                    }
                    errorText = onConfirm(pin)
                }
            ) {
                Text("确认开启")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun VerifyPinDialog(
    title: String,
    subtitle: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onVerify: (String) -> String?
) {
    var pin by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalSaifuColors.current.subtleText
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = {
                        pin = it.filter { ch -> ch.isDigit() }.take(PinSecurityHelper.MAX_PIN_LENGTH)
                        errorText = null
                    },
                    label = { Text("当前 PIN 密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    errorText = onVerify(pin)
                }
            ) {
                Text(confirmText)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun ChangePinDialog(
    onDismiss: () -> Unit,
    onConfirm: (currentPin: String, newPin: String) -> String?
) {
    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("修改 PIN 密码") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = currentPin,
                    onValueChange = {
                        currentPin = it.filter { ch -> ch.isDigit() }.take(PinSecurityHelper.MAX_PIN_LENGTH)
                        errorText = null
                    },
                    label = { Text("当前 PIN 密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = newPin,
                    onValueChange = {
                        newPin = it.filter { ch -> ch.isDigit() }.take(PinSecurityHelper.MAX_PIN_LENGTH)
                        errorText = null
                    },
                    label = { Text("新 PIN（4-6 位数字）") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = {
                        confirmPin = it.filter { ch -> ch.isDigit() }.take(PinSecurityHelper.MAX_PIN_LENGTH)
                        errorText = null
                    },
                    label = { Text("确认新 PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (newPin != confirmPin) {
                        errorText = "两次输入的新 PIN 密码不一致"
                        return@TextButton
                    }
                    errorText = onConfirm(currentPin, newPin)
                }
            ) {
                Text("确认修改")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
