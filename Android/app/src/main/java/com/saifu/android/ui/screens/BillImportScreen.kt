package com.saifu.android.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.saifu.android.system.BillFileReader
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.viewmodel.BillImportViewModel
import com.saifu.domain.model.BillImportSource
import com.saifu.domain.model.CategoryType
import com.saifu.domain.model.ImportedBillItem
import com.saifu.domain.model.TransactionType
import com.saifu.domain.util.MoneyFormatter
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val BILL_TIME_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BillImportScreen(
    viewModel: BillImportViewModel,
    onSuppressAutoLock: () -> Unit,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val colors = LocalSaifuColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var editingCategoryItem by remember { mutableStateOf<ImportedBillItem?>(null) }

    val openCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val readResult = BillFileReader.readCsvText(context, uri)
                readResult.fold(
                    onSuccess = { csvText -> viewModel.parseCsvText(csvText) },
                    onFailure = { e -> snackbarHostState.showSnackbar("读取文件失败：${e.message}") }
                )
            }
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessage()
        }
    }

    val parsedItems = state.parseResult?.items.orEmpty()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("微信 / 支付宝账单导入") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        },
        bottomBar = {
            if (parsedItems.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "已选 ${state.selectedExternalIds.size} / ${parsedItems.size} 条",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { viewModel.importSelected() },
                        enabled = !state.isImporting && state.selectedExternalIds.isNotEmpty()
                    ) {
                        Text(if (state.isImporting) "导入中..." else "导入已选")
                    }
                }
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
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = colors.cardContainer)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "支持自动识别微信支付账单 (UTF-8) 与支付宝账单 (GBK/UTF-8) CSV 文件，自动匹配分类并按交易单号去重。",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.subtleText
                        )
                        OutlinedButton(
                            onClick = {
                                onSuppressAutoLock()
                                openCsvLauncher.launch(arrayOf("text/*", "application/csv", "application/octet-stream"))
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.FileUpload, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("选择 CSV 账单文件")
                        }
                    }
                }
            }

            if (state.ledgers.isNotEmpty()) {
                item {
                    Text("导入目标账本", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.ledgers, key = { it.id }) { ledger ->
                            FilterChip(
                                selected = state.targetLedgerId == ledger.id,
                                onClick = { viewModel.selectTargetLedger(ledger.id) },
                                label = { Text(ledger.name) }
                            )
                        }
                    }
                }
            }

            if (state.accounts.isNotEmpty()) {
                item {
                    Text("默认入账/扣款账户", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.accounts, key = { it.id }) { acc ->
                            FilterChip(
                                selected = state.targetAccountId == acc.id,
                                onClick = { viewModel.selectTargetAccount(acc.id) },
                                label = { Text(acc.name) }
                            )
                        }
                    }
                }
            }

            state.parseResult?.let { parse ->
                if (parsedItems.isNotEmpty()) {
                    item {
                        val sourceLabel = when (parse.source) {
                            BillImportSource.WECHAT -> "微信支付账单"
                            BillImportSource.ALIPAY -> "支付宝账单"
                            BillImportSource.APPLE_CARD -> "Apple Card 账单"
                            BillImportSource.BANK_CSV -> "银行流水 CSV"
                            BillImportSource.BANK_PDF -> "银行对账单 PDF"
                            BillImportSource.CUSTOM_CSV -> "自定义 CSV 模板"
                            BillImportSource.UNKNOWN -> "通用 CSV"
                        }
                        Text(
                            text = "$sourceLabel · 共 ${parsedItems.size} 条（重复 ${parse.duplicateCount} 条）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    items(parsedItems, key = { it.externalId }) { item ->
                        val checked = item.externalId in state.selectedExternalIds
                        val dateStr = Instant.ofEpochMilli(item.occurredAtEpochMs)
                            .atZone(ZoneId.systemDefault())
                            .format(BILL_TIME_FMT)
                        val amountColor = if (item.type == TransactionType.INCOME) colors.income else colors.expense
                        val sign = if (item.type == TransactionType.INCOME) "+" else "-"

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.toggleItem(item.externalId) },
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = colors.cardContainer)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { viewModel.toggleItem(item.externalId) }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    val effectiveCatId = if (item.externalId in state.categoryOverrides) {
                                        state.categoryOverrides[item.externalId]
                                    } else {
                                        item.suggestedCategoryId
                                    }
                                    val catName = state.categories.find { it.id == effectiveCatId }?.name ?: "未分类"
                                    Text(
                                        text = item.counterparty.ifBlank { item.note }.ifBlank { "未知商户" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = buildString {
                                                append(dateStr)
                                                if (item.isDuplicate) append(" · 疑似重复")
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (item.isDuplicate) colors.warning else colors.subtleText
                                        )
                                        Text(
                                            text = "[$catName]",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.clickable { editingCategoryItem = item }
                                        )
                                    }
                                }
                                Text(
                                    text = "$sign${MoneyFormatter.formatCents(item.amountCents)}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = amountColor
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    editingCategoryItem?.let { item ->
        val matchingType = if (item.type == TransactionType.INCOME) CategoryType.INCOME else CategoryType.EXPENSE
        val candidates = state.categories.filter { it.type == matchingType }
        AlertDialog(
            onDismissRequest = { editingCategoryItem = null },
            title = { Text("修改分类") },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(candidates, key = { it.id }) { cat ->
                        Text(
                            text = cat.name,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.overrideCategory(item.externalId, cat.id)
                                    editingCategoryItem = null
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { editingCategoryItem = null }) { Text("取消") }
            }
        )
    }
}
