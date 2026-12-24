package com.saifu.android.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saifu.android.ui.components.EmptyStateCard
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.viewmodel.InstallmentPlanDisplay
import com.saifu.android.ui.viewmodel.InstallmentsViewModel
import com.saifu.domain.model.Account
import com.saifu.domain.model.Category
import com.saifu.domain.model.InstallmentPlan
import com.saifu.domain.model.InstallmentStatus
import com.saifu.domain.util.CurrencyConverter
import com.saifu.domain.util.MoneyFormatter
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InstallmentsScreen(
    viewModel: InstallmentsViewModel,
    onNavigateBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showCreateDialog by remember { mutableStateOf(false) }
    var editingPlan by remember { mutableStateOf<InstallmentPlan?>(null) }
    var settleTarget by remember { mutableStateOf<InstallmentPlanDisplay?>(null) }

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
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                title = { Text("信用卡分期管理", fontWeight = FontWeight.Bold) },
                actions = {
                    TextButton(onClick = viewModel::runDueInstallmentsNow) {
                        Text("检查到期")
                    }
                    IconButton(onClick = { showCreateDialog = true }) {
                        Icon(Icons.Rounded.Add, contentDescription = "新增分期")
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "summary") {
                val gradient = Brush.linearGradient(listOf(Color(0xFF312E81), Color(0xFF6366F1)))
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.Transparent,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .background(gradient)
                            .padding(18.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column {
                                Text("待还分期总额（含手续费）", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.8f))
                                Text(
                                    MoneyFormatter.formatCents(state.summary.remainingTotalWithFeesCents),
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text("剩余本金", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.75f))
                                    Text(
                                        MoneyFormatter.formatCents(state.summary.remainingPrincipalCents),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = Color.White
                                    )
                                }
                                Column {
                                    Text("进行中", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.75f))
                                    Text(
                                        "${state.summary.activePlanCount} 个",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = Color.White
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text("下期应还合计", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.75f))
                                    Text(
                                        MoneyFormatter.formatCents(state.summary.nextPeriodTotalCents),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = Color(0xFFFDE68A)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (state.plans.isEmpty()) {
                item(key = "empty") {
                    EmptyStateCard(
                        title = "暂无分期计划",
                        subtitle = "添加数码、家电或大额消费分期，按期自动入账，精确分摊本金与手续费",
                        actionLabel = "新增分期计划",
                        onAction = { showCreateDialog = true }
                    )
                }
            } else {
                items(state.plans, key = { it.plan.id }) { display ->
                    InstallmentPlanCard(
                        item = display,
                        onPostNext = { viewModel.postNextPeriod(display.plan.id) },
                        onSettleEarly = { settleTarget = display },
                        onEdit = { editingPlan = display.plan },
                        onCancel = { viewModel.cancelPlan(display.plan.id) },
                        onDelete = { viewModel.deletePlan(display.plan.id) }
                    )
                }
            }
        }
    }

    if (showCreateDialog) {
        InstallmentEditorDialog(
            existing = null,
            accounts = state.activeAccounts,
            categories = state.expenseCategories,
            onDismiss = { showCreateDialog = false },
            onSave = { form ->
                viewModel.savePlan(
                    existing = null,
                    name = form.name,
                    accountId = form.accountId,
                    categoryId = form.categoryId,
                    totalPrincipalCents = form.totalPrincipalCents,
                    totalPeriods = form.totalPeriods,
                    feePerPeriodCents = form.feePerPeriodCents,
                    startDateIso = form.startDateIso,
                    autoPost = form.autoPost,
                    note = form.note
                ) {
                    showCreateDialog = false
                }
            }
        )
    }

    val toEdit = editingPlan
    if (toEdit != null) {
        InstallmentEditorDialog(
            existing = toEdit,
            accounts = state.activeAccounts,
            categories = state.expenseCategories,
            onDismiss = { editingPlan = null },
            onSave = { form ->
                viewModel.savePlan(
                    existing = toEdit,
                    name = form.name,
                    accountId = form.accountId,
                    categoryId = form.categoryId,
                    totalPrincipalCents = form.totalPrincipalCents,
                    totalPeriods = form.totalPeriods,
                    feePerPeriodCents = form.feePerPeriodCents,
                    startDateIso = form.startDateIso,
                    autoPost = form.autoPost,
                    note = form.note
                ) {
                    editingPlan = null
                }
            }
        )
    }

    val settle = settleTarget
    if (settle != null) {
        AlertDialog(
            onDismissRequest = { settleTarget = null },
            title = { Text("确认提前结清分期？") },
            text = {
                Text(
                    "将一次性按剩余本金 ${MoneyFormatter.formatCents(settle.remainingPrincipalCents)} 在「${settle.accountName}」入账 1 笔支出，并标记「${settle.plan.name}」为已结清（免收后续未产生手续费）。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.settleEarly(settle.plan.id)
                    settleTarget = null
                }) { Text("确认提前结清") }
            },
            dismissButton = {
                TextButton(onClick = { settleTarget = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun InstallmentPlanCard(
    item: InstallmentPlanDisplay,
    onPostNext: () -> Unit,
    onSettleEarly: () -> Unit,
    onEdit: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = LocalSaifuColors.current
    val plan = item.plan
    val (statusLabel, statusColor) = when (plan.status) {
        InstallmentStatus.ACTIVE -> "进行中" to MaterialTheme.colorScheme.primary
        InstallmentStatus.COMPLETED -> "已结清" to colors.income
        InstallmentStatus.CANCELLED -> "已取消" to colors.subtleText
    }
    val progressRatio = if (plan.totalPeriods > 0) {
        (plan.completedPeriods.toFloat() / plan.totalPeriods.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = colors.cardContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(plan.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "${item.accountName} · ${item.categoryName}${if (plan.autoPost) " · 自动入账" else " · 手动入账"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.subtleText
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = statusColor.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "已还 ${plan.completedPeriods} / ${plan.totalPeriods} 期",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    "总本金 ${CurrencyConverter.formatCents(plan.totalPrincipalCents, item.currencyCode)}" +
                        if (plan.feePerPeriodCents > 0L) " · 费 ${CurrencyConverter.formatCents(plan.feePerPeriodCents, item.currencyCode)}/期" else " · 免息",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.subtleText
                )
            }

            LinearProgressIndicator(
                progress = { progressRatio },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = statusColor,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )

            if (plan.status == InstallmentStatus.ACTIVE && item.nextPeriodNumber != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "下期(第${item.nextPeriodNumber}期)：${plan.nextDueDateIso}",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.subtleText
                    )
                    Text(
                        text = "本期应还 ${CurrencyConverter.formatCents(item.nextPeriodTotalCents, item.currencyCode)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.expense,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                if (plan.status == InstallmentStatus.ACTIVE && item.nextPeriodNumber != null) {
                    TextButton(onClick = onPostNext) {
                        Text("入账第${item.nextPeriodNumber}期")
                    }
                    TextButton(onClick = onSettleEarly) {
                        Text("提前结清")
                    }
                    TextButton(onClick = onEdit) {
                        Text("编辑")
                    }
                    TextButton(onClick = onCancel) {
                        Text("取消", color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    TextButton(onClick = onDelete) {
                        Text("删除记录", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

private data class InstallmentFormResult(
    val name: String,
    val accountId: Long,
    val categoryId: Long,
    val totalPrincipalCents: Long,
    val totalPeriods: Int,
    val feePerPeriodCents: Long,
    val startDateIso: String,
    val autoPost: Boolean,
    val note: String
)

@Composable
private fun InstallmentEditorDialog(
    existing: InstallmentPlan?,
    accounts: List<Account>,
    categories: List<Category>,
    onDismiss: () -> Unit,
    onSave: (InstallmentFormResult) -> Unit
) {
    val today = remember { LocalDate.now() }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var accountId by remember { mutableStateOf(existing?.accountId ?: accounts.firstOrNull()?.id ?: 0L) }
    var categoryId by remember {
        mutableStateOf(
            existing?.categoryId
                ?: categories.firstOrNull { it.parentId == null }?.id
                ?: categories.firstOrNull()?.id ?: 0L
        )
    }
    var principalStr by remember {
        mutableStateOf(existing?.totalPrincipalCents?.let { MoneyFormatter.formatPlainYuan(it) } ?: "")
    }
    var periodsStr by remember { mutableStateOf((existing?.totalPeriods ?: 12).toString()) }
    var feeStr by remember {
        mutableStateOf(existing?.feePerPeriodCents?.let { MoneyFormatter.formatPlainYuan(it) } ?: "0")
    }
    var startDateIso by remember { mutableStateOf(existing?.startDateIso ?: today.toString()) }
    var autoPost by remember { mutableStateOf(existing?.autoPost ?: true) }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "新增分期计划" else "编辑分期计划") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; error = null },
                    label = { Text("分期名称（如：笔记本 12 期免息）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = principalStr,
                    onValueChange = { principalStr = it; error = null },
                    label = { Text("分期总本金（元）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = periodsStr,
                        onValueChange = { periodsStr = it.filter(Char::isDigit).take(3); error = null },
                        label = { Text("总期数(2-120)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = feeStr,
                        onValueChange = { feeStr = it; error = null },
                        label = { Text("每期手续费(元)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf(3, 6, 12, 18, 24)) { p ->
                        FilterChip(
                            selected = periodsStr == p.toString(),
                            onClick = { periodsStr = p.toString() },
                            label = { Text("${p}期") }
                        )
                    }
                }

                Text("扣款账户（优先选择信用卡）", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(accounts, key = { it.id }) { acc ->
                        FilterChip(
                            selected = accountId == acc.id,
                            onClick = { accountId = acc.id },
                            label = { Text(acc.name) }
                        )
                    }
                }

                Text("支出分类", style = MaterialTheme.typography.labelMedium)
                val catMap = remember(categories) { categories.associateBy { it.id } }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(categories, key = { it.id }) { cat ->
                        val label = cat.parentId?.let { catMap[it]?.name }?.let { "$it·${cat.name}" } ?: cat.name
                        FilterChip(
                            selected = categoryId == cat.id,
                            onClick = { categoryId = cat.id },
                            label = { Text(label) }
                        )
                    }
                }

                OutlinedTextField(
                    value = startDateIso,
                    onValueChange = { startDateIso = it; error = null },
                    label = { Text("首期账单日 (YYYY-MM-DD)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("到期自动入账", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = autoPost, onCheckedChange = { autoPost = it })
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val principal = MoneyFormatter.parseYuanToCents(principalStr)
                val periods = periodsStr.toIntOrNull()
                val fee = MoneyFormatter.parseYuanToCents(feeStr.ifBlank { "0" })
                val start = runCatching { LocalDate.parse(startDateIso.trim()) }.getOrNull()
                when {
                    name.isBlank() -> error = "请输入分期名称"
                    principal == null || principal <= 0L -> error = "分期总本金须大于 0"
                    periods == null || periods !in 2..120 -> error = "分期期数须在 2 至 120 期之间"
                    fee == null || fee < 0L -> error = "手续费格式无效"
                    accountId <= 0L -> error = "请选择账户"
                    categoryId <= 0L -> error = "请选择支出分类"
                    start == null -> error = "首期日期格式应为 YYYY-MM-DD"
                    else -> onSave(
                        InstallmentFormResult(
                            name = name.trim(),
                            accountId = accountId,
                            categoryId = categoryId,
                            totalPrincipalCents = principal,
                            totalPeriods = periods,
                            feePerPeriodCents = fee,
                            startDateIso = start.toString(),
                            autoPost = autoPost,
                            note = note.trim()
                        )
                    )
                }
            }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
