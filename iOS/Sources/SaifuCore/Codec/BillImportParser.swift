import Foundation

/// Pure Swift parser for WeChat Pay (微信支付) and Alipay (支付宝) exported CSV bills,
/// with keyword auto-categorization and transaction-number / fingerprint deduplication.
public enum BillImportParser {

    private static let dateFormats: [String] = [
        "yyyy-MM-dd HH:mm:ss",
        "yyyy/MM/dd HH:mm:ss",
        "yyyy-MM-dd HH:mm",
        "yyyy/MM/dd HH:mm",
        "yyyy-M-d H:mm:ss",
        "yyyy/M/d H:mm:ss",
        "yyyy-M-d H:mm",
        "yyyy/M/d H:mm"
    ]

    public static func fingerprintOf(
        occurredAtEpochMs: Int64,
        type: TransactionType,
        amountCents: Int64
    ) -> String {
        "\(occurredAtEpochMs)|\(type.rawValue)|\(amountCents)"
    }

    public static func parseCsv(
        rawText: String,
        categories: [Category],
        existingTransactions: [Transaction],
        timeZone: TimeZone = .current
    ) -> BillParseResult {
        var cleaned = rawText
        if cleaned.hasPrefix("\u{FEFF}") {
            cleaned.removeFirst()
        }
        let lines = cleaned
            .replacingOccurrences(of: "\r\n", with: "\n")
            .replacingOccurrences(of: "\r", with: "\n")
            .components(separatedBy: "\n")

        if lines.allSatisfy({ $0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }) {
            return BillParseResult(
                source: .unknown,
                items: [],
                skippedCount: 0,
                duplicateCount: 0,
                errorMessage: "文件内容为空"
            )
        }

        let existingExternalIds: Set<String> = Set(
            existingTransactions.compactMap { tx in
                guard let ext = tx.externalId?.trimmingCharacters(in: .whitespacesAndNewlines), !ext.isEmpty else {
                    return nil
                }
                return ext
            }
        )
        let existingFingerprints: Set<String> = Set(
            existingTransactions.map { fingerprintOf(occurredAtEpochMs: $0.occurredAtEpochMs, type: $0.type, amountCents: $0.amountCents) }
        )

        var headerIndex = -1
        var detectedSource: BillImportSource = .unknown
        var headers: [String] = []

        for (i, rawLine) in lines.enumerated() {
            let line = rawLine.trimmingCharacters(in: .whitespacesAndNewlines)
            if line.isEmpty { continue }
            let cols = parseCsvLine(line).map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }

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
        }

        if headerIndex < 0 || detectedSource == .unknown {
            return BillParseResult(
                source: .unknown,
                items: [],
                skippedCount: 0,
                duplicateCount: 0,
                errorMessage: "未识别到微信支付或支付宝账单表头，请确认导出的原始 CSV 文件"
            )
        }

        var colMap: [String: Int] = [:]
        for (idx, name) in headers.enumerated() {
            if colMap[name] == nil { colMap[name] = idx }
        }

        func colValue(_ cols: [String], _ names: String...) -> String {
            for name in names {
                if let idx = colMap[name], idx < cols.count {
                    return cols[idx]
                        .trimmingCharacters(in: CharacterSet.whitespacesAndNewlines.union(CharacterSet(charactersIn: "\t")))
                }
            }
            return ""
        }

        var items: [ImportedBillItem] = []
        var skipped = 0
        var duplicates = 0
        var seenInFile: Set<String> = []

        let formatters: [DateFormatter] = dateFormats.map { fmt in
            let df = DateFormatter()
            df.locale = Locale(identifier: "en_US_POSIX")
            df.timeZone = timeZone
            df.dateFormat = fmt
            return df
        }

