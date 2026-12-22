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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saifu.android.ui.components.IconRegistry
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.theme.SaifuI18n
import com.saifu.android.ui.theme.parseHexColor
import com.saifu.android.ui.viewmodel.SharedLedgerViewModel
import com.saifu.domain.model.LedgerMember
import com.saifu.domain.model.MemberBalance
import com.saifu.domain.model.SettlementTransfer
import com.saifu.domain.util.MoneyFormatter
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharedLedgerScreen(
    viewModel: SharedLedgerViewModel,
    onOpenWebDavSettings: () -> Unit = {},
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = LocalSaifuColors.current
    val strings = SaifuI18n.strings
    val snackbarHostState = remember { SnackbarHostState() }

    var showAddMemberDialog by remember { mutableStateOf(false) }
    var editingMember by remember { mutableStateOf<LedgerMember?>(null) }
    var roomCodeInput by remember(state.ledger?.sharedRoomCode) {
        mutableStateOf(state.ledger?.sharedRoomCode.orEmpty())
    }
    var sharedEnabled by remember(state.ledger?.isShared) {
        mutableStateOf(state.ledger?.isShared ?: false)
    }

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
                title = {
                    Text(
                        text = state.ledger?.name?.let { "$it · 共享与分摊" } ?: strings.sharedLedgerTitle,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddMemberDialog = true }) {
                Icon(Icons.Rounded.PersonAdd, contentDescription = "添加成员")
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
            // Overview + WebDAV Shared Room Sync Card
            item(key = "shared_room_card") {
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
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("家庭 / 伴侣共享模式", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = "共同支出 ${state.sharedExpenseCount} 笔 · 累计 ${formatSignedCents(state.totalSharedExpenseCents, state.currencySymbol, showPlus = false)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.subtleText
                                )
                            }
                            Switch(
                                checked = sharedEnabled,
                                onCheckedChange = { checked ->
                                    sharedEnabled = checked
                                    viewModel.updateSharedSettings(checked, roomCodeInput)
                                }
                            )
                        }

                        if (sharedEnabled) {
                            OutlinedTextField(
                                value = roomCodeInput,
                                onValueChange = { roomCodeInput = it },
                                label = { Text("共享房间码（所有成员填入相同房间码）") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { viewModel.updateSharedSettings(true, roomCodeInput) },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("保存房间码")
                                }
                                Button(
                                    onClick = {
                                        if (state.webDavConfigured) {
                                            viewModel.syncSharedRoom()
                                        } else {
                                            onOpenWebDavSettings()
                                        }
                                    },
                                    enabled = !state.isSyncing,
                                    modifier = Modifier.weight(1.3f)
                                ) {
                                    if (state.isSyncing) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    } else {
                                        Icon(Icons.Rounded.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (state.webDavConfigured) strings.syncRoomNow else "配置 WebDAV")
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = null,
                                    tint = if (state.e2eeEnabled) colors.income else colors.subtleText,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = if (state.e2eeEnabled) {
                                        "独立隔离目录 shared/${state.ledger?.sharedRoomCode.orEmpty()}/，已启用 E2EE 端到端加密"
                                    } else {
                                        "同步仅包含此共享账本，不泄露其他私人账本（建议在 WebDAV 中开启 E2EE 加密）"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.subtleText
                                )
                            }
                        }
                    }
                }
            }

            // Minimal Settlements Card
            item(key = "settlements_card") {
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
                        Text("极简结算方案", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        if (state.settlements.isEmpty()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = colors.income, modifier = Modifier.size(20.dp))
                                Text(
                                    text = "当前所有成员账目已结清，无需转账。",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.subtleText
                                )
                            }
                        } else {
                            state.settlements.forEachIndexed { idx, transfer ->
                                SettlementTransferRow(
                                    transfer = transfer,
                                    symbol = state.currencySymbol,
                                    onSettle = { viewModel.recordSettlement(transfer) }
                                )
                                if (idx < state.settlements.lastIndex) {
                                    HorizontalDivider(color = colors.cardBorder.copy(alpha = 0.6f))
                                }
                            }
                        }
                    }
                }
            }

            // Member Net Balances Card
            item(key = "balances_card") {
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
                        Text("成员净应收 / 应付", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        if (state.balances.isEmpty()) {
                            Text(
                                text = "添加成员并在记账时选择「付款人与分摊」后，将自动统计每人垫付与应摊金额。",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.subtleText
                            )
                        } else {
                            state.balances.forEachIndexed { idx, balance ->
                                MemberBalanceRow(
                                    balance = balance,
                                    symbol = state.currencySymbol
                                )
                                if (idx < state.balances.lastIndex) {
                                    HorizontalDivider(color = colors.cardBorder.copy(alpha = 0.5f))
                                }
                            }
                        }
                    }
                }
            }

            // Active Members List
            item(key = "members_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "账本成员 (${state.activeMembers.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.subtleText,
                        fontWeight = FontWeight.SemiBold
                    )
                    TextButton(onClick = { showAddMemberDialog = true }) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("添加成员")
                    }
                }
            }

            items(state.activeMembers, key = { it.id }) { member ->
                MemberRowCard(
                    member = member,
                    onEdit = { editingMember = member },
                    onToggleArchive = { viewModel.setMemberArchived(member.id, true) },
                    onDelete = { viewModel.deleteMember(member.id) }
                )
            }

            if (state.archivedMembers.isNotEmpty()) {
                item(key = "archived_members_header") {
                    Text(
                        text = "已归档成员 (${state.archivedMembers.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.subtleText
                    )
                }
                items(state.archivedMembers, key = { it.id }) { member ->
                    MemberRowCard(
                        member = member,
                        onEdit = { editingMember = member },
                        onToggleArchive = { viewModel.setMemberArchived(member.id, false) },
                        onDelete = { viewModel.deleteMember(member.id) }
                    )
                }
            }
        }
    }

    if (showAddMemberDialog) {
        MemberEditorDialog(
            initial = null,
            onDismiss = { showAddMemberDialog = false },
            onConfirm = { name, colorHex, isOwner ->
                viewModel.addOrUpdateMember(
                    existing = null,
                    name = name,
                    avatarColorHex = colorHex,
                    isOwner = isOwner
                ) { showAddMemberDialog = false }
            }
        )
    }

    editingMember?.let { member ->
        MemberEditorDialog(
            initial = member,
            onDismiss = { editingMember = null },
            onConfirm = { name, colorHex, isOwner ->
                viewModel.addOrUpdateMember(
                    existing = member,
                    name = name,
                    avatarColorHex = colorHex,
                    isOwner = isOwner
                ) { editingMember = null }
            }
        )
    }
}

