package com.saifu.android.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts WHERE isArchived = 0 ORDER BY sortOrder ASC, id ASC")
    fun observeActive(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY isArchived ASC, sortOrder ASC, id ASC")
    fun observeAll(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY sortOrder ASC, id ASC")
    suspend fun getAllOnce(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun getById(id: Long): AccountEntity?

    @Query("SELECT COUNT(*) FROM accounts")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: AccountEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<AccountEntity>)

    @Update
    suspend fun update(entity: AccountEntity)

    @Query("UPDATE accounts SET balanceCents = balanceCents + :deltaCents, updatedAtEpochMs = :updatedAt WHERE id = :accountId")
    suspend fun adjustBalance(accountId: Long, deltaCents: Long, updatedAt: Long)

    @Query("UPDATE accounts SET balanceCents = initialBalanceCents, updatedAtEpochMs = :updatedAt")
    suspend fun resetBalancesToInitial(updatedAt: Long)

    @Query("UPDATE accounts SET isArchived = :archived, updatedAtEpochMs = :updatedAt WHERE id = :accountId")
    suspend fun setArchived(accountId: Long, archived: Boolean, updatedAt: Long)

    @Query("DELETE FROM accounts")
    suspend fun deleteAll()
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories WHERE isArchived = 0 ORDER BY type ASC, parentId ASC, sortOrder ASC, id ASC")
    fun observeActive(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY isArchived ASC, type ASC, parentId ASC, sortOrder ASC, id ASC")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY type ASC, parentId ASC, sortOrder ASC, id ASC")
    suspend fun getAllOnce(): List<CategoryEntity>

    @Query("SELECT * FROM categories WHERE id = :id")
    suspend fun getById(id: Long): CategoryEntity?

    @Query("SELECT COUNT(*) FROM categories")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: CategoryEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<CategoryEntity>)

    @Update
    suspend fun update(entity: CategoryEntity)

    @Query("UPDATE categories SET isArchived = :archived, updatedAtEpochMs = :updatedAt WHERE id = :categoryId")
    suspend fun setArchived(categoryId: Long, archived: Boolean, updatedAt: Long)

    @Query("DELETE FROM categories")
    suspend fun deleteAll()
}

@Dao
interface TagDao {
    @Query("SELECT * FROM tags WHERE isArchived = 0 ORDER BY sortOrder ASC, id ASC")
    fun observeActive(): Flow<List<TagEntity>>

    @Query("SELECT * FROM tags ORDER BY isArchived ASC, sortOrder ASC, id ASC")
    fun observeAll(): Flow<List<TagEntity>>

    @Query("SELECT * FROM tags ORDER BY sortOrder ASC, id ASC")
    suspend fun getAllOnce(): List<TagEntity>

    @Query("SELECT COUNT(*) FROM tags")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: TagEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<TagEntity>)

    @Query("UPDATE tags SET isArchived = :archived, updatedAtEpochMs = :updatedAt WHERE id = :tagId")
    suspend fun setArchived(tagId: Long, archived: Boolean, updatedAt: Long)

    @Query("DELETE FROM tags")
    suspend fun deleteAll()
}

@Dao
interface TransactionDao {
    @Query("SELECT * FROM transactions ORDER BY occurredAtEpochMs DESC, id DESC")
    fun observeAll(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE occurredAtEpochMs >= :startMs AND occurredAtEpochMs < :endExclusiveMs ORDER BY occurredAtEpochMs DESC, id DESC")
    fun observeInRange(startMs: Long, endExclusiveMs: Long): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions ORDER BY occurredAtEpochMs DESC, id DESC")
    suspend fun getAllOnce(): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun getById(id: Long): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE relatedTransactionId = :originalTransactionId ORDER BY occurredAtEpochMs ASC, id ASC")
    suspend fun getByRelatedTransactionId(originalTransactionId: Long): List<TransactionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: TransactionEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<TransactionEntity>)

    @Update
    suspend fun update(entity: TransactionEntity)

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM transactions")
    suspend fun deleteAll()
}

@Dao
interface BudgetDao {
    @Query("SELECT * FROM budgets WHERE yearMonth = :yearMonth ORDER BY categoryId ASC")
    fun observeForMonth(yearMonth: String): Flow<List<BudgetEntity>>

    @Query("SELECT * FROM budgets ORDER BY yearMonth ASC, categoryId ASC, id ASC")
    fun observeAll(): Flow<List<BudgetEntity>>

    @Query("SELECT * FROM budgets ORDER BY yearMonth DESC, categoryId ASC")
    suspend fun getAllOnce(): List<BudgetEntity>

    @Query("SELECT * FROM budgets WHERE yearMonth = :yearMonth AND categoryId IS NULL LIMIT 1")
    suspend fun findTotalBudget(yearMonth: String): BudgetEntity?

    @Query("SELECT * FROM budgets WHERE yearMonth = :yearMonth AND categoryId = :categoryId LIMIT 1")
    suspend fun findCategoryBudget(yearMonth: String, categoryId: Long): BudgetEntity?

    @Query(
        "SELECT * FROM budgets WHERE yearMonth < :yearMonth AND categoryId IS NULL " +
            "ORDER BY yearMonth DESC, updatedAtEpochMs DESC, id DESC LIMIT 1"
    )
    suspend fun findLatestTotalBudgetBefore(yearMonth: String): BudgetEntity?

