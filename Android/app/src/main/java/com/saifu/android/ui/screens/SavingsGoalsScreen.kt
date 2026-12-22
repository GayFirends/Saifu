package com.saifu.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saifu.android.ui.components.IconBadge
import com.saifu.android.ui.components.IconRegistry
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.theme.SaifuI18n
import com.saifu.android.ui.theme.parseHexColor
import com.saifu.android.ui.viewmodel.SavingsGoalsViewModel
import com.saifu.domain.model.Account
import com.saifu.domain.model.CurrencyRate
import com.saifu.domain.model.SavingsContribution
import com.saifu.domain.model.SavingsGoal
import com.saifu.domain.model.SavingsGoalProgress
import com.saifu.domain.model.SavingsGoalStatus
import com.saifu.domain.model.SavingsGoalsSummary
import com.saifu.domain.util.CurrencyConverter
import com.saifu.domain.util.MoneyFormatter
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

private val CONTRIB_DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

private val GOAL_ICON_OPTIONS = listOf(
    "savings" to "储蓄",
    "travel" to "旅行",
    "housing" to "住房",
    "shopping" to "心愿",
    "education" to "学习",
    "investment" to "理财",
    "gift" to "礼物",
    "phone" to "数码"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavingsGoalsScreen(
    viewModel: SavingsGoalsViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = LocalSaifuColors.current
    val strings = SaifuI18n.strings
    val snackbarHostState = remember { SnackbarHostState() }

    var showCreateDialog by remember { mutableStateOf(false) }
    var editingGoal by remember { mutableStateOf<SavingsGoal?>(null) }
    var contributionTarget by remember { mutableStateOf<Pair<SavingsGoalProgress, Boolean>?>(null) }
    var historyGoal by remember { mutableStateOf<SavingsGoalProgress?>(null) }
    var deletingGoal by remember { mutableStateOf<SavingsGoal?>(null) }

    val rateMap = remember(state.currencies) { state.currencies.associateBy { it.currencyCode } }

    LaunchedEffect(state.message) {
        state.message?.let { msg ->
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
                title = { Text(strings.savingsGoalsTitle, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreateDialog = true }) {
                Icon(Icons.Rounded.Add, contentDescription = strings.add)
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "summary_hero") {
                SavingsSummaryHeroCard(
                    summary = state.summary,
                    symbol = CurrencyConverter.symbolFor(state.baseCurrencyCode, rateMap)
                )
            }

            if (state.activeGoals.isEmpty() && state.completedGoals.isEmpty() && state.archivedGoals.isEmpty()) {
                item(key = "empty_state") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = colors.cardContainer,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Savings,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp)
                            )
                            Text("还没有存钱目标", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "点击右下角按钮创建心愿单、应急备用金或旅行基金，支持绑定储蓄账户实时追踪或手动定投。",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.subtleText
                            )
                        }
                    }
                }
            }

            if (state.activeGoals.isNotEmpty()) {
                item(key = "active_header") {
                    Text(
                        text = "进行中 (${state.activeGoals.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.subtleText,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                items(state.activeGoals, key = { it.goal.id }) { progress ->
                    val symbol = CurrencyConverter.symbolFor(progress.goal.currencyCode, rateMap)
                    val contributions = state.contributionsByGoalId[progress.goal.id].orEmpty()
                    SavingsGoalCard(
                        progress = progress,
                        currencySymbol = symbol,
                        contributionCount = contributions.size,
                        onDeposit = { contributionTarget = progress to true },
                        onWithdraw = { contributionTarget = progress to false },
                        onOpenHistory = { historyGoal = progress },
                        onEdit = { editingGoal = progress.goal },
                        onMarkCompleted = { viewModel.setGoalStatus(progress.goal, SavingsGoalStatus.COMPLETED) },
                        onArchive = { viewModel.setGoalStatus(progress.goal, SavingsGoalStatus.ARCHIVED) }
                    )
                }
            }

            if (state.completedGoals.isNotEmpty()) {
                item(key = "completed_header") {
                    Text(
                        text = "已达成 (${state.completedGoals.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.income,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                items(state.completedGoals, key = { it.goal.id }) { progress ->
                    val symbol = CurrencyConverter.symbolFor(progress.goal.currencyCode, rateMap)
                    val contributions = state.contributionsByGoalId[progress.goal.id].orEmpty()
                    SavingsGoalCard(
                        progress = progress,
                        currencySymbol = symbol,
                        contributionCount = contributions.size,
                        onDeposit = { contributionTarget = progress to true },
                        onWithdraw = { contributionTarget = progress to false },
                        onOpenHistory = { historyGoal = progress },
                        onEdit = { editingGoal = progress.goal },
                        onMarkCompleted = null,
                        onArchive = { viewModel.setGoalStatus(progress.goal, SavingsGoalStatus.ARCHIVED) }
                    )
                }
            }

            if (state.archivedGoals.isNotEmpty()) {
                item(key = "archived_header") {
                    Text(
                        text = "已归档 (${state.archivedGoals.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.subtleText,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                items(state.archivedGoals, key = { it.goal.id }) { progress ->
                    val symbol = CurrencyConverter.symbolFor(progress.goal.currencyCode, rateMap)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = colors.cardContainer,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconBadge(iconKey = progress.goal.iconKey, colorHex = "#64748B", size = 38.dp, iconSize = 18.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(progress.goal.name, style = MaterialTheme.typography.bodyLarge, color = colors.subtleText)
                                Text(
                                    "${formatCurrencyCents(progress.effectiveSavedCents, symbol)} / ${formatCurrencyCents(progress.goal.targetAmountCents, symbol)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.subtleText
                                )
                            }
                            IconButton(onClick = { viewModel.setGoalStatus(progress.goal, SavingsGoalStatus.ACTIVE) }) {
                                Icon(Icons.Rounded.Unarchive, contentDescription = "恢复")
                            }
                            IconButton(onClick = { deletingGoal = progress.goal }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        SavingsGoalEditorDialog(
            initial = null,
            accounts = state.accounts,
            currencies = state.currencies,
            defaultCurrencyCode = state.baseCurrencyCode,
            onDismiss = { showCreateDialog = false },
            onDelete = null,
            onConfirm = { form ->
                viewModel.saveGoal(
                    existing = null,
                    name = form.name,
                    iconKey = form.iconKey,
                    colorHex = form.colorHex,
                    targetAmountCents = form.targetAmountCents,
                    initialSavedCents = form.initialSavedCents,
                    currencyCode = form.currencyCode,
                    linkedAccountId = form.linkedAccountId,
                    targetDateIso = form.targetDateIso,
                    monthlyPlanCents = form.monthlyPlanCents,
                    note = form.note
                ) { showCreateDialog = false }
            }
        )
    }

    editingGoal?.let { existing ->
        SavingsGoalEditorDialog(
            initial = existing,
            accounts = state.accounts,
            currencies = state.currencies,
            defaultCurrencyCode = existing.currencyCode,
            onDismiss = { editingGoal = null },
            onDelete = {
                editingGoal = null
                deletingGoal = existing
            },
            onConfirm = { form ->
                viewModel.saveGoal(
                    existing = existing,
                    name = form.name,
                    iconKey = form.iconKey,
                    colorHex = form.colorHex,
                    targetAmountCents = form.targetAmountCents,
                    initialSavedCents = form.initialSavedCents,
                    currencyCode = form.currencyCode,
                    linkedAccountId = form.linkedAccountId,
                    targetDateIso = form.targetDateIso,
                    monthlyPlanCents = form.monthlyPlanCents,
                    note = form.note
                ) { editingGoal = null }
            }
        )
    }

    contributionTarget?.let { (progress, isDeposit) ->
        ContributionDialog(
            goal = progress.goal,
            isDeposit = isDeposit,
            symbol = CurrencyConverter.symbolFor(progress.goal.currencyCode, rateMap),
            onDismiss = { contributionTarget = null },
            onConfirm = { cents, note ->
                val signedCents = if (isDeposit) cents else -cents
                viewModel.recordContribution(progress.goal.id, signedCents, note) {
                    contributionTarget = null
                }
            }
        )
    }

    historyGoal?.let { target ->
        val contributions = state.contributionsByGoalId[target.goal.id].orEmpty()
        val symbol = CurrencyConverter.symbolFor(target.goal.currencyCode, rateMap)
        ModalBottomSheet(onDismissRequest = { historyGoal = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "${target.goal.name} · 存钱流水 (${contributions.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                if (contributions.isEmpty()) {
                    Text(
                        text = if (target.isLinkedToAccount) {
                            "该目标已绑定账户「${target.linkedAccountName ?: ""}」，进度随账户余额自动更新。"
                        } else {
                            "暂无存取记录，点击卡片中的「存入」即可记录第一笔。"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.subtleText
                    )
                } else {
                    contributions.take(25).forEach { item ->
                        ContributionRow(
                            item = item,
                            symbol = symbol,
                            onDelete = { viewModel.deleteContribution(item.id) }
                        )
                        HorizontalDivider(color = colors.cardBorder.copy(alpha = 0.5f))
                    }
                }
            }
        }
    }

    deletingGoal?.let { goal ->
        AlertDialog(
            onDismissRequest = { deletingGoal = null },
            title = { Text("删除存钱目标？") },
            text = { Text("将永久删除「${goal.name}」及其存取进度记录，不会影响普通账单流水。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteGoal(goal.id)
                    deletingGoal = null
                }) {
                    Text("确认删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingGoal = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun SavingsSummaryHeroCard(
    summary: SavingsGoalsSummary,
    symbol: String
) {
    val colors = LocalSaifuColors.current
    val pct = (summary.overallProgressRatio.coerceIn(0f, 1f) * 100f).roundToInt()
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = colors.heroContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("累计已存（${summary.baseCurrencyCode}）", style = MaterialTheme.typography.labelMedium, color = colors.heroSubtle)
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color.White.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = "总进度 $pct%",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.heroOnContainer,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            Text(
                text = formatCurrencyCents(summary.totalSavedCents, symbol),
                style = MaterialTheme.typography.displaySmall,
                color = colors.heroOnContainer
            )
            LinearProgressIndicator(
                progress = { summary.overallProgressRatio.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = Color(0xFF6EE7B7),
                trackColor = Color.White.copy(alpha = 0.18f)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "总目标 ${formatCurrencyCents(summary.totalTargetCents, symbol)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.heroSubtle
                )
                Text(
                    text = "进行中 ${summary.activeGoalCount} · 已达成 ${summary.completedGoalCount}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.heroSubtle
                )
            }
        }
    }
}

@Composable
private fun SavingsGoalCard(
    progress: SavingsGoalProgress,
    currencySymbol: String,
    contributionCount: Int,
    onDeposit: () -> Unit,
    onWithdraw: () -> Unit,
    onOpenHistory: () -> Unit,
    onEdit: () -> Unit,
    onMarkCompleted: (() -> Unit)?,
    onArchive: () -> Unit
) {
    val colors = LocalSaifuColors.current
    val strings = SaifuI18n.strings
    val goal = progress.goal
    val accent = parseHexColor(goal.colorHex)
    val pct = (progress.progressRatio.coerceIn(0f, 1f) * 100f).roundToInt()

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = colors.cardContainer,
        border = BorderStroke(1.dp, colors.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconBadge(iconKey = goal.iconKey, colorHex = goal.colorHex, size = 42.dp, iconSize = 20.dp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(goal.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        if (progress.remainingCents == 0L || goal.status == SavingsGoalStatus.COMPLETED) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "已达成",
                                tint = colors.income,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    val subtitle = buildList {
                        if (progress.isLinkedToAccount) {
                            add("绑定账户：${progress.linkedAccountName ?: "已绑定"}")
                        } else {
                            add("手动储蓄")
                        }
                        goal.targetDateIso?.let { date ->
                            val dLeft = progress.daysRemaining
                            add(if (dLeft != null && dLeft >= 0) "目标 $date（剩 ${dLeft} 天）" else "目标 $date")
                        }
                    }.joinToString(" · ")
                    Text(subtitle, style = MaterialTheme.typography.labelSmall, color = colors.subtleText)
                }
                IconButton(onClick = onOpenHistory) {
                    Icon(Icons.Rounded.History, contentDescription = "历史记录")
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Rounded.Edit, contentDescription = "编辑目标")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column {
                    Text(
                        text = formatCurrencyCents(progress.effectiveSavedCents, currencySymbol),
                        style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        color = accent
                    )
                    Text(
                        text = "目标 ${formatCurrencyCents(goal.targetAmountCents, currencySymbol)} · 差额 ${formatCurrencyCents(progress.remainingCents, currencySymbol)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.subtleText
                    )
                }
                Text(
                    text = "$pct%",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = accent
                )
            }

            LinearProgressIndicator(
                progress = { progress.progressRatio.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = accent,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )

            // Forecast & monthly pace badges
            val insights = buildList {
                progress.requiredMonthlyCents?.takeIf { it > 0L }?.let { req ->
                    add("按期达成需月存 ${formatCurrencyCents(req, currencySymbol)}")
                }
                progress.estimatedCompletionDateIso?.let { eta ->
                    add("按当前节奏预计 $eta 达成")
                }
                if (goal.monthlyPlanCents > 0L) {
                    add("计划月定投 ${formatCurrencyCents(goal.monthlyPlanCents, currencySymbol)}")
                }
            }
            if (insights.isNotEmpty()) {
                Text(
                    text = insights.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (progress.isOnTrack) colors.subtleText else Color(0xFFD97706)
                )
            }

            if (goal.note.isNotBlank()) {
                Text(goal.note, style = MaterialTheme.typography.bodySmall, color = colors.subtleText)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!progress.isLinkedToAccount) {
                    FilledTonalButton(
                        onClick = onDeposit,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(strings.deposit)
                    }
                    OutlinedButton(
                        onClick = onWithdraw,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.Remove, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(strings.withdraw)
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.weight(1f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.AccountBalance, contentDescription = null, modifier = Modifier.size(15.dp))
                            Text(
                                text = "已随账户余额实时联动",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
                if (onMarkCompleted != null && progress.remainingCents > 0L) {
                    IconButton(onClick = onMarkCompleted) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = "标记达成", tint = colors.income)
                    }
                }
                IconButton(onClick = onArchive) {
                    Icon(Icons.Rounded.Archive, contentDescription = "归档", tint = colors.subtleText)
                }
            }

            if (contributionCount > 0) {
                Text(
                    text = "已记录 $contributionCount 笔存取，点击右上角历史图标查看或撤销",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.subtleText
                )
            }
        }
    }
}

@Composable
private fun ContributionRow(
    item: SavingsContribution,
    symbol: String,
    onDelete: () -> Unit
) {
    val colors = LocalSaifuColors.current
    val isDeposit = item.amountCents >= 0L
    val dateLabel = Instant.ofEpochMilli(item.occurredAtEpochMs)
        .atZone(ZoneId.systemDefault())
        .format(CONTRIB_DATE_FMT)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = (if (isDeposit) "+" else "-") + formatCurrencyCents(abs(item.amountCents), symbol),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (isDeposit) colors.income else colors.expense
            )
            Text(
                text = if (item.note.isNotBlank()) "$dateLabel · ${item.note}" else dateLabel,
                style = MaterialTheme.typography.labelSmall,
                color = colors.subtleText
            )
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除记录", tint = MaterialTheme.colorScheme.error)
        }
    }
}

private data class SavingsGoalForm(
    val name: String,
    val iconKey: String,
    val colorHex: String,
    val targetAmountCents: Long,
    val initialSavedCents: Long,
    val currencyCode: String,
    val linkedAccountId: Long?,
    val targetDateIso: String?,
    val monthlyPlanCents: Long,
    val note: String
)

@Composable
private fun SavingsGoalEditorDialog(
    initial: SavingsGoal?,
    accounts: List<Account>,
    currencies: List<CurrencyRate>,
    defaultCurrencyCode: String,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)?,
    onConfirm: (SavingsGoalForm) -> Unit
) {
    var name by remember(initial) { mutableStateOf(initial?.name ?: "") }
    var targetStr by remember(initial) {
        mutableStateOf(initial?.let { MoneyFormatter.formatPlainYuan(it.targetAmountCents) } ?: "")
    }
    var savedStr by remember(initial) {
        mutableStateOf(initial?.let { MoneyFormatter.formatPlainYuan(it.savedAmountCents) } ?: "0")
    }
    var monthlyPlanStr by remember(initial) {
        mutableStateOf(initial?.takeIf { it.monthlyPlanCents > 0L }?.let { MoneyFormatter.formatPlainYuan(it.monthlyPlanCents) } ?: "")
    }
    var targetDateIso by remember(initial) { mutableStateOf(initial?.targetDateIso ?: "") }
    var currencyCode by remember(initial) { mutableStateOf(initial?.currencyCode ?: defaultCurrencyCode) }
    var linkedAccountId by remember(initial) { mutableStateOf(initial?.linkedAccountId) }
    var iconKey by remember(initial) { mutableStateOf(initial?.iconKey ?: "savings") }
    var colorHex by remember(initial) { mutableStateOf(initial?.colorHex ?: "#0F766E") }
    var note by remember(initial) { mutableStateOf(initial?.note ?: "") }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新建存钱目标" else "编辑存钱目标") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; errorText = null },
                    label = { Text("目标名称（如：日本关西旅行、6个月应急金）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = targetStr,
                    onValueChange = { targetStr = it; errorText = null },
                    label = { Text("目标金额") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )

                Text("币种", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(currencies.take(8), key = { it.currencyCode }) { rate ->
                        FilterChip(
                            selected = currencyCode == rate.currencyCode,
                            onClick = { currencyCode = rate.currencyCode },
                            label = { Text(rate.currencyCode) }
                        )
                    }
                }

                Text("追踪方式（可选绑定储蓄账户）", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item(key = "manual_mode") {
                        FilterChip(
                            selected = linkedAccountId == null,
                            onClick = { linkedAccountId = null },
                            label = { Text("手动存取") }
                        )
                    }
                    items(accounts, key = { it.id }) { acc ->
                        FilterChip(
                            selected = linkedAccountId == acc.id,
                            onClick = { linkedAccountId = acc.id },
                            label = { Text(acc.name) }
                        )
                    }
                }

                if (linkedAccountId == null) {
                    OutlinedTextField(
                        value = savedStr,
                        onValueChange = { savedStr = it; errorText = null },
                        label = { Text("当前已存金额（可选）") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                OutlinedTextField(
                    value = monthlyPlanStr,
                    onValueChange = { monthlyPlanStr = it; errorText = null },
                    label = { Text("每月计划定投金额（用于预测达成日，可选）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = targetDateIso,
                    onValueChange = { targetDateIso = it; errorText = null },
                    label = { Text("目标截止日期（YYYY-MM-DD，可选）") },
                    placeholder = { Text("2026-12-31") },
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

                Text("图标", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(GOAL_ICON_OPTIONS, key = { it.first }) { (key, _) ->
                        IconBadge(
                            iconKey = key,
                            colorHex = colorHex,
                            size = 36.dp,
                            iconSize = 18.dp,
                            filled = iconKey == key,
                            modifier = Modifier.clickable { iconKey = key }
                        )
                    }
                }

                Text("颜色", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(IconRegistry.colorHexPalette, key = { it }) { hex ->
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(parseHexColor(hex))
                                .then(
                                    if (colorHex.equals(hex, ignoreCase = true)) {
                                        Modifier.border(2.5.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    } else {
                                        Modifier
                                    }
                                )
                                .clickable { colorHex = hex }
                        )
                    }
                }

                if (errorText != null) {
                    Text(errorText!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                }

                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("删除此目标", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val targetCents = MoneyFormatter.parseYuanToCents(targetStr)
                val savedCents = if (linkedAccountId == null && savedStr.isNotBlank()) {
                    MoneyFormatter.parseYuanToCents(savedStr)
                } else {
                    0L
                }
                val monthlyCents = if (monthlyPlanStr.isNotBlank()) {
                    MoneyFormatter.parseYuanToCents(monthlyPlanStr)
                } else {
                    0L
                }
                val trimmedDate = targetDateIso.trim().takeIf { it.isNotEmpty() }
                when {
                    name.isBlank() -> errorText = "请输入目标名称"
                    targetCents == null || targetCents <= 0L -> errorText = "目标金额必须大于 0"
                    savedCents == null || savedCents < 0L -> errorText = "已存金额格式无效"
                    monthlyCents == null || monthlyCents < 0L -> errorText = "每月定投金额格式无效"
                    trimmedDate != null && runCatching { java.time.LocalDate.parse(trimmedDate) }.isFailure ->
                        errorText = "目标日期请使用 YYYY-MM-DD 格式"
                    else -> onConfirm(
                        SavingsGoalForm(
                            name = name.trim(),
                            iconKey = iconKey,
                            colorHex = colorHex,
                            targetAmountCents = targetCents,
                            initialSavedCents = savedCents,
                            currencyCode = currencyCode,
                            linkedAccountId = linkedAccountId,
                            targetDateIso = trimmedDate,
                            monthlyPlanCents = monthlyCents,
                            note = note.trim()
                        )
                    )
                }
            }) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun ContributionDialog(
    goal: SavingsGoal,
    isDeposit: Boolean,
    symbol: String,
    onDismiss: () -> Unit,
    onConfirm: (amountCents: Long, note: String) -> Unit
) {
    var amountStr by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isDeposit) "存入「${goal.name}」" else "从「${goal.name}」取出") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = amountStr,
                    onValueChange = { amountStr = it; errorText = null },
                    label = { Text("金额 ($symbol)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（如：发薪定投、奖金存入）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorText != null) {
                    Text(errorText!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cents = MoneyFormatter.parseYuanToCents(amountStr)
                if (cents == null || cents <= 0L) {
                    errorText = "请输入大于 0 的有效金额"
                } else {
                    onConfirm(cents, note)
                }
            }) {
                Text(if (isDeposit) "确认存入" else "确认取出")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

private fun formatCurrencyCents(cents: Long, symbol: String): String {
    val plain = MoneyFormatter.formatPlainYuan(abs(cents))
    val sign = if (cents < 0L) "-" else ""
    return "$sign$symbol$plain"
}
