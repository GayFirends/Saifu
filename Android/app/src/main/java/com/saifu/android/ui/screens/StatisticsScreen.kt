package com.saifu.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saifu.android.ui.components.AnnualHeatmapChart
import com.saifu.android.ui.components.CashFlowSankeyChart
import com.saifu.android.ui.components.CategoryDonutChart
import com.saifu.android.ui.components.EmptyStateCard
import com.saifu.android.ui.components.IconBadge
import com.saifu.android.ui.components.NetWorthTrendChart
import com.saifu.android.ui.components.TransactionItemRow
import com.saifu.android.ui.components.TrendBarChart
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.theme.LocalSaifuStrings
import com.saifu.android.ui.theme.parseHexColor
import com.saifu.android.ui.viewmodel.StatisticsUiState
import com.saifu.android.ui.viewmodel.StatisticsViewModel
import com.saifu.android.ui.viewmodel.StatsPeriodMode
import com.saifu.android.ui.viewmodel.StatsReportSection
import com.saifu.domain.model.CategoryStat
import com.saifu.domain.model.TransactionType
import com.saifu.domain.usecase.LedgerAnalytics
import com.saifu.domain.util.MoneyFormatter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val RANGE_DATE_FMT = DateTimeFormatter.ofPattern("yyyy/MM/dd")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatisticsScreen(
    viewModel: StatisticsViewModel,
    onEditTransaction: (Long) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = LocalSaifuColors.current
    val strings = LocalSaifuStrings.current

    var highlightedIdx by remember(
        state.yearMonth,
        state.year,
        state.quarter,
        state.customStartDate,
        state.customEndDate,
        state.periodMode,
        state.targetType,
        state.groupByParentCategory
    ) {
        mutableStateOf<Int?>(null)
    }
    var drilldownStat by remember { mutableStateOf<CategoryStat?>(null) }
    var pickingStartDate by remember { mutableStateOf(false) }
    var pickingEndDate by remember { mutableStateOf(false) }

    val accentColor = if (state.targetType == TransactionType.EXPENSE) colors.expense else colors.income
    val typeLabel = if (state.targetType == TransactionType.EXPENSE) strings.expense else strings.income
    val totalTypeLabel = if (state.targetType == TransactionType.EXPENSE) strings.totalExpense else strings.totalIncome
    val sym = state.currencySymbol

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = {
                    Column {
                        Text(strings.statsTitle, fontWeight = FontWeight.Bold)
                        if (state.baseCurrencyCode != "CNY") {
                            Text(
                                text = state.baseCurrencyCode,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.subtleText
                            )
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
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Report Section Tabs
            item(key = "section_tabs") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val tabs = listOf(
                        StatsReportSection.OVERVIEW to strings.statsOverview,
                        StatsReportSection.SANKEY to strings.statsSankey,
                        StatsReportSection.HEATMAP to strings.statsHeatmap,
                        StatsReportSection.NET_WORTH to strings.statsNetWorth
                    )
                    tabs.forEach { (sec, title) ->
                        FilterChip(
                            selected = state.section == sec,
                            onClick = { viewModel.setSection(sec) },
                            label = { Text(title) }
                        )
                    }
                }
            }

            // 2. Period Controls (for OVERVIEW and SANKEY)
            if (state.section == StatsReportSection.OVERVIEW || state.section == StatsReportSection.SANKEY) {
                item(key = "period_controls") {
                    PeriodControlsBlock(
                        state = state,
                        showTypeToggle = state.section == StatsReportSection.OVERVIEW,
                        accentColor = accentColor,
                        typeLabel = typeLabel,
                        onSelectPeriodMode = viewModel::setPeriodMode,
                        onSelectTargetType = viewModel::setTargetType,
                        onPrev = viewModel::previousPeriod,
                        onNext = viewModel::nextPeriod,
                        onPickStart = { pickingStartDate = true },
                        onPickEnd = { pickingEndDate = true },
                        onQuickCustomRange = viewModel::setCustomDateRange
                    )
                }
            }

            // 3. Section Body
            when (state.section) {
                StatsReportSection.OVERVIEW -> {
                    if (state.report.categoryStats.isEmpty()) {
                        item(key = "empty_stats") {
                            EmptyStateCard(
                                title = strings.emptyStatsTitle,
                                subtitle = strings.emptyStatsSubtitle
                            )
                        }
                    } else {
                        item(key = "donut_card") {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = colors.cardContainer,
                                border = BorderStroke(1.dp, colors.cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = "${typeLabel} · ${strings.categoryBreakdown}",
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.align(Alignment.Start)
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    CategoryDonutChart(
                                        stats = state.report.categoryStats,
                                        totalAmountCents = state.report.totalAmountCents,
                                        centerTitle = totalTypeLabel,
                                        selectedIndex = highlightedIdx,
                                        currencySymbol = sym
                                    )
                                }
                            }
                        }

                        item(key = "trend_card") {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = colors.cardContainer,
                                border = BorderStroke(1.dp, colors.cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    val trendTitle = when (state.periodMode) {
                                        StatsPeriodMode.MONTHLY -> "每日${typeLabel}趋势"
                                        StatsPeriodMode.QUARTERLY -> "季度各月${typeLabel}趋势"
                                        StatsPeriodMode.YEARLY -> "每月${typeLabel}趋势"
                                        StatsPeriodMode.CUSTOM -> {
                                            val days = ChronoUnit.DAYS.between(state.customStartDate, state.customEndDate) + 1
                                            when {
                                                days <= 45 -> "每日${typeLabel}趋势"
                                                days <= 180 -> "每周${typeLabel}趋势"
                                                else -> "每月${typeLabel}趋势"
                                            }
                                        }
                                    }
                                    Text(text = trendTitle, style = MaterialTheme.typography.titleMedium)
                                    Spacer(modifier = Modifier.height(10.dp))
                                    TrendBarChart(
                                        buckets = state.report.trendBuckets,
                                        barColor = accentColor,
                                        currencySymbol = sym
                                    )
                                }
                            }
                        }

                        item(key = "ranking_card") {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = colors.cardContainer,
                                border = BorderStroke(1.dp, colors.cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(vertical = 12.dp)) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = strings.categoryRanking,
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            FilterChip(
                                                selected = state.groupByParentCategory,
                                                onClick = { viewModel.setGroupByParentCategory(true) },
                                                label = { Text(strings.parentCategoryLevel, style = MaterialTheme.typography.labelSmall) }
                                            )
                                            FilterChip(
                                                selected = !state.groupByParentCategory,
                                                onClick = { viewModel.setGroupByParentCategory(false) },
                                                label = { Text(strings.subCategoryLevel, style = MaterialTheme.typography.labelSmall) }
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    state.report.categoryStats.forEachIndexed { idx, stat ->
                                        val barTint = parseHexColor(stat.colorHex)
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    highlightedIdx = idx
                                                    drilldownStat = stat
                                                }
                                                .padding(horizontal = 16.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            IconBadge(iconKey = stat.iconKey, colorHex = stat.colorHex, size = 38.dp, iconSize = 18.dp)
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Text(
                                                        text = "${stat.categoryName} (${stat.count}笔)",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.Medium
                                                    )
                                                    Text(
                                                        text = "${MoneyFormatter.formatCents(stat.amountCents, sym)} · ${stat.percentage}%",
                                                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                                Spacer(modifier = Modifier.height(6.dp))
                                                LinearProgressIndicator(
                                                    progress = { (stat.percentage / 100f).coerceIn(0f, 1f) },
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(6.dp)
                                                        .clip(RoundedCornerShape(3.dp)),
                                                    color = barTint,
                                                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                StatsReportSection.SANKEY -> {
                    item(key = "sankey_card") {
                        val sankey = state.sankeyData
                        if (sankey.nodes.isEmpty()) {
                            EmptyStateCard(
                                title = "该周期暂无收支流向数据",
                                subtitle = "记录收入或支出后即可生成资金流向桑基图"
                            )
                        } else {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = colors.cardContainer,
                                border = BorderStroke(1.dp, colors.cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Text(
                                        text = "现金流桑基图",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceAround
                                    ) {
                                        MetricItem("周期收入", MoneyFormatter.formatCents(sankey.totalIncomeCents, sym), colors.income)
                                        MetricItem("周期支出", MoneyFormatter.formatCents(sankey.totalExpenseCents, sym), colors.expense)
                                        val netColor = if (sankey.netSurplusCents >= 0L) colors.income else colors.expense
                                        val netLabel = if (sankey.netSurplusCents >= 0L) "净结余" else "净赤字"
                                        MetricItem(netLabel, MoneyFormatter.formatCents(sankey.netSurplusCents, sym, showPlus = true), netColor)
                                    }
                                    Spacer(modifier = Modifier.height(14.dp))
                                    CashFlowSankeyChart(
                                        data = sankey,
                                        currencySymbol = sym
                                    )
                                }
                            }
                        }
                    }
                }

                StatsReportSection.HEATMAP -> {
                    item(key = "heatmap_controls") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = colors.cardContainer,
                            border = BorderStroke(1.dp, colors.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(onClick = viewModel::previousHeatmapYear) {
                                        Icon(Icons.Rounded.ChevronLeft, contentDescription = "上一年")
                                    }
                                    Text(
                                        text = "${state.heatmapYear} 年收支热力图",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    IconButton(onClick = viewModel::nextHeatmapYear) {
                                        Icon(Icons.Rounded.ChevronRight, contentDescription = "下一年")
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    SegmentedButton(
                                        selected = state.targetType == TransactionType.EXPENSE,
                                        onClick = { viewModel.setTargetType(TransactionType.EXPENSE) },
                                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                                        icon = {}
                                    ) { Text("支出密度") }
                                    SegmentedButton(
                                        selected = state.targetType == TransactionType.INCOME,
                                        onClick = { viewModel.setTargetType(TransactionType.INCOME) },
                                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                                        icon = {}
                                    ) { Text("收入密度") }
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceAround
                                ) {
                                    MetricItem("全年支出", MoneyFormatter.formatCents(state.heatmap.totalExpenseCents, sym), colors.expense)
                                    MetricItem("全年收入", MoneyFormatter.formatCents(state.heatmap.totalIncomeCents, sym), colors.income)
                                    MetricItem("记账天数", "${state.heatmap.activeDaysCount} 天", MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        }
                    }

                    item(key = "heatmap_card") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = colors.cardContainer,
                            border = BorderStroke(1.dp, colors.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                AnnualHeatmapChart(
                                    data = state.heatmap,
                                    targetType = state.targetType,
                                    currencySymbol = sym
                                )
                            }
                        }
                    }
                }

                StatsReportSection.NET_WORTH -> {
                    item(key = "net_worth_controls") {
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            val options = listOf(6 to "近 6 个月", 12 to "近 12 个月", 24 to "近 24 个月")
                            options.forEachIndexed { idx, (months, label) ->
                                SegmentedButton(
                                    selected = state.netWorthMonthsCount == months,
                                    onClick = { viewModel.setNetWorthMonthsCount(months) },
                                    shape = SegmentedButtonDefaults.itemShape(idx, options.size),
                                    icon = {}
                                ) { Text(label) }
                            }
                        }
                    }

                    item(key = "net_worth_chart") {
                        if (state.netWorthTrend.isEmpty()) {
                            EmptyStateCard(
                                title = "暂无净资产历史数据",
                                subtitle = "添加计入净资产的账户并开始记账后即可追踪走势"
                            )
                        } else {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = colors.cardContainer,
                                border = BorderStroke(1.dp, colors.cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Text(
                                        text = "历史净资产走势",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "基于全部计入净资产账户的月末余额精确回溯计算",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.subtleText
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
                                    NetWorthTrendChart(
                                        points = state.netWorthTrend,
                                        currencySymbol = sym
                                    )
                                }
                            }
                        }
                    }

                    if (state.netWorthTrend.isNotEmpty()) {
                        item(key = "net_worth_table") {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = colors.cardContainer,
                                border = BorderStroke(1.dp, colors.cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Text(
                                        text = "月末资产负债明细",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    state.netWorthTrend.reversed().forEachIndexed { idx, pt ->
                                        if (idx > 0) {
                                            HorizontalDivider(
                                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                                modifier = Modifier.padding(vertical = 8.dp)
                                            )
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column {
                                                Text(pt.key, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                                Text(
                                                    text = "资产 ${MoneyFormatter.formatCents(pt.assetsCents, sym)} · 负债 ${MoneyFormatter.formatCents(pt.liabilitiesCents, sym)}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = colors.subtleText
                                                )
                                            }
                                            Text(
                                                text = MoneyFormatter.formatCents(pt.netWorthCents, sym),
                                                style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                                                fontWeight = FontWeight.Bold,
                                                color = if (pt.netWorthCents >= 0L) MaterialTheme.colorScheme.primary else colors.expense
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Category drilldown bottom sheet
    val activeDrilldown = drilldownStat
    if (activeDrilldown != null) {
        val catDetails = state.periodDetails.filter { detail ->
            val bucketId = LedgerAnalytics.resolveBucketCategoryId(
                categoryId = detail.transaction.categoryId,
                categoryMap = state.categoryMap,
                groupByParentCategory = state.groupByParentCategory
            )
            bucketId == activeDrilldown.categoryId
        }
        ModalBottomSheet(onDismissRequest = { drilldownStat = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${activeDrilldown.categoryName} · ${activeDrilldown.count}笔",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = MoneyFormatter.formatCents(activeDrilldown.amountCents, sym),
                        style = MaterialTheme.typography.titleMedium,
                        color = accentColor
                    )
                }
                HorizontalDivider()
                catDetails.forEach { item ->
                    TransactionItemRow(
                        detail = item,
                        onClick = {
                            drilldownStat = null
                            onEditTransaction(item.transaction.id)
                        }
                    )
                }
            }
        }
    }

    // Custom Start / End DatePickers
    if (pickingStartDate) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = state.customStartDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { pickingStartDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { millis ->
                        val picked = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                        viewModel.setCustomDateRange(picked, state.customEndDate)
                    }
                    pickingStartDate = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { pickingStartDate = false }) { Text("取消") }
            }
        ) {
            DatePicker(state = pickerState, title = { Text("选择起始日期", modifier = Modifier.padding(16.dp)) })
        }
    }

    if (pickingEndDate) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = state.customEndDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { pickingEndDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { millis ->
                        val picked = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                        viewModel.setCustomDateRange(state.customStartDate, picked)
                    }
                    pickingEndDate = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { pickingEndDate = false }) { Text("取消") }
            }
        ) {
            DatePicker(state = pickerState, title = { Text("选择结束日期", modifier = Modifier.padding(16.dp)) })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PeriodControlsBlock(
    state: StatisticsUiState,
    showTypeToggle: Boolean,
    accentColor: androidx.compose.ui.graphics.Color,
    typeLabel: String,
    onSelectPeriodMode: (StatsPeriodMode) -> Unit,
    onSelectTargetType: (TransactionType) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onPickStart: () -> Unit,
    onPickEnd: () -> Unit,
    onQuickCustomRange: (LocalDate, LocalDate) -> Unit
) {
    val colors = LocalSaifuColors.current
    val strings = LocalSaifuStrings.current
    val sym = state.currencySymbol

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 4-way granularity selector
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            val modes = listOf(
                StatsPeriodMode.MONTHLY to strings.periodMonthly,
                StatsPeriodMode.QUARTERLY to strings.periodQuarterly,
                StatsPeriodMode.YEARLY to strings.periodYearly,
                StatsPeriodMode.CUSTOM to strings.periodCustom
            )
            modes.forEachIndexed { idx, (mode, label) ->
                SegmentedButton(
                    selected = state.periodMode == mode,
                    onClick = { onSelectPeriodMode(mode) },
                    shape = SegmentedButtonDefaults.itemShape(idx, modes.size),
                    icon = {}
                ) { Text(label, maxLines = 1) }
            }
        }

        if (showTypeToggle) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = state.targetType == TransactionType.EXPENSE,
                    onClick = { onSelectTargetType(TransactionType.EXPENSE) },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    icon = {}
                ) { Text(strings.expense) }
                SegmentedButton(
                    selected = state.targetType == TransactionType.INCOME,
                    onClick = { onSelectTargetType(TransactionType.INCOME) },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    icon = {}
                ) { Text(strings.income) }
            }
        }

        // Period Navigator + Summary strip
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colors.cardContainer,
            border = BorderStroke(1.dp, colors.cardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onPrev) {
                        Icon(Icons.Rounded.ChevronLeft, contentDescription = "上一周期")
                    }
                    val periodLabel = when (state.periodMode) {
                        StatsPeriodMode.MONTHLY -> "${state.yearMonth.year}年${state.yearMonth.monthValue}月"
                        StatsPeriodMode.QUARTERLY -> {
                            val startM = (state.quarter - 1) * 3 + 1
                            "${state.year}年 Q${state.quarter} (${startM}-${startM + 2}月)"
                        }
                        StatsPeriodMode.YEARLY -> "${state.year}年"
                        StatsPeriodMode.CUSTOM ->
                            "${state.customStartDate.format(RANGE_DATE_FMT)} - ${state.customEndDate.format(RANGE_DATE_FMT)}"
                    }
                    Text(
                        text = periodLabel,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = onNext) {
                        Icon(Icons.Rounded.ChevronRight, contentDescription = "下一周期")
                    }
                }

                if (state.periodMode == StatsPeriodMode.CUSTOM) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onPickStart,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.CalendarMonth, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("起 ${state.customStartDate}", style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = onPickEnd,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.CalendarMonth, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("止 ${state.customEndDate}", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val today = LocalDate.now()
                        val presets = listOf(
                            "近7天" to (today.minusDays(6) to today),
                            "近30天" to (today.minusDays(29) to today),
                            "近90天" to (today.minusDays(89) to today),
                            "今年至今" to (LocalDate.of(today.year, 1, 1) to today)
                        )
                        presets.forEach { (label, range) ->
                            FilterChip(
                                selected = state.customStartDate == range.first && state.customEndDate == range.second,
                                onClick = { onQuickCustomRange(range.first, range.second) },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }

                if (showTypeToggle) {
                    Spacer(modifier = Modifier.height(8.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceAround
                    ) {
                        val totalTitle = if (state.targetType == TransactionType.EXPENSE) strings.totalExpense else strings.totalIncome
                        MetricItem(totalTitle, MoneyFormatter.formatCents(state.report.totalAmountCents, sym), accentColor)
                        MetricItem(strings.txCountLabel, "${state.report.transactionCount}", MaterialTheme.colorScheme.onSurface)
                        val avgLabel = when (state.periodMode) {
                            StatsPeriodMode.MONTHLY, StatsPeriodMode.CUSTOM -> "日均$typeLabel"
                            StatsPeriodMode.QUARTERLY, StatsPeriodMode.YEARLY -> "月均$typeLabel"
                        }
                        MetricItem(avgLabel, MoneyFormatter.formatCents(state.report.averageCents, sym), MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricItem(label: String, value: String, valueColor: androidx.compose.ui.graphics.Color) {
    val colors = LocalSaifuColors.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.subtleText)
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            color = valueColor,
            fontWeight = FontWeight.Bold
        )
    }
}
