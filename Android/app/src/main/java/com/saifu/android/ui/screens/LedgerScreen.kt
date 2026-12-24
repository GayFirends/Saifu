package com.saifu.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saifu.android.ui.components.EmptyStateCard
import com.saifu.android.ui.components.MonthSelectorRow
import com.saifu.android.ui.components.TransactionItemRow
import com.saifu.android.ui.components.formatBudgetPeriodCompactRange
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.theme.LocalSaifuStrings
import com.saifu.android.ui.viewmodel.LedgerViewModel
import com.saifu.domain.model.BudgetAlertLevel
import com.saifu.domain.model.BudgetPeriod
import com.saifu.domain.model.BudgetProgress
import com.saifu.domain.model.DayTransactionGroup
import com.saifu.domain.model.LedgerSummary
import com.saifu.domain.util.MoneyFormatter
import java.time.DayOfWeek
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LedgerScreen(
    viewModel: LedgerViewModel,
    onAddTransaction: () -> Unit,
    onEditTransaction: (Long) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenCalendar: () -> Unit,
    onOpenBudget: (String) -> Unit,
    onOpenLedgers: () -> Unit = {},
    onQuickOcr: () -> Unit = {},
    onQuickVoice: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val strings = LocalSaifuStrings.current

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    val ledgerName = state.activeLedger?.name
                    if (ledgerName != null) {
                        val saifuColors = LocalSaifuColors.current
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = saifuColors.cardContainer,
                            border = BorderStroke(1.dp, saifuColors.cardBorder),
                            modifier = Modifier
                                .padding(start = 12.dp)
                                .clickable(onClick = onOpenLedgers)
                        ) {
                            Text(
                                text = ledgerName,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                },
                title = {
                    MonthSelectorRow(
                        yearMonth = state.yearMonth,
                        onPrevious = viewModel::previousMonth,
                        onNext = viewModel::nextMonth
                    )
                },
                actions = {
                    IconButton(onClick = onOpenCalendar) {
                        Icon(Icons.Rounded.CalendarMonth, contentDescription = strings.calendar)
                    }
                    IconButton(onClick = onOpenSearch) {
                        Icon(Icons.Rounded.Search, contentDescription = strings.search)
                    }
                }
            )
        },
        floatingActionButton = {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallFloatingActionButton(
                        onClick = onQuickOcr,
                        shape = RoundedCornerShape(12.dp),
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    ) {
                        Icon(Icons.Rounded.DocumentScanner, contentDescription = strings.ocrQuickAdd)
                    }
                    SmallFloatingActionButton(
                        onClick = onQuickVoice,
                        shape = RoundedCornerShape(12.dp),
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    ) {
                        Icon(Icons.Rounded.Mic, contentDescription = strings.voiceQuickAdd)
                    }
                }
                ExtendedFloatingActionButton(
                    onClick = onAddTransaction,
                    shape = RoundedCornerShape(16.dp),
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                    text = { Text(strings.quickAdd, fontWeight = FontWeight.SemiBold) }
                )
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "summary_card") {
                MonthlySummaryCard(
                    summary = state.summary,
                    budgetProgress = state.totalBudgetProgress,
                    budgetPeriod = state.budgetPeriod,
                    onClickBudget = { onOpenBudget(state.budgetPeriod.periodKey) }
                )
            }

            if (state.dayGroups.isEmpty()) {
                item(key = "empty_state") {
                    EmptyStateCard(
                        title = strings.emptyLedgerTitle,
                        subtitle = strings.emptyLedgerSubtitle,
                        actionLabel = strings.addNow,
                        onAction = onAddTransaction
                    )
                }
            } else {
                items(
                    items = state.dayGroups,
                    key = { it.date.toString() }
                ) { group ->
                    DayGroupCard(
                        group = group,
                        onClickItem = onEditTransaction
                    )
                }
            }
        }
    }
}

