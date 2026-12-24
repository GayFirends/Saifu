package com.saifu.android.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.saifu.domain.model.Account
import com.saifu.domain.model.AccountType
import com.saifu.domain.model.Budget
import com.saifu.domain.model.Category
import com.saifu.domain.model.CategoryType
import com.saifu.domain.model.CurrencyRate
import com.saifu.domain.model.InstallmentPlan
import com.saifu.domain.model.InstallmentStatus
import com.saifu.domain.model.Ledger
import com.saifu.domain.model.LedgerMember
import com.saifu.domain.model.RecurrenceFrequency
import com.saifu.domain.model.RecurringRule
import com.saifu.domain.model.ReimbursementStatus
import com.saifu.domain.model.SavingsContribution
import com.saifu.domain.model.SavingsGoal
import com.saifu.domain.model.SavingsGoalStatus
import com.saifu.domain.model.SplitMethod
import com.saifu.domain.model.SyncEntityType
import com.saifu.domain.model.SyncTombstone
import com.saifu.domain.model.Tag
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionSplit
import com.saifu.domain.model.TransactionType
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val entityJson = Json { ignoreUnknownKeys = true }

private fun encodeLongList(ids: List<Long>): String =
    ids.distinct().joinToString(",")

private fun decodeLongList(csv: String): List<Long> =
    csv.split(',').mapNotNull { it.trim().toLongOrNull() }.distinct()

private fun encodeStringList(paths: List<String>): String =
    if (paths.isEmpty()) "[]" else entityJson.encodeToString(paths)

private fun decodeStringList(raw: String): List<String> =
    if (raw.isBlank() || raw == "[]") emptyList()
    else runCatching { entityJson.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())

private fun encodeTransactionSplits(splits: List<TransactionSplit>): String =
    if (splits.isEmpty()) "[]" else entityJson.encodeToString(splits)

private fun decodeTransactionSplits(raw: String): List<TransactionSplit> =
    if (raw.isBlank() || raw == "[]") emptyList()
    else runCatching { entityJson.decodeFromString<List<TransactionSplit>>(raw) }.getOrDefault(emptyList())

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val type: String,
    val balanceCents: Long,
    val initialBalanceCents: Long,
    val currencyCode: String,
    val iconKey: String,
    val colorHex: String,
    val includeInNetWorth: Boolean,
    val isArchived: Boolean,
    val sortOrder: Int,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val creditLimitCents: Long? = null,
    val billingDay: Int? = null,
    val repaymentDay: Int? = null,
    val reminderEnabled: Boolean = false,
    val reminderDaysBefore: Int = 3
)

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val type: String,
    val iconKey: String,
    val colorHex: String,
    val parentId: Long?,
    val isSystem: Boolean,
    val isArchived: Boolean,
    val sortOrder: Int,
    val updatedAtEpochMs: Long = 0L
)

@Entity(tableName = "tags")
data class TagEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val colorHex: String,
    val isArchived: Boolean,
    val sortOrder: Int,
    val updatedAtEpochMs: Long = 0L
)

@Entity(
    tableName = "sync_tombstones",
    primaryKeys = ["entityType", "entityKey"]
)
data class SyncTombstoneEntity(
    val entityType: String,
    val entityKey: String,
    val deletedAtEpochMs: Long,
    val ledgerId: Long? = null
)

@Entity(
    tableName = "transactions",
    indices = [
        Index(value = ["occurredAtEpochMs"]),
        Index(value = ["categoryId"]),
        Index(value = ["accountId"]),
        Index(value = ["toAccountId"]),
        Index(value = ["type"]),
        Index(value = ["relatedTransactionId"]),
        Index(value = ["reimbursementStatus"]),
        Index(value = ["ledgerId"]),
        Index(value = ["externalId"])
    ]
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val ledgerId: Long,
    val type: String,
    val amountCents: Long,
    val currencyCode: String,
    val categoryId: Long?,
    val accountId: Long,
    val toAccountId: Long?,
    val occurredAtEpochMs: Long,
    val note: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val tagIdsCsv: String = "",
    val attachmentPathsJson: String = "[]",
    val reimbursementStatus: String = ReimbursementStatus.NONE.name,
    val reimbursedAtEpochMs: Long? = null,
    val reimbursedAccountId: Long? = null,
    val relatedTransactionId: Long? = null,
    val recurringRuleId: Long? = null,
    val installmentPlanId: Long? = null,
    val externalId: String? = null,
    val paidByMemberId: Long? = null,
    val splitMethod: String? = null,
    val splitsJson: String = "[]"
)

