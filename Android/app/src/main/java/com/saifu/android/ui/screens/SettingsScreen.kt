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
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saifu.android.BuildConfig
import com.saifu.android.ui.components.BudgetStartDayPickerDialog
import com.saifu.android.ui.components.formatBudgetStartDayLabel
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.viewmodel.SettingsViewModel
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
    onOpenSecurityAndReminders: () -> Unit = {},
    onOpenLedgers: () -> Unit = {},
    onOpenCurrencies: () -> Unit = {},
    onOpenBillImport: () -> Unit = {},
    onOpenWebDavSync: () -> Unit = {},
    onOpenAutoBookkeeping: () -> Unit = {},
    onSuppressAutoLock: () -> Unit = {}
) {
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val budgetStartDay by viewModel.budgetStartDay.collectAsStateWithLifecycle()
    val colors = LocalSaifuColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var showBudgetStartDayDialog by remember { mutableStateOf(false) }
    var showDemoConfirm by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }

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
        if (uri != null) {
            scope.launch {
                val res = runCatching {
                    val json = viewModel.generateJsonBackup()
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(json.toByteArray(Charsets.UTF_8))
                        } ?: error("无法打开目标文件")
                    }
                }
                snackbarHostState.showSnackbar(
                    if (res.isSuccess) "已生成 JSON 全量备份（schema v${BackupSnapshot.CURRENT_SCHEMA_VERSION}）"
                    else "备份失败：${res.exceptionOrNull()?.message}"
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
                val message = rawResult.fold(
                    onSuccess = { text ->
                        viewModel.restoreJsonBackup(text).fold(
                            onSuccess = { count -> "备份恢复成功，共恢复 $count 笔账单" },
                            onFailure = { e -> "恢复失败：${e.message}" }
                        )
                    },
                    onFailure = { e -> "读取失败：${e.message}" }
                )
                snackbarHostState.showSnackbar(message)
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text("设置与数据", fontWeight = FontWeight.Bold) }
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
                SettingsCard(title = "财务管理") {
                    SettingsRow(
                        icon = Icons.Rounded.EventRepeat,
                        title = "周期记账",
                        subtitle = "按日、周、月或年自动入账重复账单",
                        onClick = onOpenRecurring
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.AutoMirrored.Rounded.ReceiptLong,
                        title = "报销管理",
                        subtitle = "跟踪待报销支出，支持批量核销入账",
                        onClick = onOpenReimbursements
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.Rounded.CreditScore,
                        title = "分期管理",
                        subtitle = "管理信用卡分期期数、手续费与提前结清",
                        onClick = onOpenInstallments
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.Rounded.PieChart,
                        title = "月度预算",
                        subtitle = "当前按${formatBudgetStartDayLabel(budgetStartDay)}统计",
                        onClick = onOpenBudget
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.Rounded.DateRange,
                        title = "预算周期起始日",
                        subtitle = formatBudgetStartDayLabel(budgetStartDay),
                        onClick = { showBudgetStartDayDialog = true }
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.Rounded.Category,
                        title = "收支分类",
                        subtitle = "自定义一二级分类、图标与颜色",
                        onClick = onOpenCategories
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.Rounded.LocalOffer,
                        title = "标签管理",
                        subtitle = "创建与管理账单自定义标签",
                        onClick = onOpenTags
                    )
                }
            }

            item(key = "security_section") {
                SettingsCard(title = "提醒与安全") {
                    SettingsRow(
                        icon = Icons.Rounded.Lock,
                        title = "每日提醒与应用锁",
                        subtitle = "记账提醒、还款提醒与 PIN / 生物识别",
                        onClick = onOpenSecurityAndReminders
                    )
                }
            }

            item(key = "phase3_section") {
                SettingsCard(title = "账本与同步") {
                    SettingsRow(
                        icon = Icons.Rounded.Book,
                        title = "账本管理",
                        subtitle = "创建与切换家庭、旅行、项目等独立账本",
                        onClick = onOpenLedgers
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.Rounded.CurrencyExchange,
                        title = "多币种与汇率",
                        subtitle = "管理常用货币与自定义汇率换算",
                        onClick = onOpenCurrencies
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.Rounded.FileUpload,
                        title = "多平台账单导入",
                        subtitle = "支持微信/支付宝/Apple Card/银行 CSV、银行 PDF 与自定义模板",
                        onClick = onOpenBillImport
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.Rounded.CloudSync,
                        title = "WebDAV 云同步",
                        subtitle = "双向增量合并、坚果云/Nextcloud 与图片凭证同步",
                        onClick = onOpenWebDavSync
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.Rounded.NotificationsActive,
                        title = if (pendingAutoCaptureCount > 0) {
                            "支付通知半自动记账（$pendingAutoCaptureCount 条待确认）"
                        } else {
                            "支付通知半自动记账"
                        },
                        subtitle = "本地识别微信/支付宝付款与收款通知，一键确认入账",
                        onClick = onOpenAutoBookkeeping
                    )
                }
            }

            item(key = "theme_section") {
                SettingsCard(title = "外观主题") {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        val options = listOf(
                            ThemeMode.SYSTEM to "跟随系统",
                            ThemeMode.LIGHT to "浅色",
                            ThemeMode.DARK to "深色"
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
                    }
                }
            }

            item(key = "backup_section") {
                SettingsCard(title = "数据备份") {
                    SettingsRow(
                        icon = Icons.Rounded.TableChart,
                        title = "导出 CSV 账单",
                        subtitle = "UTF-8 BOM 格式，适用于表格分析",
                        onClick = {
                            onSuppressAutoLock()
                            csvExportLauncher.launch("saifu_bills_${LocalDate.now()}.csv")
                        }
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.Rounded.CloudUpload,
                        title = "导出 JSON 备份",
                        subtitle = "全量数据快照（Schema v${BackupSnapshot.CURRENT_SCHEMA_VERSION}）",
                        onClick = {
                            onSuppressAutoLock()
                            jsonBackupLauncher.launch("saifu_backup_${LocalDate.now()}.json")
                        }
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.Rounded.CloudDownload,
                        title = "恢复 JSON 备份",
                        subtitle = "从历史备份恢复全量数据（覆盖当前数据）",
                        onClick = {
                            onSuppressAutoLock()
                            jsonRestoreLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                        }
                    )
                }
            }

            item(key = "demo_section") {
                SettingsCard(title = "体验与重置") {
                    SettingsRow(
                        icon = Icons.Rounded.AutoAwesome,
                        title = "载入示例数据",
                        subtitle = "生成示例账单、分类、标签与分期计划",
                        onClick = { showDemoConfirm = true }
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), color = colors.cardBorder.copy(alpha = 0.7f))
                    SettingsRow(
                        icon = Icons.Rounded.DeleteSweep,
                        title = "清空账单与预算",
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
                        Text("Saifu 财簿 · v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "无广告、无开屏、离线优先的个人记账应用。",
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
