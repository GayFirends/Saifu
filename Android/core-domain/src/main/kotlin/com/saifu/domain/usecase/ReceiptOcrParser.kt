package com.saifu.domain.usecase

import com.saifu.domain.model.Account
import com.saifu.domain.model.Category
import com.saifu.domain.model.CurrencyRate
import com.saifu.domain.model.QuickCaptureSource
import com.saifu.domain.model.QuickParsedTransaction
import com.saifu.domain.model.ReceiptLineItem
import com.saifu.domain.model.ReceiptOcrResult
import com.saifu.domain.model.Tag
import com.saifu.domain.model.TransactionType
import com.saifu.domain.util.CurrencyConverter
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.roundToLong

/**
 * Privacy-first, pure-domain receipt & payment-screenshot OCR post-processor.
 * Converts raw multi-line OCR text (from ML Kit on Android or Vision on Apple) into a
 * structured [ReceiptOcrResult] with scored final amount, candidate amounts, merchant,
 * date/time, currency, line items, category, account, and tags.
 *
 * Mirrored 1:1 in Swift SaifuCore (ReceiptOcrParser.swift).
 */
object ReceiptOcrParser {

    private val MONEY_TOKEN_REGEX = Regex(
        "(?<![\\d.])([-+]?)\\s*(?:HK\\$|US\\$|NT\\$|JP¥|S\\$|A\\$|C\\$|¥|￥|\\$|€|£|₩)?\\s*(\\d{1,6}(?:,\\d{3})*(?:\\.\\d{1,2}))(?![\\d.])"
    )
    private val LABELED_INT_MONEY_REGEX = Regex(
        "(?:HK\\$|US\\$|NT\\$|JP¥|¥|￥|\\$|€|£|₩|合计|实付|总计|应付|支付金额|付款金额|交易金额|消费金额|价税合计|Total|Amount)\\s*[:：]?\\s*(?:¥|￥|\\$|€|£|₩)?\\s*(\\d{1,6}(?:,\\d{3})*(?:\\.\\d{1,2})?)\\s*(?:元|块)?",
        RegexOption.IGNORE_CASE
    )
    private val DATETIME_FULL_REGEX = Regex(
        "(20\\d{2})[-/.年](\\d{1,2})[-/.月](\\d{1,2})日?\\s+(\\d{1,2}):(\\d{2})(?::(\\d{2}))?"
    )
    private val DATE_ONLY_REGEX = Regex(
        "(20\\d{2})[-/.年](\\d{1,2})[-/.月](\\d{1,2})日?"
    )
    private val MERCHANT_LABEL_REGEX = Regex(
        "^(?:商户全称|商户名称|收款商户|收款方|交易对方|商家名称|商家|门店名称|门店|店铺|Merchant)\\s*[:：]?\\s*(.+)$",
        RegexOption.IGNORE_CASE
    )
    private val LONG_DIGITS_REGEX = Regex("\\d{8,}")
    private val LINE_ITEM_REGEX = Regex("^([\\u4E00-\\u9FA5A-Za-z0-9()（）·\\s]{2,24}?)\\s+(?:x\\d+\\s+|\\*\\d+\\s+)?(?:¥|￥|\\$)?(\\d{1,5}\\.\\d{2})\\s*$")

    private val HIGH_PRIORITY_TOTAL_KEYWORDS = listOf(
        "实付款", "实付金额", "实付", "应付金额", "应付", "合计", "总计", "总金额",
        "付款金额", "支付金额", "交易金额", "消费金额", "收款金额", "实收金额", "实收",
        "价税合计", "应收", "grand total", "total due", "amount paid", "total"
    )

    private val LOW_PRIORITY_PENALTY_KEYWORDS = listOf(
        "找零", "优惠", "折扣", "立减", "满减", "抵扣", "原价", "小计", "余额", "可用额度",
        "积分", "单价", "运费", "包装费", "配送费", "税额", "不含税",
        "订单号", "交易单号", "商户单号", "流水号", "卡号", "尾号", "税号", "电话", "手机", "发票号",
        "subtotal", "discount", "change", "balance", "tax", "saving", "coupon", "tel", "phone"
    )