@Composable
private fun SettlementTransferRow(
    transfer: SettlementTransfer,
    symbol: String,
    onSettle: () -> Unit
) {
    val strings = SaifuI18n.strings
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MemberAvatar(name = transfer.fromMember.name, colorHex = transfer.fromMember.avatarColorHex, size = 30.dp)
        Text(transfer.fromMember.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Icon(
            Icons.AutoMirrored.Rounded.ArrowForward,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        MemberAvatar(name = transfer.toMember.name, colorHex = transfer.toMember.avatarColorHex, size = 30.dp)
        Text(
            transfer.toMember.name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = formatSignedCents(transfer.amountCents, symbol, showPlus = false),
                style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold
            )
            FilledTonalButton(
                onClick = onSettle,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                modifier = Modifier.height(30.dp)
            ) {
                Text(strings.settleNow, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun MemberBalanceRow(
    balance: MemberBalance,
    symbol: String
) {
    val colors = LocalSaifuColors.current
    val netColor = when {
        balance.netBalanceCents > 0L -> colors.income
        balance.netBalanceCents < 0L -> colors.expense
        else -> colors.subtleText
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MemberAvatar(name = balance.member.name, colorHex = balance.member.avatarColorHex, size = 34.dp)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(balance.member.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                text = "垫付 ${formatSignedCents(balance.totalPaidCents, symbol, showPlus = false)} · 应摊 ${formatSignedCents(balance.totalOwedCents, symbol, showPlus = false)}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.subtleText
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = formatSignedCents(balance.netBalanceCents, symbol, showPlus = true),
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = netColor
            )
            Text(
                text = when {
                    balance.netBalanceCents > 0L -> "应收"
                    balance.netBalanceCents < 0L -> "应付"
                    else -> "已平账"
                },
                style = MaterialTheme.typography.labelSmall,
                color = netColor
            )
        }
    }
}

@Composable
private fun MemberRowCard(
    member: LedgerMember,
    onEdit: () -> Unit,
    onToggleArchive: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = LocalSaifuColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.cardContainer,
        border = BorderStroke(1.dp, colors.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MemberAvatar(name = member.name, colorHex = member.avatarColorHex, size = 36.dp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(member.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    if (member.isOwner) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "本人/主理",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
            IconButton(onClick = onEdit) {
                Icon(Icons.Rounded.Edit, contentDescription = "编辑")
            }
            IconButton(onClick = onToggleArchive) {
                Icon(
                    imageVector = if (member.isArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
                    contentDescription = if (member.isArchived) "恢复" else "归档"
                )
            }
            if (!member.isOwner) {
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除", tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun MemberAvatar(
    name: String,
    colorHex: String,
    size: androidx.compose.ui.unit.Dp
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(parseHexColor(colorHex)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = name.trim().take(1).ifEmpty { "?" },
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun MemberEditorDialog(
    initial: LedgerMember?,
    onDismiss: () -> Unit,
    onConfirm: (name: String, colorHex: String, isOwner: Boolean) -> Unit
) {
    var name by remember(initial) { mutableStateOf(initial?.name ?: "") }
    var colorHex by remember(initial) { mutableStateOf(initial?.avatarColorHex ?: "#0F766E") }
    var isOwner by remember(initial) { mutableStateOf(initial?.isOwner ?: false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "添加共享成员" else "编辑成员") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("成员称呼（如：我、伴侣、室友A）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("头像颜色", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(IconRegistry.colorHexPalette, key = { it }) { hex ->
                        Box(
                            modifier = Modifier
                                .size(28.dp)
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("标记为本机默认付款人（本人）", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = isOwner, onCheckedChange = { isOwner = it })
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim(), colorHex, isOwner) },
                enabled = name.isNotBlank()
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

private fun formatSignedCents(cents: Long, symbol: String, showPlus: Boolean): String {
    val plain = MoneyFormatter.formatPlainYuan(abs(cents))
    val sign = when {
        cents < 0L -> "-"
        cents > 0L && showPlus -> "+"
        else -> ""
    }
    return "$sign$symbol$plain"
}
