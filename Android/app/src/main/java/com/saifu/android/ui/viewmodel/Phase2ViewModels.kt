package com.saifu.android.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saifu.domain.model.Account
import com.saifu.domain.model.AccountType
import com.saifu.domain.model.Category
import com.saifu.domain.model.CategoryType
import com.saifu.domain.model.InstallmentPlan
import com.saifu.domain.model.InstallmentStatus
import com.saifu.domain.model.InstallmentSummary
import com.saifu.domain.model.RecurrenceFrequency
import com.saifu.domain.model.RecurringRule
import com.saifu.domain.model.ReimbursementStatus
import com.saifu.domain.model.ReimbursementSummary
import com.saifu.domain.model.Tag
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionDetail
import com.saifu.domain.model.TransactionType
import com.saifu.domain.repository.SaifuPreferences
import com.saifu.domain.repository.SaifuRepository
import com.saifu.domain.usecase.CreditCardCalculator
import com.saifu.domain.usecase.InstallmentCalculator
import com.saifu.domain.usecase.LedgerAnalytics
import com.saifu.domain.usecase.RecurringScheduleCalculator
import com.saifu.domain.util.CurrencyConverter
import com.saifu.domain.util.PinSecurityHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

// ---------------------------------------------------------------------------
// 9. Tag Management ViewModel (F11)
// ---------------------------------------------------------------------------

data class TagManagementUiState(
    val activeTags: List<Tag> = emptyList(),
    val archivedTags: List<Tag> = emptyList()
)

class TagManagementViewModel(
    private val repository: SaifuRepository
) : ViewModel() {

    val uiState: StateFlow<TagManagementUiState> = repository.observeTags(includeArchived = true)
        .combine(MutableStateFlow(Unit)) { all, _ ->
            TagManagementUiState(
                activeTags = all.filter { !it.isArchived },
                archivedTags = all.filter { it.isArchived }
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TagManagementUiState())

    fun saveTag(existing: Tag?, name: String, colorHex: String) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            val tag = if (existing != null) {
                existing.copy(name = trimmed, colorHex = colorHex)
            } else {
                Tag(name = trimmed, colorHex = colorHex, sortOrder = 99)
            }
            repository.upsertTag(tag)
        }
    }

    fun setArchived(tagId: Long, archived: Boolean) {
        viewModelScope.launch {
            repository.setTagArchived(tagId, archived)
        }
    }
}

// ---------------------------------------------------------------------------
// 10. Recurring Transactions ViewModel (F10)
// ---------------------------------------------------------------------------

data class RecurringRuleDisplay(
    val rule: RecurringRule,
    val categoryName: String,
    val accountName: String,
    val toAccountName: String?,
    val frequencyLabel: String
)

data class RecurringTransactionsUiState(
    val rules: List<RecurringRuleDisplay> = emptyList(),
    val activeCategories: List<Category> = emptyList(),
    val activeAccounts: List<Account> = emptyList(),
    val activeTags: List<Tag> = emptyList(),
    val message: String? = null
)

