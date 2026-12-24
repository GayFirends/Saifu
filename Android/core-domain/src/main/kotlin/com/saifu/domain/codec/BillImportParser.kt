package com.saifu.domain.codec

import com.saifu.domain.model.BillImportSource
import com.saifu.domain.model.BillParseResult
import com.saifu.domain.model.Category
import com.saifu.domain.model.CategoryType
import com.saifu.domain.model.CsvTablePreview
import com.saifu.domain.model.CustomCsvMappingTemplate
import com.saifu.domain.model.ImportedBillItem
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionType
import com.saifu.domain.util.CurrencyConverter
import com.saifu.domain.util.MoneyFormatter
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Pure JVM parser supporting:
 * 1) WeChat Pay (微信支付) CSV
 * 2) Alipay (支付宝) CSV
 * 3) Apple Card CSV
 * 4) Major Bank Statement CSV (CMB/ICBC/CCB/ABC/BOC/PingAn/generic bank exports)
 * 5) Bank Statement PDF extracted text
 * 6) User-defined Custom CSV Column Mapping Templates
 *
 * Mirrored 1:1 in Swift SaifuCore (BillImportParser.swift).
 */
object BillImportParser {

    private val DATETIME_FORMATTERS = listOf(
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
        DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm"),
        DateTimeFormatter.ofPattern("yyyy-M-d H:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy/M/d H:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-M-d H:mm"),
        DateTimeFormatter.ofPattern("yyyy/M/d H:mm"),
        DateTimeFormatter.ofPattern("yyyyMMdd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyyMMdd HH:mm")
    )

    private val DATE_ONLY_FORMATTERS = listOf(
        DateTimeFormatter.ofPattern("yyyy-MM-dd"),
        DateTimeFormatter.ofPattern("yyyy/MM/dd"),
        DateTimeFormatter.ofPattern("yyyy-M-d"),
        DateTimeFormatter.ofPattern("yyyy/M/d"),
        DateTimeFormatter.ofPattern("yyyyMMdd"),
        DateTimeFormatter.ofPattern("MM/dd/yyyy"),
        DateTimeFormatter.ofPattern("M/d/yyyy"),
        DateTimeFormatter.ofPattern("yyyy年MM月dd日"),
        DateTimeFormatter.ofPattern("yyyy年M月d日"),
        DateTimeFormatter.ofPattern("yyyy.MM.dd")
    )

    private val BANK_DATE_HEADER_KEYWORDS = listOf(
        "交易日期", "记账日期", "交易时间", "发生日期", "入账日期", "日期", "Date", "Transaction Date", "Post Date"
    )
    private val BANK_DEBIT_HEADERS = listOf(
        "支出", "支出金额", "支出金额(元)", "借方发生额", "借方金额", "支取", "转出金额", "消费金额", "Debit", "Outflow"
    )
    private val BANK_CREDIT_HEADERS = listOf(
        "收入", "收入金额", "收入金额(元)", "贷方发生额", "贷方金额", "存入", "转入金额", "Credit", "Inflow"
    )
    private val BANK_SINGLE_AMOUNT_HEADERS = listOf(
        "交易金额", "发生额", "金额", "金额(元)", "金额（元）", "人民币金额", "记账金额", "发生金额", "Amount"
    )
    private val BANK_DIRECTION_HEADERS = listOf(
        "收支标志", "收/支", "借贷标志", "借/贷", "交易方向", "方向", "Type"
    )

    private val PDF_DATE_REGEX = Regex("(20\\d{2}[-/.年]\\d{1,2}[-/.月]\\d{1,2}日?|20\\d{6}|\\d{1,2}/\\d{1,2}/20\\d{2})")
    private val PDF_AMOUNT_REGEX = Regex("(?<![\\d.])([+-]?)\\s*(?:¥|￥|\\$|€|£)?\\s*(\\d{1,3}(?:,\\d{3})*\\.\\d{2}|\\d{1,7}\\.\\d{2})(?![\\d.])")

    fun fingerprintOf(occurredAtEpochMs: Long, type: TransactionType, amountCents: Long): String {
        return "$occurredAtEpochMs|${type.name}|$amountCents"
    }

    /**
     * Inspects a CSV file to detect the most probable header row and return sample rows
     * for the Custom CSV Column Mapping Template UI.
     */
    fun inspectCsvTable(rawText: String, maxSampleRows: Int = 6): CsvTablePreview {
        val lines = splitCsvRecords(rawText)
        if (lines.isEmpty()) {
            return CsvTablePreview(0, emptyList(), emptyList(), 0)
        }

        // Find the first row with >= 3 non-empty columns that isn't a divider line
        var headerIdx = 0
        var bestCols = emptyList<String>()
        for (i in lines.indices.take(40)) {
            val line = lines[i].trim()
            if (line.isEmpty() || line.startsWith("---")) continue
            val cols = parseCsvLine(line).map { it.trim().trim('\t') }
            val nonEmpty = cols.count { it.isNotBlank() }
            if (cols.size >= 3 && nonEmpty >= 2) {
                headerIdx = i
                bestCols = cols
                break
            }
        }
        if (bestCols.isEmpty()) {
            bestCols = parseCsvLine(lines.first()).map { it.trim() }
        }

        val dataRows = mutableListOf<List<String>>()
        var totalData = 0
        for (i in (headerIdx + 1) until lines.size) {
            val line = lines[i].trim()
            if (line.isEmpty() || line.startsWith("---")) continue
            val cols = parseCsvLine(line).map { it.trim().trim('\t') }
            if (cols.all { it.isBlank() }) continue
            totalData++
            if (dataRows.size < maxSampleRows) {
                dataRows.add(cols)
            }
        }

        return CsvTablePreview(
            headerRowIndex = headerIdx,
            headers = bestCols.mapIndexed { idx, name -> name.ifBlank { "列 ${idx + 1}" } },
            sampleRows = dataRows,
            totalDataRows = totalData
        )
    }

