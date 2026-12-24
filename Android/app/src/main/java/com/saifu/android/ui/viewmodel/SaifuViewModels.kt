package com.saifu.android.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.saifu.domain.codec.CsvBackupCodec
import com.saifu.domain.codec.JsonBackupCodec
import com.saifu.domain.codec.SnapshotCryptoCodec
import com.saifu.domain.model.Account
import com.saifu.domain.model.AccountType
import com.saifu.domain.model.AnnualHeatmapData
import com.saifu.domain.model.AppLanguage
import com.saifu.domain.model.Budget
import com.saifu.domain.model.BudgetPeriod
import com.saifu.domain.model.BudgetProgress
import com.saifu.domain.model.CashFlowSankeyData
import com.saifu.domain.model.Category
import com.saifu.domain.model.CategoryType
import com.saifu.domain.model.CreditCardStatus
import com.saifu.domain.model.CurrencyRate
import com.saifu.domain.model.DailySummary
import com.saifu.domain.model.DayTransactionGroup
import com.saifu.domain.model.InstallmentPlan
import com.saifu.domain.model.InstallmentStatus
import com.saifu.domain.model.Ledger
import com.saifu.domain.model.LedgerMember
import com.saifu.domain.model.LedgerSummary
import com.saifu.domain.model.NetWorthPoint
import com.saifu.domain.model.NetWorthSummary
import com.saifu.domain.model.QuickParsedTransaction
import com.saifu.domain.model.ReimbursementStatus
import com.saifu.domain.model.SavingsGoalStatus
import com.saifu.domain.model.SearchFilter
import com.saifu.domain.model.SplitMethod
import com.saifu.domain.model.StatisticsReport
import com.saifu.domain.model.Tag
import com.saifu.domain.model.ThemeMode
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionDetail
import com.saifu.domain.model.TransactionSplit
import com.saifu.domain.model.TransactionType
import com.saifu.domain.repository.SaifuPreferences
import com.saifu.domain.repository.SaifuRepository
import com.saifu.domain.usecase.BalanceDeltaCalculator
import com.saifu.domain.usecase.BudgetCycleCalculator
import com.saifu.domain.usecase.CreditCardCalculator
import com.saifu.domain.usecase.LedgerAnalytics
import com.saifu.domain.usecase.SharedLedgerCalculator
import com.saifu.domain.util.CurrencyConverter
import com.saifu.domain.util.ExpressionEvaluator
import com.saifu.domain.util.MoneyFormatter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

inline fun <reified VM : ViewModel> viewModelFactory(crossinline create: () -> VM): ViewModelProvider.Factory {
    return object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = create() as T
    }
}

// ---------------------------------------------------------------------------
// 1. Ledger & Calendar ViewModel
// ---------------------------------------------------------------------------

data class LedgerUiState(
    val yearMonth: YearMonth = YearMonth.now(),
    val summary: LedgerSummary = LedgerSummary(0L, 0L, 0L, 0),
    val dayGroups: List<DayTransactionGroup> = emptyList(),
    val dailySummaries: Map<LocalDate, DailySummary> = emptyMap(),
    val totalBudgetProgress: BudgetProgress? = null,
    val budgetPeriod: BudgetPeriod = BudgetCycleCalculator.periodForAnchor(YearMonth.now(), 1),
    val pendingReimbursementCount: Int = 0,
    val pendingReimbursementCents: Long = 0L,
    val activeLedger: Ledger? = null,
    val activeLedgers: List<Ledger> = emptyList()
)

@OptIn(ExperimentalCoroutinesApi::class)
class LedgerViewModel(
    private val repository: SaifuRepository,
    private val preferences: SaifuPreferences,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val todayProvider: () -> LocalDate = { LocalDate.now(zoneId) }
) : ViewModel() {

    private val selectedMonth = MutableStateFlow(YearMonth.from(todayProvider()))

    val uiState: StateFlow<LedgerUiState> = combine(
        selectedMonth,
        preferences.budgetStartDay,
        preferences.activeLedgerId
    ) { ym, rawStartDay, activeLedgerId ->
        Triple(ym, BudgetCycleCalculator.normalizeStartDay(rawStartDay), activeLedgerId)
    }.flatMapLatest { (ym, startDay, activeLedgerId) ->
        val (monthStartMs, monthEndMs) = LedgerAnalytics.monthRangeEpochMs(ym, zoneId)
        val today = todayProvider()
        val budgetPeriod = if (ym == YearMonth.from(today)) {
            BudgetCycleCalculator.periodContaining(today, startDay)
        } else {
            BudgetCycleCalculator.periodForAnchor(ym, startDay)
        }
        val (budgetStartMs, budgetEndMs) = BudgetCycleCalculator.periodRangeEpochMs(budgetPeriod, zoneId)
        val monthTxsFlow = repository.observeTransactionsInRange(monthStartMs, monthEndMs)
        val budgetTxsFlow = if (budgetStartMs == monthStartMs && budgetEndMs == monthEndMs) {
            monthTxsFlow
        } else {
            repository.observeTransactionsInRange(budgetStartMs, budgetEndMs)
        }

        val metadataFlow = combine(
            repository.observeCategories(includeArchived = true),
            repository.observeAccounts(includeArchived = true),
            repository.observeTags(includeArchived = true),
            repository.observeAllBudgets(),
            combine(
                repository.observeLedgers(includeArchived = false),
                repository.observeCurrencyRates()
            ) { ledgers, rates -> ledgers to rates }
        ) { cats, accs, tags, allBudgets, (ledgers, rates) ->
            LedgerMetadata(cats, accs, tags, allBudgets, ledgers, rates)
        }

        combine(
            monthTxsFlow,
            budgetTxsFlow,
            repository.observeAllTransactions(),
            metadataFlow
        ) { rawMonthTxs, rawBudgetTxs, rawAllTxs, meta ->
            val monthTxs = rawMonthTxs.filter { it.ledgerId == activeLedgerId }
            val budgetTxs = rawBudgetTxs.filter { it.ledgerId == activeLedgerId }
            val allTxs = rawAllTxs.filter { it.ledgerId == activeLedgerId }
            val currentLedger = meta.ledgers.firstOrNull { it.id == activeLedgerId }
                ?: meta.ledgers.firstOrNull()
            val baseCurrency = currentLedger?.baseCurrencyCode ?: CurrencyConverter.DEFAULT_CURRENCY
            val rateMap = meta.rates.associateBy { it.currencyCode }
            val details = LedgerAnalytics.toDetails(
                transactions = monthTxs,
                categories = meta.categories,
                accounts = meta.accounts,
                tags = meta.tags,
                allTransactionsForLinking = allTxs
            )
            val summary = LedgerAnalytics.summarize(
                transactions = monthTxs,
                baseCurrencyCode = baseCurrency,
                rates = rateMap
            )
            val groups = LedgerAnalytics.groupByDay(details, zoneId)
            val dailyMap = LedgerAnalytics.dailySummariesForMonth(monthTxs, ym, zoneId)
            val ledgerBudgets = meta.allBudgets.filter { it.ledgerId == activeLedgerId }
            val resolvedBudgets = BudgetCycleCalculator.resolveEffectiveBudgets(
                allBudgets = ledgerBudgets,
                targetPeriodKey = budgetPeriod.periodKey
            )
            val totalBudget = LedgerAnalytics.calculateResolvedBudgetProgresses(
                resolvedBudgets = resolvedBudgets,
                transactionsInPeriod = budgetTxs,
                categories = meta.categories,
                baseCurrencyCode = baseCurrency,
                rates = rateMap
            ).firstOrNull { it.budget.categoryId == null }
            val reimbSummary = LedgerAnalytics.summarizeReimbursements(allTxs)
            LedgerUiState(
                yearMonth = ym,
                summary = summary,
                dayGroups = groups,
                dailySummaries = dailyMap,
                totalBudgetProgress = totalBudget,
                budgetPeriod = budgetPeriod,
                pendingReimbursementCount = reimbSummary.pendingCount,
                pendingReimbursementCents = reimbSummary.pendingTotalCents,
                activeLedger = currentLedger,
                activeLedgers = meta.ledgers
            )
        }
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        LedgerUiState(
            yearMonth = YearMonth.from(todayProvider()),
            budgetPeriod = BudgetCycleCalculator.periodContaining(todayProvider(), 1)
        )
    )

    fun previousMonth() {
        selectedMonth.update { it.minusMonths(1) }
    }

    fun nextMonth() {
        selectedMonth.update { it.plusMonths(1) }
    }

    fun selectMonth(yearMonth: YearMonth) {
        selectedMonth.value = yearMonth
    }

    fun switchLedger(ledgerId: Long) {
        viewModelScope.launch {
            preferences.setActiveLedgerId(ledgerId)
        }
    }
}

private data class LedgerMetadata(
    val categories: List<Category>,
    val accounts: List<Account>,
    val tags: List<Tag>,
    val allBudgets: List<Budget>,
    val ledgers: List<Ledger>,
    val rates: List<CurrencyRate>
)

private data class AddEditRefData(
    val categories: List<Category>,
    val accounts: List<Account>,
    val tags: List<Tag>,
    val rates: List<CurrencyRate>
)

private data class SearchRefData(
    val categories: List<Category>,
    val accounts: List<Account>,
    val tags: List<Tag>,
    val activeLedgerId: Long
)

// ---------------------------------------------------------------------------
// 2. Add / Edit Transaction ViewModel
// ---------------------------------------------------------------------------

