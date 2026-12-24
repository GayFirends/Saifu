import Foundation
import CryptoKit

/// Local, privacy-first parser for:
/// 1) Apple Shortcuts / Siri / Voice / Natural-language one-line bookkeeping phrases
///    (multi-currency, #tags, transfer source->target, installment plans, relative/explicit dates)
/// 2) Payment notification texts (WeChat Pay / Alipay)
///
/// Mirrors Android's QuickBookkeepingParser 1:1.
public enum QuickBookkeepingParser {

    public static let wechatPackage = "com.tencent.mm"
    public static let alipayPackage = "com.eg.android.AlipayGphone"

    private static let explicitCurrencyAmountPattern =
        "(?:(?:HK\\$|US\\$|NT\\$|JP¥|S\\$|A\\$|C\\$|¥|￥|\\$|€|£|₩|RMB|CNY|USD|HKD|JPY|EUR|GBP|SGD|AUD|CAD|KRW|TWD|人民币)\\s*(\\d{1,7}(?:,\\d{3})*(?:\\.\\d{1,2})?)(?![\\d.\\-])|(?<![\\d.\\-])(\\d{1,7}(?:,\\d{3})*(?:\\.\\d{1,2})?)\\s*(?:元|块|美元|美金|港币|港元|日元|円|欧元|英镑|新币|新加坡元|澳元|加元|韩元|台币|新台币|RMB|CNY|USD|HKD|JPY|EUR|GBP|SGD|AUD|CAD|KRW|TWD))"

    private static let generalAmountPattern =
        "(?:HK\\$|US\\$|NT\\$|JP¥|S\\$|A\\$|C\\$|¥|￥|\\$|€|£|₩|RMB|CNY|USD|HKD|JPY|EUR|GBP|SGD|AUD|CAD|KRW|TWD|人民币)?\\s*(?<![\\d.\\-])(\\d{1,7}(?:,\\d{3})*(?:\\.\\d{1,2})?)(?![\\d.\\-])\\s*(?:元|块|美元|美金|港币|港元|日元|円|欧元|英镑|新币|新加坡元|澳元|加元|韩元|台币|新台币|RMB|CNY|USD|HKD|JPY|EUR|GBP|SGD|AUD|CAD|KRW|TWD)?"

    private static let strictPaymentAmountPattern =
        "(?:¥|￥|\\$|€|£|支付|付款|消费|支出|收款|到账|入账|转账|扣款|金额|共|花了|花费|买|收到|发来)\\s*[:：]?\\s*(?:HK\\$|US\\$|NT\\$|JP¥|S\\$|A\\$|C\\$|¥|￥|\\$|€|£|₩|RMB|CNY|USD|HKD|JPY|EUR|GBP)?\\s*(\\d{1,7}(?:,\\d{3})*(?:\\.\\d{1,2})?)\\s*(?:元|块|美元|美金|港币|日元|欧元|英镑|RMB|CNY|USD|HKD|JPY|EUR|GBP)?"

    private static let hashtagPattern = "#([^\\s#，,。；;]{1,16})"
    private static let installmentFeePattern = "(?:每期)?手续费\\s*[:：]?\\s*(?:¥|￥)?\\s*(\\d{1,5}(?:\\.\\d{1,2})?)\\s*(?:元|块)?"
    private static let installmentPeriodsPattern = "(?:分\\s*(\\d{1,3})\\s*期|(\\d{1,3})\\s*期分期|(\\d{1,3})\\s*期)"
    private static let fullDatePattern = "(20\\d{2})[-/.年](\\d{1,2})[-/.月](\\d{1,2})日?"
    private static let monthDayPattern = "(?<!\\d)(\\d{1,2})月(\\d{1,2})[日号]?"
    private static let transferPairPattern =
        "(?:从\\s*)?([\\u4E00-\\u9FA5A-Za-z]{1,12}?)\\s*(?:转账到|转账给|转到|转给|提现到|充值到|转入|转|还到|还给|还)\\s*([\\u4E00-\\u9FA5A-Za-z]{1,12})"

    private static let ignoreKeywords = [
        "验证码", "动态码", "登录提醒", "登录确认", "安全提醒", "密码", "满减券", "优惠券",
        "广告", "抽奖", "签到", "好友申请", "新消息", "正在运行", "账单已出", "还款提醒"
    ]

