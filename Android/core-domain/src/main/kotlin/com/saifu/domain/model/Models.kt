package com.saifu.domain.model

import kotlinx.serialization.Serializable
import java.time.LocalDate

@Serializable
enum class TransactionType {
    EXPENSE,
    INCOME,
    TRANSFER,
    REFUND
}

@Serializable
enum class ReimbursementStatus {
    NONE,
    PENDING,
    REIMBURSED
}

@Serializable
enum class AccountType {
    CASH,
    DEBIT_CARD,
    DIGITAL_WALLET,
    CREDIT_CARD,
    INVESTMENT,
    OTHER
}

@Serializable
enum class CategoryType {
    EXPENSE,
    INCOME
}

@Serializable
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

@Serializable
enum class AppLanguage(val code: String) {
    SYSTEM("system"),
    ZH_CN("zh-CN"),
    EN("en"),
    JA("ja");

    val displayName: String
        get() = when (this) {
            SYSTEM -> "跟随系统"
            ZH_CN -> "简体中文"
            EN -> "English"
            JA -> "日本語"
        }

    companion object {
        fun fromCode(raw: String?): AppLanguage =
            entries.firstOrNull { it.code.equals(raw, ignoreCase = true) || it.name.equals(raw, ignoreCase = true) }
                ?: SYSTEM
    }
}

@Serializable
enum class SavingsGoalStatus {
    ACTIVE,
    COMPLETED,
    ARCHIVED
}

@Serializable
enum class SplitMethod {
    EQUAL,
    PERCENTAGE,
    EXACT
}

@Serializable
enum class RecurrenceFrequency {
    DAILY,
    WEEKLY,
    MONTHLY,
    YEARLY,
    WORKDAYS
}

@Serializable
enum class InstallmentStatus {
    ACTIVE,
    COMPLETED,
    CANCELLED
}

@Serializable
data class Ledger(
    val id: Long = 0L,
    val name: String,
    val iconKey: String = "wallet",
    val colorHex: String = "#0F766E",
    val baseCurrencyCode: String = "CNY",
    val isDefault: Boolean = false,
    val isArchived: Boolean = false,
    val sortOrder: Int = 0,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L,
    // Phase 5: Family / partner shared ledger metadata (defaulted for v1-v4 compatibility)
    val isShared: Boolean = false,
    val sharedRoomCode: String? = null
)

@Serializable
data class CurrencyRate(
    val currencyCode: String,
    val displayName: String,
    val symbol: String,
    val rateToCny: Double, // 1 unit of currencyCode = rateToCny CNY (CNY = 1.0)
    val updatedAtEpochMs: Long = 0L
)

@Serializable
enum class BillImportSource {
    WECHAT,
    ALIPAY,
    APPLE_CARD,
    BANK_CSV,
    BANK_PDF,
    CUSTOM_CSV,
    UNKNOWN;

    val displayName: String
        get() = when (this) {
            WECHAT -> "微信支付"
            ALIPAY -> "支付宝"
            APPLE_CARD -> "Apple Card"
            BANK_CSV -> "银行流水 CSV"
            BANK_PDF -> "银行账单 PDF"
            CUSTOM_CSV -> "自定义 CSV 模板"
            UNKNOWN -> "未知来源"
        }
}

data class ImportedBillItem(
    val externalId: String,
    val source: BillImportSource,
    val occurredAtEpochMs: Long,
    val type: TransactionType,
    val amountCents: Long,
    val counterparty: String,
    val description: String,
    val paymentMethod: String,
    val suggestedCategoryId: Long?,
    val suggestedCategoryName: String,
    val note: String,
    val isDuplicate: Boolean = false,
    val currencyCode: String = "CNY"
)

data class BillParseResult(
    val source: BillImportSource,
    val items: List<ImportedBillItem>,
    val skippedCount: Int,
    val duplicateCount: Int,
    val errorMessage: String? = null
)

