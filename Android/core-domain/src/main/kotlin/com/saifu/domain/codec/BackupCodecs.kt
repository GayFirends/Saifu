package com.saifu.domain.codec

import com.saifu.domain.model.Account
import com.saifu.domain.model.BackupSnapshot
import com.saifu.domain.model.Category
import com.saifu.domain.model.ReimbursementStatus
import com.saifu.domain.model.Tag
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionType
import com.saifu.domain.util.MoneyFormatter
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object CsvBackupCodec {

    private const val UTF8_BOM = "\uFEFF"
    private val DATE_TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun exportTransactionsCsv(
        transactions: List<Transaction>,
        categories: List<Category>,
        accounts: List<Account>,
        zoneId: ZoneId = ZoneId.systemDefault(),
        tags: List<Tag> = emptyList()
    ): String {
        val categoryMap = categories.associateBy { it.id }
        val accountMap = accounts.associateBy { it.id }
        val tagMap = tags.associateBy { it.id }
        val sb = StringBuilder()
        sb.append(UTF8_BOM)
        sb.appendLine("ID,日期时间,类型,分类,金额(元),账户,转入账户,币种,备注,标签,报销状态")

        transactions
            .sortedByDescending { it.occurredAtEpochMs }
            .forEach { tx ->
                val dt = Instant.ofEpochMilli(tx.occurredAtEpochMs).atZone(zoneId).format(DATE_TIME_FMT)
                val typeLabel = when (tx.type) {
                    TransactionType.EXPENSE -> "支出"
                    TransactionType.INCOME -> "收入"
                    TransactionType.TRANSFER -> "转账"
                    TransactionType.REFUND -> if (tx.isReimbursementInflow) "报销入账" else "退款"
                }
                val catName = if (tx.type == TransactionType.TRANSFER) {
                    "转账"
                } else {
                    val cat = tx.categoryId?.let { categoryMap[it] }
                    val parent = cat?.parentId?.let { categoryMap[it] }
                    when {
                        parent != null -> "${parent.name}/${cat.name}"
                        cat != null -> cat.name
                        else -> "未分类"
                    }
                }
                val amountStr = MoneyFormatter.formatPlainYuan(tx.amountCents)
                val accName = accountMap[tx.accountId]?.name ?: ""
                val toAccName = tx.toAccountId?.let { accountMap[it]?.name } ?: ""
                val tagNames = tx.tagIds.mapNotNull { tagMap[it]?.name }.joinToString("|")
                val reimbLabel = when (tx.reimbursementStatus) {
                    ReimbursementStatus.NONE -> ""
                    ReimbursementStatus.PENDING -> "待报销"
                    ReimbursementStatus.REIMBURSED -> "已报销"
                }

                val row = listOf(
                    tx.id.toString(),
                    dt,
                    typeLabel,
                    catName,
                    amountStr,
                    accName,
                    toAccName,
                    tx.currencyCode,
                    tx.note,
                    tagNames,
                    reimbLabel
                ).joinToString(",") { escapeCsv(it) }
                sb.appendLine(row)
            }
        return sb.toString()
    }

    internal fun escapeCsv(field: String): String {
        val needsQuote = field.contains(',') || field.contains('"') || field.contains('\n') || field.contains('\r')
        if (!needsQuote) return field
        return "\"" + field.replace("\"", "\"\"") + "\""
    }
}

object JsonBackupCodec {

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    fun encode(snapshot: BackupSnapshot): String {
        return json.encodeToString(snapshot)
    }

    fun decode(rawJson: String): Result<BackupSnapshot> {
        return runCatching {
            val snapshot = json.decodeFromString<BackupSnapshot>(rawJson)
            require(snapshot.schemaVersion in 1..BackupSnapshot.CURRENT_SCHEMA_VERSION) {
                "不支持的备份格式版本：v${snapshot.schemaVersion}（当前支持 v1-v${BackupSnapshot.CURRENT_SCHEMA_VERSION}）"
            }
            snapshot
        }
    }
}
