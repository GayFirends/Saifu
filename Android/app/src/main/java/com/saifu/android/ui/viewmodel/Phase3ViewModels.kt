package com.saifu.android.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saifu.android.system.AttachmentStorage
import com.saifu.android.system.CsvTemplateStore
import com.saifu.android.system.ExchangeRateSyncClient
import com.saifu.android.system.WebDavSyncClient
import com.saifu.domain.codec.BillImportParser
import com.saifu.domain.codec.JsonBackupCodec
import com.saifu.domain.codec.SnapshotCryptoCodec
import com.saifu.domain.model.Account
import com.saifu.domain.model.BillParseResult
import com.saifu.domain.model.Category
import com.saifu.domain.model.CsvTablePreview
import com.saifu.domain.model.CurrencyRate
import com.saifu.domain.model.CustomCsvMappingTemplate
import com.saifu.domain.model.Ledger
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.WebDavConfig
import com.saifu.domain.repository.SaifuPreferences
import com.saifu.domain.repository.SaifuRepository
import com.saifu.domain.util.CurrencyConverter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------
// 14. Multi-Ledger Management ViewModel (Phase 3)
// ---------------------------------------------------------------------------

data class LedgerManagementUiState(
    val activeLedgers: List<Ledger> = emptyList(),
    val archivedLedgers: List<Ledger> = emptyList(),
    val activeLedgerId: Long = Transaction.DEFAULT_LEDGER_ID,
    val transactionCounts: Map<Long, Int> = emptyMap(),
    val currencies: List<CurrencyRate> = CurrencyConverter.defaultCurrencies(),
    val message: String? = null
)

class LedgerManagementViewModel(
    private val repository: SaifuRepository,
    private val preferences: SaifuPreferences
) : ViewModel() {

    private val messageFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<LedgerManagementUiState> = combine(
        repository.observeLedgers(includeArchived = true),
        preferences.activeLedgerId,
        repository.observeAllTransactions(),
        repository.observeCurrencyRates(),
        messageFlow
    ) { ledgers, activeId, txs, rates, msg ->
        val counts = txs.groupingBy { it.ledgerId }.eachCount()
        LedgerManagementUiState(
            activeLedgers = ledgers.filter { !it.isArchived },
            archivedLedgers = ledgers.filter { it.isArchived },
            activeLedgerId = activeId,
            transactionCounts = counts,
            currencies = rates.ifEmpty { CurrencyConverter.defaultCurrencies() },
            message = msg
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LedgerManagementUiState())

    fun clearMessage() {
        messageFlow.value = null
    }

    fun selectLedger(ledgerId: Long) {
        viewModelScope.launch {
            preferences.setActiveLedgerId(ledgerId)
            val name = uiState.value.activeLedgers.find { it.id == ledgerId }?.name ?: "账本"
            messageFlow.value = "已切换至「$name」"
        }
    }

    fun saveLedger(
        existing: Ledger?,
        name: String,
        iconKey: String,
        colorHex: String,
        baseCurrencyCode: String,
        isShared: Boolean = existing?.isShared ?: false,
        sharedRoomCode: String? = existing?.sharedRoomCode,
        onDone: () -> Unit = {}
    ) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) {
            messageFlow.value = "请输入账本名称"
            return
        }
        val normalizedRoomCode = if (isShared) {
            sharedRoomCode?.trim()?.takeIf { it.isNotEmpty() }
                ?: SharedLedgerViewModel.generateDefaultRoomCode(existing?.id ?: (uiState.value.activeLedgers.size + 1L))
        } else {
            null
        }
        viewModelScope.launch {
            val ledger = if (existing != null) {
                existing.copy(
                    name = trimmed,
                    iconKey = iconKey,
                    colorHex = colorHex,
                    baseCurrencyCode = baseCurrencyCode.uppercase(),
                    isShared = isShared,
                    sharedRoomCode = normalizedRoomCode
                )
            } else {
                Ledger(
                    name = trimmed,
                    iconKey = iconKey,
                    colorHex = colorHex,
                    baseCurrencyCode = baseCurrencyCode.uppercase(),
                    isShared = isShared,
                    sharedRoomCode = normalizedRoomCode,
                    sortOrder = uiState.value.activeLedgers.size + 1
                )
            }
            val savedId = repository.upsertLedger(ledger)
            if (isShared && existing == null) {
                // Seed owner member automatically so AA split is immediately usable
                val existingMembers = repository.observeLedgerMembers(savedId, includeArchived = true).first()
                if (existingMembers.isEmpty()) {
                    repository.upsertLedgerMember(
                        com.saifu.domain.model.LedgerMember(
                            ledgerId = savedId,
                            name = "我",
                            avatarColorHex = colorHex,
                            isOwner = true
                        )
                    )
                }
            }
            messageFlow.value = if (existing == null) "已创建账本「$trimmed」" else "已更新账本「$trimmed」"
            onDone()
        }
    }

    fun setArchived(ledgerId: Long, archived: Boolean) {
        if (ledgerId == Transaction.DEFAULT_LEDGER_ID && archived) {
            messageFlow.value = "默认日常账本不可归档"
            return
        }
        viewModelScope.launch {
            repository.setLedgerArchived(ledgerId, archived)
            if (archived && uiState.value.activeLedgerId == ledgerId) {
                preferences.setActiveLedgerId(Transaction.DEFAULT_LEDGER_ID)
            }
            messageFlow.value = if (archived) "已归档账本" else "已恢复账本"
        }
    }
}

