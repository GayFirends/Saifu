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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saifu.android.ui.components.EmptyStateCard
import com.saifu.android.ui.components.IconBadge
import com.saifu.android.ui.components.TransactionItemRow
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.viewmodel.ReimbursementViewModel
import com.saifu.domain.model.Account
import com.saifu.domain.model.AccountType
import com.saifu.domain.model.TransactionDetail
import com.saifu.domain.util.MoneyFormatter
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val REIMB_DATE_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReimbursementScreen(
    viewModel: ReimbursementViewModel,
    onNavigateBack: () -> Unit,
    onEditTransaction: (Long) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = LocalSaifuColors.current
    val snackbarHostState = remember { SnackbarHostState() }

    var showPendingTab by remember { mutableStateOf(true) }
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }
    var singleTarget by remember { mutableStateOf<TransactionDetail?>(null) }
    var showBatchDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.message) {
        val msg = state.message
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessage()
        }
    }

    // Drop selections that are no longer pending
    LaunchedEffect(state.pendingItems) {
        val pendingIdSet = state.pendingItems.map { it.transaction.id }.toSet()
        selectedIds = selectedIds.intersect(pendingIdSet)
    }

    val selectedDetails = remember(state.pendingItems, selectedIds) {
        state.pendingItems.filter { it.transaction.id in selectedIds }
    }
    val selectedTotalCents = remember(selectedDetails) {
        selectedDetails.sumOf { it.netExpenseCents }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                title = { Text("报销管理", fontWeight = FontWeight.Bold) }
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
            item(key = "kpi") {
                val gradient = Brush.linearGradient(listOf(Color(0xFF0F766E), Color(0xFF0D9488)))
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.Transparent,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .background(gradient)
                            .padding(18.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text("待报销总额", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.8f))
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    MoneyFormatter.formatCents(state.summary.pendingTotalCents),
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "${state.summary.pendingCount} 笔待核销",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.85f)
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("累计已报销", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.8f))
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    MoneyFormatter.formatCents(state.summary.reimbursedTotalCents),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = Color(0xFF99F6E4),
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    "${state.summary.reimbursedCount} 笔已入账",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.85f)
                                )
                            }
                        }
                    }
                }
            }

            item(key = "tabs") {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = showPendingTab,
                        onClick = { showPendingTab = true },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                        icon = {}
                    ) { Text("待报销 (${state.pendingItems.size})") }
                    SegmentedButton(
                        selected = !showPendingTab,
                        onClick = { showPendingTab = false },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                        icon = {}
                    ) { Text("已报销 (${state.reimbursedItems.size})") }
                }
            }

            if (showPendingTab) {
                if (state.pendingItems.isEmpty()) {
                    item(key = "empty_pending") {
                        EmptyStateCard(
                            title = "暂无待报销账单",
                            subtitle = "记一笔支出时点亮「可报销」标签，即可在此集中追踪并一键入账核销"
                        )
                    }
                } else {
                    item(key = "batch_bar") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val allSelected = selectedIds.size == state.pendingItems.size
                            TextButton(onClick = {
                                selectedIds = if (allSelected) emptySet()
                                else state.pendingItems.map { it.transaction.id }.toSet()
                            }) {
                                Text(if (allSelected) "取消全选" else "全选 (${state.pendingItems.size})")
                            }
                            Button(
                                enabled = selectedDetails.isNotEmpty(),
                                onClick = { showBatchDialog = true }
                            ) {
                                Text(
                                    if (selectedDetails.isEmpty()) "批量报销"
                                    else "批量报销 (${selectedDetails.size}笔 · ${MoneyFormatter.formatCompact(selectedTotalCents)})"
                                )
                            }
                        }
                    }

                    items(state.pendingItems, key = { it.transaction.id }) { detail ->
                        val tx = detail.transaction
                        val checked = tx.id in selectedIds
                        val dateStr = Instant.ofEpochMilli(tx.occurredAtEpochMs)
                            .atZone(ZoneId.systemDefault())
                            .format(REIMB_DATE_FMT)
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = colors.cardContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onEditTransaction(tx.id) }
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { isChecked ->
                                        selectedIds = if (isChecked) selectedIds + tx.id else selectedIds - tx.id
                                    }
                                )
                                IconBadge(
                                    iconKey = detail.category?.iconKey ?: "other",
                                    colorHex = detail.category?.colorHex ?: "#64748B",
                                    size = 36.dp,
                                    iconSize = 18.dp
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = detail.categoryDisplayName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val sub = buildList {
                                        if (tx.note.isNotBlank()) add(tx.note)
                                        detail.account?.name?.let { add(it) }
                                        add(dateStr)
                                    }.joinToString(" · ")
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.subtleText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = MoneyFormatter.formatCents(detail.netExpenseCents),
                                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                                        color = colors.expense,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    TextButton(
                                        onClick = { singleTarget = detail },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                    ) {
                                        Text("报销入账", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                if (state.reimbursedItems.isEmpty()) {
                    item(key = "empty_reimbursed") {
                        EmptyStateCard(
                            title = "暂无已报销记录",
                            subtitle = "完成报销入账后，历史记录会展示在这里"
                        )
                    }
                } else {
                    item(key = "reimbursed_list") {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = colors.cardContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column {
                                state.reimbursedItems.forEachIndexed { idx, detail ->
                                    TransactionItemRow(
                                        detail = detail,
                                        onClick = { onEditTransaction(detail.transaction.id) }
                                    )
                                    if (idx < state.reimbursedItems.lastIndex) {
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

    val single = singleTarget
    if (single != null) {
        SingleReimburseDialog(
            detail = single,
            accounts = state.activeAccounts,
            onDismiss = { singleTarget = null },
            onConfirm = { amountCents, targetAccountId, note ->
                viewModel.reimburseSingle(
                    expenseId = single.transaction.id,
                    targetAccountId = targetAccountId,
                    amountCents = amountCents,
                    occurredAtEpochMs = System.currentTimeMillis(),
                    note = note
                ) {
                    singleTarget = null
                }
            }
        )
    }

    if (showBatchDialog && selectedDetails.isNotEmpty()) {
        BatchReimburseDialog(
            count = selectedDetails.size,
            totalCents = selectedTotalCents,
            accounts = state.activeAccounts,
            onDismiss = { showBatchDialog = false },
            onConfirm = { targetAccountId, note ->
                viewModel.reimburseBatch(
                    items = selectedDetails,
                    targetAccountId = targetAccountId,
                    occurredAtEpochMs = System.currentTimeMillis(),
                    note = note
                ) {
                    selectedIds = emptySet()
                    showBatchDialog = false
                }
            }
        )
    }
}

@Composable
private fun SingleReimburseDialog(
    detail: TransactionDetail,
    accounts: List<Account>,
    onDismiss: () -> Unit,
    onConfirm: (amountCents: Long, targetAccountId: Long, note: String) -> Unit
) {
    val maxCents = detail.netExpenseCents
    val defaultAccId = accounts.firstOrNull { it.type != AccountType.CREDIT_CARD }?.id
        ?: accounts.firstOrNull()?.id ?: 0L
    var amountStr by remember { mutableStateOf(MoneyFormatter.formatPlainYuan(maxCents)) }
    var targetAccountId by remember { mutableStateOf(defaultAccId) }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("确认报销入账") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "${detail.categoryDisplayName} · 待报销 ${MoneyFormatter.formatCents(maxCents)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalSaifuColors.current.subtleText
                )
                OutlinedTextField(
                    value = amountStr,
                    onValueChange = { amountStr = it; error = null },
                    label = { Text("实际到账金额（元）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("报销收款账户", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(accounts, key = { it.id }) { acc ->
                        FilterChip(
                            selected = targetAccountId == acc.id,
                            onClick = { targetAccountId = acc.id },
                            label = { Text(acc.name) }
                        )
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cents = MoneyFormatter.parseYuanToCents(amountStr)
                when {
                    cents == null || cents <= 0L -> error = "请输入大于 0 的有效金额"
                    cents > maxCents -> error = "报销金额不能超过待报销金额 ${MoneyFormatter.formatCents(maxCents)}"
                    targetAccountId <= 0L -> error = "请选择收款账户"
                    else -> onConfirm(cents, targetAccountId, note)
                }
            }) { Text("确认入账") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun BatchReimburseDialog(
    count: Int,
    totalCents: Long,
    accounts: List<Account>,
    onDismiss: () -> Unit,
    onConfirm: (targetAccountId: Long, note: String) -> Unit
) {
    val defaultAccId = accounts.firstOrNull { it.type != AccountType.CREDIT_CARD }?.id
        ?: accounts.firstOrNull()?.id ?: 0L
    var targetAccountId by remember { mutableStateOf(defaultAccId) }
    var note by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("批量报销入账 ($count 笔)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "共 ${MoneyFormatter.formatCents(totalCents)}，将按每笔待报销金额逐笔入账到所选收款账户，并自动冲减对应支出分类。",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalSaifuColors.current.subtleText
                )
                Text("报销收款账户", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(accounts, key = { it.id }) { acc ->
                        FilterChip(
                            selected = targetAccountId == acc.id,
                            onClick = { targetAccountId = acc.id },
                            label = { Text(acc.name) }
                        )
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("统一备注（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = targetAccountId > 0L,
                onClick = { onConfirm(targetAccountId, note) }
            ) { Text("确认批量入账") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
