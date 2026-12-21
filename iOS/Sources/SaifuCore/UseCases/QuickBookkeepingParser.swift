import Foundation
import CryptoKit

/// Local, privacy-first parser for:
/// 1) Apple Shortcuts / Siri / App Intents quick one-line bookkeeping phrases
/// 2) Payment notification texts (WeChat Pay / Alipay)
///
/// Mirrors Android's QuickBookkeepingParser 1:1.
public enum QuickBookkeepingParser {

    public static let wechatPackage = "com.tencent.mm"
    public static let alipayPackage = "com.eg.android.AlipayGphone"

    private static let ignoreKeywords = [
        "验证码", "动态码", "登录提醒", "登录确认", "安全提醒", "密码", "满减券", "优惠券",
        "广告", "抽奖", "签到", "好友申请", "新消息", "正在运行", "账单已出", "还款提醒"
    ]

    private static let paymentSignalKeywords = [
        "支付", "付款", "消费", "支出", "扣款", "收款", "到账", "入账", "转账",
        "零钱", "花呗", "余额宝", "亲属卡", "微信支付", "支付宝", "元", "¥", "￥"
    ]

    private static let incomeKeywords = [
        "收款", "收到", "到账", "入账", "收益", "工资", "薪资", "奖金", "分红", "报销入账", "红包收入", "收入", "进账"
    ]

    private static let expenseKeywords = [
        "付款", "支付", "消费", "支出", "扣款", "花了", "花费", "购买", "买了", "下单", "向"
    ]