@Entity(tableName = "ledgers")
data class LedgerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val iconKey: String,
    val colorHex: String,
    val baseCurrencyCode: String,
    val isDefault: Boolean,
    val isArchived: Boolean,
    val sortOrder: Int,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val isShared: Boolean = false,
    val sharedRoomCode: String? = null
)

@Entity(
    tableName = "savings_goals",
    indices = [Index(value = ["ledgerId"])]
)
data class SavingsGoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val ledgerId: Long,
    val name: String,
    val iconKey: String,
    val colorHex: String,
    val targetAmountCents: Long,
    val savedAmountCents: Long,
    val currencyCode: String,
    val linkedAccountId: Long? = null,
    val targetDateIso: String? = null,
    val monthlyPlanCents: Long = 0L,
    val status: String = SavingsGoalStatus.ACTIVE.name,
    val note: String = "",
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
)

@Entity(
    tableName = "savings_contributions",
    indices = [Index(value = ["goalId"]), Index(value = ["occurredAtEpochMs"])]
)
data class SavingsContributionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val goalId: Long,
    val amountCents: Long,
    val occurredAtEpochMs: Long,
    val note: String = "",
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
)

@Entity(
    tableName = "ledger_members",
    indices = [Index(value = ["ledgerId"])]
)
data class LedgerMemberEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val ledgerId: Long,
    val name: String,
    val avatarColorHex: String,
    val isOwner: Boolean,
    val isArchived: Boolean,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
)

@Entity(tableName = "currency_rates")
data class CurrencyRateEntity(
    @PrimaryKey val currencyCode: String,
    val displayName: String,
    val symbol: String,
    val rateToCny: Double,
    val updatedAtEpochMs: Long
)

@Entity(
    tableName = "budgets",
    indices = [
        Index(value = ["yearMonth", "categoryId"]),
        Index(value = ["ledgerId", "yearMonth", "categoryId"])
    ]
)
data class BudgetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val ledgerId: Long,
    val yearMonth: String,
    val categoryId: Long?,
    val limitCents: Long,
    val updatedAtEpochMs: Long
)

@Entity(tableName = "recurring_rules")
data class RecurringRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val ledgerId: Long,
    val name: String,
    val type: String,
    val amountCents: Long,
    val categoryId: Long?,
    val accountId: Long,
    val toAccountId: Long?,
    val note: String,
    val tagIdsCsv: String,
    val frequency: String,
    val interval: Int,
    val dayOfMonth: Int?,
    val dayOfWeek: Int?,
    val startDateIso: String,
    val endDateIso: String?,
    val nextRunDateIso: String,
    val lastRunDateIso: String?,
    val isEnabled: Boolean,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

@Entity(tableName = "installment_plans")
data class InstallmentPlanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val ledgerId: Long,
    val name: String,
    val accountId: Long,
    val categoryId: Long,
    val totalPrincipalCents: Long,
    val totalPeriods: Int,
    val completedPeriods: Int,
    val feePerPeriodCents: Long,
    val startDateIso: String,
    val nextDueDateIso: String,
    val autoPost: Boolean,
    val status: String,
    val note: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

fun AccountEntity.toDomain(): Account = Account(
    id = id,
    name = name,
    type = runCatching { AccountType.valueOf(type) }.getOrDefault(AccountType.OTHER),
    balanceCents = balanceCents,
    initialBalanceCents = initialBalanceCents,
    currencyCode = currencyCode,
    iconKey = iconKey,
    colorHex = colorHex,
    includeInNetWorth = includeInNetWorth,
    isArchived = isArchived,
    sortOrder = sortOrder,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
    creditLimitCents = creditLimitCents,
    billingDay = billingDay,
    repaymentDay = repaymentDay,
    reminderEnabled = reminderEnabled,
    reminderDaysBefore = reminderDaysBefore
)