class RecurringTransactionsViewModel(
    private val repository: SaifuRepository,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val todayProvider: () -> LocalDate = { LocalDate.now(zoneId) },
    private val preferences: SaifuPreferences? = null
) : ViewModel() {

    private val messageFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<RecurringTransactionsUiState> = combine(
        repository.observeRecurringRules(),
        repository.observeCategories(includeArchived = true),
        repository.observeAccounts(includeArchived = true),
        repository.observeTags(includeArchived = false),
        messageFlow
    ) { rules, cats, accs, tags, msg ->
        val catMap = cats.associateBy { it.id }
        val accMap = accs.associateBy { it.id }
        val display = rules.map { rule ->
            val cat = rule.categoryId?.let { catMap[it] }
            val parent = cat?.parentId?.let { catMap[it] }
            val catLabel = when {
                rule.type == TransactionType.TRANSFER -> "转账"
                parent != null -> "${parent.name} · ${cat.name}"
                cat != null -> cat.name
                else -> "未分类"
            }
            RecurringRuleDisplay(
                rule = rule,
                categoryName = catLabel,
                accountName = accMap[rule.accountId]?.name ?: "未知账户",
                toAccountName = rule.toAccountId?.let { accMap[it]?.name },
                frequencyLabel = RecurringScheduleCalculator.frequencyLabel(rule)
            )
        }
        RecurringTransactionsUiState(
            rules = display,
            activeCategories = cats.filter { !it.isArchived },
            activeAccounts = accs.filter { !it.isArchived },
            activeTags = tags,
            message = msg
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RecurringTransactionsUiState())

    fun clearMessage() {
        messageFlow.value = null
    }

    fun saveRule(
        existing: RecurringRule?,
        name: String,
        type: TransactionType,
        amountCents: Long,
        categoryId: Long?,
        accountId: Long,
        toAccountId: Long?,
        note: String,
        tagIds: List<Long>,
        frequency: RecurrenceFrequency,
        interval: Int,
        dayOfMonth: Int?,
        dayOfWeek: Int?,
        startDateIso: String,
        endDateIso: String?,
        isEnabled: Boolean,
        onDone: () -> Unit = {}
    ) {
        val parsedStart = runCatching { LocalDate.parse(startDateIso) }.getOrNull() ?: todayProvider()
        val initialNext = RecurringScheduleCalculator.computeInitialNextRunDate(
            frequency = frequency,
            startDate = parsedStart,
            dayOfMonth = dayOfMonth,
            dayOfWeek = dayOfWeek
        )
        val nextRunIso = if (
            existing != null &&
            existing.frequency == frequency &&
            existing.startDateIso == startDateIso &&
            existing.dayOfMonth == dayOfMonth &&
            existing.dayOfWeek == dayOfWeek
        ) {
            existing.nextRunDateIso
        } else {
            initialNext.toString()
        }
        val validationDraft = RecurringRule(
            id = existing?.id ?: 0L,
            ledgerId = existing?.ledgerId ?: Transaction.DEFAULT_LEDGER_ID,
            name = name.trim(),
            type = type,
            amountCents = amountCents,
            categoryId = if (type == TransactionType.TRANSFER) null else categoryId,
            accountId = accountId,
            toAccountId = if (type == TransactionType.TRANSFER) toAccountId else null,
            note = note.trim(),
            tagIds = tagIds,
            frequency = frequency,
            interval = interval.coerceAtLeast(1),
            dayOfMonth = dayOfMonth,
            dayOfWeek = dayOfWeek,
            startDateIso = parsedStart.toString(),
            endDateIso = endDateIso?.takeIf { it.isNotBlank() },
            nextRunDateIso = nextRunIso,
            lastRunDateIso = existing?.lastRunDateIso,
            isEnabled = isEnabled,
            createdAtEpochMs = existing?.createdAtEpochMs ?: 0L,
            updatedAtEpochMs = existing?.updatedAtEpochMs ?: 0L
        )
        val validationError = RecurringScheduleCalculator.validateRule(validationDraft)
        if (validationError != null) {
            messageFlow.value = validationError
            return
        }
        viewModelScope.launch {
            try {
                val targetLedgerId = existing?.ledgerId
                    ?: preferences?.activeLedgerId?.first()
                    ?: Transaction.DEFAULT_LEDGER_ID
                repository.upsertRecurringRule(validationDraft.copy(ledgerId = targetLedgerId))
                messageFlow.value = if (existing == null) "已创建周期记账规则" else "已更新周期记账规则"
                onDone()
            } catch (e: Exception) {
                messageFlow.value = e.message ?: "保存失败"
            }
        }
    }

    fun setEnabled(ruleId: Long, enabled: Boolean) {
        viewModelScope.launch {
            repository.setRecurringRuleEnabled(ruleId, enabled)
        }
    }

    fun deleteRule(ruleId: Long) {
        viewModelScope.launch {
            repository.deleteRecurringRule(ruleId)
            messageFlow.value = "已删除周期规则"
        }
    }

    fun executeNow(ruleId: Long) {
        viewModelScope.launch {
            val txId = repository.executeRecurringRuleNow(
                ruleId = ruleId,
                today = todayProvider(),
                nowEpochMs = System.currentTimeMillis(),
                zoneId = zoneId
            )
            messageFlow.value = if (txId != null) "已立即入账 1 笔账单" else "规则不存在，入账失败"
        }
    }

    fun runDueRulesNow() {
        viewModelScope.launch {
            val count = repository.executeDueRecurringRules(
                today = todayProvider(),
                nowEpochMs = System.currentTimeMillis(),
                zoneId = zoneId
            )
            messageFlow.value = if (count > 0) "已补记 $count 笔到期周期账单" else "当前暂无到期的周期账单"
        }
    }
}

// ---------------------------------------------------------------------------
// 11. Reimbursement Management ViewModel (F12)
// ---------------------------------------------------------------------------

data class ReimbursementUiState(
    val summary: ReimbursementSummary = ReimbursementSummary(0, 0L, 0, 0L),
    val pendingItems: List<TransactionDetail> = emptyList(),
    val reimbursedItems: List<TransactionDetail> = emptyList(),
    val activeAccounts: List<Account> = emptyList(),
    val message: String? = null
)

class ReimbursementViewModel(
    private val repository: SaifuRepository
) : ViewModel() {

    private val messageFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<ReimbursementUiState> = combine(
        repository.observeAllTransactions(),
        repository.observeCategories(includeArchived = true),
        repository.observeAccounts(includeArchived = true),
        repository.observeTags(includeArchived = true),
        messageFlow
    ) { allTxs, cats, accs, tags, msg ->
        val summary = LedgerAnalytics.summarizeReimbursements(allTxs)
        val details = LedgerAnalytics.toDetails(
            transactions = allTxs.filter {
                it.type == TransactionType.EXPENSE && it.reimbursementStatus != ReimbursementStatus.NONE
            },
            categories = cats,
            accounts = accs,
            tags = tags,
            allTransactionsForLinking = allTxs
        ).sortedByDescending { it.transaction.occurredAtEpochMs }

        ReimbursementUiState(
            summary = summary,
            pendingItems = details.filter { it.transaction.reimbursementStatus == ReimbursementStatus.PENDING },
            reimbursedItems = details.filter { it.transaction.reimbursementStatus == ReimbursementStatus.REIMBURSED },
            activeAccounts = accs.filter { !it.isArchived },
            message = msg
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReimbursementUiState())

    fun clearMessage() {
        messageFlow.value = null
    }

    fun reimburseSingle(
        expenseId: Long,
        targetAccountId: Long,
        amountCents: Long,
        occurredAtEpochMs: Long,
        note: String = "",
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                repository.markExpenseReimbursed(
                    originalTransactionId = expenseId,
                    targetAccountId = targetAccountId,
                    reimbursedAmountCents = amountCents,
                    occurredAtEpochMs = occurredAtEpochMs,
                    note = note.trim()
                )
                messageFlow.value = "已完成报销入账"
                onDone()
            } catch (e: Exception) {
                messageFlow.value = e.message ?: "报销入账失败"
            }
        }
    }

    fun reimburseBatch(
        items: List<TransactionDetail>,
        targetAccountId: Long,
        occurredAtEpochMs: Long,
        note: String = "",
        onDone: () -> Unit = {}
    ) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            var successCount = 0
            var lastError: String? = null
            for (detail in items) {
                val remaining = detail.netExpenseCents
                if (remaining <= 0L) continue
                try {
                    repository.markExpenseReimbursed(
                        originalTransactionId = detail.transaction.id,
                        targetAccountId = targetAccountId,
                        reimbursedAmountCents = remaining,
                        occurredAtEpochMs = occurredAtEpochMs,
                        note = note.trim()
                    )
                    successCount++
                } catch (e: Exception) {
                    lastError = e.message
                }
            }
            messageFlow.value = when {
                successCount > 0 && lastError == null -> "已批量完成 $successCount 笔报销入账"
                successCount > 0 -> "已完成 $successCount 笔报销，部分失败：$lastError"
                else -> lastError ?: "批量报销失败"
            }
            if (successCount > 0) onDone()
        }
    }
}

