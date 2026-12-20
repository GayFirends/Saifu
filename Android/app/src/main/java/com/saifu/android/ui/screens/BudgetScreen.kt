package com.saifu.android.ui.screens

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saifu.android.ui.components.BudgetPeriodSelectorRow
import com.saifu.android.ui.components.BudgetStartDayPickerDialog
import com.saifu.android.ui.components.EmptyStateCard
import com.saifu.android.ui.components.IconBadge
import com.saifu.android.ui.components.formatBudgetPeriodDateRange
import com.saifu.android.ui.components.formatBudgetStartDayLabel
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.viewmodel.BudgetViewModel
import com.saifu.domain.model.BudgetAlertLevel
import com.saifu.domain.model.BudgetProgress
import com.saifu.domain.model.Category
import com.saifu.domain.util.MoneyFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BudgetScreen(
    viewModel: BudgetViewModel,
    onNavigateBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = LocalSaifuColors.current

    var showStartDayDialog by remember { mutableStateOf(false) }
    var showTotalBudgetDialog by remember { mutableStateOf(false) }
    var editingCategoryBudget by remember { mutableStateOf<BudgetProgress?>(null) }
    var showAddCategoryBudgetDialog by remember { mutableStateOf(false) }

    val periodRangeLabel = formatBudgetPeriodDateRange(state.budgetPeriod)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                title = {
                    BudgetPeriodSelectorRow(
                        yearMonth = state.yearMonth,
                        period = state.budgetPeriod,
                        onPrevious = viewModel::previousPeriod,
                        onNext = viewModel::nextPeriod
                    )
                },
                actions = {
                    IconButton(onClick = { showAddCategoryBudgetDialog = true }) {
                        Icon(Icons.Rounded.Add, contentDescription = "添加分类预算")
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
            item(key = "budget_cycle_config") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.cardContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showStartDayDialog = true }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DateRange,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "预算周期：${formatBudgetStartDayLabel(state.budgetStartDay)}",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "统计区间：$periodRangeLabel",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.subtleText
                            )
                        }
                        Text(
                            text = "调整",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            item(key = "total_budget") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = colors.cardContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showTotalBudgetDialog = true }
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = if (state.budgetPeriod.isCustomCycle) "周期总预算" else "月度总预算",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                if (state.totalBudgetProgress?.isInherited == true) {
                                    InheritedBadge()
                                }
                            }
                            TextButton(onClick = { showTotalBudgetDialog = true }) {
                                Text(if (state.totalBudgetProgress == null) "设置" else "修改")
                            }
                        }

                        val total = state.totalBudgetProgress
                        if (total == null) {
                            Text(
                                text = "本周期已支出 ${MoneyFormatter.formatCents(state.totalPeriodExpenseCents)}，暂未设置总预算",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.subtleText
                            )
                        } else {
                            BudgetProgressContent(
                                progress = total,
                                remainingDays = state.remainingDaysInPeriod
                            )
                        }
                    }
                }
            }

            item(key = "category_budget_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (state.budgetPeriod.isCustomCycle) "分类周期预算" else "分类月预算",
                        style = MaterialTheme.typography.titleMedium
                    )
                    TextButton(onClick = { showAddCategoryBudgetDialog = true }) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Text("新增分类预算")
                    }
                }
            }

            if (state.categoryProgresses.isEmpty()) {
                item(key = "empty_cat_budgets") {
                    EmptyStateCard(
                        title = "暂未设置分类预算",
                        subtitle = "可为餐饮、购物等高频支出分类单独设定上限与预警，并自动沿用到后续周期",
                        actionLabel = "添加分类预算",
                        onAction = { showAddCategoryBudgetDialog = true }
                    )
                }
            } else {
                items(
                    items = state.categoryProgresses,
                    key = { it.budget.categoryId ?: -1L }
                ) { progress ->
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = colors.cardContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editingCategoryBudget = progress }
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconBadge(
                                    iconKey = progress.category?.iconKey ?: "other",
                                    colorHex = progress.category?.colorHex ?: "#64748B",
                                    size = 36.dp,
                                    iconSize = 18.dp
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = progress.category?.name ?: "分类",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    if (progress.isInherited) {
                                        InheritedBadge()
                                    }
                                }
                                IconButton(onClick = { viewModel.clearBudget(progress.budget.categoryId) }) {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = "本周期起清除预算",
                                        tint = colors.subtleText
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            BudgetProgressContent(progress = progress, remainingDays = null)
                        }
                    }
                }
            }
        }
    }

    if (showStartDayDialog) {
        BudgetStartDayPickerDialog(
            currentStartDay = state.budgetStartDay,
            onDismiss = { showStartDayDialog = false },
            onConfirm = { day ->
                viewModel.setBudgetStartDay(day)
                showStartDayDialog = false
            }
        )
    }

    if (showTotalBudgetDialog) {
        val total = state.totalBudgetProgress
        SingleAmountBudgetDialog(
            title = "设置 ${state.yearMonth.year}年${state.yearMonth.monthValue}月${if (state.budgetPeriod.isCustomCycle) "周期" else ""}总预算",
            periodLabel = periodRangeLabel,
            initialCents = total?.budget?.limitCents,
            isInherited = total?.isInherited == true,
            inheritedFallbackLimitCents = total?.inheritedFallbackLimitCents,
            onDismiss = { showTotalBudgetDialog = false },
            onSave = { cents ->
                viewModel.saveBudget(null, cents)
                showTotalBudgetDialog = false
            },
            onResetToInherited = if (total != null && !total.isInherited && total.inheritedFallbackLimitCents != null) {
                {
                    viewModel.resetBudgetOverride(null)
                    showTotalBudgetDialog = false
                }
            } else {
                null
            },
            onClear = total?.let {
                {
                    viewModel.clearBudget(null)
                    showTotalBudgetDialog = false
                }
            }
        )
    }

    val editCat = editingCategoryBudget
    if (editCat != null) {
        SingleAmountBudgetDialog(
            title = "修改「${editCat.category?.name ?: "分类"}」预算",
            periodLabel = periodRangeLabel,
            initialCents = editCat.budget.limitCents,
            isInherited = editCat.isInherited,
            inheritedFallbackLimitCents = editCat.inheritedFallbackLimitCents,
            onDismiss = { editingCategoryBudget = null },
            onSave = { cents ->
                viewModel.saveBudget(editCat.budget.categoryId, cents)
                editingCategoryBudget = null
            },
            onResetToInherited = if (!editCat.isInherited && editCat.inheritedFallbackLimitCents != null) {
                {
                    viewModel.resetBudgetOverride(editCat.budget.categoryId)
                    editingCategoryBudget = null
                }
            } else {
                null
            },
            onClear = {
                viewModel.clearBudget(editCat.budget.categoryId)
                editingCategoryBudget = null
            }
        )
    }

    if (showAddCategoryBudgetDialog) {
        val existingCatIds = state.categoryProgresses.mapNotNull { it.budget.categoryId }.toSet()
        AddCategoryBudgetDialog(
            categories = state.expenseCategories,
            existingCategoryIds = existingCatIds,
            periodLabel = periodRangeLabel,
            onDismiss = { showAddCategoryBudgetDialog = false },
            onSave = { catId, cents ->
                viewModel.saveBudget(catId, cents)
                showAddCategoryBudgetDialog = false
            }
        )
    }
}

