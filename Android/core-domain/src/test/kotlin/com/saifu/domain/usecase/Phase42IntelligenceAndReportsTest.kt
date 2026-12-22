package com.saifu.domain.usecase

import com.saifu.domain.codec.BillImportParser
import com.saifu.domain.model.Account
import com.saifu.domain.model.AccountType
import com.saifu.domain.model.BillImportSource
import com.saifu.domain.model.CustomCsvMappingTemplate
import com.saifu.domain.model.QuickCaptureSource
import com.saifu.domain.model.Tag
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionType
import com.saifu.domain.seed.DefaultSeedData
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase42IntelligenceAndReportsTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val nowMs: Long = LocalDate.of(2026, 12, 22).atTime(14, 30).atZone(zone).toInstant().toEpochMilli()

    private val categories = DefaultSeedData.defaultCategories()
    private val accounts = listOf(
        Account(id = 1L, name = "微信零钱", type = AccountType.DIGITAL_WALLET, currencyCode = "CNY"),
        Account(id = 2L, name = "支付宝", type = AccountType.DIGITAL_WALLET, currencyCode = "CNY"),
        Account(id = 3L, name = "招行储蓄卡", type = AccountType.DEBIT_CARD, currencyCode = "CNY"),
        Account(id = 4L, name = "招行信用卡", type = AccountType.CREDIT_CARD, currencyCode = "CNY"),
        Account(id = 5L, name = "现金", type = AccountType.CASH, currencyCode = "CNY")
    )
    private val tags = listOf(
        Tag(id = 10L, name = "旅行"),
        Tag(id = 11L, name = "报销"),
        Tag(id = 12L, name = "数码")
    )
    private val rates = DefaultSeedData.defaultCurrencyRates(nowMs)

    @Test
    fun quickPhraseParsesMultiCurrencyTagsAndRelativeDate() {
        val parsed = QuickBookkeepingParser.parseQuickPhrase(
            phrase = "昨天东京拉面 1500日元 招行信用卡 #旅行 #日本",
            categories = categories,
            accounts = accounts,
            source = QuickCaptureSource.VOICE_INPUT,
            nowEpochMs = nowMs,
            tags = tags,
            currencyRates = rates,
            zoneId = zone
        )
        assertNotNull(parsed)
        assertEquals(TransactionType.EXPENSE, parsed!!.type)
        assertEquals(150_000L, parsed.amountCents)
        assertEquals("JPY", parsed.currencyCode)
        assertEquals(4L, parsed.suggestedAccountId)
        assertTrue(parsed.suggestedTagIds.contains(10L))
        assertTrue(parsed.suggestedTagNames.contains("旅行"))
        assertTrue(parsed.suggestedTagNames.contains("日本"))

        val parsedDate = Instant.ofEpochMilli(parsed.occurredAtEpochMs!!).atZone(zone).toLocalDate()
        assertEquals(LocalDate.of(2026, 12, 21), parsedDate)
    }

    @Test
    fun quickPhraseParsesTransferAndCreditRepayment() {
        val transfer = QuickBookkeepingParser.parseQuickPhrase(
            phrase = "微信转招行储蓄卡 500",
            categories = categories,
            accounts = accounts,
            source = QuickCaptureSource.MANUAL_TEXT,
            nowEpochMs = nowMs,
            tags = tags,
            zoneId = zone
        )
        assertNotNull(transfer)
        assertEquals(TransactionType.TRANSFER, transfer!!.type)
        assertEquals(50_000L, transfer.amountCents)
        assertEquals(1L, transfer.suggestedAccountId)
        assertEquals(3L, transfer.suggestedToAccountId)

        val repay = QuickBookkeepingParser.parseQuickPhrase(
            phrase = "招行储蓄卡还信用卡 3000",
            categories = categories,
            accounts = accounts,
            source = QuickCaptureSource.MANUAL_TEXT,
            nowEpochMs = nowMs,
            tags = tags,
            zoneId = zone
        )
        assertNotNull(repay)
        assertEquals(TransactionType.TRANSFER, repay!!.type)
        assertEquals(300_000L, repay.amountCents)
        assertEquals(3L, repay.suggestedAccountId)
        assertEquals(4L, repay.suggestedToAccountId)
    }

    @Test
    fun quickPhraseParsesInstallmentAndExplicitDateAndUsd() {
        val installment = QuickBookkeepingParser.parseQuickPhrase(
            phrase = "3月15日 买笔记本 9600 招行信用卡 分12期 每期手续费15 #数码",
            categories = categories,
            accounts = accounts,
            source = QuickCaptureSource.VOICE_INPUT,
            nowEpochMs = nowMs,
            tags = tags,
            currencyRates = rates,
            zoneId = zone
        )
        assertNotNull(installment)
        assertEquals(TransactionType.EXPENSE, installment!!.type)
        assertEquals(960_000L, installment.amountCents)
        assertEquals(12, installment.installmentPeriods)
        assertEquals(1_500L, installment.installmentFeePerPeriodCents)
        assertEquals(4L, installment.suggestedAccountId)
        assertTrue(installment.suggestedTagIds.contains(12L))
        val date = Instant.ofEpochMilli(installment.occurredAtEpochMs!!).atZone(zone).toLocalDate()
        assertEquals(LocalDate.of(2026, 3, 15), date)

        val usd = QuickBookkeepingParser.parseQuickPhrase(
            phrase = "7-11 买咖啡 $4.50",
            categories = categories,
            accounts = accounts,
            nowEpochMs = nowMs,
            currencyRates = rates,
            zoneId = zone
        )
        assertNotNull(usd)
        assertEquals("USD", usd!!.currencyCode)
        assertEquals(450L, usd.amountCents)
    }

    @Test
    fun receiptOcrParserExtractsPaperReceiptTotalNotSubtotalOrChange() {
        val receipt = """
            欢迎光临
            盒马鲜生(望京店)
            时间：2026-12-20 18:32:10
            有机牛奶 x1 19.90
            进口牛排 68.00
            车厘子 45.00
            小计：132.90
            优惠立减：-12.00
            实付金额：¥120.90
            支付方式：微信支付
            找零：0.00
            订单号：20261220987654321
        """.trimIndent()

        val result = ReceiptOcrParser.parse(
            rawText = receipt,
            categories = categories,
            accounts = accounts,
            tags = tags,
            currencyRates = rates,
            nowEpochMs = nowMs,
            zoneId = zone
        )
        assertNotNull(result)
        assertEquals(12_090L, result!!.parsed.amountCents)
        assertEquals(TransactionType.EXPENSE, result.parsed.type)
        assertEquals("CNY", result.parsed.currencyCode)
        assertTrue(result.merchant.contains("盒马鲜生"))
        assertEquals(1L, result.parsed.suggestedAccountId)
        assertTrue(result.candidateAmountsCents.contains(12_090L))
        assertTrue(result.lineItems.size >= 2)
        assertNotNull(result.occurredAtEpochMs)
        val dt = Instant.ofEpochMilli(result.occurredAtEpochMs!!).atZone(zone).toLocalDate()
        assertEquals(LocalDate.of(2026, 12, 20), dt)
    }

    @Test
    fun receiptOcrParserHandlesPaymentScreenshotUsdAndRefund() {
        val wechatShot = """
            账单详情
            瑞幸咖啡(国贸店)
            -18.90
            当前状态 支付成功
            支付时间 2026-12-21 09:15:00
            支付方式 微信零钱
        """.trimIndent()
        val shotResult = ReceiptOcrParser.parse(
            rawText = wechatShot,
            categories = categories,
            accounts = accounts,
            nowEpochMs = nowMs,
            zoneId = zone
        )
        assertNotNull(shotResult)
        assertEquals(1_890L, shotResult!!.parsed.amountCents)
        assertEquals(TransactionType.EXPENSE, shotResult.parsed.type)
        assertTrue(shotResult.merchant.contains("瑞幸咖啡"))

        val usdReceipt = """
            Blue Bottle Coffee
            2026-12-19 10:10
            Latte $5.75
            Subtotal $5.75
            Tax $0.50
            Grand Total $6.25
        """.trimIndent()
        val usdResult = ReceiptOcrParser.parse(
            rawText = usdReceipt,
            categories = categories,
            accounts = accounts,
            currencyRates = rates,
            nowEpochMs = nowMs,
            zoneId = zone
        )
        assertNotNull(usdResult)
        assertEquals("USD", usdResult!!.parsed.currencyCode)
        assertEquals(625L, usdResult.parsed.amountCents)

        val refundShot = """
            账单详情
            商户名称：某电商平台
            退款成功
            +89.00
            支付宝余额
        """.trimIndent()
        val refundResult = ReceiptOcrParser.parse(
            rawText = refundShot,
            categories = categories,
            accounts = accounts,
            nowEpochMs = nowMs,
            zoneId = zone
        )
        assertNotNull(refundResult)
        assertEquals(TransactionType.REFUND, refundResult!!.parsed.type)
        assertEquals(8_900L, refundResult.parsed.amountCents)
    }

    @Test
    fun advancedAnalyticsBuildsQuarterlyRangeHeatmapNetWorthAndSankey() {
        fun ms(y: Int, m: Int, d: Int): Long =
            LocalDate.of(y, m, d).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

        val rateMap = rates.associateBy { it.currencyCode }
        val testAccounts = listOf(
            Account(id = 1L, name = "储蓄卡", type = AccountType.DEBIT_CARD, balanceCents = 126_000L, currencyCode = "CNY", includeInNetWorth = true),
            Account(id = 2L, name = "信用卡", type = AccountType.CREDIT_CARD, balanceCents = -10_000L, currencyCode = "CNY", includeInNetWorth = true)
        )
        val txs = listOf(
            Transaction(id = 1L, type = TransactionType.INCOME, amountCents = 50_000L, currencyCode = "CNY", categoryId = 101L, accountId = 1L, occurredAtEpochMs = ms(2026, 10, 5), note = "工资"),
            Transaction(id = 2L, type = TransactionType.EXPENSE, amountCents = 10_000L, currencyCode = "CNY", categoryId = 1L, accountId = 1L, occurredAtEpochMs = ms(2026, 11, 10), note = "聚餐"),
            Transaction(id = 3L, type = TransactionType.EXPENSE, amountCents = 20_000L, currencyCode = "CNY", categoryId = 2L, accountId = 2L, occurredAtEpochMs = ms(2026, 11, 20), note = "机票"),
            Transaction(id = 4L, type = TransactionType.EXPENSE, amountCents = 5_000L, currencyCode = "CNY", categoryId = 1L, accountId = 1L, occurredAtEpochMs = ms(2026, 12, 5), note = "火锅"),
            Transaction(id = 5L, type = TransactionType.REFUND, amountCents = 1_000L, currencyCode = "CNY", categoryId = 1L, accountId = 1L, relatedTransactionId = 4L, occurredAtEpochMs = ms(2026, 12, 5), note = "优惠退款"),
            Transaction(id = 6L, type = TransactionType.TRANSFER, amountCents = 10_000L, currencyCode = "CNY", categoryId = null, accountId = 1L, toAccountId = 2L, occurredAtEpochMs = ms(2026, 12, 15), note = "还信用卡")
        )

        // 1. Quarterly statistics (Q4 2026)
        val q4 = LedgerAnalytics.buildQuarterlyStatistics(
            transactions = txs,
            categories = categories,
            year = 2026,
            quarter = 4,
            targetType = TransactionType.EXPENSE,
            zoneId = zone,
            baseCurrencyCode = "CNY",
            rates = rateMap
        )
        assertEquals(34_000L, q4.totalAmountCents)
        assertEquals(3, q4.trendBuckets.size)
        assertEquals(0L, q4.trendBuckets[0].amountCents)
        assertEquals(30_000L, q4.trendBuckets[1].amountCents)
        assertEquals(4_000L, q4.trendBuckets[2].amountCents)

        // 2. Adaptive range statistics (daily, weekly, monthly)
        val shortRange = LedgerAnalytics.buildRangeStatistics(
            transactions = txs,
            categories = categories,
            startDate = LocalDate.of(2026, 12, 1),
            endDateInclusive = LocalDate.of(2026, 12, 10),
            targetType = TransactionType.EXPENSE,
            zoneId = zone
        )
        assertEquals(10, shortRange.trendBuckets.size)
        assertEquals(4_000L, shortRange.totalAmountCents)

        val midRange = LedgerAnalytics.buildRangeStatistics(
            transactions = txs,
            categories = categories,
            startDate = LocalDate.of(2026, 10, 1),
            endDateInclusive = LocalDate.of(2026, 12, 20),
            targetType = TransactionType.EXPENSE,
            zoneId = zone
        )
        assertEquals(12, midRange.trendBuckets.size)
        assertEquals(34_000L, midRange.totalAmountCents)

        val longRange = LedgerAnalytics.buildRangeStatistics(
            transactions = txs,
            categories = categories,
            startDate = LocalDate.of(2026, 1, 1),
            endDateInclusive = LocalDate.of(2026, 12, 31),
            targetType = TransactionType.EXPENSE,
            zoneId = zone
        )
        assertEquals(12, longRange.trendBuckets.size)

        // 3. Annual Heatmap
        val heatmap = LedgerAnalytics.buildAnnualHeatmap(year = 2026, transactions = txs, zoneId = zone)
        assertEquals(365, heatmap.cells.size)
        assertEquals(34_000L, heatmap.totalExpenseCents)
        assertEquals(50_000L, heatmap.totalIncomeCents)
        assertEquals(20_000L, heatmap.maxDailyExpenseCents)
        assertEquals(5, heatmap.activeDaysCount)
        val dec5 = heatmap.cells.first { it.dateIso == "2026-12-05" }
        assertEquals(4_000L, dec5.expenseCents)
        assertTrue(dec5.expenseLevel >= 1)

        // 4. Net Worth historical rollback trend
        val trend = LedgerAnalytics.buildNetWorthTrend(
            accounts = testAccounts,
            allTransactions = txs,
            endYearMonth = YearMonth.of(2026, 12),
            monthsCount = 4,
            zoneId = zone,
            baseCurrencyCode = "CNY",
            rates = rateMap
        )
        assertEquals(4, trend.size)
        assertEquals(100_000L, trend[0].netWorthCents)
        assertEquals(150_000L, trend[1].netWorthCents)
        assertEquals(140_000L, trend[2].assetsCents)
        assertEquals(20_000L, trend[2].liabilitiesCents)
        assertEquals(120_000L, trend[2].netWorthCents)
        assertEquals(126_000L, trend[3].assetsCents)
        assertEquals(10_000L, trend[3].liabilitiesCents)
        assertEquals(116_000L, trend[3].netWorthCents)

        // 5. Cash Flow Sankey (surplus & deficit)
        val sankey = LedgerAnalytics.buildCashFlowSankey(transactions = txs, categories = categories)
        assertEquals(50_000L, sankey.totalIncomeCents)
        assertEquals(34_000L, sankey.totalExpenseCents)
        assertEquals(16_000L, sankey.netSurplusCents)
        assertTrue(sankey.nodes.any { it.id == "pool" && it.amountCents == 50_000L })
        assertTrue(sankey.nodes.any { it.id == "out_surplus" && it.amountCents == 16_000L })

        val deficitSankey = LedgerAnalytics.buildCashFlowSankey(transactions = txs.drop(1), categories = categories)
        assertTrue(deficitSankey.nodes.any { it.id == "in_deficit" && it.amountCents == 34_000L })
    }

    @Test
    fun billImportParserSupportsAppleCardBankCsvBankPdfAndCustomTemplates() {
        // 1. Apple Card CSV
        val appleCardCsv = """
            Transaction Date,Clearing Date,Description,Merchant,Category,Type,Amount (USD),Purchased By
            12/15/2026,12/16/2026,STARBUCKS STORE 123,Starbucks,Food & Drink,Purchase,6.50,Alice
            12/16/2026,12/16/2026,ACH DEPOSIT INTERNET TRANSFER,Apple Card Payment,Payment,Payment,-500.00,Alice
            12/18/2026,12/19/2026,APPLE STORE REFUND,Apple Store,Other,Credit,-12.00,Alice
        """.trimIndent()
        val appleRes = BillImportParser.parseCsv(appleCardCsv, categories, emptyList(), zone)
        assertEquals(BillImportSource.APPLE_CARD, appleRes.source)
        assertEquals(2, appleRes.items.size)
        assertEquals(1, appleRes.skippedCount)
        assertEquals(TransactionType.EXPENSE, appleRes.items[0].type)
        assertEquals(650L, appleRes.items[0].amountCents)
        assertEquals("USD", appleRes.items[0].currencyCode)
        assertEquals(TransactionType.INCOME, appleRes.items[1].type)
        assertEquals(1_200L, appleRes.items[1].amountCents)

        // 2. Bank Statement CSV (split debit/credit + compact YYYYMMDD dates)
        val bankCsv = """
            招商银行交易流水明细
            交易日期,货币,交易摘要,对方户名,支出金额,收入金额,余额
            20261210,人民币,消费,山姆会员商店,328.50,,10500.00
            20261211,人民币,代发工资,某科技有限公司,,18000.00,28500.00
        """.trimIndent()
        val bankRes = BillImportParser.parseCsv(bankCsv, categories, emptyList(), zone)
        assertEquals(BillImportSource.BANK_CSV, bankRes.source)
        assertEquals(2, bankRes.items.size)
        assertEquals(TransactionType.EXPENSE, bankRes.items[0].type)
        assertEquals(32_850L, bankRes.items[0].amountCents)
        assertEquals("CNY", bankRes.items[0].currencyCode)
        assertEquals(TransactionType.INCOME, bankRes.items[1].type)
        assertEquals(1_800_000L, bankRes.items[1].amountCents)

        // 3. Bank PDF text
        val pdfText = """
            中国工商银行历史明细清单
            起止日期：2026-12-01 至 2026-12-20
            2026-12-03 银联消费 美团外卖 -45.80 12345.20
            2026-12-05 代发薪资 工资入账 +15,000.00 27,345.20
            本期合计 支出 45.80 收入 15000.00
        """.trimIndent()
        val pdfRes = BillImportParser.parseBankPdfText(pdfText, categories, emptyList(), zoneId = zone)
        assertEquals(BillImportSource.BANK_PDF, pdfRes.source)
        assertEquals(2, pdfRes.items.size)
        assertEquals(TransactionType.EXPENSE, pdfRes.items[0].type)
        assertEquals(4_580L, pdfRes.items[0].amountCents)
        assertEquals(TransactionType.INCOME, pdfRes.items[1].type)
        assertEquals(1_500_000L, pdfRes.items[1].amountCents)

        // 4. Custom CSV inspect + template parsing
        val customCsv = """
            # Exported from Travel App
            When,Place,Cost,Curr,Memo
            2026-12-18,Ichiran Ramen,-1800.00,JPY,Dinner
            2026-12-19,Tax Refund,350.00,JPY,Airport
        """.trimIndent()
        val preview = BillImportParser.inspectCsvTable(customCsv)
        assertEquals(1, preview.headerRowIndex)
        assertEquals(5, preview.headers.size)
        assertEquals(2, preview.totalDataRows)

        val template = CustomCsvMappingTemplate(
            id = "travel-jpy",
            name = "日本旅行模板",
            headerRowIndex = preview.headerRowIndex,
            dateColumnIndex = 0,
            amountColumnIndex = 2,
            counterpartyColumnIndex = 1,
            descriptionColumnIndex = 4,
            currencyColumnIndex = 3,
            defaultCurrencyCode = "JPY",
            positiveAmountIsExpense = false
        )
        val customRes = BillImportParser.parseWithCustomTemplate(customCsv, template, categories, emptyList(), zone)
        assertEquals(BillImportSource.CUSTOM_CSV, customRes.source)
        assertEquals(2, customRes.items.size)
        assertEquals(TransactionType.EXPENSE, customRes.items[0].type)
        assertEquals(180_000L, customRes.items[0].amountCents)
        assertEquals("JPY", customRes.items[0].currencyCode)
        assertEquals(TransactionType.INCOME, customRes.items[1].type)
        assertEquals(35_000L, customRes.items[1].amountCents)
    }
}