// ---------------------------------------------------------------------------
// 15. Multi-Currency & Exchange Rates ViewModel (Phase 3 + Phase 5 Online FX)
// ---------------------------------------------------------------------------

data class CurrencyManagementUiState(
    val rates: List<CurrencyRate> = emptyList(),
    val autoRefreshEnabled: Boolean = false,
    val lastRefreshEpochMs: Long? = null,
    val isRefreshing: Boolean = false,
    val message: String? = null
)

class CurrencyManagementViewModel(
    private val repository: SaifuRepository,
    private val preferences: SaifuPreferences? = null,
    private val onAutoRefreshScheduleChanged: (Boolean) -> Unit = {}
) : ViewModel() {

    private val isRefreshingFlow = MutableStateFlow(false)
    private val messageFlow = MutableStateFlow<String?>(null)

    private val refreshPrefsFlow = combine(
        preferences?.autoRefreshExchangeRates ?: MutableStateFlow(false),
        preferences?.lastExchangeRateRefreshEpochMs ?: MutableStateFlow(null),
        isRefreshingFlow
    ) { autoRefresh, lastRefresh, refreshing ->
        Triple(autoRefresh, lastRefresh, refreshing)
    }

    val uiState: StateFlow<CurrencyManagementUiState> = combine(
        repository.observeCurrencyRates(),
        refreshPrefsFlow,
        messageFlow
    ) { rates, (autoRefresh, lastRefresh, refreshing), msg ->
        CurrencyManagementUiState(
            rates = rates.ifEmpty { CurrencyConverter.defaultCurrencies() },
            autoRefreshEnabled = autoRefresh,
            lastRefreshEpochMs = lastRefresh,
            isRefreshing = refreshing,
            message = msg
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CurrencyManagementUiState())

    fun clearMessage() {
        messageFlow.value = null
    }

    fun setAutoRefreshEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferences?.setAutoRefreshExchangeRates(enabled)
            onAutoRefreshScheduleChanged(enabled)
            messageFlow.value = if (enabled) "已开启每日自动刷新在线汇率" else "已关闭每日自动刷新汇率"
        }
    }

    fun refreshOnlineRates() {
        val prefs = preferences
        if (isRefreshingFlow.value) return
        viewModelScope.launch {
            isRefreshingFlow.value = true
            try {
                val result = if (prefs != null) {
                    ExchangeRateSyncClient.fetchAndPersist(repository, prefs)
                } else {
                    Result.failure(IllegalStateException("偏好设置未初始化"))
                }
                messageFlow.value = result.fold(
                    onSuccess = { res ->
                        val dateSuffix = res.sourceDate?.let { "（数据日期 $it）" }.orEmpty()
                        "已通过 ${res.providerName} 刷新 ${res.updatedCount} 种汇率$dateSuffix"
                    },
                    onFailure = { e ->
                        "在线刷新失败（已保留本地离线汇率）：${e.message ?: "网络不可用"}"
                    }
                )
            } finally {
                isRefreshingFlow.value = false
            }
        }
    }

    fun saveRate(code: String, displayName: String, symbol: String, rateToCny: Double, onDone: () -> Unit = {}) {
        val normCode = code.trim().uppercase()
        if (normCode.length != 3) {
            messageFlow.value = "币种代码需为 3 位字母（如 USD、JPY）"
            return
        }
        if (rateToCny <= 0.0) {
            messageFlow.value = "汇率必须大于 0"
            return
        }
        viewModelScope.launch {
            repository.upsertCurrencyRate(
                CurrencyRate(
                    currencyCode = normCode,
                    displayName = displayName.trim().ifBlank { normCode },
                    symbol = symbol.trim().ifBlank { normCode },
                    rateToCny = if (normCode == CurrencyConverter.DEFAULT_CURRENCY) 1.0 else rateToCny
                )
            )
            messageFlow.value = "已更新 $normCode 汇率"
            onDone()
        }
    }

    fun resetDefaults() {
        viewModelScope.launch {
            repository.resetDefaultCurrencyRates(System.currentTimeMillis())
            messageFlow.value = "已恢复内置默认参考汇率"
        }
    }
}

