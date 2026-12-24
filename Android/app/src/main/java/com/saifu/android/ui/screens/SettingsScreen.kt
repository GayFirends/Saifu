package com.saifu.android.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.CreditScore
import androidx.compose.material.icons.rounded.CurrencyExchange
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.LocalOffer
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saifu.android.BuildConfig
import com.saifu.android.ui.components.BudgetStartDayPickerDialog
import com.saifu.android.ui.components.formatBudgetStartDayLabel
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.theme.SaifuI18n
import com.saifu.android.ui.viewmodel.SettingsViewModel
import com.saifu.domain.model.AppLanguage
import com.saifu.domain.model.BackupSnapshot
import com.saifu.domain.model.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    pendingAutoCaptureCount: Int = 0,
    onOpenBudget: () -> Unit,
    onOpenCategories: () -> Unit,
    onOpenTags: () -> Unit = {},
    onOpenRecurring: () -> Unit = {},
    onOpenReimbursements: () -> Unit = {},
    onOpenInstallments: () -> Unit = {},
    onOpenSavingsGoals: () -> Unit = {},
    onOpenSecurityAndReminders: () -> Unit = {},
    onOpenLedgers: () -> Unit = {},
    onOpenCurrencies: () -> Unit = {},
    onOpenBillImport: () -> Unit = {},
    onOpenWebDavSync: () -> Unit = {},
    onOpenAutoBookkeeping: () -> Unit = {},
    onSuppressAutoLock: () -> Unit = {}
) {
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val appLanguage by viewModel.appLanguage.collectAsStateWithLifecycle()
    val budgetStartDay by viewModel.budgetStartDay.collectAsStateWithLifecycle()
    val colors = LocalSaifuColors.current
    val strings = SaifuI18n.strings
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var showBudgetStartDayDialog by remember { mutableStateOf(false) }
    var showDemoConfirm by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showBackupExportDialog by remember { mutableStateOf(false) }
    var pendingExportPassphrase by remember { mutableStateOf<String?>(null) }
    var pendingEncryptedRestoreRaw by remember { mutableStateOf<String?>(null) }

    val csvExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = runCatching {
                    val csv = viewModel.generateCsvExport()
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(csv.toByteArray(Charsets.UTF_8))
                        } ?: error("无法打开目标文件")
                    }
                }
                snackbarHostState.showSnackbar(
                    if (res.isSuccess) "已成功导出 CSV 账单文件"
                    else "导出失败：${res.exceptionOrNull()?.message}"
                )
            }
        }
    }

    val jsonBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val passphrase = pendingExportPassphrase
        pendingExportPassphrase = null
        if (uri != null) {
            scope.launch {
                val res = runCatching {
                    val json = viewModel.generateJsonBackup(e2eePassphrase = passphrase)
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(json.toByteArray(Charsets.UTF_8))
                        } ?: error("无法打开目标文件")
                    }
                }
                snackbarHostState.showSnackbar(
                    if (res.isSuccess) {
                        val encNote = if (!passphrase.isNullOrEmpty()) " · E2EE 已加密" else ""
                        "已生成 JSON 全量备份（schema v${BackupSnapshot.CURRENT_SCHEMA_VERSION}$encNote）"
                    } else {
                        "备份失败：${res.exceptionOrNull()?.message}"
                    }
                )
            }
        }
    }

    val jsonRestoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val rawResult = runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                            it.readText()
                        } ?: error("无法读取所选文件")
                    }
                }
                rawResult.fold(
                    onSuccess = { text ->
                        if (viewModel.isEncryptedBackupPayload(text)) {
                            pendingEncryptedRestoreRaw = text
                        } else {
                            val msg = viewModel.restoreJsonBackup(text).fold(
                                onSuccess = { count -> "备份恢复成功，共恢复 $count 笔账单" },
                                onFailure = { e -> "恢复失败：${e.message}" }
                            )
                            snackbarHostState.showSnackbar(msg)
                        }
                    },
                    onFailure = { e ->
                        snackbarHostState.showSnackbar("读取失败：${e.message}")
                    }
                )
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text(strings.settingsTitle, fontWeight = FontWeight.Bold) }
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
            item(key = "planning_section") {
                SettingsCard(title = strings.sectionFinancialTools) {
                    SettingsRow(
                        icon = Icons.Rounded.EventRepeat,
                        title = strings.recurringTitle,
                        subtitle = "按日、周、月或年自动入账重复账单",
                        onClick = onOpenRecurring
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.AutoMirrored.Rounded.ReceiptLong,
                        title = strings.reimbursementsTitle,
                        subtitle = "跟踪待报销支出，支持批量核销入账",
                        onClick = onOpenReimbursements
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.Rounded.CreditScore,
                        title = strings.installmentsTitle,
                        subtitle = "管理信用卡分期期数、手续费与提前结清",
                        onClick = onOpenInstallments
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.Rounded.Savings,
                        title = strings.savingsGoalsTitle,
                        subtitle = strings.savingsGoalsSubtitle,
                        onClick = onOpenSavingsGoals
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.Rounded.PieChart,
                        title = strings.budgetTitle,
                        subtitle = "当前按${formatBudgetStartDayLabel(budgetStartDay)}统计",
                        onClick = onOpenBudget
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.Rounded.DateRange,
                        title = strings.budgetStartDayTitle,
                        subtitle = formatBudgetStartDayLabel(budgetStartDay),
                        onClick = { showBudgetStartDayDialog = true }
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.Rounded.Category,
                        title = strings.categoriesTitle,
                        subtitle = "自定义一二级分类、图标与颜色",
                        onClick = onOpenCategories
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.Rounded.LocalOffer,
                        title = strings.tagsTitle,
                        subtitle = "创建与管理账单自定义标签",
                        onClick = onOpenTags
                    )
                }
            }

            item(key = "security_section") {
                SettingsCard(title = strings.sectionSecurityAndReminders) {
                    SettingsRow(
                        icon = Icons.Rounded.Lock,
                        title = strings.securityAndRemindersTitle,
                        subtitle = "记账提醒、还款提醒与 PIN / 生物识别",
                        onClick = onOpenSecurityAndReminders
                    )
                }
            }

            item(key = "phase3_section") {
                SettingsCard(title = strings.sectionLedgersAndCurrencies) {
                    SettingsRow(
                        icon = Icons.Rounded.Book,
                        title = strings.ledgersManagementTitle,
                        subtitle = "多账本切换、家庭/伴侣共享账本与成员结算",
                        onClick = onOpenLedgers
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.Rounded.CurrencyExchange,
                        title = strings.onlineFxTitle,
                        subtitle = "实时在线汇率刷新、每日自动更新与自定义汇率",
                        onClick = onOpenCurrencies
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.Rounded.FileUpload,
                        title = strings.billImportTitle,
                        subtitle = "支持微信/支付宝/Apple Card/银行 CSV、银行 PDF 与自定义模板",
                        onClick = onOpenBillImport
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.Rounded.CloudSync,
                        title = strings.webDavTitle,
                        subtitle = "双向增量合并、坚果云/Nextcloud 与图片凭证同步",
                        onClick = onOpenWebDavSync
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.Rounded.NotificationsActive,
                        title = if (pendingAutoCaptureCount > 0) {
                            "${strings.autoBookkeepingTitle} ($pendingAutoCaptureCount)"
                        } else {
                            strings.autoBookkeepingTitle
                        },
                        subtitle = "本地识别微信/支付宝付款与收款通知，一键确认入账",
                        onClick = onOpenAutoBookkeeping
                    )
                }
            }

            item(key = "theme_section") {
                SettingsCard(title = strings.appearanceSection) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(strings.themeModeTitle, style = MaterialTheme.typography.labelMedium, color = colors.subtleText)
                        val options = listOf(
                            ThemeMode.SYSTEM to strings.themeSystem,
                            ThemeMode.LIGHT to strings.themeLight,
                            ThemeMode.DARK to strings.themeDark
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            options.forEachIndexed { idx, (mode, label) ->
                                SegmentedButton(
                                    selected = themeMode == mode,
                                    onClick = { viewModel.setThemeMode(mode) },
                                    shape = SegmentedButtonDefaults.itemShape(idx, options.size),
                                    icon = {}
                                ) { Text(label) }
                            }
                        }

                        Text(strings.languageTitle, style = MaterialTheme.typography.labelMedium, color = colors.subtleText)
                        val langOptions = listOf(
                            AppLanguage.SYSTEM to strings.languageSystem,
                            AppLanguage.ZH_CN to strings.languageZhCn,
                            AppLanguage.EN to strings.languageEn,
                            AppLanguage.JA to strings.languageJa
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            langOptions.forEachIndexed { idx, (lang, label) ->
                                SegmentedButton(
                                    selected = appLanguage == lang,
                                    onClick = { viewModel.setAppLanguage(lang) },
                                    shape = SegmentedButtonDefaults.itemShape(idx, langOptions.size),
                                    icon = {}
                                ) { Text(label, maxLines = 1) }
                            }
                        }
                    }
                }
            }

            item(key = "backup_section") {
                SettingsCard(title = strings.sectionBackupAndExport) {
                    SettingsRow(
                        icon = Icons.Rounded.TableChart,
                        title = strings.exportCsvTitle,
                        subtitle = "UTF-8 BOM · CSV",
                        onClick = {
                            onSuppressAutoLock()
                            csvExportLauncher.launch("saifu_bills_${LocalDate.now()}.csv")
                        }
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.Rounded.CloudUpload,
                        title = strings.exportJsonTitle,
                        subtitle = "Schema v${BackupSnapshot.CURRENT_SCHEMA_VERSION} · JSON / E2EE",
                        onClick = { showBackupExportDialog = true }
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.Rounded.CloudDownload,
                        title = strings.restoreJsonTitle,
                        subtitle = "Schema v1–v${BackupSnapshot.CURRENT_SCHEMA_VERSION} · JSON / E2EE",
                        onClick = {
                            onSuppressAutoLock()
                            jsonRestoreLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                        }
                    )
                }
            }

            item(key = "demo_section") {
                SettingsCard(title = strings.sectionDemoAndReset) {
                    SettingsRow(
                        icon = Icons.Rounded.AutoAwesome,
                        title = strings.loadDemoDataTitle,
                        subtitle = "生成示例账单、分类、标签与分期计划",
                        onClick = { showDemoConfirm = true }
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.Rounded.DeleteSweep,
                        title = strings.clearAllRecordsTitle,
                        subtitle = "保留分类与账户配置，重置余额至期初值",
                        onClick = { showClearConfirm = true }
                    )
                }
            }

            item(key = "about_section") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.cardContainer,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("${strings.appName} · v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = strings.aboutDescription,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.subtleText
                        )
                    }
                }
            }
        }
    }

    if (showBudgetStartDayDialog) {
        BudgetStartDayPickerDialog(
            currentStartDay = budgetStartDay,
            onDismiss = { showBudgetStartDayDialog = false },
            onConfirm = { day ->
                viewModel.setBudgetStartDay(day)
                showBudgetStartDayDialog = false
                scope.launch {
                    snackbarHostState.showSnackbar("已将预算周期起始日设为${formatBudgetStartDayLabel(day)}")
                }
            }
        )
    }

    if (showDemoConfirm) {
        AlertDialog(
            onDismissRequest = { showDemoConfirm = false },
            title = { Text("载入示例数据？") },
            text = { Text("将用示例账户、当月/上月账单、演示预算、周期记账与信用卡分期替换当前本地数据，便于快速体验完整功能。") },
            confirmButton = {
                TextButton(onClick = {
                    showDemoConfirm = false
                    scope.launch {
                        viewModel.loadDemoData()
                        snackbarHostState.showSnackbar("示例数据已载入，可前往各模块查看体验")
                    }
                }) { Text("确认载入") }
            },
            dismissButton = {
                TextButton(onClick = { showDemoConfirm = false }) { Text("取消") }
            }
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清空所有账单与预算？") },
            text = { Text("所有记账流水与预算将被删除，各账户余额将重置为期初余额。建议先导出 JSON 备份。") },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    scope.launch {
                        viewModel.clearAllRecords()
                        snackbarHostState.showSnackbar("已清空账单与预算")
                    }
                }) { Text("确认清空", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("取消") }
            }
        )
    }

    if (showBackupExportDialog) {
        var encryptBackup by remember { mutableStateOf(false) }
        var passphrase by remember { mutableStateOf("") }
        var showSecret by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showBackupExportDialog = false },
            title = { Text("导出 JSON 全量备份") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("端到端加密（E2EE）导出", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = "使用口令 AES-256-GCM 加密，Android / iOS / macOS 通用",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.subtleText
                            )
                        }
                        Switch(checked = encryptBackup, onCheckedChange = { encryptBackup = it })
                    }
                    if (encryptBackup) {
                        OutlinedTextField(
                            value = passphrase,
                            onValueChange = { passphrase = it },
                            label = { Text("加密口令（至少 6 位）") },
                            singleLine = true,
                            visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showSecret = !showSecret }) {
                                    Icon(
                                        imageVector = if (showSecret) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = "显示/隐藏口令"
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !encryptBackup || passphrase.length >= 6,
                    onClick = {
                        showBackupExportDialog = false
                        pendingExportPassphrase = if (encryptBackup) passphrase else null
                        onSuppressAutoLock()
                        val suffix = if (encryptBackup) "_e2ee" else ""
                        jsonBackupLauncher.launch("saifu_backup_${LocalDate.now()}${suffix}.json")
                    }
                ) {
                    Text(if (encryptBackup) "加密导出" else "明文导出")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBackupExportDialog = false }) { Text("取消") }
            }
        )
    }

    pendingEncryptedRestoreRaw?.let { rawEncrypted ->
        var passphrase by remember(rawEncrypted) { mutableStateOf("") }
        var showSecret by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { pendingEncryptedRestoreRaw = null },
            title = { Text("解密 E2EE 备份文件") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "检测到该备份已启用端到端加密（SAIFU_E2EE_V1），请输入导出或同步时设置的加密口令。",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.subtleText
                    )
                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it },
                        label = { Text("解密口令") },
                        singleLine = true,
                        visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showSecret = !showSecret }) {
                                Icon(
                                    imageVector = if (showSecret) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = "显示/隐藏口令"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = passphrase.isNotEmpty(),
                    onClick = {
                        val payload = rawEncrypted
                        val secret = passphrase
                        pendingEncryptedRestoreRaw = null
                        scope.launch {
                            val msg = viewModel.restoreJsonBackup(payload, e2eePassphrase = secret).fold(
                                onSuccess = { count -> "E2EE 解密并恢复成功，共恢复 $count 笔账单" },
                                onFailure = { e -> "恢复失败：${e.message}" }
                            )
                            snackbarHostState.showSnackbar(msg)
                        }
                    }
                ) {
                    Text("解密并恢复")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingEncryptedRestoreRaw = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    val colors = LocalSaifuColors.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.cardContainer,
        border = BorderStroke(1.dp, colors.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(vertical = 8.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = colors.subtleText,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
            content()
        }
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val colors = LocalSaifuColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
            modifier = Modifier.size(34.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.labelMedium, color = colors.subtleText)
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = colors.subtleText)
    }
}
