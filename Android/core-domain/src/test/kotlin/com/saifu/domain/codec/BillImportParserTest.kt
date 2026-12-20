package com.saifu.domain.codec

import com.saifu.domain.model.BillImportSource
import com.saifu.domain.model.Category
import com.saifu.domain.model.CategoryType
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class BillImportParserTest {

    private val categories = listOf(
        Category(1L, "餐饮", CategoryType.EXPENSE, "restaurant", "#E53935"),
        Category(2L, "交通", CategoryType.EXPENSE, "directions_car", "#1E88E5"),
        Category(3L, "工资", CategoryType.INCOME, "payments", "#43A047")
    )

    @Test
    fun `parses WeChat CSV with auto-categorization and externalId deduplication`() {
        val wechatCsv = """
            微信支付账单明细
            ----------------------微信支付账单明细列表--------------------
            交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注
            2026-04-01 12:30:00,商户消费,星巴克咖啡,拿铁,支出,¥35.50,零钱,支付成功,WX10001,M10001,/
            2026-04-02 08:15:00,商户消费,滴滴出行,快车,支出,¥22.00,零钱,支付成功,WX10002,M10002,/
            2026-04-02 09:00:00,转账,公司财务,工资发放,收入,¥12000.00,零钱,已存入零钱,WX10003,M10003,/
        """.trimIndent()

        val existing = listOf(
            Transaction(
                id = 10L,
                type = TransactionType.EXPENSE,
                amountCents = 3550L,
                categoryId = 1L,
                accountId = 1L,
                occurredAtEpochMs = 0L,
                externalId = "wechat:WX10001"
            )
        )

        val result = BillImportParser.parseCsv(
            rawText = wechatCsv,
            categories = categories,
            existingTransactions = existing,
            zoneId = ZoneId.of("Asia/Shanghai")
        )

        assertEquals(BillImportSource.WECHAT, result.source)
        assertEquals(3, result.items.size)
        assertEquals(1, result.duplicateCount)

        // First item is duplicate by externalId and auto-categorized to 餐饮
        assertTrue(result.items[0].isDuplicate)
        assertEquals(3550L, result.items[0].amountCents)
        assertEquals(1L, result.items[0].suggestedCategoryId)

        // Second item is not duplicate and auto-categorized to 交通
        assertFalse(result.items[1].isDuplicate)
        assertEquals(2200L, result.items[1].amountCents)
        assertEquals(2L, result.items[1].suggestedCategoryId)

        // Third item is income and auto-categorized to 工资
        assertEquals(TransactionType.INCOME, result.items[2].type)
        assertEquals(1200000L, result.items[2].amountCents)
        assertEquals(3L, result.items[2].suggestedCategoryId)
    }

    @Test
    fun `parses Alipay CSV and skips non-income-expense rows`() {
        val alipayCsv = """
            支付宝交易记录明细查询
            交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注
            2026-04-05 19:20:00,餐饮美食,海底捞,hdl@alipay.com,晚餐,支出,268.00,余额宝,交易成功,ALI20001,S20001,
            2026-04-05 20:00:00,转账,自己,me@alipay.com,余额宝转入,不计收支,500.00,银行卡,交易成功,ALI20002,S20002,
        """.trimIndent()

        val result = BillImportParser.parseCsv(
            rawText = alipayCsv,
            categories = categories,
            existingTransactions = emptyList(),
            zoneId = ZoneId.of("Asia/Shanghai")
        )

        assertEquals(BillImportSource.ALIPAY, result.source)
        assertEquals(1, result.items.size)
        assertEquals(1, result.skippedCount)
        assertEquals(26800L, result.items[0].amountCents)
        assertEquals(1L, result.items[0].suggestedCategoryId)
        assertEquals("alipay:ALI20001", result.items[0].externalId)
    }
}
