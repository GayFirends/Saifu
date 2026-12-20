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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.viewmodel.LedgerManagementViewModel
import com.saifu.domain.model.Ledger
import com.saifu.domain.model.Transaction

private val LEDGER_COLOR_HEX_OPTIONS = listOf(
    "#1E88E5",
    "#43A047",
    "#FB8C00",
    "#E53935",
    "#8E24AA",
    "#00897B"
)

private val COMMON_CURRENCIES = listOf("CNY", "USD", "HKD", "JPY")

private fun parseColorHex(hex: String): Color =
    runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color(0xFF1E88E5))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LedgerManagementScreen(
    viewModel: LedgerManagementViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val colors = LocalSaifuColors.current
    val snackbarHostState = remember { SnackbarHostState() }

    var editingLedger by remember { mutableStateOf<Ledger?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.message) {
        state.message?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("多账本管理") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreateDialog = true }) {
                Icon(Icons.Rounded.Add, contentDescription = "新建账本")
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    text = "点击任意账本即可切换当前账本，不同账本的流水相互隔离。",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.subtleText
                )
            }

            items(state.activeLedgers, key = { it.id }) { ledger ->
                val isSelected = ledger.id == state.activeLedgerId
                val txCount = state.transactionCounts[ledger.id] ?: 0
                LedgerCard(
                    ledger = ledger,
                    txCount = txCount,
                    isSelected = isSelected,
                    onSelect = { viewModel.selectLedger(ledger.id) },
                    onEdit = { editingLedger = ledger },
                    onToggleArchive = { viewModel.setArchived(ledger.id, true) }
                )
            }

            if (state.archivedLedgers.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "已归档账本",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.subtleText
                    )
                }
                items(state.archivedLedgers, key = { it.id }) { ledger ->
                    val txCount = state.transactionCounts[ledger.id] ?: 0
                    LedgerCard(
                        ledger = ledger,
                        txCount = txCount,
                        isSelected = false,
                        onSelect = {},
                        onEdit = { editingLedger = ledger },
                        onToggleArchive = { viewModel.setArchived(ledger.id, false) }
                    )
                }
            }
        }
    }

    if (showCreateDialog) {
        LedgerEditorDialog(
            initial = null,
            onDismiss = { showCreateDialog = false },
            onConfirm = { name, currency, colorHex ->
                viewModel.saveLedger(
                    existing = null,
                    name = name,
                    iconKey = "book",
                    colorHex = colorHex,
                    baseCurrencyCode = currency
                ) { showCreateDialog = false }
            }
        )
    }

    editingLedger?.let { ledger ->
        LedgerEditorDialog(
            initial = ledger,
            onDismiss = { editingLedger = null },
            onConfirm = { name, currency, colorHex ->
                viewModel.saveLedger(
                    existing = ledger,
                    name = name,
                    iconKey = ledger.iconKey,
                    colorHex = colorHex,
                    baseCurrencyCode = currency
                ) { editingLedger = null }
            }
        )
    }
}

@Composable
private fun LedgerCard(
    ledger: Ledger,
    txCount: Int,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onToggleArchive: () -> Unit
) {
    val colors = LocalSaifuColors.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !ledger.isArchived, onClick = onSelect),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            } else {
                colors.cardContainer
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(parseColorHex(ledger.colorHex)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = ledger.name.take(1),
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = ledger.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (isSelected) {
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "当前账本",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Text(
                    text = "本位币 ${ledger.baseCurrencyCode} · $txCount 笔流水",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.subtleText
                )
            }
            IconButton(onClick = onEdit) {
                Icon(Icons.Rounded.Edit, contentDescription = "编辑账本")
            }
            if (ledger.id != Transaction.DEFAULT_LEDGER_ID) {
                IconButton(onClick = onToggleArchive) {
                    Icon(
                        imageVector = if (ledger.isArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
                        contentDescription = if (ledger.isArchived) "恢复账本" else "归档账本"
                    )
                }
            }
        }
    }
}

@Composable
private fun LedgerEditorDialog(
    initial: Ledger?,
    onDismiss: () -> Unit,
    onConfirm: (name: String, currency: String, colorHex: String) -> Unit
) {
    var name by remember(initial) { mutableStateOf(initial?.name ?: "") }
    var currency by remember(initial) { mutableStateOf(initial?.baseCurrencyCode ?: "CNY") }
    var colorHex by remember(initial) { mutableStateOf(initial?.colorHex ?: LEDGER_COLOR_HEX_OPTIONS.first()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新建账本" else "编辑账本") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("账本名称（如：家庭账本、旅行账本）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("本位币", style = MaterialTheme.typography.labelMedium)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    COMMON_CURRENCIES.forEach { code ->
                        FilterChip(
                            selected = currency == code,
                            onClick = { currency = code },
                            label = { Text(code) }
                        )
                    }
                }
                Text("标识颜色", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LEDGER_COLOR_HEX_OPTIONS.forEach { hex ->
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(parseColorHex(hex))
                                .clickable { colorHex = hex },
                            contentAlignment = Alignment.Center
                        ) {
                            if (colorHex.equals(hex, ignoreCase = true)) {
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(Color.White)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim(), currency, colorHex) },
                enabled = name.isNotBlank()
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}
