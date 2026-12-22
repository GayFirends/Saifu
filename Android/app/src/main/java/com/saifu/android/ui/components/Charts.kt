package com.saifu.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.theme.parseHexColor
import com.saifu.domain.model.AnnualHeatmapData
import com.saifu.domain.model.CashFlowSankeyData
import com.saifu.domain.model.CategoryStat
import com.saifu.domain.model.HeatmapDayCell
import com.saifu.domain.model.NetWorthPoint
import com.saifu.domain.model.SankeyNode
import com.saifu.domain.model.TransactionType
import com.saifu.domain.model.TrendBucket
import com.saifu.domain.util.MoneyFormatter
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@Composable
fun CategoryDonutChart(
    stats: List<CategoryStat>,
    totalAmountCents: Long,
    centerTitle: String,
    selectedIndex: Int?,
    currencySymbol: String = "¥",
    modifier: Modifier = Modifier
) {
    val colors = LocalSaifuColors.current
    val emptyTrack = MaterialTheme.colorScheme.surfaceVariant
    val selectedStat = selectedIndex?.let { stats.getOrNull(it) }

    Box(
        modifier = modifier.size(214.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(198.dp)) {
            val strokeWidth = 22.dp.toPx()
            val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
            val topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f)

            if (stats.isEmpty() || totalAmountCents <= 0L) {
                drawArc(
                    color = emptyTrack,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth)
                )
            } else {
                var startAngle = -90f
                val gap = if (stats.size > 1) 2.5f else 0f
                stats.forEachIndexed { idx, stat ->
                    val rawSweep = (stat.amountCents.toFloat() / totalAmountCents.toFloat()) * 360f
                    val sweep = (rawSweep - gap).coerceAtLeast(1.5f)
                    val isSelected = selectedIndex == idx
                    val segColor = parseHexColor(stat.colorHex)
                    drawArc(
                        color = if (selectedIndex == null || isSelected) segColor else segColor.copy(alpha = 0.28f),
                        startAngle = startAngle,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(
                            width = if (isSelected) strokeWidth + 5.dp.toPx() else strokeWidth,
                            cap = StrokeCap.Butt
                        )
                    )
                    startAngle += rawSweep
                }
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = selectedStat?.categoryName ?: centerTitle,
                style = MaterialTheme.typography.labelMedium,
                color = colors.subtleText
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = MoneyFormatter.formatCents(selectedStat?.amountCents ?: totalAmountCents, currencySymbol),
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold
            )
            if (selectedStat != null) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${selectedStat.percentage}% · ${selectedStat.count}笔",
                    style = MaterialTheme.typography.labelMedium,
                    color = parseHexColor(selectedStat.colorHex)
                )
            }
        }
    }
}

