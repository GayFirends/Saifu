package com.saifu.android.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.saifu.android.system.BillFileReader
import com.saifu.android.system.ReceiptOcrService
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.viewmodel.BillImportViewModel
import com.saifu.domain.model.BillImportSource
import com.saifu.domain.model.CategoryType
import com.saifu.domain.model.CsvTablePreview
import com.saifu.domain.model.CustomCsvMappingTemplate
import com.saifu.domain.model.ImportedBillItem
import com.saifu.domain.model.TransactionType
import com.saifu.domain.util.CurrencyConverter
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

private val BILL_TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BillImportScreen(
    viewModel: BillImportViewModel,
    receiptOcrService: ReceiptOcrService? = null,
    onSuppressAutoLock: () -> Unit,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val colors = LocalSaifuColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var editingCategoryItem by remember { mutableStateOf<ImportedBillItem?>(null) }
    var showCustomMappingSheet by remember { mutableStateOf(false) }

    val openCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val fileName = BillFileReader.getDisplayName(context, uri)
                if (BillFileReader.isPdfUri(context, uri) && receiptOcrService != null) {
                    viewModel.setParsingFile(true)
                    val readResult = BillFileReader.readBankPdfText(context, uri, receiptOcrService)
                    viewModel.setParsingFile(false)
                    readResult.fold(
                        onSuccess = { text -> viewModel.parseBankPdfText(text, fileName) },
                        onFailure = { e -> snackbarHostState.showSnackbar("解析 PDF 失败：${e.message}") }
                    )
                } else {
                    val readResult = BillFileReader.readCsvText(context, uri)
                    readResult.fold(
                        onSuccess = { csvText -> viewModel.parseCsvText(csvText, fileName) },
                        onFailure = { e -> snackbarHostState.showSnackbar("读取文件失败：${e.message}") }
                    )
                }
            }
        }
    }

    val openPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            if (receiptOcrService == null) {
                scope.launch { snackbarHostState.showSnackbar("离线 PDF OCR 服务未就绪") }
                return@rememberLauncherForActivityResult
            }
            scope.launch {
                viewModel.setParsingFile(true)
                val fileName = BillFileReader.getDisplayName(context, uri)
                val readResult = BillFileReader.readBankPdfText(context, uri, receiptOcrService)
                viewModel.setParsingFile(false)
                readResult.fold(
                    onSuccess = { text -> viewModel.parseBankPdfText(text, fileName) },
                    onFailure = { e -> snackbarHostState.showSnackbar("解析 PDF 失败：${e.message}") }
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
                title = { Text("多平台账单导入") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        },
        bottomBar = {
            if (parsedItems.isNotEmpty()) {
                Surface(tonalElevation = 3.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "已选 ${state.selectedExternalIds.size} / ${parsedItems.size} 条",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "保留各笔原币种并按交易指纹自动去重",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.subtleText
                            )
                        }
                        Button(
                            onClick = { viewModel.importSelected() },
                            enabled = !state.isImporting && state.selectedExternalIds.isNotEmpty()
                        ) {
                            Text(if (state.isImporting) "导入中..." else "导入已选")
                        }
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
            // 1. Source Picker Card
            item(key = "upload_card") {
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
                            text = "本地离线解析微信支付、支付宝、Apple Card、各大银行流水 CSV 及银行 PDF 对账单；非常规表格支持自定义列映射模板。",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.subtleText
                        )
                        if (state.lastFileName.isNotBlank()) {
                            Text(
                                text = "当前文件：${state.lastFileName}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    onSuppressAutoLock()
                                    openCsvLauncher.launch(
                                        arrayOf("text/*", "application/csv", "application/vnd.ms-excel", "application/octet-stream")
                                    )
                                },
                                enabled = !state.isParsingFile,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("导入 CSV", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = {
                                    onSuppressAutoLock()
                                    openPdfLauncher.launch(arrayOf("application/pdf"))
                                },
                                enabled = !state.isParsingFile && receiptOcrService != null,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("银行 PDF", maxLines = 1)
                            }
                        }

                        if (state.isParsingFile) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(top = 4.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text(
                                    text = "正在本地解析文件（PDF 将逐页离线 OCR 提取文本）...",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.subtleText
                                )
                            }
                        }
                    }
                }
            }

            // 2. Custom CSV Mapping Template Bar (shown whenever a CSV file is loaded)
            if (state.csvPreview != null) {
                item(key = "custom_template_bar") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = colors.cardContainer,
                        border = BorderStroke(
                            1.dp,
                            if (state.parseResult?.source == BillImportSource.UNKNOWN) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                colors.cardBorder
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "自定义 CSV 列映射模板",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "已检测 ${state.csvPreview!!.headers.size} 列 · ${state.csvPreview!!.totalDataRows} 行数据",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.subtleText
                                    )
                                }
                                OutlinedButton(onClick = { showCustomMappingSheet = true }) {
                                    Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("配置列映射")
                                }
                            }

                            if (state.savedTemplates.isNotEmpty()) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(state.savedTemplates, key = { it.id }) { tpl ->
                                        FilterChip(
                                            selected = state.activeTemplateId == tpl.id,
                                            onClick = { viewModel.parseWithTemplate(tpl, saveTemplate = false) },
                                            label = { Text(tpl.name) },
                                            trailingIcon = {
                                                Icon(
                                                    imageVector = Icons.Rounded.DeleteOutline,
                                                    contentDescription = "删除模板",
                                                    modifier = Modifier
                                                        .size(16.dp)
                                                        .clickable { viewModel.deleteTemplate(tpl.id) }
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Target Ledger selector
            if (state.ledgers.isNotEmpty()) {
                item(key = "ledger_selector") {
                    Text("导入目标账本", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.ledgers, key = { it.id }) { ledger ->
                            FilterChip(
                                selected = state.targetLedgerId == ledger.id,
                                onClick = { viewModel.selectTargetLedger(ledger.id) },
                                label = { Text("${ledger.name} (${ledger.baseCurrencyCode})") }
                            )
                        }
                    }
                }
            }

            // 4. Target Account selector
            if (state.accounts.isNotEmpty()) {
                item(key = "account_selector") {
                    Text("默认入账/扣款账户", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.accounts, key = { it.id }) { acc ->
                            FilterChip(
                                selected = state.targetAccountId == acc.id,
                                onClick = { viewModel.selectTargetAccount(acc.id) },
                                label = { Text("${acc.name} (${acc.currencyCode})") }
                            )
                        }
                    }
                }
            }

            // 5. Parsed Result Preview
            state.parseResult?.let { parse ->
                if (parsedItems.isNotEmpty()) {
                    item(key = "result_header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${parse.source.displayName} · 共 ${parsedItems.size} 条",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "疑似重复 ${parse.duplicateCount} 条 · 跳过 ${parse.skippedCount} 行",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.subtleText
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = viewModel::selectAllNew) { Text("全选新增") }
                                TextButton(onClick = viewModel::clearSelection) { Text("清空") }
                            }
                        }
                    }

                    items(parsedItems, key = { it.externalId }) { item ->
                        val checked = item.externalId in state.selectedExternalIds
                        val dateStr = Instant.ofEpochMilli(item.occurredAtEpochMs)
                            .atZone(ZoneId.systemDefault())
                            .format(BILL_TIME_FMT)
                        val amountColor = if (item.type == TransactionType.INCOME) colors.income else colors.expense
                        val sign = if (item.type == TransactionType.INCOME) "+" else "-"
                        val formattedAmt = CurrencyConverter.formatCents(item.amountCents, item.currencyCode)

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
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = buildString {
                                                append(dateStr)
                                                if (item.currencyCode != "CNY") append(" · ${item.currencyCode}")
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
                                    text = "$sign$formattedAmt",
                                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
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

    // Category override dialog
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

    // Interactive Custom CSV Mapping Sheet
    val preview = state.csvPreview
    if (showCustomMappingSheet && preview != null) {
        CustomCsvMappingSheet(
            preview = preview,
            initialFileName = state.lastFileName,
            onDismiss = { showCustomMappingSheet = false },
            onApply = { template, save ->
                showCustomMappingSheet = false
                viewModel.parseWithTemplate(template, saveTemplate = save)
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomCsvMappingSheet(
    preview: CsvTablePreview,
    initialFileName: String,
    onDismiss: () -> Unit,
    onApply: (CustomCsvMappingTemplate, Boolean) -> Unit
) {
    val colors = LocalSaifuColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val headers = preview.headers.ifEmpty { listOf("列 1") }

    var templateName by remember(initialFileName) {
        mutableStateOf(
            initialFileName.substringBeforeLast('.').ifBlank { "自定义 CSV 模板" }
        )
    }
    var dateCol by remember(headers) {
        mutableIntStateOf(
            headers.indexOfFirst { it.contains("日期") || it.contains("时间") || it.contains("Date", ignoreCase = true) }
                .takeIf { it >= 0 } ?: 0
        )
    }
    var amountCol by remember(headers) {
        mutableIntStateOf(
            headers.indexOfFirst {
                it.contains("金额") || it.contains("支出") || it.contains("Amount", ignoreCase = true) || it.contains("Debit", ignoreCase = true)
            }.takeIf { it >= 0 } ?: (1.coerceAtMost(headers.lastIndex))
        )
    }
    var incomeCol by remember(headers) {
        mutableStateOf<Int?>(
            headers.indexOfFirst { it.contains("收入") || it.contains("贷方") || it.contains("Credit", ignoreCase = true) }
                .takeIf { it >= 0 && it != amountCol }
        )
    }
    var directionCol by remember(headers) {
        mutableStateOf<Int?>(
            headers.indexOfFirst { it.contains("收/支") || it.contains("方向") || it.contains("借贷") || it.equals("Type", ignoreCase = true) }
                .takeIf { it >= 0 }
        )
    }
    var counterpartyCol by remember(headers) {
        mutableStateOf<Int?>(
            headers.indexOfFirst { it.contains("对方") || it.contains("商户") || it.contains("Merchant", ignoreCase = true) }
                .takeIf { it >= 0 }
        )
    }
    var descriptionCol by remember(headers) {
        mutableStateOf<Int?>(
            headers.indexOfFirst { it.contains("摘要") || it.contains("商品") || it.contains("说明") || it.contains("Description", ignoreCase = true) }
                .takeIf { it >= 0 }
        )
    }
    var currencyCol by remember(headers) {
        mutableStateOf<Int?>(
            headers.indexOfFirst { it.contains("币种") || it.contains("Currency", ignoreCase = true) }
                .takeIf { it >= 0 }
        )
    }
    var defaultCurrency by remember { mutableStateOf("CNY") }
    var positiveAmountIsExpense by remember { mutableStateOf(false) }

    fun buildTemplate(): CustomCsvMappingTemplate = CustomCsvMappingTemplate(
        id = UUID.randomUUID().toString(),
        name = templateName.trim().ifBlank { "自定义 CSV 模板" },
        headerRowIndex = preview.headerRowIndex,
        dateColumnIndex = dateCol,
        amountColumnIndex = amountCol,
        directionColumnIndex = directionCol,
        incomeAmountColumnIndex = incomeCol,
        counterpartyColumnIndex = counterpartyCol,
        descriptionColumnIndex = descriptionCol,
        currencyColumnIndex = currencyCol,
        defaultCurrencyCode = defaultCurrency,
        positiveAmountIsExpense = positiveAmountIsExpense
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "自定义 CSV 列映射配置",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            OutlinedTextField(
                value = templateName,
                onValueChange = { templateName = it },
                label = { Text("模板名称（如：招商银行信用卡）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            // Live table preview
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = colors.cardContainer,
                border = BorderStroke(1.dp, colors.cardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(
                        text = "数据表预览（第 ${preview.headerRowIndex + 1} 行为表头）",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.subtleText
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        headers.forEachIndexed { colIdx, header ->
                            Column(modifier = Modifier.width(104.dp)) {
                                Text(
                                    text = "${colIdx + 1}. $header",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                preview.sampleRows.take(3).forEach { row ->
                                    Text(
                                        text = row.getOrNull(colIdx).orEmpty().ifBlank { "—" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.subtleText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            ColumnPickerRow(
                label = "日期列 *",
                headers = headers,
                selectedIndex = dateCol,
                allowNone = false,
                onSelect = { it?.let { idx -> dateCol = idx } }
            )
            ColumnPickerRow(
                label = "金额 / 支出列 *",
                headers = headers,
                selectedIndex = amountCol,
                allowNone = false,
                onSelect = { it?.let { idx -> amountCol = idx } }
            )
            ColumnPickerRow(
                label = "收入列（借贷分列时选择）",
                headers = headers,
                selectedIndex = incomeCol,
                allowNone = true,
                onSelect = { incomeCol = it }
            )
            ColumnPickerRow(
                label = "收支方向列（可选）",
                headers = headers,
                selectedIndex = directionCol,
                allowNone = true,
                onSelect = { directionCol = it }
            )
            ColumnPickerRow(
                label = "商户 / 交易对方列",
                headers = headers,
                selectedIndex = counterpartyCol,
                allowNone = true,
                onSelect = { counterpartyCol = it }
            )
            ColumnPickerRow(
                label = "摘要 / 商品描述列",
                headers = headers,
                selectedIndex = descriptionCol,
                allowNone = true,
                onSelect = { descriptionCol = it }
            )
            ColumnPickerRow(
                label = "币种列（可选）",
                headers = headers,
                selectedIndex = currencyCol,
                allowNone = true,
                onSelect = { currencyCol = it }
            )

            // Default currency chips
            Text("默认币种（当无币种列时）", style = MaterialTheme.typography.labelMedium, color = colors.subtleText)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val codes = listOf("CNY", "USD", "HKD", "JPY", "EUR", "GBP", "SGD")
                items(codes) { code ->
                    FilterChip(
                        selected = defaultCurrency == code,
                        onClick = { defaultCurrency = code },
                        label = { Text(code) }
                    )
                }
            }

            // Sign polarity toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("单列金额正数视为支出", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "适用于信用卡/Apple Card 账单（正数消费、负数还款或退款）",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.subtleText
                    )
                }
                Switch(
                    checked = positiveAmountIsExpense,
                    onCheckedChange = { positiveAmountIsExpense = it }
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { onApply(buildTemplate(), false) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("仅本次解析")
                }
                Button(
                    onClick = { onApply(buildTemplate(), true) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("保存模板并解析")
                }
            }
        }
    }
}

@Composable
private fun ColumnPickerRow(
    label: String,
    headers: List<String>,
    selectedIndex: Int?,
    allowNone: Boolean,
    onSelect: (Int?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedText = selectedIndex?.let { idx ->
        headers.getOrNull(idx)?.let { "${idx + 1}. $it" }
    } ?: "不指定"

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Column {
            OutlinedButton(
                onClick = { expanded = true },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Text(selectedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                if (allowNone) {
                    DropdownMenuItem(
                        text = { Text("不指定") },
                        onClick = {
                            onSelect(null)
                            expanded = false
                        }
                    )
                }
                headers.forEachIndexed { idx, name ->
                    DropdownMenuItem(
                        text = { Text("${idx + 1}. $name") },
                        onClick = {
                            onSelect(idx)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}