@Serializable
data class CustomCsvMappingTemplate(
    val id: String,
    val name: String,
    val headerRowIndex: Int = 0,
    val dateColumnIndex: Int,
    val amountColumnIndex: Int,
    val directionColumnIndex: Int? = null,
    val incomeAmountColumnIndex: Int? = null,
    val counterpartyColumnIndex: Int? = null,
    val descriptionColumnIndex: Int? = null,
    val categoryColumnIndex: Int? = null,
    val noteColumnIndex: Int? = null,
    val currencyColumnIndex: Int? = null,
    val defaultCurrencyCode: String = "CNY",
    val expenseKeywords: List<String> = listOf("支出", "消费", "借", "借方", "Purchase", "Debit", "转出", "扣款"),
    val incomeKeywords: List<String> = listOf("收入", "转入", "贷", "贷方", "Credit", "Refund", "存入", "工资", "利息"),
    val positiveAmountIsExpense: Boolean = false
)

data class CsvTablePreview(
    val headerRowIndex: Int,
    val headers: List<String>,
    val sampleRows: List<List<String>>,
    val totalDataRows: Int
)

data class WebDavConfig(
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val remoteFolder: String = "/Saifu",
    val lastSyncEpochMs: Long? = null,
    val syncAttachments: Boolean = true,
    // Phase 5: End-to-End Encryption (E2EE) passphrase for WebDAV snapshots & shared ledgers
    val e2eeEnabled: Boolean = false,
    val e2eePassphrase: String = ""
) {
    val isConfigured: Boolean
        get() = serverUrl.isNotBlank() && username.isNotBlank() && password.isNotBlank()

    val isE2eeReady: Boolean
        get() = e2eeEnabled && e2eePassphrase.length >= 6
}

@Serializable
data class Account(
    val id: Long = 0L,
    val name: String,
    val type: AccountType,
    val balanceCents: Long = 0L,
    val initialBalanceCents: Long = 0L,
    val currencyCode: String = "CNY",
    val iconKey: String = "wallet",
    val colorHex: String = "#0F766E",
    val includeInNetWorth: Boolean = true,
    val isArchived: Boolean = false,
    val sortOrder: Int = 0,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L,
    // Phase 2: Credit card configuration (optional, defaulted for v1 compatibility)
    val creditLimitCents: Long? = null,
    val billingDay: Int? = null,
    val repaymentDay: Int? = null,
    val reminderEnabled: Boolean = false,
    val reminderDaysBefore: Int = 3
)

@Serializable
data class Category(
    val id: Long = 0L,
    val name: String,
    val type: CategoryType,
    val iconKey: String,
    val colorHex: String,
    val parentId: Long? = null,
    val isSystem: Boolean = false,
    val isArchived: Boolean = false,
    val sortOrder: Int = 0,
    val updatedAtEpochMs: Long = 0L
)

@Serializable
data class Tag(
    val id: Long = 0L,
    val name: String,
    val colorHex: String = "#0F766E",
    val isArchived: Boolean = false,
    val sortOrder: Int = 0,
    val updatedAtEpochMs: Long = 0L
)

@Serializable
data class Transaction(
    val id: Long = 0L,
    val ledgerId: Long = DEFAULT_LEDGER_ID,
    val type: TransactionType,
    val amountCents: Long,
    val currencyCode: String = "CNY",
    val categoryId: Long? = null,
    val accountId: Long,
    val toAccountId: Long? = null,
    val occurredAtEpochMs: Long,
    val note: String = "",
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L,
    // Phase 2 fields (all defaulted for v1 compatibility)
    val tagIds: List<Long> = emptyList(),
    val attachmentPaths: List<String> = emptyList(),
    val reimbursementStatus: ReimbursementStatus = ReimbursementStatus.NONE,
    val reimbursedAtEpochMs: Long? = null,
    val reimbursedAccountId: Long? = null,
    val relatedTransactionId: Long? = null,
    val recurringRuleId: Long? = null,
    val installmentPlanId: Long? = null,
    // Phase 3: External bill deduplication ID (e.g. "wechat:<txNo>" / "alipay:<txNo>")
    val externalId: String? = null,
    // Phase 5: Shared ledger payer & member expense splitting (defaulted for v1-v4 compatibility)
    val paidByMemberId: Long? = null,
    val splitMethod: SplitMethod? = null,
    val splits: List<TransactionSplit> = emptyList()
) {
    val isReimbursementInflow: Boolean
        get() = type == TransactionType.REFUND && reimbursementStatus == ReimbursementStatus.REIMBURSED

    val isPureRefund: Boolean
        get() = type == TransactionType.REFUND && reimbursementStatus != ReimbursementStatus.REIMBURSED

    companion object {
        const val DEFAULT_LEDGER_ID = 1L
    }
}

