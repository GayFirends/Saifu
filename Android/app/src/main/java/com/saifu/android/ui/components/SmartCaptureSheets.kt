package com.saifu.android.ui.components

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.domain.model.Account
import com.saifu.domain.model.Category
import com.saifu.domain.model.CurrencyRate
import com.saifu.domain.model.QuickCaptureSource
import com.saifu.domain.model.QuickParsedTransaction
import com.saifu.domain.model.ReceiptOcrResult
import com.saifu.domain.model.Tag
import com.saifu.domain.model.TransactionType
import com.saifu.domain.usecase.QuickBookkeepingParser
import com.saifu.domain.util.CurrencyConverter
import com.saifu.domain.util.MoneyFormatter
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val SMART_DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

private val SAMPLE_PHRASES = listOf(
    "昨天东京拉面 1500日元 #旅行",
    "招行储蓄卡还信用卡 3000",
    "星巴克咖啡 38.5 微信 #下午茶",
    "买电脑 9600 招行信用卡 分12期 #数码"
)

/**
 * Interactive Voice & Natural Language Quick Capture bottom sheet.
 * Runs 100% locally using [QuickBookkeepingParser] + Android system speech recognizer intent.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VoiceAndNlpCaptureSheet(
    categories: List<Category>,
    accounts: List<Account>,
    tags: List<Tag>,
    currencyRates: List<CurrencyRate>,
    initialPhrase: String = "",
    onSuppressAutoLock: () -> Unit = {},
    onDismiss: () -> Unit,
    onFillIntoEditor: (QuickParsedTransaction) -> Unit,
    onInstantSave: (QuickParsedTransaction, Boolean) -> Unit
) {
    val colors = LocalSaifuColors.current
    var phrase by remember { mutableStateOf(initialPhrase) }
    var voiceError by remember { mutableStateOf<String?>(null) }
    var captureSource by remember { mutableStateOf(QuickCaptureSource.MANUAL_TEXT) }
    var saveAsInstallmentPlan by remember { mutableStateOf(true) }

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()?.trim()
            if (!spoken.isNullOrBlank()) {
                phrase = spoken
                captureSource = QuickCaptureSource.VOICE_INPUT
                voiceError = null
            }
        }
    }

    val parsed = remember(phrase, categories, accounts, tags, currencyRates, captureSource) {
        if (phrase.isBlank()) {
            null
        } else {
            QuickBookkeepingParser.parseQuickPhrase(
                phrase = phrase,
                categories = categories,
                accounts = accounts,
                source = captureSource,
                nowEpochMs = System.currentTimeMillis(),
                tags = tags,
                currencyRates = currencyRates
            )
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.AutoFixHigh,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "语音 / 一句话智能记账",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                PrivacyBadge(text = "本地引擎")
            }

            // Voice input trigger + phrase text field
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = phrase,
                    onValueChange = {
                        phrase = it
                        captureSource = QuickCaptureSource.MANUAL_TEXT
                    },
                    placeholder = { Text("说出或输入：昨天打车 38 支付宝 #报销") },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .size(56.dp)
                        .clickable {
                            onSuppressAutoLock()
                            voiceError = null
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(
                                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                                )
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.CHINA.toLanguageTag())
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "请说出账单，例如：午饭牛肉面 32 微信")
                            }
                            try {
                                speechLauncher.launch(intent)
                            } catch (_: ActivityNotFoundException) {
                                voiceError = "当前设备未安装系统语音识别服务，可直接输入文字体验本地 NLP 解析"
                            }
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.Mic,
                            contentDescription = "语音输入",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }

            if (voiceError != null) {
                Text(
                    text = voiceError!!,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            // Quick example chips
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(SAMPLE_PHRASES) { example ->
                    AssistChip(
                        onClick = {
                            phrase = example
                            captureSource = QuickCaptureSource.MANUAL_TEXT
                        },
                        label = { Text(example, maxLines = 1) }
                    )
                }
            }

            // Live parsed preview card
            if (parsed != null) {
                ParsedTransactionPreviewCard(
                    parsed = parsed,
                    overrideAmountCents = null,
                    existingTags = tags
                )

                if (parsed.installmentPeriods != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "直接创建分期计划（共 ${parsed.installmentPeriods} 期）",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            val feeText = if (parsed.installmentFeePerPeriodCents > 0L) {
                                "每期手续费 ${CurrencyConverter.formatCents(parsed.installmentFeePerPeriodCents, parsed.currencyCode)}"
                            } else {
                                "免息分期，后续按月自动入账"
                            }
                            Text(
                                text = feeText,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.subtleText
                            )
                        }
                        Switch(
                            checked = saveAsInstallmentPlan,
                            onCheckedChange = { saveAsInstallmentPlan = it }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { onFillIntoEditor(parsed) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("填入编辑页")
                    }
                    Button(
                        onClick = {
                            onInstantSave(parsed, parsed.installmentPeriods != null && saveAsInstallmentPlan)
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            if (parsed.installmentPeriods != null && saveAsInstallmentPlan) "创建分期" else "一键入账"
                        )
                    }
                }
            } else if (phrase.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.cardContainer,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "未检测到有效金额，请包含数字金额（支持 ¥ / \$ / 日元 / 欧元 等多币种与 #标签）",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.subtleText,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }
    }
}

/**
 * Interactive On-Device ML Kit Receipt & Payment Screenshot OCR Sheet.
 * Supports camera capture, gallery selection, candidate amount switching, and receipt attachment.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReceiptOcrSheet(
    isScanning: Boolean,
    ocrResult: ReceiptOcrResult?,
    ocrError: String?,
    hasSourceImage: Boolean,
    existingTags: List<Tag>,
    onPickCamera: () -> Unit,
    onPickGallery: () -> Unit,
    onDismiss: () -> Unit,
    onFillIntoEditor: (ReceiptOcrResult, Long, Boolean) -> Unit,
    onInstantSave: (ReceiptOcrResult, Long, Boolean) -> Unit
) {
    val colors = LocalSaifuColors.current
    var selectedAmountCents by remember(ocrResult) {
        mutableStateOf(ocrResult?.parsed?.amountCents ?: 0L)
    }
    var attachReceiptPhoto by remember { mutableStateOf(true) }
    var showRawText by remember { mutableStateOf(false) }

    LaunchedEffect(ocrResult) {
        if (ocrResult != null) {
            selectedAmountCents = ocrResult.parsed.amountCents
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.DocumentScanner,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "扫小票 / 支付截图识别",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                PrivacyBadge(text = "ML Kit 离线")
            }

            Text(
                text = "支持超市/餐饮纸质小票、外卖发票、微信/支付宝支付成功截图，端侧识别不上传云端。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.subtleText
            )

            // Capture source buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onPickCamera,
                    enabled = !isScanning,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("拍照扫小票")
                }
                OutlinedButton(
                    onClick = onPickGallery,
                    enabled = !isScanning,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("相册选图")
                }
            }

            if (isScanning) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.cardContainer,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Text("正在本地识别文字并提取金额、商户与明细…", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            if (ocrError != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = ocrError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            if (ocrResult != null && !isScanning) {
                ParsedTransactionPreviewCard(
                    parsed = ocrResult.parsed,
                    overrideAmountCents = selectedAmountCents.takeIf { it > 0L },
                    existingTags = existingTags
                )

                // Candidate amounts selector (when OCR found multiple numbers on receipt)
                if (ocrResult.candidateAmountsCents.size > 1) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "候选金额（点击快速校正实付金额）",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.subtleText
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(ocrResult.candidateAmountsCents) { candCents ->
                                FilterChip(
                                    selected = candCents == selectedAmountCents,
                                    onClick = { selectedAmountCents = candCents },
                                    label = {
                                        Text(
                                            CurrencyConverter.formatCents(
                                                candCents,
                                                ocrResult.parsed.currencyCode
                                            )
                                        )
                                    }
                                )
                            }
                        }
                    }
                }

                // Line items extracted from paper receipt
                if (ocrResult.lineItems.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colors.cardContainer,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "小票商品明细（${ocrResult.lineItems.size} 项）",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.subtleText
                            )
                            ocrResult.lineItems.take(5).forEach { item ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = item.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = CurrencyConverter.formatCents(
                                            item.amountCents,
                                            ocrResult.parsed.currencyCode
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }

                // Attach receipt image toggle
                if (hasSourceImage) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "同时保存小票原图作为凭证附件",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "自动压缩去重，支持后续 WebDAV 增量同步",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.subtleText
                            )
                        }
                        Switch(
                            checked = attachReceiptPhoto,
                            onCheckedChange = { attachReceiptPhoto = it }
                        )
                    }
                }

                // Expandable raw OCR text
                TextButton(
                    onClick = { showRawText = !showRawText },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                ) {
                    Icon(
                        if (showRawText) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (showRawText) "收起识别原文" else "查看识别原文")
                }
                if (showRawText) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = ocrResult.rawText,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.subtleText,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                // Primary action buttons
                val finalAmount = selectedAmountCents.takeIf { it > 0L } ?: ocrResult.parsed.amountCents
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { onFillIntoEditor(ocrResult, finalAmount, attachReceiptPhoto) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("填入编辑页")
                    }
                    Button(
                        onClick = { onInstantSave(ocrResult, finalAmount, attachReceiptPhoto) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("一键入账")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ParsedTransactionPreviewCard(
    parsed: QuickParsedTransaction,
    overrideAmountCents: Long?,
    existingTags: List<Tag>
) {
    val colors = LocalSaifuColors.current
    val effectiveAmount = overrideAmountCents ?: parsed.amountCents
    val typeLabel = when (parsed.type) {
        TransactionType.EXPENSE -> "支出"
        TransactionType.INCOME -> "收入"
        TransactionType.TRANSFER -> "转账"
        TransactionType.REFUND -> "退款"
    }
    val typeColor = when (parsed.type) {
        TransactionType.EXPENSE -> colors.expense
        TransactionType.INCOME, TransactionType.REFUND -> colors.income
        TransactionType.TRANSFER -> colors.transfer
    }
    val dateLabel = parsed.occurredAtEpochMs?.let { ms ->
        SMART_DATE_FMT.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
    } ?: "今天"

    val existingTagNames = remember(existingTags) { existingTags.map { it.name.lowercase() }.toSet() }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.cardContainer,
        border = BorderStroke(1.dp, colors.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = typeColor.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = typeLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = typeColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = parsed.currencyCode,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                    if (parsed.confidence > 0f) {
                        Text(
                            text = "置信度 ${(parsed.confidence * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.subtleText
                        )
                    }
                }
                Text(
                    text = CurrencyConverter.formatCents(effectiveAmount, parsed.currencyCode),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = typeColor
                )
            }

            if (parsed.note.isNotBlank() || !parsed.merchant.isNullOrBlank()) {
                Text(
                    text = parsed.note.ifBlank { parsed.merchant.orEmpty() },
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            HorizontalDivider(color = colors.cardBorder)

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MetaPill("时间：$dateLabel")
                if (parsed.type == TransactionType.TRANSFER) {
                    val fromName = parsed.suggestedAccountName.ifBlank { "默认账户" }
                    val toName = parsed.suggestedToAccountName?.ifBlank { "目标账户" } ?: "目标账户"
                    MetaPill("$fromName → $toName")
                } else {
                    if (parsed.suggestedCategoryName.isNotBlank()) {
                        MetaPill("分类：${parsed.suggestedCategoryName}")
                    }
                    if (parsed.suggestedAccountName.isNotBlank()) {
                        MetaPill("账户：${parsed.suggestedAccountName}")
                    }
                }
                if (parsed.installmentPeriods != null) {
                    val feeSuffix = if (parsed.installmentFeePerPeriodCents > 0L) {
                        " · 手续费${MoneyFormatter.formatCents(parsed.installmentFeePerPeriodCents)}/期"
                    } else {
                        ""
                    }
                    MetaPill("分${parsed.installmentPeriods}期$feeSuffix")
                }
                parsed.suggestedTagNames.forEach { tagName ->
                    val isNew = tagName.lowercase() !in existingTagNames
                    MetaPill(if (isNew) "#$tagName (新建)" else "#$tagName")
                }
            }
        }
    }
}

@Composable
private fun MetaPill(text: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun PrivacyBadge(text: String) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                Icons.Rounded.Security,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium
            )
        }
    }
}