data class AddEditUiState(
    val transactionId: Long? = null,
    val type: TransactionType = TransactionType.EXPENSE,
    val amountExpression: String = "",
    val selectedCategoryId: Long? = null,
    val selectedAccountId: Long? = null,
    val selectedToAccountId: Long? = null,
    val occurredAtEpochMs: Long = System.currentTimeMillis(),
    val note: String = "",
    val selectedTagIds: List<Long> = emptyList(),
    val attachmentPaths: List<String> = emptyList(),
    val reimbursementStatus: ReimbursementStatus = ReimbursementStatus.NONE,
    val reimbursedAtEpochMs: Long? = null,
    val reimbursedAccountId: Long? = null,
    val relatedTransactionId: Long? = null,
    val recurringRuleId: Long? = null,
    val installmentPlanId: Long? = null,
    val ledgerId: Long = Transaction.DEFAULT_LEDGER_ID,
    val currencyCode: String = "CNY",
    val isSharedLedger: Boolean = false,
    val ledgerMembers: List<LedgerMember> = emptyList(),
    val paidByMemberId: Long? = null,
    val splitMethod: SplitMethod? = null,
    val splits: List<TransactionSplit> = emptyList(),
    val availableCurrencies: List<CurrencyRate> = emptyList(),
    val activeCategories: List<Category> = emptyList(),
    val activeAccounts: List<Account> = emptyList(),
    val activeTags: List<Tag> = emptyList(),
    val linkedOffsets: List<Transaction> = emptyList(),
    val relatedOriginalTransaction: Transaction? = null,
    val errorMessage: String? = null,
    val statusMessage: String? = null,
    val isSaving: Boolean = false
) {
    val isEditMode: Boolean get() = transactionId != null
    val isRefundRecord: Boolean get() = type == TransactionType.REFUND
    val hasPendingOperator: Boolean get() = ExpressionEvaluator.hasPendingOperator(amountExpression)
    val evaluatedCents: Long? get() = ExpressionEvaluator.evaluateToCents(amountExpression)

    val categoriesForCurrentType: List<Category>
        get() = when (type) {
            TransactionType.EXPENSE, TransactionType.REFUND ->
                activeCategories.filter { it.type == CategoryType.EXPENSE }
            TransactionType.INCOME ->
                activeCategories.filter { it.type == CategoryType.INCOME }
            TransactionType.TRANSFER -> emptyList()
        }

    val topLevelCategoriesForCurrentType: List<Category>
        get() = categoriesForCurrentType.filter { it.parentId == null }

    fun subCategoriesFor(parentId: Long): List<Category> =
        categoriesForCurrentType.filter { it.parentId == parentId }

    val selectedTopLevelCategoryId: Long?
        get() {
            val cid = selectedCategoryId ?: return null
            val cat = categoriesForCurrentType.firstOrNull { it.id == cid } ?: return cid
            return cat.parentId ?: cat.id
        }

    val refundedTotalCents: Long
        get() = linkedOffsets.sumOf { it.amountCents }

    val remainingRefundableCents: Long
        get() = if (type == TransactionType.EXPENSE) {
            ((evaluatedCents ?: 0L) - refundedTotalCents).coerceAtLeast(0L)
        } else {
            0L
        }
}

