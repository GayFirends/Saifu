package com.saifu.android.ui.screens

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saifu.android.system.AutoBookkeepingStore
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.viewmodel.AutoBookkeepingViewModel
import com.saifu.domain.model.Account
import com.saifu.domain.model.Category
import com.saifu.domain.model.CategoryType
import com.saifu.domain.model.PendingAutoCapture
import com.saifu.domain.model.QuickCaptureSource
import com.saifu.domain.model.TransactionType
import com.saifu.domain.usecase.QuickBookkeepingParser
import com.saifu.domain.util.CurrencyConverter
import com.saifu.domain.util.MoneyFormatter
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoBookkeepingScreen(
    viewModel: AutoBookkeepingViewModel,
    onBack: () -> Unit,
    onSuppressAutoLock: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = LocalSaifuColors.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }

    var listenerGranted by remember {
        mutableStateOf(AutoBookkeepingStore.isNotificationListenerGranted(context))
    }
    var quickPhrase by remember { mutableStateOf("") }
    var editingCapture by remember { mutableStateOf<PendingAutoCapture?>(null) }
    val scope = rememberCoroutineScope()

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrBlank()) {
                if (viewModel.parseQuickPhrase(spoken, source = QuickCaptureSource.VOICE_INPUT)) {
                    quickPhrase = ""
                } else {
                    quickPhrase = spoken
                }
            }
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                listenerGranted = AutoBookkeepingStore.isNotificationListenerGranted(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearMessage()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                title = { Text("支付通知半自动记账", fontWeight = FontWeight.Bold) },
                actions = {
                    if (state.pendingCaptures.isNotEmpty()) {
                        IconButton(onClick = { viewModel.clearAllCaptures() }) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = "清空待确认")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "permission_and_switch") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.cardContainer,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (listenerGranted) Icons.Rounded.NotificationsActive else Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = if (listenerGranted) colors.income else MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (listenerGranted) "系统通知读取权限已开启" else "尚未开启系统通知读取权限",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "仅在本地监听微信支付与支付宝通知，零云端上传，需确认后入账。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.subtleText
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                onSuppressAutoLock()
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (listenerGranted) "管理通知使用权设置" else "前往系统设置开启通知使用权")
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "启用支付通知自动捕获",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "捕获后进入下方待确认列表，同时推送本地快捷提醒",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.subtleText
                                )
                            }
                            Switch(
                                checked = state.enabled,
                                onCheckedChange = { viewModel.setEnabled(it) }
                            )
                        }
                    }
                }
            }

            item(key = "quick_phrase_and_sim") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.cardContainer,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.AutoFixHigh,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "本地解析测试与一句话快记",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = quickPhrase,
                                onValueChange = { quickPhrase = it },
                                placeholder = { Text("如：昨天东京拉面 1500日元 #旅行") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    onSuppressAutoLock()
                                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                        putExtra(
                                            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                                        )
                                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.CHINA.toLanguageTag())
                                        putExtra(RecognizerIntent.EXTRA_PROMPT, "请说出账单")
                                    }
                                    try {
                                        speechLauncher.launch(intent)
                                    } catch (_: ActivityNotFoundException) {
                                        scope.launch {
                                            snackbarHostState.showSnackbar("当前设备无系统语音服务，可直接输入文字解析")
                                        }
                                    }
                                }
                            ) {
                                Icon(
                                    Icons.Rounded.Mic,
                                    contentDescription = "语音速记",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            Button(
                                onClick = {
                                    if (viewModel.parseQuickPhrase(quickPhrase)) {
                                        quickPhrase = ""
                                    }
                                },
                                enabled = quickPhrase.isNotBlank()
                            ) {
                                Text("解析")
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    viewModel.simulatePaymentNotification(
                                        packageName = QuickBookkeepingParser.WECHAT_PACKAGE,
                                        title = "微信支付",
                                        text = "你向星巴克咖啡付款38.50元"
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("模拟微信支出", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = {
                                    viewModel.simulatePaymentNotification(
                                        packageName = QuickBookkeepingParser.ALIPAY_PACKAGE,
                                        title = "支付宝",
                                        text = "支付宝收款到账200.00元"
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("模拟支付宝收款", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            item(key = "pending_header") {
                Text(
                    text = "待确认账单（${state.pendingCaptures.size}）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.subtleText
                )
            }

            if (state.pendingCaptures.isEmpty()) {
                item(key = "empty_pending") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = colors.cardContainer,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "暂无待确认的支付通知",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "开启权限后，当收到微信支付或支付宝付款/收款通知时，会自动在此等待您一键入账。",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.subtleText
                            )
                        }
                    }
                }
            } else {
                items(state.pendingCaptures, key = { it.id }) { capture ->
                    PendingCaptureCard(
                        capture = capture,
                        onConfirm = { viewModel.confirmCapture(capture) },
                        onEdit = { editingCapture = capture },
                        onDismiss = { viewModel.dismissCapture(capture.id) }
                    )
                }
            }
        }
    }

    val target = editingCapture
    if (target != null) {
        EditCaptureDialog(
            capture = target,
            categories = state.categories,
            accounts = state.accounts,
            onDismiss = { editingCapture = null },
            onConfirm = { type, amountCents, categoryId, accountId, note ->
                viewModel.confirmCapture(
                    capture = target,
                    type = type,
                    amountCents = amountCents,
                    categoryId = categoryId,
                    accountId = accountId,
                    note = note
                )
                editingCapture = null
            }
        )
    }
}

@Composable
private fun PendingCaptureCard(
    capture: PendingAutoCapture,
    onConfirm: () -> Unit,
    onEdit: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalSaifuColors.current
    val timeText = remember(capture.capturedAtEpochMs) {
        DateTimeFormatter.ofPattern("MM-dd HH:mm")
            .format(Instant.ofEpochMilli(capture.capturedAtEpochMs).atZone(ZoneId.systemDefault()))
    }
    val isIncome = capture.type == TransactionType.INCOME
    val amountColor = if (isIncome) colors.income else colors.expense
    val signPrefix = if (isIncome) "+" else "-"

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.cardContainer,
        border = BorderStroke(1.dp, colors.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                ) {
                    Text(
                        text = capture.sourceLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.subtleText
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = "$signPrefix${CurrencyConverter.formatCents(capture.amountCents, capture.currencyCode)}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = amountColor
                )
            }

            Text(
                text = capture.note.ifBlank { capture.rawText },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = "推荐分类：${capture.suggestedCategoryName.ifBlank { "默认分类" }} · 账户：${capture.suggestedAccountName.ifBlank { "默认账户" }}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.subtleText
            )

            if (capture.rawText.isNotBlank()) {
                Text(
                    text = "原文：${capture.rawTitle} ${capture.rawText}".trim(),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.subtleText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("一键入账")
                }
                OutlinedButton(onClick = onEdit) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("调整")
                }
                TextButton(onClick = onDismiss) {
                    Text("忽略", color = colors.subtleText)
                }
            }
        }
    }
}

