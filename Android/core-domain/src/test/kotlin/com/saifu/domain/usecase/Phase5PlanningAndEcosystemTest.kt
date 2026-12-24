package com.saifu.domain.usecase

import com.saifu.domain.codec.ExchangeRateParser
import com.saifu.domain.codec.JsonBackupCodec
import com.saifu.domain.codec.SnapshotCryptoCodec
import com.saifu.domain.model.Account
import com.saifu.domain.model.AccountType
import com.saifu.domain.model.BackupSnapshot
import com.saifu.domain.model.CurrencyRate
import com.saifu.domain.model.Ledger
import com.saifu.domain.model.LedgerMember
import com.saifu.domain.model.SavingsContribution
import com.saifu.domain.model.SavingsGoal
import com.saifu.domain.model.SavingsGoalStatus
import com.saifu.domain.model.SplitMethod
import com.saifu.domain.model.SyncEntityType
import com.saifu.domain.model.SyncTombstone
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionSplit
import com.saifu.domain.model.TransactionType
import com.saifu.domain.seed.DefaultSeedData
import com.saifu.domain.util.CurrencyConverter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class Phase5PlanningAndEcosystemTest {

    @Test
    fun `SavingsGoalCalculator tracks manual and linked-account progress, completion forecast, and multi-currency summary`() {
        val today = LocalDate.of(2026, 1, 15)
        val rates = mapOf(
            "CNY" to CurrencyRate("CNY", "人民币", "¥", 1.0),
            "USD" to CurrencyRate("USD", "美元", "$", 7.20)
        )
        val accounts = mapOf(
            10L to Account(
                id = 10L,
                name = "美金储蓄卡",
                type = AccountType.DEBIT_CARD,
                balanceCents = 100_000L, // $1,000.00 = ¥7,200.00
                currencyCode = "USD"
            )
        )

        val linkedGoal = SavingsGoal(
            id = 1L,
            name = "旅行基金",
            targetAmountCents = 1_440_000L, // ¥14,400.00
            savedAmountCents = 0L,
            currencyCode = "CNY",
            linkedAccountId = 10L,
            targetDateIso = "2026-07-15", // 6 months later
            monthlyPlanCents = 150_000L // ¥1,500/month -> ceil(7200/1500) = 5 months -> 2026-06-15 <= 2026-07-15
        )
        val linkedProgress = SavingsGoalCalculator.computeProgress(
            goal = linkedGoal,
            accountsById = accounts,
            contributions = emptyList(),
            rates = rates,
            today = today,
            zoneId = ZoneOffset.UTC
        )
        assertTrue(linkedProgress.isLinkedToAccount)
        assertEquals(720_000L, linkedProgress.effectiveSavedCents)
        assertEquals(720_000L, linkedProgress.remainingCents)
        assertEquals(0.5f, linkedProgress.progressRatio, 0.001f)
        assertEquals("2026-06-15", linkedProgress.estimatedCompletionDateIso)
        assertTrue(linkedProgress.isOnTrack)
        assertNotNull(linkedProgress.requiredMonthlyCents)

        // Manual goal relying on 90-day contribution pace
        val manualGoal = SavingsGoal(
            id = 2L,
            name = "相机心愿单",
            targetAmountCents = 100_000L, // $1,000
            savedAmountCents = 40_000L, // $400
            currencyCode = "USD",
            monthlyPlanCents = 0L,
            targetDateIso = "2026-03-15"
        )
        val recentDepositMs = today.minusDays(10).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val contributions = listOf(
            SavingsContribution(id = 1L, goalId = 2L, amountCents = 30_000L, occurredAtEpochMs = recentDepositMs)
        )
        val manualProgress = SavingsGoalCalculator.computeProgress(
            goal = manualGoal,
            accountsById = accounts,
            contributions = contributions,
            rates = rates,
            today = today,
            zoneId = ZoneOffset.UTC
        )
        assertFalse(manualProgress.isLinkedToAccount)
        assertEquals(40_000L, manualProgress.effectiveSavedCents)
        assertEquals(60_000L, manualProgress.remainingCents)
        // 30_000 / 3 = 10_000/month -> 6 months needed -> 2026-07-15 > 2026-03-15 -> behind schedule
        assertEquals("2026-07-15", manualProgress.estimatedCompletionDateIso)
        assertFalse(manualProgress.isOnTrack)

        val summary = SavingsGoalCalculator.computeSummary(
            progressList = listOf(linkedProgress, manualProgress),
            rates = rates,
            baseCurrencyCode = "CNY"
        )
        assertEquals(2, summary.activeGoalCount)
        assertEquals(0, summary.completedGoalCount)
        // Target: 1,440,000 + 100,000 * 7.20 = 2,160,000; Saved: 720,000 + 40,000 * 7.20 = 1,008,000
        assertEquals(2_160_000L, summary.totalTargetCents)
        assertEquals(1_008_000L, summary.totalSavedCents)
    }

    @Test
    fun `SharedLedgerCalculator splits expenses accurately and computes greedy minimal settlements and room merge`() {
        val ledger = Ledger(
            id = 2L,
            name = "家庭共享账本",
            baseCurrencyCode = "CNY",
            isShared = true,
            sharedRoomCode = "HOME-2026"
        )
        val alice = LedgerMember(id = 1L, ledgerId = 2L, name = "Alice", isOwner = true, updatedAtEpochMs = 1000L)
        val bob = LedgerMember(id = 2L, ledgerId = 2L, name = "Bob", updatedAtEpochMs = 1000L)
        val carol = LedgerMember(id = 3L, ledgerId = 2L, name = "Carol", updatedAtEpochMs = 1000L)
        val members = listOf(alice, bob, carol)

        // Equal split of ¥100.00 across 3 members -> 33.34 + 33.33 + 33.33 = 100.00
        val equalSplits = SharedLedgerCalculator.buildEqualSplits(10_000L, listOf(1L, 2L, 3L))
        assertEquals(listOf(3334L, 3333L, 3333L), equalSplits.map { it.amountCents })
        assertEquals(null, SharedLedgerCalculator.validateSplits(10_000L, equalSplits))

        // Percentage split 50% / 30% / 20% of ¥200.00 -> 100 / 60 / 40
        val pctSplits = SharedLedgerCalculator.buildPercentageSplits(20_000L, mapOf(1L to 50.0, 2L to 30.0, 3L to 20.0))
        assertEquals(listOf(10_000L, 6_000L, 4_000L), pctSplits.map { it.amountCents })

        // Alice pays ¥300 equal split (each owes ¥100 -> Alice +200, Bob -100, Carol -100)
        // Bob pays ¥60 equal split (each owes ¥20 -> Alice +180, Bob -60, Carol -120)
        val txs = listOf(
            Transaction(
                id = 100L,
                ledgerId = 2L,
                type = TransactionType.EXPENSE,
                amountCents = 30_000L,
                categoryId = 1L,
                accountId = 1L,
                occurredAtEpochMs = 2000L,
                note = "家庭晚餐",
                paidByMemberId = 1L,
                splitMethod = SplitMethod.EQUAL,
                splits = SharedLedgerCalculator.buildEqualSplits(30_000L, listOf(1L, 2L, 3L))
            ),
            Transaction(
                id = 101L,
                ledgerId = 2L,
                type = TransactionType.EXPENSE,
                amountCents = 6_000L,
                categoryId = 1L,
                accountId = 1L,
                occurredAtEpochMs = 3000L,
                note = "水果",
                paidByMemberId = 2L,
                splitMethod = SplitMethod.EQUAL,
                splits = SharedLedgerCalculator.buildEqualSplits(6_000L, listOf(1L, 2L, 3L))
            )
        )

        val balances = SharedLedgerCalculator.computeMemberBalances(ledger, members, txs)
        assertEquals(18_000L, balances.first { it.member.id == 1L }.netBalanceCents)
        assertEquals(-6_000L, balances.first { it.member.id == 2L }.netBalanceCents)
        assertEquals(-12_000L, balances.first { it.member.id == 3L }.netBalanceCents)

        val settlements = SharedLedgerCalculator.computeMinimalSettlements(balances, "CNY")
        assertEquals(2, settlements.size)
        // Largest debtor Carol pays Alice ¥120, Bob pays Alice ¥60
        assertEquals(3L, settlements[0].fromMember.id)
        assertEquals(1L, settlements[0].toMember.id)
        assertEquals(12_000L, settlements[0].amountCents)
        assertEquals(2L, settlements[1].fromMember.id)
        assertEquals(1L, settlements[1].toMember.id)
        assertEquals(6_000L, settlements[1].amountCents)

        // Recording a settlement transfer from Carol to Alice zeroes Carol's debt
        val settledTxs = txs + Transaction(
            id = 102L,
            ledgerId = 2L,
            type = TransactionType.TRANSFER,
            amountCents = 12_000L,
            accountId = 1L,
            toAccountId = 2L,
            occurredAtEpochMs = 4000L,
            note = "共享账本结算",
            paidByMemberId = 3L,
            splits = listOf(TransactionSplit(memberId = 1L, amountCents = 12_000L))
        )
        val afterSettle = SharedLedgerCalculator.computeMemberBalances(ledger, members, settledTxs)
        assertEquals(0L, afterSettle.first { it.member.id == 3L }.netBalanceCents)
        assertEquals(6_000L, afterSettle.first { it.member.id == 1L }.netBalanceCents)

        // Shared room extract & merge must keep private ledger 1 untouched
        val privateTx = Transaction(
            id = 1L,
            ledgerId = 1L,
            type = TransactionType.EXPENSE,
            amountCents = 5_000L,
            categoryId = 1L,
            accountId = 1L,
            occurredAtEpochMs = 1500L,
            note = "私人消费"
        )
        val localFull = BackupSnapshot(
            exportedAtEpochMs = 5000L,
            accounts = DefaultSeedData.defaultAccounts(1000L),
            categories = DefaultSeedData.defaultCategories(),
            budgets = emptyList(),
            transactions = listOf(privateTx, txs[0]),
            ledgers = DefaultSeedData.defaultLedgers(1000L) + ledger,
            ledgerMembers = listOf(alice, bob)
        )
        val remoteRoom = BackupSnapshot(
            exportedAtEpochMs = 6000L,
            accounts = emptyList(),
            categories = DefaultSeedData.defaultCategories(),
            budgets = emptyList(),
            transactions = listOf(txs[1].copy(createdAtEpochMs = 3000L, updatedAtEpochMs = 3000L)),
            ledgers = listOf(ledger),
            ledgerMembers = listOf(alice, bob, carol)
        )
        val mergedRoomResult = SharedLedgerCalculator.mergeSharedLedgerSnapshot(localFull, remoteRoom, ledgerId = 2L, nowEpochMs = 7000L)
        val combined = mergedRoomResult.mergedSnapshot
        assertTrue(combined.transactions.any { it.ledgerId == 1L && it.note == "私人消费" })
        assertEquals(2, combined.transactions.count { it.ledgerId == 2L })
        assertEquals(3, combined.ledgerMembers.count { it.ledgerId == 2L })
    }

    @Test
    fun `ExchangeRateParser parses both open-er-api and frankfurter formats and preserves custom currencies`() {
        val existing = CurrencyConverter.defaultCurrencies(1000L) +
            CurrencyRate("THB", "泰铢", "฿", 0.21, 1000L)

        // Format 1: open.er-api.com (base CNY)
        val openErJson = """
            {
              "result": "success",
              "base_code": "CNY",
              "time_last_update_utc": "Wed, 01 Apr 2026 00:00:01 +0000",
              "rates": { "CNY": 1, "USD": 0.1388888889, "JPY": 20.0, "EUR": 0.125 }
            }
        """.trimIndent()
        val erResult = ExchangeRateParser.parseAndMerge(openErJson, existing, "open.er-api.com", 5000L).getOrThrow()
        assertEquals(3, erResult.updatedCount)
        assertEquals(1.0, erResult.mergedRates.first { it.currencyCode == "CNY" }.rateToCny, 0.0001)
        assertEquals(7.2, erResult.mergedRates.first { it.currencyCode == "USD" }.rateToCny, 0.001)
        assertEquals(0.05, erResult.mergedRates.first { it.currencyCode == "JPY" }.rateToCny, 0.0001)
        // Custom THB not in payload must be preserved untouched
        assertEquals(0.21, erResult.mergedRates.first { it.currencyCode == "THB" }.rateToCny, 0.0001)

        // Format 2: frankfurter.app (cross-base EUR -> calculates CNY/target)
        val frankfurterJson = """
            {
              "amount": 1.0,
              "base": "EUR",
              "date": "2026-04-01",
              "rates": { "CNY": 8.0, "USD": 1.1 }
            }
        """.trimIndent()
        val ffResult = ExchangeRateParser.parseAndMerge(frankfurterJson, existing, "frankfurter.app", 6000L).getOrThrow()
        assertEquals("2026-04-01", ffResult.sourceDate)
        assertEquals(8.0, ffResult.mergedRates.first { it.currencyCode == "EUR" }.rateToCny, 0.0001)
        assertEquals(8.0 / 1.1, ffResult.mergedRates.first { it.currencyCode == "USD" }.rateToCny, 0.001)
    }

    @Test
    fun `SnapshotCryptoCodec encrypts, decrypts, rejects wrong password or tampering, and matches deterministic cross-platform vector`() {
        val snapshot = BackupSnapshot(
            exportedAtEpochMs = 1_700_000_000_000L,
            accounts = DefaultSeedData.defaultAccounts(1000L),
            categories = DefaultSeedData.defaultCategories(),
            budgets = emptyList(),
            transactions = emptyList(),
            savingsGoals = DefaultSeedData.demoSavingsGoals(1_700_000_000_000L),
            ledgerMembers = listOf(LedgerMember(id = 1L, ledgerId = 1L, name = "我", isOwner = true, updatedAtEpochMs = 1000L))
        )

        val encrypted = SnapshotCryptoCodec.encryptSnapshot(snapshot, "Saifu-E2EE-2026!").getOrThrow()
        assertTrue(SnapshotCryptoCodec.isEncryptedEnvelope(encrypted))
        assertFalse(encrypted.contains("年度旅行基金"))

        val decrypted = SnapshotCryptoCodec.decryptSnapshot(encrypted, "Saifu-E2EE-2026!").getOrThrow()
        assertEquals(BackupSnapshot.CURRENT_SCHEMA_VERSION, decrypted.schemaVersion)
        assertEquals(2, decrypted.savingsGoals.size)
        assertEquals(1, decrypted.ledgerMembers.size)

        // Wrong passphrase must fail
        assertTrue(SnapshotCryptoCodec.decryptSnapshot(encrypted, "wrong-pass").isFailure)
        // Tampered ciphertext must fail GCM authentication
        val tampered = encrypted.replaceFirst("\"ciphertextBase64\": \"", "\"ciphertextBase64\": \"AA")
        assertTrue(SnapshotCryptoCodec.decryptSnapshot(tampered, "Saifu-E2EE-2026!").isFailure)

        // Deterministic cross-platform interop vector (verified byte-for-byte identical on Apple CryptoKit & Android JVM!)
        val salt = ByteArray(16) { (it + 1).toByte() }
        val nonce = ByteArray(12) { (it + 16).toByte() }
        val vectorEnvelope = SnapshotCryptoCodec.encryptBytesDeterministic(
            plaintext = "Saifu-Phase5-E2EE-Vector".toByteArray(Charsets.UTF_8),
            passphrase = "saifu-interop-passphrase",
            salt = salt,
            nonce = nonce,
            iterations = 10_000,
            schemaVersion = 5,
            nowEpochMs = 1_700_000_000_000L
        )
        assertEquals("AQIDBAUGBwgJCgsMDQ4PEA==", vectorEnvelope.saltBase64)
        assertEquals("EBESExQVFhcYGRob", vectorEnvelope.nonceBase64)
        assertEquals("LRgSfqbKYwNcmlavXGXKLGUTIzqcN0b+", vectorEnvelope.ciphertextBase64)
        assertEquals("aO2j1Tx3MSEY7BnCrVD5tw==", vectorEnvelope.tagBase64)
        // Verify decrypting the deterministic JSON envelope works cleanly
        val roundTrip = SnapshotCryptoCodec.decryptJson(
            kotlinx.serialization.json.Json.encodeToString(
                com.saifu.domain.model.EncryptedBackupEnvelope.serializer(),
                vectorEnvelope
            ),
            "saifu-interop-passphrase"
        ).getOrThrow()
        assertEquals("Saifu-Phase5-E2EE-Vector", roundTrip)
    }

    @Test
    fun `SnapshotMerger merges Phase 5 savings goals, contributions, and ledger members with tombstones`() {
        val local = BackupSnapshot(
            exportedAtEpochMs = 5000L,
            accounts = DefaultSeedData.defaultAccounts(1000L),
            categories = DefaultSeedData.defaultCategories(),
            budgets = emptyList(),
            transactions = emptyList(),
            savingsGoals = listOf(
                SavingsGoal(id = 1L, name = "旅行", targetAmountCents = 100_000L, savedAmountCents = 20_000L, updatedAtEpochMs = 2000L),
                SavingsGoal(id = 2L, name = "待删除目标", targetAmountCents = 50_000L, updatedAtEpochMs = 2000L)
            ),
            savingsContributions = listOf(
                SavingsContribution(id = 1L, goalId = 1L, amountCents = 20_000L, occurredAtEpochMs = 2000L, updatedAtEpochMs = 2000L)
            ),
            ledgerMembers = listOf(
                LedgerMember(id = 1L, ledgerId = 1L, name = "Alice", isOwner = true, updatedAtEpochMs = 2000L)
            )
        )
        val remote = BackupSnapshot(
            exportedAtEpochMs = 6000L,
            accounts = DefaultSeedData.defaultAccounts(1000L),
            categories = DefaultSeedData.defaultCategories(),
            budgets = emptyList(),
            transactions = emptyList(),
            savingsGoals = listOf(
                SavingsGoal(id = 1L, name = "旅行（更新）", targetAmountCents = 120_000L, savedAmountCents = 40_000L, status = SavingsGoalStatus.ACTIVE, updatedAtEpochMs = 4000L)
            ),
            savingsContributions = listOf(
                SavingsContribution(id = 2L, goalId = 1L, amountCents = 20_000L, occurredAtEpochMs = 4000L, updatedAtEpochMs = 4000L)
            ),
            ledgerMembers = listOf(
                LedgerMember(id = 2L, ledgerId = 1L, name = "Bob", updatedAtEpochMs = 4000L)
            ),
            tombstones = listOf(
                SyncTombstone(SyncEntityType.SAVINGS_GOAL, "2", deletedAtEpochMs = 3500L)
            )
        )

        val merged = SnapshotMerger.merge(local, remote, nowEpochMs = 7000L)
        assertEquals(1, merged.mergedSnapshot.savingsGoals.size)
        assertEquals("旅行（更新）", merged.mergedSnapshot.savingsGoals.first().name)
        assertEquals(2, merged.mergedSnapshot.savingsContributions.size)
        assertEquals(2, merged.mergedSnapshot.ledgerMembers.size)
        assertEquals(1, merged.summary.deletedByTombstoneCount)

        // Schema v5 JSON round-trip
        val raw = JsonBackupCodec.encode(merged.mergedSnapshot)
        val decoded = JsonBackupCodec.decode(raw).getOrThrow()
        assertEquals(5, decoded.schemaVersion)
        assertEquals(1, decoded.savingsGoals.size)
        assertEquals(2, decoded.ledgerMembers.size)
    }

    @Test
    fun `P0 multi-currency balance deltas and zero-delta shared settlement work accurately`() {
        val rates = mapOf(
            "CNY" to CurrencyRate("CNY", "人民币", "¥", 1.0),
            "USD" to CurrencyRate("USD", "美元", "$", 7.20)
        )
        val cnyAcc = Account(id = 1L, name = "人民币卡", type = AccountType.DEBIT_CARD, balanceCents = 100_000L, currencyCode = "CNY")
        val usdAcc = Account(id = 2L, name = "美元卡", type = AccountType.DEBIT_CARD, balanceCents = 10_000L, currencyCode = "USD")
        val accMap = mapOf(1L to cnyAcc, 2L to usdAcc)

        // $10.00 USD expense on CNY account -> -¥72.00
        val fxExpense = Transaction(
            id = 1L,
            type = TransactionType.EXPENSE,
            amountCents = 1_000L,
            currencyCode = "USD",
            categoryId = 1L,
            accountId = 1L,
            occurredAtEpochMs = 1000L
        )
        assertEquals(mapOf(1L to -7_200L), BalanceDeltaCalculator.deltasForInsert(fxExpense, accMap, rates))

        // $10.00 USD transfer from CNY account to USD account -> -¥72.00 on CNY, +$10.00 on USD
        val fxTransfer = Transaction(
            id = 2L,
            type = TransactionType.TRANSFER,
            amountCents = 1_000L,
            currencyCode = "USD",
            accountId = 1L,
            toAccountId = 2L,
            occurredAtEpochMs = 1000L
        )
        assertEquals(mapOf(1L to -7_200L, 2L to 1_000L), BalanceDeltaCalculator.deltasForInsert(fxTransfer, accMap, rates))

        // Shared ledger AA settlement uses same accountId == toAccountId and produces zero personal account delta
        val settlement = Transaction(
            id = 3L,
            ledgerId = 2L,
            type = TransactionType.TRANSFER,
            amountCents = 12_000L,
            accountId = 1L,
            toAccountId = 1L,
            occurredAtEpochMs = 2000L,
            note = "共享账本结算",
            paidByMemberId = 2L,
            splits = listOf(TransactionSplit(memberId = 1L, amountCents = 12_000L))
        )
        assertEquals(null, BalanceDeltaCalculator.validateTransaction(settlement))
        assertEquals(emptyMap<Long, Long>(), BalanceDeltaCalculator.deltasForInsert(settlement, accMap, rates))
    }

    @Test
    fun `P0 SnapshotCryptoCodec binary E2EE and strict envelope detection`() {
        // Plaintext backup whose transaction note mentions SAIFU_E2EE_V1 must NOT be misclassified
        val plainWithKeyword = """{"schemaVersion":5,"exportedAtEpochMs":1,"transactions":[{"note":"SAIFU_E2EE_V1 test"}]}"""
        assertFalse(SnapshotCryptoCodec.isEncryptedEnvelope(plainWithKeyword))

        val jpegPayload = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4, 5)
        val encryptedBytes = SnapshotCryptoCodec.encryptBytes(jpegPayload, "attach-pass").getOrThrow()
        assertTrue(SnapshotCryptoCodec.isEncryptedBinary(encryptedBytes))
        assertFalse(SnapshotCryptoCodec.isEncryptedBinary(jpegPayload))

        val decryptedBytes = SnapshotCryptoCodec.decryptBytes(encryptedBytes, "attach-pass").getOrThrow()
        assertTrue(jpegPayload.contentEquals(decryptedBytes))
        assertTrue(SnapshotCryptoCodec.decryptBytes(encryptedBytes, "wrong-pass").isFailure)
    }

    @Test
    fun `P0 SnapshotMerger handles offline collisions with FK cascade, manual goal reconciliation, and attachment GC`() {
        val localAccount = Account(id = 10L, name = "本地新卡", type = AccountType.DEBIT_CARD, balanceCents = 10_000L, createdAtEpochMs = 1000L, updatedAtEpochMs = 1000L)
        val remoteAccount = Account(id = 10L, name = "远端新卡", type = AccountType.DEBIT_CARD, balanceCents = 20_000L, createdAtEpochMs = 2000L, updatedAtEpochMs = 2000L)
        val hashA = "a".repeat(64)

        val local = BackupSnapshot(
            exportedAtEpochMs = 5000L,
            accounts = DefaultSeedData.defaultAccounts(500L) + localAccount,
            categories = DefaultSeedData.defaultCategories(),
            budgets = emptyList(),
            transactions = listOf(
                Transaction(
                    id = 1L,
                    type = TransactionType.EXPENSE,
                    amountCents = 1_000L,
                    categoryId = 1L,
                    accountId = 10L,
                    occurredAtEpochMs = 1000L,
                    note = "本地支出",
                    createdAtEpochMs = 1000L,
                    updatedAtEpochMs = 1000L
                )
            ),
            savingsGoals = listOf(
                SavingsGoal(id = 1L, name = "旅行", targetAmountCents = 100_000L, savedAmountCents = 10_000L, createdAtEpochMs = 1000L, updatedAtEpochMs = 2000L)
            ),
            savingsContributions = listOf(
                SavingsContribution(id = 1L, goalId = 1L, amountCents = 10_000L, occurredAtEpochMs = 1500L, createdAtEpochMs = 1500L, updatedAtEpochMs = 1500L)
            ),
            attachments = listOf(
                com.saifu.domain.model.AttachmentManifestItem(sha256 = hashA, fileName = "$hashA.jpg", sizeBytes = 123L, updatedAtEpochMs = 1000L)
            )
        )
        val remote = BackupSnapshot(
            exportedAtEpochMs = 6000L,
            accounts = DefaultSeedData.defaultAccounts(500L) + remoteAccount,
            categories = DefaultSeedData.defaultCategories(),
            budgets = emptyList(),
            transactions = listOf(
                Transaction(
                    id = 1L,
                    type = TransactionType.EXPENSE,
                    amountCents = 5_000L,
                    categoryId = 1L,
                    accountId = 10L,
                    occurredAtEpochMs = 2000L,
                    note = "远端支出",
                    createdAtEpochMs = 2000L,
                    updatedAtEpochMs = 2000L
                ),
                Transaction(
                    id = 2L,
                    type = TransactionType.REFUND,
                    amountCents = 1_000L,
                    categoryId = 1L,
                    accountId = 10L,
                    occurredAtEpochMs = 2500L,
                    note = "远端退款",
                    relatedTransactionId = 1L,
                    createdAtEpochMs = 2500L,
                    updatedAtEpochMs = 2500L
                )
            ),
            savingsGoals = listOf(
                SavingsGoal(id = 1L, name = "旅行", targetAmountCents = 100_000L, savedAmountCents = 25_000L, createdAtEpochMs = 1000L, updatedAtEpochMs = 3000L)
            ),
            savingsContributions = listOf(
                SavingsContribution(id = 2L, goalId = 1L, amountCents = 25_000L, occurredAtEpochMs = 3000L, createdAtEpochMs = 3000L, updatedAtEpochMs = 3000L)
            )
        )

        val result = SnapshotMerger.merge(local, remote, nowEpochMs = 7000L)
        val merged = result.mergedSnapshot

        // Both colliding accounts preserved with distinct IDs and remote txs point to remapped account
        assertEquals(DefaultSeedData.defaultAccounts(500L).size + 2, merged.accounts.size)
        val remappedRemoteAcc = merged.accounts.first { it.name == "远端新卡" }
        assertTrue(remappedRemoteAcc.id != 10L)

        // Both colliding transactions preserved, and remote refund cascades relatedTransactionId to remapped remote expense!
        val remoteExp = merged.transactions.first { it.note == "远端支出" }
        val remoteRef = merged.transactions.first { it.note == "远端退款" }
        assertTrue(remoteExp.id != 1L)
        assertEquals(remappedRemoteAcc.id, remoteExp.accountId)
        assertEquals(remoteExp.id, remoteRef.relatedTransactionId)

        // Manual savings goal savedAmountCents reconciled from both contributions (10_000 + 25_000 = 35_000)
        assertEquals(35_000L, merged.savingsGoals.first().savedAmountCents)

        // Orphan attachment manifest item garbage collected when no transaction references it
        assertTrue(merged.attachments.isEmpty())
    }

    @Test
    fun `P0 SharedLedgerCalculator isolates private tombstones and remaps colliding shared room entities`() {
        val sharedLedger = Ledger(id = 2L, name = "合租账本", baseCurrencyCode = "CNY", isShared = true, sharedRoomCode = "ROOM-99")
        val privateTx = Transaction(id = 1L, ledgerId = 1L, type = TransactionType.EXPENSE, amountCents = 3_000L, categoryId = 1L, accountId = 1L, occurredAtEpochMs = 1000L, note = "私密记录", createdAtEpochMs = 1000L, updatedAtEpochMs = 1000L)
        val localSharedTx = Transaction(id = 50L, ledgerId = 2L, type = TransactionType.EXPENSE, amountCents = 2_000L, categoryId = 1L, accountId = 1L, occurredAtEpochMs = 2000L, note = "本地共享", createdAtEpochMs = 2000L, updatedAtEpochMs = 2000L)

        val localFull = BackupSnapshot(
            exportedAtEpochMs = 5000L,
            accounts = DefaultSeedData.defaultAccounts(500L),
            categories = DefaultSeedData.defaultCategories(),
            budgets = emptyList(),
            transactions = listOf(privateTx, localSharedTx),
            ledgers = DefaultSeedData.defaultLedgers(500L) + sharedLedger,
            ledgerMembers = listOf(LedgerMember(id = 1L, ledgerId = 2L, name = "Alice", isOwner = true, createdAtEpochMs = 1000L, updatedAtEpochMs = 1000L)),
            tombstones = listOf(
                SyncTombstone(SyncEntityType.TRANSACTION, "99", deletedAtEpochMs = 4000L, ledgerId = 1L),
                SyncTombstone(SyncEntityType.TRANSACTION, "88", deletedAtEpochMs = 4000L, ledgerId = 2L)
            )
        )

        // Extract must NOT leak private ledger 1 tombstone
        val extracted = SharedLedgerCalculator.extractSharedLedgerSnapshot(localFull, ledgerId = 2L, nowEpochMs = 5500L)
        assertEquals(1, extracted.tombstones.size)
        assertEquals("88", extracted.tombstones.first().entityKey)

        // Remote room has a tombstone for id=1 (different user's deleted room tx) AND a new member+tx colliding with local id=1 / id=50
        val remoteRoom = BackupSnapshot(
            exportedAtEpochMs = 6000L,
            accounts = emptyList(),
            categories = DefaultSeedData.defaultCategories(),
            budgets = emptyList(),
            transactions = listOf(
                Transaction(
                    id = 50L,
                    ledgerId = 2L,
                    type = TransactionType.EXPENSE,
                    amountCents = 4_000L,
                    categoryId = 1L,
                    accountId = 1L,
                    occurredAtEpochMs = 3000L,
                    note = "室友共享",
                    paidByMemberId = 1L,
                    splits = listOf(TransactionSplit(memberId = 1L, amountCents = 4_000L)),
                    createdAtEpochMs = 3000L,
                    updatedAtEpochMs = 3000L
                )
            ),
            ledgers = listOf(sharedLedger),
            ledgerMembers = listOf(LedgerMember(id = 1L, ledgerId = 2L, name = "Bob", createdAtEpochMs = 2500L, updatedAtEpochMs = 2500L)),
            tombstones = listOf(SyncTombstone(SyncEntityType.TRANSACTION, "1", deletedAtEpochMs = 5000L))
        )

        val merged = SharedLedgerCalculator.mergeSharedLedgerSnapshot(localFull, remoteRoom, ledgerId = 2L, nowEpochMs = 7000L).mergedSnapshot
        // Private ledger 1 tx with id=1 MUST survive remote room's tombstone for id=1!
        assertTrue(merged.transactions.any { it.id == 1L && it.ledgerId == 1L && it.note == "私密记录" })
        // Both colliding shared txs and both colliding members preserved, and Bob's tx paidByMemberId points to Bob's remapped ID
        assertEquals(2, merged.transactions.count { it.ledgerId == 2L })
        assertEquals(2, merged.ledgerMembers.count { it.ledgerId == 2L })
        val bob = merged.ledgerMembers.first { it.name == "Bob" }
        val bobTx = merged.transactions.first { it.note == "室友共享" }
        assertEquals(bob.id, bobTx.paidByMemberId)
        assertEquals(bob.id, bobTx.splits.first().memberId)
        // Account 1 balance reconciled with newly added 4_000L expense
        val origAcc1Bal = localFull.accounts.first { it.id == 1L }.balanceCents
        val newAcc1Bal = merged.accounts.first { it.id == 1L }.balanceCents
        assertEquals(origAcc1Bal - 4_000L, newAcc1Bal)
    }
}