fun Account.toEntity(): AccountEntity = AccountEntity(
    id = id,
    name = name,
    type = type.name,
    balanceCents = balanceCents,
    initialBalanceCents = initialBalanceCents,
    currencyCode = currencyCode,
    iconKey = iconKey,
    colorHex = colorHex,
    includeInNetWorth = includeInNetWorth,
    isArchived = isArchived,
    sortOrder = sortOrder,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
    creditLimitCents = creditLimitCents,
    billingDay = billingDay,
    repaymentDay = repaymentDay,
    reminderEnabled = reminderEnabled,
    reminderDaysBefore = reminderDaysBefore
)

fun CategoryEntity.toDomain(): Category = Category(
    id = id,
    name = name,
    type = runCatching { CategoryType.valueOf(type) }.getOrDefault(CategoryType.EXPENSE),
    iconKey = iconKey,
    colorHex = colorHex,
    parentId = parentId,
    isSystem = isSystem,
    isArchived = isArchived,
    sortOrder = sortOrder,
    updatedAtEpochMs = updatedAtEpochMs
)

fun Category.toEntity(): CategoryEntity = CategoryEntity(
    id = id,
    name = name,
    type = type.name,
    iconKey = iconKey,
    colorHex = colorHex,
    parentId = parentId,
    isSystem = isSystem,
    isArchived = isArchived,
    sortOrder = sortOrder,
    updatedAtEpochMs = updatedAtEpochMs
)

fun TagEntity.toDomain(): Tag = Tag(
    id = id,
    name = name,
    colorHex = colorHex,
    isArchived = isArchived,
    sortOrder = sortOrder,
    updatedAtEpochMs = updatedAtEpochMs
)

fun Tag.toEntity(): TagEntity = TagEntity(
    id = id,
    name = name,
    colorHex = colorHex,
    isArchived = isArchived,
    sortOrder = sortOrder,
    updatedAtEpochMs = updatedAtEpochMs
)

fun SyncTombstoneEntity.toDomain(): SyncTombstone? {
    val parsed = runCatching { SyncEntityType.valueOf(entityType) }.getOrNull() ?: return null
    return SyncTombstone(
        entityType = parsed,
        entityKey = entityKey,
        deletedAtEpochMs = deletedAtEpochMs,
        ledgerId = ledgerId
    )
}

fun SyncTombstone.toEntity(): SyncTombstoneEntity = SyncTombstoneEntity(
    entityType = entityType.name,
    entityKey = entityKey,
    deletedAtEpochMs = deletedAtEpochMs,
    ledgerId = ledgerId
)

fun TransactionEntity.toDomain(): Transaction = Transaction(
    id = id,
    ledgerId = ledgerId,
    type = runCatching { TransactionType.valueOf(type) }.getOrDefault(TransactionType.EXPENSE),
    amountCents = amountCents,
    currencyCode = currencyCode,
    categoryId = categoryId,
    accountId = accountId,
    toAccountId = toAccountId,
    occurredAtEpochMs = occurredAtEpochMs,
    note = note,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
    tagIds = decodeLongList(tagIdsCsv),
    attachmentPaths = decodeStringList(attachmentPathsJson),
    reimbursementStatus = runCatching { ReimbursementStatus.valueOf(reimbursementStatus) }
        .getOrDefault(ReimbursementStatus.NONE),
    reimbursedAtEpochMs = reimbursedAtEpochMs,
    reimbursedAccountId = reimbursedAccountId,
    relatedTransactionId = relatedTransactionId,
    recurringRuleId = recurringRuleId,
    installmentPlanId = installmentPlanId,
    externalId = externalId,
    paidByMemberId = paidByMemberId,
    splitMethod = splitMethod?.let { raw -> runCatching { SplitMethod.valueOf(raw) }.getOrNull() },
    splits = decodeTransactionSplits(splitsJson)
)

