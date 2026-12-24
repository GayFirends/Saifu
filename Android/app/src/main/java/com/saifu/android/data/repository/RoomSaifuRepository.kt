package com.saifu.android.data.repository

import androidx.room.withTransaction
import com.saifu.android.data.local.SaifuDatabase
import com.saifu.android.data.local.toDomain
import com.saifu.android.data.local.toEntity
import com.saifu.domain.model.Account
import com.saifu.domain.model.BackupSnapshot
import com.saifu.domain.model.Budget
import com.saifu.domain.model.Category
import com.saifu.domain.model.CurrencyRate
import com.saifu.domain.model.InstallmentPlan
import com.saifu.domain.model.InstallmentStatus
import com.saifu.domain.model.Ledger
import com.saifu.domain.model.LedgerMember
import com.saifu.domain.model.RecurringRule
import com.saifu.domain.model.ReimbursementStatus
import com.saifu.domain.model.SavingsContribution
import com.saifu.domain.model.SavingsGoal
import com.saifu.domain.model.SavingsGoalStatus
import com.saifu.domain.model.SyncEntityType
import com.saifu.domain.model.SyncTombstone
import com.saifu.domain.model.Tag
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionType
import com.saifu.domain.repository.SaifuRepository
import com.saifu.domain.seed.DefaultSeedData
import com.saifu.domain.usecase.BalanceDeltaCalculator
import com.saifu.domain.usecase.InstallmentCalculator
import com.saifu.domain.usecase.RecurringScheduleCalculator
import com.saifu.domain.usecase.SavingsGoalCalculator
import com.saifu.domain.usecase.SnapshotMerger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.ZoneId

