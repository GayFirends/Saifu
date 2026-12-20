package com.saifu.domain.codec

import com.saifu.domain.model.BillImportSource
import com.saifu.domain.model.BillParseResult
import com.saifu.domain.model.Category
import com.saifu.domain.model.CategoryType
import com.saifu.domain.model.ImportedBillItem
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionType
import com.saifu.domain.util.MoneyFormatter
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Pure JVM parser for WeChat Pay (微信支付) and Alipay (支付宝) exported CSV bills,
 * with keyword auto-categorization and transaction-number / fingerprint deduplication.
 */
object BillImportParser {

    private val DATE_FORMATTERS = listOf(
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
        DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm")
    )

    fun fingerprintOf(occurredAtEpochMs: Long, type: TransactionType, amountCents: Long): String {
        return "$occurredAtEpochMs|${type.name}|$amountCents"
    }

    fun parseCsv(
        rawText: String,
        categories: List<Category>,
        existingTransactions: List<Transaction>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): BillParseResult {
        val cleaned = rawText.removePrefix("\uFEFF")
        val lines = cleaned.lineSequence().toList()
        if (lines.isEmpty()) {
            return BillParseResult(BillImportSource.UNKNOWN, emptyList(), 0, 0, "文件内容为空")
        }

        val existingExternalIds = existingTransactions.mapNotNull { it.externalId?.takeIf { id -> id.isNotBlank() } }.toSet()
        val existingFingerprints = existingTransactions.map {
            fingerprintOf(it.occurredAtEpochMs, it.type, it.amountCents)
        }.toSet()

        // Find header row for WeChat or Alipay
        var headerIndex = -1
        var detectedSource = BillImportSource.UNKNOWN
        var headers: List<String> = emptyList()

        for (i in lines.indices) {
            val line = lines[i].trim()
            if (line.isEmpty()) continue
            val cols = parseCsvLine(line).map { it.trim() }
            if (cols.any { it == "交易时间" } && cols.any { it == "收/支" } && cols.any { it.contains("交易单号") }) {
                headerIndex = i
                detectedSource = BillImportSource.WECHAT
                headers = cols
                break
            }
            if ((cols.any { it == "交易时间" || it == "交易创建时间" }) &&
                cols.any { it == "收/支" } &&
                cols.any { it.contains("交易订单号") || it == "交易号" }
            ) {
                headerIndex = i
                detectedSource = BillImportSource.ALIPAY
                headers = cols
                break
            }
        }

        if (headerIndex < 0 || detectedSource == BillImportSource.UNKNOWN) {
            return BillParseResult(
                source = BillImportSource.UNKNOWN,
                items = emptyList(),
                skippedCount = 0,
                duplicateCount = 0,
                errorMessage = "未识别到微信支付或支付宝账单表头，请确认导出的原始 CSV 文件"
            )
        }

        val colMap = headers.withIndex().associate { (idx, name) -> name to idx }
        fun List<String>.col(vararg names: String): String {
            for (n in names) {
                val idx = colMap[n]
                if (idx != null && idx < size) return this[idx].trim().trim('\t')
            }
            return ""
        }

        val items = mutableListOf<ImportedBillItem>()
        var skipped = 0
        var duplicates = 0
        val seenInFile = mutableSetOf<String>()

        for (i in (headerIndex + 1) until lines.size) {
            val rawLine = lines[i].trim()
            if (rawLine.isEmpty() || rawLine.startsWith("---")) continue
            val cols = parseCsvLine(rawLine)
            if (cols.size < 5) {
                skipped++
                continue
            }

            val direction = cols.col("收/支")
            val type = when (direction) {
                "支出" -> TransactionType.EXPENSE
                "收入" -> TransactionType.INCOME
                else -> {
                    skipped++
                    continue
                }
            }

            val status = cols.col("当前状态", "交易状态")
            if (status.contains("已关闭") || status.contains("交易关闭") || status.contains("已全额退款") || status.contains("退款成功")) {
                skipped++
                continue
            }

            val rawAmount = cols.col("金额(元)", "金额", "金额（元）")
                .replace("¥", "")
                .replace("￥", "")
                .replace(",", "")
                .trim()
            val amountCents = MoneyFormatter.parseYuanToCents(rawAmount)
            if (amountCents == null || amountCents <= 0L) {
                skipped++
                continue
            }

            val rawTime = cols.col("交易时间", "交易创建时间")
            val occurredMs = parseDateTimeToEpochMs(rawTime, zoneId)
            if (occurredMs == null) {
                skipped++
                continue
            }

            val counterparty = cols.col("交易对方")
            val description = cols.col("商品", "商品说明", "商品名称").let { if (it == "/") "" else it }
            val alipayCat = cols.col("交易分类", "交易类型")
            val paymentMethod = cols.col("支付方式", "收/付款方式")
            val rawNote = cols.col("备注").let { if (it == "/") "" else it }
            val txNo = cols.col("交易单号", "交易订单号", "交易号").replace("\t", "").trim()

            val prefix = if (detectedSource == BillImportSource.WECHAT) "wechat" else "alipay"
            val externalId = if (txNo.isNotBlank()) "$prefix:$txNo" else "$prefix:${fingerprintOf(occurredMs, type, amountCents)}"

            val fp = fingerprintOf(occurredMs, type, amountCents)
            val isDuplicate = externalId in existingExternalIds ||
                fp in existingFingerprints ||
                externalId in seenInFile
            seenInFile.add(externalId)
            if (isDuplicate) duplicates++

            val suggestedCategory = matchCategory(
                type = type,
                categories = categories,
                rawCategory = alipayCat,
                counterparty = counterparty,
                description = description
            )

            val composedNote = listOf(counterparty, description, rawNote)
                .filter { it.isNotBlank() && it != "/" }
                .distinct()
                .joinToString(" · ")
                .take(80)

            items.add(
                ImportedBillItem(
                    externalId = externalId,
                    source = detectedSource,
                    occurredAtEpochMs = occurredMs,
                    type = type,
                    amountCents = amountCents,
                    counterparty = counterparty,
                    description = description,
                    paymentMethod = paymentMethod,
                    suggestedCategoryId = suggestedCategory?.id,
                    suggestedCategoryName = suggestedCategory?.name ?: "未分类",
                    note = composedNote,
                    isDuplicate = isDuplicate
                )
            )
        }

        return BillParseResult(
            source = detectedSource,
            items = items,
            skippedCount = skipped,
            duplicateCount = duplicates
        )
    }

