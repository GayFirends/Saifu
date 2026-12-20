package com.saifu.android.ui.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saifu.android.ui.components.EmptyStateCard
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.viewmodel.RecurringRuleDisplay
import com.saifu.android.ui.viewmodel.RecurringTransactionsViewModel
import com.saifu.domain.model.Account
import com.saifu.domain.model.Category
import com.saifu.domain.model.CategoryType
import com.saifu.domain.model.RecurrenceFrequency
import com.saifu.domain.model.RecurringRule
import com.saifu.domain.model.TransactionType
import com.saifu.domain.util.MoneyFormatter
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecurringTransactionsScreen(
    viewModel: RecurringTransactionsViewModel,
    onNavigateBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showCreateDialog by remember { mutableStateOf(false) }
    var editingRule by remember { mutableStateOf<RecurringRule?>(null) }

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
                title = { Text("周期记账", fontWeight = FontWeight.Bold) },
                actions = {
                    TextButton(onClick = viewModel::runDueRulesNow) {
                        Text("检查到期")
                    }
                    IconButton(onClick = { showCreateDialog = true }) {
                        Icon(Icons.Rounded.Add, contentDescription = "新增规则")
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
            if (state.rules.isEmpty()) {
                item(key = "empty") {
                    EmptyStateCard(
                        title = "暂无周期记账规则",
                        subtitle = "设置房租、会员订阅、每月发薪或固定转账，到期自动入账并更新账户余额",
                        actionLabel = "新增周期规则",
                        onAction = { showCreateDialog = true }
                    )
                }
            } else {
                items(state.rules, key = { it.rule.id }) { item ->
                    RecurringRuleCard(
                        item = item,
                        onToggleEnabled = { viewModel.setEnabled(item.rule.id, it) },
                        onExecuteNow = { viewModel.executeNow(item.rule.id) },
                        onEdit = { editingRule = item.rule },
                        onDelete = { viewModel.deleteRule(item.rule.id) }
                    )
                }
            }
        }
    }

    if (showCreateDialog) {
        RecurringRuleEditorDialog(
            existing = null,
            categories = state.activeCategories,
            accounts = state.activeAccounts,
            onDismiss = { showCreateDialog = false },
            onSave = { form ->
                viewModel.saveRule(
                    existing = null,
                    name = form.name,
                    type = form.type,
                    amountCents = form.amountCents,
                    categoryId = form.categoryId,
                    accountId = form.accountId,
                    toAccountId = form.toAccountId,
                    note = form.note,
                    tagIds = emptyList(),
                    frequency = form.frequency,
                    interval = form.interval,
                    dayOfMonth = form.dayOfMonth,
                    dayOfWeek = form.dayOfWeek,
                    startDateIso = form.startDateIso,
                    endDateIso = form.endDateIso,
                    isEnabled = true
                ) {
                    showCreateDialog = false
                }
            }
        )
    }

    val toEdit = editingRule
    if (toEdit != null) {
        RecurringRuleEditorDialog(
            existing = toEdit,
            categories = state.activeCategories,
            accounts = state.activeAccounts,
            onDismiss = { editingRule = null },
            onSave = { form ->
                viewModel.saveRule(
                    existing = toEdit,
                    name = form.name,
                    type = form.type,
                    amountCents = form.amountCents,
                    categoryId = form.categoryId,
                    accountId = form.accountId,
                    toAccountId = form.toAccountId,
                    note = form.note,
                    tagIds = toEdit.tagIds,
                    frequency = form.frequency,
                    interval = form.interval,
                    dayOfMonth = form.dayOfMonth,
                    dayOfWeek = form.dayOfWeek,
                    startDateIso = form.startDateIso,
                    endDateIso = form.endDateIso,
                    isEnabled = toEdit.isEnabled
                ) {
                    editingRule = null
                }
            }
        )
    }
}

