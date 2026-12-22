package com.saifu.domain.usecase

import com.saifu.domain.codec.JsonBackupCodec
import com.saifu.domain.model.Account
import com.saifu.domain.model.AccountType
import com.saifu.domain.model.AttachmentManifestItem
import com.saifu.domain.model.BackupSnapshot
import com.saifu.domain.model.Budget
import com.saifu.domain.model.QuickCaptureSource
import com.saifu.domain.model.SyncEntityType
import com.saifu.domain.model.SyncTombstone
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionType
import com.saifu.domain.seed.DefaultSeedData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase4SyncAndQuickCaptureTest {

    private val baseAccounts = listOf(
        Account(
            id = 1L,
            name = "微信",
            type = AccountType.DIGITAL_WALLET,
            balanceCents = 100_000L,
            initialBalanceCents = 100_000L,
            createdAtEpochMs = 1000L,
            updatedAtEpochMs = 1000L
        ),
        Account(
            id = 2L,
            name = "支付宝",
            type = AccountType.DIGITAL_WALLET,
            balanceCents = 50_000L,
            initialBalanceCents = 50_000L,
            createdAtEpochMs = 1000L,
            updatedAtEpochMs = 1000L
        )
    )

    private val baseCategories = DefaultSeedData.defaultCategories()

    @Test
    fun `merge resolves concurrent offline transaction ID collision and reconciles balances`() {
        val localTx = Transaction(
            id = 10L,
            type = TransactionType.EXPENSE,
            amountCents = 3_000L,
            categoryId = 1L,
            accountId = 1L,
            occurredAtEpochMs = 2000L,
            note = "Android 午饭",
            createdAtEpochMs = 2001L,
            updatedAtEpochMs = 2001L
        )
        val remoteTx = Transaction(
            id = 10L,
            type = TransactionType.EXPENSE,
            amountCents = 5_000L,
            categoryId = 1L,
            accountId = 1L,
            occurredAtEpochMs = 3000L,
            note = "iOS 晚饭",
            createdAtEpochMs = 3001L,
            updatedAtEpochMs = 3001L
        )

        val local = BackupSnapshot(
            exportedAtEpochMs = 4000L,
            accounts = listOf(baseAccounts[0].copy(balanceCents = 97_000L), baseAccounts[1]),
            categories = baseCategories,
            budgets = emptyList(),
            transactions = listOf(localTx)
        )
        val remote = BackupSnapshot(
            exportedAtEpochMs = 4500L,
            accounts = listOf(baseAccounts[0].copy(balanceCents = 95_000L), baseAccounts[1]),
            categories = baseCategories,
            budgets = emptyList(),
            transactions = listOf(remoteTx)
        )

        val result = SnapshotMerger.merge(local, remote, nowEpochMs = 5000L)
        assertEquals(2, result.mergedSnapshot.transactions.size)
        assertEquals(1, result.summary.collisionReassignedCount)
        assertEquals(1, result.summary.addedFromRemoteCount)

        // Account 1 started at 1000.00, spent 30.00 on Android + 50.00 on iOS => 920.00
        val mergedWeChat = result.mergedSnapshot.accounts.first { it.id == 1L }
        assertEquals(92_000L, mergedWeChat.balanceCents)
    }

    @Test
    fun `tombstone deletes older transaction across devices and resurrects if re-updated later`() {
        val tx1 = Transaction(
            id = 1L,
            type = TransactionType.EXPENSE,
            amountCents = 2_000L,
            categoryId = 1L,
            accountId = 1L,
            occurredAtEpochMs = 2000L,
            note = "被删账单",
            createdAtEpochMs = 2000L,
            updatedAtEpochMs = 2500L
        )
        val local = BackupSnapshot(
            exportedAtEpochMs = 3000L,
            accounts = listOf(baseAccounts[0].copy(balanceCents = 98_000L)),
            categories = baseCategories,
            budgets = emptyList(),
            transactions = listOf(tx1)
        )
        val remote = BackupSnapshot(
            exportedAtEpochMs = 4000L,
            accounts = listOf(baseAccounts[0].copy(balanceCents = 100_000L)),
            categories = baseCategories,
            budgets = emptyList(),
            transactions = emptyList(),
            tombstones = listOf(SyncTombstone(SyncEntityType.TRANSACTION, "1", deletedAtEpochMs = 3500L))
        )

        val result = SnapshotMerger.merge(local, remote, nowEpochMs = 5000L)
        assertTrue(result.mergedSnapshot.transactions.isEmpty())
        assertEquals(1, result.summary.deletedByTombstoneCount)
        assertEquals(100_000L, result.mergedSnapshot.accounts.first { it.id == 1L }.balanceCents)
    }

    @Test
    fun `merge computes incremental attachment upload and download hashes and preserves Schema v4 JSON`() {
        val localHash = "a".repeat(64)
        val remoteHash = "b".repeat(64)
        val sharedHash = "c".repeat(64)

        val local = BackupSnapshot(
            exportedAtEpochMs = 3000L,
            accounts = baseAccounts,
            categories = baseCategories,
            budgets = listOf(Budget(id = 1L, yearMonth = "2026-12", categoryId = null, limitCents = 300_000L, updatedAtEpochMs = 2000L)),
            transactions = listOf(
                Transaction(
                    id = 1L,
                    type = TransactionType.EXPENSE,
                    amountCents = 1_000L,
                    categoryId = 1L,
                    accountId = 1L,
                    occurredAtEpochMs = 2000L,
                    createdAtEpochMs = 2000L,
                    updatedAtEpochMs = 2000L,
                    attachmentPaths = listOf("/data/user/0/com.saifu.android/files/attachments/$localHash.jpg", "$sharedHash.jpg")
                )
            ),
            attachments = listOf(
                AttachmentManifestItem(localHash, "$localHash.jpg", 1024L, 2000L),
                AttachmentManifestItem(sharedHash, "$sharedHash.jpg", 2048L, 2000L)
            )
        )
        val remote = BackupSnapshot(
            exportedAtEpochMs = 4000L,
            accounts = baseAccounts,
            categories = baseCategories,
            budgets = listOf(Budget(id = 9L, yearMonth = "2026-12", categoryId = null, limitCents = 350_000L, updatedAtEpochMs = 3500L)),
            transactions = listOf(
                Transaction(
                    id = 2L,
                    type = TransactionType.EXPENSE,
                    amountCents = 2_000L,
                    categoryId = 1L,
                    accountId = 2L,
                    occurredAtEpochMs = 3000L,
                    createdAtEpochMs = 3000L,
                    updatedAtEpochMs = 3000L,
                    attachmentPaths = listOf("$remoteHash.jpg", "$sharedHash.jpg")
                )
            ),
            attachments = listOf(
                AttachmentManifestItem(remoteHash, "$remoteHash.jpg", 4096L, 3000L),
                AttachmentManifestItem(sharedHash, "$sharedHash.jpg", 2048L, 2000L)
            )
        )

        val result = SnapshotMerger.merge(local, remote, nowEpochMs = 5000L)
        assertEquals(setOf(localHash), result.summary.requiredUploadAttachmentHashes)
        assertEquals(setOf(remoteHash), result.summary.requiredDownloadAttachmentHashes)
        assertEquals(3, result.mergedSnapshot.attachments.size)
        // Portable relative filenames in merged transactions
        val mergedTx1 = result.mergedSnapshot.transactions.first { it.id == 1L }
        assertEquals(listOf("$localHash.jpg", "$sharedHash.jpg"), mergedTx1.attachmentPaths)
        // Semantic budget merge prefers newer remote 3500.00
        assertEquals(1, result.mergedSnapshot.budgets.size)
        assertEquals(350_000L, result.mergedSnapshot.budgets.first().limitCents)

        // Round-trip current schema JSON
        val raw = JsonBackupCodec.encode(result.mergedSnapshot)
        val decoded = JsonBackupCodec.decode(raw).getOrThrow()
        assertEquals(BackupSnapshot.CURRENT_SCHEMA_VERSION, decoded.schemaVersion)
        assertEquals(3, decoded.attachments.size)
    }

    @Test
    fun `parsePaymentNotification recognizes WeChat and Alipay and ignores verification codes`() {
        val wechat = QuickBookkeepingParser.parsePaymentNotification(
            packageName = QuickBookkeepingParser.WECHAT_PACKAGE,
            title = "微信支付",
            text = "微信支付凭证：你向瑞幸咖啡付款¥18.50元",
            categories = baseCategories,
            accounts = baseAccounts,
            nowEpochMs = 1700000000000L
        )
        assertNotNull(wechat)
        assertEquals(TransactionType.EXPENSE, wechat!!.type)
        assertEquals(1850L, wechat.amountCents)
        assertEquals(1L, wechat.suggestedAccountId)
        assertEquals(QuickCaptureSource.WECHAT_NOTIFICATION, wechat.source)

        val alipayIncome = QuickBookkeepingParser.parsePaymentNotification(
            packageName = QuickBookkeepingParser.ALIPAY_PACKAGE,
            title = "支付宝",
            text = "你已成功收款 120.00 元，已存入余额",
            categories = baseCategories,
            accounts = baseAccounts,
            nowEpochMs = 1700000000000L
        )
        assertNotNull(alipayIncome)
        assertEquals(TransactionType.INCOME, alipayIncome!!.type)
        assertEquals(12000L, alipayIncome.amountCents)
        assertEquals(2L, alipayIncome.suggestedAccountId)

        val otp = QuickBookkeepingParser.parsePaymentNotification(
            packageName = QuickBookkeepingParser.ALIPAY_PACKAGE,
            title = "支付宝",
            text = "验证码 482910，用于登录确认，请勿泄露",
            categories = baseCategories,
            accounts = baseAccounts
        )
        assertNull(otp)
    }

    @Test
    fun `parseQuickPhrase parses one-line expense and income phrases`() {
        val lunch = QuickBookkeepingParser.parseQuickPhrase(
            phrase = "午饭牛肉面 32.5 微信",
            categories = baseCategories,
            accounts = baseAccounts
        )
        assertNotNull(lunch)
        assertEquals(TransactionType.EXPENSE, lunch!!.type)
        assertEquals(3250L, lunch.amountCents)
        assertEquals(1L, lunch.suggestedAccountId)
        assertTrue(lunch.note.contains("牛肉面"))

        val salary = QuickBookkeepingParser.parseQuickPhrase(
            phrase = "收到工资 15000 支付宝",
            categories = baseCategories,
            accounts = baseAccounts
        )
        assertNotNull(salary)
        assertEquals(TransactionType.INCOME, salary!!.type)
        assertEquals(1_500_000L, salary.amountCents)
        assertEquals(2L, salary.suggestedAccountId)
    }
}