// ---------------------------------------------------------------------------
// 16. Multi-Platform Bill Import ViewModel (Phase 3 + Phase 4.2)
// ---------------------------------------------------------------------------

data class BillImportUiState(
    val accounts: List<Account> = emptyList(),
    val ledgers: List<Ledger> = emptyList(),
    val categories: List<Category> = emptyList(),
    val targetAccountId: Long? = null,
    val targetLedgerId: Long = Transaction.DEFAULT_LEDGER_ID,
    val lastFileName: String = "",
    val rawCsvText: String? = null,
    val csvPreview: CsvTablePreview? = null,
    val savedTemplates: List<CustomCsvMappingTemplate> = emptyList(),
    val activeTemplateId: String? = null,
    val parseResult: BillParseResult? = null,
    val selectedExternalIds: Set<String> = emptySet(),
    val categoryOverrides: Map<String, Long?> = emptyMap(),
    val isParsingFile: Boolean = false,
    val isImporting: Boolean = false,
    val message: String? = null
)

class BillImportViewModel(
    private val repository: SaifuRepository,
    private val preferences: SaifuPreferences,
    private val templateStore: CsvTemplateStore? = null
) : ViewModel() {

    private val parseResultFlow = MutableStateFlow<BillParseResult?>(null)
    private val selectedIdsFlow = MutableStateFlow<Set<String>>(emptySet())
    private val categoryOverridesFlow = MutableStateFlow<Map<String, Long?>>(emptyMap())
    private val targetAccountFlow = MutableStateFlow<Long?>(null)
    private val targetLedgerFlow = MutableStateFlow<Long?>(null)
    private val rawCsvFlow = MutableStateFlow<String?>(null)
    private val csvPreviewFlow = MutableStateFlow<CsvTablePreview?>(null)
    private val lastFileNameFlow = MutableStateFlow("")
    private val activeTemplateIdFlow = MutableStateFlow<String?>(null)
    private val isParsingFileFlow = MutableStateFlow(false)
    private val isImportingFlow = MutableStateFlow(false)
    private val messageFlow = MutableStateFlow<String?>(null)

    private val baseDataFlow = combine(
        repository.observeAccounts(includeArchived = false),
        repository.observeLedgers(includeArchived = false),
        repository.observeCategories(includeArchived = false),
        preferences.activeLedgerId
    ) { accs, ledgers, cats, activeLedger -> Quadruple(accs, ledgers, cats, activeLedger) }

    private val selectionFlow = combine(
        parseResultFlow,
        selectedIdsFlow,
        categoryOverridesFlow,
        targetAccountFlow,
        targetLedgerFlow
    ) { parse, selected, overrides, accId, ledgerId ->
        BillSelectionState(parse, selected, overrides, accId, ledgerId)
    }

    private val csvContextFlow = combine(
        lastFileNameFlow,
        rawCsvFlow,
        csvPreviewFlow,
        templateStore?.templates ?: MutableStateFlow(emptyList()),
        activeTemplateIdFlow
    ) { fileName, rawCsv, preview, templates, activeTpl ->
        BillCsvContextState(fileName, rawCsv, preview, templates, activeTpl)
    }

    private val statusFlow = combine(
        isParsingFileFlow,
        isImportingFlow,
        messageFlow
    ) { parsing, importing, msg -> Triple(parsing, importing, msg) }

    val uiState: StateFlow<BillImportUiState> = combine(
        baseDataFlow,
        selectionFlow,
        csvContextFlow,
        statusFlow
    ) { (accs, ledgers, cats, activeLedger), sel, csvCtx, (parsing, importing, msg) ->
        BillImportUiState(
            accounts = accs,
            ledgers = ledgers,
            categories = cats,
            targetAccountId = sel.targetAccountId ?: accs.firstOrNull()?.id,
            targetLedgerId = sel.targetLedgerId ?: activeLedger,
            lastFileName = csvCtx.fileName,
            rawCsvText = csvCtx.rawCsvText,
            csvPreview = csvCtx.csvPreview,
            savedTemplates = csvCtx.savedTemplates,
            activeTemplateId = csvCtx.activeTemplateId,
            parseResult = sel.parseResult,
            selectedExternalIds = sel.selectedIds,
            categoryOverrides = sel.categoryOverrides,
            isParsingFile = parsing,
            isImporting = importing,
            message = msg
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BillImportUiState())

    fun clearMessage() {
        messageFlow.value = null
    }

    fun setParsingFile(parsing: Boolean) {
        isParsingFileFlow.value = parsing
    }

    fun selectTargetAccount(accountId: Long) {
        targetAccountFlow.value = accountId
    }

    fun selectTargetLedger(ledgerId: Long) {
        targetLedgerFlow.value = ledgerId
    }

    fun parseCsvText(rawText: String, fileName: String = "") {
        viewModelScope.launch {
            isParsingFileFlow.value = true
            try {
                lastFileNameFlow.value = fileName
                rawCsvFlow.value = rawText
                csvPreviewFlow.value = BillImportParser.inspectCsvTable(rawText)
                activeTemplateIdFlow.value = null
                categoryOverridesFlow.value = emptyMap()

                val categories = repository.observeCategories(includeArchived = false).first()
                val existing = repository.observeAllTransactions().first()
                val result = BillImportParser.parseCsv(
                    rawText = rawText,
                    categories = categories,
                    existingTransactions = existing
                )
                applyParseResult(result)
            } finally {
                isParsingFileFlow.value = false
            }
        }
    }

    fun parseWithTemplate(
        template: CustomCsvMappingTemplate,
        saveTemplate: Boolean = false
    ) {
        val rawText = rawCsvFlow.value
        if (rawText.isNullOrBlank()) {
            messageFlow.value = "请先选择 CSV 文件后再应用自定义模板"
            return
        }
        if (saveTemplate) {
            templateStore?.saveTemplate(template)
        }
        viewModelScope.launch {
            isParsingFileFlow.value = true
            try {
                activeTemplateIdFlow.value = template.id
                categoryOverridesFlow.value = emptyMap()
                val categories = repository.observeCategories(includeArchived = false).first()
                val existing = repository.observeAllTransactions().first()
                val result = BillImportParser.parseWithCustomTemplate(
                    rawText = rawText,
                    template = template,
                    categories = categories,
                    existingTransactions = existing
                )
                applyParseResult(result)
            } finally {
                isParsingFileFlow.value = false
            }
        }
    }

    fun deleteTemplate(templateId: String) {
        templateStore?.deleteTemplate(templateId)
        if (activeTemplateIdFlow.value == templateId) {
            activeTemplateIdFlow.value = null
        }
        messageFlow.value = "已删除自定义模板"
    }

    fun parseBankPdfText(rawText: String, fileName: String = "") {
        viewModelScope.launch {
            isParsingFileFlow.value = true
            try {
                lastFileNameFlow.value = fileName
                rawCsvFlow.value = null
                csvPreviewFlow.value = null
                activeTemplateIdFlow.value = null
                categoryOverridesFlow.value = emptyMap()

                val categories = repository.observeCategories(includeArchived = false).first()
                val existing = repository.observeAllTransactions().first()
                val defaultCurrency = uiState.value.accounts
                    .firstOrNull { it.id == uiState.value.targetAccountId }
                    ?.currencyCode
                    ?: CurrencyConverter.DEFAULT_CURRENCY
                val result = BillImportParser.parseBankPdfText(
                    rawText = rawText,
                    categories = categories,
                    existingTransactions = existing,
                    defaultCurrency = defaultCurrency
                )
                applyParseResult(result)
            } finally {
                isParsingFileFlow.value = false
            }
        }
    }

    private fun applyParseResult(result: BillParseResult) {
        parseResultFlow.value = result
        if (result.errorMessage != null) {
            selectedIdsFlow.value = emptySet()
            messageFlow.value = result.errorMessage
        } else {
            val newIds = result.items.filter { !it.isDuplicate }.map { it.externalId }.toSet()
            selectedIdsFlow.value = newIds
            messageFlow.value = "${result.source.displayName}解析完成：共 ${result.items.size} 条，新增 ${newIds.size} 条，重复 ${result.duplicateCount} 条"
        }
    }

    fun toggleItem(externalId: String) {
        val current = selectedIdsFlow.value
        selectedIdsFlow.value = if (externalId in current) current - externalId else current + externalId
    }

    fun overrideCategory(externalId: String, categoryId: Long?) {
        categoryOverridesFlow.value = categoryOverridesFlow.value + (externalId to categoryId)
    }

    fun selectAllNew() {
        val items = parseResultFlow.value?.items.orEmpty()
        selectedIdsFlow.value = items.filter { !it.isDuplicate }.map { it.externalId }.toSet()
    }

    fun clearSelection() {
        selectedIdsFlow.value = emptySet()
    }

    fun importSelected(onDone: () -> Unit = {}) {
        val state = uiState.value
        val accountId = state.targetAccountId
        val targetAccountCurrency = state.accounts
            .firstOrNull { it.id == accountId }
            ?.currencyCode
            ?: CurrencyConverter.DEFAULT_CURRENCY
        val items = state.parseResult?.items.orEmpty()
            .filter { it.externalId in state.selectedExternalIds }
        if (accountId == null) {
            messageFlow.value = "请先选择入账账户"
            return
        }
        if (items.isEmpty()) {
            messageFlow.value = "请至少勾选 1 条待导入账单"
            return
        }
        viewModelScope.launch {
            isImportingFlow.value = true
            try {
                val now = System.currentTimeMillis()
                val txs = items.map { item ->
                    Transaction(
                        ledgerId = state.targetLedgerId,
                        type = item.type,
                        amountCents = item.amountCents,
                        currencyCode = item.currencyCode.ifBlank { targetAccountCurrency },
                        categoryId = if (item.externalId in state.categoryOverrides) {
                            state.categoryOverrides[item.externalId]
                        } else {
                            item.suggestedCategoryId
                        },
                        accountId = accountId,
                        occurredAtEpochMs = item.occurredAtEpochMs,
                        note = item.note,
                        externalId = item.externalId,
                        createdAtEpochMs = now,
                        updatedAtEpochMs = now
                    )
                }
                val imported = repository.importTransactionsBatch(txs)
                messageFlow.value = "成功导入 $imported 笔账单并同步更新账户余额"
                parseResultFlow.value = null
                selectedIdsFlow.value = emptySet()
                onDone()
            } catch (e: Exception) {
                messageFlow.value = e.message ?: "导入失败"
            } finally {
                isImportingFlow.value = false
            }
        }
    }
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

private data class BillSelectionState(
    val parseResult: BillParseResult?,
    val selectedIds: Set<String>,
    val categoryOverrides: Map<String, Long?>,
    val targetAccountId: Long?,
    val targetLedgerId: Long?
)

private data class BillCsvContextState(
    val fileName: String,
    val rawCsvText: String?,
    val csvPreview: CsvTablePreview?,
    val savedTemplates: List<CustomCsvMappingTemplate>,
    val activeTemplateId: String?
)

// ---------------------------------------------------------------------------
// 17. WebDAV Cloud Sync ViewModel (Phase 3)
// ---------------------------------------------------------------------------

data class WebDavSyncUiState(
    val config: WebDavConfig = WebDavConfig(),
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val isError: Boolean = false
)

class WebDavSyncViewModel(
    private val repository: SaifuRepository,
    private val preferences: SaifuPreferences,
    private val attachmentStorage: AttachmentStorage? = null
) : ViewModel() {

    private val isBusyFlow = MutableStateFlow(false)
    private val statusFlow = MutableStateFlow<Pair<String?, Boolean>>(null to false)

    val uiState: StateFlow<WebDavSyncUiState> = combine(
        preferences.webDavConfig,
        isBusyFlow,
        statusFlow
    ) { config, busy, (msg, err) ->
        WebDavSyncUiState(
            config = config,
            isBusy = busy,
            statusMessage = msg,
            isError = err
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WebDavSyncUiState())

    fun clearStatus() {
        statusFlow.value = null to false
    }

    fun saveConfig(config: WebDavConfig) {
        viewModelScope.launch {
            preferences.saveWebDavConfig(config)
            statusFlow.value = "已保存 WebDAV 配置" to false
        }
    }

    fun testConnection(config: WebDavConfig) {
        if (isBusyFlow.value) return
        viewModelScope.launch {
            isBusyFlow.value = true
            try {
                preferences.saveWebDavConfig(config)
                val result = WebDavSyncClient.testConnection(config)
                statusFlow.value = result.fold(
                    onSuccess = { msg -> msg to false },
                    onFailure = { e -> (e.message ?: "连接失败") to true }
                )
            } catch (e: Exception) {
                statusFlow.value = (e.message ?: "连接失败") to true
            } finally {
                isBusyFlow.value = false
            }
        }
    }

    /**
     * Phase 4.1 recommended bidirectional incremental merge sync (LWW + Tombstones + SHA-256 attachments).
     */
    fun syncIncremental(config: WebDavConfig) {
        if (isBusyFlow.value) return
        val storage = attachmentStorage
        if (storage == null) {
            pushToCloud(config)
            return
        }
        viewModelScope.launch {
            isBusyFlow.value = true
            try {
                preferences.saveWebDavConfig(config)
                val result = WebDavSyncClient.syncIncremental(
                    config = config,
                    repository = repository,
                    preferences = preferences,
                    attachmentStorage = storage
                )
                statusFlow.value = result.fold(
                    onSuccess = { report ->
                        val e2eeTag = if (report.encrypted) " · E2EE 已加密" else ""
                        val detail = if (report.remoteCreatedFresh) {
                            "已首次同步至云端（Schema v5$e2eeTag，${report.mergedTransactionCount} 笔流水，上传附件 ${report.uploadedAttachments} 张）"
                        } else {
                            val s = report.mergeSummary
                            "双向合并同步完成（Schema v5$e2eeTag）：共 ${report.mergedTransactionCount} 笔流水（新增 ${s.addedFromRemoteCount}、更新 ${s.updatedFromRemoteCount}、删除 ${s.deletedByTombstoneCount}），附件 ↑${report.uploadedAttachments} / ↓${report.downloadedAttachments}"
                        }
                        detail to false
                    },
                    onFailure = { e ->
                        (e.message ?: "双向增量同步失败") to true
                    }
                )
            } catch (e: Exception) {
                statusFlow.value = (e.message ?: "双向增量同步失败") to true
            } finally {
                isBusyFlow.value = false
            }
        }
    }

    fun pushToCloud(config: WebDavConfig) {
        if (isBusyFlow.value) return
        viewModelScope.launch {
            isBusyFlow.value = true
            try {
                preferences.saveWebDavConfig(config)
                WebDavSyncClient.withSyncLock {
                    val now = System.currentTimeMillis()
                    val startDay = preferences.budgetStartDay.first()
                    val rawSnapshot = repository.createBackupSnapshot(now).copy(budgetStartDay = startDay)
                    val snapshot = attachmentStorage?.prepareSnapshotWithAttachments(rawSnapshot) ?: rawSnapshot
                    var uploadedAttachments = 0
                    if (config.syncAttachments && attachmentStorage != null && snapshot.attachments.isNotEmpty()) {
                        for ((idx, item) in snapshot.attachments.withIndex()) {
                            val bytes = attachmentStorage.readAttachmentBytesByHash(item.sha256) ?: continue
                            if (WebDavSyncClient.uploadAttachmentBytes(config, item.sha256, bytes, ensureDir = idx == 0).getOrThrow()) {
                                uploadedAttachments++
                            }
                        }
                    }
                    val rawJson = WebDavSyncClient.encodeSnapshotForUpload(snapshot, config, now).getOrThrow()
                    WebDavSyncClient.uploadBackupJson(config, rawJson).getOrThrow()
                    preferences.updateWebDavLastSync(now)
                    val e2eeTag = if (config.isE2eeReady) " · E2EE 已加密" else ""
                    statusFlow.value = "已强制推送至云端（Schema v5$e2eeTag，${snapshot.transactions.size} 笔流水，新上传附件 $uploadedAttachments 张）" to false
                }
            } catch (e: Exception) {
                statusFlow.value = (e.message ?: "上传失败") to true
            } finally {
                isBusyFlow.value = false
            }
        }
    }

    fun pullFromCloud(config: WebDavConfig) {
        if (isBusyFlow.value) return
        viewModelScope.launch {
            isBusyFlow.value = true
            try {
                preferences.saveWebDavConfig(config)
                WebDavSyncClient.withSyncLock {
                    val rawJson = WebDavSyncClient.downloadBackupJson(config).getOrThrow()
                    val wasEncrypted = SnapshotCryptoCodec.isEncryptedEnvelope(rawJson)
                    val snapshot = WebDavSyncClient.decodeDownloadedSnapshot(rawJson, config).getOrThrow()
                    var downloadedAttachments = 0
                    if (config.syncAttachments && attachmentStorage != null) {
                        val hashes = snapshot.transactions
                            .flatMap { it.attachmentPaths }
                            .mapNotNull { com.saifu.domain.usecase.SnapshotMerger.extractAttachmentHash(it) }
                            .toSet()
                        for (hash in hashes) {
                            if (!attachmentStorage.hasLocalAttachment(hash)) {
                                val bytes = WebDavSyncClient.downloadAttachmentBytes(config, hash).getOrThrow()
                                if (bytes != null) {
                                    attachmentStorage.saveDownloadedAttachment(hash, bytes)
                                    downloadedAttachments++
                                }
                            }
                        }
                    }
                    repository.restoreBackupSnapshot(snapshot)
                    preferences.setBudgetStartDay(snapshot.budgetStartDay)
                    preferences.updateWebDavLastSync(System.currentTimeMillis())
                    val e2eeTag = if (wasEncrypted) " · E2EE 已解密" else ""
                    statusFlow.value = "已从云端覆盖恢复（${snapshot.transactions.size} 笔流水，Schema v${snapshot.schemaVersion}$e2eeTag，下载附件 $downloadedAttachments 张）" to false
                }
            } catch (e: Exception) {
                statusFlow.value = (e.message ?: "拉取失败") to true
            } finally {
                isBusyFlow.value = false
            }
        }
    }
}