    private static let categoryRules: [([String], String)] = [
        (["咖啡", "星巴克", "瑞幸", "luckin", "库迪", "奶茶", "喜茶", "霸王茶姬", "茶百道", "蜜雪"], "咖啡"),
        (["外卖", "美团外卖", "饿了么", "点餐"], "外卖"),
        (["午饭", "午餐", "晚饭", "晚餐", "早饭", "早餐", "夜宵", "餐饮", "饭", "面", "火锅", "烧烤", "肯德基", "麦当劳", "海底捞", "食堂", "餐厅", "小吃", "水果"], "餐饮"),
        (["打车", "滴滴", "高德打车", "出租车", "地铁", "公交", "高铁", "火车", "机票", "加油", "停车", "交通", "网约车", "单车", "哈啰"], "交通"),
        (["超市", "盒马", "山姆", "沃尔玛", "永辉", "京东", "淘宝", "天猫", "拼多多", "便利店", "全家", "7-11", "罗森", "购物", "商城", "百货"], "购物"),
        (["电影", "猫眼", "淘票票", "游戏", "steam", "腾讯视频", "爱奇艺", "音乐", "娱乐", "ktv", "健身"], "娱乐"),
        (["房租", "水费", "电费", "燃气", "物业", "宽带", "话费", "充值", "中国移动", "中国联通", "中国电信", "住房", "居住"], "居住"),
        (["医院", "药店", "诊所", "挂号", "体检", "医疗", "买药"], "医疗"),
        (["书", "课程", "学费", "培训", "教育", "文具"], "教育"),
        (["工资", "薪资", "发薪", "月薪"], "工资"),
        (["奖金", "年终奖", "绩效", "提成"], "奖金"),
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
        let dedupKey = sha256Short("\(source.rawValue)|\(type.rawValue)|\(amountCents)|\(merchant ?? String(combined.prefix(24)))|\(minuteBucket)")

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
            dedupKey: dedupKey
        )
    }

    public static func parseQuickPhrase(
        phrase: String,
        categories: [Category],
        accounts: [Account],
        source: QuickCaptureSource = .shortcutIntent,
        nowEpochMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) -> QuickParsedTransaction? {
        let cleaned = phrase.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleaned.isEmpty else { return nil }
        guard let amountCents = extractAmountCents(cleaned, strictFirst: false) else { return nil }

        let type = inferType(cleaned)
        let matchedCategory = matchCategory(cleaned, txType: type, categories: categories)
        let matchedAccount = matchAccount(cleaned, accounts: accounts, preferredKeyword: nil)

        let strippedNote = cleanPhraseForNote(cleaned, matchedAccountName: matchedAccount?.name)
        let note = strippedNote.isEmpty ? (matchedCategory?.name ?? "快捷记账") : strippedNote
        let sourceLabel: String
        switch source {
        case .wechatNotification: sourceLabel = "微信支付"
        case .alipayNotification: sourceLabel = "支付宝"
        case .shortcutIntent: sourceLabel = "快捷指令"
        case .manualText: sourceLabel = "一句话快记"
        }
        let minuteBucket = nowEpochMs / 60_000
        let dedupKey = sha256Short("\(source.rawValue)|\(type.rawValue)|\(amountCents)|\(note)|\(minuteBucket)")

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
            dedupKey: dedupKey
        )
    }

    // MARK: - Helpers

    private static func extractAmountCents(_ text: String, strictFirst: Bool) -> Int64? {
        let strictPattern = "(?:¥|￥|支付|付款|消费|支出|收款|到账|入账|转账|扣款|金额|共|花了|花费|买|收到|发来)\\s*[:：]?\\s*(?:¥|￥|RMB|CNY)?\\s*(\\d{1,7}(?:,\\d{3})*(?:\\.\\d{1,2})?)\\s*(?:元|块)?"
        let generalPattern = "(?:¥|￥|RMB|CNY|人民币)?\\s*(\\d{1,7}(?:,\\d{3})*(?:\\.\\d{1,2})?)\\s*(?:元|块|RMB|CNY)?"

        let rawNumber: String?
        if strictFirst {
            rawNumber = firstRegexCapture(pattern: strictPattern, in: text)
                ?? firstRegexCapture(pattern: generalPattern, in: text)
        } else {
            rawNumber = firstRegexCapture(pattern: generalPattern, in: text)
                ?? firstRegexCapture(pattern: strictPattern, in: text)
        }
        guard let raw = rawNumber else { return nil }
        let normalized = raw.replacingOccurrences(of: ",", with: "")
        guard let yuan = Double(normalized), yuan > 0, yuan <= 10_000_000 else { return nil }
        let cents = Int64((yuan * 100.0).rounded())
        return cents > 0 ? cents : nil
    }

    private static func inferType(_ text: String) -> TransactionType {
        let lower = text.lowercased()
        let hasIncome = incomeKeywords.contains(where: { lower.contains($0.lowercased()) })
        let hasExpense = expenseKeywords.contains(where: { lower.contains($0.lowercased()) })
        if hasIncome && !hasExpense { return .income }
        if hasIncome && (text.contains("收款") || text.contains("收到") || text.contains("入账") || text.contains("到账")) && !text.contains("向") {
            return .income
        }
        return .expense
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

    private static func matchCategory(_ text: String, txType: TransactionType, categories: [Category]) -> Category? {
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

    private static func matchAccount(_ text: String, accounts: [Account], preferredKeyword: String?) -> Account? {
        let active = accounts.filter { !$0.isArchived }
        guard !active.isEmpty else { return nil }

        let lower = text.lowercased()
        if let direct = active.sorted(by: { $0.name.count > $1.name.count })
            .first(where: { !$0.name.isEmpty && lower.contains($0.name.lowercased()) }) {
            return direct
        }

        var hints: [String] = []
        if text.contains("花呗") || text.contains("信用卡") { hints.append("信用") }
        if text.contains("微信") || text.contains("零钱") { hints.append("微信") }
        if text.contains("支付宝") || text.contains("余额宝") { hints.append("支付宝") }
        if text.contains("银行卡") || text.contains("储蓄卡") { hints.append("卡") }
        if text.contains("现金") { hints.append("现金") }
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
        }

        return active.first
    }

    private static func cleanPhraseForNote(_ phrase: String, matchedAccountName: String?) -> String {
        var result = phrase
        if let regex = try? NSRegularExpression(pattern: "(?:¥|￥|RMB|CNY|人民币)?\\s*(\\d{1,7}(?:,\\d{3})*(?:\\.\\d{1,2})?)\\s*(?:元|块|RMB|CNY)?") {
            let range = NSRange(result.startIndex..., in: result)
            result = regex.stringByReplacingMatches(in: result, options: [], range: range, withTemplate: " ")
        }
        if let accName = matchedAccountName, !accName.isEmpty {
            result = result.replacingOccurrences(of: accName, with: " ", options: .caseInsensitive)
        }
        let noiseWords = ["微信支付", "支付宝", "微信", "银行卡", "信用卡", "现金", "支出", "收入", "花了", "花费", "消费"]
        for word in noiseWords {
            result = result.replacingOccurrences(of: word, with: " ")
        }
        let collapsed = result.components(separatedBy: .whitespacesAndNewlines).filter { !$0.isEmpty }.joined(separator: " ")
        return String(collapsed.prefix(48))
    }

    private static func firstRegexCapture(pattern: String, in text: String) -> String? {
        guard let regex = try? NSRegularExpression(pattern: pattern, options: []) else { return nil }
        let range = NSRange(text.startIndex..., in: text)
        guard let match = regex.firstMatch(in: text, options: [], range: range),
              match.numberOfRanges > 1,
              let captureRange = Range(match.range(at: 1), in: text) else {
            return nil
        }
        return String(text[captureRange])
    }

    private static func sha256Short(_ input: String) -> String {
        let digest = SHA256.hash(data: Data(input.utf8))
        return digest.prefix(12).map { String(format: "%02x", $0) }.joined()
    }
}