@Composable
fun TrendBarChart(
    buckets: List<TrendBucket>,
    barColor: Color,
    currencySymbol: String = "¥",
    modifier: Modifier = Modifier
) {
    val colors = LocalSaifuColors.current
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val maxVal = buckets.maxOfOrNull { it.amountCents }?.coerceAtLeast(1L) ?: 1L
    var selectedIdx by remember(buckets) { mutableIntStateOf(-1) }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val active = buckets.getOrNull(selectedIdx)
            Text(
                text = if (active != null) {
                    "${active.label}：${MoneyFormatter.formatCents(active.amountCents, currencySymbol)}"
                } else {
                    "点击柱条查看具体金额"
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (active != null) barColor else colors.subtleText,
                fontWeight = if (active != null) FontWeight.SemiBold else FontWeight.Normal
            )
            Text(
                text = "峰值 ${MoneyFormatter.formatCompact(buckets.maxOfOrNull { it.amountCents } ?: 0L)}",
                style = MaterialTheme.typography.labelMedium,
                color = colors.subtleText
            )
        }
        Spacer(modifier = Modifier.height(10.dp))

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(136.dp)
                .pointerInput(buckets) {
                    detectTapGestures { offset ->
                        if (buckets.isNotEmpty()) {
                            val slotWidth = size.width.toFloat() / buckets.size
                            val idx = (offset.x / slotWidth).toInt().coerceIn(0, buckets.lastIndex)
                            selectedIdx = if (selectedIdx == idx) -1 else idx
                        }
                    }
                }
        ) {
            val count = buckets.size
            if (count == 0) return@Canvas
            val topPadding = 8.dp.toPx()
            val chartHeight = size.height - topPadding

            // Horizontal reference lines
            for (step in 0..2) {
                val y = topPadding + chartHeight * (step / 2f)
                drawLine(
                    color = gridColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.dp.toPx()
                )
            }

            val slotWidth = size.width / count
            val barWidth = (slotWidth * 0.62f).coerceIn(3.dp.toPx(), 18.dp.toPx())
            buckets.forEachIndexed { idx, bucket ->
                val ratio = (bucket.amountCents.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
                val barH = if (bucket.amountCents > 0L) (chartHeight * ratio).coerceAtLeast(3.dp.toPx()) else 0f
                val left = idx * slotWidth + (slotWidth - barWidth) / 2f
                val top = size.height - barH
                val alpha = when {
                    selectedIdx == -1 -> 0.85f
                    selectedIdx == idx -> 1f
                    else -> 0.32f
                }
                if (barH > 0f) {
                    drawRoundRect(
                        color = barColor.copy(alpha = alpha),
                        topLeft = Offset(left, top),
                        size = Size(barWidth, barH),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        // Clean axis ticks
        if (buckets.isNotEmpty()) {
            val indices = if (buckets.size <= 12) {
                listOf(0, 3, 6, 9, buckets.lastIndex).distinct().filter { it in buckets.indices }
            } else {
                listOf(0, 9, 19, buckets.lastIndex).distinct().filter { it in buckets.indices }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                indices.forEach { i ->
                    Text(
                        text = buckets[i].label,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.subtleText
                    )
                }
            }
        }
    }
}

/**
 * GitHub-style 52/53-week x 7-day annual calendar heatmap for spending or income intensity.
 */
@Composable
fun AnnualHeatmapChart(
    data: AnnualHeatmapData,
    targetType: TransactionType,
    currencySymbol: String = "¥",
    modifier: Modifier = Modifier
) {
    val colors = LocalSaifuColors.current
    val baseColor = if (targetType == TransactionType.EXPENSE) colors.expense else colors.income
    val emptyCellColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
    val typeLabel = if (targetType == TransactionType.EXPENSE) "支出" else "收入"

    // Build week columns starting from Monday of the week containing Jan 1
    val weeks: List<List<HeatmapDayCell?>> = remember(data) {
        if (data.cells.isEmpty()) return@remember emptyList()
        val firstDayOfWeek = data.cells.first().dayOfWeek // 1=Mon..7=Sun
        val leadingEmpty = (firstDayOfWeek - 1).coerceIn(0, 6)
        val padded = List<HeatmapDayCell?>(leadingEmpty) { null } + data.cells
        val result = mutableListOf<List<HeatmapDayCell?>>()
        var idx = 0
        while (idx < padded.size) {
            val slice = padded.subList(idx, min(idx + 7, padded.size))
            val fullWeek = if (slice.size == 7) slice else slice + List(7 - slice.size) { null }
            result.add(fullWeek)
            idx += 7
        }
        result
    }

    // Track first week column where each month appears
    val monthStartColumn: Map<Int, Int> = remember(weeks) {
        val map = mutableMapOf<Int, Int>()
        weeks.forEachIndexed { colIdx, week ->
            val firstOfMonth = week.firstOrNull { it != null && it.dayOfMonth == 1 }
            if (firstOfMonth != null && !map.containsKey(firstOfMonth.month)) {
                map[firstOfMonth.month] = colIdx
            }
        }
        map
    }
    val colToMonthLabel: Map<Int, String> = remember(monthStartColumn) {
        monthStartColumn.entries.associate { (m, col) -> col to "${m}月" }
    }

    var selectedCell by remember(data, targetType) {
        mutableStateOf(
            data.cells.maxByOrNull {
                if (targetType == TransactionType.EXPENSE) it.expenseCents else it.incomeCents
            }?.takeIf {
                (if (targetType == TransactionType.EXPENSE) it.expenseCents else it.incomeCents) > 0L
            }
        )
    }

    fun levelColor(level: Int): Color = when (level) {
        1 -> baseColor.copy(alpha = 0.24f)
        2 -> baseColor.copy(alpha = 0.48f)
        3 -> baseColor.copy(alpha = 0.74f)
        4 -> baseColor
        else -> emptyCellColor
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // Interactive detail banner for selected day
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val active = selectedCell
                if (active != null) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${active.dateIso} · ${active.count} 笔",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "支出 ${MoneyFormatter.formatCents(active.expenseCents, currencySymbol)} · 收入 ${MoneyFormatter.formatCents(active.incomeCents, currencySymbol)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.subtleText
                        )
                    }
                    val focusedAmt = if (targetType == TransactionType.EXPENSE) active.expenseCents else active.incomeCents
                    Text(
                        text = MoneyFormatter.formatCents(focusedAmt, currencySymbol),
                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        color = baseColor
                    )
                } else {
                    Text(
                        text = "点击任意日期方块查看当日${typeLabel}详情",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.subtleText
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        val cellSize = 13.dp
        val cellGap = 3.dp
        val scrollState = rememberScrollState()

        Row(modifier = Modifier.fillMaxWidth()) {
            // Fixed weekday labels on left
            Column(
                modifier = Modifier.padding(top = 18.dp, end = 6.dp),
                verticalArrangement = Arrangement.spacedBy(cellGap)
            ) {
                listOf("一", "", "三", "", "五", "", "日").forEach { dayLbl ->
                    Box(
                        modifier = Modifier.height(cellSize),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        Text(
                            text = dayLbl,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.subtleText
                        )
                    }
                }
            }

            // Horizontally scrollable week columns
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(scrollState),
                horizontalArrangement = Arrangement.spacedBy(cellGap)
            ) {
                weeks.forEachIndexed { colIdx, week ->
                    Column(
                        verticalArrangement = Arrangement.spacedBy(cellGap),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .height(15.dp)
                                .width(cellSize + 8.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            val lbl = colToMonthLabel[colIdx]
                            if (lbl != null) {
                                Text(
                                    text = lbl,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.subtleText,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                        week.forEach { cell ->
                            if (cell == null) {
                                Spacer(modifier = Modifier.size(cellSize))
                            } else {
                                val lvl = if (targetType == TransactionType.EXPENSE) cell.expenseLevel else cell.incomeLevel
                                val isSel = selectedCell?.dateIso == cell.dateIso
                                Box(
                                    modifier = Modifier
                                        .size(cellSize)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(levelColor(lvl))
                                        .then(
                                            if (isSel) {
                                                Modifier.border(
                                                    width = 1.5.dp,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    shape = RoundedCornerShape(3.dp)
                                                )
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .clickable { selectedCell = cell }
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Bottom KPI & legend
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val maxDaily = if (targetType == TransactionType.EXPENSE) data.maxDailyExpenseCents else data.maxDailyIncomeCents
            Text(
                text = "活跃 ${data.activeDaysCount} 天 · 单日峰值 ${MoneyFormatter.formatCompact(maxDaily)}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.subtleText
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text("少", style = MaterialTheme.typography.labelSmall, color = colors.subtleText)
                (0..4).forEach { lvl ->
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(levelColor(lvl))
                    )
                }
                Text("多", style = MaterialTheme.typography.labelSmall, color = colors.subtleText)
            }
        }
    }
}

/**
 * Multi-series Net Worth Trend chart displaying Net Worth line with area shading,
 * total Assets, and total Liabilities across 6/12/24 historical months.
 */
@Composable
fun NetWorthTrendChart(
    points: List<NetWorthPoint>,
    currencySymbol: String = "¥",
    modifier: Modifier = Modifier
) {
    val colors = LocalSaifuColors.current
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val netWorthColor = MaterialTheme.colorScheme.primary
    val assetsColor = colors.income
    val liabilitiesColor = colors.expense

    var selectedIdx by remember(points) { mutableIntStateOf(points.lastIndex) }
    val active = points.getOrNull(selectedIdx) ?: points.lastOrNull()

    Column(modifier = modifier.fillMaxWidth()) {
        if (active != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "${active.key} 月末快照",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.subtleText
                        )
                        Text(
                            text = "净资产 ${MoneyFormatter.formatCents(active.netWorthCents, currencySymbol)}",
                            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.Bold,
                            color = netWorthColor
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "资产 ${MoneyFormatter.formatCents(active.assetsCents, currencySymbol)}",
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = assetsColor
                        )
                        Text(
                            text = "负债 ${MoneyFormatter.formatCents(active.liabilitiesCents, currencySymbol)}",
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = liabilitiesColor
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(196.dp)
                .pointerInput(points) {
                    detectTapGestures { offset ->
                        if (points.isNotEmpty()) {
                            val step = if (points.size <= 1) size.width.toFloat() else size.width.toFloat() / (points.size - 1)
                            val idx = if (points.size <= 1) 0 else ((offset.x + step / 2f) / step).toInt().coerceIn(0, points.lastIndex)
                            selectedIdx = idx
                        }
                    }
                }
        ) {
            if (points.isEmpty()) return@Canvas

            val topPad = 14.dp.toPx()
            val bottomPad = 12.dp.toPx()
            val horizPad = 10.dp.toPx()
            val plotHeight = (size.height - topPad - bottomPad).coerceAtLeast(1f)
            val plotWidth = (size.width - horizPad * 2).coerceAtLeast(1f)

            val allVals = points.flatMap { listOf(it.netWorthCents, it.assetsCents, -it.liabilitiesCents, 0L) }
            val rawMin = allVals.minOrNull() ?: 0L
            val rawMax = allVals.maxOrNull() ?: 100L
            val span = (rawMax - rawMin).coerceAtLeast(100L)
            val minVal = rawMin - (span * 0.08).toLong()
            val maxVal = rawMax + (span * 0.08).toLong()
            val valueRange = (maxVal - minVal).coerceAtLeast(1L).toFloat()

            fun xFor(index: Int): Float = if (points.size <= 1) {
                size.width / 2f
            } else {
                horizPad + (index.toFloat() / points.lastIndex.toFloat()) * plotWidth
            }

            fun yFor(cents: Long): Float {
                val ratio = ((cents - minVal).toFloat() / valueRange).coerceIn(0f, 1f)
                return topPad + plotHeight * (1f - ratio)
            }

            // Horizontal reference lines
            for (step in 0..3) {
                val y = topPad + plotHeight * (step / 3f)
                drawLine(
                    color = gridColor.copy(alpha = 0.5f),
                    start = Offset(horizPad, y),
                    end = Offset(size.width - horizPad, y),
                    strokeWidth = 1.dp.toPx()
                )
            }

            // Zero baseline
            val zeroY = yFor(0L)
            drawLine(
                color = gridColor,
                start = Offset(horizPad, zeroY),
                end = Offset(size.width - horizPad, zeroY),
                strokeWidth = 1.2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
            )

            // Assets (subtle positive bars) and Liabilities (subtle negative bars)
            val barWidth = (plotWidth / max(points.size, 6) * 0.32f).coerceIn(4.dp.toPx(), 12.dp.toPx())
            points.forEachIndexed { idx, pt ->
                val cx = xFor(idx)
                val isSel = idx == selectedIdx
                if (pt.assetsCents > 0L) {
                    val assetY = yFor(pt.assetsCents)
                    drawRoundRect(
                        color = assetsColor.copy(alpha = if (isSel) 0.36f else 0.18f),
                        topLeft = Offset(cx - barWidth / 2f, assetY),
                        size = Size(barWidth, (zeroY - assetY).coerceAtLeast(1f)),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                    )
                }
                if (pt.liabilitiesCents > 0L) {
                    val liabY = yFor(-pt.liabilitiesCents)
                    drawRoundRect(
                        color = liabilitiesColor.copy(alpha = if (isSel) 0.42f else 0.22f),
                        topLeft = Offset(cx - barWidth / 2f, zeroY),
                        size = Size(barWidth, (liabY - zeroY).coerceAtLeast(1f)),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                    )
                }
            }

            // Net worth line + gradient area
            if (points.size >= 2) {
                val linePath = Path()
                val fillPath = Path()
                points.forEachIndexed { idx, pt ->
                    val px = xFor(idx)
                    val py = yFor(pt.netWorthCents)
                    if (idx == 0) {
                        linePath.moveTo(px, py)
                        fillPath.moveTo(px, zeroY)
                        fillPath.lineTo(px, py)
                    } else {
                        val prevX = xFor(idx - 1)
                        val prevY = yFor(points[idx - 1].netWorthCents)
                        val midX = (prevX + px) / 2f
                        linePath.cubicTo(midX, prevY, midX, py, px, py)
                        fillPath.cubicTo(midX, prevY, midX, py, px, py)
                    }
                    if (idx == points.lastIndex) {
                        fillPath.lineTo(px, zeroY)
                        fillPath.close()
                    }
                }
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(netWorthColor.copy(alpha = 0.22f), netWorthColor.copy(alpha = 0.02f)),
                        startY = topPad,
                        endY = size.height - bottomPad
                    )
                )
                drawPath(
                    path = linePath,
                    color = netWorthColor,
                    style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }

            // Selected vertical guide & point dots
            points.forEachIndexed { idx, pt ->
                val px = xFor(idx)
                val py = yFor(pt.netWorthCents)
                val isSel = idx == selectedIdx
                if (isSel) {
                    drawLine(
                        color = netWorthColor.copy(alpha = 0.45f),
                        start = Offset(px, topPad),
                        end = Offset(px, size.height - bottomPad),
                        strokeWidth = 1.dp.toPx()
                    )
                    drawCircle(color = netWorthColor.copy(alpha = 0.22f), radius = 8.dp.toPx(), center = Offset(px, py))
                    drawCircle(color = netWorthColor, radius = 4.5.dp.toPx(), center = Offset(px, py))
                } else {
                    drawCircle(color = netWorthColor, radius = 2.5.dp.toPx(), center = Offset(px, py))
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (points.isNotEmpty()) {
            val tickIndices = when {
                points.size <= 6 -> points.indices.toList()
                else -> listOf(0, points.size / 3, (points.size * 2) / 3, points.lastIndex).distinct()
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                tickIndices.forEach { idx ->
                    Text(
                        text = points[idx].label,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.subtleText
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Legend row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ChartLegendDot("净资产", netWorthColor)
            ChartLegendDot("总资产", assetsColor)
            ChartLegendDot("总负债", liabilitiesColor)
        }
    }
}

@Composable
private fun ChartLegendDot(label: String, color: Color) {
    val colors = LocalSaifuColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(label, style = MaterialTheme.typography.labelSmall, color = colors.subtleText)
    }
}

/**
 * 3-column Cash Flow Sankey diagram connecting Income Sources (+ Deficit) -> Central Pool -> Expense Categories (+ Surplus).
 */
@Composable
fun CashFlowSankeyChart(
    data: CashFlowSankeyData,
    currencySymbol: String = "¥",
    modifier: Modifier = Modifier
) {
    val colors = LocalSaifuColors.current
    val leftNodes = remember(data) { data.nodes.filter { it.column == 0 } }
    val centerNode = remember(data) { data.nodes.firstOrNull { it.column == 1 } }
    val rightNodes = remember(data) { data.nodes.filter { it.column == 2 } }
    val poolTotal = centerNode?.amountCents?.coerceAtLeast(1L) ?: 1L

    var selectedNodeId by remember(data) { mutableStateOf<String?>(null) }
    val selectedNode = data.nodes.firstOrNull { it.id == selectedNodeId }

    Column(modifier = modifier.fillMaxWidth()) {
        // Interactive selection header
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (selectedNode != null) {
                    val share = ((selectedNode.amountCents.toDouble() / poolTotal.toDouble()) * 100.0)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(parseHexColor(selectedNode.colorHex))
                        )
                        Text(
                            text = "${selectedNode.label} · 占资金流 ${"%.1f".format(share)}%",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = MoneyFormatter.formatCents(selectedNode.amountCents, currencySymbol),
                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        color = parseHexColor(selectedNode.colorHex)
                    )
                } else {
                    Text(
                        text = "资金流向：收入来源 → 资金池 → 支出与结余（点击条目高亮流带）",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.subtleText
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Main Sankey ribbon Canvas
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(228.dp)
        ) {
            val topPad = 8.dp.toPx()
            val bottomPad = 8.dp.toPx()
            val nodeWidth = 10.dp.toPx()
            val availHeight = (size.height - topPad - bottomPad).coerceAtLeast(1f)
            val gap = 6.dp.toPx()

            data class NodeBox(val node: SankeyNode, val top: Float, val height: Float)

            fun layoutColumn(nodes: List<SankeyNode>): List<NodeBox> {
                if (nodes.isEmpty()) return emptyList()
                val totalGap = gap * (nodes.size - 1)
                val usable = (availHeight - totalGap).coerceAtLeast(nodes.size * 6f)
                val sum = nodes.sumOf { it.amountCents }.coerceAtLeast(1L).toFloat()
                val rawHeights = nodes.map { max(8.dp.toPx(), usable * (it.amountCents.toFloat() / sum)) }
                val rawTotal = rawHeights.sum()
                val scale = if (rawTotal > usable) usable / rawTotal else 1f
                val finalHeights = rawHeights.map { it * scale }
                val contentH = finalHeights.sum() + totalGap
                var curY = topPad + (availHeight - contentH) / 2f
                return nodes.mapIndexed { idx, node ->
                    val h = finalHeights[idx]
                    val box = NodeBox(node, curY, h)
                    curY += h + gap
                    box
                }
            }

            val leftBoxes = layoutColumn(leftNodes)
            val rightBoxes = layoutColumn(rightNodes)

            val leftX = 4.dp.toPx()
            val centerX = (size.width - nodeWidth) / 2f
            val rightX = size.width - nodeWidth - 4.dp.toPx()

            val poolHeight = (availHeight * 0.86f).coerceAtLeast(24.dp.toPx())
            val poolTop = topPad + (availHeight - poolHeight) / 2f

            // Draw Left -> Center ribbons
            var centerLeftCursor = poolTop
            val leftSum = leftNodes.sumOf { it.amountCents }.coerceAtLeast(1L).toFloat()
            leftBoxes.forEach { box ->
                val segH = poolHeight * (box.node.amountCents.toFloat() / leftSum)
                val isHighlight = selectedNodeId == null || selectedNodeId == box.node.id || selectedNodeId == centerNode?.id
                val color = parseHexColor(box.node.colorHex)
                val startX = leftX + nodeWidth
                val endX = centerX
                val ctrlOffset = (endX - startX) * 0.45f

                val ribbon = Path().apply {
                    moveTo(startX, box.top)
                    cubicTo(startX + ctrlOffset, box.top, endX - ctrlOffset, centerLeftCursor, endX, centerLeftCursor)
                    lineTo(endX, centerLeftCursor + segH)
                    cubicTo(
                        endX - ctrlOffset, centerLeftCursor + segH,
                        startX + ctrlOffset, box.top + box.height,
                        startX, box.top + box.height
                    )
                    close()
                }
                drawPath(path = ribbon, color = color.copy(alpha = if (isHighlight) 0.40f else 0.10f))
                centerLeftCursor += segH
            }

            // Draw Center -> Right ribbons
            var centerRightCursor = poolTop
            val rightSum = rightNodes.sumOf { it.amountCents }.coerceAtLeast(1L).toFloat()
            rightBoxes.forEach { box ->
                val segH = poolHeight * (box.node.amountCents.toFloat() / rightSum)
                val isHighlight = selectedNodeId == null || selectedNodeId == box.node.id || selectedNodeId == centerNode?.id
                val color = parseHexColor(box.node.colorHex)
                val startX = centerX + nodeWidth
                val endX = rightX
                val ctrlOffset = (endX - startX) * 0.45f

                val ribbon = Path().apply {
                    moveTo(startX, centerRightCursor)
                    cubicTo(startX + ctrlOffset, centerRightCursor, endX - ctrlOffset, box.top, endX, box.top)
                    lineTo(endX, box.top + box.height)
                    cubicTo(
                        endX - ctrlOffset, box.top + box.height,
                        startX + ctrlOffset, centerRightCursor + segH,
                        startX, centerRightCursor + segH
                    )
                    close()
                }
                drawPath(path = ribbon, color = color.copy(alpha = if (isHighlight) 0.40f else 0.10f))
                centerRightCursor += segH
            }

            // Draw Node Bars on top of ribbons
            leftBoxes.forEach { box ->
                val isSel = selectedNodeId == box.node.id
                drawRoundRect(
                    color = parseHexColor(box.node.colorHex).copy(alpha = if (selectedNodeId == null || isSel) 1f else 0.35f),
                    topLeft = Offset(leftX, box.top),
                    size = Size(nodeWidth, box.height),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                )
            }

            if (centerNode != null) {
                drawRoundRect(
                    color = parseHexColor(centerNode.colorHex),
                    topLeft = Offset(centerX, poolTop),
                    size = Size(nodeWidth, poolHeight),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                )
            }

            rightBoxes.forEach { box ->
                val isSel = selectedNodeId == box.node.id
                drawRoundRect(
                    color = parseHexColor(box.node.colorHex).copy(alpha = if (selectedNodeId == null || isSel) 1f else 0.35f),
                    topLeft = Offset(rightX, box.top),
                    size = Size(nodeWidth, box.height),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Interactive two-column legend for crisp readability and tapping
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "资金流入",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.subtleText
                )
                leftNodes.forEach { node ->
                    SankeyNodePill(
                        node = node,
                        currencySymbol = currencySymbol,
                        selected = selectedNodeId == node.id,
                        onClick = { selectedNodeId = if (selectedNodeId == node.id) null else node.id }
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "资金去向",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.subtleText
                )
                rightNodes.forEach { node ->
                    SankeyNodePill(
                        node = node,
                        currencySymbol = currencySymbol,
                        selected = selectedNodeId == node.id,
                        onClick = { selectedNodeId = if (selectedNodeId == node.id) null else node.id }
                    )
                }
            }
        }
    }
}

@Composable
private fun SankeyNodePill(
    node: SankeyNode,
    currencySymbol: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val nodeColor = parseHexColor(node.colorHex)
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) nodeColor.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = if (selected) BorderStroke(1.dp, nodeColor) else null,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(nodeColor)
                )
                Text(
                    text = node.label,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = MoneyFormatter.formatCompact(abs(node.amountCents)).let { "$currencySymbol$it" },
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = nodeColor
            )
        }
    }
}