@Serializable
data class Budget(
    val id: Long = 0L,
    val ledgerId: Long = Transaction.DEFAULT_LEDGER_ID,
    val yearMonth: String, // "YYYY-MM" anchor month of the budget period
    val categoryId: Long? = null, // null = monthly total budget
    val limitCents: Long, // > 0 active budget; 0 = cleared/disabled marker from this period onward
    val updatedAtEpochMs: Long = 0L
)

@Serializable
data class RecurringRule(
    val id: Long = 0L,
    val ledgerId: Long = Transaction.DEFAULT_LEDGER_ID,
    val name: String,
    val type: TransactionType, // EXPENSE, INCOME, TRANSFER
    val amountCents: Long,
    val categoryId: Long? = null,
    val accountId: Long,
    val toAccountId: Long? = null,
    val note: String = "",
    val tagIds: List<Long> = emptyList(),
    val frequency: RecurrenceFrequency = RecurrenceFrequency.MONTHLY,
    val interval: Int = 1,
    val dayOfMonth: Int? = null, // 1..31 for MONTHLY / YEARLY
    val dayOfWeek: Int? = null, // 1 (Mon)..7 (Sun) for WEEKLY
    val startDateIso: String, // "YYYY-MM-DD"
    val endDateIso: String? = null,
    val nextRunDateIso: String, // "YYYY-MM-DD"
    val lastRunDateIso: String? = null,
    val isEnabled: Boolean = true,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
)

@Serializable
data class InstallmentPlan(
    val id: Long = 0L,
    val ledgerId: Long = Transaction.DEFAULT_LEDGER_ID,
    val name: String,
    val accountId: Long,
    val categoryId: Long,
    val totalPrincipalCents: Long,
    val totalPeriods: Int,
    val completedPeriods: Int = 0,
    val feePerPeriodCents: Long = 0L,
    val startDateIso: String, // "YYYY-MM-DD"
    val nextDueDateIso: String, // "YYYY-MM-DD"
    val autoPost: Boolean = true,
    val status: InstallmentStatus = InstallmentStatus.ACTIVE,
    val note: String = "",
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
)

data class BudgetPeriod(
    val periodKey: String, // "YYYY-MM" anchor month
    val startDate: LocalDate,
    val endDateInclusive: LocalDate,
    val startDaySetting: Int // 1..31
) {
    val isCustomCycle: Boolean get() = startDaySetting != 1
}

data class TransactionDetail(
    val transaction: Transaction,
    val category: Category?,
    val parentCategory: Category? = null,
    val account: Account?,
    val toAccount: Account?,
    val tags: List<Tag> = emptyList(),
    val refundedCents: Long = 0L,
    val relatedOriginalTransaction: Transaction? = null
) {
    val categoryDisplayName: String
        get() = when {
            parentCategory != null && category != null -> "${parentCategory.name} · ${category.name}"
            category != null -> category.name
            else -> "未分类"
        }

    val netExpenseCents: Long
        get() = if (transaction.type == TransactionType.EXPENSE) {
            (transaction.amountCents - refundedCents).coerceAtLeast(0L)
        } else {
            transaction.amountCents
        }
}

data class DayTransactionGroup(
    val date: LocalDate,
    val totalExpenseCents: Long,
    val totalIncomeCents: Long,
    val items: List<TransactionDetail>
)

data class DailySummary(
    val date: LocalDate,
    val expenseCents: Long,
    val incomeCents: Long,
    val count: Int
)

