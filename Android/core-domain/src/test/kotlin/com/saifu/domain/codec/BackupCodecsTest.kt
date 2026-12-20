package com.saifu.domain.codec

import com.saifu.domain.model.Account
import com.saifu.domain.model.AccountType
import com.saifu.domain.model.BackupSnapshot
import com.saifu.domain.model.Budget
import com.saifu.domain.model.Category
import com.saifu.domain.model.CategoryType
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class BackupCodecsTest {

    @Test
    fun `csv export includes UTF-8 BOM and escapes commas and quotes`() {
        val categories = listOf(Category(1L, "餐饮", CategoryType.EXPENSE, "food", "#F97316"))
        val accounts = listOf(Account(1L, "微信", AccountType.DIGITAL_WALLET))
        val txs = listOf(
            Transaction(
                id = 7L,
                type = TransactionType.EXPENSE,
                amountCents = 4250L,
                categoryId = 1L,
                accountId = 1L,
                occurredAtEpochMs = 1797681600000L,
                note = "咖啡, \"燕麦奶\""
            )
        )
        val csv = CsvBackupCodec.exportTransactionsCsv(txs, categories, accounts, ZoneOffset.UTC)
        assertTrue(csv.startsWith("\uFEFFID,日期时间,类型,分类,金额(元),账户,转入账户,币种,备注"))
        assertTrue(csv.contains("\"咖啡, \"\"燕麦奶\"\"\""))
        assertTrue(csv.contains(",42.50,"))
    }

    @Test
    fun `json backup round-trips snapshot including budgetStartDay and preserves v1 backwards compatibility`() {
        val snapshot = BackupSnapshot(
            schemaVersion = 1,
            exportedAtEpochMs = 1797681600000L,
            budgetStartDay = 15,
            accounts = listOf(Account(1L, "微信", AccountType.DIGITAL_WALLET, balanceCents = 50_000L)),
            categories = listOf(Category(1L, "餐饮", CategoryType.EXPENSE, "food", "#F97316")),
            budgets = listOf(Budget(1L, yearMonth = "2026-12", categoryId = null, limitCents = 300_000L)),
            transactions = listOf(
                Transaction(1L, type = TransactionType.EXPENSE, amountCents = 1500L, categoryId = 1L, accountId = 1L, occurredAtEpochMs = 1797681600000L, note = "早餐")
            )
        )
        val encoded = JsonBackupCodec.encode(snapshot)
        val decoded = JsonBackupCodec.decode(encoded).getOrThrow()
        assertEquals(snapshot, decoded)
        assertEquals(15, decoded.budgetStartDay)

        // Legacy v1 JSON without budgetStartDay defaults safely to 1
        val legacyWithoutStartDay = encoded.replace("\"budgetStartDay\": 15,\n", "")
        val decodedLegacy = JsonBackupCodec.decode(legacyWithoutStartDay).getOrThrow()
        assertEquals(1, decodedLegacy.budgetStartDay)

        val badVersion = encoded.replace("\"schemaVersion\": 1", "\"schemaVersion\": 99")
        assertTrue(JsonBackupCodec.decode(badVersion).isFailure)
    }
}
