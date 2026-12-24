import Foundation

/// Privacy-first, pure-domain receipt & payment-screenshot OCR post-processor.
/// Converts raw multi-line OCR text (from Apple Vision or ML Kit) into a
/// structured `ReceiptOcrResult` with scored final amount, candidate amounts,
/// merchant, date/time, currency, line items, category, account, and tags.
///
/// Mirrored 1:1 with Android's ReceiptOcrParser.kt.
public enum ReceiptOcrParser {

    private static let moneyTokenPattern =
        "(?<![\\d.])([-+]?)\\s*(?:HK\\$|US\\$|NT\\$|JP¥|S\\$|A\\$|C\\$|¥|￥|\\$|€|£|₩)?\\s*(\\d{1,6}(?:,\\d{3})*(?:\\.\\d{1,2}))(?![\\d.])"
    private static let labeledIntMoneyPattern =
        "(?:HK\\$|US\\$|NT\\$|JP¥|¥|￥|\\$|€|£|₩|合计|实付|总计|应付|支付金额|付款金额|交易金额|消费金额|价税合计|Total|Amount)\\s*[:：]?\\s*(?:¥|￥|\\$|€|£|₩)?\\s*(\\d{1,6}(?:,\\d{3})*(?:\\.\\d{1,2})?)\\s*(?:元|块)?"
    private static let dateTimeFullPattern =
        "(20\\d{2})[-/.年](\\d{1,2})[-/.月](\\d{1,2})日?\\s+(\\d{1,2}):(\\d{2})(?::(\\d{2}))?"
    private static let dateOnlyPattern =
        "(20\\d{2})[-/.年](\\d{1,2})[-/.月](\\d{1,2})日?"
    private static let merchantLabelPattern =
        "^(?:商户全称|商户名称|收款商户|收款方|交易对方|商家名称|商家|门店名称|门店|店铺|Merchant)\\s*[:：]?\\s*(.+)$"
    private static let longDigitsPattern = "\\d{8,}"
    private static let lineItemPattern =
        "^([\\u4E00-\\u9FA5A-Za-z0-9()（）·\\s]{2,24}?)\\s+(?:x\\d+\\s+|\\*\\d+\\s+)?(?:¥|￥|\\$)?(\\d{1,5}\\.\\d{2})\\s*$"

    private static let highPriorityTotalKeywords = [
        "实付款", "实付金额", "实付", "应付金额", "应付", "合计", "总计", "总金额",
        "付款金额", "支付金额", "交易金额", "消费金额", "收款金额", "实收金额", "实收",
        "价税合计", "应收", "grand total", "total due", "amount paid", "total"
    ]

    private static let lowPriorityPenaltyKeywords = [
        "找零", "优惠", "折扣", "立减", "满减", "抵扣", "原价", "小计", "余额", "可用额度",
        "积分", "单价", "运费", "包装费", "配送费", "税额", "不含税",
        "订单号", "交易单号", "商户单号", "流水号", "卡号", "尾号", "税号", "电话", "手机", "发票号",
        "subtotal", "discount", "change", "balance", "tax", "saving", "coupon", "tel", "phone"
    ]

    private static let genericHeaderWords = [
        "欢迎光临", "谢谢惠顾", "结账单", "消费单", "收银小票", "购物小票", "账单详情",
        "支付成功", "付款成功", "交易成功", "收款成功", "微信支付", "支付宝", "云闪付",
        "电子发票", "增值税", "消费凭证", "付款凭证", "小票", "收据", "receipt", "invoice",
        "全部账单", "完成", "返回"
    ]