data class LedgerSummary(
    val totalExpenseCents: Long,
    val totalIncomeCents: Long,
    val balanceCents: Long,
    val transactionCount: Int,
    val totalRefundOffsetCents: Long = 0L
)

data class NetWorthSummary(
    val totalAssetsCents: Long,
    val totalLiabilitiesCents: Long,
    val netWorthCents: Long
)

data class CreditCardStatus(
    val account: Account,
    val usedCreditCents: Long,
    val availableCreditCents: Long?,
    val utilizationRatio: Float?,
    val nextBillingDate: LocalDate?,
    val nextRepaymentDate: LocalDate?,
    val daysUntilRepayment: Int?,
    val interestFreeDaysToday: Int?,
    val shouldRemindToday: Boolean
)

data class InstallmentSummary(
    val activePlanCount: Int,
    val remainingPrincipalCents: Long,
    val remainingTotalWithFeesCents: Long,
    val nextPeriodTotalCents: Long
)

data class ReimbursementSummary(
    val pendingCount: Int,
    val pendingTotalCents: Long,
    val reimbursedCount: Int,
    val reimbursedTotalCents: Long
)

enum class BudgetAlertLevel {
    NORMAL,
    WARNING,
    EXCEEDED
}

data class BudgetProgress(
    val budget: Budget,
    val category: Category?,
    val spentCents: Long,
    val remainingCents: Long,
    val usageRatio: Float,
    val alertLevel: BudgetAlertLevel,
    val isInherited: Boolean = false,
    val sourceYearMonth: String = budget.yearMonth,
    val inheritedFallbackLimitCents: Long? = null
)

data class CategoryStat(
    val categoryId: Long?,
    val categoryName: String,
    val iconKey: String,
    val colorHex: String,
    val amountCents: Long,
    val percentage: Float,
    val count: Int
)

data class TrendBucket(
    val key: String,
    val label: String,
    val amountCents: Long
)

data class StatisticsReport(
    val totalAmountCents: Long,
    val transactionCount: Int,
    val averageCents: Long,
    val categoryStats: List<CategoryStat>,
    val trendBuckets: List<TrendBucket>
)

@Serializable
enum class ReportPeriodMode {
    MONTHLY,
    QUARTERLY,
    YEARLY,
    CUSTOM
}

data class HeatmapDayCell(
    val dateIso: String,
    val month: Int,
    val dayOfMonth: Int,
    val dayOfWeek: Int, // 1=Mon..7=Sun
    val expenseCents: Long,
    val incomeCents: Long,
    val expenseLevel: Int, // 0..4
    val incomeLevel: Int, // 0..4
    val count: Int
)

data class AnnualHeatmapData(
    val year: Int,
    val cells: List<HeatmapDayCell>,
    val maxDailyExpenseCents: Long,
    val maxDailyIncomeCents: Long,
    val totalExpenseCents: Long,
    val totalIncomeCents: Long,
    val activeDaysCount: Int
)

data class NetWorthPoint(
    val key: String, // "YYYY-MM"
    val label: String,
    val assetsCents: Long,
    val liabilitiesCents: Long,
    val netWorthCents: Long
)

data class SankeyNode(
    val id: String,
    val label: String,
    val column: Int, // 0=left inflow, 1=middle pool, 2=right outflow
    val amountCents: Long,
    val colorHex: String
)

data class SankeyLink(
    val fromId: String,
    val toId: String,
    val amountCents: Long,
    val colorHex: String
)

data class CashFlowSankeyData(
    val totalIncomeCents: Long,
    val totalExpenseCents: Long,
    val netSurplusCents: Long,
    val nodes: List<SankeyNode>,
    val links: List<SankeyLink>
)

data class SearchFilter(
    val query: String = "",
    val type: TransactionType? = null,
    val categoryId: Long? = null,
    val accountId: Long? = null,
    val tagId: Long? = null,
    val reimbursementStatus: ReimbursementStatus? = null
)