class RoomSaifuRepository(
    private val db: SaifuDatabase
) : SaifuRepository {

    private val accountDao = db.accountDao()
    private val categoryDao = db.categoryDao()
    private val tagDao = db.tagDao()
    private val transactionDao = db.transactionDao()
    private val budgetDao = db.budgetDao()
    private val recurringRuleDao = db.recurringRuleDao()
    private val installmentPlanDao = db.installmentPlanDao()
    private val ledgerDao = db.ledgerDao()
    private val currencyRateDao = db.currencyRateDao()
    private val syncTombstoneDao = db.syncTombstoneDao()
    private val savingsGoalDao = db.savingsGoalDao()
    private val savingsContributionDao = db.savingsContributionDao()
    private val ledgerMemberDao = db.ledgerMemberDao()

    override fun observeAccounts(includeArchived: Boolean): Flow<List<Account>> {
        val flow = if (includeArchived) accountDao.observeAll() else accountDao.observeActive()
        return flow.map { list -> list.map { it.toDomain() } }
    }

    override fun observeCategories(includeArchived: Boolean): Flow<List<Category>> {
        val flow = if (includeArchived) categoryDao.observeAll() else categoryDao.observeActive()
        return flow.map { list -> list.map { it.toDomain() } }
    }

    override fun observeTags(includeArchived: Boolean): Flow<List<Tag>> {
        val flow = if (includeArchived) tagDao.observeAll() else tagDao.observeActive()
        return flow.map { list -> list.map { it.toDomain() } }
    }

    override fun observeLedgers(includeArchived: Boolean): Flow<List<Ledger>> {
        val flow = if (includeArchived) ledgerDao.observeAll() else ledgerDao.observeActive()
        return flow.map { list -> list.map { it.toDomain() } }
    }

    override fun observeCurrencyRates(): Flow<List<CurrencyRate>> {
        return currencyRateDao.observeAll().map { list -> list.map { it.toDomain() } }
    }

    override fun observeSavingsGoals(includeArchived: Boolean): Flow<List<SavingsGoal>> {
        val flow = if (includeArchived) savingsGoalDao.observeAll() else savingsGoalDao.observeActive()
        return flow.map { list -> list.map { it.toDomain() } }
    }

    override fun observeSavingsContributions(): Flow<List<SavingsContribution>> {
        return savingsContributionDao.observeAll().map { list -> list.map { it.toDomain() } }
    }

    override fun observeLedgerMembers(
        ledgerId: Long?,
        includeArchived: Boolean
    ): Flow<List<LedgerMember>> {
        val flow = when {
            ledgerId != null && includeArchived -> ledgerMemberDao.observeAllForLedger(ledgerId)
            ledgerId != null -> ledgerMemberDao.observeActiveForLedger(ledgerId)
            includeArchived -> ledgerMemberDao.observeAll()
            else -> ledgerMemberDao.observeActive()
        }
        return flow.map { list -> list.map { it.toDomain() } }
    }

    override fun observeAllTransactions(): Flow<List<Transaction>> {
        return transactionDao.observeAll().map { list -> list.map { it.toDomain() } }
    }

    override fun observeTransactionsInRange(
        startEpochMs: Long,
        endExclusiveEpochMs: Long
    ): Flow<List<Transaction>> {
        return transactionDao.observeInRange(startEpochMs, endExclusiveEpochMs)
            .map { list -> list.map { it.toDomain() } }
    }

    private suspend fun loadCurrencyContext(): Pair<Map<Long, Account>, Map<String, CurrencyRate>> {
        val accountsById = accountDao.getAllOnce().map { it.toDomain() }.associateBy { it.id }
        val rates = currencyRateDao.getAllOnce().map { it.toDomain() }.associateBy { it.currencyCode.uppercase() }
        return accountsById to rates
    }

    override fun observeBudgetsForMonth(yearMonth: String, ledgerId: Long): Flow<List<Budget>> {
        return budgetDao.observeForMonth(ledgerId, yearMonth).map { list -> list.map { it.toDomain() } }
    }

    override fun observeAllBudgets(): Flow<List<Budget>> {
        return budgetDao.observeAll().map { list -> list.map { it.toDomain() } }
    }

    override fun observeRecurringRules(): Flow<List<RecurringRule>> {
        return recurringRuleDao.observeAll().map { list -> list.map { it.toDomain() } }
    }

    override fun observeInstallmentPlans(): Flow<List<InstallmentPlan>> {
        return installmentPlanDao.observeAll().map { list -> list.map { it.toDomain() } }
    }

    override suspend fun getTransactionById(id: Long): Transaction? =
        transactionDao.getById(id)?.toDomain()

    override suspend fun getAccountById(id: Long): Account? =
        accountDao.getById(id)?.toDomain()

    override suspend fun getCategoryById(id: Long): Category? =
        categoryDao.getById(id)?.toDomain()

    override suspend fun getLinkedRefunds(originalTransactionId: Long): List<Transaction> =
        transactionDao.getByRelatedTransactionId(originalTransactionId).map { it.toDomain() }

    override suspend fun addTransaction(transaction: Transaction): Long {
        val err = BalanceDeltaCalculator.validateTransaction(transaction)
        require(err == null) { err ?: "无效账单" }
        val now = System.currentTimeMillis()
        val prepared = transaction.copy(
            createdAtEpochMs = if (transaction.createdAtEpochMs == 0L) now else transaction.createdAtEpochMs,
            updatedAtEpochMs = now
        )
        return db.withTransaction {
            val (accountsById, rates) = loadCurrencyContext()
            val insertedId = transactionDao.insert(prepared.toEntity())
            for ((accountId, delta) in BalanceDeltaCalculator.deltasForInsert(prepared, accountsById, rates)) {
                accountDao.adjustBalance(accountId, delta, now)
            }
            insertedId
        }
    }

    override suspend fun updateTransaction(transaction: Transaction) {
        val err = BalanceDeltaCalculator.validateTransaction(transaction)
        require(err == null) { err ?: "无效账单" }
        val now = System.currentTimeMillis()
        db.withTransaction {
            val existing = transactionDao.getById(transaction.id)?.toDomain()
                ?: throw IllegalArgumentException("账单不存在: ${transaction.id}")
            if (transaction.type == TransactionType.REFUND && transaction.relatedTransactionId != null) {
                val orig = transactionDao.getById(transaction.relatedTransactionId!!)?.toDomain()
                    ?: throw IllegalArgumentException("原支出账单不存在")
                val siblings = transactionDao.getByRelatedTransactionId(orig.id).map { it.toDomain() }
                val offsetErr = BalanceDeltaCalculator.validateRefundOffset(
                    originalExpense = orig,
                    existingOffsets = siblings,
                    newOffsetAmountCents = transaction.amountCents,
                    excludeOffsetId = transaction.id
                )
                require(offsetErr == null) { offsetErr ?: "退款金额无效" }
            }
            val (accountsById, rates) = loadCurrencyContext()
            val updated = transaction.copy(
                createdAtEpochMs = existing.createdAtEpochMs,
                updatedAtEpochMs = now
            )
            val deltas = BalanceDeltaCalculator.deltasForUpdate(existing, updated, accountsById, rates)
            transactionDao.update(updated.toEntity())
            for ((accountId, delta) in deltas) {
                accountDao.adjustBalance(accountId, delta, now)
            }
            // If an expense's category changed, propagate to linked refunds so category offset stays aligned
            if (existing.type == TransactionType.EXPENSE && updated.type == TransactionType.EXPENSE && existing.categoryId != updated.categoryId) {
                val linked = transactionDao.getByRelatedTransactionId(updated.id)
                for (child in linked) {
                    transactionDao.update(child.copy(categoryId = updated.categoryId, updatedAtEpochMs = now))
                }
            }
        }
    }

    override suspend fun deleteTransaction(transactionId: Long) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val existing = transactionDao.getById(transactionId)?.toDomain() ?: return@withTransaction
            val (accountsById, rates) = loadCurrencyContext()

            // 1. If deleting an expense, cascade-delete any linked refunds/reimbursements and revert their balances
            if (existing.type == TransactionType.EXPENSE) {
                val linked = transactionDao.getByRelatedTransactionId(transactionId).map { it.toDomain() }
                for (child in linked) {
                    transactionDao.deleteById(child.id)
                    syncTombstoneDao.upsert(
                        SyncTombstone(SyncEntityType.TRANSACTION, child.id.toString(), now, child.ledgerId).toEntity()
                    )
                    for ((accountId, delta) in BalanceDeltaCalculator.deltasForDelete(child, accountsById, rates)) {
                        accountDao.adjustBalance(accountId, delta, now)
                    }
                }
            }

            // 2. Delete the target transaction and revert its balance deltas
            val deltas = BalanceDeltaCalculator.deltasForDelete(existing, accountsById, rates)
            transactionDao.deleteById(transactionId)
            syncTombstoneDao.upsert(
                SyncTombstone(SyncEntityType.TRANSACTION, transactionId.toString(), now, existing.ledgerId).toEntity()
            )
            for ((accountId, delta) in deltas) {
                accountDao.adjustBalance(accountId, delta, now)
            }

            // 3. If deleting a reimbursement inflow, revert original expense status back to PENDING
            if (existing.isReimbursementInflow && existing.relatedTransactionId != null) {
                val orig = transactionDao.getById(existing.relatedTransactionId!!)?.toDomain()
                if (orig != null && orig.reimbursementStatus == ReimbursementStatus.REIMBURSED) {
                    val remainingReimbInflows = transactionDao
                        .getByRelatedTransactionId(orig.id)
                        .map { it.toDomain() }
                        .any { it.isReimbursementInflow }
                    if (!remainingReimbInflows) {
                        transactionDao.update(
                            orig.copy(
                                reimbursementStatus = ReimbursementStatus.PENDING,
                                reimbursedAtEpochMs = null,
                                reimbursedAccountId = null,
                                updatedAtEpochMs = now
                            ).toEntity()
                        )
                    }
                }
            }
        }
    }

    override suspend fun addRefundForExpense(
        originalTransactionId: Long,
        amountCents: Long,
        accountId: Long,
        occurredAtEpochMs: Long,
        note: String
    ): Long {
        val now = System.currentTimeMillis()
        return db.withTransaction {
            val original = transactionDao.getById(originalTransactionId)?.toDomain()
                ?: throw IllegalArgumentException("原支出账单不存在")
            val existingOffsets = transactionDao.getByRelatedTransactionId(originalTransactionId).map { it.toDomain() }
            val err = BalanceDeltaCalculator.validateRefundOffset(
                originalExpense = original,
                existingOffsets = existingOffsets,
                newOffsetAmountCents = amountCents
            )
            require(err == null) { err ?: "退款校验失败" }

            val refundNote = note.trim().ifEmpty {
                if (original.note.isNotBlank()) "退款：${original.note}" else "关联退款"
            }
            val (accountsById, rates) = loadCurrencyContext()
            val refundTx = Transaction(
                ledgerId = original.ledgerId,
                type = TransactionType.REFUND,
                amountCents = amountCents,
                currencyCode = original.currencyCode,
                categoryId = original.categoryId,
                accountId = accountId,
                occurredAtEpochMs = occurredAtEpochMs,
                note = refundNote,
                tagIds = original.tagIds,
                reimbursementStatus = ReimbursementStatus.NONE,
                relatedTransactionId = original.id,
                createdAtEpochMs = now,
                updatedAtEpochMs = now
            )
            val id = transactionDao.insert(refundTx.toEntity())
            for ((accId, delta) in BalanceDeltaCalculator.deltasForInsert(refundTx, accountsById, rates)) {
                accountDao.adjustBalance(accId, delta, now)
            }
            id
        }
    }

    override suspend fun markExpenseReimbursed(
        originalTransactionId: Long,
        targetAccountId: Long,
        reimbursedAmountCents: Long,
        occurredAtEpochMs: Long,
        note: String
    ): Long {
        val now = System.currentTimeMillis()
        return db.withTransaction {
            val original = transactionDao.getById(originalTransactionId)?.toDomain()
                ?: throw IllegalArgumentException("原支出账单不存在")
            val existingOffsets = transactionDao.getByRelatedTransactionId(originalTransactionId).map { it.toDomain() }
            val err = BalanceDeltaCalculator.validateRefundOffset(
                originalExpense = original,
                existingOffsets = existingOffsets,
                newOffsetAmountCents = reimbursedAmountCents
            )
            require(err == null) { err ?: "报销金额校验失败" }

            val updatedOriginal = original.copy(
                reimbursementStatus = ReimbursementStatus.REIMBURSED,
                reimbursedAtEpochMs = occurredAtEpochMs,
                reimbursedAccountId = targetAccountId,
                updatedAtEpochMs = now
            )
            transactionDao.update(updatedOriginal.toEntity())

            val (accountsById, rates) = loadCurrencyContext()
            val inflowNote = note.trim().ifEmpty {
                if (original.note.isNotBlank()) "报销入账：${original.note}" else "报销入账"
            }
            val inflowTx = Transaction(
                ledgerId = original.ledgerId,
                type = TransactionType.REFUND,
                amountCents = reimbursedAmountCents,
                currencyCode = original.currencyCode,
                categoryId = original.categoryId,
                accountId = targetAccountId,
                occurredAtEpochMs = occurredAtEpochMs,
                note = inflowNote,
                tagIds = original.tagIds,
                reimbursementStatus = ReimbursementStatus.REIMBURSED,
                reimbursedAtEpochMs = occurredAtEpochMs,
                reimbursedAccountId = targetAccountId,
                relatedTransactionId = original.id,
                createdAtEpochMs = now,
                updatedAtEpochMs = now
            )
            val inflowId = transactionDao.insert(inflowTx.toEntity())
            for ((accId, delta) in BalanceDeltaCalculator.deltasForInsert(inflowTx, accountsById, rates)) {
                accountDao.adjustBalance(accId, delta, now)
            }
            inflowId
        }
    }

    override suspend fun upsertAccount(account: Account): Long {
        val now = System.currentTimeMillis()
        val prepared = account.copy(
            createdAtEpochMs = if (account.createdAtEpochMs == 0L) now else account.createdAtEpochMs,
            updatedAtEpochMs = now
        )
        return accountDao.insert(prepared.toEntity())
    }

    override suspend fun setAccountArchived(accountId: Long, archived: Boolean) {
        accountDao.setArchived(accountId, archived, System.currentTimeMillis())
    }

    override suspend fun upsertCategory(category: Category): Long {
        val now = System.currentTimeMillis()
        return categoryDao.insert(category.copy(updatedAtEpochMs = now).toEntity())
    }

    override suspend fun setCategoryArchived(categoryId: Long, archived: Boolean) {
        categoryDao.setArchived(categoryId, archived, System.currentTimeMillis())
    }

    override suspend fun upsertTag(tag: Tag): Long {
        val now = System.currentTimeMillis()
        return tagDao.insert(tag.copy(updatedAtEpochMs = now).toEntity())
    }

    override suspend fun setTagArchived(tagId: Long, archived: Boolean) {
        tagDao.setArchived(tagId, archived, System.currentTimeMillis())
    }

    override suspend fun upsertBudget(budget: Budget): Long {
        require(budget.limitCents > 0L) { "预算金额必须大于 0" }
        val now = System.currentTimeMillis()
        return db.withTransaction {
            val existing = if (budget.categoryId == null) {
                budgetDao.findTotalBudget(budget.ledgerId, budget.yearMonth)
            } else {
                budgetDao.findCategoryBudget(budget.ledgerId, budget.yearMonth, budget.categoryId!!)
            }
            val entity = budget.copy(
                id = existing?.id ?: budget.id,
                updatedAtEpochMs = now
            ).toEntity()
            budgetDao.insert(entity)
        }
    }

    override suspend fun deleteBudget(budgetId: Long) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val target = budgetDao.getAllOnce().firstOrNull { it.id == budgetId }
            budgetDao.deleteById(budgetId)
            if (target != null) {
                syncTombstoneDao.upsert(
                    SyncTombstone(
                        SyncEntityType.BUDGET,
                        SnapshotMerger.budgetSemanticKey(target.ledgerId, target.yearMonth, target.categoryId),
                        now,
                        target.ledgerId
                    ).toEntity()
                )
            }
        }
    }

    override suspend fun clearBudgetForPeriod(yearMonth: String, categoryId: Long?, ledgerId: Long) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val earlier = if (categoryId == null) {
                budgetDao.findLatestTotalBudgetBefore(ledgerId, yearMonth)
            } else {
                budgetDao.findLatestCategoryBudgetBefore(ledgerId, yearMonth, categoryId)
            }
            val existing = if (categoryId == null) {
                budgetDao.findTotalBudget(ledgerId, yearMonth)
            } else {
                budgetDao.findCategoryBudget(ledgerId, yearMonth, categoryId)
            }
            if (earlier != null && earlier.limitCents > 0L) {
                val tombstone = Budget(
                    id = existing?.id ?: 0L,
                    ledgerId = ledgerId,
                    yearMonth = yearMonth,
                    categoryId = categoryId,
                    limitCents = 0L,
                    updatedAtEpochMs = now
                ).toEntity()
                budgetDao.insert(tombstone)
            } else {
                if (categoryId == null) {
                    budgetDao.deleteTotalBudget(ledgerId, yearMonth)
                } else {
                    budgetDao.deleteCategoryBudget(ledgerId, yearMonth, categoryId)
                }
                if (existing != null) {
                    syncTombstoneDao.upsert(
                        SyncTombstone(
                            SyncEntityType.BUDGET,
                            SnapshotMerger.budgetSemanticKey(ledgerId, yearMonth, categoryId),
                            now,
                            ledgerId
                        ).toEntity()
                    )
                }
            }
        }
    }

    override suspend fun resetBudgetOverride(yearMonth: String, categoryId: Long?, ledgerId: Long) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val existing = if (categoryId == null) {
                budgetDao.findTotalBudget(ledgerId, yearMonth)
            } else {
                budgetDao.findCategoryBudget(ledgerId, yearMonth, categoryId)
            }
            if (categoryId == null) {
                budgetDao.deleteTotalBudget(ledgerId, yearMonth)
            } else {
                budgetDao.deleteCategoryBudget(ledgerId, yearMonth, categoryId)
            }
            if (existing != null) {
                syncTombstoneDao.upsert(
                    SyncTombstone(
                        SyncEntityType.BUDGET,
                        SnapshotMerger.budgetSemanticKey(existing.ledgerId, yearMonth, categoryId),
                        now,
                        existing.ledgerId
                    ).toEntity()
                )
            }
        }
    }

    override suspend fun upsertRecurringRule(rule: RecurringRule): Long {
        val err = RecurringScheduleCalculator.validateRule(rule)
        require(err == null) { err ?: "周期规则无效" }
        val now = System.currentTimeMillis()
        val prepared = rule.copy(
            createdAtEpochMs = if (rule.createdAtEpochMs == 0L) now else rule.createdAtEpochMs,
            updatedAtEpochMs = now
        )
        return recurringRuleDao.insert(prepared.toEntity())
    }

    override suspend fun setRecurringRuleEnabled(ruleId: Long, enabled: Boolean) {
        recurringRuleDao.setEnabled(ruleId, enabled, System.currentTimeMillis())
    }

    override suspend fun deleteRecurringRule(ruleId: Long) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val existing = recurringRuleDao.getById(ruleId)
            recurringRuleDao.deleteById(ruleId)
            syncTombstoneDao.upsert(
                SyncTombstone(SyncEntityType.RECURRING_RULE, ruleId.toString(), now, existing?.ledgerId).toEntity()
            )
        }
    }

    override suspend fun executeRecurringRuleNow(
        ruleId: Long,
        today: LocalDate,
        nowEpochMs: Long,
        zoneId: ZoneId
    ): Long? {
        return db.withTransaction {
            val rule = recurringRuleDao.getById(ruleId)?.toDomain() ?: return@withTransaction null
            val (accountsById, rates) = loadCurrencyContext()
            val currencyCode = accountsById[rule.accountId]?.currencyCode ?: "CNY"
            val tx = Transaction(
                ledgerId = rule.ledgerId,
                type = rule.type,
                amountCents = rule.amountCents,
                currencyCode = currencyCode,
                categoryId = if (rule.type == TransactionType.TRANSFER) null else rule.categoryId,
                accountId = rule.accountId,
                toAccountId = if (rule.type == TransactionType.TRANSFER) rule.toAccountId else null,
                occurredAtEpochMs = nowEpochMs,
                note = rule.note.ifBlank { "[周期] ${rule.name}" },
                tagIds = rule.tagIds,
                recurringRuleId = rule.id,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs
            )
            val txId = transactionDao.insert(tx.toEntity())
            for ((accId, delta) in BalanceDeltaCalculator.deltasForInsert(tx, accountsById, rates)) {
                accountDao.adjustBalance(accId, delta, nowEpochMs)
            }
            val nextDate = RecurringScheduleCalculator.nextOccurrenceAfter(rule, today)
            recurringRuleDao.insert(
                rule.copy(
                    lastRunDateIso = today.toString(),
                    nextRunDateIso = nextDate?.toString() ?: rule.nextRunDateIso,
                    isEnabled = if (nextDate == null) false else rule.isEnabled,
                    updatedAtEpochMs = nowEpochMs
                ).toEntity()
            )
            txId
        }
    }

    override suspend fun executeDueRecurringRules(
        today: LocalDate,
        nowEpochMs: Long,
        zoneId: ZoneId
    ): Int {
        val candidates = recurringRuleDao.getEnabledOnce().map { it.toDomain() }
        var totalPosted = 0
        for (candidate in candidates) {
            db.withTransaction {
                val fresh = recurringRuleDao.getById(candidate.id)?.toDomain() ?: return@withTransaction
                val batch = RecurringScheduleCalculator.computeDueBatch(fresh, today)
                if (batch.dueDates.isEmpty() && !batch.shouldDisable) return@withTransaction

                val (accountsById, rates) = loadCurrencyContext()
                val currencyCode = accountsById[fresh.accountId]?.currencyCode ?: "CNY"
                for (dueDate in batch.dueDates) {
                    val occurredMs = dueDate.atTime(9, 0).atZone(zoneId).toInstant().toEpochMilli()
                    val tx = Transaction(
                        ledgerId = fresh.ledgerId,
                        type = fresh.type,
                        amountCents = fresh.amountCents,
                        currencyCode = currencyCode,
                        categoryId = if (fresh.type == TransactionType.TRANSFER) null else fresh.categoryId,
                        accountId = fresh.accountId,
                        toAccountId = if (fresh.type == TransactionType.TRANSFER) fresh.toAccountId else null,
                        occurredAtEpochMs = occurredMs,
                        note = fresh.note.ifBlank { "[周期] ${fresh.name}" },
                        tagIds = fresh.tagIds,
                        recurringRuleId = fresh.id,
                        createdAtEpochMs = nowEpochMs,
                        updatedAtEpochMs = nowEpochMs
                    )
                    transactionDao.insert(tx.toEntity())
                    for ((accId, delta) in BalanceDeltaCalculator.deltasForInsert(tx, accountsById, rates)) {
                        accountDao.adjustBalance(accId, delta, nowEpochMs)
                    }
                    totalPosted++
                }
                recurringRuleDao.insert(
                    fresh.copy(
                        lastRunDateIso = batch.dueDates.lastOrNull()?.toString() ?: fresh.lastRunDateIso,
                        nextRunDateIso = batch.nextRunDateAfterBatch?.toString() ?: fresh.nextRunDateIso,
                        isEnabled = if (batch.shouldDisable) false else fresh.isEnabled,
                        updatedAtEpochMs = nowEpochMs
                    ).toEntity()
                )
            }
        }
        return totalPosted
    }

    override suspend fun upsertInstallmentPlan(plan: InstallmentPlan): Long {
        val err = InstallmentCalculator.validatePlan(plan)
        require(err == null) { err ?: "分期计划无效" }
        val now = System.currentTimeMillis()
        val prepared = plan.copy(
            createdAtEpochMs = if (plan.createdAtEpochMs == 0L) now else plan.createdAtEpochMs,
            updatedAtEpochMs = now
        )
        return installmentPlanDao.insert(prepared.toEntity())
    }

    override suspend fun deleteInstallmentPlan(planId: Long) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val existing = installmentPlanDao.getById(planId)
            installmentPlanDao.deleteById(planId)
            syncTombstoneDao.upsert(
                SyncTombstone(SyncEntityType.INSTALLMENT_PLAN, planId.toString(), now, existing?.ledgerId).toEntity()
            )
        }
    }

    override suspend fun cancelInstallmentPlan(planId: Long) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val existing = installmentPlanDao.getById(planId)?.toDomain() ?: return@withTransaction
            installmentPlanDao.insert(
                existing.copy(status = InstallmentStatus.CANCELLED, updatedAtEpochMs = now).toEntity()
            )
        }
    }

    override suspend fun postNextInstallmentPeriod(
        planId: Long,
        occurredAtEpochMs: Long
    ): Long? {
        val now = System.currentTimeMillis()
        return db.withTransaction {
            val plan = installmentPlanDao.getById(planId)?.toDomain() ?: return@withTransaction null
            val periodNo = InstallmentCalculator.nextPeriodNumber(plan) ?: return@withTransaction null
            val periodAmount = InstallmentCalculator.periodTotalCents(plan, periodNo)
            val (accountsById, rates) = loadCurrencyContext()
            val currencyCode = accountsById[plan.accountId]?.currencyCode ?: "CNY"
            val tx = Transaction(
                ledgerId = plan.ledgerId,
                type = TransactionType.EXPENSE,
                amountCents = periodAmount,
                currencyCode = currencyCode,
                categoryId = plan.categoryId,
                accountId = plan.accountId,
                occurredAtEpochMs = occurredAtEpochMs,
                note = "${plan.name} (第 $periodNo/${plan.totalPeriods} 期)",
                installmentPlanId = plan.id,
                createdAtEpochMs = now,
                updatedAtEpochMs = now
            )
            val txId = transactionDao.insert(tx.toEntity())
            for ((accId, delta) in BalanceDeltaCalculator.deltasForInsert(tx, accountsById, rates)) {
                accountDao.adjustBalance(accId, delta, now)
            }
            val newCompleted = periodNo
            val isFinished = newCompleted >= plan.totalPeriods
            val nextDue = if (isFinished) {
                plan.nextDueDateIso
            } else {
                InstallmentCalculator.dueDateForPeriod(plan.startDateIso, newCompleted + 1).toString()
            }
            installmentPlanDao.insert(
                plan.copy(
                    completedPeriods = newCompleted,
                    nextDueDateIso = nextDue,
                    status = if (isFinished) InstallmentStatus.COMPLETED else InstallmentStatus.ACTIVE,
                    updatedAtEpochMs = now
                ).toEntity()
            )
            txId
        }
    }

    override suspend fun settleInstallmentPlanEarly(
        planId: Long,
        occurredAtEpochMs: Long
    ): Long? {
        val now = System.currentTimeMillis()
        return db.withTransaction {
            val plan = installmentPlanDao.getById(planId)?.toDomain() ?: return@withTransaction null
            if (plan.status != InstallmentStatus.ACTIVE) return@withTransaction null
            val remainingPrincipal = InstallmentCalculator.remainingPrincipalCents(plan)
            if (remainingPrincipal <= 0L) return@withTransaction null
            val (accountsById, rates) = loadCurrencyContext()
            val currencyCode = accountsById[plan.accountId]?.currencyCode ?: "CNY"
            val tx = Transaction(
                ledgerId = plan.ledgerId,
                type = TransactionType.EXPENSE,
                amountCents = remainingPrincipal,
                currencyCode = currencyCode,
                categoryId = plan.categoryId,
                accountId = plan.accountId,
                occurredAtEpochMs = occurredAtEpochMs,
                note = "${plan.name} (提前结清剩余 ${InstallmentCalculator.remainingPeriods(plan)} 期)",
                installmentPlanId = plan.id,
                createdAtEpochMs = now,
                updatedAtEpochMs = now
            )
            val txId = transactionDao.insert(tx.toEntity())
            for ((accId, delta) in BalanceDeltaCalculator.deltasForInsert(tx, accountsById, rates)) {
                accountDao.adjustBalance(accId, delta, now)
            }
            installmentPlanDao.insert(
                plan.copy(
                    completedPeriods = plan.totalPeriods,
                    status = InstallmentStatus.COMPLETED,
                    updatedAtEpochMs = now
                ).toEntity()
            )
            txId
        }
    }

    override suspend fun executeDueInstallments(
        today: LocalDate,
        nowEpochMs: Long,
        zoneId: ZoneId
    ): Int {
        val activePlans = installmentPlanDao.getAutoPostActiveOnce().map { it.toDomain() }
        var postedCount = 0
        for (candidate in activePlans) {
            db.withTransaction {
                var plan = installmentPlanDao.getById(candidate.id)?.toDomain() ?: return@withTransaction
                val (accountsById, rates) = loadCurrencyContext()
                val currencyCode = accountsById[plan.accountId]?.currencyCode ?: "CNY"
                var guard = 0
                while (plan.status == InstallmentStatus.ACTIVE && plan.autoPost && guard < 24) {
                    val periodNo = InstallmentCalculator.nextPeriodNumber(plan) ?: break
                    val dueDate = runCatching { LocalDate.parse(plan.nextDueDateIso) }.getOrNull() ?: break
                    if (dueDate.isAfter(today)) break

                    val occurredMs = dueDate.atTime(9, 30).atZone(zoneId).toInstant().toEpochMilli()
                    val amount = InstallmentCalculator.periodTotalCents(plan, periodNo)
                    val tx = Transaction(
                        ledgerId = plan.ledgerId,
                        type = TransactionType.EXPENSE,
                        amountCents = amount,
                        currencyCode = currencyCode,
                        categoryId = plan.categoryId,
                        accountId = plan.accountId,
                        occurredAtEpochMs = occurredMs,
                        note = "${plan.name} (第 $periodNo/${plan.totalPeriods} 期)",
                        installmentPlanId = plan.id,
                        createdAtEpochMs = nowEpochMs,
                        updatedAtEpochMs = nowEpochMs
                    )
                    transactionDao.insert(tx.toEntity())
                    for ((accId, delta) in BalanceDeltaCalculator.deltasForInsert(tx, accountsById, rates)) {
                        accountDao.adjustBalance(accId, delta, nowEpochMs)
                    }
                    val isFinished = periodNo >= plan.totalPeriods
                    val nextDue = if (isFinished) {
                        plan.nextDueDateIso
                    } else {
                        InstallmentCalculator.dueDateForPeriod(plan.startDateIso, periodNo + 1).toString()
                    }
                    plan = plan.copy(
                        completedPeriods = periodNo,
                        nextDueDateIso = nextDue,
                        status = if (isFinished) InstallmentStatus.COMPLETED else InstallmentStatus.ACTIVE,
                        updatedAtEpochMs = nowEpochMs
                    )
                    installmentPlanDao.insert(plan.toEntity())
                    postedCount++
                    guard++
                }
            }
        }
        return postedCount
    }

    override suspend fun createBackupSnapshot(nowEpochMs: Long): BackupSnapshot {
        return db.withTransaction {
            BackupSnapshot(
                schemaVersion = BackupSnapshot.CURRENT_SCHEMA_VERSION,
                appName = "Saifu",
                exportedAtEpochMs = nowEpochMs,
                accounts = accountDao.getAllOnce().map { it.toDomain() },
                categories = categoryDao.getAllOnce().map { it.toDomain() },
                budgets = budgetDao.getAllOnce().map { it.toDomain() },
                transactions = transactionDao.getAllOnce().map { it.toDomain() },
                tags = tagDao.getAllOnce().map { it.toDomain() },
                recurringRules = recurringRuleDao.getAllOnce().map { it.toDomain() },
                installmentPlans = installmentPlanDao.getAllOnce().map { it.toDomain() },
                ledgers = ledgerDao.getAllOnce().map { it.toDomain() },
                currencyRates = currencyRateDao.getAllOnce().map { it.toDomain() },
                tombstones = syncTombstoneDao.getAllOnce().mapNotNull { it.toDomain() },
                savingsGoals = savingsGoalDao.getAllOnce().map { it.toDomain() },
                savingsContributions = savingsContributionDao.getAllOnce().map { it.toDomain() },
                ledgerMembers = ledgerMemberDao.getAllOnce().map { it.toDomain() }
            )
        }
    }

    override suspend fun restoreBackupSnapshot(snapshot: BackupSnapshot) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            transactionDao.deleteAll()
            budgetDao.deleteAll()
            installmentPlanDao.deleteAll()
            recurringRuleDao.deleteAll()
            savingsContributionDao.deleteAll()
            savingsGoalDao.deleteAll()
            ledgerMemberDao.deleteAll()
            tagDao.deleteAll()
            categoryDao.deleteAll()
            accountDao.deleteAll()
            ledgerDao.deleteAll()
            currencyRateDao.deleteAll()
            syncTombstoneDao.deleteAll()

            val ledgersToRestore = snapshot.ledgers.ifEmpty { DefaultSeedData.defaultLedgers(now) }
            ledgerDao.insertAll(ledgersToRestore.map { it.toEntity() })

            val ratesToRestore = snapshot.currencyRates.ifEmpty { DefaultSeedData.defaultCurrencyRates(now) }
            currencyRateDao.insertAll(ratesToRestore.map { it.toEntity() })

            accountDao.insertAll(snapshot.accounts.map { it.toEntity() })
            categoryDao.insertAll(snapshot.categories.map { it.toEntity() })
            if (snapshot.tags.isNotEmpty()) {
                tagDao.insertAll(snapshot.tags.map { it.toEntity() })
            }
            budgetDao.insertAll(snapshot.budgets.map { it.toEntity() })
            if (snapshot.recurringRules.isNotEmpty()) {
                recurringRuleDao.insertAll(snapshot.recurringRules.map { it.toEntity() })
            }
            if (snapshot.installmentPlans.isNotEmpty()) {
                installmentPlanDao.insertAll(snapshot.installmentPlans.map { it.toEntity() })
            }
            if (snapshot.savingsGoals.isNotEmpty()) {
                savingsGoalDao.insertAll(snapshot.savingsGoals.map { it.toEntity() })
            }
            if (snapshot.savingsContributions.isNotEmpty()) {
                savingsContributionDao.insertAll(snapshot.savingsContributions.map { it.toEntity() })
            }
            if (snapshot.ledgerMembers.isNotEmpty()) {
                ledgerMemberDao.insertAll(snapshot.ledgerMembers.map { it.toEntity() })
            }
            transactionDao.insertAll(snapshot.transactions.map { it.toEntity() })
            if (snapshot.tombstones.isNotEmpty()) {
                syncTombstoneDao.upsertAll(snapshot.tombstones.map { it.toEntity() })
            }
        }
    }

    override suspend fun ensureDefaultSeedData(nowEpochMs: Long) {
        db.withTransaction {
            if (ledgerDao.count() == 0) {
                ledgerDao.insertAll(DefaultSeedData.defaultLedgers(nowEpochMs).map { it.toEntity() })
            }
            if (currencyRateDao.count() == 0) {
                currencyRateDao.insertAll(DefaultSeedData.defaultCurrencyRates(nowEpochMs).map { it.toEntity() })
            }
            if (accountDao.count() == 0) {
                accountDao.insertAll(DefaultSeedData.defaultAccounts(nowEpochMs).map { it.toEntity() })
            }
            if (categoryDao.count() == 0) {
                categoryDao.insertAll(DefaultSeedData.defaultCategories().map { it.toEntity() })
            }
            if (tagDao.count() == 0) {
                tagDao.insertAll(DefaultSeedData.defaultTags().map { it.toEntity() })
            }
        }
    }

    override suspend fun loadDemoData(nowEpochMs: Long) {
        db.withTransaction {
            transactionDao.deleteAll()
            budgetDao.deleteAll()
            installmentPlanDao.deleteAll()
            recurringRuleDao.deleteAll()
            savingsContributionDao.deleteAll()
            savingsGoalDao.deleteAll()
            ledgerMemberDao.deleteAll()
            tagDao.deleteAll()
            categoryDao.deleteAll()
            accountDao.deleteAll()
            ledgerDao.deleteAll()
            currencyRateDao.deleteAll()
            syncTombstoneDao.deleteAll()

            ledgerDao.insertAll(DefaultSeedData.defaultLedgers(nowEpochMs).map { it.toEntity() })
            val defaultRates = DefaultSeedData.defaultCurrencyRates(nowEpochMs)
            currencyRateDao.insertAll(defaultRates.map { it.toEntity() })

            val seedAccounts = DefaultSeedData.defaultAccounts(nowEpochMs).map { acc ->
                when (acc.id) {
                    1L -> acc.copy(balanceCents = 80_000L, initialBalanceCents = 80_000L)
                    2L -> acc.copy(balanceCents = 150_000L, initialBalanceCents = 150_000L)
                    3L -> acc.copy(balanceCents = 1_200_000L, initialBalanceCents = 1_200_000L)
                    4L -> acc.copy(balanceCents = 30_000L, initialBalanceCents = 30_000L)
                    else -> acc
                }
            }
            accountDao.insertAll(seedAccounts.map { it.toEntity() })
            categoryDao.insertAll(DefaultSeedData.defaultCategories().map { it.toEntity() })
            tagDao.insertAll(DefaultSeedData.defaultTags().map { it.toEntity() })

            val accMap = seedAccounts.associateBy { it.id }
            val rateMap = defaultRates.associateBy { it.currencyCode.uppercase() }
            val demoTxs = DefaultSeedData.demoTransactions(nowEpochMs)
            for (tx in demoTxs) {
                transactionDao.insert(tx.toEntity())
                for ((accountId, delta) in BalanceDeltaCalculator.deltasForInsert(tx, accMap, rateMap)) {
                    accountDao.adjustBalance(accountId, delta, nowEpochMs)
                }
            }
            budgetDao.insertAll(DefaultSeedData.demoBudgets(nowEpochMs).map { it.toEntity() })
            recurringRuleDao.insertAll(DefaultSeedData.demoRecurringRules(nowEpochMs).map { it.toEntity() })
            installmentPlanDao.insertAll(DefaultSeedData.demoInstallmentPlans(nowEpochMs).map { it.toEntity() })
            savingsGoalDao.insertAll(DefaultSeedData.demoSavingsGoals(nowEpochMs).map { it.toEntity() })
        }
    }

    override suspend fun clearAllTransactionsAndBudgets() {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val tombstones = mutableListOf<SyncTombstone>()
            for (tx in transactionDao.getAllOnce()) {
                tombstones.add(SyncTombstone(SyncEntityType.TRANSACTION, tx.id.toString(), now, tx.ledgerId))
            }
            for (b in budgetDao.getAllOnce()) {
                tombstones.add(
                    SyncTombstone(
                        SyncEntityType.BUDGET,
                        SnapshotMerger.budgetSemanticKey(b.ledgerId, b.yearMonth, b.categoryId),
                        now,
                        b.ledgerId
                    )
                )
            }
            for (p in installmentPlanDao.getAllOnce()) {
                tombstones.add(SyncTombstone(SyncEntityType.INSTALLMENT_PLAN, p.id.toString(), now, p.ledgerId))
            }
            for (r in recurringRuleDao.getAllOnce()) {
                tombstones.add(SyncTombstone(SyncEntityType.RECURRING_RULE, r.id.toString(), now, r.ledgerId))
            }
            val goals = savingsGoalDao.getAllOnce()
            val goalLedgerMap = goals.associate { it.id to it.ledgerId }
            for (c in savingsContributionDao.getAllOnce()) {
                tombstones.add(
                    SyncTombstone(SyncEntityType.SAVINGS_CONTRIBUTION, c.id.toString(), now, goalLedgerMap[c.goalId])
                )
            }
            for (g in goals) {
                tombstones.add(SyncTombstone(SyncEntityType.SAVINGS_GOAL, g.id.toString(), now, g.ledgerId))
            }
            if (tombstones.isNotEmpty()) {
                syncTombstoneDao.upsertAll(tombstones.map { it.toEntity() })
            }

            transactionDao.deleteAll()
            budgetDao.deleteAll()
            installmentPlanDao.deleteAll()
            recurringRuleDao.deleteAll()
            savingsContributionDao.deleteAll()
            savingsGoalDao.deleteAll()
            accountDao.resetBalancesToInitial(now)
        }
    }

    override suspend fun upsertLedger(ledger: Ledger): Long {
        val now = System.currentTimeMillis()
        val prepared = ledger.copy(
            name = ledger.name.trim(),
            baseCurrencyCode = ledger.baseCurrencyCode.uppercase(),
            sharedRoomCode = if (ledger.isShared) {
                ledger.sharedRoomCode?.trim()?.takeIf { it.isNotEmpty() }
            } else {
                null
            },
            createdAtEpochMs = if (ledger.createdAtEpochMs == 0L) now else ledger.createdAtEpochMs,
            updatedAtEpochMs = now
        )
        return ledgerDao.insert(prepared.toEntity())
    }

    override suspend fun setLedgerArchived(ledgerId: Long, archived: Boolean) {
        if (ledgerId == Transaction.DEFAULT_LEDGER_ID && archived) return
        ledgerDao.setArchived(ledgerId, archived, System.currentTimeMillis())
    }

    override suspend fun upsertCurrencyRate(rate: CurrencyRate) {
        val now = System.currentTimeMillis()
        currencyRateDao.upsert(
            rate.copy(
                currencyCode = rate.currencyCode.uppercase(),
                updatedAtEpochMs = now
            ).toEntity()
        )
    }

    override suspend fun resetDefaultCurrencyRates(nowEpochMs: Long) {
        db.withTransaction {
            currencyRateDao.deleteAll()
            currencyRateDao.insertAll(DefaultSeedData.defaultCurrencyRates(nowEpochMs).map { it.toEntity() })
        }
    }

    override suspend fun importTransactionsBatch(transactions: List<Transaction>): Int {
        if (transactions.isEmpty()) return 0
        val now = System.currentTimeMillis()
        var importedCount = 0
        db.withTransaction {
            val (accountsById, rates) = loadCurrencyContext()
            val existingExtIds = transactionDao.getAllOnce()
                .mapNotNull { it.externalId?.takeIf { id -> id.isNotBlank() } }
                .toMutableSet()
            for (tx in transactions) {
                if (BalanceDeltaCalculator.validateTransaction(tx) != null) continue
                val extId = tx.externalId?.takeIf { it.isNotBlank() }
                if (extId != null && extId in existingExtIds) continue
                val prepared = tx.copy(
                    id = 0L,
                    createdAtEpochMs = if (tx.createdAtEpochMs == 0L) now else tx.createdAtEpochMs,
                    updatedAtEpochMs = now
                )
                transactionDao.insert(prepared.toEntity())
                for ((accId, delta) in BalanceDeltaCalculator.deltasForInsert(prepared, accountsById, rates)) {
                    accountDao.adjustBalance(accId, delta, now)
                }
                if (extId != null) existingExtIds.add(extId)
                importedCount++
            }
        }
        return importedCount
    }

    override suspend fun upsertSavingsGoal(goal: SavingsGoal): Long {
        val err = SavingsGoalCalculator.validateGoal(goal)
        require(err == null) { err ?: "存钱目标无效" }
        val now = System.currentTimeMillis()
        val prepared = goal.copy(
            name = goal.name.trim(),
            currencyCode = goal.currencyCode.trim().uppercase(),
            targetDateIso = goal.targetDateIso?.trim()?.takeIf { it.isNotEmpty() },
            createdAtEpochMs = if (goal.createdAtEpochMs == 0L) now else goal.createdAtEpochMs,
            updatedAtEpochMs = now
        )
        return savingsGoalDao.insert(prepared.toEntity())
    }

    override suspend fun deleteSavingsGoal(goalId: Long) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val goal = savingsGoalDao.getById(goalId)
            val contributions = savingsContributionDao.getByGoalId(goalId)
            for (c in contributions) {
                syncTombstoneDao.upsert(
                    SyncTombstone(SyncEntityType.SAVINGS_CONTRIBUTION, c.id.toString(), now, goal?.ledgerId).toEntity()
                )
            }
            savingsContributionDao.deleteByGoalId(goalId)
            savingsGoalDao.deleteById(goalId)
            syncTombstoneDao.upsert(
                SyncTombstone(SyncEntityType.SAVINGS_GOAL, goalId.toString(), now, goal?.ledgerId).toEntity()
            )
        }
    }

    override suspend fun addSavingsContribution(contribution: SavingsContribution): Long {
        require(contribution.amountCents != 0L) { "存入/取出金额不能为 0" }
        val now = System.currentTimeMillis()
        return db.withTransaction {
            val goal = savingsGoalDao.getById(contribution.goalId)?.toDomain()
                ?: throw IllegalArgumentException("存钱目标不存在")
            val prepared = contribution.copy(
                occurredAtEpochMs = if (contribution.occurredAtEpochMs == 0L) now else contribution.occurredAtEpochMs,
                createdAtEpochMs = if (contribution.createdAtEpochMs == 0L) now else contribution.createdAtEpochMs,
                updatedAtEpochMs = now
            )
            val id = savingsContributionDao.insert(prepared.toEntity())
            if (goal.linkedAccountId == null) {
                val newSaved = (goal.savedAmountCents + prepared.amountCents).coerceAtLeast(0L)
                val newStatus = when {
                    goal.status == SavingsGoalStatus.ARCHIVED -> SavingsGoalStatus.ARCHIVED
                    newSaved >= goal.targetAmountCents -> SavingsGoalStatus.COMPLETED
                    else -> SavingsGoalStatus.ACTIVE
                }
                savingsGoalDao.insert(
                    goal.copy(
                        savedAmountCents = newSaved,
                        status = newStatus,
                        updatedAtEpochMs = now
                    ).toEntity()
                )
            }
            id
        }
    }

    override suspend fun deleteSavingsContribution(contributionId: Long) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val existing = savingsContributionDao.getById(contributionId)?.toDomain() ?: return@withTransaction
            val goal = savingsGoalDao.getById(existing.goalId)?.toDomain()
            savingsContributionDao.deleteById(contributionId)
            syncTombstoneDao.upsert(
                SyncTombstone(SyncEntityType.SAVINGS_CONTRIBUTION, contributionId.toString(), now, goal?.ledgerId).toEntity()
            )
            if (goal != null && goal.linkedAccountId == null) {
                val newSaved = (goal.savedAmountCents - existing.amountCents).coerceAtLeast(0L)
                val newStatus = when {
                    goal.status == SavingsGoalStatus.ARCHIVED -> SavingsGoalStatus.ARCHIVED
                    newSaved >= goal.targetAmountCents -> SavingsGoalStatus.COMPLETED
                    else -> SavingsGoalStatus.ACTIVE
                }
                savingsGoalDao.insert(
                    goal.copy(
                        savedAmountCents = newSaved,
                        status = newStatus,
                        updatedAtEpochMs = now
                    ).toEntity()
                )
            }
        }
    }

    override suspend fun upsertLedgerMember(member: LedgerMember): Long {
        require(member.name.trim().isNotEmpty()) { "成员名称不能为空" }
        val now = System.currentTimeMillis()
        val prepared = member.copy(
            name = member.name.trim(),
            createdAtEpochMs = if (member.createdAtEpochMs == 0L) now else member.createdAtEpochMs,
            updatedAtEpochMs = now
        )
        return ledgerMemberDao.insert(prepared.toEntity())
    }

    override suspend fun archiveLedgerMember(memberId: Long, archived: Boolean) {
        ledgerMemberDao.setArchived(memberId, archived, System.currentTimeMillis())
    }

    override suspend fun deleteLedgerMember(memberId: Long) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val existing = ledgerMemberDao.getById(memberId)
            ledgerMemberDao.deleteById(memberId)
            syncTombstoneDao.upsert(
                SyncTombstone(SyncEntityType.LEDGER_MEMBER, memberId.toString(), now, existing?.ledgerId).toEntity()
            )
        }
    }

    override suspend fun upsertCurrencyRatesBatch(rates: List<CurrencyRate>) {
        if (rates.isEmpty()) return
        val now = System.currentTimeMillis()
        db.withTransaction {
            currencyRateDao.insertAll(
                rates.map { r ->
                    r.copy(
                        currencyCode = r.currencyCode.trim().uppercase(),
                        updatedAtEpochMs = if (r.updatedAtEpochMs == 0L) now else r.updatedAtEpochMs
                    ).toEntity()
                }
            )
        }
    }
}
