package com.saifu.domain.repository

import com.saifu.domain.model.Account
import com.saifu.domain.model.BackupSnapshot
import com.saifu.domain.model.Budget
import com.saifu.domain.model.Category
import com.saifu.domain.model.CurrencyRate
import com.saifu.domain.model.InstallmentPlan
import com.saifu.domain.model.Ledger
import com.saifu.domain.model.LedgerMember
import com.saifu.domain.model.RecurringRule
import com.saifu.domain.model.SavingsContribution
import com.saifu.domain.model.SavingsGoal
import com.saifu.domain.model.Tag
import com.saifu.domain.model.Transaction
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.time.ZoneId

interface SaifuRepository {
    fun observeAccounts(includeArchived: Boolean = false): Flow<List<Account>>
    fun observeCategories(includeArchived: Boolean = false): Flow<List<Category>>
    fun observeTags(includeArchived: Boolean = false): Flow<List<Tag>>
    fun observeAllTransactions(): Flow<List<Transaction>>
    fun observeTransactionsInRange(startEpochMs: Long, endExclusiveEpochMs: Long): Flow<List<Transaction>>
    fun observeBudgetsForMonth(
        yearMonth: String,
        ledgerId: Long = Transaction.DEFAULT_LEDGER_ID
    ): Flow<List<Budget>>
    fun observeAllBudgets(): Flow<List<Budget>>
    fun observeRecurringRules(): Flow<List<RecurringRule>>
    fun observeInstallmentPlans(): Flow<List<InstallmentPlan>>
    fun observeLedgers(includeArchived: Boolean = false): Flow<List<Ledger>>
    fun observeCurrencyRates(): Flow<List<CurrencyRate>>
    fun observeSavingsGoals(includeArchived: Boolean = false): Flow<List<SavingsGoal>>
    fun observeSavingsContributions(): Flow<List<SavingsContribution>>
    fun observeLedgerMembers(ledgerId: Long? = null, includeArchived: Boolean = false): Flow<List<LedgerMember>>

    suspend fun getTransactionById(id: Long): Transaction?
    suspend fun getAccountById(id: Long): Account?
    suspend fun getCategoryById(id: Long): Category?
    suspend fun getLinkedRefunds(originalTransactionId: Long): List<Transaction>

    suspend fun addTransaction(transaction: Transaction): Long
    suspend fun updateTransaction(transaction: Transaction)
    suspend fun deleteTransaction(transactionId: Long)

    // Phase 2: Refund & Reimbursement atomic operations
    suspend fun addRefundForExpense(
        originalTransactionId: Long,
        amountCents: Long,
        accountId: Long,
        occurredAtEpochMs: Long,
        note: String
    ): Long

    suspend fun markExpenseReimbursed(
        originalTransactionId: Long,
        targetAccountId: Long,
        reimbursedAmountCents: Long,
        occurredAtEpochMs: Long,
        note: String = ""
    ): Long

    suspend fun upsertAccount(account: Account): Long
    suspend fun setAccountArchived(accountId: Long, archived: Boolean)

    suspend fun upsertCategory(category: Category): Long
    suspend fun setCategoryArchived(categoryId: Long, archived: Boolean)

    // Phase 2: Tags
    suspend fun upsertTag(tag: Tag): Long
    suspend fun setTagArchived(tagId: Long, archived: Boolean)

    suspend fun upsertBudget(budget: Budget): Long
    suspend fun deleteBudget(budgetId: Long)
    suspend fun clearBudgetForPeriod(
        yearMonth: String,
        categoryId: Long?,
        ledgerId: Long = Transaction.DEFAULT_LEDGER_ID
    )
    suspend fun resetBudgetOverride(
        yearMonth: String,
        categoryId: Long?,
        ledgerId: Long = Transaction.DEFAULT_LEDGER_ID
    )

    // Phase 2: Recurring rules
    suspend fun upsertRecurringRule(rule: RecurringRule): Long
    suspend fun setRecurringRuleEnabled(ruleId: Long, enabled: Boolean)
    suspend fun deleteRecurringRule(ruleId: Long)
    suspend fun executeRecurringRuleNow(
        ruleId: Long,
        today: LocalDate = LocalDate.now(),
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long?
    suspend fun executeDueRecurringRules(
        today: LocalDate = LocalDate.now(),
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Int

    // Phase 2: Credit card installments
    suspend fun upsertInstallmentPlan(plan: InstallmentPlan): Long
    suspend fun deleteInstallmentPlan(planId: Long)
    suspend fun cancelInstallmentPlan(planId: Long)
    suspend fun postNextInstallmentPeriod(
        planId: Long,
        occurredAtEpochMs: Long = System.currentTimeMillis()
    ): Long?
    suspend fun settleInstallmentPlanEarly(
        planId: Long,
        occurredAtEpochMs: Long = System.currentTimeMillis()
    ): Long?
    suspend fun executeDueInstallments(
        today: LocalDate = LocalDate.now(),
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Int

    suspend fun createBackupSnapshot(nowEpochMs: Long): BackupSnapshot
    suspend fun restoreBackupSnapshot(snapshot: BackupSnapshot)

    suspend fun ensureDefaultSeedData(nowEpochMs: Long)
    suspend fun loadDemoData(nowEpochMs: Long)
    suspend fun clearAllTransactionsAndBudgets()

    // Phase 3: Multi-ledger, multi-currency & batch bill import
    suspend fun upsertLedger(ledger: Ledger): Long
    suspend fun setLedgerArchived(ledgerId: Long, archived: Boolean)
    suspend fun upsertCurrencyRate(rate: CurrencyRate)
    suspend fun resetDefaultCurrencyRates(nowEpochMs: Long)
    suspend fun importTransactionsBatch(transactions: List<Transaction>): Int

    // Phase 5: Savings goals, shared ledger members & batch FX updates
    suspend fun upsertSavingsGoal(goal: SavingsGoal): Long
    suspend fun deleteSavingsGoal(goalId: Long)
    suspend fun addSavingsContribution(contribution: SavingsContribution): Long
    suspend fun deleteSavingsContribution(contributionId: Long)
    suspend fun upsertLedgerMember(member: LedgerMember): Long
    suspend fun archiveLedgerMember(memberId: Long, archived: Boolean = true)
    suspend fun deleteLedgerMember(memberId: Long)
    suspend fun upsertCurrencyRatesBatch(rates: List<CurrencyRate>)
}