        for i in (headerIndex + 1)..<lines.count {
            let rawLine = lines[i].trimmingCharacters(in: .whitespacesAndNewlines)
            if rawLine.isEmpty || rawLine.hasPrefix("---") { continue }
            let cols = parseCsvLine(rawLine)
            if cols.count < 5 {
                skipped += 1
                continue
            }

            let direction = colValue(cols, "收/支")
            let type: TransactionType
            switch direction {
            case "支出":
                type = .expense
            case "收入":
                type = .income
            default:
                skipped += 1
                continue
            }

            let status = colValue(cols, "当前状态", "交易状态")
            if status.contains("已关闭") || status.contains("交易关闭")
                || status.contains("已全额退款") || status.contains("退款成功") {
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
            guard let occurredMs = parseDateTimeToEpochMs(rawTime, formatters: formatters) else {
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

            let prefix = detectedSource == .wechat ? "wechat" : "alipay"
            let fp = fingerprintOf(occurredAtEpochMs: occurredMs, type: type, amountCents: amountCents)
            let externalId = txNo.isEmpty ? "\(prefix):\(fp)" : "\(prefix):\(txNo)"

            let isDuplicate = existingExternalIds.contains(externalId)
                || existingFingerprints.contains(fp)
                || seenInFile.contains(externalId)
            seenInFile.insert(externalId)
            if isDuplicate { duplicates += 1 }

            let suggested = matchCategory(
                type: type,
                categories: categories,
                rawCategory: alipayCat,
                counterparty: counterparty,
                description: description
            )

            var noteParts: [String] = []
            for part in [counterparty, description, cleanNote] where !part.isEmpty && part != "/" {
                if !noteParts.contains(part) {
                    noteParts.append(part)
                }
            }
            let composedNote = String(noteParts.joined(separator: " · ").prefix(80))

            items.append(
                ImportedBillItem(
                    externalId: externalId,
                    source: detectedSource,
                    occurredAtEpochMs: occurredMs,
                    type: type,
                    amountCents: amountCents,
                    counterparty: counterparty,
                    description: description,
                    paymentMethod: paymentMethod,
                    suggestedCategoryId: suggested?.id,
                    suggestedCategoryName: suggested?.name ?? "未分类",
                    note: composedNote,
                    isDuplicate: isDuplicate
                )
            )
        }

        return BillParseResult(
            source: detectedSource,
            items: items,
            skippedCount: skipped,
            duplicateCount: duplicates
        )
    }

    private static func parseDateTimeToEpochMs(_ raw: String, formatters: [DateFormatter]) -> Int64? {
        let text = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        for df in formatters {
            if let date = df.date(from: text) {
                return Int64(date.timeIntervalSince1970 * 1000)
            }
        }
        return nil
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
                ("餐饮", ["餐饮", "美食", "美团", "饿了么", "星巴克", "瑞幸", "肯德基", "麦当劳", "咖啡", "奶茶", "拉面", "食堂", "便利店"]),
                ("交通", ["交通", "出行", "地铁", "公交", "滴滴", "高德", "打车", "铁路", "12306", "停车", "加油", "高速", "航空"]),
                ("购物", ["购物", "日用", "淘宝", "天猫", "京东", "拼多多", "超市", "盒马", "山姆", "屈臣氏", "百货"]),
                ("住房", ["住房", "居住", "房租", "物业", "水电", "燃气", "宽带", "话费", "充值", "通讯"]),
                ("娱乐", ["娱乐", "电影", "游戏", "会员", "视频", "音乐", "steam", "网易云", "腾讯视频"]),
                ("医疗", ["医疗", "医院", "药房", "大药房", "体检", "挂号", "诊所"]),
                ("学习", ["教育", "学习", "培训", "书店", "课程", "考试"])
            ]
            : [
                ("工资", ["工资", "薪资", "代发"]),
                ("奖金", ["奖金", "绩效", "补贴"]),
                ("理财", ["理财", "收益", "分红", "利息", "余额宝"]),
                ("红包", ["红包", "转账"])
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
