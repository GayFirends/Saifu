package com.saifu.android.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saifu.android.system.WebDavSyncClient
import com.saifu.domain.model.Account
import com.saifu.domain.model.CurrencyRate
import com.saifu.domain.model.Ledger
import com.saifu.domain.model.LedgerMember
import com.saifu.domain.model.MemberBalance
import com.saifu.domain.model.SavingsContribution
import com.saifu.domain.model.SavingsGoal
import com.saifu.domain.model.SavingsGoalProgress
import com.saifu.domain.model.SavingsGoalStatus
import com.saifu.domain.model.SavingsGoalsSummary
import com.saifu.domain.model.SettlementTransfer
import com.saifu.domain.model.SplitMethod
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionSplit
import com.saifu.domain.model.TransactionType
import com.saifu.domain.repository.SaifuPreferences
import com.saifu.domain.repository.SaifuRepository
import com.saifu.domain.usecase.SavingsGoalCalculator
import com.saifu.domain.usecase.SharedLedgerCalculator
import com.saifu.domain.util.CurrencyConverter
import com.saifu.domain.util.MoneyFormatter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

// ---------------------------------------------------------------------------
// 19. Savings Goals & Wishlist ViewModel (Phase 5)
// ---------------------------------------------------------------------------

data class SavingsGoalsUiState(
    val activeGoals: List<SavingsGoalProgress> = emptyList(),
    val completedGoals: List<SavingsGoalProgress> = emptyList(),
    val archivedGoals: List<SavingsGoalProgress> = emptyList(),
    val summary: SavingsGoalsSummary = SavingsGoalsSummary(0, 0, 0L, 0L, 0f),
    val contributionsByGoalId: Map<Long, List<SavingsContribution>> = emptyMap(),
    val accounts: List<Account> = emptyList(),
    val currencies: List<CurrencyRate> = CurrencyConverter.defaultCurrencies(),
    val activeLedgerId: Long = Transaction.DEFAULT_LEDGER_ID,
    val baseCurrencyCode: String = CurrencyConverter.DEFAULT_CURRENCY,
    val message: String? = null
)

