package com.saifu.android.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saifu.android.ui.components.CategoryDonutChart
import com.saifu.android.ui.components.EmptyStateCard
import com.saifu.android.ui.components.IconBadge
import com.saifu.android.ui.components.TransactionItemRow
import com.saifu.android.ui.components.TrendBarChart
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.theme.parseHexColor
import com.saifu.android.ui.viewmodel.StatisticsViewModel
import com.saifu.android.ui.viewmodel.StatsPeriodMode
import com.saifu.domain.model.CategoryStat
import com.saifu.domain.model.TransactionType
import com.saifu.domain.usecase.LedgerAnalytics
import com.saifu.domain.util.MoneyFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatisticsScreen(
    viewModel: StatisticsViewModel,
    onEditTransaction: (Long) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = LocalSaifuColors.current

    var highlightedIdx by remember(state.yearMonth, state.year, state.periodMode, state.targetType, state.groupByParentCategory) {
        mutableStateOf<Int?>(null)
    }
    var drilldownStat by remember { mutableStateOf<CategoryStat?>(null) }

    val accentColor = if (state.targetType == TransactionType.EXPENSE) colors.expense else colors.income
    val typeLabel = if (state.targetType == TransactionType.EXPENSE) "支出" else "收入"

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text("统计报表", fontWeight = FontWeight.Bold) }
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
            item(key = "controls") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.weight(1f)) {
                            SegmentedButton(
                                selected = state.periodMode == StatsPeriodMode.MONTHLY,
                                onClick = { viewModel.setPeriodMode(StatsPeriodMode.MONTHLY) },
                                shape = SegmentedButtonDefaults.itemShape(0, 2),
                                icon = {}
                            ) { Text("按月") }
                            SegmentedButton(
                                selected = state.periodMode == StatsPeriodMode.YEARLY,
                                onClick = { viewModel.setPeriodMode(StatsPeriodMode.YEARLY) },
                                shape = SegmentedButtonDefaults.itemShape(1, 2),
                                icon = {}
                            ) { Text("按年") }
                        }

                        SingleChoiceSegmentedButtonRow(modifier = Modifier.weight(1f)) {
                            SegmentedButton(
                                selected = state.targetType == TransactionType.EXPENSE,
                                onClick = { viewModel.setTargetType(TransactionType.EXPENSE) },
                                shape = SegmentedButtonDefaults.itemShape(0, 2),
                                icon = {}
                            ) { Text("支出") }
                            SegmentedButton(
                                selected = state.targetType == TransactionType.INCOME,
                                onClick = { viewModel.setTargetType(TransactionType.INCOME) },
                                shape = SegmentedButtonDefaults.itemShape(1, 2),
                                icon = {}
                            ) { Text("收入") }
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
                                IconButton(onClick = viewModel::previousPeriod) {
                                    Icon(Icons.Rounded.ChevronLeft, contentDescription = "上一周期")
                                }
                                Text(
                                    text = if (state.periodMode == StatsPeriodMode.MONTHLY) {
                                        "${state.yearMonth.year}年${state.yearMonth.monthValue}月"
                                    } else {
                                        "${state.year}年"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                IconButton(onClick = viewModel::nextPeriod) {
                                    Icon(Icons.Rounded.ChevronRight, contentDescription = "下一周期")
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceAround
                            ) {
                                MetricItem("总$typeLabel", MoneyFormatter.formatCents(state.report.totalAmountCents), accentColor)
                                MetricItem("账单笔数", "${state.report.transactionCount} 笔", MaterialTheme.colorScheme.onSurface)
                                val avgLabel = if (state.periodMode == StatsPeriodMode.MONTHLY) "日均$typeLabel" else "月均$typeLabel"
                                MetricItem(avgLabel, MoneyFormatter.formatCents(state.report.averageCents), MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
            }

            if (state.report.categoryStats.isEmpty()) {
                item(key = "empty_stats") {
                    EmptyStateCard(
                        title = "该周期暂无${typeLabel}记录",
                        subtitle = "切换时间周期或在「明细」中新增记账后即可生成图表"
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
                                text = "${typeLabel}分类构成",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.align(Alignment.Start)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            CategoryDonutChart(
                                stats = state.report.categoryStats,
                                totalAmountCents = state.report.totalAmountCents,
                                centerTitle = "总$typeLabel",
                                selectedIndex = highlightedIdx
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
                            Text(
                                text = if (state.periodMode == StatsPeriodMode.MONTHLY) "每日${typeLabel}趋势" else "每月${typeLabel}趋势",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            TrendBarChart(
                                buckets = state.report.trendBuckets,
                                barColor = accentColor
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
                                    text = "分类排行（点击查看明细）",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FilterChip(
                                        selected = state.groupByParentCategory,
                                        onClick = { viewModel.setGroupByParentCategory(true) },
                                        label = { Text("一级汇总", style = MaterialTheme.typography.labelSmall) }
                                    )
                                    FilterChip(
                                        selected = !state.groupByParentCategory,
                                        onClick = { viewModel.setGroupByParentCategory(false) },
                                        label = { Text("二级明细", style = MaterialTheme.typography.labelSmall) }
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
                                                text = "${MoneyFormatter.formatCents(stat.amountCents)} · ${stat.percentage}%",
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
    }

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
                        text = MoneyFormatter.formatCents(activeDrilldown.amountCents),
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