    /**
     * Auto-detects and parses WeChat Pay CSV, Alipay CSV, Apple Card CSV, or Major Bank Statement CSV.
     */
    fun parseCsv(
        rawText: String,
        categories: List<Category>,
        existingTransactions: List<Transaction>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): BillParseResult {
        val lines = splitCsvRecords(rawText)
        if (lines.all { it.isBlank() }) {
            return BillParseResult(BillImportSource.UNKNOWN, emptyList(), 0, 0, "文件内容为空")
        }

        val existingExternalIds = existingTransactions.mapNotNull { it.externalId?.takeIf { id -> id.isNotBlank() } }.toSet()
        val existingFingerprints = existingTransactions.map {
            fingerprintOf(it.occurredAtEpochMs, it.type, it.amountCents)
        }.toSet()

        // Detect source and header row
        var headerIndex = -1
        var detectedSource = BillImportSource.UNKNOWN
        var headers: List<String> = emptyList()

        for (i in lines.indices) {
            val line = lines[i].trim()
            if (line.isEmpty()) continue
            val cols = parseCsvLine(line).map { it.trim().trim('\t') }

            // 1. WeChat Pay
            if (cols.any { it == "交易时间" } && cols.any { it == "收/支" } && cols.any { it.contains("交易单号") }) {
                headerIndex = i
                detectedSource = BillImportSource.WECHAT
                headers = cols
                break
            }
            // 2. Alipay
            if ((cols.any { it == "交易时间" || it == "交易创建时间" }) &&
                cols.any { it == "收/支" } &&
                cols.any { it.contains("交易订单号") || it == "交易号" }
            ) {
                headerIndex = i
                detectedSource = BillImportSource.ALIPAY
                headers = cols
                break
            }
            // 3. Apple Card CSV
            if (cols.any { it.equals("Transaction Date", ignoreCase = true) } &&
                cols.any { it.contains("Amount", ignoreCase = true) } &&
                (cols.any { it.equals("Merchant", ignoreCase = true) } || cols.any { it.equals("Clearing Date", ignoreCase = true) })
            ) {
                headerIndex = i
                detectedSource = BillImportSource.APPLE_CARD
                headers = cols
                break
            }
            // 4. Major Bank Statement CSV
            val hasBankDate = cols.any { h -> BANK_DATE_HEADER_KEYWORDS.any { h.equals(it, ignoreCase = true) || h.contains(it, ignoreCase = true) } }
            val hasBankAmount = cols.any { h ->
                BANK_DEBIT_HEADERS.any { h.equals(it, ignoreCase = true) || h.contains(it, ignoreCase = true) } ||
                    BANK_CREDIT_HEADERS.any { h.equals(it, ignoreCase = true) || h.contains(it, ignoreCase = true) } ||
                    BANK_SINGLE_AMOUNT_HEADERS.any { h.equals(it, ignoreCase = true) || h.contains(it, ignoreCase = true) }
            }
            if (cols.size >= 3 && hasBankDate && hasBankAmount) {
                headerIndex = i
                detectedSource = BillImportSource.BANK_CSV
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
                errorMessage = "未自动识别账单表头，可使用下方「自定义 CSV 映射模板」手动指定列映射"
            )
        }

        return when (detectedSource) {
            BillImportSource.WECHAT, BillImportSource.ALIPAY -> parseWechatOrAlipay(
                source = detectedSource,
                lines = lines,
                headerIndex = headerIndex,
                headers = headers,
                categories = categories,
                existingExternalIds = existingExternalIds,
                existingFingerprints = existingFingerprints,
                zoneId = zoneId
            )
            BillImportSource.APPLE_CARD -> parseAppleCard(
                lines = lines,
                headerIndex = headerIndex,
                headers = headers,
                categories = categories,
                existingExternalIds = existingExternalIds,
                existingFingerprints = existingFingerprints,
                zoneId = zoneId
            )
            BillImportSource.BANK_CSV -> parseBankCsv(
                lines = lines,
                headerIndex = headerIndex,
                headers = headers,
                categories = categories,
                existingExternalIds = existingExternalIds,
                existingFingerprints = existingFingerprints,
                zoneId = zoneId
            )
            else -> BillParseResult(BillImportSource.UNKNOWN, emptyList(), 0, 0, "不支持的账单格式")
        }
    }