fun Transaction.toEntity(): TransactionEntity = TransactionEntity(
    id = id,
    ledgerId = ledgerId,
    type = type.name,
    amountCents = amountCents,
    currencyCode = currencyCode,
    categoryId = categoryId,
    accountId = accountId,
    toAccountId = toAccountId,
    occurredAtEpochMs = occurredAtEpochMs,
    note = note,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
    tagIdsCsv = encodeLongList(tagIds),
    attachmentPathsJson = encodeStringList(attachmentPaths),
    reimbursementStatus = reimbursementStatus.name,
    reimbursedAtEpochMs = reimbursedAtEpochMs,
    reimbursedAccountId = reimbursedAccountId,
    relatedTransactionId = relatedTransactionId,
    recurringRuleId = recurringRuleId,
    installmentPlanId = installmentPlanId,
    externalId = externalId,
    paidByMemberId = paidByMemberId,
    splitMethod = splitMethod?.name,
    splitsJson = encodeTransactionSplits(splits)
)

fun LedgerEntity.toDomain(): Ledger = Ledger(
    id = id,
    name = name,
    iconKey = iconKey,
    colorHex = colorHex,
    baseCurrencyCode = baseCurrencyCode,
    isDefault = isDefault,
    isArchived = isArchived,
    sortOrder = sortOrder,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
    isShared = isShared,
    sharedRoomCode = sharedRoomCode
)

fun Ledger.toEntity(): LedgerEntity = LedgerEntity(
    id = id,
    name = name,
    iconKey = iconKey,
    colorHex = colorHex,
    baseCurrencyCode = baseCurrencyCode,
    isDefault = isDefault,
    isArchived = isArchived,
    sortOrder = sortOrder,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
    isShared = isShared,
    sharedRoomCode = sharedRoomCode
)

fun SavingsGoalEntity.toDomain(): SavingsGoal = SavingsGoal(
    id = id,
    ledgerId = ledgerId,
    name = name,
    iconKey = iconKey,
    colorHex = colorHex,
    targetAmountCents = targetAmountCents,
    savedAmountCents = savedAmountCents,
    currencyCode = currencyCode,
    linkedAccountId = linkedAccountId,
    targetDateIso = targetDateIso,
    monthlyPlanCents = monthlyPlanCents,
    status = runCatching { SavingsGoalStatus.valueOf(status) }.getOrDefault(SavingsGoalStatus.ACTIVE),
    note = note,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs
)

fun SavingsGoal.toEntity(): SavingsGoalEntity = SavingsGoalEntity(
    id = id,
    ledgerId = ledgerId,
    name = name,
    iconKey = iconKey,
    colorHex = colorHex,
    targetAmountCents = targetAmountCents,
    savedAmountCents = savedAmountCents,
    currencyCode = currencyCode.uppercase(),
    linkedAccountId = linkedAccountId,
    targetDateIso = targetDateIso?.trim()?.takeIf { it.isNotEmpty() },
    monthlyPlanCents = monthlyPlanCents,
    status = status.name,
    note = note,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs
)

fun SavingsContributionEntity.toDomain(): SavingsContribution = SavingsContribution(
    id = id,
    goalId = goalId,
    amountCents = amountCents,
    occurredAtEpochMs = occurredAtEpochMs,
    note = note,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs
)

fun SavingsContribution.toEntity(): SavingsContributionEntity = SavingsContributionEntity(
    id = id,
    goalId = goalId,
    amountCents = amountCents,
    occurredAtEpochMs = occurredAtEpochMs,
    note = note,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs
)

fun LedgerMemberEntity.toDomain(): LedgerMember = LedgerMember(
    id = id,
    ledgerId = ledgerId,
    name = name,
    avatarColorHex = avatarColorHex,
    isOwner = isOwner,
    isArchived = isArchived,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs
)

fun LedgerMember.toEntity(): LedgerMemberEntity = LedgerMemberEntity(
    id = id,
    ledgerId = ledgerId,
    name = name,
    avatarColorHex = avatarColorHex,
    isOwner = isOwner,
    isArchived = isArchived,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs
)