class AddEditTransactionViewModel(
    private val repository: SaifuRepository,
    private val editTransactionId: Long?,
    private val presetType: TransactionType?,
    private val presetDateEpochMs: Long?,
    private val activeLedgerId: Long = Transaction.DEFAULT_LEDGER_ID
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        AddEditUiState(
            transactionId = editTransactionId,
            type = presetType ?: TransactionType.EXPENSE,
            occurredAtEpochMs = presetDateEpochMs ?: System.currentTimeMillis(),
            ledgerId = activeLedgerId
        )
    )
    val uiState: StateFlow<AddEditUiState> = _uiState.asStateFlow()

    private val preservedEditIds = MutableStateFlow<Triple<Long?, Long?, Long?>>(Triple(null, null, null))
    private var existingLoaded: Boolean = editTransactionId == null

    init {
        viewModelScope.launch {
            repository.ensureDefaultSeedData(System.currentTimeMillis())

            // Load existing transaction first in edit mode so archived category/account IDs are preserved
            if (editTransactionId != null) {
                reloadExistingTransaction(editTransactionId)
                existingLoaded = true
            }

            // Observe categories, accounts, tags & currencies (including archived so edited records keep their references)
            launch {
                combine(
                    repository.observeCategories(includeArchived = true),
                    repository.observeAccounts(includeArchived = true),
                    repository.observeTags(includeArchived = false),
                    repository.observeCurrencyRates(),
                    preservedEditIds
                ) { allCats, allAccs, tags, rates, preserved ->
                    val (preservedCatId, preservedAccId, preservedToAccId) = preserved
                    val preservedParentCatId = preservedCatId?.let { cid ->
                        allCats.firstOrNull { it.id == cid }?.parentId
                    }
                    val visibleCats = allCats.filter { cat ->
                        !cat.isArchived || cat.id == preservedCatId || cat.id == preservedParentCatId
                    }
                    val visibleAccs = allAccs.filter { acc ->
                        !acc.isArchived || acc.id == preservedAccId || acc.id == preservedToAccId
                    }
                    AddEditRefData(visibleCats, visibleAccs, tags, rates)
                }.collect { (cats, accs, tags, rates) ->
                    _uiState.update { state ->
                        val matchingCats = when (state.type) {
                            TransactionType.EXPENSE, TransactionType.REFUND ->
                                cats.filter { it.type == CategoryType.EXPENSE }
                            TransactionType.INCOME ->
                                cats.filter { it.type == CategoryType.INCOME }
                            TransactionType.TRANSFER -> emptyList()
                        }
                        val topLevelFirst = matchingCats.firstOrNull { !it.isArchived && it.parentId == null }
                            ?: matchingCats.firstOrNull { !it.isArchived }
                            ?: matchingCats.firstOrNull()
                        val defaultCatId = if (editTransactionId != null && !existingLoaded) {
                            state.selectedCategoryId
                        } else {
                            state.selectedCategoryId
                                ?.takeIf { id -> matchingCats.any { it.id == id } }
                                ?: topLevelFirst?.id
                        }
                        val defaultAccId = state.selectedAccountId
                            ?.takeIf { id -> accs.any { it.id == id } }
                            ?: accs.firstOrNull { !it.isArchived }?.id
                            ?: accs.firstOrNull()?.id
                        val defaultToAccId = state.selectedToAccountId
                            ?.takeIf { id -> accs.any { it.id == id } }
                            ?: accs.firstOrNull { !it.isArchived && it.id != defaultAccId }?.id
                            ?: accs.firstOrNull { it.id != defaultAccId }?.id
                        state.copy(
                            activeCategories = cats,
                            activeAccounts = accs,
                            activeTags = tags,
                            availableCurrencies = rates,
                            selectedCategoryId = if (state.type == TransactionType.TRANSFER) null else defaultCatId,
                            selectedAccountId = defaultAccId,
                            selectedToAccountId = defaultToAccId
                        )
                    }
                }
            }

            // Phase 5: Observe shared ledger state & active members
            launch {
                combine(
                    repository.observeLedgers(includeArchived = true),
                    repository.observeLedgerMembers(ledgerId = null, includeArchived = false)
                ) { ledgers, members ->
                    ledgers to members
                }.collect { (ledgers, allMembers) ->
                    _uiState.update { state ->
                        val ledger = ledgers.firstOrNull { it.id == state.ledgerId }
                        val members = allMembers.filter { it.ledgerId == state.ledgerId }
                            .sortedWith(compareByDescending<LedgerMember> { it.isOwner }.thenBy { it.id })
                        val isShared = ledger?.isShared == true && members.isNotEmpty()
                        val defaultPayer = state.paidByMemberId
                            ?.takeIf { id -> members.any { it.id == id } }
                            ?: if (isShared) members.firstOrNull()?.id else null
                        val validMemberIds = members.map { it.id }.toSet()
                        val filteredSplits = if (isShared) {
                            state.splits.filter { it.memberId in validMemberIds }
                        } else {
                            emptyList()
                        }
                        state.copy(
                            isSharedLedger = isShared,
                            ledgerMembers = members,
                            paidByMemberId = defaultPayer,
                            splitMethod = if (isShared && state.type == TransactionType.EXPENSE) {
                                state.splitMethod ?: SplitMethod.EQUAL
                            } else if (isShared && state.isEditMode && state.type == TransactionType.TRANSFER && filteredSplits.isNotEmpty()) {
                                state.splitMethod
                            } else {
                                null
                            },
                            splits = filteredSplits
                        )
                    }
                }
            }
        }
    }

    private suspend fun reloadExistingTransaction(id: Long) {
        val existing = repository.getTransactionById(id) ?: return
        preservedEditIds.value = Triple(existing.categoryId, existing.accountId, existing.toAccountId)
        val offsets = if (existing.type == TransactionType.EXPENSE) {
            repository.getLinkedRefunds(existing.id)
        } else {
            emptyList()
        }
        val orig = existing.relatedTransactionId?.let { repository.getTransactionById(it) }
        _uiState.update { state ->
            state.copy(
                transactionId = existing.id,
                type = existing.type,
                amountExpression = MoneyFormatter.formatEditableYuan(existing.amountCents),
                selectedCategoryId = existing.categoryId,
                selectedAccountId = existing.accountId,
                selectedToAccountId = existing.toAccountId,
                occurredAtEpochMs = existing.occurredAtEpochMs,
                note = existing.note,
                selectedTagIds = existing.tagIds,
                attachmentPaths = existing.attachmentPaths,
                reimbursementStatus = existing.reimbursementStatus,
                reimbursedAtEpochMs = existing.reimbursedAtEpochMs,
                reimbursedAccountId = existing.reimbursedAccountId,
                relatedTransactionId = existing.relatedTransactionId,
                recurringRuleId = existing.recurringRuleId,
                installmentPlanId = existing.installmentPlanId,
                ledgerId = existing.ledgerId,
                currencyCode = existing.currencyCode,
                paidByMemberId = existing.paidByMemberId,
                splitMethod = existing.splitMethod,
                splits = existing.splits,
                linkedOffsets = offsets,
                relatedOriginalTransaction = orig
            )
        }
    }

    fun selectPayerMember(memberId: Long?) {
        _uiState.update { it.copy(paidByMemberId = memberId, errorMessage = null) }
    }

    fun setSharedSplits(
        paidByMemberId: Long?,
        splitMethod: SplitMethod?,
        splits: List<TransactionSplit>
    ) {
        _uiState.update {
            it.copy(
                paidByMemberId = paidByMemberId,
                splitMethod = splitMethod,
                splits = splits,
                errorMessage = null
            )
        }
    }

    fun selectCurrency(code: String) {
        _uiState.update { it.copy(currencyCode = code.trim().uppercase()) }
    }

    fun selectType(type: TransactionType) {
        if (_uiState.value.isRefundRecord || type == TransactionType.REFUND) return
        _uiState.update { state ->
            val cats = when (type) {
                TransactionType.EXPENSE -> state.activeCategories.filter { it.type == CategoryType.EXPENSE }
                TransactionType.INCOME -> state.activeCategories.filter { it.type == CategoryType.INCOME }
                TransactionType.TRANSFER, TransactionType.REFUND -> emptyList()
            }
            val topLevelFirst = cats.firstOrNull { it.parentId == null } ?: cats.firstOrNull()
            val nextCatId = if (type == TransactionType.TRANSFER) {
                null
            } else {
                state.selectedCategoryId?.takeIf { id -> cats.any { it.id == id } } ?: topLevelFirst?.id
            }
            val nextToAcc = if (type == TransactionType.TRANSFER) {
                state.selectedToAccountId?.takeIf { it != state.selectedAccountId }
                    ?: state.activeAccounts.firstOrNull { it.id != state.selectedAccountId }?.id
            } else {
                state.selectedToAccountId
            }
            val nextReimb = if (type == TransactionType.EXPENSE) {
                state.reimbursementStatus
            } else {
                ReimbursementStatus.NONE
            }
            val keepSharedSplits = state.isSharedLedger && type == TransactionType.EXPENSE
            state.copy(
                type = type,
                selectedCategoryId = nextCatId,
                selectedToAccountId = nextToAcc,
                reimbursementStatus = nextReimb,
                paidByMemberId = if (keepSharedSplits) {
                    state.paidByMemberId ?: state.ledgerMembers.firstOrNull()?.id
                } else {
                    null
                },
                splitMethod = if (keepSharedSplits) (state.splitMethod ?: SplitMethod.EQUAL) else null,
                splits = if (keepSharedSplits) state.splits else emptyList(),
                errorMessage = null
            )
        }
    }

    fun selectCategory(categoryId: Long) {
        _uiState.update { it.copy(selectedCategoryId = categoryId, errorMessage = null) }
    }

    fun selectAccount(accountId: Long) {
        _uiState.update { state ->
            val nextTo = if (state.type == TransactionType.TRANSFER && state.selectedToAccountId == accountId) {
                state.activeAccounts.firstOrNull { it.id != accountId }?.id
            } else {
                state.selectedToAccountId
            }
            state.copy(selectedAccountId = accountId, selectedToAccountId = nextTo, errorMessage = null)
        }
    }

    fun selectToAccount(accountId: Long) {
        _uiState.update { it.copy(selectedToAccountId = accountId, errorMessage = null) }
    }

    fun swapTransferAccounts() {
        _uiState.update { state ->
            state.copy(
                selectedAccountId = state.selectedToAccountId,
                selectedToAccountId = state.selectedAccountId,
                errorMessage = null
            )
        }
    }

    fun setDate(epochMs: Long) {
        _uiState.update { it.copy(occurredAtEpochMs = epochMs) }
    }

    fun setNote(note: String) {
        _uiState.update { it.copy(note = note) }
    }

    fun toggleTag(tagId: Long) {
        _uiState.update { state ->
            val next = if (tagId in state.selectedTagIds) {
                state.selectedTagIds - tagId
            } else {
                state.selectedTagIds + tagId
            }
            state.copy(selectedTagIds = next)
        }
    }

    fun createAndSelectTag(name: String, colorHex: String = "#0F766E") {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            val id = repository.upsertTag(Tag(name = trimmed, colorHex = colorHex, sortOrder = 99))
            _uiState.update { state ->
                if (id in state.selectedTagIds) state else state.copy(selectedTagIds = state.selectedTagIds + id)
            }
        }
    }

    fun addAttachment(path: String) {
        if (path.isBlank()) return
        _uiState.update { state ->
            if (path in state.attachmentPaths) state else state.copy(attachmentPaths = state.attachmentPaths + path)
        }
    }

    fun removeAttachment(path: String) {
        _uiState.update { state ->
            state.copy(attachmentPaths = state.attachmentPaths.filterNot { it == path })
        }
    }

    fun togglePendingReimbursement() {
        _uiState.update { state ->
            if (state.type != TransactionType.EXPENSE || state.reimbursementStatus == ReimbursementStatus.REIMBURSED) {
                state
            } else {
                val next = if (state.reimbursementStatus == ReimbursementStatus.PENDING) {
                    ReimbursementStatus.NONE
                } else {
                    ReimbursementStatus.PENDING
                }
                state.copy(reimbursementStatus = next)
            }
        }
    }

    fun addRefundForCurrentExpense(
        amountCents: Long,
        accountId: Long,
        occurredAtEpochMs: Long,
        note: String,
        onSuccess: () -> Unit = {}
    ) {
        val origId = _uiState.value.transactionId ?: return
        viewModelScope.launch {
            try {
                repository.addRefundForExpense(
                    originalTransactionId = origId,
                    amountCents = amountCents,
                    accountId = accountId,
                    occurredAtEpochMs = occurredAtEpochMs,
                    note = note.trim()
                )
                reloadExistingTransaction(origId)
                val formatted = CurrencyConverter.formatCents(amountCents, _uiState.value.currencyCode)
                _uiState.update { it.copy(statusMessage = "已记录退款 $formatted", errorMessage = null) }
                onSuccess()
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = e.message ?: "记录退款失败") }
            }
        }
    }

    fun markCurrentExpenseReimbursed(
        targetAccountId: Long,
        amountCents: Long,
        occurredAtEpochMs: Long,
        note: String = "",
        onSuccess: () -> Unit = {}
    ) {
        val origId = _uiState.value.transactionId ?: return
        viewModelScope.launch {
            try {
                repository.markExpenseReimbursed(
                    originalTransactionId = origId,
                    targetAccountId = targetAccountId,
                    reimbursedAmountCents = amountCents,
                    occurredAtEpochMs = occurredAtEpochMs,
                    note = note.trim()
                )
                reloadExistingTransaction(origId)
                val formatted = CurrencyConverter.formatCents(amountCents, _uiState.value.currencyCode)
                _uiState.update { it.copy(statusMessage = "已确认报销入账 $formatted", errorMessage = null) }
                onSuccess()
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = e.message ?: "报销入账失败") }
            }
        }
    }

    fun deleteLinkedOffset(offsetTxId: Long) {
        val origId = _uiState.value.transactionId ?: return
        viewModelScope.launch {
            try {
                repository.deleteTransaction(offsetTxId)
                reloadExistingTransaction(origId)
                _uiState.update { it.copy(statusMessage = "已删除关联记录", errorMessage = null) }
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = e.message ?: "删除失败") }
            }
        }
    }

    fun onDigit(digit: Char) {
        _uiState.update {
            it.copy(
                amountExpression = ExpressionEvaluator.appendDigit(it.amountExpression, digit),
                errorMessage = null
            )
        }
    }

    fun onDecimal() {
        _uiState.update {
            it.copy(
                amountExpression = ExpressionEvaluator.appendDecimalPoint(it.amountExpression),
                errorMessage = null
            )
        }
    }

    fun onOperator(op: Char) {
        _uiState.update {
            it.copy(
                amountExpression = ExpressionEvaluator.appendOperator(it.amountExpression, op),
                errorMessage = null
            )
        }
    }

    fun onBackspace() {
        _uiState.update {
            it.copy(
                amountExpression = ExpressionEvaluator.backspace(it.amountExpression),
                errorMessage = null
            )
        }
    }

    fun onClear() {
        _uiState.update { it.copy(amountExpression = "", errorMessage = null) }
    }

    fun onEvaluate() {
        _uiState.update { state ->
            val cents = ExpressionEvaluator.evaluateToCents(state.amountExpression)
            if (cents == null || cents <= 0L) {
                state.copy(errorMessage = "计算结果必须大于 0")
            } else {
                state.copy(
                    amountExpression = MoneyFormatter.formatEditableYuan(cents),
                    errorMessage = null
                )
            }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun save(continueAdding: Boolean, onSaved: () -> Unit) {
        val state = _uiState.value
        if (state.isSaving) return

        val cents = ExpressionEvaluator.evaluateToCents(state.amountExpression)
        if (cents == null || cents <= 0L) {
            _uiState.update { it.copy(errorMessage = "请输入大于 0 的有效金额") }
            return
        }
        val accountId = state.selectedAccountId ?: run {
            _uiState.update { it.copy(errorMessage = "请选择账户") }
            return
        }
        val effectivePaidBy: Long?
        val effectiveSplitMethod: SplitMethod?
        val effectiveSplits: List<TransactionSplit>
        if (state.isSharedLedger && state.type == TransactionType.EXPENSE && state.ledgerMembers.isNotEmpty()) {
            effectivePaidBy = state.paidByMemberId ?: state.ledgerMembers.first().id
            effectiveSplitMethod = state.splitMethod ?: SplitMethod.EQUAL
            effectiveSplits = when (effectiveSplitMethod) {
                SplitMethod.EQUAL -> {
                    val participantIds = state.splits.map { it.memberId }.takeIf { it.isNotEmpty() }
                        ?: state.ledgerMembers.map { it.id }
                    SharedLedgerCalculator.buildEqualSplits(cents, participantIds)
                }
                SplitMethod.PERCENTAGE -> {
                    val ratios = state.splits
                        .filter { (it.shareRatio ?: 0.0) > 0.0 }
                        .associate { it.memberId to (it.shareRatio ?: 0.0) }
                    if (ratios.isNotEmpty()) {
                        SharedLedgerCalculator.buildPercentageSplits(cents, ratios)
                    } else {
                        SharedLedgerCalculator.buildEqualSplits(cents, state.ledgerMembers.map { it.id })
                    }
                }
                SplitMethod.EXACT -> {
                    if (state.splits.isNotEmpty()) {
                        val splitErr = SharedLedgerCalculator.validateSplits(cents, state.splits)
                        if (splitErr != null) {
                            _uiState.update { it.copy(errorMessage = splitErr) }
                            return
                        }
                        state.splits
                    } else {
                        SharedLedgerCalculator.buildEqualSplits(cents, state.ledgerMembers.map { it.id })
                    }
                }
            }
        } else if (state.isSharedLedger && state.isEditMode && state.type == TransactionType.TRANSFER &&
            state.paidByMemberId != null && state.splits.isNotEmpty()
        ) {
            // Preserve existing shared-ledger settlement transfer metadata when editing
            effectivePaidBy = state.paidByMemberId
            effectiveSplitMethod = state.splitMethod
            effectiveSplits = state.splits
        } else {
            effectivePaidBy = null
            effectiveSplitMethod = null
            effectiveSplits = emptyList()
        }
        val tx = Transaction(
            id = state.transactionId ?: 0L,
            type = state.type,
            amountCents = cents,
            categoryId = if (state.type == TransactionType.TRANSFER) null else state.selectedCategoryId,
            accountId = accountId,
            toAccountId = if (state.type == TransactionType.TRANSFER) state.selectedToAccountId else null,
            occurredAtEpochMs = state.occurredAtEpochMs,
            note = state.note.trim(),
            tagIds = state.selectedTagIds,
            attachmentPaths = state.attachmentPaths,
            reimbursementStatus = if (state.type == TransactionType.EXPENSE || state.type == TransactionType.REFUND) {
                state.reimbursementStatus
            } else {
                ReimbursementStatus.NONE
            },
            reimbursedAtEpochMs = state.reimbursedAtEpochMs,
            reimbursedAccountId = state.reimbursedAccountId,
            relatedTransactionId = state.relatedTransactionId,
            recurringRuleId = state.recurringRuleId,
            installmentPlanId = state.installmentPlanId,
            ledgerId = state.ledgerId,
            currencyCode = state.currencyCode,
            paidByMemberId = effectivePaidBy,
            splitMethod = effectiveSplitMethod,
            splits = effectiveSplits
        )
        val validationError = BalanceDeltaCalculator.validateTransaction(tx)
        if (validationError != null) {
            _uiState.update { it.copy(errorMessage = validationError) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            try {
                if (state.isEditMode) {
                    repository.updateTransaction(tx)
                    _uiState.update { it.copy(isSaving = false) }
                    onSaved()
                } else {
                    repository.addTransaction(tx)
                    if (continueAdding) {
                        _uiState.update {
                            it.copy(
                                amountExpression = "",
                                note = "",
                                selectedTagIds = emptyList(),
                                attachmentPaths = emptyList(),
                                reimbursementStatus = ReimbursementStatus.NONE,
                                splits = emptyList(),
                                occurredAtEpochMs = System.currentTimeMillis(),
                                isSaving = false,
                                errorMessage = null
                            )
                        }
                        onSaved()
                    } else {
                        _uiState.update { it.copy(isSaving = false) }
                        onSaved()
                    }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false, errorMessage = e.message ?: "保存失败") }
            }
        }
    }

    fun delete(onDeleted: () -> Unit) {
        val id = _uiState.value.transactionId ?: return
        viewModelScope.launch {
            repository.deleteTransaction(id)
            onDeleted()
        }
    }

    /**
     * Populates the editor form from an on-device Voice/NLP or ML Kit Receipt OCR result.
     * Automatically creates any new #hashtag tags mentioned in the parsed result.
     */
    fun applySmartParsed(
        parsed: QuickParsedTransaction,
        overrideAmountCents: Long? = null,
        attachmentPath: String? = null
    ) {
        viewModelScope.launch {
            val state = _uiState.value
            val effectiveAmount = overrideAmountCents?.takeIf { it > 0L } ?: parsed.amountCents
            // Standalone REFUND requires a relatedTransactionId; map to INCOME when creating fresh
            val effectiveType = if (parsed.type == TransactionType.REFUND && !state.isRefundRecord) {
                TransactionType.INCOME
            } else {
                parsed.type
            }
            val resolvedTagIds = resolveOrCreateTagIds(parsed, state.activeTags)

            _uiState.update { current ->
                val matchingCats = when (effectiveType) {
                    TransactionType.EXPENSE, TransactionType.REFUND ->
                        current.activeCategories.filter { it.type == CategoryType.EXPENSE }
                    TransactionType.INCOME ->
                        current.activeCategories.filter { it.type == CategoryType.INCOME }
                    TransactionType.TRANSFER -> emptyList()
                }
                val resolvedCategoryId = if (effectiveType == TransactionType.TRANSFER) {
                    null
                } else {
                    parsed.suggestedCategoryId?.takeIf { id -> matchingCats.any { it.id == id } }
                        ?: current.selectedCategoryId?.takeIf { id -> matchingCats.any { it.id == id } }
                        ?: matchingCats.firstOrNull { it.parentId == null }?.id
                }
                val resolvedAccountId = parsed.suggestedAccountId
                    ?.takeIf { id -> current.activeAccounts.any { it.id == id } }
                    ?: current.selectedAccountId
                    ?: current.activeAccounts.firstOrNull()?.id
                val resolvedToAccountId = if (effectiveType == TransactionType.TRANSFER) {
                    parsed.suggestedToAccountId
                        ?.takeIf { id -> id != resolvedAccountId && current.activeAccounts.any { it.id == id } }
                        ?: current.selectedToAccountId?.takeIf { it != resolvedAccountId }
                        ?: current.activeAccounts.firstOrNull { it.id != resolvedAccountId }?.id
                } else {
                    current.selectedToAccountId
                }
                val nextAttachments = if (!attachmentPath.isNullOrBlank() && attachmentPath !in current.attachmentPaths) {
                    current.attachmentPaths + attachmentPath
                } else {
                    current.attachmentPaths
                }
                val refundNotice = if (parsed.type == TransactionType.REFUND && !current.isRefundRecord) {
                    "已识别退款并填入为收入；如需抵扣原支出请在原账单详情点击「退款」"
                } else {
                    "已自动填入识别结果，可继续微调后保存"
                }

                current.copy(
                    type = effectiveType,
                    amountExpression = MoneyFormatter.formatEditableYuan(effectiveAmount),
                    currencyCode = parsed.currencyCode.ifBlank { current.currencyCode },
                    selectedCategoryId = resolvedCategoryId,
                    selectedAccountId = resolvedAccountId,
                    selectedToAccountId = resolvedToAccountId,
                    occurredAtEpochMs = parsed.occurredAtEpochMs ?: current.occurredAtEpochMs,
                    note = parsed.note.ifBlank { parsed.merchant.orEmpty() },
                    selectedTagIds = resolvedTagIds,
                    attachmentPaths = nextAttachments,
                    statusMessage = refundNotice,
                    errorMessage = null
                )
            }
        }
    }

    /**
     * One-tap save directly from Voice/NLP or Receipt OCR confirmation sheet.
     * Supports creating an [InstallmentPlan] directly when installment periods were parsed.
     */
    fun quickSaveParsed(
        parsed: QuickParsedTransaction,
        overrideAmountCents: Long? = null,
        attachmentPath: String? = null,
        createInstallmentPlan: Boolean = false,
        onSaved: () -> Unit
    ) {
        viewModelScope.launch {
            val state = _uiState.value
            val effectiveAmount = overrideAmountCents?.takeIf { it > 0L } ?: parsed.amountCents
            if (effectiveAmount <= 0L) {
                _uiState.update { it.copy(errorMessage = "金额必须大于 0") }
                return@launch
            }

            val effectiveType = if (parsed.type == TransactionType.REFUND) {
                TransactionType.INCOME
            } else {
                parsed.type
            }
            val accountId = parsed.suggestedAccountId
                ?.takeIf { id -> state.activeAccounts.any { it.id == id } }
                ?: state.selectedAccountId
                ?: state.activeAccounts.firstOrNull()?.id
                ?: run {
                    _uiState.update { it.copy(errorMessage = "请先创建一个账户") }
                    return@launch
                }

            val matchingCats = when (effectiveType) {
                TransactionType.EXPENSE, TransactionType.REFUND ->
                    state.activeCategories.filter { it.type == CategoryType.EXPENSE }
                TransactionType.INCOME ->
                    state.activeCategories.filter { it.type == CategoryType.INCOME }
                TransactionType.TRANSFER -> emptyList()
            }
            val categoryId = if (effectiveType == TransactionType.TRANSFER) {
                null
            } else {
                parsed.suggestedCategoryId?.takeIf { id -> matchingCats.any { it.id == id } }
                    ?: matchingCats.firstOrNull { it.parentId == null }?.id
            }

            val occurredMs = parsed.occurredAtEpochMs ?: System.currentTimeMillis()
            val nowMs = System.currentTimeMillis()

            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            try {
                if (createInstallmentPlan && parsed.installmentPeriods != null && parsed.installmentPeriods!! >= 2) {
                    val startDate = Instant.ofEpochMilli(occurredMs)
                        .atZone(ZoneId.systemDefault())
                        .toLocalDate()
                        .toString()
                    val creditAccountId = parsed.suggestedAccountId
                        ?.takeIf { id -> state.activeAccounts.any { it.id == id } }
                        ?: state.activeAccounts.firstOrNull { it.type == AccountType.CREDIT_CARD }?.id
                        ?: accountId
                    val planCatId = categoryId
                        ?: state.activeCategories.firstOrNull { it.type == CategoryType.EXPENSE && it.parentId == null }?.id
                        ?: 1L
                    val plan = InstallmentPlan(
                        ledgerId = state.ledgerId,
                        name = parsed.note.ifBlank { parsed.merchant ?: "分期消费" },
                        accountId = creditAccountId,
                        categoryId = planCatId,
                        totalPrincipalCents = effectiveAmount,
                        totalPeriods = parsed.installmentPeriods!!,
                        completedPeriods = 0,
                        feePerPeriodCents = parsed.installmentFeePerPeriodCents,
                        startDateIso = startDate,
                        nextDueDateIso = startDate,
                        autoPost = true,
                        status = InstallmentStatus.ACTIVE,
                        note = parsed.note,
                        createdAtEpochMs = nowMs,
                        updatedAtEpochMs = nowMs
                    )
                    repository.upsertInstallmentPlan(plan)
                    _uiState.update { it.copy(isSaving = false, statusMessage = "已创建 ${plan.totalPeriods} 期分期计划") }
                    onSaved()
                    return@launch
                }

                val tagIds = resolveOrCreateTagIds(parsed, state.activeTags)
                val toAccountId = if (effectiveType == TransactionType.TRANSFER) {
                    parsed.suggestedToAccountId
                        ?.takeIf { id -> id != accountId && state.activeAccounts.any { it.id == id } }
                        ?: state.activeAccounts.firstOrNull { it.id != accountId }?.id
                } else {
                    null
                }
                val tx = Transaction(
                    ledgerId = state.ledgerId,
                    type = effectiveType,
                    amountCents = effectiveAmount,
                    currencyCode = parsed.currencyCode.ifBlank { "CNY" },
                    categoryId = categoryId,
                    accountId = accountId,
                    toAccountId = toAccountId,
                    occurredAtEpochMs = occurredMs,
                    note = parsed.note.ifBlank { parsed.merchant.orEmpty() },
                    tagIds = tagIds,
                    attachmentPaths = if (!attachmentPath.isNullOrBlank()) listOf(attachmentPath) else emptyList(),
                    createdAtEpochMs = nowMs,
                    updatedAtEpochMs = nowMs
                )
                val err = BalanceDeltaCalculator.validateTransaction(tx)
                if (err != null) {
                    _uiState.update { it.copy(isSaving = false, errorMessage = err) }
                    return@launch
                }
                repository.addTransaction(tx)
                _uiState.update { it.copy(isSaving = false) }
                onSaved()
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false, errorMessage = e.message ?: "保存失败") }
            }
        }
    }

    private suspend fun resolveOrCreateTagIds(
        parsed: QuickParsedTransaction,
        existingTags: List<Tag>
    ): List<Long> {
        val resultIds = parsed.suggestedTagIds.toMutableList()
        val existingByName = existingTags.associateBy { it.name.trim().lowercase() }
        for (tagName in parsed.suggestedTagNames) {
            val clean = tagName.trim()
            if (clean.isEmpty()) continue
            val existing = existingByName[clean.lowercase()]
            if (existing != null) {
                if (existing.id !in resultIds) resultIds.add(existing.id)
            } else {
                val createdId = repository.upsertTag(
                    Tag(name = clean, colorHex = "#0F766E", sortOrder = existingTags.size + resultIds.size + 1)
                )
                if (createdId !in resultIds) resultIds.add(createdId)
            }
        }
        return resultIds.distinct()
    }
}

