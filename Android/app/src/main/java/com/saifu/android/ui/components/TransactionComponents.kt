package com.saifu.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.theme.parseHexColor
import com.saifu.domain.model.ReimbursementStatus
import com.saifu.domain.model.TransactionDetail
import com.saifu.domain.model.TransactionType
import com.saifu.domain.util.MoneyFormatter
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun MonthSelectorRow(
    yearMonth: YearMonth,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onPrevious) {
            Icon(Icons.Rounded.ChevronLeft, contentDescription = "上个月")
        }
        Text(
            text = "${yearMonth.year}年${yearMonth.monthValue}月",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        IconButton(onClick = onNext) {
            Icon(Icons.Rounded.ChevronRight, contentDescription = "下个月")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TransactionItemRow(
    detail: TransactionDetail,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalSaifuColors.current
    val tx = detail.transaction
    val timeText = Instant.ofEpochMilli(tx.occurredAtEpochMs)
        .atZone(ZoneId.systemDefault())
        .format(TIME_FMT)

    val title = when (tx.type) {
        TransactionType.TRANSFER -> {
            val from = detail.account?.name ?: "账户"
            val to = detail.toAccount?.name ?: "账户"
            "$from → $to"
        }
        TransactionType.REFUND -> {
            val prefix = if (tx.isReimbursementInflow) "报销入账" else "退款"
            "$prefix · ${detail.categoryDisplayName}"
        }
        TransactionType.EXPENSE, TransactionType.INCOME -> detail.categoryDisplayName
    }

    val iconKey = when (tx.type) {
        TransactionType.TRANSFER -> "transfer"
        TransactionType.REFUND -> "refund"
        TransactionType.EXPENSE, TransactionType.INCOME -> detail.category?.iconKey ?: "other"
    }
    val colorHex = when (tx.type) {
        TransactionType.TRANSFER -> "#2563EB"
        TransactionType.REFUND -> "#10B981"
        TransactionType.EXPENSE, TransactionType.INCOME -> detail.category?.colorHex ?: "#64748B"
    }

    val subtitleParts = buildList {
        if (tx.note.isNotBlank()) add(tx.note)
        if (tx.type != TransactionType.TRANSFER) {
            detail.account?.name?.let { add(it) }
        }
        add(timeText)
    }

    val (amountText, amountColor) = when (tx.type) {
        TransactionType.EXPENSE -> "-${MoneyFormatter.formatCents(tx.amountCents)}" to colors.expense
        TransactionType.INCOME -> "+${MoneyFormatter.formatCents(tx.amountCents)}" to colors.income
        TransactionType.REFUND -> "+${MoneyFormatter.formatCents(tx.amountCents)}" to colors.income
        TransactionType.TRANSFER -> MoneyFormatter.formatCents(tx.amountCents) to colors.transfer
    }

    val hasBadges = detail.tags.isNotEmpty() ||
        (tx.type == TransactionType.EXPENSE && tx.reimbursementStatus != ReimbursementStatus.NONE) ||
        (tx.type == TransactionType.EXPENSE && detail.refundedCents > 0L) ||
        tx.attachmentPaths.isNotEmpty() ||
        tx.recurringRuleId != null ||
        tx.installmentPlanId != null

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconBadge(iconKey = iconKey, colorHex = colorHex, size = 40.dp, iconSize = 20.dp)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitleParts.joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = colors.subtleText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (hasBadges) {
                Spacer(modifier = Modifier.height(4.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (tx.type == TransactionType.EXPENSE) {
                        when (tx.reimbursementStatus) {
                            ReimbursementStatus.PENDING -> CompactBadge("待报销", Color(0xFFD97706))
                            ReimbursementStatus.REIMBURSED -> CompactBadge("已报销", Color(0xFF0F766E))
                            ReimbursementStatus.NONE -> Unit
                        }
                        if (detail.refundedCents > 0L && tx.reimbursementStatus != ReimbursementStatus.REIMBURSED) {
                            CompactBadge(
                                "已退 ${MoneyFormatter.formatCompact(detail.refundedCents)}",
                                Color(0xFF059669)
                            )
                        }
                    }
                    if (tx.recurringRuleId != null) {
                        CompactBadge("周期", Color(0xFF6366F1))
                    }
                    if (tx.installmentPlanId != null) {
                        CompactBadge("分期", Color(0xFF8B5CF6))
                    }
                    detail.tags.take(2).forEach { tag ->
                        CompactBadge("#${tag.name}", parseHexColor(tag.colorHex))
                    }
                    if (detail.tags.size > 2) {
                        CompactBadge("+${detail.tags.size - 2}", colors.subtleText)
                    }
                    if (tx.attachmentPaths.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Image,
                                    contentDescription = "附件图片",
                                    tint = colors.subtleText,
                                    modifier = Modifier.size(11.dp)
                                )
                                if (tx.attachmentPaths.size > 1) {
                                    Spacer(modifier = Modifier.width(2.dp))
                                    Text(
                                        text = "${tx.attachmentPaths.size}",
                                        fontSize = 10.sp,
                                        color = colors.subtleText
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = amountText,
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                color = amountColor,
                fontWeight = FontWeight.SemiBold
            )
            if (tx.type == TransactionType.EXPENSE && detail.refundedCents > 0L) {
                Text(
                    text = "净 ${MoneyFormatter.formatCompact(detail.netExpenseCents)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = colors.subtleText
                )
            }
        }
    }
}

@Composable
private fun CompactBadge(text: String, tint: Color) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = tint.copy(alpha = 0.12f)
    ) {
        Text(
            text = text,
            fontSize = 10.sp,
            lineHeight = 14.sp,
            color = tint,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
        )
    }
}

@Composable
fun EmptyStateCard(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val colors = LocalSaifuColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.cardContainer,
        border = BorderStroke(1.dp, colors.cardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 34.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.subtleText
            )
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.height(18.dp))
                Button(
                    onClick = onAction,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(actionLabel, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