    /**
     * Parses any CSV using a user-configured [CustomCsvMappingTemplate].
     */
    fun parseWithCustomTemplate(
        rawText: String,
        template: CustomCsvMappingTemplate,
        categories: List<Category>,
        existingTransactions: List<Transaction>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): BillParseResult {
        val lines = splitCsvRecords(rawText)
        if (lines.isEmpty()) {
            return BillParseResult(BillImportSource.CUSTOM_CSV, emptyList(), 0, 0, "文件内容为空")
        }

        val existingExternalIds = existingTransactions.mapNotNull { it.externalId?.takeIf { id -> id.isNotBlank() } }.toSet()
        val existingFingerprints = existingTransactions.map {
            fingerprintOf(it.occurredAtEpochMs, it.type, it.amountCents)
        }.toSet()

        val startRow = (template.headerRowIndex + 1).coerceAtLeast(0)
        val items = mutableListOf<ImportedBillItem>()
        var skipped = 0
        var duplicates = 0
        val seenInFile = mutableSetOf<String>()

        fun List<String>.at(idx: Int?): String {
            if (idx == null || idx < 0 || idx >= size) return ""
            return this[idx].trim().trim('\t')
        }

        for (i in startRow until lines.size) {
            val rawLine = lines[i].trim()
            if (rawLine.isEmpty() || rawLine.startsWith("---")) continue
            val cols = parseCsvLine(rawLine)
            if (cols.size <= template.dateColumnIndex) {
                skipped++
                continue
            }

            val rawDate = cols.at(template.dateColumnIndex)
            val occurredMs = parseFlexibleDateToEpochMs(rawDate, zoneId)
            if (occurredMs == null) {
                skipped++
                continue
            }

            val rawExpenseOrMain = cols.at(template.amountColumnIndex)
            val rawIncomeCol = cols.at(template.incomeAmountColumnIndex)
            val rawDirection = cols.at(template.directionColumnIndex)

            val resolved: Pair<TransactionType, Long>? = when {
                template.incomeAmountColumnIndex != null -> {
                    val expVal = parseSignedAmountCents(rawExpenseOrMain)?.let { abs(it) } ?: 0L
                    val incVal = parseSignedAmountCents(rawIncomeCol)?.let { abs(it) } ?: 0L
                    when {
                        expVal > 0L -> TransactionType.EXPENSE to expVal
                        incVal > 0L -> TransactionType.INCOME to incVal
                        else -> null
                    }
                }
                template.directionColumnIndex != null && rawDirection.isNotBlank() -> {
                    val amt = parseSignedAmountCents(rawExpenseOrMain)?.let { abs(it) } ?: 0L
                    if (amt <= 0L) {
                        null
                    } else {
                        val lowerDir = rawDirection.lowercase()
                        when {
                            template.expenseKeywords.any { lowerDir.contains(it.lowercase()) } -> TransactionType.EXPENSE to amt
                            template.incomeKeywords.any { lowerDir.contains(it.lowercase()) } -> TransactionType.INCOME to amt
                            else -> null
                        }
                    }
                }
                else -> {
                    val signed = parseSignedAmountCents(rawExpenseOrMain)
                    if (signed == null || signed == 0L) {
                        null
                    } else if (template.positiveAmountIsExpense) {
                        if (signed > 0L) TransactionType.EXPENSE to signed else TransactionType.INCOME to abs(signed)
                    } else {
                        if (signed < 0L) TransactionType.EXPENSE to abs(signed) else TransactionType.INCOME to signed
                    }
                }
            }

            if (resolved == null) {
                skipped++
                continue
            }

            val (type, amountCents) = resolved
            val counterparty = cols.at(template.counterpartyColumnIndex)
            val description = cols.at(template.descriptionColumnIndex)
            val rawCat = cols.at(template.categoryColumnIndex)
            val rawNote = cols.at(template.noteColumnIndex)
            val currency = normalizeCurrencyCode(
                raw = cols.at(template.currencyColumnIndex),
                fallback = template.defaultCurrencyCode
            )

            val fp = fingerprintOf(occurredMs, type, amountCents)
            val externalId = "custom:${template.id}:$fp"
            val isDuplicate = externalId in existingExternalIds ||
                fp in existingFingerprints ||
                externalId in seenInFile
            seenInFile.add(externalId)
            if (isDuplicate) duplicates++

            val suggestedCategory = matchCategory(type, categories, rawCat, counterparty, description)
            val composedNote = listOf(counterparty, description, rawNote)
                .filter { it.isNotBlank() && it != "/" }
                .distinct()
                .joinToString(" · ")
                .ifBlank { template.name }
                .take(80)

            items.add(
                ImportedBillItem(
                    externalId = externalId,
                    source = BillImportSource.CUSTOM_CSV,
                    occurredAtEpochMs = occurredMs,
                    type = type,
                    amountCents = amountCents,
                    counterparty = counterparty,
                    description = description,
                    paymentMethod = template.name,
                    suggestedCategoryId = suggestedCategory?.id,
                    suggestedCategoryName = suggestedCategory?.name ?: "未分类",
                    note = composedNote,
                    isDuplicate = isDuplicate,
                    currencyCode = currency
                )
            )
        }

        return BillParseResult(
            source = BillImportSource.CUSTOM_CSV,
            items = items,
            skippedCount = skipped,
            duplicateCount = duplicates,
            errorMessage = if (items.isEmpty()) "按当前模板未解析到有效记录，请检查日期列与金额列映射" else null
        )
    }

