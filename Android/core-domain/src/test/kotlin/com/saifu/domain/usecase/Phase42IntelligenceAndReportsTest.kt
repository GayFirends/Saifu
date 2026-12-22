package com.saifu.domain.usecase

import com.saifu.domain.model.Account
import com.saifu.domain.model.AccountType
import com.saifu.domain.model.QuickCaptureSource
import com.saifu.domain.model.Tag
import com.saifu.domain.model.TransactionType
import com.saifu.domain.seed.DefaultSeedData
import java.time.Instant
import java.time.LocalDate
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
}