@Composable
private fun MonthlySummaryCard(
    summary: LedgerSummary,
    budgetProgress: BudgetProgress?,
    budgetPeriod: BudgetPeriod,
    onClickBudget: () -> Unit
) {
    val colors = LocalSaifuColors.current
    val strings = LocalSaifuStrings.current

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = colors.heroContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp)
        ) {
            Text(
                text = strings.monthlyExpense,
                style = MaterialTheme.typography.labelMedium,
                color = colors.heroSubtle
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = MoneyFormatter.formatCents(summary.totalExpenseCents),
                style = MaterialTheme.typography.displaySmall,
                color = colors.heroOnContainer
            )

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = strings.monthlyIncome,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.heroSubtle
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = MoneyFormatter.formatCents(summary.totalIncomeCents),
                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                        color = colors.heroOnContainer,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = strings.monthlyBalance,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.heroSubtle
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = MoneyFormatter.formatCents(summary.balanceCents, showPlus = true),
                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                        color = colors.heroOnContainer,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color.White.copy(alpha = 0.10f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onClickBudget)
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    val cycleRangeTag = if (budgetPeriod.isCustomCycle) {
                        " (${formatBudgetPeriodCompactRange(budgetPeriod)})"
                    } else {
                        ""
                    }
                    if (budgetProgress == null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (budgetPeriod.isCustomCycle) {
                                    "${strings.monthlyBudget}$cycleRangeTag"
                                } else {
                                    strings.budgetNotSet
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.heroOnContainer.copy(alpha = 0.9f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "去设置 ›",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.heroOnContainer,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    } else {
                        val pct = (budgetProgress.usageRatio * 100f).toInt()
                        val barColor = when (budgetProgress.alertLevel) {
                            BudgetAlertLevel.EXCEEDED -> Color(0xFFFCA5A5)
                            BudgetAlertLevel.WARNING -> Color(0xFFFCD34D)
                            BudgetAlertLevel.NORMAL -> Color(0xFF6EE7B7)
                        }
                        val budgetPrefix = if (budgetPeriod.isCustomCycle) "预算$cycleRangeTag" else "月预算"
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (budgetProgress.remainingCents >= 0L) {
                                    "$budgetPrefix 剩余 ${MoneyFormatter.formatCents(budgetProgress.remainingCents)}"
                                } else {
                                    "$budgetPrefix 已超支 ${MoneyFormatter.formatCents(-budgetProgress.remainingCents)}"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.heroOnContainer,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "$pct%",
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                color = barColor,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { budgetProgress.usageRatio.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = barColor,
                            trackColor = Color.White.copy(alpha = 0.20f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DayGroupCard(
    group: DayTransactionGroup,
    onClickItem: (Long) -> Unit
) {
    val colors = LocalSaifuColors.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.cardContainer,
        border = BorderStroke(1.dp, colors.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = formatChineseDayHeader(group.date),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.subtleText,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (group.totalIncomeCents > 0L) {
                        Text(
                            text = "收 ${MoneyFormatter.formatCompact(group.totalIncomeCents)}",
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = colors.income,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    if (group.totalExpenseCents > 0L) {
                        Text(
                            text = "支 ${MoneyFormatter.formatCompact(group.totalExpenseCents)}",
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = colors.subtleText
                        )
                    }
                }
            }
            HorizontalDivider(color = colors.cardBorder)
            group.items.forEachIndexed { index, item ->
                TransactionItemRow(
                    detail = item,
                    onClick = { onClickItem(item.transaction.id) }
                )
                if (index < group.items.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 68.dp, end = 16.dp),
                        color = colors.cardBorder.copy(alpha = 0.7f)
                    )
                }
            }
        }
    }
}

fun formatChineseDayHeader(date: LocalDate): String {
    val today = LocalDate.now()
    val weekday = when (date.dayOfWeek) {
        DayOfWeek.MONDAY -> "周一"
        DayOfWeek.TUESDAY -> "周二"
        DayOfWeek.WEDNESDAY -> "周三"
        DayOfWeek.THURSDAY -> "周四"
        DayOfWeek.FRIDAY -> "周五"
        DayOfWeek.SATURDAY -> "周六"
        DayOfWeek.SUNDAY -> "周日"
    }
    val prefix = when (date) {
        today -> "今天 · "
        today.minusDays(1) -> "昨天 · "
        else -> ""
    }
    return "$prefix${date.monthValue}月${date.dayOfMonth}日 $weekday"
}