fun CurrencyRateEntity.toDomain(): CurrencyRate = CurrencyRate(
    currencyCode = currencyCode,
    displayName = displayName,
    symbol = symbol,
    rateToCny = rateToCny,
    updatedAtEpochMs = updatedAtEpochMs
)

fun CurrencyRate.toEntity(): CurrencyRateEntity = CurrencyRateEntity(
    currencyCode = currencyCode.uppercase(),
    displayName = displayName,
    symbol = symbol,
    rateToCny = rateToCny,
    updatedAtEpochMs = updatedAtEpochMs
)

fun BudgetEntity.toDomain(): Budget = Budget(
    id = id,
    ledgerId = ledgerId,
    yearMonth = yearMonth,
    categoryId = categoryId,
    limitCents = limitCents,
    updatedAtEpochMs = updatedAtEpochMs
)

fun Budget.toEntity(): BudgetEntity = BudgetEntity(
    id = id,
    ledgerId = ledgerId,
    yearMonth = yearMonth,
    categoryId = categoryId,
    limitCents = limitCents,
    updatedAtEpochMs = updatedAtEpochMs
)

fun RecurringRuleEntity.toDomain(): RecurringRule = RecurringRule(
    id = id,
    ledgerId = ledgerId,
    name = name,
    type = runCatching { TransactionType.valueOf(type) }.getOrDefault(TransactionType.EXPENSE),
    amountCents = amountCents,
    categoryId = categoryId,
    accountId = accountId,
    toAccountId = toAccountId,
    note = note,
    tagIds = decodeLongList(tagIdsCsv),
    frequency = runCatching { RecurrenceFrequency.valueOf(frequency) }.getOrDefault(RecurrenceFrequency.MONTHLY),
    interval = interval,
    dayOfMonth = dayOfMonth,
    dayOfWeek = dayOfWeek,
    startDateIso = startDateIso,
    endDateIso = endDateIso,
    nextRunDateIso = nextRunDateIso,
    lastRunDateIso = lastRunDateIso,
    isEnabled = isEnabled,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs
)

fun RecurringRule.toEntity(): RecurringRuleEntity = RecurringRuleEntity(
    id = id,
    ledgerId = ledgerId,
    name = name,
    type = type.name,
    amountCents = amountCents,
    categoryId = categoryId,
    accountId = accountId,
    toAccountId = toAccountId,
    note = note,
    tagIdsCsv = encodeLongList(tagIds),
    frequency = frequency.name,
    interval = interval,
    dayOfMonth = dayOfMonth,
    dayOfWeek = dayOfWeek,
    startDateIso = startDateIso,
    endDateIso = endDateIso,
    nextRunDateIso = nextRunDateIso,
    lastRunDateIso = lastRunDateIso,
    isEnabled = isEnabled,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs
)

fun InstallmentPlanEntity.toDomain(): InstallmentPlan = InstallmentPlan(
    id = id,
    ledgerId = ledgerId,
    name = name,
    accountId = accountId,
    categoryId = categoryId,
    totalPrincipalCents = totalPrincipalCents,
    totalPeriods = totalPeriods,
    completedPeriods = completedPeriods,
    feePerPeriodCents = feePerPeriodCents,
    startDateIso = startDateIso,
    nextDueDateIso = nextDueDateIso,
    autoPost = autoPost,
    status = runCatching { InstallmentStatus.valueOf(status) }.getOrDefault(InstallmentStatus.ACTIVE),
    note = note,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs
)

fun InstallmentPlan.toEntity(): InstallmentPlanEntity = InstallmentPlanEntity(
    id = id,
    ledgerId = ledgerId,
    name = name,
    accountId = accountId,
    categoryId = categoryId,
    totalPrincipalCents = totalPrincipalCents,
    totalPeriods = totalPeriods,
    completedPeriods = completedPeriods,
    feePerPeriodCents = feePerPeriodCents,
    startDateIso = startDateIso,
    nextDueDateIso = nextDueDateIso,
    autoPost = autoPost,
    status = status.name,
    note = note,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs
)