@Serializable
enum class SyncEntityType {
    LEDGER,
    ACCOUNT,
    CATEGORY,
    TAG,
    TRANSACTION,
    BUDGET,
    RECURRING_RULE,
    INSTALLMENT_PLAN,
    CURRENCY_RATE,
    SAVINGS_GOAL,
    SAVINGS_CONTRIBUTION,
    LEDGER_MEMBER
}

@Serializable
data class SyncTombstone(
    val entityType: SyncEntityType,
    val entityKey: String,
    val deletedAtEpochMs: Long,
    val ledgerId: Long? = null
)

@Serializable
data class AttachmentManifestItem(
    val sha256: String,
    val fileName: String,
    val sizeBytes: Long = 0L,
    val updatedAtEpochMs: Long = 0L
)

data class SnapshotMergeSummary(
    val addedFromRemoteCount: Int = 0,
    val updatedFromRemoteCount: Int = 0,
    val deletedByTombstoneCount: Int = 0,
    val collisionReassignedCount: Int = 0,
    val requiredUploadAttachmentHashes: Set<String> = emptySet(),
    val requiredDownloadAttachmentHashes: Set<String> = emptySet()
)

data class SnapshotMergeResult(
    val mergedSnapshot: BackupSnapshot,
    val summary: SnapshotMergeSummary
)

@Serializable
enum class QuickCaptureSource {
    WECHAT_NOTIFICATION,
    ALIPAY_NOTIFICATION,
    SHORTCUT_INTENT,
    MANUAL_TEXT,
    VOICE_INPUT,
    OCR_RECEIPT
}

data class QuickParsedTransaction(
    val type: TransactionType,
    val amountCents: Long,
    val suggestedCategoryId: Long?,
    val suggestedCategoryName: String,
    val suggestedAccountId: Long?,
    val suggestedAccountName: String,
    val note: String,
    val source: QuickCaptureSource,
    val sourceLabel: String,
    val dedupKey: String,
    val currencyCode: String = "CNY",
    val suggestedToAccountId: Long? = null,
    val suggestedToAccountName: String = "",
    val suggestedTagIds: List<Long> = emptyList(),
    val suggestedTagNames: List<String> = emptyList(),
    val occurredAtEpochMs: Long? = null,
    val installmentPeriods: Int? = null,
    val installmentFeePerPeriodCents: Long = 0L,
    val merchant: String = "",
    val confidence: Double = 0.85
)

data class ReceiptLineItem(
    val name: String,
    val amountCents: Long
)

data class ReceiptOcrResult(
    val parsed: QuickParsedTransaction,
    val merchant: String,
    val occurredAtEpochMs: Long?,
    val rawText: String,
    val lineItems: List<ReceiptLineItem> = emptyList(),
    val candidateAmountsCents: List<Long> = emptyList(),
    val confidence: Double = 0.8
)

@Serializable
data class PendingAutoCapture(
    val id: String,
    val source: QuickCaptureSource,
    val sourceLabel: String,
    val rawTitle: String,
    val rawText: String,
    val type: TransactionType,
    val amountCents: Long,
    val suggestedCategoryId: Long? = null,
    val suggestedCategoryName: String = "",
    val suggestedAccountId: Long? = null,
    val suggestedAccountName: String = "",
    val note: String = "",
    val capturedAtEpochMs: Long,
    val dedupKey: String,
    val currencyCode: String = "CNY"
)

// MARK: - Phase 5 Models (Savings Goals, Shared Ledgers, Online FX, E2EE Envelope)

@Serializable
data class SavingsGoal(
    val id: Long = 0L,
    val ledgerId: Long = Transaction.DEFAULT_LEDGER_ID,
    val name: String,
    val iconKey: String = "savings",
    val colorHex: String = "#0F766E",
    val targetAmountCents: Long,
    val savedAmountCents: Long = 0L,
    val currencyCode: String = "CNY",
    val linkedAccountId: Long? = null,
    val targetDateIso: String? = null, // "YYYY-MM-DD"
    val monthlyPlanCents: Long = 0L,
    val status: SavingsGoalStatus = SavingsGoalStatus.ACTIVE,
    val note: String = "",
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
)