class SavingsGoalsViewModel(
    private val repository: SaifuRepository,
    private val preferences: SaifuPreferences,
    private val todayProvider: () -> LocalDate = { LocalDate.now() }
) : ViewModel() {

    private val messageFlow = MutableStateFlow<String?>(null)

    private val ledgerMetaFlow = combine(
        preferences.activeLedgerId,
        repository.observeLedgers(includeArchived = true),
        repository.observeCurrencyRates()
    ) { activeLedgerId, ledgers, rates ->
        Triple(activeLedgerId, ledgers, rates.ifEmpty { CurrencyConverter.defaultCurrencies() })
    }

    val uiState: StateFlow<SavingsGoalsUiState> = combine(
        repository.observeSavingsGoals(includeArchived = true),
        repository.observeSavingsContributions(),
        repository.observeAccounts(includeArchived = false),
        ledgerMetaFlow,
        messageFlow
    ) { goals, contributions, accounts, (activeLedgerId, ledgers, rates), msg ->
        val today = todayProvider()
        val accountsById = accounts.associateBy { it.id }
        val rateMap = rates.associateBy { it.currencyCode }
        val activeLedger = ledgers.firstOrNull { it.id == activeLedgerId }
        val baseCurrency = activeLedger?.baseCurrencyCode ?: CurrencyConverter.DEFAULT_CURRENCY

        val progresses = goals.map { goal ->
            SavingsGoalCalculator.computeProgress(
                goal = goal,
                accountsById = accountsById,
                contributions = contributions,
                rates = rateMap,
                today = today
            )
        }
        val active = progresses.filter {
            it.goal.status == SavingsGoalStatus.ACTIVE && it.remainingCents > 0L
        }
        val completed = progresses.filter {
            it.goal.status == SavingsGoalStatus.COMPLETED ||
                (it.goal.status == SavingsGoalStatus.ACTIVE && it.remainingCents == 0L)
        }
        val archived = progresses.filter { it.goal.status == SavingsGoalStatus.ARCHIVED }
        val summary = SavingsGoalCalculator.computeSummary(
            progressList = progresses,
            rates = rateMap,
            baseCurrencyCode = baseCurrency
        )
        val contribsByGoal = contributions
            .groupBy { it.goalId }
            .mapValues { (_, list) -> list.sortedByDescending { it.occurredAtEpochMs } }

        SavingsGoalsUiState(
            activeGoals = active,
            completedGoals = completed,
            archivedGoals = archived,
            summary = summary,
            contributionsByGoalId = contribsByGoal,
            accounts = accounts,
            currencies = rates,
            activeLedgerId = activeLedgerId,
            baseCurrencyCode = baseCurrency,
            message = msg
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SavingsGoalsUiState())

    fun clearMessage() {
        messageFlow.value = null
    }

    fun saveGoal(
        existing: SavingsGoal?,
        name: String,
        iconKey: String,
        colorHex: String,
        targetAmountCents: Long,
        initialSavedCents: Long,
        currencyCode: String,
        linkedAccountId: Long?,
        targetDateIso: String?,
        monthlyPlanCents: Long,
        note: String,
        onDone: () -> Unit = {}
    ) {
        val trimmedName = name.trim()
        val normalizedStatus = when {
            existing?.status == SavingsGoalStatus.ARCHIVED -> SavingsGoalStatus.ARCHIVED
            linkedAccountId == null && initialSavedCents >= targetAmountCents && targetAmountCents > 0L ->
                SavingsGoalStatus.COMPLETED
            else -> SavingsGoalStatus.ACTIVE
        }
        val goal = if (existing != null) {
            existing.copy(
                name = trimmedName,
                iconKey = iconKey,
                colorHex = colorHex,
                targetAmountCents = targetAmountCents,
                savedAmountCents = if (linkedAccountId != null) existing.savedAmountCents else initialSavedCents.coerceAtLeast(0L),
                currencyCode = currencyCode.uppercase(),
                linkedAccountId = linkedAccountId,
                targetDateIso = targetDateIso?.trim()?.takeIf { it.isNotEmpty() },
                monthlyPlanCents = monthlyPlanCents.coerceAtLeast(0L),
                status = normalizedStatus,
                note = note.trim()
            )
        } else {
            SavingsGoal(
                ledgerId = uiState.value.activeLedgerId,
                name = trimmedName,
                iconKey = iconKey,
                colorHex = colorHex,
                targetAmountCents = targetAmountCents,
                savedAmountCents = if (linkedAccountId != null) 0L else initialSavedCents.coerceAtLeast(0L),
                currencyCode = currencyCode.uppercase(),
                linkedAccountId = linkedAccountId,
                targetDateIso = targetDateIso?.trim()?.takeIf { it.isNotEmpty() },
                monthlyPlanCents = monthlyPlanCents.coerceAtLeast(0L),
                status = normalizedStatus,
                note = note.trim()
            )
        }
        val validationErr = SavingsGoalCalculator.validateGoal(goal)
        if (validationErr != null) {
            messageFlow.value = validationErr
            return
        }
        viewModelScope.launch {
            try {
                repository.upsertSavingsGoal(goal)
                messageFlow.value = if (existing == null) "已创建存钱目标「$trimmedName」" else "已更新存钱目标「$trimmedName」"
                onDone()
            } catch (e: Exception) {
                messageFlow.value = e.message ?: "保存存钱目标失败"
            }
        }
    }

    fun recordContribution(
        goalId: Long,
        amountCents: Long,
        note: String,
        onDone: () -> Unit = {}
    ) {
        if (amountCents == 0L) {
            messageFlow.value = "金额不能为 0"
            return
        }
        viewModelScope.launch {
            try {
                val now = System.currentTimeMillis()
                repository.addSavingsContribution(
                    SavingsContribution(
                        goalId = goalId,
                        amountCents = amountCents,
                        occurredAtEpochMs = now,
                        note = note.trim(),
                        createdAtEpochMs = now,
                        updatedAtEpochMs = now
                    )
                )
                val verb = if (amountCents > 0L) "已存入" else "已取出"
                messageFlow.value = "$verb ${MoneyFormatter.formatCents(kotlin.math.abs(amountCents))}"
                onDone()
            } catch (e: Exception) {
                messageFlow.value = e.message ?: "记录进度失败"
            }
        }
    }

    fun deleteContribution(contributionId: Long) {
        viewModelScope.launch {
            repository.deleteSavingsContribution(contributionId)
            messageFlow.value = "已删除存钱记录并同步回滚目标进度"
        }
    }

    fun setGoalStatus(goal: SavingsGoal, status: SavingsGoalStatus) {
        viewModelScope.launch {
            repository.upsertSavingsGoal(goal.copy(status = status))
            messageFlow.value = when (status) {
                SavingsGoalStatus.COMPLETED -> "已标记目标「${goal.name}」达成"
                SavingsGoalStatus.ARCHIVED -> "已归档目标「${goal.name}」"
                SavingsGoalStatus.ACTIVE -> "已恢复目标「${goal.name}」为进行中"
            }
        }
    }

    fun deleteGoal(goalId: Long) {
        viewModelScope.launch {
            repository.deleteSavingsGoal(goalId)
            messageFlow.value = "已删除存钱目标"
        }
    }
}

// ---------------------------------------------------------------------------
// 20. Family / Partner Shared Ledger & AA Split ViewModel (Phase 5)
// ---------------------------------------------------------------------------

data class SharedLedgerUiState(
    val ledger: Ledger? = null,
    val activeMembers: List<LedgerMember> = emptyList(),
    val archivedMembers: List<LedgerMember> = emptyList(),
    val balances: List<MemberBalance> = emptyList(),
    val settlements: List<SettlementTransfer> = emptyList(),
    val sharedExpenseCount: Int = 0,
    val totalSharedExpenseCents: Long = 0L,
    val currencySymbol: String = "¥",
    val webDavConfigured: Boolean = false,
    val e2eeEnabled: Boolean = false,
    val isSyncing: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false
)

class SharedLedgerViewModel(
    private val ledgerId: Long,
    private val repository: SaifuRepository,
    private val preferences: SaifuPreferences
) : ViewModel() {

    private val isSyncingFlow = MutableStateFlow(false)
    private val statusFlow = MutableStateFlow<Pair<String?, Boolean>>(null to false)

    private val dataFlow = combine(
        repository.observeLedgers(includeArchived = true),
        repository.observeLedgerMembers(ledgerId = ledgerId, includeArchived = true),
        repository.observeAllTransactions(),
        repository.observeCurrencyRates()
    ) { ledgers, members, transactions, rates ->
        SharedDataBundle(ledgers, members, transactions, rates)
    }

    val uiState: StateFlow<SharedLedgerUiState> = combine(
        dataFlow,
        preferences.webDavConfig,
        isSyncingFlow,
        statusFlow
    ) { bundle, webDavConfig, syncing, (msg, err) ->
        val ledger = bundle.ledgers.firstOrNull { it.id == ledgerId }
        val activeMembers = bundle.members.filter { !it.isArchived }
            .sortedWith(compareByDescending<LedgerMember> { it.isOwner }.thenBy { it.id })
        val archivedMembers = bundle.members.filter { it.isArchived }
        val rateMap = bundle.rates.associateBy { it.currencyCode }

        val balances = if (ledger != null) {
            SharedLedgerCalculator.computeMemberBalances(
                ledger = ledger,
                members = bundle.members,
                transactions = bundle.transactions,
                rates = rateMap
            )
        } else {
            emptyList()
        }
        val baseCurrency = ledger?.baseCurrencyCode ?: CurrencyConverter.DEFAULT_CURRENCY
        val settlements = SharedLedgerCalculator.computeMinimalSettlements(balances, baseCurrency)
        val sharedExpenses = bundle.transactions.filter {
            it.ledgerId == ledgerId && it.type == TransactionType.EXPENSE && it.paidByMemberId != null
        }
        val totalSharedCents = sharedExpenses.sumOf { tx ->
            CurrencyConverter.convertCents(
                amountCents = tx.amountCents,
                fromCurrency = tx.currencyCode,
                toCurrency = baseCurrency,
                rates = rateMap
            )
        }

        SharedLedgerUiState(
            ledger = ledger,
            activeMembers = activeMembers,
            archivedMembers = archivedMembers,
            balances = balances,
            settlements = settlements,
            sharedExpenseCount = sharedExpenses.size,
            totalSharedExpenseCents = totalSharedCents,
            currencySymbol = CurrencyConverter.symbolFor(baseCurrency, rateMap),
            webDavConfigured = webDavConfig.isConfigured,
            e2eeEnabled = webDavConfig.isE2eeReady,
            isSyncing = syncing,
            message = msg,
            isError = err
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SharedLedgerUiState())

    fun clearMessage() {
        statusFlow.value = null to false
    }

    fun addOrUpdateMember(
        existing: LedgerMember?,
        name: String,
        avatarColorHex: String,
        isOwner: Boolean,
        onDone: () -> Unit = {}
    ) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            statusFlow.value = "请输入成员名称" to true
            return
        }
        viewModelScope.launch {
            val member = if (existing != null) {
                existing.copy(
                    name = trimmed,
                    avatarColorHex = avatarColorHex,
                    isOwner = isOwner
                )
            } else {
                LedgerMember(
                    ledgerId = ledgerId,
                    name = trimmed,
                    avatarColorHex = avatarColorHex,
                    isOwner = isOwner
                )
            }
            repository.upsertLedgerMember(member)
            statusFlow.value = (if (existing == null) "已添加成员「$trimmed」" else "已更新成员「$trimmed」") to false
            onDone()
        }
    }

    fun setMemberArchived(memberId: Long, archived: Boolean) {
        viewModelScope.launch {
            repository.archiveLedgerMember(memberId, archived)
            statusFlow.value = (if (archived) "已归档成员" else "已恢复成员") to false
        }
    }

    fun deleteMember(memberId: Long) {
        viewModelScope.launch {
            repository.deleteLedgerMember(memberId)
            statusFlow.value = "已删除成员" to false
        }
    }

    fun updateSharedSettings(isShared: Boolean, roomCode: String) {
        val ledger = uiState.value.ledger ?: return
        viewModelScope.launch {
            val normalizedCode = roomCode.trim().takeIf { it.isNotEmpty() }
                ?: if (isShared) generateDefaultRoomCode(ledger.id) else null
            repository.upsertLedger(
                ledger.copy(
                    isShared = isShared,
                    sharedRoomCode = if (isShared) normalizedCode else null
                )
            )
            statusFlow.value = (if (isShared) "已保存共享房间码：$normalizedCode" else "已关闭共享模式") to false
        }
    }

    /**
     * Records a one-tap settlement transfer so member balances zero out cleanly without inflating expense/income totals.
     */
    fun recordSettlement(transfer: SettlementTransfer) {
        val ledger = uiState.value.ledger ?: return
        viewModelScope.launch {
            val accounts = repository.observeAccounts(includeArchived = false).first()
            if (accounts.size < 2) {
                // BalanceDeltaCalculator requires accountId != toAccountId for TRANSFER; fallback or warn clearly
                if (accounts.isEmpty()) {
                    statusFlow.value = "请先创建至少两个账户用于记录结算转账" to true
                    return@launch
                }
            }
            val fromAcc = accounts.first()
            val toAcc = accounts.getOrNull(1) ?: fromAcc
            if (fromAcc.id == toAcc.id) {
                statusFlow.value = "结算转账需要至少 2 个不同账户（或可在账单页手动记录）" to true
                return@launch
            }
            val now = System.currentTimeMillis()
            val tx = Transaction(
                ledgerId = ledger.id,
                type = TransactionType.TRANSFER,
                amountCents = transfer.amountCents,
                currencyCode = transfer.currencyCode,
                accountId = fromAcc.id,
                toAccountId = toAcc.id,
                occurredAtEpochMs = now,
                note = "成员结算：${transfer.fromMember.name} → ${transfer.toMember.name}",
                paidByMemberId = transfer.fromMember.id,
                splitMethod = SplitMethod.EXACT,
                splits = listOf(TransactionSplit(memberId = transfer.toMember.id, amountCents = transfer.amountCents)),
                createdAtEpochMs = now,
                updatedAtEpochMs = now
            )
            repository.addTransaction(tx)
            statusFlow.value = "已记录结算：${transfer.fromMember.name} → ${transfer.toMember.name} ${MoneyFormatter.formatCents(transfer.amountCents)}" to false
        }
    }

    fun syncSharedRoom() {
        val ledger = uiState.value.ledger ?: return
        if (!ledger.isShared || ledger.sharedRoomCode.isNullOrBlank()) {
            statusFlow.value = "请先为共享账本设置房间码" to true
            return
        }
        viewModelScope.launch {
            isSyncingFlow.value = true
            val config = preferences.webDavConfig.first()
            val result = WebDavSyncClient.syncSharedLedgerRoom(
                config = config,
                ledger = ledger,
                repository = repository,
                preferences = preferences
            )
            statusFlow.value = result.fold(
                onSuccess = { report ->
                    val encTag = if (report.encrypted) "（E2EE 加密）" else ""
                    val msg = if (report.remoteCreatedFresh) {
                        "已创建共享房间「${report.roomCode}」$encTag：${report.memberCount} 名成员，${report.transactionCount} 笔账单"
                    } else {
                        val s = report.mergeSummary
                        "共享房间「${report.roomCode}」同步完成$encTag：新增 ${s.addedFromRemoteCount}、更新 ${s.updatedFromRemoteCount}、删除 ${s.deletedByTombstoneCount}"
                    }
                    msg to false
                },
                onFailure = { e ->
                    (e.message ?: "共享房间同步失败") to true
                }
            )
            isSyncingFlow.value = false
        }
    }

    companion object {
        fun generateDefaultRoomCode(ledgerId: Long): String {
            val suffix = (System.currentTimeMillis() % 10_000L).toString().padStart(4, '0')
            return "family-$ledgerId-$suffix"
        }
    }
}

private data class SharedDataBundle(
    val ledgers: List<Ledger>,
    val members: List<LedgerMember>,
    val transactions: List<Transaction>,
    val rates: List<CurrencyRate>
)
