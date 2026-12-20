package com.saifu.android.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saifu.android.ui.components.EmptyStateCard
import com.saifu.android.ui.components.MonthSelectorRow
import com.saifu.android.ui.components.TransactionItemRow
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.viewmodel.LedgerViewModel
import com.saifu.domain.util.MoneyFormatter
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(
    viewModel: LedgerViewModel,
    onNavigateBack: () -> Unit,
    onEditTransaction: (Long) -> Unit,
    onAddOnDate: (Long) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = LocalSaifuColors.current
    var selectedDate by remember { mutableStateOf(LocalDate.now()) }

    LaunchedEffect(state.yearMonth) {
        if (selectedDate.year != state.yearMonth.year || selectedDate.monthValue != state.yearMonth.monthValue) {
            val today = LocalDate.now()
            selectedDate = if (today.year == state.yearMonth.year && today.monthValue == state.yearMonth.monthValue) {
                today
            } else {
                state.yearMonth.atDay(1)
            }
        }
    }

    val selectedDayGroup = state.dayGroups.firstOrNull { it.date == selectedDate }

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
                    MonthSelectorRow(
                        yearMonth = state.yearMonth,
                        onPrevious = viewModel::previousMonth,
                        onNext = viewModel::nextMonth
                    )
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
            item(key = "calendar_card") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = colors.cardContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        // Weekday header (Mon..Sun)
                        Row(modifier = Modifier.fillMaxWidth()) {
                            listOf("一", "二", "三", "四", "五", "六", "日").forEach { d ->
                                Text(
                                    text = d,
                                    modifier = Modifier.weight(1f),
                                    textAlign = TextAlign.Center,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.subtleText
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))

                        val firstDay = state.yearMonth.atDay(1)
                        val offset = firstDay.dayOfWeek.value - 1 // Monday=0 .. Sunday=6
                        val totalDays = state.yearMonth.lengthOfMonth()
                        val cells = offset + totalDays
                        val rows = (cells + 6) / 7

                        for (r in 0 until rows) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                for (c in 0 until 7) {
                                    val cellIdx = r * 7 + c
                                    val dayNum = cellIdx - offset + 1
                                    if (dayNum in 1..totalDays) {
                                        val date = state.yearMonth.atDay(dayNum)
                                        val summary = state.dailySummaries[date]
                                        val isSelected = date == selectedDate
                                        val isToday = date == LocalDate.now()
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(54.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(
                                                    when {
                                                        isSelected -> MaterialTheme.colorScheme.primaryContainer
                                                        isToday -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                                                        else -> MaterialTheme.colorScheme.surface.copy(alpha = 0f)
                                                    }
                                                )
                                                .clickable { selectedDate = date }
                                                .padding(vertical = 4.dp, horizontal = 2.dp),
                                            contentAlignment = Alignment.TopCenter
                                        ) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(
                                                    text = dayNum.toString(),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal,
                                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                )
                                                if (summary != null) {
                                                    if (summary.expenseCents > 0L) {
                                                        Text(
                                                            text = "-${formatCalendarMiniAmount(summary.expenseCents)}",
                                                            fontSize = 8.sp,
                                                            lineHeight = 10.sp,
                                                            letterSpacing = (-0.2).sp,
                                                            color = colors.expense,
                                                            maxLines = 1,
                                                            softWrap = false,
                                                            overflow = TextOverflow.Clip
                                                        )
                                                    }
                                                    if (summary.incomeCents > 0L) {
                                                        Text(
                                                            text = "+${formatCalendarMiniAmount(summary.incomeCents)}",
                                                            fontSize = 8.sp,
                                                            lineHeight = 10.sp,
                                                            letterSpacing = (-0.2).sp,
                                                            color = colors.income,
                                                            maxLines = 1,
                                                            softWrap = false,
                                                            overflow = TextOverflow.Clip
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    } else {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "selected_day_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = formatChineseDayHeader(selectedDate),
                        style = MaterialTheme.typography.titleMedium
                    )
                    TextButton(onClick = {
                        val epoch = selectedDate.atTime(12, 0)
                            .atZone(ZoneId.systemDefault())
                            .toInstant()
                            .toEpochMilli()
                        onAddOnDate(epoch)
                    }) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Text("在该日补记")
                    }
                }
            }

            if (selectedDayGroup == null || selectedDayGroup.items.isEmpty()) {
                item(key = "day_empty") {
                    EmptyStateCard(
                        title = "当日暂无账单",
                        subtitle = "点击右上角「在该日补记」快速补录流水"
                    )
                }
            } else {
                item(key = "day_items") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = colors.cardContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            selectedDayGroup.items.forEachIndexed { idx, item ->
                                TransactionItemRow(
                                    detail = item,
                                    onClick = { onEditTransaction(item.transaction.id) }
                                )
                                if (idx < selectedDayGroup.items.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 68.dp, end = 16.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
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

private fun formatCalendarMiniAmount(cents: Long): String {
    return when {
        cents >= 100_000_000L -> {
            val millions = cents / 100_000_000.0
            String.format(Locale.US, "%.0fM", millions)
        }
        cents >= 1_000_000L -> {
            val wan = cents / 1_000_000.0
            val formatted = String.format(Locale.US, "%.1f", wan).removeSuffix(".0")
            "${formatted}万"
        }
        cents >= 10_000L -> "${cents / 100L}"
        else -> MoneyFormatter.formatCompact(cents)
    }
}
