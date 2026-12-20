package com.saifu.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.domain.model.BudgetPeriod
import com.saifu.domain.usecase.BudgetCycleCalculator
import java.time.LocalDate
import java.time.YearMonth

fun formatBudgetStartDayLabel(day: Int): String {
    val normalized = BudgetCycleCalculator.normalizeStartDay(day)
    return when (normalized) {
        1 -> "每月 1 日（自然月）"
        31 -> "每月 31 日（月末）"
        else -> "每月 $normalized 日（发薪日）"
    }
}

fun formatBudgetPeriodCompactRange(period: BudgetPeriod): String {
    return "${period.startDate.monthValue}/${period.startDate.dayOfMonth}–${period.endDateInclusive.monthValue}/${period.endDateInclusive.dayOfMonth}"
}

fun formatBudgetPeriodShortChineseRange(period: BudgetPeriod): String {
    return "${period.startDate.monthValue}月${period.startDate.dayOfMonth}日 – ${period.endDateInclusive.monthValue}月${period.endDateInclusive.dayOfMonth}日"
}

fun formatBudgetPeriodDateRange(period: BudgetPeriod): String {
    val s = period.startDate
    val e = period.endDateInclusive
    return if (s.year == e.year) {
        "${s.year}年${s.monthValue}月${s.dayOfMonth}日 – ${e.monthValue}月${e.dayOfMonth}日"
    } else {
        "${s.year}年${s.monthValue}月${s.dayOfMonth}日 – ${e.year}年${e.monthValue}月${e.dayOfMonth}日"
    }
}

@Composable
fun BudgetPeriodSelectorRow(
    yearMonth: YearMonth,
    period: BudgetPeriod,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalSaifuColors.current
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onPrevious) {
            Icon(Icons.Rounded.ChevronLeft, contentDescription = "上一周期")
        }
        if (!period.isCustomCycle) {
            Text(
                text = "${yearMonth.year}年${yearMonth.monthValue}月",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "${yearMonth.year}年${yearMonth.monthValue}月周期",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = formatBudgetPeriodShortChineseRange(period),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.subtleText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        IconButton(onClick = onNext) {
            Icon(Icons.Rounded.ChevronRight, contentDescription = "下一周期")
        }
    }
}

private val QuickPaydayPresets = listOf(
    1 to "1日(自然月)",
    5 to "5日",
    10 to "10日",
    15 to "15日",
    20 to "20日",
    25 to "25日",
    31 to "月末"
)

@Composable
fun BudgetStartDayPickerDialog(
    currentStartDay: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    val colors = LocalSaifuColors.current
    var selectedDay by remember(currentStartDay) {
        mutableIntStateOf(BudgetCycleCalculator.normalizeStartDay(currentStartDay))
    }
    val today = remember { LocalDate.now() }
    val previewPeriod = remember(selectedDay, today) {
        BudgetCycleCalculator.periodContaining(today, selectedDay)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "预算周期起始日（发薪日）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.09f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "当前选择：${formatBudgetStartDayLabel(selectedDay)}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "今日（${today.monthValue}月${today.dayOfMonth}日）归属周期：\n${formatBudgetPeriodDateRange(previewPeriod)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (selectedDay > 28) {
                            Text(
                                text = "遇到不足 $selectedDay 天的月份（如 2 月），自动按该月最后一天起始。",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.subtleText
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "常用发薪日",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.subtleText,
                        fontWeight = FontWeight.Medium
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(QuickPaydayPresets, key = { it.first }) { (day, label) ->
                            FilterChip(
                                selected = selectedDay == day,
                                onClick = { selectedDay = day },
                                label = { Text(label) }
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "自定义起始日（每月 1 – 31 日）",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.subtleText,
                        fontWeight = FontWeight.Medium
                    )
                    val rows = (1..31).chunked(7)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        rows.forEach { rowDays ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                rowDays.forEach { day ->
                                    val isSelected = selectedDay == day
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                        },
                                        border = if (isSelected) {
                                            null
                                        } else {
                                            BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(34.dp)
                                            .clickable { selectedDay = day }
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = day.toString(),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (isSelected) {
                                                    MaterialTheme.colorScheme.onPrimary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                }
                                            )
                                        }
                                    }
                                }
                                repeat(7 - rowDays.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                Text(
                    text = "说明：仅影响月度预算统计周期；账单明细、日历与图表统计仍按自然月展示。",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.subtleText
                )
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(selectedDay) }) {
                Text("确定")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}