@Composable
private fun RecurringRuleCard(
    item: RecurringRuleDisplay,
    onToggleEnabled: (Boolean) -> Unit,
    onExecuteNow: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = LocalSaifuColors.current
    val rule = item.rule
    val (amountText, amountColor) = when (rule.type) {
        TransactionType.EXPENSE -> "-${MoneyFormatter.formatCents(rule.amountCents)}" to colors.expense
        TransactionType.INCOME -> "+${MoneyFormatter.formatCents(rule.amountCents)}" to colors.income
        TransactionType.TRANSFER -> MoneyFormatter.formatCents(rule.amountCents) to colors.transfer
        TransactionType.REFUND -> "+${MoneyFormatter.formatCents(rule.amountCents)}" to colors.income
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = colors.cardContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(rule.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    val accountLine = if (rule.type == TransactionType.TRANSFER) {
                        "${item.accountName} → ${item.toAccountName ?: "账户"}"
                    } else {
                        "${item.categoryName} · ${item.accountName}"
                    }
                    Text(accountLine, style = MaterialTheme.typography.labelMedium, color = colors.subtleText)
                }
                Switch(checked = rule.isEnabled, onCheckedChange = onToggleEnabled)
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "${item.frequencyLabel} · 下次入账 ${rule.nextRunDateIso}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.subtleText
                    )
                    if (!rule.lastRunDateIso.isNullOrBlank()) {
                        Text(
                            text = "上次执行：${rule.lastRunDateIso}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.subtleText
                        )
                    }
                }
                Text(
                    text = amountText,
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    color = amountColor,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onExecuteNow) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(2.dp))
                    Text("立即入账")
                }
                TextButton(onClick = onEdit) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(2.dp))
                    Text("编辑")
                }
                TextButton(onClick = onDelete) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(15.dp), tint = MaterialTheme.colorScheme.error)
                    Spacer(modifier = Modifier.width(2.dp))
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

private data class RecurringFormResult(
    val name: String,
    val type: TransactionType,
    val amountCents: Long,
    val categoryId: Long?,
    val accountId: Long,
    val toAccountId: Long?,
    val note: String,
    val frequency: RecurrenceFrequency,
    val interval: Int,
    val dayOfMonth: Int?,
    val dayOfWeek: Int?,
    val startDateIso: String,
    val endDateIso: String?
)

