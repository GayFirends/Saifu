package com.saifu.android.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AccountEntity::class,
        CategoryEntity::class,
        TagEntity::class,
        TransactionEntity::class,
        BudgetEntity::class,
        RecurringRuleEntity::class,
        InstallmentPlanEntity::class,
        LedgerEntity::class,
        CurrencyRateEntity::class,
        SyncTombstoneEntity::class,
        SavingsGoalEntity::class,
        SavingsContributionEntity::class,
        LedgerMemberEntity::class
    ],
    version = 6,
    exportSchema = false
)
abstract class SaifuDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun categoryDao(): CategoryDao
    abstract fun tagDao(): TagDao
    abstract fun transactionDao(): TransactionDao
    abstract fun budgetDao(): BudgetDao
    abstract fun recurringRuleDao(): RecurringRuleDao
    abstract fun installmentPlanDao(): InstallmentPlanDao
    abstract fun ledgerDao(): LedgerDao
    abstract fun currencyRateDao(): CurrencyRateDao
    abstract fun syncTombstoneDao(): SyncTombstoneDao
    abstract fun savingsGoalDao(): SavingsGoalDao
    abstract fun savingsContributionDao(): SavingsContributionDao
    abstract fun ledgerMemberDao(): LedgerMemberDao

    companion object {
        private const val DB_NAME = "saifu_ledger.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Extend accounts table with credit card fields
                db.execSQL("ALTER TABLE accounts ADD COLUMN creditLimitCents INTEGER")
                db.execSQL("ALTER TABLE accounts ADD COLUMN billingDay INTEGER")
                db.execSQL("ALTER TABLE accounts ADD COLUMN repaymentDay INTEGER")
                db.execSQL("ALTER TABLE accounts ADD COLUMN reminderEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE accounts ADD COLUMN reminderDaysBefore INTEGER NOT NULL DEFAULT 3")

                // 2. Extend transactions table with tags, attachments, reimbursement, refund, recurring & installment links
                db.execSQL("ALTER TABLE transactions ADD COLUMN tagIdsCsv TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE transactions ADD COLUMN attachmentPathsJson TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE transactions ADD COLUMN reimbursementStatus TEXT NOT NULL DEFAULT 'NONE'")
                db.execSQL("ALTER TABLE transactions ADD COLUMN reimbursedAtEpochMs INTEGER")
                db.execSQL("ALTER TABLE transactions ADD COLUMN reimbursedAccountId INTEGER")
                db.execSQL("ALTER TABLE transactions ADD COLUMN relatedTransactionId INTEGER")
                db.execSQL("ALTER TABLE transactions ADD COLUMN recurringRuleId INTEGER")
                db.execSQL("ALTER TABLE transactions ADD COLUMN installmentPlanId INTEGER")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_transactions_relatedTransactionId ON transactions(relatedTransactionId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_transactions_reimbursementStatus ON transactions(reimbursementStatus)")

                // 3. Create tags table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS tags (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        colorHex TEXT NOT NULL,
                        isArchived INTEGER NOT NULL,
                        sortOrder INTEGER NOT NULL
                    )
                    """.trimIndent()
                )

                // 4. Create recurring_rules table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS recurring_rules (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        ledgerId INTEGER NOT NULL,
                        name TEXT NOT NULL,
                        type TEXT NOT NULL,
                        amountCents INTEGER NOT NULL,
                        categoryId INTEGER,
                        accountId INTEGER NOT NULL,
                        toAccountId INTEGER,
                        note TEXT NOT NULL,
                        tagIdsCsv TEXT NOT NULL,
                        frequency TEXT NOT NULL,
                        interval INTEGER NOT NULL,
                        dayOfMonth INTEGER,
                        dayOfWeek INTEGER,
                        startDateIso TEXT NOT NULL,
                        endDateIso TEXT,
                        nextRunDateIso TEXT NOT NULL,
                        lastRunDateIso TEXT,
                        isEnabled INTEGER NOT NULL,
                        createdAtEpochMs INTEGER NOT NULL,
                        updatedAtEpochMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )

                // 5. Create installment_plans table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS installment_plans (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        ledgerId INTEGER NOT NULL,
                        name TEXT NOT NULL,
                        accountId INTEGER NOT NULL,
                        categoryId INTEGER NOT NULL,
                        totalPrincipalCents INTEGER NOT NULL,
                        totalPeriods INTEGER NOT NULL,
                        completedPeriods INTEGER NOT NULL,
                        feePerPeriodCents INTEGER NOT NULL,
                        startDateIso TEXT NOT NULL,
                        nextDueDateIso TEXT NOT NULL,
                        autoPost INTEGER NOT NULL,
                        status TEXT NOT NULL,
                        note TEXT NOT NULL,
                        createdAtEpochMs INTEGER NOT NULL,
                        updatedAtEpochMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transactions ADD COLUMN externalId TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_transactions_ledgerId ON transactions(ledgerId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_transactions_externalId ON transactions(externalId)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS ledgers (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        iconKey TEXT NOT NULL,
                        colorHex TEXT NOT NULL,
                        baseCurrencyCode TEXT NOT NULL,
                        isDefault INTEGER NOT NULL,
                        isArchived INTEGER NOT NULL,
                        sortOrder INTEGER NOT NULL,
                        createdAtEpochMs INTEGER NOT NULL,
                        updatedAtEpochMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO ledgers (id, name, iconKey, colorHex, baseCurrencyCode, isDefault, isArchived, sortOrder, createdAtEpochMs, updatedAtEpochMs)
                    VALUES (1, '日常账本', 'wallet', '#0F766E', 'CNY', 1, 0, 1, 0, 0)
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS currency_rates (
                        currencyCode TEXT PRIMARY KEY NOT NULL,
                        displayName TEXT NOT NULL,
                        symbol TEXT NOT NULL,
                        rateToCny REAL NOT NULL,
                        updatedAtEpochMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE categories ADD COLUMN updatedAtEpochMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tags ADD COLUMN updatedAtEpochMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS sync_tombstones (
                        entityType TEXT NOT NULL,
                        entityKey TEXT NOT NULL,
                        deletedAtEpochMs INTEGER NOT NULL,
                        PRIMARY KEY(entityType, entityKey)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE ledgers ADD COLUMN isShared INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE ledgers ADD COLUMN sharedRoomCode TEXT")

                db.execSQL("ALTER TABLE transactions ADD COLUMN paidByMemberId INTEGER")
                db.execSQL("ALTER TABLE transactions ADD COLUMN splitMethod TEXT")
                db.execSQL("ALTER TABLE transactions ADD COLUMN splitsJson TEXT NOT NULL DEFAULT '[]'")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS savings_goals (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        ledgerId INTEGER NOT NULL,
                        name TEXT NOT NULL,
                        iconKey TEXT NOT NULL,
                        colorHex TEXT NOT NULL,
                        targetAmountCents INTEGER NOT NULL,
                        savedAmountCents INTEGER NOT NULL,
                        currencyCode TEXT NOT NULL,
                        linkedAccountId INTEGER,
                        targetDateIso TEXT,
                        monthlyPlanCents INTEGER NOT NULL,
                        status TEXT NOT NULL,
                        note TEXT NOT NULL,
                        createdAtEpochMs INTEGER NOT NULL,
                        updatedAtEpochMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_savings_goals_ledgerId ON savings_goals(ledgerId)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS savings_contributions (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        goalId INTEGER NOT NULL,
                        amountCents INTEGER NOT NULL,
                        occurredAtEpochMs INTEGER NOT NULL,
                        note TEXT NOT NULL,
                        createdAtEpochMs INTEGER NOT NULL,
                        updatedAtEpochMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_savings_contributions_goalId ON savings_contributions(goalId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_savings_contributions_occurredAtEpochMs ON savings_contributions(occurredAtEpochMs)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS ledger_members (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        ledgerId INTEGER NOT NULL,
                        name TEXT NOT NULL,
                        avatarColorHex TEXT NOT NULL,
                        isOwner INTEGER NOT NULL,
                        isArchived INTEGER NOT NULL,
                        createdAtEpochMs INTEGER NOT NULL,
                        updatedAtEpochMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_ledger_members_ledgerId ON ledger_members(ledgerId)")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sync_tombstones ADD COLUMN ledgerId INTEGER")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_budgets_ledgerId_yearMonth_categoryId ON budgets(ledgerId, yearMonth, categoryId)")
            }
        }

        fun create(context: Context): SaifuDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                SaifuDatabase::class.java,
                DB_NAME
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                .build()
        }
    }
}