    @Query(
        "SELECT * FROM budgets WHERE yearMonth < :yearMonth AND categoryId = :categoryId " +
            "ORDER BY yearMonth DESC, updatedAtEpochMs DESC, id DESC LIMIT 1"
    )
    suspend fun findLatestCategoryBudgetBefore(yearMonth: String, categoryId: Long): BudgetEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: BudgetEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<BudgetEntity>)

    @Query("DELETE FROM budgets WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM budgets WHERE yearMonth = :yearMonth AND categoryId IS NULL")
    suspend fun deleteTotalBudget(yearMonth: String)

    @Query("DELETE FROM budgets WHERE yearMonth = :yearMonth AND categoryId = :categoryId")
    suspend fun deleteCategoryBudget(yearMonth: String, categoryId: Long)

    @Query("DELETE FROM budgets")
    suspend fun deleteAll()
}

@Dao
interface RecurringRuleDao {
    @Query("SELECT * FROM recurring_rules ORDER BY isEnabled DESC, nextRunDateIso ASC, id ASC")
    fun observeAll(): Flow<List<RecurringRuleEntity>>

    @Query("SELECT * FROM recurring_rules ORDER BY id ASC")
    suspend fun getAllOnce(): List<RecurringRuleEntity>

    @Query("SELECT * FROM recurring_rules WHERE isEnabled = 1 ORDER BY nextRunDateIso ASC, id ASC")
    suspend fun getEnabledOnce(): List<RecurringRuleEntity>

    @Query("SELECT * FROM recurring_rules WHERE id = :id")
    suspend fun getById(id: Long): RecurringRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: RecurringRuleEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<RecurringRuleEntity>)

    @Query("UPDATE recurring_rules SET isEnabled = :enabled, updatedAtEpochMs = :updatedAt WHERE id = :ruleId")
    suspend fun setEnabled(ruleId: Long, enabled: Boolean, updatedAt: Long)

    @Query("DELETE FROM recurring_rules WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM recurring_rules")
    suspend fun deleteAll()
}

@Dao
interface InstallmentPlanDao {
    @Query("SELECT * FROM installment_plans ORDER BY CASE status WHEN 'ACTIVE' THEN 0 WHEN 'COMPLETED' THEN 1 ELSE 2 END, nextDueDateIso ASC, id ASC")
    fun observeAll(): Flow<List<InstallmentPlanEntity>>

    @Query("SELECT * FROM installment_plans ORDER BY id ASC")
    suspend fun getAllOnce(): List<InstallmentPlanEntity>

    @Query("SELECT * FROM installment_plans WHERE status = 'ACTIVE' AND autoPost = 1 ORDER BY nextDueDateIso ASC, id ASC")
    suspend fun getAutoPostActiveOnce(): List<InstallmentPlanEntity>

    @Query("SELECT * FROM installment_plans WHERE id = :id")
    suspend fun getById(id: Long): InstallmentPlanEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: InstallmentPlanEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<InstallmentPlanEntity>)

    @Query("DELETE FROM installment_plans WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM installment_plans")
    suspend fun deleteAll()
}

@Dao
interface LedgerDao {
    @Query("SELECT * FROM ledgers WHERE isArchived = 0 ORDER BY isDefault DESC, sortOrder ASC, id ASC")
    fun observeActive(): Flow<List<LedgerEntity>>

    @Query("SELECT * FROM ledgers ORDER BY isArchived ASC, isDefault DESC, sortOrder ASC, id ASC")
    fun observeAll(): Flow<List<LedgerEntity>>

    @Query("SELECT * FROM ledgers ORDER BY isDefault DESC, sortOrder ASC, id ASC")
    suspend fun getAllOnce(): List<LedgerEntity>

    @Query("SELECT COUNT(*) FROM ledgers")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: LedgerEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<LedgerEntity>)

    @Query("UPDATE ledgers SET isArchived = :archived, updatedAtEpochMs = :updatedAt WHERE id = :ledgerId")
    suspend fun setArchived(ledgerId: Long, archived: Boolean, updatedAt: Long)

    @Query("DELETE FROM ledgers")
    suspend fun deleteAll()
}

@Dao
interface CurrencyRateDao {
    @Query("SELECT * FROM currency_rates ORDER BY CASE currencyCode WHEN 'CNY' THEN 0 WHEN 'USD' THEN 1 WHEN 'HKD' THEN 2 WHEN 'JPY' THEN 3 WHEN 'EUR' THEN 4 ELSE 5 END, currencyCode ASC")
    fun observeAll(): Flow<List<CurrencyRateEntity>>

    @Query("SELECT * FROM currency_rates ORDER BY currencyCode ASC")
    suspend fun getAllOnce(): List<CurrencyRateEntity>

    @Query("SELECT COUNT(*) FROM currency_rates")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CurrencyRateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<CurrencyRateEntity>)

    @Query("DELETE FROM currency_rates")
    suspend fun deleteAll()
}

@Dao
interface SyncTombstoneDao {
    @Query("SELECT * FROM sync_tombstones")
    suspend fun getAllOnce(): List<SyncTombstoneEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SyncTombstoneEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<SyncTombstoneEntity>)

    @Query("DELETE FROM sync_tombstones")
    suspend fun deleteAll()
}