    private static let paymentSignalKeywords = [
        "支付", "付款", "消费", "支出", "扣款", "收款", "到账", "入账", "转账",
        "零钱", "花呗", "余额宝", "亲属卡", "微信支付", "支付宝", "元", "¥", "￥", "$", "USD"
    ]

    private static let incomeKeywords = [
        "收款", "收到", "到账", "入账", "收益", "工资", "薪资", "奖金", "分红", "报销入账", "红包收入", "收入", "进账", "发薪", "退税"
    ]

    private static let expenseKeywords = [
        "付款", "支付", "消费", "支出", "扣款", "花了", "花费", "购买", "买了", "买", "下单", "向"
    ]

    private static let refundKeywords = [
        "退款成功", "已退款", "退款到账", "退回原支付", "退货退款"
    ]

    private static let currencyPatterns: [(String, String)] = [
        ("HK\\$|\\bHKD\\b|港币|港元", "HKD"),
        ("NT\\$|\\bTWD\\b|新台币|台币", "TWD"),
        ("JP¥|\\bJPY\\b|日元|日币|円", "JPY"),
        ("S\\$|\\bSGD\\b|新加坡元|新币", "SGD"),
        ("A\\$|\\bAUD\\b|澳元|澳币", "AUD"),
        ("C\\$|\\bCAD\\b|加元|加币", "CAD"),
        ("US\\$|\\$|\\bUSD\\b|美元|美金", "USD"),
        ("€|\\bEUR\\b|欧元", "EUR"),
        ("£|\\bGBP\\b|英镑", "GBP"),
        ("₩|\\bKRW\\b|韩元|韩币", "KRW"),
        ("¥|￥|\\bCNY\\b|\\bRMB\\b|人民币", "CNY")
    ]

    internal static let categoryRules: [([String], String)] = [
        (["咖啡", "星巴克", "starbucks", "瑞幸", "luckin", "库迪", "奶茶", "喜茶", "霸王茶姬", "茶百道", "蜜雪"], "咖啡"),
        (["外卖", "美团外卖", "饿了么", "点餐"], "外卖"),
        (["午饭", "午餐", "晚饭", "晚餐", "早饭", "早餐", "夜宵", "餐饮", "饭", "面", "火锅", "烧烤", "肯德基", "麦当劳", "海底捞", "食堂", "餐厅", "小吃", "水果", "拉面", "牛肉面", "汉堡", "披萨"], "餐饮"),
        (["打车", "滴滴", "高德打车", "出租车", "地铁", "公交", "高铁", "火车", "12306", "机票", "航空", "加油", "停车", "交通", "网约车", "单车", "哈啰", "uber", "lyft"], "交通"),
        (["超市", "盒马", "山姆", "沃尔玛", "永辉", "京东", "淘宝", "天猫", "拼多多", "便利店", "全家", "7-11", "罗森", "购物", "商城", "百货", "手机", "电脑", "数码", "apple", "amazon", "costco"], "购物"),
        (["电影", "猫眼", "淘票票", "游戏", "steam", "腾讯视频", "爱奇艺", "音乐", "娱乐", "ktv", "健身", "netflix", "spotify"], "娱乐"),
        (["房租", "水费", "电费", "燃气", "物业", "宽带", "话费", "充值", "中国移动", "中国联通", "中国电信", "住房", "居住", "酒店", "民宿"], "住房"),
        (["医院", "药店", "药房", "诊所", "挂号", "体检", "医疗", "买药"], "医疗"),
        (["书", "课程", "学费", "培训", "教育", "学习", "文具", "考试"], "学习"),
        (["工资", "薪资", "发薪", "月薪", "代发"], "工资"),
        (["奖金", "年终奖", "绩效", "提成", "补贴"], "奖金"),
        (["理财", "余额宝", "收益", "基金", "利息", "分红"], "理财")
    ]

