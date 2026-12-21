package com.saifu.android.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saifu.android.system.AutoBookkeepingStore
import com.saifu.domain.model.Account
import com.saifu.domain.model.Category
import com.saifu.domain.model.PendingAutoCapture
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionType
import com.saifu.domain.repository.SaifuPreferences
import com.saifu.domain.repository.SaifuRepository
import com.saifu.domain.usecase.QuickBookkeepingParser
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
        val activeLedgerId = values[4] as Long
        val msg = values[5] as String?

        AutoBookkeepingUiState(
            enabled = enabled,
            pendingCaptures = pending,
            categories = categories.filter { !it.isArchived },
            accounts = accounts.filter { !it.isArchived },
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
        note: String = capture.note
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

            val nowMs = System.currentTimeMillis()
            val tx = Transaction(
                ledgerId = state.activeLedgerId,
                type = type,
                amountCents = amountCents,
                currencyCode = resolvedAccount.currencyCode,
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
                statusMessage.value = "已入账：${MoneyFormatter.formatCents(amountCents)}（${note.ifBlank { capture.sourceLabel }}）"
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
            dedupKey = "${parsed.dedupKey}_${nowMs % 10000}"
        )
        store.enqueue(capture)
        statusMessage.value = "已模拟捕获：${parsed.sourceLabel} ${MoneyFormatter.formatCents(parsed.amountCents)}"
    }

    fun parseQuickPhrase(phrase: String): Boolean {
        val state = uiState.value
        val nowMs = System.currentTimeMillis()
        val parsed = QuickBookkeepingParser.parseQuickPhrase(
            phrase = phrase,
            categories = state.categories,
            accounts = state.accounts,
            nowEpochMs = nowMs
        )
        if (parsed == null) {
            statusMessage.value = "未识别到有效金额，请尝试如「午饭 35 微信」"
            return false
        }
        val capture = PendingAutoCapture(
            id = UUID.randomUUID().toString(),
            source = parsed.source,
            sourceLabel = "一句话快记",
            rawTitle = "本地快记解析",
            rawText = phrase.trim(),
            type = parsed.type,
            amountCents = parsed.amountCents,
            suggestedCategoryId = parsed.suggestedCategoryId,
            suggestedCategoryName = parsed.suggestedCategoryName,
            suggestedAccountId = parsed.suggestedAccountId,
            suggestedAccountName = parsed.suggestedAccountName,
            note = parsed.note,
            capturedAtEpochMs = nowMs,
            dedupKey = "${parsed.dedupKey}_${nowMs % 10000}"
        )
        store.enqueue(capture)
        statusMessage.value = "已解析到待确认列表：${MoneyFormatter.formatCents(parsed.amountCents)}"
        return true
    }

    fun clearMessage() {
        statusMessage.value = null
    }
}
