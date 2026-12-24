package com.saifu.domain.usecase

import com.saifu.domain.codec.BillImportParser
import com.saifu.domain.codec.ExchangeRateParser
import com.saifu.domain.model.Account
import com.saifu.domain.model.AccountType
import com.saifu.domain.model.CurrencyRate
import com.saifu.domain.model.InstallmentPlan
import com.saifu.domain.model.InstallmentStatus
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionType
import com.saifu.domain.seed.DefaultSeedData
import com.saifu.domain.util.CurrencyConverter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class DomainParityRegressionTest {

    @Test
    fun `M1 BillImportParser handles HK$ currency, NaN safety, case-insensitive bank headers, and multiline quoted CSV`() {
        val categories = DefaultSeedData.defaultCategories()
        val zone = ZoneId.of("Asia/Shanghai")

        // 1. Multi-line quoted CSV note + case-insensitive English headers + HK$ amount
        val bankCsv = """
            transaction date,description,amount,currency
            2026-04-01,"Pacific Coffee
            Central Branch","-HK$120.50",HKD
            2026-04-02,"Corrupt NaN Row","NaN",USD
            2026-04-03,"Corrupt Inf Row","Infinity",USD
        """.trimIndent()

        val result = BillImportParser.parseCsv(bankCsv, categories, emptyList(), zone)
        assertNull(result.errorMessage)
        assertEquals(1, result.items.size)
        assertEquals(2, result.skippedCount)
        assertEquals(12_050L, result.items[0].amountCents)
        assertEquals("HKD", result.items[0].currencyCode)
        assertTrue(result.items[0].note.contains("Pacific Coffee"))

        // 2. Bank PDF line with HK$ must classify as HKD, not USD
        val pdfText = """
            HSBC Hong Kong Statement
            2026-04-05 香港宽带月费 -HK$288.00
        """.trimIndent()
        val pdfRes = BillImportParser.parseBankPdfText(pdfText, categories, emptyList(), zoneId = zone)
        assertEquals(1, pdfRes.items.size)
        assertEquals("HKD", pdfRes.items[0].currencyCode)
        assertEquals(28_800L, pdfRes.items[0].amountCents)
        // Category should match DefaultSeedData "住房" (M2)
        assertEquals("住房", pdfRes.items[0].suggestedCategoryName)
    }

    @Test
    fun `M2 QuickBookkeepingParser maps housing and study keywords to DefaultSeedData names`() {
        val categories = DefaultSeedData.defaultCategories()
        val accounts = DefaultSeedData.defaultAccounts(0L)

        val rentParsed = QuickBookkeepingParser.parseQuickPhrase("房租 3200", categories, accounts)
        assertNotNull(rentParsed)
        assertEquals("住房", rentParsed!!.suggestedCategoryName)

        val studyParsed = QuickBookkeepingParser.parseQuickPhrase("买书 88", categories, accounts)
        assertNotNull(studyParsed)
        assertEquals("学习", studyParsed!!.suggestedCategoryName)
    }

    @Test
    fun `M3 InstallmentCalculator safely handles corrupt periods and computes FX-aware summary`() {
        val corruptZero = InstallmentPlan(
            id = 1L, name = "Corrupt0", accountId = 1L, categoryId = 1L,
            totalPrincipalCents = 10_000L, totalPeriods = 0, completedPeriods = 0,
            feePerPeriodCents = 100L, startDateIso = "bad-date", nextDueDateIso = "bad-date",
            status = InstallmentStatus.ACTIVE
        )
        val corruptNeg = corruptZero.copy(id = 2L, totalPeriods = 3, completedPeriods = -2)

        assertEquals(0L, InstallmentCalculator.periodPrincipalCents(corruptZero, 1))
        assertEquals(0L, InstallmentCalculator.remainingPrincipalCents(corruptZero))
        assertNull(InstallmentCalculator.nextPeriodNumber(corruptZero))
        assertEquals(10_000L, InstallmentCalculator.remainingPrincipalCents(corruptNeg))
        assertEquals(1, InstallmentCalculator.nextPeriodNumber(corruptNeg))
        assertNotNull(InstallmentCalculator.dueDateForPeriod("not-a-date", 2))

        // FX-aware summary: 1 CNY plan (¥600 rem) + 1 USD plan ($100 rem @ 7.20 = ¥720) -> ¥1,320
        val accountsById = mapOf(
            1L to Account(id = 1L, name = "人民币卡", type = AccountType.CREDIT_CARD, currencyCode = "CNY"),
            2L to Account(id = 2L, name = "美元卡", type = AccountType.CREDIT_CARD, currencyCode = "USD")
        )
        val rates = mapOf(
            "USD" to CurrencyRate("USD", "美元", "$", 7.20)
        )
        val cnyPlan = InstallmentPlan(
            id = 10L, name = "CNY Plan", accountId = 1L, categoryId = 1L,
            totalPrincipalCents = 60_000L, totalPeriods = 6, completedPeriods = 0,
            feePerPeriodCents = 0L, startDateIso = "2026-04-01", nextDueDateIso = "2026-04-01"
        )
        val usdPlan = InstallmentPlan(
            id = 11L, name = "USD Plan", accountId = 2L, categoryId = 1L,
            totalPrincipalCents = 10_000L, totalPeriods = 2, completedPeriods = 0,
            feePerPeriodCents = 0L, startDateIso = "2026-04-01", nextDueDateIso = "2026-04-01"
        )
        val fxSummary = InstallmentCalculator.summarize(
            plans = listOf(cnyPlan, usdPlan),
            accountsById = accountsById,
            rates = rates,
            baseCurrencyCode = "CNY"
        )
        assertEquals(2, fxSummary.activePlanCount)
        assertEquals(132_000L, fxSummary.remainingPrincipalCents)
        assertEquals(46_000L, fxSummary.nextPeriodTotalCents) // ¥100 + $50*7.2 = ¥460
    }

    @Test
    fun `M4 BalanceDeltaCalculator validateRefundOffset formats remaining amount in expense currency`() {
        val usdExpense = Transaction(
            id = 10L,
            type = TransactionType.EXPENSE,
            amountCents = 5_000L,
            currencyCode = "USD",
            categoryId = 1L,
            accountId = 1L,
            occurredAtEpochMs = 1_700_000_000_000L
        )
        val err = BalanceDeltaCalculator.validateRefundOffset(
            originalExpense = usdExpense,
            existingOffsets = emptyList(),
            newOffsetAmountCents = 6_000L
        )
        assertNotNull(err)
        assertTrue(err!!.contains("$50.00"))
    }

    @Test
    fun `M5 ExchangeRateParser ignores non-finite and invalid rate entries`() {
        val existing = CurrencyConverter.defaultCurrencies()
        val payload = """
            {
              "result": "success",
              "base_code": "CNY",
              "rates": {
                "CNY": 1,
                "USD": 0.14,
                "EUR": "NaN",
                "GBP": "Infinity",
                "JPY": true
              }
            }
        """.trimIndent()
        val res = ExchangeRateParser.parseAndMerge(payload, existing, "test", 1000L).getOrThrow()
        assertEquals(1, res.updatedCount)
        val usd = res.mergedRates.first { it.currencyCode == "USD" }
        val jpy = res.mergedRates.first { it.currencyCode == "JPY" }
        assertTrue(usd.rateToCny > 7.0)
        assertEquals(0.048, jpy.rateToCny, 0.0001)
    }

    @Test
    fun `M6 ReceiptOcrParser extracts integer Euro and Pound totals`() {
        val categories = DefaultSeedData.defaultCategories()
        val accounts = DefaultSeedData.defaultAccounts(0L)
        val eurReceipt = """
            Boulangerie Paris
            €45
            2026-04-01 12:30
        """.trimIndent()
        val parsedEur = ReceiptOcrParser.parse(eurReceipt, categories, accounts, zoneId = ZoneId.of("UTC"))
        assertNotNull(parsedEur)
        assertEquals(4_500L, parsedEur!!.parsed.amountCents)
        assertEquals("EUR", parsedEur.parsed.currencyCode)

        val gbpReceipt = """
            London Cafe
            £18
            2026-04-01 15:10
        """.trimIndent()
        val parsedGbp = ReceiptOcrParser.parse(gbpReceipt, categories, accounts, zoneId = ZoneId.of("UTC"))
        assertNotNull(parsedGbp)
        assertEquals(1_800L, parsedGbp!!.parsed.amountCents)
        assertEquals("GBP", parsedGbp.parsed.currencyCode)
    }

    @Test
    fun `M7 CurrencyConverter rounds negative half-cent amounts symmetrically away from zero`() {
        val rates = mapOf(
            "USD" to CurrencyRate("USD", "美元", "$", 1.5)
        )
        // 5 cents * 1.5 = 7.5 -> +8 cents; -5 cents * 1.5 = -7.5 -> -8 cents (parity with Swift)
        assertEquals(8L, CurrencyConverter.convertCents(5L, "USD", "CNY", rates))
        assertEquals(-8L, CurrencyConverter.convertCents(-5L, "USD", "CNY", rates))
    }

    @Test
    fun `M8 SnapshotMerger extractAttachmentHash supports encrypted suffixes, trailing slashes, and ASCII-only extensions`() {
        val hash = "a".repeat(64)
        assertEquals(hash, SnapshotMerger.extractAttachmentHash("$hash.jpg"))
        assertEquals(hash, SnapshotMerger.extractAttachmentHash("$hash.jpg.enc"))
        assertEquals(hash, SnapshotMerger.extractAttachmentHash("/var/mobile/attachments/$hash.jpg/"))
        assertNull(SnapshotMerger.extractAttachmentHash("$hash.中文"))
        assertNull(SnapshotMerger.extractAttachmentHash("$hash."))
        assertNull(SnapshotMerger.extractAttachmentHash("$hash.a.b.c"))
    }
}