    public static func parse(
        rawText: String,
        categories: [Category],
        accounts: [Account],
        tags: [Tag] = [],
        currencyRates: [CurrencyRate] = [],
        nowEpochMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000),
        timeZone: TimeZone = .current
    ) -> ReceiptOcrResult? {
        let lines = rawText
            .replacingOccurrences(of: "\r\n", with: "\n")
            .replacingOccurrences(of: "\r", with: "\n")
            .components(separatedBy: "\n")
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }

        guard !lines.isEmpty else { return nil }

        let joined = lines.joined(separator: "\n")
        let currency = QuickBookkeepingParser.detectCurrencyCode(joined, currencyRates: currencyRates)
        let occurredMs = extractDateTime(joined, timeZone: timeZone)
        let merchant = extractMerchant(lines)

        let moneyRegex = try? NSRegularExpression(pattern: moneyTokenPattern, options: [])
        let labeledIntRegex = try? NSRegularExpression(pattern: labeledIntMoneyPattern, options: [.caseInsensitive])
        let longDigitsRegex = try? NSRegularExpression(pattern: longDigitsPattern, options: [])

        var scoredCandidates: [(Int64, Int)] = []

        for (i, line) in lines.enumerated() {
            let prevLine = i > 0 ? lines[i - 1] : ""
            let lower = line.lowercased()
            let prevLower = prevLine.lowercased()

            let hasTotalKeyword = highPriorityTotalKeywords.contains(where: { lower.contains($0) })
            let prevLineHasMoney: Bool = {
                guard let moneyRegex else { return false }
                return moneyRegex.firstMatch(in: prevLine, options: [], range: NSRange(prevLine.startIndex..., in: prevLine)) != nil
            }()
            let prevHasTotalKeyword = highPriorityTotalKeywords.contains(where: { prevLower.contains($0) }) && !prevLineHasMoney
            let hasPenaltyKeyword = lowPriorityPenaltyKeywords.contains(where: { lower.contains($0) })

            if let longDigitsRegex,
               longDigitsRegex.firstMatch(in: line, options: [], range: NSRange(line.startIndex..., in: line)) != nil,
               !hasTotalKeyword {
                continue
            }

            if let moneyRegex {
                let matches = moneyRegex.matches(in: line, options: [], range: NSRange(line.startIndex..., in: line))
                for m in matches {
                    guard m.numberOfRanges >= 3,
                          let signRange = Range(m.range(at: 1), in: line),
                          let numRange = Range(m.range(at: 2), in: line) else { continue }
                    let sign = String(line[signRange])
                    let numStr = String(line[numRange]).replacingOccurrences(of: ",", with: "")
                    guard let yuan = Double(numStr), yuan > 0, yuan <= 10_000_000 else { continue }
                    let cents = Int64((yuan * 100.0).rounded())
                    guard cents > 0 else { continue }

                    var score = 20
                    if hasTotalKeyword {
                        score += 100
                    } else if prevHasTotalKeyword {
                        score += 85
                    }
                    if hasPenaltyKeyword && !hasTotalKeyword { score -= 80 }
                    if line.contains("¥") || line.contains("￥") || line.contains("$") || line.contains("€") || line.contains("£") {
                        score += 18
                    }
                    let compactLine = line.replacingOccurrences(of: " ", with: "")
                    if (sign == "-" || sign == "+") && compactLine.count <= 14 {
                        score += 75
                    }
                    if i >= lines.count / 2 && !hasPenaltyKeyword {
                        score += 10
                    }
                    scoredCandidates.append((cents, score))
                }
            }

            if hasTotalKeyword || line.contains("¥") || line.contains("￥") || line.contains("$") ||
                line.contains("€") || line.contains("£") || line.contains("₩"),
               let labeledIntRegex {
                let matches = labeledIntRegex.matches(in: line, options: [], range: NSRange(line.startIndex..., in: line))
                for m in matches {
                    guard m.numberOfRanges >= 2,
                          let numRange = Range(m.range(at: 1), in: line) else { continue }
                    let numStr = String(line[numRange]).replacingOccurrences(of: ",", with: "")
                    guard let yuan = Double(numStr), yuan > 0, yuan <= 10_000_000 else { continue }
                    let cents = Int64((yuan * 100.0).rounded())
                    guard cents > 0 else { continue }

                    var score = 35
                    if hasTotalKeyword { score += 95 }
                    if hasPenaltyKeyword && !hasTotalKeyword { score -= 80 }
                    scoredCandidates.append((cents, score))
                }
            }
        }

        guard !scoredCandidates.isEmpty else { return nil }

        var bestByAmount: [Int64: Int] = [:]
        for (cents, score) in scoredCandidates {
            if let prev = bestByAmount[cents] {
                if score > prev { bestByAmount[cents] = score }
            } else {
                bestByAmount[cents] = score
            }
        }

        let ranked = bestByAmount.sorted { lhs, rhs in
            if lhs.value != rhs.value { return lhs.value > rhs.value }
            return lhs.key > rhs.key
        }

        let primaryAmountCents = ranked[0].key
        let topScore = ranked[0].value
        let candidateAmounts = ranked.prefix(5).map { $0.key }

        let lineItems = extractLineItems(lines, totalCents: primaryAmountCents)

        let hasPlusMoneyLine = lines.contains { line in
            guard line.hasPrefix("+"), line.count <= 14, let moneyRegex else { return false }
            return moneyRegex.firstMatch(in: line, options: [], range: NSRange(line.startIndex..., in: line)) != nil
        }

        let txType: TransactionType
        if joined.contains("退款成功") || joined.contains("已退款") || joined.contains("退款到账") {
            txType = .refund
        } else if joined.contains("收款成功") || joined.contains("已收款") || joined.contains("收款到账") || hasPlusMoneyLine {
            txType = .income
        } else {
            txType = .expense
        }

        let corpus = "\(merchant) \(joined)"
        let matchedCategory = QuickBookkeepingParser.matchCategory(corpus, txType: txType, categories: categories)
        let matchedAccount = QuickBookkeepingParser.matchAccount(corpus, accounts: accounts, preferredKeyword: nil)
        let (tagIds, tagNames, _) = QuickBookkeepingParser.extractTags(corpus, existingTags: tags)

        let note: String
        if !merchant.isEmpty {
            note = String(merchant.prefix(48))
        } else if !lineItems.isEmpty {
            note = String(lineItems.prefix(2).map(\.name).joined(separator: "、").prefix(48))
        } else {
            note = matchedCategory?.name ?? "小票识别"
        }

        let effectiveTimeMs = occurredMs ?? nowEpochMs
        let minuteBucket = effectiveTimeMs / 60_000
        let dedupKey = QuickBookkeepingParser.sha256Short("OCR|\(txType.rawValue)|\(currency)|\(primaryAmountCents)|\(note)|\(minuteBucket)")

        let confidence: Double
        if topScore >= 110 && !merchant.isEmpty {
            confidence = 0.94
        } else if topScore >= 90 {
            confidence = 0.86
        } else if topScore >= 50 {
            confidence = 0.76
        } else {
            confidence = 0.65
        }

        let parsed = QuickParsedTransaction(
            type: txType,
            amountCents: primaryAmountCents,
            suggestedCategoryId: matchedCategory?.id,
            suggestedCategoryName: matchedCategory?.name ?? (txType == .income ? "其他收入" : "餐饮"),
            suggestedAccountId: matchedAccount?.id,
            suggestedAccountName: matchedAccount?.name ?? "",
            note: note,
            source: .ocrReceipt,
            sourceLabel: "小票/截图 OCR",
            dedupKey: dedupKey,
            currencyCode: currency,
            suggestedTagIds: tagIds,
            suggestedTagNames: tagNames,
            occurredAtEpochMs: effectiveTimeMs,
            merchant: merchant,
            confidence: confidence
        )

        return ReceiptOcrResult(
            parsed: parsed,
            merchant: merchant,
            occurredAtEpochMs: occurredMs,
            rawText: joined,
            lineItems: lineItems,
            candidateAmountsCents: candidateAmounts,
            confidence: confidence
        )
    }

    // MARK: - Private Helpers

    private static func extractMerchant(_ lines: [String]) -> String {
        let labelRegex = try? NSRegularExpression(pattern: merchantLabelPattern, options: [.caseInsensitive])
        let standaloneLabels: Set<String> = ["商户全称", "商户名称", "收款方", "收款商户", "商家", "交易对方"]

        for i in lines.indices {
            let line = lines[i]
            if let labelRegex,
               let m = labelRegex.firstMatch(in: line, options: [], range: NSRange(line.startIndex..., in: line)),
               m.numberOfRanges >= 2,
               let valRange = Range(m.range(at: 1), in: line) {
                let value = String(line[valRange]).trimmingCharacters(in: .whitespacesAndNewlines)
                if !value.isEmpty && !isNoiseLine(value) {
                    return String(value.prefix(32))
                }
            }
            if standaloneLabels.contains(line) && i + 1 < lines.count {
                let next = lines[i + 1].trimmingCharacters(in: .whitespacesAndNewlines)
                if !next.isEmpty && !isNoiseLine(next) {
                    return String(next.prefix(32))
                }
            }
        }

        let moneyRegex = try? NSRegularExpression(pattern: moneyTokenPattern, options: [])
        let dateRegex = try? NSRegularExpression(pattern: dateOnlyPattern, options: [])
        let longDigitsRegex = try? NSRegularExpression(pattern: longDigitsPattern, options: [])

        for line in lines.prefix(8) {
            guard (2...28).contains(line.count) else { continue }
            if isNoiseLine(line) { continue }
            let range = NSRange(line.startIndex..., in: line)
            if moneyRegex?.firstMatch(in: line, options: [], range: range) != nil { continue }
            if dateRegex?.firstMatch(in: line, options: [], range: range) != nil { continue }
            if longDigitsRegex?.firstMatch(in: line, options: [], range: range) != nil { continue }
            let lower = line.lowercased()
            if genericHeaderWords.contains(where: { lower == $0 || (lower.contains($0) && line.count <= $0.count + 3) }) {
                continue
            }
            if highPriorityTotalKeywords.contains(where: { lower.contains($0) }) { continue }
            if lowPriorityPenaltyKeywords.contains(where: { lower.contains($0) }) { continue }
            return String(line.prefix(32))
        }

        return ""
    }

    private static func isNoiseLine(_ line: String) -> Bool {
        let stripped = line.replacingOccurrences(of: "[\\s\\-_=*:.：/0-9]+", with: "", options: .regularExpression)
        return stripped.count < 2
    }

    private static func extractDateTime(_ text: String, timeZone: TimeZone) -> Int64? {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = timeZone

        if let regex = try? NSRegularExpression(pattern: dateTimeFullPattern, options: []),
           let m = regex.firstMatch(in: text, options: [], range: NSRange(text.startIndex..., in: text)),
           m.numberOfRanges >= 6,
           let yR = Range(m.range(at: 1), in: text),
           let moR = Range(m.range(at: 2), in: text),
           let dR = Range(m.range(at: 3), in: text),
           let hR = Range(m.range(at: 4), in: text),
           let miR = Range(m.range(at: 5), in: text),
           let y = Int(text[yR]),
           let mo = Int(text[moR]),
           let d = Int(text[dR]),
           let h = Int(text[hR]),
           let mi = Int(text[miR]) {
            let s: Int
            if m.numberOfRanges >= 7, let sR = Range(m.range(at: 6), in: text), let sec = Int(text[sR]) {
                s = sec
            } else {
                s = 0
            }
            if (1...12).contains(mo), (1...31).contains(d), (0...23).contains(h), (0...59).contains(mi), (0...59).contains(s) {
                var comps = DateComponents()
                comps.year = y; comps.month = mo; comps.day = d
                comps.hour = h; comps.minute = mi; comps.second = s
                if let date = calendar.date(from: comps),
                   calendar.component(.year, from: date) == y,
                   calendar.component(.month, from: date) == mo,
                   calendar.component(.day, from: date) == d,
                   calendar.component(.minute, from: date) == mi,
                   calendar.component(.second, from: date) == s {
                    return Int64(date.timeIntervalSince1970 * 1000)
                }
            }
        }

        if let regex = try? NSRegularExpression(pattern: dateOnlyPattern, options: []),
           let m = regex.firstMatch(in: text, options: [], range: NSRange(text.startIndex..., in: text)),
           m.numberOfRanges >= 4,
           let yR = Range(m.range(at: 1), in: text),
           let moR = Range(m.range(at: 2), in: text),
           let dR = Range(m.range(at: 3), in: text),
           let y = Int(text[yR]),
           let mo = Int(text[moR]),
           let d = Int(text[dR]) {
            var comps = DateComponents()
            comps.year = y; comps.month = mo; comps.day = d
            comps.hour = 12; comps.minute = 0; comps.second = 0
            if let date = calendar.date(from: comps),
               calendar.component(.month, from: date) == mo,
               calendar.component(.day, from: date) == d {
                return Int64(date.timeIntervalSince1970 * 1000)
            }
        }

        return nil
    }

    private static func extractLineItems(_ lines: [String], totalCents: Int64) -> [ReceiptLineItem] {
        guard let regex = try? NSRegularExpression(pattern: lineItemPattern, options: []) else { return [] }
        var items: [ReceiptLineItem] = []
        for line in lines {
            let lower = line.lowercased()
            if highPriorityTotalKeywords.contains(where: { lower.contains($0) }) { continue }
            if lowPriorityPenaltyKeywords.contains(where: { lower.contains($0) }) { continue }
            guard let m = regex.firstMatch(in: line, options: [], range: NSRange(line.startIndex..., in: line)),
                  m.numberOfRanges >= 3,
                  let nameR = Range(m.range(at: 1), in: line),
                  let priceR = Range(m.range(at: 2), in: line),
                  let yuan = Double(line[priceR]) else { continue }
            let name = String(line[nameR]).trimmingCharacters(in: .whitespacesAndNewlines)
            let cents = Int64((yuan * 100.0).rounded())
            if name.count >= 2 && cents > 0 && cents <= totalCents {
                items.append(ReceiptLineItem(name: name, amountCents: cents))
            }
        }
        return Array(items.prefix(10))
    }
}
