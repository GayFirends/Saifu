package com.saifu.android.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.theme.parseHexColor
import com.saifu.domain.model.CategoryStat
import com.saifu.domain.model.TrendBucket
import com.saifu.domain.util.MoneyFormatter

@Composable
fun CategoryDonutChart(
    stats: List<CategoryStat>,
    totalAmountCents: Long,
    centerTitle: String,
    selectedIndex: Int?,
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
                text = MoneyFormatter.formatCents(selectedStat?.amountCents ?: totalAmountCents),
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
                    "${active.label}：${MoneyFormatter.formatCents(active.amountCents)}"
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