// ---------------------------------------------------------------------------
// 12. Credit Card Installments ViewModel (F13)
// ---------------------------------------------------------------------------

data class InstallmentPlanDisplay(
    val plan: InstallmentPlan,
    val accountName: String,
    val categoryName: String,
    val nextPeriodNumber: Int?,
    val nextPeriodTotalCents: Long,
    val remainingPeriods: Int,
    val remainingPrincipalCents: Long,
    val remainingTotalWithFeesCents: Long,
    val currencyCode: String = CurrencyConverter.DEFAULT_CURRENCY
)

data class InstallmentsUiState(
    val summary: InstallmentSummary = InstallmentSummary(0, 0L, 0L, 0L),
    val plans: List<InstallmentPlanDisplay> = emptyList(),
    val activeAccounts: List<Account> = emptyList(),
    val expenseCategories: List<Category> = emptyList(),
    val message: String? = null
)

class InstallmentsViewModel(
    private val repository: SaifuRepository,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val todayProvider: () -> LocalDate = { LocalDate.now(zoneId) },
    private val preferences: SaifuPreferences? = null
) : ViewModel() {

    private val messageFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<InstallmentsUiState> = combine(
        repository.observeInstallmentPlans(),
        repository.observeAccounts(includeArchived = true),
        repository.observeCategories(includeArchived = true),
        repository.observeCurrencyRates(),
        messageFlow
    ) { plans, accs, cats, rates, msg ->
        val accMap = accs.associateBy { it.id }
        val catMap = cats.associateBy { it.id }
        val rateMap = rates.associateBy { it.currencyCode.uppercase() }
        val display = plans.map { plan ->
            val cat = catMap[plan.categoryId]
            val parent = cat?.parentId?.let { catMap[it] }
            val catName = if (parent != null) "${parent.name} · ${cat.name}" else cat?.name ?: "未分类"
            val nextPeriod = InstallmentCalculator.nextPeriodNumber(plan)
            val nextTotal = nextPeriod?.let { InstallmentCalculator.periodTotalCents(plan, it) } ?: 0L
            val planCurrency = accMap[plan.accountId]?.currencyCode ?: CurrencyConverter.DEFAULT_CURRENCY
            InstallmentPlanDisplay(
                plan = plan,
                accountName = accMap[plan.accountId]?.name ?: "未知账户",
                categoryName = catName,
                nextPeriodNumber = nextPeriod,
                nextPeriodTotalCents = nextTotal,
                remainingPeriods = InstallmentCalculator.remainingPeriods(plan),
                remainingPrincipalCents = InstallmentCalculator.remainingPrincipalCents(plan),
                remainingTotalWithFeesCents = InstallmentCalculator.remainingTotalWithFeesCents(plan),
                currencyCode = planCurrency
            )
        }
        val activeAccs = accs.filter { !it.isArchived }
            .sortedByDescending { it.type == AccountType.CREDIT_CARD }
        InstallmentsUiState(
            summary = InstallmentCalculator.summarize(plans, accMap, rateMap),
            plans = display,
            activeAccounts = activeAccs,
            expenseCategories = cats.filter { !it.isArchived && it.type == CategoryType.EXPENSE },
            message = msg
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InstallmentsUiState())

    fun clearMessage() {
        messageFlow.value = null
    }

    fun savePlan(
        existing: InstallmentPlan?,
        name: String,
        accountId: Long,
        categoryId: Long,
        totalPrincipalCents: Long,
        totalPeriods: Int,
        feePerPeriodCents: Long,
        startDateIso: String,
        autoPost: Boolean,
        note: String,
        onDone: () -> Unit = {}
    ) {
        val parsedStart = runCatching { LocalDate.parse(startDateIso) }.getOrNull() ?: todayProvider()
        val completed = existing?.completedPeriods ?: 0
        val nextDue = if (completed < totalPeriods) {
            InstallmentCalculator.dueDateForPeriod(parsedStart.toString(), completed + 1).toString()
        } else {
            parsedStart.toString()
        }
        val draftPlan = InstallmentPlan(
            id = existing?.id ?: 0L,
            ledgerId = existing?.ledgerId ?: Transaction.DEFAULT_LEDGER_ID,
            name = name.trim(),
            accountId = accountId,
            categoryId = categoryId,
            totalPrincipalCents = totalPrincipalCents,
            totalPeriods = totalPeriods,
            completedPeriods = completed,
            feePerPeriodCents = feePerPeriodCents.coerceAtLeast(0L),
            startDateIso = parsedStart.toString(),
            nextDueDateIso = nextDue,
            autoPost = autoPost,
            status = existing?.status ?: InstallmentStatus.ACTIVE,
            note = note.trim(),
            createdAtEpochMs = existing?.createdAtEpochMs ?: 0L,
            updatedAtEpochMs = existing?.updatedAtEpochMs ?: 0L
        )
        val err = InstallmentCalculator.validatePlan(draftPlan)
        if (err != null) {
            messageFlow.value = err
            return
        }
        viewModelScope.launch {
            try {
                val targetLedgerId = existing?.ledgerId
                    ?: preferences?.activeLedgerId?.first()
                    ?: Transaction.DEFAULT_LEDGER_ID
                repository.upsertInstallmentPlan(draftPlan.copy(ledgerId = targetLedgerId))
                messageFlow.value = if (existing == null) "已创建分期计划" else "已更新分期计划"
                onDone()
            } catch (e: Exception) {
                messageFlow.value = e.message ?: "保存分期失败"
            }
        }
    }

    fun postNextPeriod(planId: Long) {
        viewModelScope.launch {
            val txId = repository.postNextInstallmentPeriod(planId, System.currentTimeMillis())
            messageFlow.value = if (txId != null) "已入账下一期分期账单" else "该分期已完成或已取消"
        }
    }

    fun settleEarly(planId: Long) {
        viewModelScope.launch {
            val txId = repository.settleInstallmentPlanEarly(planId, System.currentTimeMillis())
            messageFlow.value = if (txId != null) "已按剩余本金提前结清分期" else "该分期已结清"
        }
    }

    fun cancelPlan(planId: Long) {
        viewModelScope.launch {
            repository.cancelInstallmentPlan(planId)
            messageFlow.value = "已取消分期计划"
        }
    }

    fun deletePlan(planId: Long) {
        viewModelScope.launch {
            repository.deleteInstallmentPlan(planId)
            messageFlow.value = "已删除分期计划"
        }
    }

    fun runDueInstallmentsNow() {
        viewModelScope.launch {
            val count = repository.executeDueInstallments(
                today = todayProvider(),
                nowEpochMs = System.currentTimeMillis(),
                zoneId = zoneId
            )
            messageFlow.value = if (count > 0) "已自动入账 $count 期到期分期" else "当前暂无到期分期"
        }
    }
}

// ---------------------------------------------------------------------------
// 13. Security & Reminders ViewModel (F13/F14)
// ---------------------------------------------------------------------------

data class SecurityAndRemindersUiState(
    val dailyReminderEnabled: Boolean = false,
    val dailyReminderHour: Int = 21,
    val dailyReminderMinute: Int = 0,
    val appLockEnabled: Boolean = false,
    val hasPinConfigured: Boolean = false,
    val pinHash: String? = null,
    val biometricUnlockEnabled: Boolean = false,
    val creditCardReminderEnabledCount: Int = 0,
    val creditCardsDueSoonCount: Int = 0,
    val message: String? = null
)

class SecurityAndRemindersViewModel(
    private val repository: SaifuRepository,
    private val preferences: SaifuPreferences,
    private val todayProvider: () -> LocalDate = { LocalDate.now() }
) : ViewModel() {

    private val messageFlow = MutableStateFlow<String?>(null)

    private val reminderFlow = combine(
        preferences.dailyReminderEnabled,
        preferences.dailyReminderHour,
        preferences.dailyReminderMinute
    ) { enabled, hour, minute -> Triple(enabled, hour, minute) }

    private val lockFlow = combine(
        preferences.appLockEnabled,
        preferences.appLockPinHash,
        preferences.biometricUnlockEnabled
    ) { enabled, hash, bio -> Triple(enabled, hash, bio) }

    val uiState: StateFlow<SecurityAndRemindersUiState> = combine(
        reminderFlow,
        lockFlow,
        repository.observeAccounts(includeArchived = false),
        messageFlow
    ) { (remEnabled, remHour, remMin), (lockEnabled, pinHash, bioEnabled), accounts, msg ->
        val today = todayProvider()
        val cards = accounts.filter { it.type == AccountType.CREDIT_CARD }
        val reminderEnabledCount = cards.count { it.reminderEnabled }
        val dueSoonCount = cards.count { CreditCardCalculator.computeStatus(it, today).shouldRemindToday }
        SecurityAndRemindersUiState(
            dailyReminderEnabled = remEnabled,
            dailyReminderHour = remHour,
            dailyReminderMinute = remMin,
            appLockEnabled = lockEnabled,
            hasPinConfigured = !pinHash.isNullOrBlank(),
            pinHash = pinHash,
            biometricUnlockEnabled = bioEnabled,
            creditCardReminderEnabledCount = reminderEnabledCount,
            creditCardsDueSoonCount = dueSoonCount,
            message = msg
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SecurityAndRemindersUiState())

    fun clearMessage() {
        messageFlow.value = null
    }

    fun updateDailyReminder(enabled: Boolean, hour: Int, minute: Int) {
        viewModelScope.launch {
            preferences.setDailyReminder(enabled, hour.coerceIn(0, 23), minute.coerceIn(0, 59))
            messageFlow.value = if (enabled) {
                "已开启每日 %02d:%02d 记账提醒".format(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
            } else {
                "已关闭每日记账提醒"
            }
        }
    }

    fun enableAppLock(pin: String): String? {
        if (!PinSecurityHelper.isValidPinFormat(pin)) {
            return "PIN 密码需为 ${PinSecurityHelper.MIN_PIN_LENGTH}-${PinSecurityHelper.MAX_PIN_LENGTH} 位数字"
        }
        val hash = PinSecurityHelper.hashPin(pin)
        viewModelScope.launch {
            preferences.setAppLock(enabled = true, pinHash = hash)
            messageFlow.value = "已开启应用锁保护"
        }
        return null
    }

    fun changePin(currentPin: String, newPin: String): String? {
        val currentHash = uiState.value.pinHash
        if (!PinSecurityHelper.verifyPin(currentPin, currentHash)) {
            return "当前 PIN 密码不正确"
        }
        if (!PinSecurityHelper.isValidPinFormat(newPin)) {
            return "新 PIN 密码需为 ${PinSecurityHelper.MIN_PIN_LENGTH}-${PinSecurityHelper.MAX_PIN_LENGTH} 位数字"
        }
        val nextHash = PinSecurityHelper.hashPin(newPin)
        viewModelScope.launch {
            preferences.setAppLock(enabled = true, pinHash = nextHash)
            messageFlow.value = "PIN 密码已更新"
        }
        return null
    }

    fun disableAppLock(currentPin: String): String? {
        val currentHash = uiState.value.pinHash
        if (!PinSecurityHelper.verifyPin(currentPin, currentHash)) {
            return "PIN 密码不正确，无法关闭"
        }
        viewModelScope.launch {
            preferences.setAppLock(enabled = false, pinHash = null)
            preferences.setBiometricUnlockEnabled(false)
            messageFlow.value = "已关闭应用锁"
        }
        return null
    }

    fun setBiometricUnlockEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferences.setBiometricUnlockEnabled(enabled)
            messageFlow.value = if (enabled) "已开启生物识别解锁" else "已关闭生物识别解锁"
        }
    }
}