    private val GENERIC_HEADER_WORDS = listOf(
        "欢迎光临", "谢谢惠顾", "结账单", "消费单", "收银小票", "购物小票", "账单详情",
        "支付成功", "付款成功", "交易成功", "收款成功", "微信支付", "支付宝", "云闪付",
        "电子发票", "增值税", "消费凭证", "付款凭证", "小票", "收据", "receipt", "invoice",
        "全部账单", "完成", "返回"
    )

    fun parse(
        rawText: String,
        categories: List<Category>,
        accounts: List<Account>,
        tags: List<Tag> = emptyList(),
        currencyRates: List<CurrencyRate> = emptyList(),
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ReceiptOcrResult? {
        val lines = rawText
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        if (lines.isEmpty()) return null

        val joined = lines.joinToString("\n")
        val currency = QuickBookkeepingParser.detectCurrencyCode(joined, currencyRates)
        val occurredMs = extractDateTime(joined, zoneId)
        val merchant = extractMerchant(lines)

        // Score every monetary candidate
        val scoredCandidates = mutableListOf<Pair<Long, Int>>() // (cents, score)

        for (i in lines.indices) {
            val line = lines[i]
            val prevLine = lines.getOrNull(i - 1).orEmpty()
            val lower = line.lowercase()
            val prevLower = prevLine.lowercase()

            // Skip obvious ID/phone/timestamp lines unless explicitly containing a money symbol + total word
            val hasTotalKeyword = HIGH_PRIORITY_TOTAL_KEYWORDS.any { lower.contains(it) }
            val prevHasTotalKeyword = HIGH_PRIORITY_TOTAL_KEYWORDS.any { prevLower.contains(it) } &&
                !MONEY_TOKEN_REGEX.containsMatchIn(prevLine)
            val hasPenaltyKeyword = LOW_PRIORITY_PENALTY_KEYWORDS.any { lower.contains(it) }

            if (LONG_DIGITS_REGEX.containsMatchIn(line) && !hasTotalKeyword) continue

            // Decimal money matches
            for (m in MONEY_TOKEN_REGEX.findAll(line)) {
                val sign = m.groupValues[1]
                val numStr = m.groupValues[2].replace(",", "")
                val yuan = numStr.toDoubleOrNull() ?: continue
                if (yuan <= 0.0 || yuan > 10_000_000.0) continue
                val cents = (yuan * 100.0).roundToLong()
                if (cents <= 0L) continue

                var score = 20
                if (hasTotalKeyword) score += 100
                else if (prevHasTotalKeyword) score += 85
                if (hasPenaltyKeyword && !hasTotalKeyword) score -= 80
                if (line.contains("¥") || line.contains("￥") || line.contains("$") || line.contains("€") || line.contains("£")) {
                    score += 18
                }
                // Hero payment screenshot line: e.g. "-38.50" or "-¥38.50" or "+120.00"
                val compactLine = line.replace(" ", "")
                if ((sign == "-" || sign == "+") && compactLine.length <= 14) {
                    score += 75
                }
                // Lines near the bottom of receipts often contain totals
                if (i >= lines.size / 2 && !hasPenaltyKeyword) score += 10
                scoredCandidates.add(cents to score)
            }

            // Also catch integer amounts next to explicit total/currency labels (e.g. "实付 35元" or "¥120" or "€45")
            if (hasTotalKeyword || line.contains("¥") || line.contains("￥") || line.contains("$") ||
                line.contains("€") || line.contains("£") || line.contains("₩")
            ) {
                for (m in LABELED_INT_MONEY_REGEX.findAll(line)) {
                    val numStr = m.groupValues[1].replace(",", "")
                    val yuan = numStr.toDoubleOrNull() ?: continue
                    if (yuan <= 0.0 || yuan > 10_000_000.0) continue
                    val cents = (yuan * 100.0).roundToLong()
                    if (cents <= 0L) continue
                    var score = 35
                    if (hasTotalKeyword) score += 95
                    if (hasPenaltyKeyword && !hasTotalKeyword) score -= 80
                    scoredCandidates.add(cents to score)
                }
            }
        }

        if (scoredCandidates.isEmpty()) return null

        // Deduplicate by amount, keeping the highest score per amount
        val bestByAmount = mutableMapOf<Long, Int>()
        for ((cents, score) in scoredCandidates) {
            val prev = bestByAmount[cents]
            if (prev == null || score > prev) {
                bestByAmount[cents] = score
            }
        }

        val ranked = bestByAmount.entries
            .sortedWith(compareByDescending<Map.Entry<Long, Int>> { it.value }.thenByDescending { it.key })

        val primaryAmountCents = ranked.first().key
        val topScore = ranked.first().value
        val candidateAmounts = ranked.take(5).map { it.key }

        val lineItems = extractLineItems(lines, primaryAmountCents)

        // Infer transaction type
        val txType = when {
            joined.contains("退款成功") || joined.contains("已退款") || joined.contains("退款到账") -> TransactionType.REFUND
            joined.contains("收款成功") || joined.contains("已收款") || joined.contains("收款到账") -> TransactionType.INCOME
            lines.any { it.startsWith("+") && MONEY_TOKEN_REGEX.containsMatchIn(it) && it.length <= 14 } -> TransactionType.INCOME
            else -> TransactionType.EXPENSE
        }

        val corpus = "$merchant $joined"
        val matchedCategory = QuickBookkeepingParser.matchCategory(corpus, txType, categories)
        val matchedAccount = QuickBookkeepingParser.matchAccount(corpus, accounts, preferredKeyword = null)
        val (tagIds, tagNames, _) = QuickBookkeepingParser.extractTags(corpus, tags)

        val note = when {
            merchant.isNotBlank() -> merchant.take(48)
            lineItems.isNotEmpty() -> lineItems.take(2).joinToString("、") { it.name }.take(48)
            else -> matchedCategory?.name ?: "小票识别"
        }

        val effectiveTimeMs = occurredMs ?: nowEpochMs
        val minuteBucket = effectiveTimeMs / 60_000L
        val dedupKey = QuickBookkeepingParser.sha256Short("OCR|$txType|$currency|$primaryAmountCents|$note|$minuteBucket")

        val confidence = when {
            topScore >= 110 && merchant.isNotBlank() -> 0.94
            topScore >= 90 -> 0.86
            topScore >= 50 -> 0.76
            else -> 0.65
        }

        val parsed = QuickParsedTransaction(
            type = txType,
            amountCents = primaryAmountCents,
            suggestedCategoryId = matchedCategory?.id,
            suggestedCategoryName = matchedCategory?.name ?: if (txType == TransactionType.INCOME) "其他收入" else "餐饮",
            suggestedAccountId = matchedAccount?.id,
            suggestedAccountName = matchedAccount?.name ?: "",
            note = note,
            source = QuickCaptureSource.OCR_RECEIPT,
            sourceLabel = "小票/截图 OCR",
            dedupKey = dedupKey,
            currencyCode = currency,
            suggestedTagIds = tagIds,
            suggestedTagNames = tagNames,
            occurredAtEpochMs = effectiveTimeMs,
            merchant = merchant,
            confidence = confidence
        )

        return ReceiptOcrResult(
            parsed = parsed,
            merchant = merchant,
            occurredAtEpochMs = occurredMs,
            rawText = joined,
            lineItems = lineItems,
            candidateAmountsCents = candidateAmounts,
            confidence = confidence
        )
    }

    private fun extractMerchant(lines: List<String>): String {
        // 1. Explicit labeled merchant line (e.g., "商户全称：瑞幸咖啡" or "收款方: 星巴克")
        for (i in lines.indices) {
            val line = lines[i]
            MERCHANT_LABEL_REGEX.find(line)?.let { m ->
                val value = m.groupValues[1].trim()
                if (value.isNotEmpty() && !isNoiseLine(value)) {
                    return value.take(32)
                }
            }
            // Label on line i, value on line i+1
            if (line in listOf("商户全称", "商户名称", "收款方", "收款商户", "商家", "交易对方") && i + 1 < lines.size) {
                val next = lines[i + 1].trim()
                if (next.isNotEmpty() && !isNoiseLine(next)) {
                    return next.take(32)
                }
            }
        }

        // 2. First clean descriptive line among top lines (store name on paper receipt or screenshot title)
        for (line in lines.take(8)) {
            if (line.length !in 2..28) continue
            if (isNoiseLine(line)) continue
            if (MONEY_TOKEN_REGEX.containsMatchIn(line)) continue
            if (DATE_ONLY_REGEX.containsMatchIn(line)) continue
            if (LONG_DIGITS_REGEX.containsMatchIn(line)) continue
            val lower = line.lowercase()
            if (GENERIC_HEADER_WORDS.any { lower == it || (lower.contains(it) && line.length <= it.length + 3) }) {
                continue
            }
            if (HIGH_PRIORITY_TOTAL_KEYWORDS.any { lower.contains(it) }) continue
            if (LOW_PRIORITY_PENALTY_KEYWORDS.any { lower.contains(it) }) continue
            return line.take(32)
        }

        return ""
    }

    private fun isNoiseLine(line: String): Boolean {
        val stripped = line.replace(Regex("[\\s\\-_=*:.：/0-9]+"), "")
        return stripped.length < 2
    }

    private fun extractDateTime(text: String, zoneId: ZoneId): Long? {
        DATETIME_FULL_REGEX.find(text)?.let { m ->
            val y = m.groupValues[1].toIntOrNull()
            val mo = m.groupValues[2].toIntOrNull()
            val d = m.groupValues[3].toIntOrNull()
            val h = m.groupValues[4].toIntOrNull()
            val mi = m.groupValues[5].toIntOrNull()
            val s = m.groupValues[6].toIntOrNull() ?: 0
            if (y != null && mo != null && d != null && h != null && mi != null) {
                val dt = runCatching { LocalDateTime.of(y, mo, d, h, mi, s) }.getOrNull()
                if (dt != null) return dt.atZone(zoneId).toInstant().toEpochMilli()
            }
        }

        DATE_ONLY_REGEX.find(text)?.let { m ->
            val y = m.groupValues[1].toIntOrNull()
            val mo = m.groupValues[2].toIntOrNull()
            val d = m.groupValues[3].toIntOrNull()
            if (y != null && mo != null && d != null) {
                val dt = runCatching { LocalDate.of(y, mo, d).atTime(12, 0) }.getOrNull()
                if (dt != null) return dt.atZone(zoneId).toInstant().toEpochMilli()
            }
        }

        return null
    }

    private fun extractLineItems(lines: List<String>, totalCents: Long): List<ReceiptLineItem> {
        val items = mutableListOf<ReceiptLineItem>()
        for (line in lines) {
            val lower = line.lowercase()
            if (HIGH_PRIORITY_TOTAL_KEYWORDS.any { lower.contains(it) }) continue
            if (LOW_PRIORITY_PENALTY_KEYWORDS.any { lower.contains(it) }) continue
            val m = LINE_ITEM_REGEX.find(line) ?: continue
            val name = m.groupValues[1].trim()
            val yuan = m.groupValues[2].toDoubleOrNull() ?: continue
            val cents = (yuan * 100.0).roundToLong()
            if (name.length >= 2 && cents > 0L && cents <= totalCents) {
                items.add(ReceiptLineItem(name = name, amountCents = cents))
            }
        }
        return items.take(10)
    }
}