    private fun parseDateTimeToEpochMs(raw: String, zoneId: ZoneId): Long? {
        val text = raw.trim()
        for (fmt in DATE_FORMATTERS) {
            val parsed = runCatching { LocalDateTime.parse(text, fmt) }.getOrNull()
            if (parsed != null) {
                return parsed.atZone(zoneId).toInstant().toEpochMilli()
            }
        }
        return null
    }

    private fun matchCategory(
        type: TransactionType,
        categories: List<Category>,
        rawCategory: String,
        counterparty: String,
        description: String
    ): Category? {
        val targetCatType = if (type == TransactionType.INCOME) CategoryType.INCOME else CategoryType.EXPENSE
        val active = categories.filter { !it.isArchived && it.type == targetCatType }
        if (active.isEmpty()) return null

        val corpus = "$rawCategory $counterparty $description".lowercase()

        val keywordGroups = if (targetCatType == CategoryType.EXPENSE) {
            listOf(
                "餐饮" to listOf("餐饮", "美食", "美团", "饿了么", "星巴克", "瑞幸", "肯德基", "麦当劳", "咖啡", "奶茶", "拉面", "食堂", "便利店"),
                "交通" to listOf("交通", "出行", "地铁", "公交", "滴滴", "高德", "打车", "铁路", "12306", "停车", "加油", "高速", "航空"),
                "购物" to listOf("购物", "日用", "淘宝", "天猫", "京东", "拼多多", "超市", "盒马", "山姆", "屈臣氏", "百货"),
                "居住" to listOf("住房", "房租", "物业", "水电", "燃气", "宽带", "话费", "充值", "通讯"),
                "娱乐" to listOf("娱乐", "电影", "游戏", "会员", "视频", "音乐", "steam", "网易云", "腾讯视频"),
                "医疗" to listOf("医疗", "医院", "药房", "大药房", "体检", "挂号", "诊所"),
                "教育" to listOf("教育", "培训", "书店", "课程", "考试")
            )
        } else {
            listOf(
                "工资" to listOf("工资", "薪资", "代发"),
                "奖金" to listOf("奖金", "绩效", "补贴"),
                "理财" to listOf("理财", "收益", "分红", "利息", "余额宝"),
                "红包" to listOf("红包", "转账")
            )
        }

        for ((catKeyword, triggers) in keywordGroups) {
            if (triggers.any { corpus.contains(it) }) {
                val found = active.firstOrNull { it.name.contains(catKeyword) }
                if (found != null) return found
            }
        }
        return active.firstOrNull { it.name.contains("其他") } ?: active.first()
    }

    internal fun parseCsvLine(line: String): List<String> {
        val result = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                inQuotes -> {
                    if (ch == '"') {
                        if (i + 1 < line.length && line[i + 1] == '"') {
                            sb.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        sb.append(ch)
                    }
                }
                ch == '"' -> inQuotes = true
                ch == ',' -> {
                    result.add(sb.toString())
                    sb.clear()
                }
                else -> sb.append(ch)
            }
            i++
        }
        result.add(sb.toString())
        return result
    }
}