// ---------------------------------------------------------------------------
// 3. Search & Filter ViewModel
// ---------------------------------------------------------------------------

data class SearchUiState(
    val filter: SearchFilter = SearchFilter(),
    val results: List<TransactionDetail> = emptyList(),
    val summary: LedgerSummary = LedgerSummary(0L, 0L, 0L, 0),
    val categories: List<Category> = emptyList(),
    val accounts: List<Account> = emptyList(),
    val tags: List<Tag> = emptyList()
)

class SearchViewModel(
    private val repository: SaifuRepository,
    private val preferences: SaifuPreferences? = null
) : ViewModel() {

    private val filterFlow = MutableStateFlow(SearchFilter())

    private val refFlow = combine(
        repository.observeCategories(includeArchived = true),
        repository.observeAccounts(includeArchived = true),
        repository.observeTags(includeArchived = true),
        preferences?.activeLedgerId ?: MutableStateFlow(Transaction.DEFAULT_LEDGER_ID)
    ) { cats, accs, tags, activeLedgerId ->
        SearchRefData(cats, accs, tags, activeLedgerId)
    }

    val uiState: StateFlow<SearchUiState> = combine(
        filterFlow,
        repository.observeAllTransactions(),
        refFlow
    ) { filter, rawTxs, ref ->
        val txs = if (preferences != null) rawTxs.filter { it.ledgerId == ref.activeLedgerId } else rawTxs
        val details = LedgerAnalytics.toDetails(
            transactions = txs,
            categories = ref.categories,
            accounts = ref.accounts,
            tags = ref.tags,
            allTransactionsForLinking = txs
        )
        val matched = LedgerAnalytics.filterTransactions(details, filter)
        SearchUiState(
            filter = filter,
            results = matched,
            summary = LedgerAnalytics.summarize(matched.map { it.transaction }),
            categories = ref.categories.filter { !it.isArchived },
            accounts = ref.accounts.filter { !it.isArchived },
            tags = ref.tags.filter { !it.isArchived }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchUiState())

    fun setQuery(q: String) = filterFlow.update { it.copy(query = q) }
    fun setType(type: TransactionType?) = filterFlow.update { it.copy(type = type, categoryId = null) }
    fun setCategory(categoryId: Long?) = filterFlow.update { it.copy(categoryId = categoryId) }
    fun setAccount(accountId: Long?) = filterFlow.update { it.copy(accountId = accountId) }
    fun setTag(tagId: Long?) = filterFlow.update { it.copy(tagId = tagId) }
    fun setReimbursementStatus(status: ReimbursementStatus?) =
        filterFlow.update { it.copy(reimbursementStatus = status) }

    fun resetFilters() {
        filterFlow.value = SearchFilter()
    }
}

// ---------------------------------------------------------------------------
// 4. Statistics ViewModel
// ---------------------------------------------------------------------------

enum class StatsPeriodMode { MONTHLY, QUARTERLY, YEARLY, CUSTOM }

enum class StatsReportSection { OVERVIEW, SANKEY, HEATMAP, NET_WORTH }

data class StatisticsUiState(
    val section: StatsReportSection = StatsReportSection.OVERVIEW,
    val periodMode: StatsPeriodMode = StatsPeriodMode.MONTHLY,
    val yearMonth: YearMonth = YearMonth.now(),
    val year: Int = LocalDate.now().year,
    val quarter: Int = ((LocalDate.now().monthValue - 1) / 3) + 1,
    val customStartDate: LocalDate = LocalDate.now().minusDays(29),
    val customEndDate: LocalDate = LocalDate.now(),
    val heatmapYear: Int = LocalDate.now().year,
    val netWorthMonthsCount: Int = 12,
    val targetType: TransactionType = TransactionType.EXPENSE,
    val groupByParentCategory: Boolean = true,
    val baseCurrencyCode: String = CurrencyConverter.DEFAULT_CURRENCY,
    val currencySymbol: String = "¥",
    val report: StatisticsReport = StatisticsReport(0L, 0, 0L, emptyList(), emptyList()),
    val periodDetails: List<TransactionDetail> = emptyList(),
    val categoryMap: Map<Long, Category> = emptyMap(),
    val heatmap: AnnualHeatmapData = AnnualHeatmapData(LocalDate.now().year, emptyList(), 0L, 0L, 0L, 0L, 0),
    val netWorthTrend: List<NetWorthPoint> = emptyList(),
    val sankeyData: CashFlowSankeyData = CashFlowSankeyData(0L, 0L, 0L, emptyList(), emptyList())
)

private data class StatsQuery(
    val section: StatsReportSection = StatsReportSection.OVERVIEW,
    val periodMode: StatsPeriodMode = StatsPeriodMode.MONTHLY,
    val yearMonth: YearMonth = YearMonth.now(),
    val year: Int = LocalDate.now().year,
    val quarter: Int = ((LocalDate.now().monthValue - 1) / 3) + 1,
    val customStartDate: LocalDate = LocalDate.now().minusDays(29),
    val customEndDate: LocalDate = LocalDate.now(),
    val heatmapYear: Int = LocalDate.now().year,
    val netWorthMonthsCount: Int = 12,
    val targetType: TransactionType = TransactionType.EXPENSE,
    val groupByParentCategory: Boolean = true
)

private data class StatsReferenceBundle(
    val categories: List<Category>,
    val accounts: List<Account>,
    val tags: List<Tag>,
    val ledgers: List<Ledger>,
    val rates: List<CurrencyRate>
)

@OptIn(ExperimentalCoroutinesApi::class)
class StatisticsViewModel(
    private val repository: SaifuRepository,
    private val preferences: SaifuPreferences? = null,
    private val zoneId: ZoneId = ZoneId.systemDefault()
) : ViewModel() {

    private val queryFlow = MutableStateFlow(
        run {
            val today = LocalDate.now(zoneId)
            StatsQuery(
                yearMonth = YearMonth.from(today),
                year = today.year,
                quarter = ((today.monthValue - 1) / 3) + 1,
                customStartDate = today.minusDays(29),
                customEndDate = today,
                heatmapYear = today.year
            )
        }
    )

    private val referenceFlow = combine(
        repository.observeCategories(includeArchived = true),
        repository.observeAccounts(includeArchived = true),
        repository.observeTags(includeArchived = true),
        repository.observeLedgers(includeArchived = true),
        repository.observeCurrencyRates()
    ) { cats, accs, tags, ledgers, rates ->
        StatsReferenceBundle(cats, accs, tags, ledgers, rates)
    }

    val uiState: StateFlow<StatisticsUiState> = combine(
        queryFlow,
        preferences?.activeLedgerId ?: MutableStateFlow(Transaction.DEFAULT_LEDGER_ID)
    ) { q, activeLedgerId -> q to activeLedgerId }
        .flatMapLatest { (q, activeLedgerId) ->
            val (startMs, endMs) = periodRangeEpochMs(q)
            combine(
                repository.observeTransactionsInRange(startMs, endMs),
                repository.observeAllTransactions(),
                referenceFlow
            ) { rawTxs, rawAllTxs, ref ->
                val txs = if (preferences != null) rawTxs.filter { it.ledgerId == activeLedgerId } else rawTxs
                val allLedgerTxs = if (preferences != null) rawAllTxs.filter { it.ledgerId == activeLedgerId } else rawAllTxs
                val rateMap = ref.rates.associateBy { it.currencyCode }
                val baseCurrency = ref.ledgers.firstOrNull { it.id == activeLedgerId }?.baseCurrencyCode
                    ?: CurrencyConverter.DEFAULT_CURRENCY
                val currencySymbol = CurrencyConverter.symbolFor(baseCurrency, rateMap)

                val report = when (q.periodMode) {
                    StatsPeriodMode.MONTHLY -> LedgerAnalytics.buildMonthlyStatistics(
                        transactions = txs,
                        categories = ref.categories,
                        yearMonth = q.yearMonth,
                        targetType = q.targetType,
                        zoneId = zoneId,
                        groupByParentCategory = q.groupByParentCategory,
                        baseCurrencyCode = baseCurrency,
                        rates = rateMap
                    )
                    StatsPeriodMode.QUARTERLY -> LedgerAnalytics.buildQuarterlyStatistics(
                        transactions = txs,
                        categories = ref.categories,
                        year = q.year,
                        quarter = q.quarter,
                        targetType = q.targetType,
                        zoneId = zoneId,
                        groupByParentCategory = q.groupByParentCategory,
                        baseCurrencyCode = baseCurrency,
                        rates = rateMap
                    )
                    StatsPeriodMode.YEARLY -> LedgerAnalytics.buildYearlyStatistics(
                        transactions = txs,
                        categories = ref.categories,
                        year = q.year,
                        targetType = q.targetType,
                        zoneId = zoneId,
                        groupByParentCategory = q.groupByParentCategory,
                        baseCurrencyCode = baseCurrency,
                        rates = rateMap
                    )
                    StatsPeriodMode.CUSTOM -> LedgerAnalytics.buildRangeStatistics(
                        transactions = txs,
                        categories = ref.categories,
                        startDate = q.customStartDate,
                        endDateInclusive = q.customEndDate,
                        targetType = q.targetType,
                        zoneId = zoneId,
                        groupByParentCategory = q.groupByParentCategory,
                        baseCurrencyCode = baseCurrency,
                        rates = rateMap
                    )
                }

                val targetTxs = if (q.targetType == TransactionType.EXPENSE) {
                    txs.filter { it.type == TransactionType.EXPENSE || it.type == TransactionType.REFUND }
                } else {
                    txs.filter { it.type == q.targetType }
                }
                val details = LedgerAnalytics.toDetails(
                    transactions = targetTxs,
                    categories = ref.categories,
                    accounts = ref.accounts,
                    tags = ref.tags,
                    allTransactionsForLinking = allLedgerTxs
                )

                val heatmap = LedgerAnalytics.buildAnnualHeatmap(
                    year = q.heatmapYear,
                    transactions = allLedgerTxs,
                    zoneId = zoneId,
                    baseCurrencyCode = baseCurrency,
                    rates = rateMap
                )

                // Net worth uses all transactions across all ledgers since account live balances are global
                val netWorthTrend = LedgerAnalytics.buildNetWorthTrend(
                    accounts = ref.accounts,
                    allTransactions = rawAllTxs,
                    endYearMonth = YearMonth.now(zoneId),
                    monthsCount = q.netWorthMonthsCount,
                    zoneId = zoneId,
                    baseCurrencyCode = baseCurrency,
                    rates = rateMap
                )

                val sankeyData = LedgerAnalytics.buildCashFlowSankey(
                    transactions = txs,
                    categories = ref.categories,
                    maxCategories = 6,
                    baseCurrencyCode = baseCurrency,
                    rates = rateMap
                )

                StatisticsUiState(
                    section = q.section,
                    periodMode = q.periodMode,
                    yearMonth = q.yearMonth,
                    year = q.year,
                    quarter = q.quarter,
                    customStartDate = q.customStartDate,
                    customEndDate = q.customEndDate,
                    heatmapYear = q.heatmapYear,
                    netWorthMonthsCount = q.netWorthMonthsCount,
                    targetType = q.targetType,
                    groupByParentCategory = q.groupByParentCategory,
                    baseCurrencyCode = baseCurrency,
                    currencySymbol = currencySymbol,
                    report = report,
                    periodDetails = details,
                    categoryMap = ref.categories.associateBy { it.id },
                    heatmap = heatmap,
                    netWorthTrend = netWorthTrend,
                    sankeyData = sankeyData
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatisticsUiState())

    private fun periodRangeEpochMs(q: StatsQuery): Pair<Long, Long> = when (q.periodMode) {
        StatsPeriodMode.MONTHLY -> LedgerAnalytics.monthRangeEpochMs(q.yearMonth, zoneId)
        StatsPeriodMode.QUARTERLY -> {
            val safeQ = q.quarter.coerceIn(1, 4)
            val startMonth = (safeQ - 1) * 3 + 1
            val start = LocalDate.of(q.year, startMonth, 1).atStartOfDay(zoneId).toInstant().toEpochMilli()
            val end = LocalDate.of(q.year, startMonth, 1).plusMonths(3).atStartOfDay(zoneId).toInstant().toEpochMilli()
            start to end
        }
        StatsPeriodMode.YEARLY -> LedgerAnalytics.yearRangeEpochMs(q.year, zoneId)
        StatsPeriodMode.CUSTOM -> {
            val safeStart = if (q.customStartDate.isAfter(q.customEndDate)) q.customEndDate else q.customStartDate
            val safeEnd = if (q.customStartDate.isAfter(q.customEndDate)) q.customStartDate else q.customEndDate
            val start = safeStart.atStartOfDay(zoneId).toInstant().toEpochMilli()
            val end = safeEnd.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
            start to end
        }
    }

    fun setSection(section: StatsReportSection) = queryFlow.update { it.copy(section = section) }
    fun setPeriodMode(mode: StatsPeriodMode) = queryFlow.update { it.copy(periodMode = mode) }
    fun setTargetType(type: TransactionType) = queryFlow.update { it.copy(targetType = type) }
    fun setGroupByParentCategory(enabled: Boolean) = queryFlow.update { it.copy(groupByParentCategory = enabled) }
    fun setCustomDateRange(startDate: LocalDate, endDate: LocalDate) = queryFlow.update {
        val safeStart = if (startDate.isAfter(endDate)) endDate else startDate
        val safeEnd = if (startDate.isAfter(endDate)) startDate else endDate
        it.copy(customStartDate = safeStart, customEndDate = safeEnd, periodMode = StatsPeriodMode.CUSTOM)
    }

    fun setNetWorthMonthsCount(months: Int) = queryFlow.update {
        it.copy(netWorthMonthsCount = months.coerceIn(6, 24))
    }

    fun previousHeatmapYear() = queryFlow.update { it.copy(heatmapYear = it.heatmapYear - 1) }
    fun nextHeatmapYear() = queryFlow.update { it.copy(heatmapYear = it.heatmapYear + 1) }

    fun previousPeriod() = queryFlow.update {
        when (it.periodMode) {
            StatsPeriodMode.MONTHLY -> it.copy(yearMonth = it.yearMonth.minusMonths(1))
            StatsPeriodMode.QUARTERLY -> if (it.quarter <= 1) {
                it.copy(year = it.year - 1, quarter = 4)
            } else {
                it.copy(quarter = it.quarter - 1)
            }
            StatsPeriodMode.YEARLY -> it.copy(year = it.year - 1)
            StatsPeriodMode.CUSTOM -> {
                val days = (ChronoUnit.DAYS.between(it.customStartDate, it.customEndDate) + 1L).coerceAtLeast(1L)
                it.copy(
                    customStartDate = it.customStartDate.minusDays(days),
                    customEndDate = it.customEndDate.minusDays(days)
                )
            }
        }
    }

    fun nextPeriod() = queryFlow.update {
        when (it.periodMode) {
            StatsPeriodMode.MONTHLY -> it.copy(yearMonth = it.yearMonth.plusMonths(1))
            StatsPeriodMode.QUARTERLY -> if (it.quarter >= 4) {
                it.copy(year = it.year + 1, quarter = 1)
            } else {
                it.copy(quarter = it.quarter + 1)
            }
            StatsPeriodMode.YEARLY -> it.copy(year = it.year + 1)
            StatsPeriodMode.CUSTOM -> {
                val days = (ChronoUnit.DAYS.between(it.customStartDate, it.customEndDate) + 1L).coerceAtLeast(1L)
                it.copy(
                    customStartDate = it.customStartDate.plusDays(days),
                    customEndDate = it.customEndDate.plusDays(days)
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 5. Assets ViewModel
// ---------------------------------------------------------------------------

data class AssetsUiState(
    val netWorth: NetWorthSummary = NetWorthSummary(0L, 0L, 0L),
    val assetAccounts: List<Account> = emptyList(),
    val creditAccounts: List<Account> = emptyList(),
    val archivedAccounts: List<Account> = emptyList(),
    val creditCardStatuses: Map<Long, CreditCardStatus> = emptyMap(),
    val activeInstallmentCount: Int = 0,
    val pendingReimbursementCount: Int = 0,
    val activeSavingsGoalCount: Int = 0
)

class AssetsViewModel(
    private val repository: SaifuRepository,
    private val todayProvider: () -> LocalDate = { LocalDate.now() }
) : ViewModel() {

    val uiState: StateFlow<AssetsUiState> = combine(
        repository.observeAccounts(includeArchived = true),
        repository.observeInstallmentPlans(),
        repository.observeAllTransactions(),
        repository.observeCurrencyRates(),
        repository.observeSavingsGoals(includeArchived = false)
    ) { accounts, plans, allTxs, rates, savingsGoals ->
        val today = todayProvider()
        val active = accounts.filter { !it.isArchived }
        val archived = accounts.filter { it.isArchived }
        val creditCards = active.filter { it.type == AccountType.CREDIT_CARD }
        val statuses = creditCards.associate { acc ->
            acc.id to CreditCardCalculator.computeStatus(acc, today)
        }
        val activeInstCount = plans.count { it.status == InstallmentStatus.ACTIVE }
        val pendingReimbCount = LedgerAnalytics.summarizeReimbursements(allTxs).pendingCount
        val activeGoalCount = savingsGoals.count { it.status == SavingsGoalStatus.ACTIVE }
        val rateMap = rates.associateBy { it.currencyCode }
        AssetsUiState(
            netWorth = BalanceDeltaCalculator.computeNetWorth(accounts, rates = rateMap),
            assetAccounts = active.filter { it.type != AccountType.CREDIT_CARD },
            creditAccounts = creditCards,
            archivedAccounts = archived,
            creditCardStatuses = statuses,
            activeInstallmentCount = activeInstCount,
            pendingReimbursementCount = pendingReimbCount,
            activeSavingsGoalCount = activeGoalCount
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AssetsUiState())

    fun saveAccount(
        existing: Account?,
        name: String,
        type: AccountType,
        balanceCents: Long,
        iconKey: String,
        colorHex: String,
        includeInNetWorth: Boolean,
        creditLimitCents: Long? = null,
        billingDay: Int? = null,
        repaymentDay: Int? = null,
        reminderEnabled: Boolean = false,
        reminderDaysBefore: Int = 3
    ) {
        if (name.isBlank()) return
        val isCredit = type == AccountType.CREDIT_CARD
        val normalizedLimit = if (isCredit) creditLimitCents?.takeIf { it > 0L } else null
        val normalizedBilling = if (isCredit) billingDay?.coerceIn(1, 31) else null
        val normalizedRepay = if (isCredit) repaymentDay?.coerceIn(1, 31) else null
        val normalizedRemind = isCredit && reminderEnabled
        val normalizedDaysBefore = reminderDaysBefore.coerceIn(0, 15)

        viewModelScope.launch {
            val acc = if (existing != null) {
                existing.copy(
                    name = name.trim(),
                    type = type,
                    balanceCents = balanceCents,
                    iconKey = iconKey,
                    colorHex = colorHex,
                    includeInNetWorth = includeInNetWorth,
                    creditLimitCents = normalizedLimit,
                    billingDay = normalizedBilling,
                    repaymentDay = normalizedRepay,
                    reminderEnabled = normalizedRemind,
                    reminderDaysBefore = normalizedDaysBefore
                )
            } else {
                Account(
                    name = name.trim(),
                    type = type,
                    balanceCents = balanceCents,
                    initialBalanceCents = balanceCents,
                    iconKey = iconKey,
                    colorHex = colorHex,
                    includeInNetWorth = includeInNetWorth,
                    sortOrder = 99,
                    creditLimitCents = normalizedLimit,
                    billingDay = normalizedBilling,
                    repaymentDay = normalizedRepay,
                    reminderEnabled = normalizedRemind,
                    reminderDaysBefore = normalizedDaysBefore
                )
            }
            repository.upsertAccount(acc)
        }
    }

    fun setArchived(accountId: Long, archived: Boolean) {
        viewModelScope.launch {
            repository.setAccountArchived(accountId, archived)
        }
    }
}

// ---------------------------------------------------------------------------
// 6. Budget ViewModel
// ---------------------------------------------------------------------------

data class BudgetUiState(
    val yearMonth: YearMonth = YearMonth.now(),
    val budgetStartDay: Int = 1,
    val budgetPeriod: BudgetPeriod = BudgetCycleCalculator.periodForAnchor(YearMonth.now(), 1),
    val remainingDaysInPeriod: Int? = null,
    val totalBudgetProgress: BudgetProgress? = null,
    val categoryProgresses: List<BudgetProgress> = emptyList(),
    val totalPeriodExpenseCents: Long = 0L,
    val expenseCategories: List<Category> = emptyList()
)

@OptIn(ExperimentalCoroutinesApi::class)
class BudgetViewModel(
    private val repository: SaifuRepository,
    private val preferences: SaifuPreferences,
    initialAnchorMonth: YearMonth? = null,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val todayProvider: () -> LocalDate = { LocalDate.now(zoneId) }
) : ViewModel() {

    private val selectedAnchorMonth = MutableStateFlow<YearMonth?>(initialAnchorMonth)

    private val initialToday = todayProvider()
    private val initialPeriod = if (initialAnchorMonth != null) {
        BudgetCycleCalculator.periodForAnchor(initialAnchorMonth, 1)
    } else {
        BudgetCycleCalculator.periodContaining(initialToday, 1)
    }

    val uiState: StateFlow<BudgetUiState> = combine(
        selectedAnchorMonth,
        preferences.budgetStartDay,
        preferences.activeLedgerId
    ) { anchor, rawStartDay, activeLedgerId ->
        val startDay = BudgetCycleCalculator.normalizeStartDay(rawStartDay)
        val today = todayProvider()
        val period = if (anchor != null) {
            BudgetCycleCalculator.periodForAnchor(anchor, startDay)
        } else {
            BudgetCycleCalculator.periodContaining(today, startDay)
        }
        BudgetQuery(startDay, period, today, activeLedgerId)
    }.flatMapLatest { (startDay, period, today, activeLedgerId) ->
        val (startMs, endMs) = BudgetCycleCalculator.periodRangeEpochMs(period, zoneId)
        val anchorYm = YearMonth.parse(period.periodKey)
        combine(
            repository.observeAllBudgets(),
            repository.observeTransactionsInRange(startMs, endMs),
            repository.observeCategories(includeArchived = true),
            repository.observeLedgers(includeArchived = true),
            repository.observeCurrencyRates()
        ) { allBudgets, rawTxs, cats, ledgers, rates ->
            val ledgerBudgets = allBudgets.filter { it.ledgerId == activeLedgerId }
            val ledgerTxs = rawTxs.filter { it.ledgerId == activeLedgerId }
            val baseCurrency = ledgers.firstOrNull { it.id == activeLedgerId }?.baseCurrencyCode
                ?: CurrencyConverter.DEFAULT_CURRENCY
            val rateMap = rates.associateBy { it.currencyCode }
            val resolvedBudgets = BudgetCycleCalculator.resolveEffectiveBudgets(
                allBudgets = ledgerBudgets,
                targetPeriodKey = period.periodKey
            )
            val progresses = LedgerAnalytics.calculateResolvedBudgetProgresses(
                resolvedBudgets = resolvedBudgets,
                transactionsInPeriod = ledgerTxs,
                categories = cats,
                baseCurrencyCode = baseCurrency,
                rates = rateMap
            )
            val totalExpense = LedgerAnalytics.summarize(
                transactions = ledgerTxs,
                baseCurrencyCode = baseCurrency,
                rates = rateMap
            ).totalExpenseCents
            BudgetUiState(
                yearMonth = anchorYm,
                budgetStartDay = startDay,
                budgetPeriod = period,
                remainingDaysInPeriod = BudgetCycleCalculator.remainingDaysInclusive(period, today),
                totalBudgetProgress = progresses.firstOrNull { it.budget.categoryId == null },
                categoryProgresses = progresses.filter { it.budget.categoryId != null },
                totalPeriodExpenseCents = totalExpense,
                expenseCategories = cats.filter { !it.isArchived && it.type == CategoryType.EXPENSE }
            )
        }
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        BudgetUiState(
            yearMonth = YearMonth.parse(initialPeriod.periodKey),
            budgetStartDay = 1,
            budgetPeriod = initialPeriod,
            remainingDaysInPeriod = BudgetCycleCalculator.remainingDaysInclusive(initialPeriod, initialToday)
        )
    )

    private suspend fun resolveTargetPeriodKey(): String {
        val anchor = selectedAnchorMonth.value
        if (anchor != null) return anchor.toString()
        val startDay = BudgetCycleCalculator.normalizeStartDay(preferences.budgetStartDay.first())
        return BudgetCycleCalculator.periodContaining(todayProvider(), startDay).periodKey
    }

    fun previousPeriod() {
        viewModelScope.launch {
            val base = selectedAnchorMonth.value ?: YearMonth.parse(resolveTargetPeriodKey())
            selectedAnchorMonth.value = base.minusMonths(1)
        }
    }

    fun nextPeriod() {
        viewModelScope.launch {
            val base = selectedAnchorMonth.value ?: YearMonth.parse(resolveTargetPeriodKey())
            selectedAnchorMonth.value = base.plusMonths(1)
        }
    }

    fun jumpToCurrentPeriod() {
        selectedAnchorMonth.value = null
    }

    fun setBudgetStartDay(day: Int) {
        val normalized = BudgetCycleCalculator.normalizeStartDay(day)
        viewModelScope.launch {
            preferences.setBudgetStartDay(normalized)
            selectedAnchorMonth.value = null
        }
    }

    fun saveBudget(categoryId: Long?, limitCents: Long) {
        if (limitCents <= 0L) return
        viewModelScope.launch {
            val periodKey = resolveTargetPeriodKey()
            val ledgerId = preferences.activeLedgerId.first()
            repository.upsertBudget(
                Budget(
                    ledgerId = ledgerId,
                    yearMonth = periodKey,
                    categoryId = categoryId,
                    limitCents = limitCents
                )
            )
        }
    }

    fun clearBudget(categoryId: Long?) {
        viewModelScope.launch {
            val periodKey = resolveTargetPeriodKey()
            val ledgerId = preferences.activeLedgerId.first()
            repository.clearBudgetForPeriod(periodKey, categoryId, ledgerId)
        }
    }

    fun resetBudgetOverride(categoryId: Long?) {
        viewModelScope.launch {
            val periodKey = resolveTargetPeriodKey()
            val ledgerId = preferences.activeLedgerId.first()
            repository.resetBudgetOverride(periodKey, categoryId, ledgerId)
        }
    }
}

private data class BudgetQuery(
    val startDay: Int,
    val period: BudgetPeriod,
    val today: LocalDate,
    val activeLedgerId: Long
)

// ---------------------------------------------------------------------------
// 7. Category Management ViewModel
// ---------------------------------------------------------------------------

data class CategoryManagementUiState(
    val selectedType: CategoryType = CategoryType.EXPENSE,
    val activeCategories: List<Category> = emptyList(),
    val archivedCategories: List<Category> = emptyList()
) {
    val topLevelActiveCategories: List<Category>
        get() = activeCategories.filter { it.parentId == null }

    val childrenByParentId: Map<Long, List<Category>>
        get() = activeCategories.filter { it.parentId != null }.groupBy { it.parentId!! }
}

class CategoryManagementViewModel(
    private val repository: SaifuRepository
) : ViewModel() {

    private val selectedType = MutableStateFlow(CategoryType.EXPENSE)

    val uiState: StateFlow<CategoryManagementUiState> = combine(
        selectedType,
        repository.observeCategories(includeArchived = true)
    ) { type, all ->
        val filtered = all.filter { it.type == type }
        CategoryManagementUiState(
            selectedType = type,
            activeCategories = filtered.filter { !it.isArchived },
            archivedCategories = filtered.filter { it.isArchived }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CategoryManagementUiState())

    fun selectType(type: CategoryType) {
        selectedType.value = type
    }

    fun saveCategory(
        existing: Category?,
        name: String,
        type: CategoryType,
        iconKey: String,
        colorHex: String,
        parentId: Long? = null
    ) {
        if (name.isBlank()) return
        val currentState = uiState.value
        val validParentId = parentId?.takeIf { pid ->
            if (existing != null && pid == existing.id) return@takeIf false
            // Prevent making a parent category that already has children into a sub-category
            if (existing != null && currentState.childrenByParentId[existing.id].orEmpty().isNotEmpty()) {
                return@takeIf false
            }
            currentState.topLevelActiveCategories.any { it.id == pid }
        }
        viewModelScope.launch {
            val cat = if (existing != null) {
                existing.copy(
                    name = name.trim(),
                    iconKey = iconKey,
                    colorHex = colorHex,
                    parentId = validParentId
                )
            } else {
                Category(
                    name = name.trim(),
                    type = type,
                    iconKey = iconKey,
                    colorHex = colorHex,
                    parentId = validParentId,
                    isSystem = false,
                    sortOrder = 99
                )
            }
            repository.upsertCategory(cat)
        }
    }

    fun setArchived(categoryId: Long, archived: Boolean) {
        viewModelScope.launch {
            repository.setCategoryArchived(categoryId, archived)
        }
    }
}

// ---------------------------------------------------------------------------
// 8. Settings & Backup ViewModel
// ---------------------------------------------------------------------------

class SettingsViewModel(
    private val repository: SaifuRepository,
    private val preferences: SaifuPreferences
) : ViewModel() {

    val themeMode: StateFlow<ThemeMode> = preferences.themeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ThemeMode.SYSTEM)

    val appLanguage: StateFlow<AppLanguage> = preferences.appLanguage
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppLanguage.SYSTEM)

    val budgetStartDay: StateFlow<Int> = preferences.budgetStartDay
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BudgetCycleCalculator.MIN_START_DAY)

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { preferences.setThemeMode(mode) }
    }

    fun setAppLanguage(language: AppLanguage) {
        viewModelScope.launch { preferences.setAppLanguage(language) }
    }

    fun setBudgetStartDay(day: Int) {
        viewModelScope.launch { preferences.setBudgetStartDay(day) }
    }

    suspend fun generateCsvExport(): String {
        val snapshot = repository.createBackupSnapshot(System.currentTimeMillis())
        return CsvBackupCodec.exportTransactionsCsv(
            transactions = snapshot.transactions,
            categories = snapshot.categories,
            accounts = snapshot.accounts,
            tags = snapshot.tags
        )
    }

    suspend fun generateJsonBackup(e2eePassphrase: String? = null): String {
        val startDay = BudgetCycleCalculator.normalizeStartDay(preferences.budgetStartDay.first())
        val now = System.currentTimeMillis()
        val snapshot = repository.createBackupSnapshot(now)
            .copy(budgetStartDay = startDay)
        val secret = e2eePassphrase?.takeIf { it.isNotEmpty() }
        return if (secret != null) {
            SnapshotCryptoCodec.encryptSnapshot(snapshot, secret, now).getOrThrow()
        } else {
            JsonBackupCodec.encode(snapshot)
        }
    }

    fun isEncryptedBackupPayload(rawJson: String): Boolean {
        return SnapshotCryptoCodec.isEncryptedEnvelope(rawJson)
    }

    suspend fun restoreJsonBackup(rawJson: String, e2eePassphrase: String? = null): Result<Int> {
        val decoded = SnapshotCryptoCodec.decryptSnapshot(rawJson, e2eePassphrase)
        return decoded.mapCatching { snapshot ->
            repository.restoreBackupSnapshot(snapshot)
            preferences.setBudgetStartDay(snapshot.budgetStartDay)
            snapshot.transactions.size
        }
    }

    suspend fun loadDemoData() {
        repository.loadDemoData(System.currentTimeMillis())
    }

    suspend fun clearAllRecords() {
        repository.clearAllTransactionsAndBudgets()
    }
}