@Serializable
data class SavingsContribution(
    val id: Long = 0L,
    val goalId: Long,
    val amountCents: Long, // positive = deposit, negative = withdrawal
    val occurredAtEpochMs: Long,
    val note: String = "",
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
)

data class SavingsGoalProgress(
    val goal: SavingsGoal,
    val effectiveSavedCents: Long,
    val remainingCents: Long,
    val progressRatio: Float,
    val estimatedCompletionDateIso: String?,
    val requiredMonthlyCents: Long?,
    val daysRemaining: Int?,
    val isOnTrack: Boolean,
    val isLinkedToAccount: Boolean,
    val linkedAccountName: String? = null
)

data class SavingsGoalsSummary(
    val activeGoalCount: Int,
    val completedGoalCount: Int,
    val totalTargetCents: Long,
    val totalSavedCents: Long,
    val overallProgressRatio: Float,
    val baseCurrencyCode: String = "CNY"
)

@Serializable
data class LedgerMember(
    val id: Long = 0L,
    val ledgerId: Long,
    val name: String,
    val avatarColorHex: String = "#0F766E",
    val isOwner: Boolean = false,
    val isArchived: Boolean = false,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
)

@Serializable
data class TransactionSplit(
    val memberId: Long,
    val amountCents: Long,
    val shareRatio: Double? = null
)

data class MemberBalance(
    val member: LedgerMember,
    val totalPaidCents: Long,
    val totalOwedCents: Long,
    val netBalanceCents: Long // positive = should receive, negative = should pay
)

data class SettlementTransfer(
    val fromMember: LedgerMember,
    val toMember: LedgerMember,
    val amountCents: Long,
    val currencyCode: String
)

data class ExchangeRateRefreshResult(
    val providerName: String,
    val updatedCount: Int,
    val mergedRates: List<CurrencyRate>,
    val refreshedAtEpochMs: Long,
    val sourceDate: String? = null
)

@Serializable
data class EncryptedBackupEnvelope(
    val format: String = FORMAT_V1,
    val kdf: String = KDF_PBKDF2_SHA256,
    val iterations: Int = DEFAULT_ITERATIONS,
    val cipher: String = CIPHER_AES_256_GCM,
    val saltBase64: String,
    val nonceBase64: String,
    val ciphertextBase64: String,
    val tagBase64: String,
    val schemaVersion: Int = BackupSnapshot.CURRENT_SCHEMA_VERSION,
    val encryptedAtEpochMs: Long
) {
    companion object {
        const val FORMAT_V1 = "SAIFU_E2EE_V1"
        const val KDF_PBKDF2_SHA256 = "PBKDF2-HMAC-SHA256"
        const val CIPHER_AES_256_GCM = "AES-256-GCM"
        const val DEFAULT_ITERATIONS = 120_000
    }
}

@Serializable
data class BackupSnapshot(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val appName: String = "Saifu",
    val exportedAtEpochMs: Long,
    val budgetStartDay: Int = 1,
    val accounts: List<Account> = emptyList(),
    val categories: List<Category> = emptyList(),
    val budgets: List<Budget> = emptyList(),
    val transactions: List<Transaction> = emptyList(),
    // Phase 2 collections (defaulted so v1 JSON restores cleanly)
    val tags: List<Tag> = emptyList(),
    val recurringRules: List<RecurringRule> = emptyList(),
    val installmentPlans: List<InstallmentPlan> = emptyList(),
    // Phase 3 collections (defaulted so v1/v2 JSON restores cleanly)
    val ledgers: List<Ledger> = emptyList(),
    val currencyRates: List<CurrencyRate> = emptyList(),
    // Phase 4 collections (defaulted so v1/v2/v3 JSON restores cleanly)
    val tombstones: List<SyncTombstone> = emptyList(),
    val attachments: List<AttachmentManifestItem> = emptyList(),
    // Phase 5 collections (defaulted so v1-v4 JSON restores cleanly)
    val savingsGoals: List<SavingsGoal> = emptyList(),
    val savingsContributions: List<SavingsContribution> = emptyList(),
    val ledgerMembers: List<LedgerMember> = emptyList()
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 5
    }
}
