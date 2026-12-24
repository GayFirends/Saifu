package com.saifu.android.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saifu.android.system.AutoBookkeepingStore
import com.saifu.domain.model.Account
import com.saifu.domain.model.Category
import com.saifu.domain.model.CurrencyRate
import com.saifu.domain.model.PendingAutoCapture
import com.saifu.domain.model.QuickCaptureSource
import com.saifu.domain.model.Tag
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionType
import com.saifu.domain.repository.SaifuPreferences
import com.saifu.domain.repository.SaifuRepository
import com.saifu.domain.usecase.QuickBookkeepingParser
import com.saifu.domain.util.CurrencyConverter
import com.saifu.domain.util.MoneyFormatter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

data class AutoBookkeepingUiState(
    val enabled: Boolean = false,
    val pendingCaptures: List<PendingAutoCapture> = emptyList(),
    val categories: List<Category> = emptyList(),
    val accounts: List<Account> = emptyList(),
    val tags: List<Tag> = emptyList(),
    val currencyRates: List<CurrencyRate> = emptyList(),
    val activeLedgerId: Long = Transaction.DEFAULT_LEDGER_ID,
    val statusMessage: String? = null
)

class AutoBookkeepingViewModel(
    private val repository: SaifuRepository,
    private val preferences: SaifuPreferences,
    private val store: AutoBookkeepingStore
) : ViewModel() {

    private val statusMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<AutoBookkeepingUiState> = combine(
        store.enabled,
        store.pendingCaptures,
        repository.observeCategories(),
        repository.observeAccounts(),
        repository.observeTags(),
        repository.observeCurrencyRates(),
        preferences.activeLedgerId,
        statusMessage
    ) { values ->
        val enabled = values[0] as Boolean
        @Suppress("UNCHECKED_CAST")
        val pending = values[1] as List<PendingAutoCapture>
        @Suppress("UNCHECKED_CAST")
        val categories = values[2] as List<Category>
        @Suppress("UNCHECKED_CAST")
        val accounts = values[3] as List<Account>
        @Suppress("UNCHECKED_CAST")
        val tags = values[4] as List<Tag>
        @Suppress("UNCHECKED_CAST")
        val rates = values[5] as List<CurrencyRate>
        val activeLedgerId = values[6] as Long
        val msg = values[7] as String?

        AutoBookkeepingUiState(
            enabled = enabled,
            pendingCaptures = pending,
            categories = categories.filter { !it.isArchived },
            accounts = accounts.filter { !it.isArchived },
            tags = tags.filter { !it.isArchived },
            currencyRates = rates,
            activeLedgerId = activeLedgerId,
            statusMessage = msg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AutoBookkeepingUiState()
    )

    fun setEnabled(enabled: Boolean) {
        store.setEnabled(enabled)
        statusMessage.value = if (enabled) {
            "已开启支付通知本地监听（仅识别微信支付与支付宝）"
        } else {
            "已关闭支付通知监听"
        }
    }

    fun confirmCapture(
        capture: PendingAutoCapture,
        type: TransactionType = capture.type,
        amountCents: Long = capture.amountCents,
        categoryId: Long? = capture.suggestedCategoryId,
        accountId: Long? = capture.suggestedAccountId,
        note: String = capture.note,
        currencyCode: String = capture.currencyCode
    ) {
        viewModelScope.launch {
            val state = uiState.value
            val resolvedAccount = state.accounts.firstOrNull { it.id == accountId }
                ?: state.accounts.firstOrNull()
            if (resolvedAccount == null) {
                statusMessage.value = "请先在资产页创建一个账户"
                return@launch
            }
            if (amountCents <= 0L) {
                statusMessage.value = "金额必须大于 0"
                return@launch
            }

            val resolvedCategoryId = categoryId
                ?: state.categories.firstOrNull { cat ->
                    when (type) {
                        TransactionType.EXPENSE -> cat.type.name == "EXPENSE" && cat.parentId == null
                        TransactionType.INCOME -> cat.type.name == "INCOME" && cat.parentId == null
                        else -> false
                    }
                }?.id

            val effectiveCurrency = currencyCode.trim().uppercase().ifBlank { resolvedAccount.currencyCode }
            val nowMs = System.currentTimeMillis()
            val tx = Transaction(
                ledgerId = state.activeLedgerId,
                type = type,
                amountCents = amountCents,
                currencyCode = effectiveCurrency,
                categoryId = resolvedCategoryId,
                accountId = resolvedAccount.id,
                occurredAtEpochMs = capture.capturedAtEpochMs,
                note = note.trim(),
                createdAtEpochMs = nowMs,
                updatedAtEpochMs = nowMs,
                externalId = capture.dedupKey
            )
            runCatching {
                repository.addTransaction(tx)
                store.remove(capture.id)
            }.onSuccess {
                val formatted = CurrencyConverter.formatCents(amountCents, effectiveCurrency)
                statusMessage.value = "已入账：$formatted（${note.ifBlank { capture.sourceLabel }}）"
            }.onFailure { err ->
                statusMessage.value = "入账失败：${err.message}"
            }
        }
    }

    fun dismissCapture(captureId: String) {
        store.remove(captureId)
        statusMessage.value = "已忽略该条待确认通知"
    }

    fun clearAllCaptures() {
        store.clearAll()
        statusMessage.value = "已清空待确认列表"
    }

    fun simulatePaymentNotification(packageName: String, title: String, text: String) {
        val state = uiState.value
        val nowMs = System.currentTimeMillis()
        val parsed = QuickBookkeepingParser.parsePaymentNotification(
            packageName = packageName,
            title = title,
            text = text,
            categories = state.categories,
            accounts = state.accounts,
            nowEpochMs = nowMs
        )
        if (parsed == null) {
            statusMessage.value = "模拟通知未能识别为有效支付消息"
            return
        }
        val capture = PendingAutoCapture(
            id = UUID.randomUUID().toString(),
            source = parsed.source,
            sourceLabel = parsed.sourceLabel,
            rawTitle = title,
            rawText = text,
            type = parsed.type,
            amountCents = parsed.amountCents,
            suggestedCategoryId = parsed.suggestedCategoryId,
            suggestedCategoryName = parsed.suggestedCategoryName,
            suggestedAccountId = parsed.suggestedAccountId,
            suggestedAccountName = parsed.suggestedAccountName,
            note = parsed.note,
            capturedAtEpochMs = nowMs,
            dedupKey = "${parsed.dedupKey}_${nowMs % 10000}",
            currencyCode = parsed.currencyCode
        )
        store.enqueue(capture)
        statusMessage.value = "已模拟捕获：${parsed.sourceLabel} ${CurrencyConverter.formatCents(parsed.amountCents, parsed.currencyCode)}"
    }

    fun parseQuickPhrase(
        phrase: String,
        source: QuickCaptureSource = QuickCaptureSource.MANUAL_TEXT
    ): Boolean {
        val state = uiState.value
        val nowMs = System.currentTimeMillis()
        val parsed = QuickBookkeepingParser.parseQuickPhrase(
            phrase = phrase,
            categories = state.categories,
            accounts = state.accounts,
            source = source,
            nowEpochMs = nowMs,
            tags = state.tags,
            currencyRates = state.currencyRates
        )
        if (parsed == null) {
            statusMessage.value = "未识别到有效金额，请尝试如「昨天东京拉面 1500日元 #旅行」"
            return false
        }
        val effectiveType = if (parsed.type == TransactionType.REFUND || parsed.type == TransactionType.TRANSFER) {
            TransactionType.EXPENSE
        } else {
            parsed.type
        }
        val sourceLabel = when (source) {
            QuickCaptureSource.VOICE_INPUT -> "语音速记"
            QuickCaptureSource.OCR_RECEIPT -> "小票 OCR"
            else -> "一句话快记"
        }
        val tagHint = if (parsed.suggestedTagNames.isNotEmpty()) {
            " " + parsed.suggestedTagNames.joinToString(" ") { "#$it" }
        } else {
            ""
        }
        val capture = PendingAutoCapture(
            id = UUID.randomUUID().toString(),
            source = parsed.source,
            sourceLabel = "$sourceLabel · ${parsed.currencyCode}",
            rawTitle = sourceLabel,
            rawText = phrase.trim(),
            type = effectiveType,
            amountCents = parsed.amountCents,
            suggestedCategoryId = parsed.suggestedCategoryId,
            suggestedCategoryName = parsed.suggestedCategoryName,
            suggestedAccountId = parsed.suggestedAccountId,
            suggestedAccountName = parsed.suggestedAccountName,
            note = (parsed.note + tagHint).trim(),
            capturedAtEpochMs = parsed.occurredAtEpochMs ?: nowMs,
            dedupKey = "${parsed.dedupKey}_${nowMs % 10000}",
            currencyCode = parsed.currencyCode
        )
        store.enqueue(capture)
        statusMessage.value = "已解析到待确认列表：${CurrencyConverter.formatCents(parsed.amountCents, parsed.currencyCode)}"
        return true
    }

    fun clearMessage() {
        statusMessage.value = null
    }
}