    public static func parsePaymentNotification(
        packageName: String,
        title: String,
        text: String,
        categories: [Category],
        accounts: [Account],
        nowEpochMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) -> QuickParsedTransaction? {
        let source: QuickCaptureSource
        switch packageName.trimmingCharacters(in: .whitespacesAndNewlines) {
        case wechatPackage: source = .wechatNotification
        case alipayPackage: source = .alipayNotification
        default: return nil
        }

        let combined = "\(title) \(text)".trimmingCharacters(in: .whitespacesAndNewlines)
        guard !combined.isEmpty else { return nil }

        let lower = combined.lowercased()
        if ignoreKeywords.contains(where: { lower.contains($0.lowercased()) }) {
            return nil
        }
        if !paymentSignalKeywords.contains(where: { lower.contains($0.lowercased()) }) {
            return nil
        }

        guard let amountCents = extractAmountCents(combined, strictFirst: true) else {
            return nil
        }
        let type = inferType(combined)
        let currency = detectCurrencyCode(combined, defaultCurrency: CurrencyConverter.defaultCurrency)
        let merchant = extractMerchant(combined)
        let sourceLabel = source == .wechatNotification ? "微信支付" : "支付宝"
        let note: String
        if let merchant = merchant, !merchant.isEmpty {
            note = "\(merchant)（\(sourceLabel)）"
        } else if !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            note = String(text.trimmingCharacters(in: .whitespacesAndNewlines).prefix(48))
        } else {
            note = String(title.trimmingCharacters(in: .whitespacesAndNewlines).prefix(48))
        }

        let matchedCategory = matchCategory(combined, txType: type, categories: categories)
        let matchedAccount = matchAccount(
            "\(sourceLabel) \(combined)",
            accounts: accounts,
            preferredKeyword: source == .wechatNotification ? "微信" : "支付宝"
        )

        let minuteBucket = nowEpochMs / 60_000
        let dedupKey = sha256Short("\(source.rawValue)|\(type.rawValue)|\(currency)|\(amountCents)|\(merchant ?? String(combined.prefix(24)))|\(minuteBucket)")

