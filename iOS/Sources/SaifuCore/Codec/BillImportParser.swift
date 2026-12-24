import Foundation

/// Pure Swift parser supporting:
/// 1) WeChat Pay (微信支付) CSV
/// 2) Alipay (支付宝) CSV
/// 3) Apple Card CSV
/// 4) Major Bank Statement CSV (CMB/ICBC/CCB/ABC/BOC/PingAn/generic bank exports)
/// 5) Bank Statement PDF extracted text
/// 6) User-defined Custom CSV Column Mapping Templates
///
/// Mirrored 1:1 with Android's BillImportParser.kt.
public enum BillImportParser {

    private static let dateTimeFormats: [String] = [
        "yyyy-MM-dd HH:mm:ss",
        "yyyy/MM/dd HH:mm:ss",
        "yyyy-MM-dd HH:mm",
        "yyyy/MM/dd HH:mm",
        "yyyy-M-d H:mm:ss",
        "yyyy/M/d H:mm:ss",
        "yyyy-M-d H:mm",
        "yyyy/M/d H:mm",
        "yyyyMMdd HH:mm:ss",
        "yyyyMMdd HH:mm"
    ]

    private static let dateOnlyFormats: [String] = [
        "yyyy-MM-dd",
        "yyyy/MM/dd",
        "yyyy-M-d",
        "yyyy/M/d",
        "yyyyMMdd",
        "MM/dd/yyyy",
        "M/d/yyyy",
        "yyyy年MM月dd日",
        "yyyy年M月d日",
        "yyyy.MM.dd"
    ]

    private static let bankDateHeaders = [
        "交易日期", "记账日期", "交易时间", "发生日期", "入账日期", "日期", "Date", "Transaction Date", "Post Date"
    ]
    private static let bankDebitHeaders = [
        "支出", "支出金额", "支出金额(元)", "借方发生额", "借方金额", "支取", "转出金额", "消费金额", "Debit", "Outflow"
    ]
    private static let bankCreditHeaders = [
        "收入", "收入金额", "收入金额(元)", "贷方发生额", "贷方金额", "存入", "转入金额", "Credit", "Inflow"
    ]
    private static let bankSingleAmountHeaders = [
        "交易金额", "发生额", "金额", "金额(元)", "金额（元）", "人民币金额", "记账金额", "发生金额", "Amount"
    ]
    private static let bankDirectionHeaders = [
        "收支标志", "收/支", "借贷标志", "借/贷", "交易方向", "方向", "Type"
    ]

    private static let pdfDatePattern = "(20\\d{2}[-/.年]\\d{1,2}[-/.月]\\d{1,2}日?|20\\d{6}|\\d{1,2}/\\d{1,2}/20\\d{2})"
    private static let pdfAmountPattern = "(?<![\\d.])([+-]?)\\s*(?:¥|￥|\\$|€|£)?\\s*(\\d{1,3}(?:,\\d{3})*\\.\\d{2}|\\d{1,7}\\.\\d{2})(?![\\d.])"

    public static func fingerprintOf(
        occurredAtEpochMs: Int64,
        type: TransactionType,
        amountCents: Int64
    ) -> String {
        "\(occurredAtEpochMs)|\(type.rawValue)|\(amountCents)"
    }

    public static func inspectCsvTable(rawText: String, maxSampleRows: Int = 6) -> CsvTablePreview {
        let lines = splitCsvRecords(rawText)
        guard !lines.isEmpty else {
            return CsvTablePreview(headerRowIndex: 0, headers: [], sampleRows: [], totalDataRows: 0)
        }

        var headerIdx = 0
        var bestCols: [String] = []
        for i in 0..<min(lines.count, 40) {
            let line = lines[i].trimmingCharacters(in: .whitespacesAndNewlines)
            if line.isEmpty || line.hasPrefix("---") { continue }
            let cols = parseCsvLine(line).map {
                $0.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines.union(CharacterSet(charactersIn: "\t")))
            }
            let nonEmpty = cols.filter { !$0.isEmpty }.count
            if cols.count >= 3 && nonEmpty >= 2 {
                headerIdx = i
                bestCols = cols
                break
            }
        }
        if bestCols.isEmpty {
            bestCols = parseCsvLine(lines[0]).map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
        }