@Composable
private fun EditCaptureDialog(
    capture: PendingAutoCapture,
    categories: List<Category>,
    accounts: List<Account>,
    onDismiss: () -> Unit,
    onConfirm: (TransactionType, Long, Long?, Long?, String) -> Unit
) {
    var selectedType by remember(capture.id) { mutableStateOf(capture.type) }
    var amountText by remember(capture.id) {
        mutableStateOf(MoneyFormatter.formatEditableYuan(capture.amountCents))
    }
    var selectedCategoryId by remember(capture.id) { mutableStateOf(capture.suggestedCategoryId) }
    var selectedAccountId by remember(capture.id) {
        mutableStateOf(capture.suggestedAccountId ?: accounts.firstOrNull()?.id)
    }
    var noteText by remember(capture.id) { mutableStateOf(capture.note) }

    val filteredCategories = remember(categories, selectedType) {
        val targetType = if (selectedType == TransactionType.INCOME) CategoryType.INCOME else CategoryType.EXPENSE
        categories.filter { it.type == targetType }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("调整并确认入账") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = selectedType == TransactionType.EXPENSE,
                        onClick = {
                            selectedType = TransactionType.EXPENSE
                            selectedCategoryId = categories.firstOrNull { it.type == CategoryType.EXPENSE }?.id
                        },
                        label = { Text("支出") }
                    )
                    FilterChip(
                        selected = selectedType == TransactionType.INCOME,
                        onClick = {
                            selectedType = TransactionType.INCOME
                            selectedCategoryId = categories.firstOrNull { it.type == CategoryType.INCOME }?.id
                        },
                        label = { Text("收入") }
                    )
                }

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("金额（元）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("备注") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("分类", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(filteredCategories, key = { it.id }) { cat ->
                        FilterChip(
                            selected = selectedCategoryId == cat.id,
                            onClick = { selectedCategoryId = cat.id },
                            label = { Text(cat.name) }
                        )
                    }
                }

                Text("账户", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(accounts, key = { it.id }) { acc ->
                        FilterChip(
                            selected = selectedAccountId == acc.id,
                            onClick = { selectedAccountId = acc.id },
                            label = { Text(acc.name) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            val parsedCents = MoneyFormatter.parseYuanToCents(amountText)
            TextButton(
                enabled = parsedCents != null && parsedCents > 0L,
                onClick = {
                    if (parsedCents != null && parsedCents > 0L) {
                        onConfirm(selectedType, parsedCents, selectedCategoryId, selectedAccountId, noteText)
                    }
                }
            ) {
                Text("确认入账")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
