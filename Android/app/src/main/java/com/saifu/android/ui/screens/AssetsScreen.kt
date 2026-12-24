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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.CreditScore
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saifu.android.ui.components.IconBadge
import com.saifu.android.ui.components.IconRegistry
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.theme.LocalSaifuStrings
import com.saifu.android.ui.theme.parseHexColor
import com.saifu.android.ui.viewmodel.AssetsViewModel
import com.saifu.domain.model.Account
import com.saifu.domain.model.AccountType
import com.saifu.domain.model.CreditCardStatus
import com.saifu.domain.model.NetWorthSummary
import com.saifu.domain.util.MoneyFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssetsScreen(
    viewModel: AssetsViewModel,
    onQuickTransfer: () -> Unit,
    onOpenInstallments: () -> Unit = {},
    onOpenReimbursements: () -> Unit = {},
    onOpenSavingsGoals: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = LocalSaifuColors.current
    val strings = LocalSaifuStrings.current
    var editingAccount by remember { mutableStateOf<Account?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text(strings.assetsTitle, fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = { showCreateDialog = true }) {
                        Icon(Icons.Rounded.Add, contentDescription = strings.addAccount)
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
            item(key = "net_worth_card") {
                NetWorthCard(
                    netWorth = state.netWorth,
                    onQuickTransfer = onQuickTransfer,
                    onAddAccount = { showCreateDialog = true }
                )
            }

            item(key = "quick_tools") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        QuickFeatureTile(
                            icon = Icons.Rounded.CreditScore,
                            title = strings.installmentsTitle,
                            subtitle = if (state.activeInstallmentCount > 0) {
                                "${state.activeInstallmentCount} · ${strings.installmentsSubtitle}"
                            } else {
                                strings.installmentsSubtitle
                            },
                            onClick = onOpenInstallments,
                            modifier = Modifier.weight(1f)
                        )
                        QuickFeatureTile(
                            icon = Icons.AutoMirrored.Rounded.ReceiptLong,
                            title = strings.reimbursementsTitle,
                            subtitle = if (state.pendingReimbursementCount > 0) {
                                "${state.pendingReimbursementCount}"
                            } else {
                                strings.reimbursementsTitle
                            },
                            onClick = onOpenReimbursements,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    QuickFeatureTile(
                        icon = Icons.Rounded.Savings,
                        title = strings.savingsGoalsTitle,
                        subtitle = if (state.activeSavingsGoalCount > 0) {
                            "${state.activeSavingsGoalCount} · ${strings.savingsGoalsSubtitle}"
                        } else {
                            strings.savingsGoalsSubtitle
                        },
                        onClick = onOpenSavingsGoals,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (state.assetAccounts.isNotEmpty()) {
                item(key = "asset_accounts") {
                    AccountSectionCard(
                        title = strings.cashAndInvestmentAccounts,
                        accounts = state.assetAccounts,
                        onEdit = { editingAccount = it }
                    )
                }
            }

            if (state.creditAccounts.isNotEmpty()) {
                item(key = "credit_accounts") {
                    CreditCardSectionCard(
                        accounts = state.creditAccounts,
                        statuses = state.creditCardStatuses,
                        onEdit = { editingAccount = it }
                    )
                }
            }

            if (state.archivedAccounts.isNotEmpty()) {
                item(key = "archived_accounts") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = colors.cardContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(vertical = 8.dp)) {
                            Text(
                                text = strings.archivedAccounts,
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.subtleText,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                            state.archivedAccounts.forEach { acc ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconBadge(iconKey = acc.iconKey, colorHex = "#64748B", size = 36.dp, iconSize = 18.dp)
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(acc.name, style = MaterialTheme.typography.bodyMedium, color = colors.subtleText)
                                        Text(
                                            MoneyFormatter.formatCents(acc.balanceCents),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = colors.subtleText
                                        )
                                    }
                                    TextButton(onClick = { viewModel.setArchived(acc.id, false) }) {
                                        Icon(Icons.Rounded.Unarchive, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(strings.restore)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        AccountEditorDialog(
            existing = null,
            onDismiss = { showCreateDialog = false },
            onSave = { form ->
                viewModel.saveAccount(
                    existing = null,
                    name = form.name,
                    type = form.type,
                    balanceCents = form.balanceCents,
                    iconKey = form.iconKey,
                    colorHex = form.colorHex,
                    includeInNetWorth = form.includeInNetWorth,
                    creditLimitCents = form.creditLimitCents,
                    billingDay = form.billingDay,
                    repaymentDay = form.repaymentDay,
                    reminderEnabled = form.reminderEnabled,
                    reminderDaysBefore = form.reminderDaysBefore
                )
                showCreateDialog = false
            },
            onArchive = null
        )
    }

    val toEdit = editingAccount
    if (toEdit != null) {
        AccountEditorDialog(
            existing = toEdit,
            onDismiss = { editingAccount = null },
            onSave = { form ->
                viewModel.saveAccount(
                    existing = toEdit,
                    name = form.name,
                    type = form.type,
                    balanceCents = form.balanceCents,
                    iconKey = form.iconKey,
                    colorHex = form.colorHex,
                    includeInNetWorth = form.includeInNetWorth,
                    creditLimitCents = form.creditLimitCents,
                    billingDay = form.billingDay,
                    repaymentDay = form.repaymentDay,
                    reminderEnabled = form.reminderEnabled,
                    reminderDaysBefore = form.reminderDaysBefore
                )
                editingAccount = null
            },
            onArchive = {
                viewModel.setArchived(toEdit.id, true)
                editingAccount = null
            }
        )
    }
}

@Composable
private fun QuickFeatureTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalSaifuColors.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = colors.cardContainer,
        border = BorderStroke(1.dp, colors.cardBorder),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = colors.subtleText)
            }
        }
    }
}

@Composable
private fun NetWorthCard(
    netWorth: NetWorthSummary,
    onQuickTransfer: () -> Unit,
    onAddAccount: () -> Unit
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
                text = strings.netWorth,
                style = MaterialTheme.typography.labelMedium,
                color = colors.heroSubtle
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = MoneyFormatter.formatCents(netWorth.netWorthCents),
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
                    Text(strings.totalAssets, style = MaterialTheme.typography.labelMedium, color = colors.heroSubtle)
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        MoneyFormatter.formatCents(netWorth.totalAssetsCents),
                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                        color = Color(0xFF6EE7B7),
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(strings.totalLiabilities, style = MaterialTheme.typography.labelMedium, color = colors.heroSubtle)
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        MoneyFormatter.formatCents(netWorth.totalLiabilitiesCents),
                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                        color = Color(0xFFFCA5A5),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Surface(
                    onClick = onQuickTransfer,
                    shape = RoundedCornerShape(12.dp),
                    color = Color.White.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.SwapHoriz,
                            contentDescription = null,
                            tint = colors.heroOnContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            strings.accountTransfer,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.heroOnContainer,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Surface(
                    onClick = onAddAccount,
                    shape = RoundedCornerShape(12.dp),
                    color = colors.heroOnContainer,
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.Add,
                            contentDescription = null,
                            tint = colors.heroContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            strings.addAccount,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.heroContainer,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountSectionCard(
    title: String,
    accounts: List<Account>,
    onEdit: (Account) -> Unit
) {
    val colors = LocalSaifuColors.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.cardContainer,
        border = BorderStroke(1.dp, colors.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(vertical = 8.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = colors.subtleText,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
            accounts.forEachIndexed { idx, acc ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEdit(acc) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconBadge(iconKey = acc.iconKey, colorHex = acc.colorHex, size = 40.dp, iconSize = 20.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(acc.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        val meta = buildString {
                            append(IconRegistry.accountTypeLabel(acc.type))
                            if (!acc.includeInNetWorth) append(" · 不计入净资产")
                        }
                        Text(meta, style = MaterialTheme.typography.labelMedium, color = colors.subtleText)
                    }
                    Text(
                        text = MoneyFormatter.formatCents(acc.balanceCents),
                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                        color = if (acc.balanceCents < 0L) colors.expense else MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (idx < accounts.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 68.dp, end = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    )
                }
            }
        }
    }
}

@Composable
private fun CreditCardSectionCard(
    accounts: List<Account>,
    statuses: Map<Long, CreditCardStatus>,
    onEdit: (Account) -> Unit
) {
    val colors = LocalSaifuColors.current
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = colors.cardContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(vertical = 8.dp)) {
            Text(
                text = "信用账户（点击配置额度、账单日与还款提醒）",
                style = MaterialTheme.typography.labelMedium,
                color = colors.subtleText,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
            accounts.forEachIndexed { idx, acc ->
                val status = statuses[acc.id]
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEdit(acc) }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(iconKey = acc.iconKey, colorHex = acc.colorHex, size = 40.dp, iconSize = 20.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(acc.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                val daysLeft = status?.daysUntilRepayment
                                if (daysLeft != null) {
                                    val urgent = daysLeft <= acc.reminderDaysBefore && (status.usedCreditCents > 0L)
                                    val badgeColor = if (urgent) colors.expense else MaterialTheme.colorScheme.primary
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = badgeColor.copy(alpha = 0.13f)
                                    ) {
                                        Text(
                                            text = if (daysLeft == 0) "今日还款" else "距还款 ${daysLeft}天",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = badgeColor,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            val scheduleMeta = buildList {
                                acc.billingDay?.let { add("账单日 ${it}日") }
                                acc.repaymentDay?.let { add("还款日 ${it}日") }
                                status?.interestFreeDaysToday?.let { add("今日刷卡免息 ${it}天") }
                                if (acc.reminderEnabled) add("已开提醒")
                            }.joinToString(" · ").ifEmpty { "信用卡 · 点击设置账单/还款日" }
                            Text(scheduleMeta, style = MaterialTheme.typography.labelSmall, color = colors.subtleText)
                        }
                        Text(
                            text = MoneyFormatter.formatCents(acc.balanceCents),
                            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                            color = if (acc.balanceCents < 0L) colors.expense else MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    val limit = acc.creditLimitCents?.takeIf { it > 0L }
                    if (limit != null && status != null) {
                        val ratio = (status.utilizationRatio ?: 0f).coerceIn(0f, 1f)
                        val barColor = when {
                            ratio >= 0.85f -> colors.expense
                            ratio >= 0.6f -> Color(0xFFD97706)
                            else -> MaterialTheme.colorScheme.primary
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { ratio },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = barColor,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "已用 ${MoneyFormatter.formatCompact(status.usedCreditCents)} / 额度 ${MoneyFormatter.formatCompact(limit)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.subtleText
                            )
                            Text(
                                text = "可用 ${MoneyFormatter.formatCompact(status.availableCreditCents ?: 0L)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.subtleText
                            )
                        }
                    }
                }
                if (idx < accounts.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 68.dp, end = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    )
                }
            }
        }
    }
}

private data class AccountEditorResult(
    val name: String,
    val type: AccountType,
    val balanceCents: Long,
    val iconKey: String,
    val colorHex: String,
    val includeInNetWorth: Boolean,
    val creditLimitCents: Long?,
    val billingDay: Int?,
    val repaymentDay: Int?,
    val reminderEnabled: Boolean,
    val reminderDaysBefore: Int
)

@Composable
private fun AccountEditorDialog(
    existing: Account?,
    onDismiss: () -> Unit,
    onSave: (AccountEditorResult) -> Unit,
    onArchive: (() -> Unit)?
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var type by remember { mutableStateOf(existing?.type ?: AccountType.DEBIT_CARD) }
    var balanceStr by remember {
        mutableStateOf(
            if (existing != null) MoneyFormatter.formatPlainYuan(existing.balanceCents) else "0.00"
        )
    }
    var iconKey by remember { mutableStateOf(existing?.iconKey ?: "bank") }
    var colorHex by remember { mutableStateOf(existing?.colorHex ?: "#0F766E") }
    var includeInNetWorth by remember { mutableStateOf(existing?.includeInNetWorth ?: true) }

    // Credit card settings
    var creditLimitStr by remember {
        mutableStateOf(existing?.creditLimitCents?.let { MoneyFormatter.formatPlainYuan(it) } ?: "")
    }
    var billingDayStr by remember { mutableStateOf(existing?.billingDay?.toString() ?: "") }
    var repaymentDayStr by remember { mutableStateOf(existing?.repaymentDay?.toString() ?: "") }
    var reminderEnabled by remember { mutableStateOf(existing?.reminderEnabled ?: false) }
    var reminderDaysBeforeStr by remember { mutableStateOf((existing?.reminderDaysBefore ?: 3).toString()) }

    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "新增账户" else "编辑账户") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; errorText = null },
                    label = { Text("账户名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = balanceStr,
                    onValueChange = { balanceStr = it; errorText = null },
                    label = { Text(if (existing == null) "期初余额（元，负债填负数）" else "当前余额校准（元）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )

                Text("账户类型", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(AccountType.entries) { t ->
                        FilterChip(
                            selected = type == t,
                            onClick = { type = t },
                            label = { Text(IconRegistry.accountTypeLabel(t)) }
                        )
                    }
                }

                if (type == AccountType.CREDIT_CARD) {
                    HorizontalDivider()
                    Text("信用卡进阶设置", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = creditLimitStr,
                        onValueChange = { creditLimitStr = it; errorText = null },
                        label = { Text("信用额度（元，可选）") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = billingDayStr,
                            onValueChange = { billingDayStr = it.filter(Char::isDigit).take(2); errorText = null },
                            label = { Text("账单日(1-31)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = repaymentDayStr,
                            onValueChange = { repaymentDayStr = it.filter(Char::isDigit).take(2); errorText = null },
                            label = { Text("还款日(1-31)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("开启还款到期本地提醒", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = reminderEnabled, onCheckedChange = { reminderEnabled = it })
                    }
                    if (reminderEnabled) {
                        OutlinedTextField(
                            value = reminderDaysBeforeStr,
                            onValueChange = { reminderDaysBeforeStr = it.filter(Char::isDigit).take(2) },
                            label = { Text("提前提醒天数（0-15天）") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                Text("图标", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(IconRegistry.accountIconKeys) { (key, _) ->
                        IconBadge(
                            iconKey = key,
                            colorHex = colorHex,
                            size = 36.dp,
                            iconSize = 18.dp,
                            filled = iconKey == key,
                            modifier = Modifier.clickable { iconKey = key }
                        )
                    }
                }

                Text("颜色", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(IconRegistry.colorHexPalette) { hex ->
                        val c = parseHexColor(hex)
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(c)
                                .then(
                                    if (colorHex == hex) Modifier.border(2.5.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    else Modifier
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
                    Text("计入净资产", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = includeInNetWorth, onCheckedChange = { includeInNetWorth = it })
                }

                if (errorText != null) {
                    Text(errorText!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                }

                if (onArchive != null) {
                    TextButton(onClick = onArchive) {
                        Icon(Icons.Rounded.Archive, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("归档此账户（保留历史流水）", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cents = MoneyFormatter.parseYuanToCents(balanceStr)
                val limitCents = if (type == AccountType.CREDIT_CARD && creditLimitStr.isNotBlank()) {
                    MoneyFormatter.parseYuanToCents(creditLimitStr)
                } else {
                    null
                }
                val bDay = if (type == AccountType.CREDIT_CARD && billingDayStr.isNotBlank()) billingDayStr.toIntOrNull() else null
                val rDay = if (type == AccountType.CREDIT_CARD && repaymentDayStr.isNotBlank()) repaymentDayStr.toIntOrNull() else null
                val remDays = (reminderDaysBeforeStr.toIntOrNull() ?: 3).coerceIn(0, 15)

                when {
                    name.isBlank() -> errorText = "请输入账户名称"
                    cents == null -> errorText = "请输入有效的金额（最多两位小数）"
                    type == AccountType.CREDIT_CARD && creditLimitStr.isNotBlank() && (limitCents == null || limitCents <= 0L) ->
                        errorText = "信用额度须为大于 0 的有效金额"
                    bDay != null && bDay !in 1..31 -> errorText = "账单日须在 1 至 31 之间"
                    rDay != null && rDay !in 1..31 -> errorText = "还款日须在 1 至 31 之间"
                    else -> onSave(
                        AccountEditorResult(
                            name = name,
                            type = type,
                            balanceCents = cents,
                            iconKey = iconKey,
                            colorHex = colorHex,
                            includeInNetWorth = includeInNetWorth,
                            creditLimitCents = limitCents,
                            billingDay = bDay,
                            repaymentDay = rDay,
                            reminderEnabled = type == AccountType.CREDIT_CARD && reminderEnabled,
                            reminderDaysBefore = remDays
                        )
                    )
                }
            }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