        var sampleRows: [[String]] = []
        var totalData = 0
        if headerIdx + 1 < lines.count {
            for i in (headerIdx + 1)..<lines.count {
                let line = lines[i].trimmingCharacters(in: .whitespacesAndNewlines)
                if line.isEmpty || line.hasPrefix("---") { continue }
                let cols = parseCsvLine(line).map {
                    $0.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines.union(CharacterSet(charactersIn: "\t")))
                }
                if cols.allSatisfy({ $0.isEmpty }) { continue }
                totalData += 1
                if sampleRows.count < maxSampleRows {
                    sampleRows.append(cols)
                }
            }
        }

        let headers = bestCols.enumerated().map { idx, name in
            name.isEmpty ? "列 \(idx + 1)" : name
        }
        return CsvTablePreview(
            headerRowIndex: headerIdx,
            headers: headers,
            sampleRows: sampleRows,
            totalDataRows: totalData
        )
    }

    public static func parseCsv(
        rawText: String,
        categories: [Category],
        existingTransactions: [Transaction],
        timeZone: TimeZone = .current
    ) -> BillParseResult {
        let lines = splitCsvRecords(rawText)
        if lines.allSatisfy({ $0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }) {
            return BillParseResult(source: .unknown, items: [], skippedCount: 0, duplicateCount: 0, errorMessage: "文件内容为空")
        }

        let existingExternalIds = Set(
            existingTransactions.compactMap { tx -> String? in
                guard let ext = tx.externalId?.trimmingCharacters(in: .whitespacesAndNewlines), !ext.isEmpty else { return nil }
                return ext
            }
        )
        let existingFingerprints = Set(
            existingTransactions.map { fingerprintOf(occurredAtEpochMs: $0.occurredAtEpochMs, type: $0.type, amountCents: $0.amountCents) }
        )

        var headerIndex = -1
        var detectedSource: BillImportSource = .unknown
        var headers: [String] = []

        for (i, rawLine) in lines.enumerated() {
            let line = rawLine.trimmingCharacters(in: .whitespacesAndNewlines)
            if line.isEmpty { continue }
            let cols = parseCsvLine(line).map {
                $0.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines.union(CharacterSet(charactersIn: "\t")))
            }

            if cols.contains("交易时间") && cols.contains("收/支") && cols.contains(where: { $0.contains("交易单号") }) {
                headerIndex = i
                detectedSource = .wechat
                headers = cols
                break
            }
            if (cols.contains("交易时间") || cols.contains("交易创建时间"))
                && cols.contains("收/支")
                && cols.contains(where: { $0.contains("交易订单号") || $0 == "交易号" }) {
                headerIndex = i
                detectedSource = .alipay
                headers = cols
                break
            }
            if cols.contains(where: { $0.caseInsensitiveCompare("Transaction Date") == .orderedSame })
                && cols.contains(where: { $0.localizedCaseInsensitiveContains("Amount") })
                && (cols.contains(where: { $0.caseInsensitiveCompare("Merchant") == .orderedSame })
                    || cols.contains(where: { $0.caseInsensitiveCompare("Clearing Date") == .orderedSame })) {
                headerIndex = i
                detectedSource = .appleCard
                headers = cols
                break
            }

            let hasBankDate = cols.contains { h in
                bankDateHeaders.contains(where: { h.caseInsensitiveCompare($0) == .orderedSame || h.localizedCaseInsensitiveContains($0) })
            }
            let hasBankAmount = cols.contains { h in
                bankDebitHeaders.contains(where: { h.caseInsensitiveCompare($0) == .orderedSame || h.localizedCaseInsensitiveContains($0) })
                    || bankCreditHeaders.contains(where: { h.caseInsensitiveCompare($0) == .orderedSame || h.localizedCaseInsensitiveContains($0) })
                    || bankSingleAmountHeaders.contains(where: { h.caseInsensitiveCompare($0) == .orderedSame || h.localizedCaseInsensitiveContains($0) })
            }
            if cols.count >= 3 && hasBankDate && hasBankAmount {
                headerIndex = i
                detectedSource = .bankCsv
                headers = cols
                break
            }
        }

        if headerIndex < 0 || detectedSource == .unknown {
            return BillParseResult(
                source: .unknown,
                items: [],
                skippedCount: 0,
                duplicateCount: 0,
                errorMessage: "未自动识别账单表头，可使用下方「自定义 CSV 映射模板」手动指定列映射"
            )
        }

        let dtFormatters = makeFormatters(dateTimeFormats, timeZone: timeZone)
        let dFormatters = makeFormatters(dateOnlyFormats, timeZone: timeZone)

        switch detectedSource {
        case .wechat, .alipay:
            return parseWechatOrAlipay(
                source: detectedSource,
                lines: lines,
                headerIndex: headerIndex,
                headers: headers,
                categories: categories,
                existingExternalIds: existingExternalIds,
                existingFingerprints: existingFingerprints,
                dtFormatters: dtFormatters,
                dFormatters: dFormatters
            )
        case .appleCard:
            return parseAppleCard(
                lines: lines,
                headerIndex: headerIndex,
                headers: headers,
                categories: categories,
                existingExternalIds: existingExternalIds,
                existingFingerprints: existingFingerprints,
                dtFormatters: dtFormatters,
                dFormatters: dFormatters
            )
        case .bankCsv:
            return parseBankCsv(
                lines: lines,
                headerIndex: headerIndex,
                headers: headers,
                categories: categories,
                existingExternalIds: existingExternalIds,
                existingFingerprints: existingFingerprints,
                dtFormatters: dtFormatters,
                dFormatters: dFormatters
            )
        default:
            return BillParseResult(source: .unknown, items: [], skippedCount: 0, duplicateCount: 0, errorMessage: "不支持的账单格式")
        }
    }

    public static func parseWithCustomTemplate(
        rawText: String,
        template: CustomCsvMappingTemplate,
        categories: [Category],
        existingTransactions: [Transaction],
        timeZone: TimeZone = .current
    ) -> BillParseResult {
        let lines = splitCsvRecords(rawText)
        guard !lines.isEmpty else {
            return BillParseResult(source: .customCsv, items: [], skippedCount: 0, duplicateCount: 0, errorMessage: "文件内容为空")
        }

        let existingExternalIds = Set(existingTransactions.compactMap { $0.externalId?.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty })
        let existingFingerprints = Set(existingTransactions.map { fingerprintOf(occurredAtEpochMs: $0.occurredAtEpochMs, type: $0.type, amountCents: $0.amountCents) })
        let dtFormatters = makeFormatters(dateTimeFormats, timeZone: timeZone)
        let dFormatters = makeFormatters(dateOnlyFormats, timeZone: timeZone)

        let startRow = max(template.headerRowIndex + 1, 0)
        var items: [ImportedBillItem] = []
        var skipped = 0
        var duplicates = 0
        var seenInFile: Set<String> = []

        func at(_ cols: [String], _ idx: Int?) -> String {
            guard let idx, idx >= 0, idx < cols.count else { return "" }
            return cols[idx].trimmingCharacters(in: CharacterSet.whitespacesAndNewlines.union(CharacterSet(charactersIn: "\t")))
        }

        if startRow < lines.count {
            for i in startRow..<lines.count {
                let rawLine = lines[i].trimmingCharacters(in: .whitespacesAndNewlines)
                if rawLine.isEmpty || rawLine.hasPrefix("---") { continue }
                let cols = parseCsvLine(rawLine)
                if cols.count <= template.dateColumnIndex {
                    skipped += 1
                    continue
                }

                let rawDate = at(cols, template.dateColumnIndex)
                guard let occurredMs = parseFlexibleDateToEpochMs(rawDate, dtFormatters: dtFormatters, dFormatters: dFormatters) else {
                    skipped += 1
                    continue
                }

                let rawMain = at(cols, template.amountColumnIndex)
                let rawInc = at(cols, template.incomeAmountColumnIndex)
                let rawDir = at(cols, template.directionColumnIndex)

                let resolved: (TransactionType, Int64)?
                if template.incomeAmountColumnIndex != nil {
                    let expVal = parseSignedAmountCents(rawMain).map { abs($0) } ?? 0
                    let incVal = parseSignedAmountCents(rawInc).map { abs($0) } ?? 0
                    if expVal > 0 { resolved = (.expense, expVal) }
                    else if incVal > 0 { resolved = (.income, incVal) }
                    else { resolved = nil }
                } else if template.directionColumnIndex != nil && !rawDir.isEmpty {
                    let amt = parseSignedAmountCents(rawMain).map { abs($0) } ?? 0
                    let lowerDir = rawDir.lowercased()
                    if amt <= 0 {
                        resolved = nil
                    } else if template.expenseKeywords.contains(where: { lowerDir.contains($0.lowercased()) }) {
                        resolved = (.expense, amt)
                    } else if template.incomeKeywords.contains(where: { lowerDir.contains($0.lowercased()) }) {
                        resolved = (.income, amt)
                    } else {
                        resolved = nil
                    }
                } else if let signed = parseSignedAmountCents(rawMain), signed != 0 {
                    if template.positiveAmountIsExpense {
                        resolved = signed > 0 ? (.expense, signed) : (.income, abs(signed))
                    } else {
                        resolved = signed < 0 ? (.expense, abs(signed)) : (.income, signed)
                    }
                } else {
                    resolved = nil
                }

                guard let (type, amountCents) = resolved else {
                    skipped += 1
                    continue
                }

                let counterparty = at(cols, template.counterpartyColumnIndex)
                let description = at(cols, template.descriptionColumnIndex)
                let rawCat = at(cols, template.categoryColumnIndex)
                let rawNote = at(cols, template.noteColumnIndex)
                let currency = normalizeCurrencyCode(at(cols, template.currencyColumnIndex), fallback: template.defaultCurrencyCode)

                let fp = fingerprintOf(occurredAtEpochMs: occurredMs, type: type, amountCents: amountCents)
                let externalId = "custom:\(template.id):\(fp)"
                let isDuplicate = existingExternalIds.contains(externalId)
                    || existingFingerprints.contains(fp)
                    || seenInFile.contains(externalId)
                seenInFile.insert(externalId)
                if isDuplicate { duplicates += 1 }

                let suggested = matchCategory(type: type, categories: categories, rawCategory: rawCat, counterparty: counterparty, description: description)
                let noteParts = uniqueNonEmpty([counterparty, description, rawNote])
                let composedNote = String((noteParts.isEmpty ? template.name : noteParts.joined(separator: " · ")).prefix(80))

                items.append(
                    ImportedBillItem(
                        externalId: externalId,
                        source: .customCsv,
                        occurredAtEpochMs: occurredMs,
                        type: type,
                        amountCents: amountCents,
                        counterparty: counterparty,
                        description: description,
                        paymentMethod: template.name,
                        suggestedCategoryId: suggested?.id,
                        suggestedCategoryName: suggested?.name ?? "未分类",
                        note: composedNote,
                        isDuplicate: isDuplicate,
                        currencyCode: currency
                    )
                )
            }
        }

        return BillParseResult(
            source: .customCsv,
            items: items,
            skippedCount: skipped,
            duplicateCount: duplicates,
            errorMessage: items.isEmpty ? "按当前模板未解析到有效记录，请检查日期列与金额列映射" : nil
        )
    }

    public static func parseBankPdfText(
        rawText: String,
        categories: [Category],
        existingTransactions: [Transaction],
        defaultCurrency: String = CurrencyConverter.defaultCurrency,
        timeZone: TimeZone = .current
    ) -> BillParseResult {
        let lines = normalizeLines(rawText)
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
        guard !lines.isEmpty else {
            return BillParseResult(source: .bankPdf, items: [], skippedCount: 0, duplicateCount: 0, errorMessage: "PDF 文本为空或未能提取到有效内容")
        }

        let existingExternalIds = Set(existingTransactions.compactMap { $0.externalId?.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty })
        let existingFingerprints = Set(existingTransactions.map { fingerprintOf(occurredAtEpochMs: $0.occurredAtEpochMs, type: $0.type, amountCents: $0.amountCents) })
        let dtFormatters = makeFormatters(dateTimeFormats, timeZone: timeZone)
        let dFormatters = makeFormatters(dateOnlyFormats, timeZone: timeZone)

        let dateRegex = try? NSRegularExpression(pattern: pdfDatePattern, options: [])
        let amountRegex = try? NSRegularExpression(pattern: pdfAmountPattern, options: [])
        let docCurrency = detectDocumentCurrency(lines.prefix(25).joined(separator: " "), fallback: defaultCurrency)

        var items: [ImportedBillItem] = []
        var skipped = 0
        var duplicates = 0
        var seenInFile: Set<String> = []

        for line in lines {
            let lower = line.lowercased()
            if lower.contains("起止日期") || lower.contains("打印日期") || lower.contains("对账单周期")
                || lower.contains("本期合计") || lower.contains("总计") || lower.contains("statement period") {
                continue
            }

            let fullRange = NSRange(line.startIndex..., in: line)
            guard let dm = dateRegex?.firstMatch(in: line, options: [], range: fullRange),
                  let dRange = Range(dm.range, in: line) else { continue }
            let rawDate = String(line[dRange])
            guard let occurredMs = parseFlexibleDateToEpochMs(rawDate, dtFormatters: dtFormatters, dFormatters: dFormatters) else { continue }

            let amountMatches = amountRegex?.matches(in: line, options: [], range: fullRange) ?? []
            guard let primaryMatch = amountMatches.first,
                  primaryMatch.numberOfRanges >= 3,
                  let signRange = Range(primaryMatch.range(at: 1), in: line),
                  let numRange = Range(primaryMatch.range(at: 2), in: line) else {
                skipped += 1
                continue
            }

            let sign = String(line[signRange])
            let cleanNum = String(line[numRange]).replacingOccurrences(of: ",", with: "")
            guard let amountCents = MoneyFormatter.parseYuanToCents(cleanNum), amountCents > 0 else {
                skipped += 1
                continue
            }

            let currency = detectLineCurrency(line, fallback: docCurrency)
            let type: TransactionType
            if sign == "-" {
                type = .expense
            } else if sign == "+" {
                type = .income
            } else if line.contains("工资") || line.contains("代发") || line.contains("入账")
                || line.contains("收入") || line.contains("存入") || line.contains("转入")
                || line.contains("退税") || line.contains("利息") || line.contains("贷方") {
                type = .income
            } else {
                type = .expense
            }

            var summary = line.replacingOccurrences(of: rawDate, with: " ")
            for am in amountMatches {
                if let r = Range(am.range, in: line) {
                    summary = summary.replacingOccurrences(of: String(line[r]), with: " ")
                }
            }
            summary = summary
                .replacingOccurrences(of: "\\b(?:CNY|RMB|USD|HKD|EUR|GBP|JPY)\\b", with: " ", options: [.regularExpression, .caseInsensitive])
                .replacingOccurrences(of: "人民币|美元|港币|支出|收入|借|贷", with: " ", options: .regularExpression)
                .components(separatedBy: .whitespacesAndNewlines)
                .filter { !$0.isEmpty }
                .joined(separator: " ")
            summary = String(summary.prefix(80))

            let fp = fingerprintOf(occurredAtEpochMs: occurredMs, type: type, amountCents: amountCents)
            let suffix = QuickBookkeepingParser.sha256Short(String(summary.prefix(16))).prefix(8)
            let externalId = "bankpdf:\(fp):\(suffix)"
            let isDuplicate = existingExternalIds.contains(externalId)
                || existingFingerprints.contains(fp)
                || seenInFile.contains(externalId)
            seenInFile.insert(externalId)
            if isDuplicate { duplicates += 1 }

            let suggested = matchCategory(type: type, categories: categories, rawCategory: "", counterparty: summary, description: "")
            items.append(
                ImportedBillItem(
                    externalId: externalId,
                    source: .bankPdf,
                    occurredAtEpochMs: occurredMs,
                    type: type,
                    amountCents: amountCents,
                    counterparty: String(summary.prefix(32)),
                    description: summary,
                    paymentMethod: "银行 PDF 账单",
                    suggestedCategoryId: suggested?.id,
                    suggestedCategoryName: suggested?.name ?? "未分类",
                    note: summary.isEmpty ? "银行账单明细" : summary,
                    isDuplicate: isDuplicate,
                    currencyCode: currency
                )
            )
        }

        return BillParseResult(
            source: .bankPdf,
            items: items,
            skippedCount: skipped,
            duplicateCount: duplicates,
            errorMessage: items.isEmpty ? "未在 PDF 文本中识别到「日期 + 金额」格式的流水记录" : nil
        )
    }

    // MARK: - Format-specific CSV Parsers

    private static func parseWechatOrAlipay(
        source: BillImportSource,
        lines: [String],
        headerIndex: Int,
        headers: [String],
        categories: [Category],
        existingExternalIds: Set<String>,
        existingFingerprints: Set<String>,
        dtFormatters: [DateFormatter],
        dFormatters: [DateFormatter]
    ) -> BillParseResult {
        var colMap: [String: Int] = [:]
        for (idx, name) in headers.enumerated() where colMap[name] == nil {
            colMap[name] = idx
        }
        func colValue(_ cols: [String], _ names: String...) -> String {
            for name in names {
                if let idx = colMap[name], idx < cols.count {
                    return cols[idx].trimmingCharacters(in: CharacterSet.whitespacesAndNewlines.union(CharacterSet(charactersIn: "\t")))
                }
            }
            return ""
        }

        var items: [ImportedBillItem] = []
        var skipped = 0
        var duplicates = 0
        var seenInFile: Set<String> = []

        for i in (headerIndex + 1)..<lines.count {
            let rawLine = lines[i].trimmingCharacters(in: .whitespacesAndNewlines)
            if rawLine.isEmpty || rawLine.hasPrefix("---") { continue }
            let cols = parseCsvLine(rawLine)
            if cols.count < 5 { skipped += 1; continue }

            let direction = colValue(cols, "收/支")
            let type: TransactionType
            switch direction {
            case "支出": type = .expense
            case "收入": type = .income
            default: skipped += 1; continue
            }

            let status = colValue(cols, "当前状态", "交易状态")
            if status.contains("已关闭") || status.contains("交易关闭") || status.contains("已全额退款") || status.contains("退款成功") {
                skipped += 1
                continue
            }

            let rawAmount = colValue(cols, "金额(元)", "金额", "金额（元）")
                .replacingOccurrences(of: "¥", with: "")
                .replacingOccurrences(of: "￥", with: "")
                .replacingOccurrences(of: ",", with: "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
            guard let amountCents = MoneyFormatter.parseYuanToCents(rawAmount), amountCents > 0 else {
                skipped += 1
                continue
            }

            let rawTime = colValue(cols, "交易时间", "交易创建时间")
            guard let occurredMs = parseFlexibleDateToEpochMs(rawTime, dtFormatters: dtFormatters, dFormatters: dFormatters) else {
                skipped += 1
                continue
            }

            let counterparty = colValue(cols, "交易对方")
            let rawDesc = colValue(cols, "商品", "商品说明", "商品名称")
            let description = rawDesc == "/" ? "" : rawDesc
            let alipayCat = colValue(cols, "交易分类", "交易类型")
            let paymentMethod = colValue(cols, "支付方式", "收/付款方式")
            let rawNoteField = colValue(cols, "备注")
            let cleanNote = rawNoteField == "/" ? "" : rawNoteField
            let txNo = colValue(cols, "交易单号", "交易订单号", "交易号")
                .replacingOccurrences(of: "\t", with: "")
                .trimmingCharacters(in: .whitespacesAndNewlines)

            let prefix = source == .wechat ? "wechat" : "alipay"
            let fp = fingerprintOf(occurredAtEpochMs: occurredMs, type: type, amountCents: amountCents)
            let externalId = txNo.isEmpty ? "\(prefix):\(fp)" : "\(prefix):\(txNo)"

            let isDuplicate = existingExternalIds.contains(externalId)
                || existingFingerprints.contains(fp)
                || seenInFile.contains(externalId)
            seenInFile.insert(externalId)
            if isDuplicate { duplicates += 1 }

            let suggested = matchCategory(type: type, categories: categories, rawCategory: alipayCat, counterparty: counterparty, description: description)
            let composedNote = String(uniqueNonEmpty([counterparty, description, cleanNote]).joined(separator: " · ").prefix(80))

            items.append(
                ImportedBillItem(
                    externalId: externalId,
                    source: source,
                    occurredAtEpochMs: occurredMs,
                    type: type,
                    amountCents: amountCents,
                    counterparty: counterparty,
                    description: description,
                    paymentMethod: paymentMethod,
                    suggestedCategoryId: suggested?.id,
                    suggestedCategoryName: suggested?.name ?? "未分类",
                    note: composedNote,
                    isDuplicate: isDuplicate,
                    currencyCode: CurrencyConverter.defaultCurrency
                )
            )
        }

        return BillParseResult(source: source, items: items, skippedCount: skipped, duplicateCount: duplicates)
    }

    private static func parseAppleCard(
        lines: [String],
        headerIndex: Int,
        headers: [String],
        categories: [Category],
        existingExternalIds: Set<String>,
        existingFingerprints: Set<String>,
        dtFormatters: [DateFormatter],
        dFormatters: [DateFormatter]
    ) -> BillParseResult {
        var colMap: [String: Int] = [:]
        for (idx, name) in headers.enumerated() where colMap[name.lowercased()] == nil {
            colMap[name.lowercased()] = idx
        }
        func colValue(_ cols: [String], _ names: String...) -> String {
            for name in names {
                if let idx = colMap[name.lowercased()], idx < cols.count {
                    return cols[idx].trimmingCharacters(in: .whitespacesAndNewlines)
                }
            }
            return ""
        }

        var items: [ImportedBillItem] = []
        var skipped = 0
        var duplicates = 0
        var seenInFile: Set<String> = []

        for i in (headerIndex + 1)..<lines.count {
            let rawLine = lines[i].trimmingCharacters(in: .whitespacesAndNewlines)
            if rawLine.isEmpty { continue }
            let cols = parseCsvLine(rawLine)
            if cols.count < 4 { skipped += 1; continue }

            let rawType = colValue(cols, "Type").lowercased()
            if rawType == "payment" { skipped += 1; continue }

            let rawDate = colValue(cols, "Transaction Date", "Clearing Date")
            guard let occurredMs = parseFlexibleDateToEpochMs(rawDate, dtFormatters: dtFormatters, dFormatters: dFormatters) else {
                skipped += 1
                continue
            }

            let rawAmount = colValue(cols, "Amount (USD)", "Amount")
            guard let signedCents = parseSignedAmountCents(rawAmount), signedCents != 0 else {
                skipped += 1
                continue
            }

            let type: TransactionType = (rawType.contains("credit") || rawType.contains("refund") || signedCents < 0) ? .income : .expense
            let amountCents = abs(signedCents)
            let merchant = colValue(cols, "Merchant")
            let description = colValue(cols, "Description")
            let appleCat = colValue(cols, "Category")
            let purchasedBy = colValue(cols, "Purchased By")

            let fp = fingerprintOf(occurredAtEpochMs: occurredMs, type: type, amountCents: amountCents)
            let suffix = QuickBookkeepingParser.sha256Short(String(merchant.prefix(16))).prefix(8)
            let externalId = "applecard:\(fp):\(suffix)"
            let isDuplicate = existingExternalIds.contains(externalId)
                || existingFingerprints.contains(fp)
                || seenInFile.contains(externalId)
            seenInFile.insert(externalId)
            if isDuplicate { duplicates += 1 }

            let suggested = matchCategory(type: type, categories: categories, rawCategory: appleCat, counterparty: merchant, description: description)
            let descPart = description.caseInsensitiveCompare(merchant) == .orderedSame ? "" : description
            let composedNote = String(uniqueNonEmpty([merchant, descPart]).joined(separator: " · ").prefix(80))

            items.append(
                ImportedBillItem(
                    externalId: externalId,
                    source: .appleCard,
                    occurredAtEpochMs: occurredMs,
                    type: type,
                    amountCents: amountCents,
                    counterparty: merchant,
                    description: description,
                    paymentMethod: purchasedBy.isEmpty ? "Apple Card" : "Apple Card (\(purchasedBy))",
                    suggestedCategoryId: suggested?.id,
                    suggestedCategoryName: suggested?.name ?? "未分类",
                    note: composedNote,
                    isDuplicate: isDuplicate,
                    currencyCode: "USD"
                )
            )
        }

        return BillParseResult(source: .appleCard, items: items, skippedCount: skipped, duplicateCount: duplicates)
    }

    private static func parseBankCsv(
        lines: [String],
        headerIndex: Int,
        headers: [String],
        categories: [Category],
        existingExternalIds: Set<String>,
        existingFingerprints: Set<String>,
        dtFormatters: [DateFormatter],
        dFormatters: [DateFormatter]
    ) -> BillParseResult {
        func findHeaderIndex(_ candidates: [String]) -> Int? {
            for c in candidates {
                if let idx = headers.firstIndex(where: { $0.caseInsensitiveCompare(c) == .orderedSame }) { return idx }
            }
            for c in candidates {
                if let idx = headers.firstIndex(where: { $0.localizedCaseInsensitiveContains(c) }) { return idx }
            }
            return nil
        }

        guard let dateIdx = findHeaderIndex(bankDateHeaders) else {
            return BillParseResult(source: .unknown, items: [], skippedCount: 0, duplicateCount: 0, errorMessage: "未找到银行流水日期列")
        }
        let timeIdx = findHeaderIndex(["交易时间", "时间", "Time"]).flatMap { $0 == dateIdx ? nil : $0 }
        let debitIdx = findHeaderIndex(bankDebitHeaders)
        let creditIdx = findHeaderIndex(bankCreditHeaders)
        let singleAmountIdx = findHeaderIndex(bankSingleAmountHeaders)
        let directionIdx = findHeaderIndex(bankDirectionHeaders)
        let counterpartyIdx = findHeaderIndex(["交易对方", "对方户名", "对方账户名称", "对方名称", "商户名称", "收付款人", "Merchant"])
        let summaryIdx = findHeaderIndex(["摘要", "交易摘要", "附言", "备注", "用途", "交易说明", "交易描述", "Description", "Memo"])
        let currencyIdx = findHeaderIndex(["币种", "货币", "Currency"])
        let txNoIdx = findHeaderIndex(["交易流水号", "流水号", "凭证号", "参考号", "交易单号"])

        var items: [ImportedBillItem] = []
        var skipped = 0
        var duplicates = 0
        var seenInFile: Set<String> = []

        func at(_ cols: [String], _ idx: Int?) -> String {
            guard let idx, idx >= 0, idx < cols.count else { return "" }
            return cols[idx].trimmingCharacters(in: CharacterSet.whitespacesAndNewlines.union(CharacterSet(charactersIn: "\t")))
        }

        for i in (headerIndex + 1)..<lines.count {
            let rawLine = lines[i].trimmingCharacters(in: .whitespacesAndNewlines)
            if rawLine.isEmpty || rawLine.hasPrefix("---") { continue }
            let cols = parseCsvLine(rawLine)
            if cols.count <= dateIdx { skipped += 1; continue }

            let rawDate = at(cols, dateIdx)
            let rawTime = at(cols, timeIdx)
            let combined = (!rawTime.isEmpty && !rawDate.contains(":")) ? "\(rawDate) \(rawTime)" : rawDate
            guard let occurredMs = parseFlexibleDateToEpochMs(combined, dtFormatters: dtFormatters, dFormatters: dFormatters)
                    ?? parseFlexibleDateToEpochMs(rawDate, dtFormatters: dtFormatters, dFormatters: dFormatters) else {
                skipped += 1
                continue
            }

            let resolved: (TransactionType, Int64)?
            if let dIdx = debitIdx, let cIdx = creditIdx {
                let debitVal = parseSignedAmountCents(at(cols, dIdx)).map { abs($0) } ?? 0
                let creditVal = parseSignedAmountCents(at(cols, cIdx)).map { abs($0) } ?? 0
                if debitVal > 0 { resolved = (.expense, debitVal) }
                else if creditVal > 0 { resolved = (.income, creditVal) }
                else { resolved = nil }
            } else if let sIdx = singleAmountIdx, let signed = parseSignedAmountCents(at(cols, sIdx)), signed != 0 {
                let dir = at(cols, directionIdx).lowercased()
                let type: TransactionType
                if dir.contains("支") || dir.contains("借") || dir.contains("出") || dir.contains("debit") {
                    type = .expense
                } else if dir.contains("收") || dir.contains("贷") || dir.contains("入") || dir.contains("credit") {
                    type = .income
                } else {
                    type = signed < 0 ? .expense : .income
                }
                resolved = (type, abs(signed))
            } else {
                resolved = nil
            }

            guard let (type, amountCents) = resolved else {
                skipped += 1
                continue
            }

            let counterparty = at(cols, counterpartyIdx)
            let summary = at(cols, summaryIdx)
            let currency = normalizeCurrencyCode(at(cols, currencyIdx), fallback: CurrencyConverter.defaultCurrency)
            let txNo = at(cols, txNoIdx)

            let fp = fingerprintOf(occurredAtEpochMs: occurredMs, type: type, amountCents: amountCents)
            let suffix = QuickBookkeepingParser.sha256Short(String(summary.prefix(12))).prefix(8)
            let externalId = txNo.isEmpty ? "bankcsv:\(fp):\(suffix)" : "bankcsv:\(txNo)"
            let isDuplicate = existingExternalIds.contains(externalId)
                || existingFingerprints.contains(fp)
                || seenInFile.contains(externalId)
            seenInFile.insert(externalId)
            if isDuplicate { duplicates += 1 }

            let suggested = matchCategory(type: type, categories: categories, rawCategory: "", counterparty: counterparty, description: summary)
            let noteParts = uniqueNonEmpty([counterparty, summary])
            let composedNote = String((noteParts.isEmpty ? "银行流水" : noteParts.joined(separator: " · ")).prefix(80))

            items.append(
                ImportedBillItem(
                    externalId: externalId,
                    source: .bankCsv,
                    occurredAtEpochMs: occurredMs,
                    type: type,
                    amountCents: amountCents,
                    counterparty: counterparty,
                    description: summary,
                    paymentMethod: "银行流水 CSV",
                    suggestedCategoryId: suggested?.id,
                    suggestedCategoryName: suggested?.name ?? "未分类",
                    note: composedNote,
                    isDuplicate: isDuplicate,
                    currencyCode: currency
                )
            )
        }

        return BillParseResult(source: .bankCsv, items: items, skippedCount: skipped, duplicateCount: duplicates)
    }

    // MARK: - Utilities

    private static func normalizeLines(_ rawText: String) -> [String] {
        var cleaned = rawText
        if cleaned.hasPrefix("\u{FEFF}") { cleaned.removeFirst() }
        return cleaned
            .replacingOccurrences(of: "\r\n", with: "\n")
            .replacingOccurrences(of: "\r", with: "\n")
            .components(separatedBy: "\n")
    }

    /// Splits CSV text into logical records while preserving newlines inside RFC 4180 quoted fields.
    public static func splitCsvRecords(_ rawText: String) -> [String] {
        var cleaned = rawText
        if cleaned.hasPrefix("\u{FEFF}") { cleaned.removeFirst() }
        let normalized = cleaned
            .replacingOccurrences(of: "\r\n", with: "\n")
            .replacingOccurrences(of: "\r", with: "\n")
        guard !normalized.isEmpty else { return [] }

        var records: [String] = []
        var current = ""
        var inQuotes = false
        let chars = Array(normalized)
        var i = 0
        while i < chars.count {
            let ch = chars[i]
            if ch == "\"" {
                current.append(ch)
                if inQuotes && i + 1 < chars.count && chars[i + 1] == "\"" {
                    current.append("\"")
                    i += 1
                } else {
                    inQuotes.toggle()
                }
            } else if ch == "\n" && !inQuotes {
                records.append(current)
                current = ""
            } else {
                current.append(ch)
            }
            i += 1
        }
        records.append(current)
        return records
    }

    private static func makeFormatters(_ formats: [String], timeZone: TimeZone) -> [DateFormatter] {
        formats.map { fmt in
            let df = DateFormatter()
            df.locale = Locale(identifier: "en_US_POSIX")
            df.timeZone = timeZone
            df.dateFormat = fmt
            return df
        }
    }

    private static func parseFlexibleDateToEpochMs(
        _ raw: String,
        dtFormatters: [DateFormatter],
        dFormatters: [DateFormatter]
    ) -> Int64? {
        let text = raw.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines.union(CharacterSet(charactersIn: "\t")))
        guard !text.isEmpty else { return nil }
        for df in dtFormatters {
            if let date = df.date(from: text) {
                return Int64(date.timeIntervalSince1970 * 1000)
            }
        }
        for df in dFormatters {
            if let date = df.date(from: text) {
                // Anchor date-only bills at 12:00 local noon via Calendar (DST-safe, matching Android)
                var cal = Calendar(identifier: .gregorian)
                cal.timeZone = df.timeZone ?? .current
                var comps = cal.dateComponents([.year, .month, .day], from: date)
                comps.hour = 12
                comps.minute = 0
                comps.second = 0
                if let noon = cal.date(from: comps) {
                    return Int64(noon.timeIntervalSince1970 * 1000)
                }
                return Int64((date.timeIntervalSince1970 + 12 * 3600) * 1000)
            }
        }
        return nil
    }

    private static func parseSignedAmountCents(_ raw: String) -> Int64? {
        var text = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if text.isEmpty || text == "-" || text == "--" || text == "/" { return nil }
        var negative = false
        if text.hasPrefix("(") && text.hasSuffix(")") {
            negative = true
            text = String(text.dropFirst().dropLast()).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        for token in ["HK$", "US$", "NT$", "AU$", "CA$", "JP¥", "CN¥", "S$", "A$", "C$"] {
            text = text.replacingOccurrences(of: token, with: "", options: .caseInsensitive)
        }
        for token in ["¥", "￥", "$", "€", "£", "₩", ",", " "] {
            text = text.replacingOccurrences(of: token, with: "")
        }
        if text.hasPrefix("-") {
            negative = true
            text.removeFirst()
        } else if text.hasPrefix("+") {
            text.removeFirst()
        }
        guard let value = Double(text), value.isFinite, abs(value) <= 1_000_000_000_000.0 else { return nil }
        let cents = Int64((value * 100.0).rounded())
        guard cents != 0 else { return nil }
        return negative ? -cents : cents
    }

    private static func normalizeCurrencyCode(_ raw: String, fallback: String) -> String {
        let upper = raw.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        if upper.isEmpty { return fallback.uppercased() }
        if upper.contains("人民币") || upper == "CNY" || upper == "RMB" || upper == "¥" { return "CNY" }
        if upper.contains("美元") || upper.contains("USD") || upper == "$" { return "USD" }
        if upper.contains("港币") || upper.contains("港元") || upper.contains("HKD") { return "HKD" }
        if upper.contains("日元") || upper.contains("JPY") { return "JPY" }
        if upper.contains("欧元") || upper.contains("EUR") || upper == "€" { return "EUR" }
        if upper.contains("英镑") || upper.contains("GBP") || upper == "£" { return "GBP" }
        if upper.contains("新加坡") || upper.contains("SGD") { return "SGD" }
        if upper.contains("澳元") || upper.contains("AUD") { return "AUD" }
        if upper.contains("加元") || upper.contains("CAD") { return "CAD" }
        if upper.contains("韩元") || upper.contains("KRW") { return "KRW" }
        if upper.contains("台币") || upper.contains("TWD") { return "TWD" }
        if upper.count == 3 && upper.allSatisfy({ $0 >= "A" && $0 <= "Z" }) { return upper }
        return fallback.uppercased()
    }

    private static func detectDocumentCurrency(_ headerSample: String, fallback: String) -> String {
        if headerSample.localizedCaseInsensitiveContains("HKD") || headerSample.localizedCaseInsensitiveContains("HK$") || headerSample.contains("港币") || headerSample.contains("港元") { return "HKD" }
        if headerSample.localizedCaseInsensitiveContains("TWD") || headerSample.localizedCaseInsensitiveContains("NT$") || headerSample.contains("新台币") { return "TWD" }
        if headerSample.localizedCaseInsensitiveContains("SGD") || headerSample.localizedCaseInsensitiveContains("S$") || headerSample.contains("新加坡元") { return "SGD" }
        if headerSample.localizedCaseInsensitiveContains("AUD") || headerSample.localizedCaseInsensitiveContains("AU$") || headerSample.contains("澳元") { return "AUD" }
        if headerSample.localizedCaseInsensitiveContains("CAD") || headerSample.localizedCaseInsensitiveContains("CA$") || headerSample.contains("加元") { return "CAD" }
        if headerSample.localizedCaseInsensitiveContains("USD") || headerSample.localizedCaseInsensitiveContains("US$") || headerSample.contains("美元") { return "USD" }
        if headerSample.localizedCaseInsensitiveContains("EUR") || headerSample.contains("欧元") { return "EUR" }
        if headerSample.localizedCaseInsensitiveContains("GBP") || headerSample.contains("英镑") { return "GBP" }
        if headerSample.localizedCaseInsensitiveContains("JPY") || headerSample.localizedCaseInsensitiveContains("JP¥") || headerSample.contains("日元") { return "JPY" }
        return fallback
    }

    private static func detectLineCurrency(_ line: String, fallback: String) -> String {
        if line.localizedCaseInsensitiveContains("HKD") || line.localizedCaseInsensitiveContains("HK$") { return "HKD" }
        if line.localizedCaseInsensitiveContains("TWD") || line.localizedCaseInsensitiveContains("NT$") { return "TWD" }
        if line.localizedCaseInsensitiveContains("SGD") || line.localizedCaseInsensitiveContains("S$") { return "SGD" }
        if line.localizedCaseInsensitiveContains("AUD") || line.localizedCaseInsensitiveContains("AU$") || line.localizedCaseInsensitiveContains("A$") { return "AUD" }
        if line.localizedCaseInsensitiveContains("CAD") || line.localizedCaseInsensitiveContains("CA$") || line.localizedCaseInsensitiveContains("C$") { return "CAD" }
        if line.localizedCaseInsensitiveContains("JPY") || line.localizedCaseInsensitiveContains("JP¥") { return "JPY" }
        if line.localizedCaseInsensitiveContains("USD") || line.localizedCaseInsensitiveContains("US$") || line.contains("$") { return "USD" }
        if line.localizedCaseInsensitiveContains("EUR") || line.contains("€") { return "EUR" }
        if line.localizedCaseInsensitiveContains("GBP") || line.contains("£") { return "GBP" }
        if line.localizedCaseInsensitiveContains("KRW") || line.contains("₩") { return "KRW" }
        if line.localizedCaseInsensitiveContains("CNY") || line.localizedCaseInsensitiveContains("RMB") || line.contains("人民币") { return "CNY" }
        return fallback
    }

    private static func uniqueNonEmpty(_ parts: [String]) -> [String] {
        var result: [String] = []
        for p in parts where !p.isEmpty && p != "/" {
            if !result.contains(p) { result.append(p) }
        }
        return result
    }

    private static func matchCategory(
        type: TransactionType,
        categories: [Category],
        rawCategory: String,
        counterparty: String,
        description: String
    ) -> Category? {
        let targetType: CategoryType = type == .income ? .income : .expense
        let active = categories.filter { !$0.isArchived && $0.type == targetType }
        if active.isEmpty { return nil }

        let corpus = "\(rawCategory) \(counterparty) \(description)".lowercased()

        let keywordGroups: [(String, [String])] = targetType == .expense
            ? [
                ("餐饮", ["餐饮", "美食", "美团", "饿了么", "星巴克", "starbucks", "瑞幸", "肯德基", "麦当劳", "咖啡", "coffee", "奶茶", "拉面", "食堂", "便利店", "restaurants", "food & drink", "dining", "cafe", "bakery"]),
                ("交通", ["交通", "出行", "地铁", "公交", "滴滴", "高德", "打车", "铁路", "12306", "停车", "加油", "高速", "航空", "transportation", "travel", "uber", "lyft", "gas", "airline", "transit"]),
                ("购物", ["购物", "日用", "淘宝", "天猫", "京东", "拼多多", "超市", "盒马", "山姆", "屈臣氏", "百货", "shopping", "grocery", "groceries", "amazon", "apple", "target", "walmart", "costco", "merchandise"]),
                ("住房", ["住房", "居住", "房租", "物业", "水电", "燃气", "宽带", "话费", "充值", "通讯", "utilities", "home", "rent", "hotel"]),
                ("娱乐", ["娱乐", "电影", "游戏", "会员", "视频", "音乐", "steam", "网易云", "腾讯视频", "entertainment", "netflix", "spotify", "app store"]),
                ("医疗", ["医疗", "医院", "药房", "大药房", "体检", "挂号", "诊所", "health", "medical", "pharmacy"]),
                ("学习", ["教育", "学习", "培训", "书店", "课程", "考试", "education", "books"])
            ]
            : [
                ("工资", ["工资", "薪资", "代发", "payroll", "salary"]),
                ("奖金", ["奖金", "绩效", "补贴", "bonus"]),
                ("理财", ["理财", "收益", "分红", "利息", "余额宝", "interest", "dividend", "cashback"]),
                ("红包", ["红包", "转账", "refund", "credit"])
            ]

        for (catKeyword, triggers) in keywordGroups {
            if triggers.contains(where: { corpus.contains($0) }) {
                if let found = active.first(where: { $0.name.contains(catKeyword) && $0.parentId == nil })
                    ?? active.first(where: { $0.name.contains(catKeyword) }) {
                    return found
                }
            }
        }
        return active.first(where: { $0.name.contains("其他") }) ?? active.first
    }

    public static func parseCsvLine(_ line: String) -> [String] {
        var result: [String] = []
        var current = ""
        var inQuotes = false
        let chars = Array(line)
        var i = 0
        while i < chars.count {
            let ch = chars[i]
            if inQuotes {
                if ch == "\"" {
                    if i + 1 < chars.count && chars[i + 1] == "\"" {
                        current.append("\"")
                        i += 1
                    } else {
                        inQuotes = false
                    }
                } else {
                    current.append(ch)
                }
            } else if ch == "\"" {
                inQuotes = true
            } else if ch == "," {
                result.append(current)
                current = ""
            } else {
                current.append(ch)
            }
            i += 1
        }
        result.append(current)
        return result
    }
}