@Composable
private fun InheritedBadge() {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.secondaryContainer
    ) {
        Text(
            text = "沿用上期",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun BudgetProgressContent(
    progress: BudgetProgress,
    remainingDays: Int?
) {
    val colors = LocalSaifuColors.current
    val (statusText, statusColor) = when (progress.alertLevel) {
        BudgetAlertLevel.NORMAL -> "正常" to MaterialTheme.colorScheme.primary
        BudgetAlertLevel.WARNING -> "接近上限 (≥80%)" to colors.warning
        BudgetAlertLevel.EXCEEDED -> "已超支" to colors.expense
    }
    val pct = (progress.usageRatio * 100f).toInt()

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "预算 ${MoneyFormatter.formatCents(progress.budget.limitCents)}",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.subtleText
        )
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = statusColor.copy(alpha = 0.14f)
        ) {
            Text(
                text = "$statusText · $pct%",
                style = MaterialTheme.typography.labelMedium,
                color = statusColor,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
    }
    Spacer(modifier = Modifier.height(10.dp))
    LinearProgressIndicator(
        progress = { progress.usageRatio.coerceIn(0f, 1f) },
        modifier = Modifier
            .fillMaxWidth()
            .height(9.dp)
            .clip(RoundedCornerShape(5.dp)),
        color = statusColor,
        trackColor = MaterialTheme.colorScheme.surfaceVariant
    )
    Spacer(modifier = Modifier.height(8.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "已支出 ${MoneyFormatter.formatCents(progress.spentCents)}",
            style = MaterialTheme.typography.labelMedium,
            color = colors.subtleText
        )
        Text(
            text = if (progress.remainingCents >= 0L) {
                "剩余 ${MoneyFormatter.formatCents(progress.remainingCents)}"
            } else {
                "超支 ${MoneyFormatter.formatCents(-progress.remainingCents)}"
            },
            style = MaterialTheme.typography.labelMedium,
            color = if (progress.remainingCents >= 0L) MaterialTheme.colorScheme.onSurface else colors.expense,
            fontWeight = FontWeight.SemiBold
        )
    }

    if (remainingDays != null && remainingDays > 0) {
        Spacer(modifier = Modifier.height(6.dp))
        val dailyHint = when {
            progress.remainingCents > 0L ->
                "本周期剩余 $remainingDays 天 · 日均可用 ${MoneyFormatter.formatCents(progress.remainingCents / remainingDays)}"
            progress.remainingCents == 0L ->
                "本周期剩余 $remainingDays 天 · 预算已用完"
            else ->
                "本周期剩余 $remainingDays 天 · 已超出本周期预算"
        }
        Text(
            text = dailyHint,
            style = MaterialTheme.typography.labelSmall,
            color = colors.subtleText
        )
    }
}

@Composable
private fun SingleAmountBudgetDialog(
    title: String,
    periodLabel: String,
    initialCents: Long?,
    isInherited: Boolean,
    inheritedFallbackLimitCents: Long?,
    onDismiss: () -> Unit,
    onSave: (Long) -> Unit,
    onResetToInherited: (() -> Unit)?,
    onClear: (() -> Unit)?
) {
    val colors = LocalSaifuColors.current
    var input by remember { mutableStateOf(initialCents?.let { MoneyFormatter.formatEditableYuan(it) } ?: "") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "统计区间：$periodLabel",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.subtleText
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it; error = null },
                    label = { Text("预算上限（元）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = if (isInherited) {
                        "当前沿用上期预算；修改后将从本周期起生效并沿用至后续周期，不影响历史记录。"
                    } else {
                        "保存后将从本周期起自动沿用到后续新周期，不会改动历史周期记录。"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.subtleText
                )
                if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                }
                if (onResetToInherited != null && inheritedFallbackLimitCents != null) {
                    TextButton(onClick = onResetToInherited) {
                        Text("恢复沿用上期（${MoneyFormatter.formatCents(inheritedFallbackLimitCents)}）")
                    }
                }
                if (onClear != null) {
                    TextButton(onClick = onClear) {
                        Text("本周期起清除此预算", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cents = MoneyFormatter.parseYuanToCents(input)
                if (cents == null || cents <= 0L) {
                    error = "请输入大于 0 的有效金额"
                } else {
                    onSave(cents)
                }
            }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun AddCategoryBudgetDialog(
    categories: List<Category>,
    existingCategoryIds: Set<Long>,
    periodLabel: String,
    onDismiss: () -> Unit,
    onSave: (Long, Long) -> Unit
) {
    val colors = LocalSaifuColors.current
    var selectedCatId by remember(categories, existingCategoryIds) {
        mutableStateOf(
            categories.firstOrNull { it.id !in existingCategoryIds }?.id
                ?: categories.firstOrNull()?.id
        )
    }
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加分类预算") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "统计区间：$periodLabel",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.subtleText
                )
                Text("选择支出分类", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(categories, key = { it.id }) { cat ->
                        FilterChip(
                            selected = selectedCatId == cat.id,
                            onClick = { selectedCatId = cat.id },
                            label = { Text(cat.name) }
                        )
                    }
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it; error = null },
                    label = { Text("周期预算金额（元）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "保存后将自动沿用到后续新周期，不影响历史周期。",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.subtleText
                )
                if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val catId = selectedCatId
                val cents = MoneyFormatter.parseYuanToCents(input)
                when {
                    catId == null -> error = "请选择分类"
                    cents == null || cents <= 0L -> error = "请输入大于 0 的有效金额"
                    else -> onSave(catId, cents)
                }
            }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