        return QuickParsedTransaction(
            type: type,
            amountCents: amountCents,
            suggestedCategoryId: matchedCategory?.id,
            suggestedCategoryName: matchedCategory?.name ?? (type == .income ? "其他收入" : "餐饮"),
            suggestedAccountId: matchedAccount?.id,
            suggestedAccountName: matchedAccount?.name ?? "",
            note: note,
            source: source,
            sourceLabel: sourceLabel,
            dedupKey: dedupKey,
            currencyCode: currency,
            occurredAtEpochMs: nowEpochMs,
            merchant: merchant ?? "",
            confidence: 0.90
        )
    }

    public static func parseQuickPhrase(
        phrase: String,
        categories: [Category],
        accounts: [Account],
        source: QuickCaptureSource = .shortcutIntent,
        nowEpochMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000),
        tags: [Tag] = [],
        currencyRates: [CurrencyRate] = [],
        timeZone: TimeZone = .current
    ) -> QuickParsedTransaction? {
        let cleaned = phrase.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleaned.isEmpty else { return nil }

        // 1. Extract tags (#hashtag + existing tag names)
        let (tagIds, tagNames, afterTags) = extractTags(cleaned, existingTags: tags)

        // 2. Extract relative / explicit date
        let (extractedDateMs, afterDate) = extractDate(afterTags, nowEpochMs: nowEpochMs, timeZone: timeZone)

        // 3. Extract installment semantics (分12期 每期手续费15) BEFORE amount extraction
        let (installmentPeriods, installmentFeeCents, afterInstallment) = extractInstallment(afterDate)

        // 4. Detect explicit currency
        let explicitCurrency = detectExplicitCurrencyCode(afterInstallment, currencyRates: currencyRates)

        // 5. Extract amount
        guard let amountCents = extractAmountCents(afterInstallment, strictFirst: false) else {
            return nil
        }

        // 6. Detect transfer (source -> destination account)
        let transferAccounts = detectTransferAccounts(afterInstallment, accounts: accounts)
        let type: TransactionType
        let matchedCategory: Category?
        let matchedAccount: Account?
        let matchedToAccount: Account?

        if let pair = transferAccounts, installmentPeriods == nil {
            type = .transfer
            matchedAccount = pair.0
            matchedToAccount = pair.1
            matchedCategory = nil
        } else {
            type = inferType(afterInstallment)
            matchedCategory = matchCategory(cleaned, txType: type, categories: categories)
            matchedAccount = matchAccount(
                cleaned,
                accounts: accounts,
                preferredKeyword: installmentPeriods != nil ? "信用" : nil
            )
            matchedToAccount = nil
        }

        let resolvedCurrency = explicitCurrency
            ?? matchedAccount?.currencyCode.uppercased()
            ?? CurrencyConverter.defaultCurrency

        let strippedNote = cleanPhraseForNote(
            afterInstallment,
            matchedAccountName: matchedAccount?.name,
            matchedToAccountName: matchedToAccount?.name
        )
        let effectiveNote: String
        if type == .transfer {
            let trimmedTransferResidue = strippedNote.replacingOccurrences(
                of: "[从到给转还提现充值入账\\s]+",
                with: "",
                options: .regularExpression
            )
            effectiveNote = trimmedTransferResidue.isEmpty ? "" : strippedNote
        } else {
            effectiveNote = strippedNote
        }

        let note: String
        if !effectiveNote.isEmpty {
            note = effectiveNote
        } else if type == .transfer, let fromAcc = matchedAccount, let toAcc = matchedToAccount {
            note = "\(fromAcc.name) → \(toAcc.name)"
        } else {
            note = matchedCategory?.name ?? "快捷记账"
        }

        let sourceLabel: String
        switch source {
        case .wechatNotification: sourceLabel = "微信支付"
        case .alipayNotification: sourceLabel = "支付宝"
        case .shortcutIntent: sourceLabel = "快捷指令"
        case .manualText: sourceLabel = "一句话快记"
        case .voiceInput: sourceLabel = "语音快记"
        case .ocrReceipt: sourceLabel = "小票识别"
        }

        let effectiveTimeMs = extractedDateMs ?? nowEpochMs
        let minuteBucket = effectiveTimeMs / 60_000
        let dedupKey = sha256Short("\(source.rawValue)|\(type.rawValue)|\(resolvedCurrency)|\(amountCents)|\(note)|\(minuteBucket)")

        let categoryName: String
        if type == .transfer {
            categoryName = "转账"
        } else if let cat = matchedCategory {
            categoryName = cat.name
        } else if type == .income {
            categoryName = "其他收入"
        } else {
            categoryName = "餐饮"
        }

        var confidence = 0.80
        if explicitCurrency != nil { confidence += 0.04 }
        if matchedCategory != nil || type == .transfer { confidence += 0.06 }
        if matchedAccount != nil { confidence += 0.05 }
        if !tagNames.isEmpty || installmentPeriods != nil { confidence += 0.03 }

        return QuickParsedTransaction(
            type: type,
            amountCents: amountCents,
            suggestedCategoryId: matchedCategory?.id,
            suggestedCategoryName: categoryName,
            suggestedAccountId: matchedAccount?.id,
            suggestedAccountName: matchedAccount?.name ?? "",
            note: note,
            source: source,
            sourceLabel: sourceLabel,
            dedupKey: dedupKey,
            currencyCode: resolvedCurrency,
            suggestedToAccountId: matchedToAccount?.id,
            suggestedToAccountName: matchedToAccount?.name ?? "",
            suggestedTagIds: tagIds,
            suggestedTagNames: tagNames,
            occurredAtEpochMs: effectiveTimeMs,
            installmentPeriods: installmentPeriods,
            installmentFeePerPeriodCents: installmentFeeCents,
            merchant: String(strippedNote.prefix(24)),
            confidence: min(confidence, 0.98)
        )
    }

    // MARK: - Internal Shared Helpers

    internal static func detectCurrencyCode(
        _ text: String,
        currencyRates: [CurrencyRate] = [],
        defaultCurrency: String = CurrencyConverter.defaultCurrency
    ) -> String {
        detectExplicitCurrencyCode(text, currencyRates: currencyRates) ?? defaultCurrency
    }

    internal static func detectExplicitCurrencyCode(
        _ text: String,
        currencyRates: [CurrencyRate] = []
    ) -> String? {
        for (pattern, code) in currencyPatterns {
            if matchesRegex(pattern: pattern, in: text, caseInsensitive: true) {
                return code
            }
        }
        for rate in currencyRates {
            let code = rate.currencyCode.uppercased()
            if code == CurrencyConverter.defaultCurrency { continue }
            let escaped = NSRegularExpression.escapedPattern(for: code)
            if matchesRegex(pattern: "\\b\(escaped)\\b", in: text, caseInsensitive: true) {
                return code
            }
            if rate.displayName.count >= 2 && text.localizedCaseInsensitiveContains(rate.displayName) {
                return code
            }
        }
        return nil
    }

    internal static func matchCategory(_ text: String, txType: TransactionType, categories: [Category]) -> Category? {
        let targetType: CategoryType = txType == .income ? .income : .expense
        let active = categories.filter { !$0.isArchived && $0.type == targetType }
        guard !active.isEmpty else { return nil }

        let lower = text.lowercased()
        if let direct = active.sorted(by: { $0.name.count > $1.name.count })
            .first(where: { !$0.name.isEmpty && lower.contains($0.name.lowercased()) }) {
            return direct
        }

        for (keywords, targetName) in categoryRules {
            if keywords.contains(where: { lower.contains($0.lowercased()) }) {
                if let matched = active.first(where: { $0.name.lowercased().contains(targetName.lowercased()) }) {
                    return matched
                }
            }
        }

        return active.first(where: { $0.parentId == nil }) ?? active.first
    }

    internal static func matchAccount(_ text: String, accounts: [Account], preferredKeyword: String?) -> Account? {
        let active = accounts.filter { !$0.isArchived }
        guard !active.isEmpty else { return nil }

        let lower = text.lowercased()
        if let direct = active.sorted(by: { $0.name.count > $1.name.count })
            .first(where: { !$0.name.isEmpty && lower.contains($0.name.lowercased()) }) {
            return direct
        }

        var hints: [String] = []
        if text.contains("花呗") || text.contains("信用卡") || lower.contains("credit") { hints.append("信用") }
        if text.contains("微信") || text.contains("零钱") || lower.contains("wechat") { hints.append("微信") }
        if text.contains("支付宝") || text.contains("余额宝") || lower.contains("alipay") { hints.append("支付宝") }
        if text.contains("银行卡") || text.contains("储蓄卡") || text.contains("借记卡") { hints.append("卡") }
        if text.contains("现金") || lower.contains("cash") { hints.append("现金") }
        if let preferredKeyword { hints.append(preferredKeyword) }

        for hint in hints {
            if let acc = active.first(where: { $0.name.lowercased().contains(hint.lowercased()) }) {
                return acc
            }
            if hint == "信用", let acc = active.first(where: { $0.type == .creditCard }) {
                return acc
            }
            if hint == "卡", let acc = active.first(where: { $0.type == .debitCard }) {
                return acc
            }
            if hint == "现金", let acc = active.first(where: { $0.type == .cash }) {
                return acc
            }
        }

        return active.first
    }

    internal static func extractTags(_ text: String, existingTags: [Tag]) -> ([Int64], [String], String) {
        let activeTags = existingTags.filter { !$0.isArchived }
        var matchedIds: [Int64] = []
        var matchedIdSet: Set<Int64> = []
        var matchedNames: [String] = []
        var matchedNameSet: Set<String> = []

        var remaining = text
        if let regex = try? NSRegularExpression(pattern: hashtagPattern, options: []) {
            let fullRange = NSRange(text.startIndex..., in: text)
            let matches = regex.matches(in: text, options: [], range: fullRange)
            for match in matches {
                guard match.numberOfRanges > 1,
                      let r = Range(match.range(at: 1), in: text) else { continue }
                let rawTag = String(text[r]).trimmingCharacters(in: .whitespacesAndNewlines)
                if rawTag.isEmpty { continue }
                let existing = activeTags.first(where: { $0.name.caseInsensitiveCompare(rawTag) == .orderedSame })
                    ?? activeTags.first(where: {
                        $0.name.localizedCaseInsensitiveContains(rawTag) || rawTag.localizedCaseInsensitiveContains($0.name)
                    })
                if let existing {
                    if matchedIdSet.insert(existing.id).inserted { matchedIds.append(existing.id) }
                    if matchedNameSet.insert(existing.name).inserted { matchedNames.append(existing.name) }
                } else {
                    if matchedNameSet.insert(rawTag).inserted { matchedNames.append(rawTag) }
                }
            }
            if !matches.isEmpty {
                remaining = regex.stringByReplacingMatches(in: remaining, options: [], range: NSRange(remaining.startIndex..., in: remaining), withTemplate: " ")
            }
        }

        for tag in activeTags.sorted(by: { $0.name.count > $1.name.count }) {
            if tag.name.count >= 2 && text.localizedCaseInsensitiveContains(tag.name) {
                if matchedIdSet.insert(tag.id).inserted { matchedIds.append(tag.id) }
                if matchedNameSet.insert(tag.name).inserted { matchedNames.append(tag.name) }
            }
        }

        return (matchedIds, matchedNames, remaining)
    }

    internal static func inferType(_ text: String) -> TransactionType {
        let lower = text.lowercased()
        if refundKeywords.contains(where: { lower.contains($0.lowercased()) }) {
            return .refund
        }
        let hasIncome = incomeKeywords.contains(where: { lower.contains($0.lowercased()) })
        let hasExpense = expenseKeywords.contains(where: { lower.contains($0.lowercased()) })
        if hasIncome && !hasExpense { return .income }
        if hasIncome && (text.contains("收款") || text.contains("收到") || text.contains("入账") || text.contains("到账")) && !text.contains("向") {
            return .income
        }
        return .expense
    }

    internal static func sha256Short(_ input: String) -> String {
        let digest = SHA256.hash(data: Data(input.utf8))
        return digest.prefix(12).map { String(format: "%02x", $0) }.joined()
    }

    // MARK: - Private Helpers

    private static func extractDate(
        _ text: String,
        nowEpochMs: Int64,
        timeZone: TimeZone
    ) -> (Int64?, String) {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = timeZone
        let nowDate = Date(timeIntervalSince1970: TimeInterval(nowEpochMs) / 1000.0)
        let nowComps = calendar.dateComponents([.year, .month, .day, .hour, .minute, .second], from: nowDate)

        // Explicit yyyy-MM-dd / yyyy年MM月dd日
        if let regex = try? NSRegularExpression(pattern: fullDatePattern, options: []),
           let match = regex.firstMatch(in: text, options: [], range: NSRange(text.startIndex..., in: text)),
           let fullRange = Range(match.range, in: text),
           let yRange = Range(match.range(at: 1), in: text),
           let mRange = Range(match.range(at: 2), in: text),
           let dRange = Range(match.range(at: 3), in: text),
           let y = Int(text[yRange]),
           let mo = Int(text[mRange]),
           let d = Int(text[dRange]),
           (1...12).contains(mo),
           (1...31).contains(d) {
            var comps = DateComponents()
            comps.year = y
            comps.month = mo
            comps.day = d
            comps.hour = nowComps.hour
            comps.minute = nowComps.minute
            comps.second = nowComps.second
            if let date = calendar.date(from: comps),
               calendar.component(.month, from: date) == mo,
               calendar.component(.day, from: date) == d {
                var stripped = text
                stripped.replaceSubrange(fullRange, with: " ")
                return (Int64(date.timeIntervalSince1970 * 1000), stripped)
            }
        }

        // Explicit MM月dd日
        if let regex = try? NSRegularExpression(pattern: monthDayPattern, options: []),
           let match = regex.firstMatch(in: text, options: [], range: NSRange(text.startIndex..., in: text)),
           let fullRange = Range(match.range, in: text),
           let mRange = Range(match.range(at: 1), in: text),
           let dRange = Range(match.range(at: 2), in: text),
           let mo = Int(text[mRange]),
           let d = Int(text[dRange]),
           (1...12).contains(mo),
           (1...31).contains(d) {
            var comps = DateComponents()
            comps.year = nowComps.year
            comps.month = mo
            comps.day = d
            comps.hour = nowComps.hour
            comps.minute = nowComps.minute
            comps.second = nowComps.second
            if let date = calendar.date(from: comps),
               calendar.component(.month, from: date) == mo,
               calendar.component(.day, from: date) == d {
                var stripped = text
                stripped.replaceSubrange(fullRange, with: " ")
                return (Int64(date.timeIntervalSince1970 * 1000), stripped)
            }
        }

        let relativeOffsets: [(String, Int)] = [
            ("大前天", -3),
            ("前天", -2),
            ("昨天", -1),
            ("昨日", -1),
            ("今天", 0),
            ("今日", 0)
        ]
        for (keyword, offsetDays) in relativeOffsets {
            if text.contains(keyword),
               let targetDate = calendar.date(byAdding: .day, value: offsetDays, to: nowDate) {
                let stripped = text.replacingOccurrences(of: keyword, with: " ")
                return (Int64(targetDate.timeIntervalSince1970 * 1000), stripped)
            }
        }

        return (nil, text)
    }

    private static func extractInstallment(_ text: String) -> (Int?, Int64, String) {
        var working = text
        var feeCents: Int64 = 0

        if let regex = try? NSRegularExpression(pattern: installmentFeePattern, options: []),
           let match = regex.firstMatch(in: working, options: [], range: NSRange(working.startIndex..., in: working)),
           let fullRange = Range(match.range, in: working),
           let feeRange = Range(match.range(at: 1), in: working),
           let feeYuan = Double(working[feeRange]), feeYuan >= 0 {
            feeCents = Int64((feeYuan * 100.0).rounded())
            working.replaceSubrange(fullRange, with: " ")
        }

        var periods: Int? = nil
        if let regex = try? NSRegularExpression(pattern: installmentPeriodsPattern, options: []),
           let match = regex.firstMatch(in: working, options: [], range: NSRange(working.startIndex..., in: working)),
           let fullRange = Range(match.range, in: working) {
            var raw: String? = nil
            for idx in 1...3 {
                if match.numberOfRanges > idx, let r = Range(match.range(at: idx), in: working) {
                    raw = String(working[r])
                    break
                }
            }
            if let raw, let n = Int(raw), (2...120).contains(n) {
                periods = n
                working.replaceSubrange(fullRange, with: " ")
            }
        }

        return (periods, feeCents, working)
    }

    private static func detectTransferAccounts(_ text: String, accounts: [Account]) -> (Account, Account)? {
        let active = accounts.filter { !$0.isArchived }
        guard active.count >= 2 else { return nil }

        // Special case: "还信用卡 3000" / "信用卡还款 3000"
        if text.contains("还信用卡") || text.contains("信用卡还款") {
            if let credit = active.first(where: { $0.type == .creditCard }) ?? active.first(where: { $0.name.contains("信用") }) {
                let nonCreditText = text.replacingOccurrences(of: "还信用卡", with: "").replacingOccurrences(of: "信用卡还款", with: "")
                let candidates = active.filter { $0.id != credit.id }
                let source = matchAccountStrict(nonCreditText, accounts: candidates)
                    ?? candidates.first(where: { $0.type == .debitCard })
                    ?? candidates.first
                if let source {
                    return (source, credit)
                }
            }
        }

        guard let regex = try? NSRegularExpression(pattern: transferPairPattern, options: []),
              let match = regex.firstMatch(in: text, options: [], range: NSRange(text.startIndex..., in: text)),
              match.numberOfRanges >= 3,
              let leftRange = Range(match.range(at: 1), in: text),
              let rightRange = Range(match.range(at: 2), in: text) else {
            return nil
        }

        let leftPart = String(text[leftRange]).trimmingCharacters(in: .whitespacesAndNewlines)
        let rightPart = String(text[rightRange]).trimmingCharacters(in: .whitespacesAndNewlines)
        guard !leftPart.isEmpty, !rightPart.isEmpty else { return nil }

        guard let source = matchAccountStrict(leftPart, accounts: active),
              let dest = matchAccountStrict(rightPart, accounts: active.filter { $0.id != source.id }) else {
            return nil
        }
        return (source, dest)
    }

    private static func matchAccountStrict(_ fragment: String, accounts: [Account]) -> Account? {
        guard !fragment.isEmpty, !accounts.isEmpty else { return nil }
        let lower = fragment.lowercased()
        if let direct = accounts.sorted(by: { $0.name.count > $1.name.count })
            .first(where: { !$0.name.isEmpty && lower.contains($0.name.lowercased()) }) {
            return direct
        }

        let hintChecks: [([String], (Account) -> Bool)] = [
            (["花呗", "信用卡", "信用"], { $0.type == .creditCard || $0.name.contains("信用") }),
            (["微信", "零钱"], { $0.name.contains("微信") }),
            (["支付宝", "余额宝"], { $0.name.contains("支付宝") }),
            (["银行卡", "储蓄卡", "借记卡", "银行", "招行", "工行", "建行", "农行", "中行"], {
                $0.type == .debitCard || $0.name.contains("卡") || $0.name.contains("银行")
            }),
            (["现金"], { $0.type == .cash || $0.name.contains("现金") })
        ]
        for (keywords, predicate) in hintChecks {
            if keywords.contains(where: { lower.contains($0.lowercased()) }),
               let matched = accounts.first(where: predicate) {
                return matched
            }
        }
        return nil
    }

    private static func extractAmountCents(_ text: String, strictFirst: Bool) -> Int64? {
        let strictNum = firstRegexCapture(pattern: strictPaymentAmountPattern, in: text, caseInsensitive: true)
        let explicitCurrencyNum = firstNonEmptyRegexCapture(pattern: explicitCurrencyAmountPattern, groups: [1, 2], in: text, caseInsensitive: true)
        let generalNum = firstRegexCapture(pattern: generalAmountPattern, in: text, caseInsensitive: true)

        let rawNumber: String?
        if strictFirst {
            rawNumber = strictNum ?? explicitCurrencyNum ?? generalNum
        } else {
            rawNumber = explicitCurrencyNum ?? generalNum ?? strictNum
        }
        guard let raw = rawNumber else { return nil }
        let normalized = raw.replacingOccurrences(of: ",", with: "")
        guard let yuan = Double(normalized), yuan > 0, yuan <= 10_000_000 else { return nil }
        let cents = Int64((yuan * 100.0).rounded())
        return cents > 0 ? cents : nil
    }

    private static func extractMerchant(_ text: String) -> String? {
        if let m = firstRegexCapture(pattern: "(?:向|给|在)\\s*([^\\s,，。:：()（）]{1,20}?)\\s*(?:付款|支付|消费|转账|下单)", in: text),
           !m.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return m.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        if let m = firstRegexCapture(pattern: "(?:收到|来自)\\s*([^\\s,，。:：()（）]{1,20}?)\\s*(?:转账|付款|收款|红包|打款)", in: text),
           !m.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return m.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        return nil
    }

    private static func cleanPhraseForNote(
        _ phrase: String,
        matchedAccountName: String?,
        matchedToAccountName: String? = nil
    ) -> String {
        var result = phrase
        if let regex = try? NSRegularExpression(pattern: generalAmountPattern, options: [.caseInsensitive]) {
            let range = NSRange(result.startIndex..., in: result)
            result = regex.stringByReplacingMatches(in: result, options: [], range: range, withTemplate: " ")
        }
        if let accName = matchedAccountName, !accName.isEmpty {
            result = result.replacingOccurrences(of: accName, with: " ", options: .caseInsensitive)
        }
        if let toAccName = matchedToAccountName, !toAccName.isEmpty {
            result = result.replacingOccurrences(of: toAccName, with: " ", options: .caseInsensitive)
        }
        let noiseWords = [
            "微信支付", "支付宝", "微信", "银行卡", "储蓄卡", "信用卡", "现金",
            "支出", "收入", "花了", "花费", "消费", "分期", "免息",
            "USD", "HKD", "JPY", "EUR", "GBP", "CNY", "RMB", "美元", "美金", "港币", "日元", "欧元", "英镑"
        ]
        for word in noiseWords {
            result = result.replacingOccurrences(of: word, with: " ", options: .caseInsensitive)
        }
        let collapsed = result.components(separatedBy: .whitespacesAndNewlines).filter { !$0.isEmpty }.joined(separator: " ")
        return String(collapsed.prefix(48))
    }

    private static func matchesRegex(pattern: String, in text: String, caseInsensitive: Bool = false) -> Bool {
        let options: NSRegularExpression.Options = caseInsensitive ? [.caseInsensitive] : []
        guard let regex = try? NSRegularExpression(pattern: pattern, options: options) else { return false }
        let range = NSRange(text.startIndex..., in: text)
        return regex.firstMatch(in: text, options: [], range: range) != nil
    }

    private static func firstRegexCapture(pattern: String, in text: String, caseInsensitive: Bool = false) -> String? {
        let options: NSRegularExpression.Options = caseInsensitive ? [.caseInsensitive] : []
        guard let regex = try? NSRegularExpression(pattern: pattern, options: options) else { return nil }
        let range = NSRange(text.startIndex..., in: text)
        guard let match = regex.firstMatch(in: text, options: [], range: range),
              match.numberOfRanges > 1,
              let captureRange = Range(match.range(at: 1), in: text) else {
            return nil
        }
        return String(text[captureRange])
    }

    private static func firstNonEmptyRegexCapture(
        pattern: String,
        groups: [Int],
        in text: String,
        caseInsensitive: Bool = false
    ) -> String? {
        let options: NSRegularExpression.Options = caseInsensitive ? [.caseInsensitive] : []
        guard let regex = try? NSRegularExpression(pattern: pattern, options: options) else { return nil }
        let range = NSRange(text.startIndex..., in: text)
        guard let match = regex.firstMatch(in: text, options: [], range: range) else { return nil }
        for g in groups {
            if match.numberOfRanges > g, let r = Range(match.range(at: g), in: text) {
                let s = String(text[r])
                if !s.isEmpty { return s }
            }
        }
        return nil
    }
}