    /**
     * Parses text extracted from a Bank Statement PDF (CMB/ICBC/CCB/ABC/BOC/Apple Card PDF).
     */
    fun parseBankPdfText(
        rawText: String,
        categories: List<Category>,
        existingTransactions: List<Transaction>,
        defaultCurrency: String = CurrencyConverter.DEFAULT_CURRENCY,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): BillParseResult {
        val lines = normalizeLines(rawText).map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) {
            return BillParseResult(BillImportSource.BANK_PDF, emptyList(), 0, 0, "PDF 文本为空或未能提取到有效内容")
        }

        val existingExternalIds = existingTransactions.mapNotNull { it.externalId?.takeIf { id -> id.isNotBlank() } }.toSet()
        val existingFingerprints = existingTransactions.map {
            fingerprintOf(it.occurredAtEpochMs, it.type, it.amountCents)
        }.toSet()

        val docCurrency = detectDocumentCurrency(lines.take(25).joinToString(" "), defaultCurrency)

        val items = mutableListOf<ImportedBillItem>()
        var skipped = 0
        var duplicates = 0
        val seenInFile = mutableSetOf<String>()

        for (line in lines) {
            val lower = line.lowercase()
            if (lower.contains("起止日期") || lower.contains("打印日期") || lower.contains("对账单周期") ||
                lower.contains("本期合计") || lower.contains("总计") || lower.contains("statement period")
            ) {
                continue
            }

            val dateMatch = PDF_DATE_REGEX.find(line) ?: continue
            val occurredMs = parseFlexibleDateToEpochMs(dateMatch.value, zoneId) ?: continue

            val amountMatches = PDF_AMOUNT_REGEX.findAll(line).toList()
            if (amountMatches.isEmpty()) {
                skipped++
                continue
            }

            // In bank statements with columns [Date | Desc | TxAmount | Balance],
            // the first amount is the transaction delta and the last is the running balance.
            val primaryMatch = amountMatches.first()
            val sign = primaryMatch.groupValues[1]
            val cleanNum = primaryMatch.groupValues[2].replace(",", "")
            val amountCents = MoneyFormatter.parseYuanToCents(cleanNum)
            if (amountCents == null || amountCents <= 0L) {
                skipped++
                continue
            }

            val currency = detectLineCurrency(line, docCurrency)

            val type = when {
                sign == "-" -> TransactionType.EXPENSE
                sign == "+" -> TransactionType.INCOME
                line.contains("工资") || line.contains("代发") || line.contains("入账") ||
                    line.contains("收入") || line.contains("存入") || line.contains("转入") ||
                    line.contains("退税") || line.contains("利息") || line.contains("贷方") -> TransactionType.INCOME
                else -> TransactionType.EXPENSE
            }

            // Clean line to derive counterparty / summary
            var summary = line.replace(dateMatch.value, " ")
            for (am in amountMatches) {
                summary = summary.replace(am.value, " ")
            }
            summary = summary
                .replace(Regex("\\b(?:CNY|RMB|USD|HKD|EUR|GBP|JPY)\\b", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("人民币|美元|港币|支出|收入|借|贷"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(80)

            val fp = fingerprintOf(occurredMs, type, amountCents)
            val externalId = "bankpdf:$fp:${summary.take(16).hashCode().toUInt().toString(16)}"
            val isDuplicate = externalId in existingExternalIds ||
                fp in existingFingerprints ||
                externalId in seenInFile
            seenInFile.add(externalId)
            if (isDuplicate) duplicates++

            val suggestedCategory = matchCategory(type, categories, "", summary, "")
            items.add(
                ImportedBillItem(
                    externalId = externalId,
                    source = BillImportSource.BANK_PDF,
                    occurredAtEpochMs = occurredMs,
                    type = type,
                    amountCents = amountCents,
                    counterparty = summary.take(32),
                    description = summary,
                    paymentMethod = "银行 PDF 账单",
                    suggestedCategoryId = suggestedCategory?.id,
                    suggestedCategoryName = suggestedCategory?.name ?: "未分类",
                    note = summary.ifBlank { "银行账单明细" },
                    isDuplicate = isDuplicate,
                    currencyCode = currency
                )
            )
        }

        return BillParseResult(
            source = BillImportSource.BANK_PDF,
            items = items,
            skippedCount = skipped,
            duplicateCount = duplicates,
            errorMessage = if (items.isEmpty()) "未在 PDF 文本中识别到「日期 + 金额」格式的流水记录" else null
        )
    }

    // MARK: - Format-specific CSV Parsers

    private fun parseWechatOrAlipay(
        source: BillImportSource,
        lines: List<String>,
        headerIndex: Int,
        headers: List<String>,
        categories: List<Category>,
        existingExternalIds: Set<String>,
        existingFingerprints: Set<String>,
        zoneId: ZoneId
    ): BillParseResult {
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
                .replace("¥", "").replace("￥", "").replace(",", "").trim()
            val amountCents = MoneyFormatter.parseYuanToCents(rawAmount)
            if (amountCents == null || amountCents <= 0L) {
                skipped++
                continue
            }

            val rawTime = cols.col("交易时间", "交易创建时间")
            val occurredMs = parseFlexibleDateToEpochMs(rawTime, zoneId)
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

            val prefix = if (source == BillImportSource.WECHAT) "wechat" else "alipay"
            val fp = fingerprintOf(occurredMs, type, amountCents)
            val externalId = if (txNo.isNotBlank()) "$prefix:$txNo" else "$prefix:$fp"

            val isDuplicate = externalId in existingExternalIds ||
                fp in existingFingerprints ||
                externalId in seenInFile
            seenInFile.add(externalId)
            if (isDuplicate) duplicates++

            val suggestedCategory = matchCategory(type, categories, alipayCat, counterparty, description)
            val composedNote = listOf(counterparty, description, rawNote)
                .filter { it.isNotBlank() && it != "/" }
                .distinct()
                .joinToString(" · ")
                .take(80)

            items.add(
                ImportedBillItem(
                    externalId = externalId,
                    source = source,
                    occurredAtEpochMs = occurredMs,
                    type = type,
                    amountCents = amountCents,
                    counterparty = counterparty,
                    description = description,
                    paymentMethod = paymentMethod,
                    suggestedCategoryId = suggestedCategory?.id,
                    suggestedCategoryName = suggestedCategory?.name ?: "未分类",
                    note = composedNote,
                    isDuplicate = isDuplicate,
                    currencyCode = CurrencyConverter.DEFAULT_CURRENCY
                )
            )
        }

        return BillParseResult(source, items, skipped, duplicates)
    }

    private fun parseAppleCard(
        lines: List<String>,
        headerIndex: Int,
        headers: List<String>,
        categories: List<Category>,
        existingExternalIds: Set<String>,
        existingFingerprints: Set<String>,
        zoneId: ZoneId
    ): BillParseResult {
        val colMap = headers.withIndex().associate { (idx, name) -> name.lowercase() to idx }
        fun List<String>.col(vararg names: String): String {
            for (n in names) {
                val idx = colMap[n.lowercase()]
                if (idx != null && idx < size) return this[idx].trim()
            }
            return ""
        }

        val items = mutableListOf<ImportedBillItem>()
        var skipped = 0
        var duplicates = 0
        val seenInFile = mutableSetOf<String>()

        for (i in (headerIndex + 1) until lines.size) {
            val rawLine = lines[i].trim()
            if (rawLine.isEmpty()) continue
            val cols = parseCsvLine(rawLine)
            if (cols.size < 4) {
                skipped++
                continue
            }

            val rawType = cols.col("Type").lowercase()
            if (rawType == "payment") {
                // Skip credit card repayment transfer
                skipped++
                continue
            }

            val rawDate = cols.col("Transaction Date", "Clearing Date")
            val occurredMs = parseFlexibleDateToEpochMs(rawDate, zoneId)
            if (occurredMs == null) {
                skipped++
                continue
            }

            val rawAmount = cols.col("Amount (USD)", "Amount")
            val signedCents = parseSignedAmountCents(rawAmount)
            if (signedCents == null || signedCents == 0L) {
                skipped++
                continue
            }

            val type = when {
                rawType.contains("credit") || rawType.contains("refund") || signedCents < 0L -> TransactionType.INCOME
                else -> TransactionType.EXPENSE
            }
            val amountCents = abs(signedCents)
            val merchant = cols.col("Merchant")
            val description = cols.col("Description")
            val appleCat = cols.col("Category")
            val purchasedBy = cols.col("Purchased By")

            val fp = fingerprintOf(occurredMs, type, amountCents)
            val externalId = "applecard:$fp:${merchant.take(16).hashCode().toUInt().toString(16)}"
            val isDuplicate = externalId in existingExternalIds ||
                fp in existingFingerprints ||
                externalId in seenInFile
            seenInFile.add(externalId)
            if (isDuplicate) duplicates++

            val suggestedCategory = matchCategory(type, categories, appleCat, merchant, description)
            val composedNote = listOf(merchant, description.takeIf { !it.equals(merchant, ignoreCase = true) }.orEmpty())
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(" · ")
                .take(80)

            items.add(
                ImportedBillItem(
                    externalId = externalId,
                    source = BillImportSource.APPLE_CARD,
                    occurredAtEpochMs = occurredMs,
                    type = type,
                    amountCents = amountCents,
                    counterparty = merchant,
                    description = description,
                    paymentMethod = if (purchasedBy.isNotBlank()) "Apple Card ($purchasedBy)" else "Apple Card",
                    suggestedCategoryId = suggestedCategory?.id,
                    suggestedCategoryName = suggestedCategory?.name ?: "未分类",
                    note = composedNote,
                    isDuplicate = isDuplicate,
                    currencyCode = "USD"
                )
            )
        }

        return BillParseResult(BillImportSource.APPLE_CARD, items, skipped, duplicates)
    }

    private fun parseBankCsv(
        lines: List<String>,
        headerIndex: Int,
        headers: List<String>,
        categories: List<Category>,
        existingExternalIds: Set<String>,
        existingFingerprints: Set<String>,
        zoneId: ZoneId
    ): BillParseResult {
        fun findHeaderIndex(candidates: List<String>): Int? {
            for (c in candidates) {
                headers.indexOfFirst { it.equals(c, ignoreCase = true) }.takeIf { it >= 0 }?.let { return it }
            }
            for (c in candidates) {
                headers.indexOfFirst { it.contains(c, ignoreCase = true) }.takeIf { it >= 0 }?.let { return it }
            }
            return null
        }

        val dateIdx = findHeaderIndex(BANK_DATE_HEADER_KEYWORDS) ?: return BillParseResult(
            BillImportSource.UNKNOWN, emptyList(), 0, 0, "未找到银行流水日期列"
        )
        val timeIdx = findHeaderIndex(listOf("交易时间", "时间", "Time"))?.takeIf { it != dateIdx }
        val debitIdx = findHeaderIndex(BANK_DEBIT_HEADERS)
        val creditIdx = findHeaderIndex(BANK_CREDIT_HEADERS)
        val singleAmountIdx = findHeaderIndex(BANK_SINGLE_AMOUNT_HEADERS)
        val directionIdx = findHeaderIndex(BANK_DIRECTION_HEADERS)
        val counterpartyIdx = findHeaderIndex(listOf("交易对方", "对方户名", "对方账户名称", "对方名称", "商户名称", "收付款人", "Merchant"))
        val summaryIdx = findHeaderIndex(listOf("摘要", "交易摘要", "附言", "备注", "用途", "交易说明", "交易描述", "Description", "Memo"))
        val currencyIdx = findHeaderIndex(listOf("币种", "货币", "Currency"))
        val txNoIdx = findHeaderIndex(listOf("交易流水号", "流水号", "凭证号", "参考号", "交易单号"))

        val items = mutableListOf<ImportedBillItem>()
        var skipped = 0
        var duplicates = 0
        val seenInFile = mutableSetOf<String>()

        fun List<String>.at(idx: Int?): String {
            if (idx == null || idx < 0 || idx >= size) return ""
            return this[idx].trim().trim('\t')
        }

        for (i in (headerIndex + 1) until lines.size) {
            val rawLine = lines[i].trim()
            if (rawLine.isEmpty() || rawLine.startsWith("---")) continue
            val cols = parseCsvLine(rawLine)
            if (cols.size <= dateIdx) {
                skipped++
                continue
            }

            val rawDate = cols.at(dateIdx)
            val rawTime = cols.at(timeIdx)
            val combinedDateTime = if (rawTime.isNotBlank() && !rawDate.contains(":")) "$rawDate $rawTime" else rawDate
            val occurredMs = parseFlexibleDateToEpochMs(combinedDateTime, zoneId)
                ?: parseFlexibleDateToEpochMs(rawDate, zoneId)
            if (occurredMs == null) {
                skipped++
                continue
            }

            val resolved: Pair<TransactionType, Long>? = when {
                debitIdx != null && creditIdx != null -> {
                    val debitVal = parseSignedAmountCents(cols.at(debitIdx))?.let { abs(it) } ?: 0L
                    val creditVal = parseSignedAmountCents(cols.at(creditIdx))?.let { abs(it) } ?: 0L
                    when {
                        debitVal > 0L -> TransactionType.EXPENSE to debitVal
                        creditVal > 0L -> TransactionType.INCOME to creditVal
                        else -> null
                    }
                }
                singleAmountIdx != null -> {
                    val signed = parseSignedAmountCents(cols.at(singleAmountIdx))
                    if (signed == null || signed == 0L) {
                        null
                    } else {
                        val dir = cols.at(directionIdx).lowercase()
                        val type = when {
                            dir.contains("支") || dir.contains("借") || dir.contains("出") || dir.contains("debit") -> TransactionType.EXPENSE
                            dir.contains("收") || dir.contains("贷") || dir.contains("入") || dir.contains("credit") -> TransactionType.INCOME
                            signed < 0L -> TransactionType.EXPENSE
                            else -> TransactionType.INCOME
                        }
                        type to abs(signed)
                    }
                }
                else -> null
            }

            if (resolved == null) {
                skipped++
                continue
            }

            val (type, amountCents) = resolved
            val counterparty = cols.at(counterpartyIdx)
            val summary = cols.at(summaryIdx)
            val currency = normalizeCurrencyCode(cols.at(currencyIdx), CurrencyConverter.DEFAULT_CURRENCY)
            val txNo = cols.at(txNoIdx)

            val fp = fingerprintOf(occurredMs, type, amountCents)
            val externalId = if (txNo.isNotBlank()) "bankcsv:$txNo" else "bankcsv:$fp:${summary.take(12).hashCode().toUInt().toString(16)}"
            val isDuplicate = externalId in existingExternalIds ||
                fp in existingFingerprints ||
                externalId in seenInFile
            seenInFile.add(externalId)
            if (isDuplicate) duplicates++

            val suggestedCategory = matchCategory(type, categories, "", counterparty, summary)
            val composedNote = listOf(counterparty, summary)
                .filter { it.isNotBlank() && it != "/" }
                .distinct()
                .joinToString(" · ")
                .ifBlank { "银行流水" }
                .take(80)

            items.add(
                ImportedBillItem(
                    externalId = externalId,
                    source = BillImportSource.BANK_CSV,
                    occurredAtEpochMs = occurredMs,
                    type = type,
                    amountCents = amountCents,
                    counterparty = counterparty,
                    description = summary,
                    paymentMethod = "银行流水 CSV",
                    suggestedCategoryId = suggestedCategory?.id,
                    suggestedCategoryName = suggestedCategory?.name ?: "未分类",
                    note = composedNote,
                    isDuplicate = isDuplicate,
                    currencyCode = currency
                )
            )
        }

        return BillParseResult(BillImportSource.BANK_CSV, items, skipped, duplicates)
    }

    // MARK: - Parsing Utilities

    private fun normalizeLines(rawText: String): List<String> {
        return rawText
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')
    }

    /**
     * Splits CSV text into logical records while preserving newlines inside RFC 4180 quoted fields.
     */
    internal fun splitCsvRecords(rawText: String): List<String> {
        val normalized = rawText
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
        if (normalized.isEmpty()) return emptyList()

        val records = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < normalized.length) {
            val ch = normalized[i]
            when {
                ch == '"' -> {
                    sb.append(ch)
                    if (inQuotes && i + 1 < normalized.length && normalized[i + 1] == '"') {
                        sb.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == '\n' && !inQuotes -> {
                    records.add(sb.toString())
                    sb.clear()
                }
                else -> sb.append(ch)
            }
            i++
        }
        records.add(sb.toString())
        return records
    }

    private fun parseSignedAmountCents(raw: String): Long? {
        var text = raw.trim()
        if (text.isEmpty() || text == "-" || text == "--" || text == "/") return null
        var negative = false
        if (text.startsWith("(") && text.endsWith(")")) {
            negative = true
            text = text.substring(1, text.length - 1).trim()
        }
        for (token in listOf("HK$", "US$", "NT$", "AU$", "CA$", "JP¥", "CN¥", "S$", "A$", "C$")) {
            text = text.replace(token, "", ignoreCase = true)
        }
        text = text
            .replace("¥", "")
            .replace("￥", "")
            .replace("$", "")
            .replace("€", "")
            .replace("£", "")
            .replace("₩", "")
            .replace(",", "")
            .replace(" ", "")
        if (text.startsWith("-")) {
            negative = true
            text = text.drop(1)
        } else if (text.startsWith("+")) {
            text = text.drop(1)
        }
        val value = text.toDoubleOrNull()?.takeIf { it.isFinite() && abs(it) <= 1_000_000_000_000.0 } ?: return null
        val cents = (value * 100.0).roundToLong()
        if (cents == 0L) return null
        return if (negative) -cents else cents
    }

    private fun parseFlexibleDateToEpochMs(raw: String, zoneId: ZoneId): Long? {
        val text = raw.trim().trim('\t')
        if (text.isEmpty()) return null
        for (fmt in DATETIME_FORMATTERS) {
            val parsed = runCatching { LocalDateTime.parse(text, fmt) }.getOrNull()
            if (parsed != null) {
                return parsed.atZone(zoneId).toInstant().toEpochMilli()
            }
        }
        for (fmt in DATE_ONLY_FORMATTERS) {
            val parsed = runCatching { LocalDate.parse(text, fmt) }.getOrNull()
            if (parsed != null) {
                return parsed.atTime(12, 0).atZone(zoneId).toInstant().toEpochMilli()
            }
        }
        return null
    }

    private fun normalizeCurrencyCode(raw: String, fallback: String): String {
        val upper = raw.trim().uppercase()
        if (upper.isEmpty()) return fallback.uppercase()
        return when {
            upper.contains("人民币") || upper == "CNY" || upper == "RMB" || upper == "¥" -> "CNY"
            upper.contains("美元") || upper.contains("USD") || upper == "$" -> "USD"
            upper.contains("港币") || upper.contains("港元") || upper.contains("HKD") -> "HKD"
            upper.contains("日元") || upper.contains("JPY") -> "JPY"
            upper.contains("欧元") || upper.contains("EUR") || upper == "€" -> "EUR"
            upper.contains("英镑") || upper.contains("GBP") || upper == "£" -> "GBP"
            upper.contains("新加坡") || upper.contains("SGD") -> "SGD"
            upper.contains("澳元") || upper.contains("AUD") -> "AUD"
            upper.contains("加元") || upper.contains("CAD") -> "CAD"
            upper.contains("韩元") || upper.contains("KRW") -> "KRW"
            upper.contains("台币") || upper.contains("TWD") -> "TWD"
            upper.length == 3 && upper.all { it in 'A'..'Z' } -> upper
            else -> fallback.uppercase()
        }
    }

    private fun detectDocumentCurrency(headerSample: String, fallback: String): String {
        return when {
            headerSample.contains("HKD", ignoreCase = true) || headerSample.contains("HK$", ignoreCase = true) || headerSample.contains("港币") || headerSample.contains("港元") -> "HKD"
            headerSample.contains("TWD", ignoreCase = true) || headerSample.contains("NT$", ignoreCase = true) || headerSample.contains("新台币") -> "TWD"
            headerSample.contains("SGD", ignoreCase = true) || headerSample.contains("S$", ignoreCase = true) || headerSample.contains("新加坡元") -> "SGD"
            headerSample.contains("AUD", ignoreCase = true) || headerSample.contains("AU$", ignoreCase = true) || headerSample.contains("澳元") -> "AUD"
            headerSample.contains("CAD", ignoreCase = true) || headerSample.contains("CA$", ignoreCase = true) || headerSample.contains("加元") -> "CAD"
            headerSample.contains("USD", ignoreCase = true) || headerSample.contains("US$", ignoreCase = true) || headerSample.contains("美元") -> "USD"
            headerSample.contains("EUR", ignoreCase = true) || headerSample.contains("欧元") -> "EUR"
            headerSample.contains("GBP", ignoreCase = true) || headerSample.contains("英镑") -> "GBP"
            headerSample.contains("JPY", ignoreCase = true) || headerSample.contains("JP¥", ignoreCase = true) || headerSample.contains("日元") -> "JPY"
            else -> fallback
        }
    }

    private fun detectLineCurrency(line: String, fallback: String): String {
        return when {
            line.contains("HKD", ignoreCase = true) || line.contains("HK$", ignoreCase = true) -> "HKD"
            line.contains("TWD", ignoreCase = true) || line.contains("NT$", ignoreCase = true) -> "TWD"
            line.contains("SGD", ignoreCase = true) || line.contains("S$", ignoreCase = true) -> "SGD"
            line.contains("AUD", ignoreCase = true) || line.contains("AU$", ignoreCase = true) || line.contains("A$", ignoreCase = true) -> "AUD"
            line.contains("CAD", ignoreCase = true) || line.contains("CA$", ignoreCase = true) || line.contains("C$", ignoreCase = true) -> "CAD"
            line.contains("JPY", ignoreCase = true) || line.contains("JP¥", ignoreCase = true) -> "JPY"
            line.contains("USD", ignoreCase = true) || line.contains("US$", ignoreCase = true) || line.contains("$") -> "USD"
            line.contains("EUR", ignoreCase = true) || line.contains("€") -> "EUR"
            line.contains("GBP", ignoreCase = true) || line.contains("£") -> "GBP"
            line.contains("KRW", ignoreCase = true) || line.contains("₩") -> "KRW"
            line.contains("CNY", ignoreCase = true) || line.contains("RMB", ignoreCase = true) || line.contains("人民币") -> "CNY"
            else -> fallback
        }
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
                "餐饮" to listOf("餐饮", "美食", "美团", "饿了么", "星巴克", "starbucks", "瑞幸", "肯德基", "麦当劳", "咖啡", "coffee", "奶茶", "拉面", "食堂", "便利店", "restaurants", "food & drink", "dining", "cafe", "bakery"),
                "交通" to listOf("交通", "出行", "地铁", "公交", "滴滴", "高德", "打车", "铁路", "12306", "停车", "加油", "高速", "航空", "transportation", "travel", "uber", "lyft", "gas", "airline", "transit"),
                "购物" to listOf("购物", "日用", "淘宝", "天猫", "京东", "拼多多", "超市", "盒马", "山姆", "屈臣氏", "百货", "shopping", "grocery", "groceries", "amazon", "apple", "target", "walmart", "costco", "merchandise"),
                "住房" to listOf("住房", "居住", "房租", "物业", "水电", "燃气", "宽带", "话费", "充值", "通讯", "utilities", "home", "rent", "hotel"),
                "娱乐" to listOf("娱乐", "电影", "游戏", "会员", "视频", "音乐", "steam", "网易云", "腾讯视频", "entertainment", "netflix", "spotify", "app store"),
                "医疗" to listOf("医疗", "医院", "药房", "大药房", "体检", "挂号", "诊所", "health", "medical", "pharmacy"),
                "学习" to listOf("教育", "学习", "培训", "书店", "课程", "考试", "education", "books")
            )
        } else {
            listOf(
                "工资" to listOf("工资", "薪资", "代发", "payroll", "salary"),
                "奖金" to listOf("奖金", "绩效", "补贴", "bonus"),
                "理财" to listOf("理财", "收益", "分红", "利息", "余额宝", "interest", "dividend", "cashback"),
                "红包" to listOf("红包", "转账", "refund", "credit")
            )
        }

        for ((catKeyword, triggers) in keywordGroups) {
            if (triggers.any { corpus.contains(it) }) {
                val found = active.firstOrNull { it.name.contains(catKeyword) && it.parentId == null }
                    ?: active.firstOrNull { it.name.contains(catKeyword) }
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