@Composable
private fun RecurringRuleEditorDialog(
    existing: RecurringRule?,
    categories: List<Category>,
    accounts: List<Account>,
    onDismiss: () -> Unit,
    onSave: (RecurringFormResult) -> Unit
) {
    val today = remember { LocalDate.now() }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var type by remember { mutableStateOf(existing?.type ?: TransactionType.EXPENSE) }
    var amountStr by remember {
        mutableStateOf(existing?.amountCents?.let { MoneyFormatter.formatPlainYuan(it) } ?: "")
    }
    var selectedCategoryId by remember { mutableStateOf(existing?.categoryId) }
    var selectedAccountId by remember { mutableStateOf(existing?.accountId ?: accounts.firstOrNull()?.id ?: 0L) }
    var selectedToAccountId by remember {
        mutableStateOf(existing?.toAccountId ?: accounts.firstOrNull { it.id != selectedAccountId }?.id)
    }
    var frequency by remember { mutableStateOf(existing?.frequency ?: RecurrenceFrequency.MONTHLY) }
    var intervalStr by remember { mutableStateOf((existing?.interval ?: 1).toString()) }
    var dayOfMonthStr by remember { mutableStateOf((existing?.dayOfMonth ?: today.dayOfMonth).toString()) }
    var dayOfWeek by remember { mutableStateOf(existing?.dayOfWeek ?: today.dayOfWeek.value) }
    var startDateIso by remember { mutableStateOf(existing?.startDateIso ?: today.toString()) }
    var endDateIso by remember { mutableStateOf(existing?.endDateIso ?: "") }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    var error by remember { mutableStateOf<String?>(null) }

    val matchingCategories = remember(type, categories) {
        when (type) {
            TransactionType.EXPENSE -> categories.filter { it.type == CategoryType.EXPENSE }
            TransactionType.INCOME -> categories.filter { it.type == CategoryType.INCOME }
            else -> emptyList()
        }
    }
    LaunchedEffect(type, matchingCategories) {
        if (type == TransactionType.TRANSFER) {
            selectedCategoryId = null
        } else if (selectedCategoryId == null || matchingCategories.none { it.id == selectedCategoryId }) {
            selectedCategoryId = matchingCategories.firstOrNull { it.parentId == null }?.id
                ?: matchingCategories.firstOrNull()?.id
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "新增周期记账" else "编辑周期记账") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; error = null },
                    label = { Text("规则名称（如：房租 / 工资 / 会员）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                val types = listOf(
                    TransactionType.EXPENSE to "支出",
                    TransactionType.INCOME to "收入",
                    TransactionType.TRANSFER to "转账"
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    types.forEachIndexed { idx, (t, label) ->
                        SegmentedButton(
                            selected = type == t,
                            onClick = { type = t; error = null },
                            shape = SegmentedButtonDefaults.itemShape(idx, types.size),
                            icon = {}
                        ) { Text(label) }
                    }
                }

                OutlinedTextField(
                    value = amountStr,
                    onValueChange = { amountStr = it; error = null },
                    label = { Text("金额（元）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )

                if (type != TransactionType.TRANSFER) {
                    Text("分类", style = MaterialTheme.typography.labelMedium)
                    val catMap = remember(categories) { categories.associateBy { it.id } }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(matchingCategories, key = { it.id }) { cat ->
                            val label = cat.parentId?.let { catMap[it]?.name }?.let { "$it·${cat.name}" } ?: cat.name
                            FilterChip(
                                selected = selectedCategoryId == cat.id,
                                onClick = { selectedCategoryId = cat.id },
                                label = { Text(label) }
                            )
                        }
                    }
                }

                Text(if (type == TransactionType.TRANSFER) "转出账户" else "账户", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(accounts, key = { it.id }) { acc ->
                        FilterChip(
                            selected = selectedAccountId == acc.id,
                            onClick = { selectedAccountId = acc.id },
                            label = { Text(acc.name) }
                        )
                    }
                }

                if (type == TransactionType.TRANSFER) {
                    Text("转入账户", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(accounts.filter { it.id != selectedAccountId }, key = { it.id }) { acc ->
                            FilterChip(
                                selected = selectedToAccountId == acc.id,
                                onClick = { selectedToAccountId = acc.id },
                                label = { Text(acc.name) }
                            )
                        }
                    }
                }

                Text("重复频率", style = MaterialTheme.typography.labelMedium)
                val freqs = listOf(
                    RecurrenceFrequency.MONTHLY to "每月",
                    RecurrenceFrequency.WEEKLY to "每周",
                    RecurrenceFrequency.DAILY to "每天",
                    RecurrenceFrequency.WORKDAYS to "工作日",
                    RecurrenceFrequency.YEARLY to "每年"
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(freqs) { (f, label) ->
                        FilterChip(
                            selected = frequency == f,
                            onClick = { frequency = f },
                            label = { Text(label) }
                        )
                    }
                }

                if (frequency == RecurrenceFrequency.MONTHLY || frequency == RecurrenceFrequency.YEARLY) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = dayOfMonthStr,
                            onValueChange = { dayOfMonthStr = it.filter(Char::isDigit).take(2) },
                            label = { Text("执行日(1-31)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = intervalStr,
                            onValueChange = { intervalStr = it.filter(Char::isDigit).take(2) },
                            label = { Text("间隔周期") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else if (frequency == RecurrenceFrequency.WEEKLY) {
                    val dows = listOf(1 to "一", 2 to "二", 3 to "三", 4 to "四", 5 to "五", 6 to "六", 7 to "日")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(dows) { (d, label) ->
                            FilterChip(
                                selected = dayOfWeek == d,
                                onClick = { dayOfWeek = d },
                                label = { Text("周$label") }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = startDateIso,
                    onValueChange = { startDateIso = it; error = null },
                    label = { Text("开始日期 (YYYY-MM-DD)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = endDateIso,
                    onValueChange = { endDateIso = it; error = null },
                    label = { Text("结束日期（可选，YYYY-MM-DD）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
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
                val cents = MoneyFormatter.parseYuanToCents(amountStr)
                val parsedStart = runCatching { LocalDate.parse(startDateIso.trim()) }.getOrNull()
                val parsedEnd = endDateIso.trim().takeIf { it.isNotEmpty() }?.let {
                    runCatching { LocalDate.parse(it) }.getOrNull()
                }
                when {
                    name.isBlank() -> error = "请输入规则名称"
                    cents == null || cents <= 0L -> error = "请输入大于 0 的有效金额"
                    selectedAccountId <= 0L -> error = "请选择账户"
                    type != TransactionType.TRANSFER && selectedCategoryId == null -> error = "请选择分类"
                    type == TransactionType.TRANSFER && (selectedToAccountId == null || selectedToAccountId == selectedAccountId) ->
                        error = "请选择不同的转入账户"
                    parsedStart == null -> error = "开始日期格式应为 YYYY-MM-DD"
                    endDateIso.isNotBlank() && parsedEnd == null -> error = "结束日期格式应为 YYYY-MM-DD"
                    parsedEnd != null && parsedEnd.isBefore(parsedStart) -> error = "结束日期不能早于开始日期"
                    else -> onSave(
                        RecurringFormResult(
                            name = name.trim(),
                            type = type,
                            amountCents = cents,
                            categoryId = selectedCategoryId,
                            accountId = selectedAccountId,
                            toAccountId = selectedToAccountId,
                            note = note.trim(),
                            frequency = frequency,
                            interval = (intervalStr.toIntOrNull() ?: 1).coerceAtLeast(1),
                            dayOfMonth = if (frequency == RecurrenceFrequency.MONTHLY || frequency == RecurrenceFrequency.YEARLY) {
                                (dayOfMonthStr.toIntOrNull() ?: parsedStart.dayOfMonth).coerceIn(1, 31)
                            } else null,
                            dayOfWeek = if (frequency == RecurrenceFrequency.WEEKLY) dayOfWeek else null,
                            startDateIso = parsedStart.toString(),
                            endDateIso = parsedEnd?.toString()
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
