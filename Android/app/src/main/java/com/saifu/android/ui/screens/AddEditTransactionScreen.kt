package com.saifu.android.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.LocalOffer
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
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
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saifu.android.system.AttachmentStorage
import com.saifu.android.system.ReceiptOcrService
import com.saifu.android.ui.components.CalculatorKeyboard
import com.saifu.android.ui.components.IconBadge
import com.saifu.android.ui.components.IconRegistry
import com.saifu.android.ui.components.LocalReceiptThumbnail
import com.saifu.android.ui.components.ReceiptOcrSheet
import com.saifu.android.ui.components.ReceiptPreviewDialog
import com.saifu.android.ui.components.VoiceAndNlpCaptureSheet
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.theme.LocalSaifuStrings
import com.saifu.android.ui.theme.parseHexColor
import com.saifu.android.ui.viewmodel.AddEditTransactionViewModel
import com.saifu.domain.model.Account
import com.saifu.domain.model.AccountType
import com.saifu.domain.model.LedgerMember
import com.saifu.domain.model.ReceiptOcrResult
import com.saifu.domain.model.ReimbursementStatus
import com.saifu.domain.model.SplitMethod
import com.saifu.domain.model.TransactionSplit
import com.saifu.domain.model.TransactionType
import com.saifu.domain.usecase.ReceiptOcrParser
import com.saifu.domain.usecase.SharedLedgerCalculator
import com.saifu.domain.util.CurrencyConverter
import com.saifu.domain.util.MoneyFormatter
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val OFFSET_DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddEditTransactionScreen(
    viewModel: AddEditTransactionViewModel,
    attachmentStorage: AttachmentStorage,
    receiptOcrService: ReceiptOcrService? = null,
    initialQuickMode: String? = null,
    onNavigateBack: () -> Unit,
    onManageCategories: () -> Unit,
    onSuppressAutoLock: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = LocalSaifuColors.current
    val strings = LocalSaifuStrings.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var showAccountSheet by remember { mutableStateOf(false) }
    var pickingToAccount by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showTagSheet by remember { mutableStateOf(false) }
    var previewImagePath by remember { mutableStateOf<String?>(null) }
    var showAddRefundDialog by remember { mutableStateOf(false) }
    var showReimburseDialog by remember { mutableStateOf(false) }
    var showLinkedOffsetsSheet by remember { mutableStateOf(false) }
    var showCurrencyDialog by remember { mutableStateOf(false) }
    var showSharedSplitSheet by remember { mutableStateOf(false) }

    // Phase 4.2: On-device ML Kit OCR & Voice/NLP Quick Capture state
    var showVoiceSheet by remember { mutableStateOf(initialQuickMode == "voice") }
    var showOcrSheet by remember { mutableStateOf(initialQuickMode == "ocr") }
    var isOcrScanning by remember { mutableStateOf(false) }
    var ocrResult by remember { mutableStateOf<ReceiptOcrResult?>(null) }
    var ocrError by remember { mutableStateOf<String?>(null) }
    var ocrSourceUri by remember { mutableStateOf<Uri?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    fun runOcrOnUri(uri: Uri) {
        val service = receiptOcrService ?: run {
            ocrError = "当前环境未初始化端侧 OCR 服务"
            return
        }
        ocrSourceUri = uri
        showOcrSheet = true
        isOcrScanning = true
        ocrError = null
        ocrResult = null
        scope.launch {
            val recognition = service.recognizeTextFromUri(uri)
            recognition.fold(
                onSuccess = { rawText ->
                    val currentState = viewModel.uiState.value
                    val parsed = ReceiptOcrParser.parse(
                        rawText = rawText,
                        categories = currentState.activeCategories,
                        accounts = currentState.activeAccounts,
                        tags = currentState.activeTags,
                        currencyRates = currentState.availableCurrencies
                    )
                    if (parsed == null) {
                        ocrError = if (rawText.isBlank()) {
                            "图片中未识别到清晰文字，请调整光线后重试"
                        } else {
                            "已识别文字但未提取到有效金额，请尝试拍摄包含金额的小票或账单截图"
                        }
                    } else {
                        ocrResult = parsed
                    }
                    isOcrScanning = false
                },
                onFailure = { err ->
                    ocrError = "端侧 OCR 识别失败：${err.message ?: "未知错误"}"
                    isOcrScanning = false
                }
            )
        }
    }

    val ocrGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            runOcrOnUri(uri)
        }
    }

    val ocrCameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val capturedUri = pendingCameraUri
        if (success && capturedUri != null) {
            runOcrOnUri(capturedUri)
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val imported = attachmentStorage.importFromUri(uri)
                imported.fold(
                    onSuccess = { path -> viewModel.addAttachment(path) },
                    onFailure = { e -> snackbarHostState.showSnackbar("导入图片失败：${e.message}") }
                )
            }
        }
    }

    LaunchedEffect(state.errorMessage) {
        val msg = state.errorMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearError()
        }
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    val amountColor = when (state.type) {
        TransactionType.EXPENSE -> colors.expense
        TransactionType.INCOME -> colors.income
        TransactionType.REFUND -> colors.income
        TransactionType.TRANSFER -> colors.transfer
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
                title = {
                    if (state.isRefundRecord) {
                        Text(
                            text = if (state.reimbursementStatus == ReimbursementStatus.REIMBURSED) {
                                "编辑报销入账"
                            } else {
                                "编辑退款记录"
                            },
                            fontWeight = FontWeight.Bold
                        )
                    } else {
                        val types = listOf(
                            TransactionType.EXPENSE to strings.expense,
                            TransactionType.INCOME to strings.income,
                            TransactionType.TRANSFER to strings.transfer
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            types.forEachIndexed { idx, (type, label) ->
                                SegmentedButton(
                                    selected = state.type == type,
                                    onClick = { viewModel.selectType(type) },
                                    shape = SegmentedButtonDefaults.itemShape(idx, types.size),
                                    icon = {}
                                ) {
                                    Text(label, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }
                },
                actions = {
                    if (!state.isEditMode && !state.isRefundRecord) {
                        if (receiptOcrService != null) {
                            IconButton(onClick = { showOcrSheet = true }) {
                                Icon(
                                    Icons.Rounded.DocumentScanner,
                                    contentDescription = strings.ocrQuickAdd,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        IconButton(onClick = { showVoiceSheet = true }) {
                            Icon(
                                Icons.Rounded.Mic,
                                contentDescription = strings.voiceQuickAdd,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    if (state.isEditMode) {
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = strings.delete,
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
        ) {
            // Top section: Category grid (with sub-categories) OR Transfer OR Refund info
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when {
                    state.isRefundRecord -> {
                        val orig = state.relatedOriginalTransaction
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = colors.cardContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = if (state.reimbursementStatus == ReimbursementStatus.REIMBURSED) {
                                        "关联报销入账记录"
                                    } else {
                                        "关联退款记录"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (orig != null) {
                                    Text(
                                        text = "原支出金额：${MoneyFormatter.formatCents(orig.amountCents)}",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    if (orig.note.isNotBlank()) {
                                        Text(
                                            text = "原支出备注：${orig.note}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colors.subtleText
                                        )
                                    }
                                }
                                Text(
                                    text = "可在下方修改入账金额、收款账户、日期或备注；删除报销入账将自动恢复原支出为「待报销」。",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.subtleText
                                )
                            }
                        }
                    }

                    state.type == TransactionType.TRANSFER -> {
                        val fromAcc = state.activeAccounts.find { it.id == state.selectedAccountId }
                        val toAcc = state.activeAccounts.find { it.id == state.selectedToAccountId }
                        TransferAccountSelector(
                            fromAccount = fromAcc,
                            toAccount = toAcc,
                            onPickFrom = {
                                pickingToAccount = false
                                showAccountSheet = true
                            },
                            onPickTo = {
                                pickingToAccount = true
                                showAccountSheet = true
                            },
                            onSwap = viewModel::swapTransferAccounts
                        )
                    }

                    else -> {
                        // Top-level category grid
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(4),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            items(state.topLevelCategoriesForCurrentType, key = { it.id }) { cat ->
                                val selected = cat.id == state.selectedTopLevelCategoryId
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .clickable { viewModel.selectCategory(cat.id) }
                                        .padding(vertical = 4.dp)
                                ) {
                                    IconBadge(
                                        iconKey = cat.iconKey,
                                        colorHex = cat.colorHex,
                                        size = 46.dp,
                                        iconSize = 23.dp,
                                        filled = selected
                                    )
                                    Spacer(modifier = Modifier.height(5.dp))
                                    Text(
                                        text = cat.name,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            item(key = "manage_categories") {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .clickable(onClick = onManageCategories)
                                        .padding(vertical = 4.dp)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(23.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.size(46.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                Icons.Rounded.Settings,
                                                contentDescription = "管理分类",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(5.dp))
                                    Text(
                                        text = "管理分类",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.subtleText
                                    )
                                }
                            }
                        }

                        // Sub-category selector strip when selected parent has children
                        val selectedParentId = state.selectedTopLevelCategoryId
                        val subCats = selectedParentId?.let { state.subCategoriesFor(it) }.orEmpty()
                        if (selectedParentId != null && subCats.isNotEmpty()) {
                            val parentCat = state.topLevelCategoriesForCurrentType.firstOrNull { it.id == selectedParentId }
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                item(key = "parent_all") {
                                    FilterChip(
                                        selected = state.selectedCategoryId == selectedParentId,
                                        onClick = { viewModel.selectCategory(selectedParentId) },
                                        label = { Text("全部(${parentCat?.name ?: "一级"})") }
                                    )
                                }
                                items(subCats, key = { it.id }) { sub ->
                                    FilterChip(
                                        selected = state.selectedCategoryId == sub.id,
                                        onClick = { viewModel.selectCategory(sub.id) },
                                        label = { Text(sub.name) }
                                    )
                                }
                            }
                        }
                    }
                }

                // Edit Expense: Refund & Reimbursement action bar
                if (state.isEditMode && state.type == TransactionType.EXPENSE) {
                    Surface(
                        color = colors.cardContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                val summaryLine = when {
                                    state.reimbursementStatus == ReimbursementStatus.REIMBURSED ->
                                        "已报销 · 冲减 ${MoneyFormatter.formatCents(state.refundedTotalCents)}"
                                    state.linkedOffsets.isNotEmpty() ->
                                        "已退款 ${MoneyFormatter.formatCents(state.refundedTotalCents)} · 可退 ${MoneyFormatter.formatCents(state.remainingRefundableCents)}"
                                    state.reimbursementStatus == ReimbursementStatus.PENDING ->
                                        "待报销支出 · 支持一键报销或退款"
                                    else -> "支持多次部分退款或标记报销"
                                }
                                Text(
                                    text = summaryLine,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.subtleText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (state.linkedOffsets.isNotEmpty()) {
                                    TextButton(
                                        onClick = { showLinkedOffsetsSheet = true },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text("明细(${state.linkedOffsets.size})", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                                if (state.remainingRefundableCents > 0L) {
                                    TextButton(
                                        onClick = { showAddRefundDialog = true },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Icon(Icons.Rounded.Replay, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(2.dp))
                                        Text("退款", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                                if (state.reimbursementStatus == ReimbursementStatus.PENDING && state.remainingRefundableCents > 0L) {
                                    TextButton(
                                        onClick = { showReimburseDialog = true },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text("确认报销", style = MaterialTheme.typography.labelMedium, color = colors.income)
                                    }
                                }
                            }
                        }
                    }
                }

                // Attachment thumbnail strip (if any)
                if (state.attachmentPaths.isNotEmpty()) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(state.attachmentPaths, key = { it }) { path ->
                            LocalReceiptThumbnail(
                                path = path,
                                attachmentStorage = attachmentStorage,
                                onClick = { previewImagePath = path },
                                onRemove = {
                                    viewModel.removeAttachment(path)
                                },
                                size = 50.dp
                            )
                        }
                    }
                }
            }

            // Bottom Fixed Panel: Amount + Metadata Chips + Note + Calculator Keyboard
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                ) {
                    // Amount display row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val previewText = if (state.hasPendingOperator) {
                            state.evaluatedCents?.let { "= ${MoneyFormatter.formatCents(it)}" } ?: ""
                        } else {
                            ""
                        }
                        Text(
                            text = previewText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.subtleText
                        )
                        val currencySymbol = CurrencyConverter.symbolFor(state.currencyCode)
                        Text(
                            text = "$currencySymbol${state.amountExpression.ifEmpty { "0.00" }}",
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold,
                            color = amountColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Chips row (Account + Date + Tags + Photo + Reimbursement)
                    val selectedDate = Instant.ofEpochMilli(state.occurredAtEpochMs)
                        .atZone(ZoneId.systemDefault())
                        .toLocalDate()
                    val dateLabel = when (selectedDate) {
                        LocalDate.now() -> "今天"
                        LocalDate.now().minusDays(1) -> "昨天"
                        else -> "${selectedDate.monthValue}月${selectedDate.dayOfMonth}日"
                    }
                    val accountName = state.activeAccounts.find { it.id == state.selectedAccountId }?.name ?: "选择账户"

                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        item(key = "chip_currency") {
                            AssistChip(
                                onClick = { showCurrencyDialog = true },
                                label = { Text(state.currencyCode) }
                            )
                        }
                        if (state.type != TransactionType.TRANSFER) {
                            item(key = "chip_account") {
                                AssistChip(
                                    onClick = {
                                        pickingToAccount = false
                                        showAccountSheet = true
                                    },
                                    label = { Text(accountName, maxLines = 1) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Rounded.AccountBalanceWallet,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                )
                            }
                        }
                        item(key = "chip_date") {
                            AssistChip(
                                onClick = { showDatePicker = true },
                                label = { Text(dateLabel) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.CalendarToday,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            )
                        }
                        item(key = "chip_tags") {
                            FilterChip(
                                selected = state.selectedTagIds.isNotEmpty(),
                                onClick = { showTagSheet = true },
                                label = {
                                    Text(
                                        if (state.selectedTagIds.isEmpty()) "标签"
                                        else "标签(${state.selectedTagIds.size})"
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.LocalOffer,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            )
                        }
                        item(key = "chip_photo") {
                            FilterChip(
                                selected = state.attachmentPaths.isNotEmpty(),
                                onClick = {
                                    onSuppressAutoLock()
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                label = {
                                    Text(
                                        if (state.attachmentPaths.isEmpty()) "票据"
                                        else "票据(${state.attachmentPaths.size})"
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.AddPhotoAlternate,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            )
                        }
                        if (state.type == TransactionType.EXPENSE && state.isSharedLedger && state.ledgerMembers.isNotEmpty()) {
                            item(key = "chip_shared_split") {
                                val payerName = state.ledgerMembers.firstOrNull { it.id == state.paidByMemberId }?.name
                                    ?: state.ledgerMembers.first().name
                                val methodLabel = when (state.splitMethod ?: SplitMethod.EQUAL) {
                                    SplitMethod.EQUAL -> "AA均摊"
                                    SplitMethod.PERCENTAGE -> "按比例"
                                    SplitMethod.EXACT -> "指定金额"
                                }
                                FilterChip(
                                    selected = true,
                                    onClick = { showSharedSplitSheet = true },
                                    label = { Text("$payerName 垫付 · $methodLabel") },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Rounded.Group,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                )
                            }
                        }
                        if (state.type == TransactionType.EXPENSE) {
                            item(key = "chip_reimburse") {
                                val isPending = state.reimbursementStatus == ReimbursementStatus.PENDING
                                val isDone = state.reimbursementStatus == ReimbursementStatus.REIMBURSED
                                FilterChip(
                                    selected = isPending || isDone,
                                    onClick = { if (!isDone) viewModel.togglePendingReimbursement() },
                                    label = {
                                        Text(
                                            when {
                                                isDone -> "已报销"
                                                isPending -> "待报销"
                                                else -> "可报销"
                                            }
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.AutoMirrored.Rounded.ReceiptLong,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                )
                            }
                        }
                    }

                    // Note input
                    OutlinedTextField(
                        value = state.note,
                        onValueChange = viewModel::setNote,
                        placeholder = { Text("添加备注...", style = MaterialTheme.typography.bodyMedium) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                            .height(48.dp)
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    CalculatorKeyboard(
                        hasPendingOperator = state.hasPendingOperator,
                        isEditMode = state.isEditMode,
                        onDigit = viewModel::onDigit,
                        onDecimal = viewModel::onDecimal,
                        onOperator = viewModel::onOperator,
                        onBackspace = viewModel::onBackspace,
                        onClear = viewModel::onClear,
                        onEvaluate = viewModel::onEvaluate,
                        onSave = { viewModel.save(continueAdding = false, onSaved = onNavigateBack) },
                        onSaveAndContinue = {
                            viewModel.save(continueAdding = true) {
                                scope.launch { snackbarHostState.showSnackbar("已保存，可继续记下一笔") }
                            }
                        }
                    )
                }
            }
        }
    }

    // Account picker bottom sheet
    if (showAccountSheet) {
        ModalBottomSheet(onDismissRequest = { showAccountSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp)
            ) {
                Text(
                    text = if (pickingToAccount) "选择转入账户" else "选择账户",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                )
                state.activeAccounts.forEach { acc ->
                    val isSelected = if (pickingToAccount) acc.id == state.selectedToAccountId else acc.id == state.selectedAccountId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (pickingToAccount) viewModel.selectToAccount(acc.id)
                                else viewModel.selectAccount(acc.id)
                                showAccountSheet = false
                            }
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                else MaterialTheme.colorScheme.surface
                            )
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconBadge(iconKey = acc.iconKey, colorHex = acc.colorHex, size = 38.dp, iconSize = 18.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = acc.name,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = MoneyFormatter.formatCents(acc.balanceCents),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.subtleText
                        )
                    }
                }
            }
        }
    }

    // Multi-tag picker + inline creation bottom sheet
    if (showTagSheet) {
        var newTagName by remember { mutableStateOf("") }
        var newTagColor by remember { mutableStateOf("#0F766E") }
        ModalBottomSheet(onDismissRequest = { showTagSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("选择账单标签（可多选）", style = MaterialTheme.typography.titleMedium)
                if (state.activeTags.isEmpty()) {
                    Text("暂无标签，可在下方快速新建", style = MaterialTheme.typography.bodyMedium, color = colors.subtleText)
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        state.activeTags.forEach { tag ->
                            val selected = tag.id in state.selectedTagIds
                            FilterChip(
                                selected = selected,
                                onClick = { viewModel.toggleTag(tag.id) },
                                label = { Text("#${tag.name}") }
                            )
                        }
                    }
                }
                HorizontalDivider()
                Text("快速新建标签", style = MaterialTheme.typography.labelMedium, color = colors.subtleText)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = newTagName,
                        onValueChange = { newTagName = it },
                        placeholder = { Text("例如：出差、双十一、报销") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = {
                            if (newTagName.isNotBlank()) {
                                viewModel.createAndSelectTag(newTagName, newTagColor)
                                newTagName = ""
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("添加")
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(IconRegistry.colorHexPalette) { hex ->
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(parseHexColor(hex))
                                .then(
                                    if (newTagColor == hex) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    else Modifier
                                )
                                .clickable { newTagColor = hex }
                        )
                    }
                }
            }
        }
    }

    // Linked offsets bottom sheet
    if (showLinkedOffsetsSheet) {
        val accMap = remember(state.activeAccounts) { state.activeAccounts.associateBy { it.id } }
        ModalBottomSheet(onDismissRequest = { showLinkedOffsetsSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp)
            ) {
                Text(
                    text = "已关联退款 / 报销入账 (${state.linkedOffsets.size} 笔)",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
                HorizontalDivider()
                state.linkedOffsets.forEach { offset ->
                    val label = if (offset.isReimbursementInflow) "报销入账" else "退款"
                    val dateStr = Instant.ofEpochMilli(offset.occurredAtEpochMs)
                        .atZone(ZoneId.systemDefault())
                        .format(OFFSET_DATE_FMT)
                    val accName = accMap[offset.accountId]?.name ?: "账户"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "$label · +${MoneyFormatter.formatCents(offset.amountCents)}",
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.income,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "$accName · $dateStr${if (offset.note.isNotBlank()) " · ${offset.note}" else ""}",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.subtleText
                            )
                        }
                        IconButton(onClick = { viewModel.deleteLinkedOffset(offset.id) }) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "删除关联记录",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }

    // Add partial/full refund dialog
    if (showAddRefundDialog) {
        RefundOrReimburseDialog(
            title = "记录关联退款",
            subtitle = "可多次部分退款，当前剩余可退 ${MoneyFormatter.formatCents(state.remainingRefundableCents)}",
            defaultAmountCents = state.remainingRefundableCents,
            maxAmountCents = state.remainingRefundableCents,
            accounts = state.activeAccounts,
            defaultAccountId = state.selectedAccountId ?: state.activeAccounts.firstOrNull()?.id ?: 0L,
            confirmText = "确认退款",
            onDismiss = { showAddRefundDialog = false },
            onConfirm = { amountCents, accountId, note ->
                viewModel.addRefundForCurrentExpense(
                    amountCents = amountCents,
                    accountId = accountId,
                    occurredAtEpochMs = System.currentTimeMillis(),
                    note = note
                ) {
                    showAddRefundDialog = false
                }
            }
        )
    }

    // Reimburse now dialog
    if (showReimburseDialog) {
        val defaultDeposit = state.activeAccounts.firstOrNull { it.type != AccountType.CREDIT_CARD }?.id
            ?: state.selectedAccountId
            ?: state.activeAccounts.firstOrNull()?.id
            ?: 0L
        RefundOrReimburseDialog(
            title = "确认报销入账",
            subtitle = "将向指定收款账户入账并自动冲减原分类支出，剩余待报销 ${MoneyFormatter.formatCents(state.remainingRefundableCents)}",
            defaultAmountCents = state.remainingRefundableCents,
            maxAmountCents = state.remainingRefundableCents,
            accounts = state.activeAccounts,
            defaultAccountId = defaultDeposit,
            confirmText = "确认报销",
            onDismiss = { showReimburseDialog = false },
            onConfirm = { amountCents, accountId, note ->
                viewModel.markCurrentExpenseReimbursed(
                    targetAccountId = accountId,
                    amountCents = amountCents,
                    occurredAtEpochMs = System.currentTimeMillis(),
                    note = note
                ) {
                    showReimburseDialog = false
                }
            }
        )
    }

    // Receipt fullscreen preview dialog
    val previewPath = previewImagePath
    if (previewPath != null) {
        ReceiptPreviewDialog(
            path = previewPath,
            attachmentStorage = attachmentStorage,
            onDismiss = { previewImagePath = null },
            onDelete = {
                viewModel.removeAttachment(previewPath)
                previewImagePath = null
            }
        )
    }

    // Date picker dialog
    if (showDatePicker) {
        val currentLocalDate = Instant.ofEpochMilli(state.occurredAtEpochMs)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = currentLocalDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val utcMillis = pickerState.selectedDateMillis
                    if (utcMillis != null) {
                        val pickedDate = Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate()
                        val preservedTime = Instant.ofEpochMilli(state.occurredAtEpochMs)
                            .atZone(ZoneId.systemDefault())
                            .toLocalTime()
                        val newEpoch = pickedDate.atTime(
                            if (pickedDate == LocalDate.now()) LocalTime.now() else preservedTime
                        ).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                        viewModel.setDate(newEpoch)
                    }
                    showDatePicker = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("取消") }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }

    // Delete confirm dialog
    if (showCurrencyDialog) {
        val rates = state.availableCurrencies.ifEmpty { CurrencyConverter.defaultCurrencies() }
        AlertDialog(
            onDismissRequest = { showCurrencyDialog = false },
            title = { Text("选择币种") },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(rates, key = { it.currencyCode }) { rate ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.selectCurrency(rate.currencyCode)
                                    showCurrencyDialog = false
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${rate.symbol} ${rate.currencyCode} · ${rate.displayName}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (rate.currencyCode == state.currencyCode) FontWeight.Bold else FontWeight.Normal,
                                color = if (rate.currencyCode == state.currencyCode) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                            if (rate.currencyCode != "CNY") {
                                Text(
                                    text = "≈ ¥${String.format("%.2f", rate.rateToCny)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.subtleText
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCurrencyDialog = false }) { Text("关闭") }
            }
        )
    }

    if (showDeleteConfirm) {
        val deleteMessage = if (state.linkedOffsets.isNotEmpty()) {
            "该支出包含 ${state.linkedOffsets.size} 笔关联退款/报销记录，删除后将一并删除并回滚对应账户余额，此操作不可撤销。"
        } else {
            "删除后将同步回滚对应账户的余额，此操作不可撤销。"
        }
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("删除该笔账单？") },
            text = { Text(deleteMessage) },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    viewModel.delete(onDeleted = onNavigateBack)
                }) {
                    Text("确认删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
            }
        )
    }

    if (showVoiceSheet) {
        VoiceAndNlpCaptureSheet(
            categories = state.activeCategories,
            accounts = state.activeAccounts,
            tags = state.activeTags,
            currencyRates = state.availableCurrencies,
            onSuppressAutoLock = onSuppressAutoLock,
            onDismiss = { showVoiceSheet = false },
            onFillIntoEditor = { parsed ->
                showVoiceSheet = false
                viewModel.applySmartParsed(parsed)
            },
            onInstantSave = { parsed, createPlan ->
                showVoiceSheet = false
                viewModel.quickSaveParsed(
                    parsed = parsed,
                    createInstallmentPlan = createPlan,
                    onSaved = onNavigateBack
                )
            }
        )
    }

    if (showSharedSplitSheet && state.isSharedLedger && state.ledgerMembers.isNotEmpty()) {
        SharedSplitBottomSheet(
            members = state.ledgerMembers,
            totalCents = state.evaluatedCents ?: 0L,
            initialPaidByMemberId = state.paidByMemberId ?: state.ledgerMembers.first().id,
            initialMethod = state.splitMethod ?: SplitMethod.EQUAL,
            initialSplits = state.splits,
            onDismiss = { showSharedSplitSheet = false },
            onConfirm = { payerId, method, splits ->
                viewModel.setSharedSplits(payerId, method, splits)
                showSharedSplitSheet = false
            }
        )
    }

    if (showOcrSheet) {
        ReceiptOcrSheet(
            isScanning = isOcrScanning,
            ocrResult = ocrResult,
            ocrError = ocrError,
            hasSourceImage = ocrSourceUri != null,
            existingTags = state.activeTags,
            onPickCamera = {
                val service = receiptOcrService ?: return@ReceiptOcrSheet
                onSuppressAutoLock()
                runCatching {
                    val uri = service.createTempCameraCaptureUri()
                    pendingCameraUri = uri
                    ocrCameraLauncher.launch(uri)
                }.onFailure { err ->
                    ocrError = "无法启动相机：${err.message}"
                }
            },
            onPickGallery = {
                onSuppressAutoLock()
                ocrGalleryLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onDismiss = { showOcrSheet = false },
            onFillIntoEditor = { res, finalAmountCents, attachPhoto ->
                showOcrSheet = false
                scope.launch {
                    val savedPath = if (attachPhoto && ocrSourceUri != null) {
                        attachmentStorage.importFromUri(ocrSourceUri!!).getOrNull()
                    } else {
                        null
                    }
                    viewModel.applySmartParsed(
                        parsed = res.parsed,
                        overrideAmountCents = finalAmountCents,
                        attachmentPath = savedPath
                    )
                }
            },
            onInstantSave = { res, finalAmountCents, attachPhoto ->
                showOcrSheet = false
                scope.launch {
                    val savedPath = if (attachPhoto && ocrSourceUri != null) {
                        attachmentStorage.importFromUri(ocrSourceUri!!).getOrNull()
                    } else {
                        null
                    }
                    viewModel.quickSaveParsed(
                        parsed = res.parsed,
                        overrideAmountCents = finalAmountCents,
                        attachmentPath = savedPath,
                        onSaved = onNavigateBack
                    )
                }
            }
        )
    }
}

@Composable
private fun RefundOrReimburseDialog(
    title: String,
    subtitle: String,
    defaultAmountCents: Long,
    maxAmountCents: Long,
    accounts: List<Account>,
    defaultAccountId: Long,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: (amountCents: Long, accountId: Long, note: String) -> Unit
) {
    var amountStr by remember { mutableStateOf(MoneyFormatter.formatPlainYuan(defaultAmountCents)) }
    var selectedAccountId by remember { mutableStateOf(defaultAccountId) }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = LocalSaifuColors.current.subtleText)
                OutlinedTextField(
                    value = amountStr,
                    onValueChange = { amountStr = it; error = null },
                    label = { Text("金额（元）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("收款/退回账户", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(accounts, key = { it.id }) { acc ->
                        FilterChip(
                            selected = selectedAccountId == acc.id,
                            onClick = { selectedAccountId = acc.id },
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
                    cents > maxAmountCents -> error = "不能超过剩余可冲减金额 ${MoneyFormatter.formatCents(maxAmountCents)}"
                    selectedAccountId <= 0L -> error = "请选择收款账户"
                    else -> onConfirm(cents, selectedAccountId, note)
                }
            }) { Text(confirmText) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun TransferAccountSelector(
    fromAccount: Account?,
    toAccount: Account?,
    onPickFrom: () -> Unit,
    onPickTo: () -> Unit,
    onSwap: () -> Unit
) {
    val colors = LocalSaifuColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "账户间转账（支持储蓄卡还信用卡）",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.subtleText
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TransferCard(
                label = "转出账户",
                account = fromAccount,
                onClick = onPickFrom,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onSwap) {
                Icon(Icons.Rounded.SwapHoriz, contentDescription = "互换账户", tint = MaterialTheme.colorScheme.primary)
            }
            TransferCard(
                label = "转入账户",
                account = toAccount,
                onClick = onPickTo,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun TransferCard(
    label: String,
    account: Account?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalSaifuColors.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = colors.cardContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = colors.subtleText)
            Spacer(modifier = Modifier.height(10.dp))
            if (account != null) {
                IconBadge(iconKey = account.iconKey, colorHex = account.colorHex, size = 42.dp, iconSize = 20.dp)
                Spacer(modifier = Modifier.height(8.dp))
                Text(account.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    MoneyFormatter.formatCents(account.balanceCents),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.subtleText
                )
            } else {
                Text("点击选择", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SharedSplitBottomSheet(
    members: List<LedgerMember>,
    totalCents: Long,
    initialPaidByMemberId: Long,
    initialMethod: SplitMethod,
    initialSplits: List<TransactionSplit>,
    onDismiss: () -> Unit,
    onConfirm: (paidByMemberId: Long, method: SplitMethod, splits: List<TransactionSplit>) -> Unit
) {
    val colors = LocalSaifuColors.current
    var payerId by remember { mutableStateOf(initialPaidByMemberId) }
    var method by remember { mutableStateOf(initialMethod) }
    var selectedParticipantIds by remember {
        mutableStateOf(
            initialSplits.map { it.memberId }.toSet().takeIf { it.isNotEmpty() }
                ?: members.map { it.id }.toSet()
        )
    }
    var ratioInputs by remember {
        mutableStateOf(
            members.associate { member ->
                val existing = initialSplits.firstOrNull { it.memberId == member.id }?.shareRatio
                val defaultPct = existing?.let { (it * 100.0).toInt().toString() }
                    ?: (100 / members.size.coerceAtLeast(1)).toString()
                member.id to defaultPct
            }
        )
    }
    var exactInputs by remember {
        mutableStateOf(
            members.associate { member ->
                val existing = initialSplits.firstOrNull { it.memberId == member.id }?.amountCents
                member.id to (existing?.let { MoneyFormatter.formatPlainYuan(it) } ?: "")
            }
        )
    }
    var errorText by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("付款人与分摊方案", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (totalCents > 0L) {
                Text(
                    text = "当前账单金额：${MoneyFormatter.formatCents(totalCents)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.subtleText
                )
            }

            Text("谁垫付的（付款人）", style = MaterialTheme.typography.labelMedium)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(members, key = { it.id }) { m ->
                    FilterChip(
                        selected = payerId == m.id,
                        onClick = { payerId = m.id },
                        label = { Text(m.name) }
                    )
                }
            }

            Text("分摊方式", style = MaterialTheme.typography.labelMedium)
            val methodOptions = listOf(
                SplitMethod.EQUAL to "AA 均摊",
                SplitMethod.PERCENTAGE to "按比例 %",
                SplitMethod.EXACT to "指定金额"
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                methodOptions.forEachIndexed { idx, (m, label) ->
                    SegmentedButton(
                        selected = method == m,
                        onClick = { method = m; errorText = null },
                        shape = SegmentedButtonDefaults.itemShape(idx, methodOptions.size),
                        icon = {}
                    ) { Text(label) }
                }
            }

            when (method) {
                SplitMethod.EQUAL -> {
                    Text("参与均摊成员（可多选）", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(members, key = { it.id }) { m ->
                            val picked = m.id in selectedParticipantIds
                            FilterChip(
                                selected = picked,
                                onClick = {
                                    selectedParticipantIds = if (picked && selectedParticipantIds.size > 1) {
                                        selectedParticipantIds - m.id
                                    } else {
                                        selectedParticipantIds + m.id
                                    }
                                    errorText = null
                                },
                                label = { Text(m.name) }
                            )
                        }
                    }
                }
                SplitMethod.PERCENTAGE -> {
                    Text("输入各成员分摊比例（会自动归一化）", style = MaterialTheme.typography.labelMedium)
                    members.forEach { m ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(m.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            OutlinedTextField(
                                value = ratioInputs[m.id].orEmpty(),
                                onValueChange = { v ->
                                    ratioInputs = ratioInputs + (m.id to v)
                                    errorText = null
                                },
                                suffix = { Text("%") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.width(120.dp)
                            )
                        }
                    }
                }
                SplitMethod.EXACT -> {
                    Text("输入各成员准确承担金额（元）", style = MaterialTheme.typography.labelMedium)
                    members.forEach { m ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(m.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            OutlinedTextField(
                                value = exactInputs[m.id].orEmpty(),
                                onValueChange = { v ->
                                    exactInputs = exactInputs + (m.id to v)
                                    errorText = null
                                },
                                placeholder = { Text("0.00") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.width(130.dp)
                            )
                        }
                    }
                }
            }

            if (errorText != null) {
                Text(errorText!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = {
                    val effectiveTotal = totalCents.coerceAtLeast(0L)
                    when (method) {
                        SplitMethod.EQUAL -> {
                            val ids = selectedParticipantIds.toList().ifEmpty { members.map { it.id } }
                            val splits = if (effectiveTotal > 0L) {
                                SharedLedgerCalculator.buildEqualSplits(effectiveTotal, ids)
                            } else {
                                ids.map { TransactionSplit(memberId = it, amountCents = 0L) }
                            }
                            onConfirm(payerId, SplitMethod.EQUAL, splits)
                        }
                        SplitMethod.PERCENTAGE -> {
                            val weights = members.mapNotNull { m ->
                                val pct = ratioInputs[m.id]?.toDoubleOrNull() ?: 0.0
                                if (pct > 0.0) m.id to pct else null
                            }.toMap()
                            if (weights.isEmpty()) {
                                errorText = "请至少为一名成员输入大于 0 的分摊比例"
                            } else {
                                val sum = weights.values.sum()
                                val normalized = weights.mapValues { (_, v) -> v / sum }
                                val splits = if (effectiveTotal > 0L) {
                                    SharedLedgerCalculator.buildPercentageSplits(effectiveTotal, normalized)
                                } else {
                                    normalized.map { (id, r) -> TransactionSplit(memberId = id, amountCents = 0L, shareRatio = r) }
                                }
                                onConfirm(payerId, SplitMethod.PERCENTAGE, splits)
                            }
                        }
                        SplitMethod.EXACT -> {
                            val splits = members.mapNotNull { m ->
                                val raw = exactInputs[m.id].orEmpty().trim()
                                if (raw.isEmpty()) return@mapNotNull null
                                val c = MoneyFormatter.parseYuanToCents(raw)
                                if (c == null || c < 0L) {
                                    errorText = "成员「${m.name}」的金额格式无效"
                                    return@TextButton
                                }
                                if (c > 0L) TransactionSplit(memberId = m.id, amountCents = c) else null
                            }
                            if (splits.isEmpty()) {
                                errorText = "请至少输入一名成员的分摊金额"
                            } else if (effectiveTotal > 0L) {
                                val err = SharedLedgerCalculator.validateSplits(effectiveTotal, splits)
                                if (err != null) {
                                    errorText = err
                                } else {
                                    onConfirm(payerId, SplitMethod.EXACT, splits)
                                }
                            } else {
                                onConfirm(payerId, SplitMethod.EXACT, splits)
                            }
                        }
                    }
                }) {
                    Text("应用分摊")
                }
            }
        }
    }
}
