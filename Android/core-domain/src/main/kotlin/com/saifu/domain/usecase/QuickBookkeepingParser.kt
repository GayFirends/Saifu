package com.saifu.domain.usecase

import com.saifu.domain.model.Account
import com.saifu.domain.model.AccountType
import com.saifu.domain.model.Category
import com.saifu.domain.model.CategoryType
import com.saifu.domain.model.QuickCaptureSource
import com.saifu.domain.model.QuickParsedTransaction
import com.saifu.domain.model.TransactionType
import java.security.MessageDigest
import kotlin.math.roundToLong

/**
 * Local, privacy-first parser for:
 * 1) Android WeChat Pay / Alipay payment notifications
 * 2) Apple Shortcuts / Siri / App Intents quick one-line bookkeeping phrases
 *
 * Pure Kotlin (zero android.* dependencies), mirrored 1:1 in Swift SaifuCore.
 */
object QuickBookkeepingParser {

    const val WECHAT_PACKAGE = "com.tencent.mm"
    const val ALIPAY_PACKAGE = "com.eg.android.AlipayGphone"

    private val CURRENCY_AMOUNT_REGEX = Regex("(?:¥|￥|RMB|CNY|人民币)?\\s*(\\d{1,7}(?:,\\d{3})*(?:\\.\\d{1,2})?)\\s*(?:元|块|RMB|CNY)?")
    private val STRICT_PAYMENT_AMOUNT_REGEX = Regex("(?:¥|￥|支付|付款|消费|支出|收款|到账|入账|转账|扣款|金额|共|花了|花费|买|收到|发来)\\s*[:：]?\\s*(?:¥|￥|RMB|CNY)?\\s*(\\d{1,7}(?:,\\d{3})*(?:\\.\\d{1,2})?)\\s*(?:元|块)?")
    private val MERCHANT_TO_REGEX = Regex("(?:向|给|在)\\s*([^\\s,，。:：()（）]{1,20}?)\\s*(?:付款|支付|消费|转账|下单)")
    private val MERCHANT_FROM_REGEX = Regex("(?:收到|来自)\\s*([^\\s,，。:：()（）]{1,20}?)\\s*(?:转账|付款|收款|红包|打款)")

    private val IGNORE_NOTIFICATION_KEYWORDS = listOf(
        "验证码", "动态码", "登录提醒", "登录确认", "安全提醒", "密码", "满减券", "优惠券",
        "广告", "抽奖", "签到", "好友申请", "新消息", "正在运行", "账单已出", "还款提醒"
    )

    private val PAYMENT_SIGNAL_KEYWORDS = listOf(
        "支付", "付款", "消费", "支出", "扣款", "收款", "到账", "入账", "转账",
        "零钱", "花呗", "余额宝", "亲属卡", "微信支付", "支付宝", "元", "¥", "￥"
    )

    private val INCOME_KEYWORDS = listOf(
        "收款", "收到", "到账", "入账", "收益", "工资", "薪资", "奖金", "分红", "报销入账", "红包收入", "收入", "进账"
    )

    private val EXPENSE_KEYWORDS = listOf(
        "付款", "支付", "消费", "支出", "扣款", "花了", "花费", "购买", "买了", "下单", "向"
    )

    private val CATEGORY_RULES: List<Pair<List<String>, String>> = listOf(
        listOf("咖啡", "星巴克", "瑞幸", "luckin", "库迪", "奶茶", "喜茶", "霸王茶姬", "茶百道", "蜜雪") to "咖啡",
        listOf("外卖", "美团外卖", "饿了么", "点餐") to "外卖",
        listOf("午饭", "午餐", "晚饭", "晚餐", "早饭", "早餐", "夜宵", "餐饮", "饭", "面", "火锅", "烧烤", "肯德基", "麦当劳", "海底捞", "食堂", "餐厅", "小吃", "水果") to "餐饮",
        listOf("打车", "滴滴", "高德打车", "出租车", "地铁", "公交", "高铁", "火车", "机票", "加油", "停车", "交通", "网约车", "单车", "哈啰") to "交通",
        listOf("超市", "盒马", "山姆", "沃尔玛", "永辉", "京东", "淘宝", "天猫", "拼多多", "便利店", "全家", "7-11", "罗森", "购物", "商城", "百货") to "购物",
        listOf("电影", "猫眼", "淘票票", "游戏", "steam", "腾讯视频", "爱奇艺", "音乐", "娱乐", "ktv", "健身") to "娱乐",
        listOf("房租", "水费", "电费", "燃气", "物业", "宽带", "话费", "充值", "中国移动", "中国联通", "中国电信", "住房", "居住") to "居住",
        listOf("医院", "药店", "诊所", "挂号", "体检", "医疗", "买药") to "医疗",
        listOf("书", "课程", "学费", "培训", "教育", "文具") to "教育",
        listOf("工资", "薪资", "发薪", "月薪") to "工资",
        listOf("奖金", "年终奖", "绩效", "提成") to "奖金",
        listOf("理财", "余额宝", "收益", "基金", "利息", "分红") to "理财"
    )

    /**
     * Parses an Android system notification from WeChat or Alipay into a candidate transaction.
     * Returns null if the notification is not a payment/receipt notification.
     */
    fun parsePaymentNotification(
        packageName: String,
        title: String,
        text: String,
        categories: List<Category>,
        accounts: List<Account>,
        nowEpochMs: Long = System.currentTimeMillis()
    ): QuickParsedTransaction? {
        val source = when (packageName.trim()) {
            WECHAT_PACKAGE -> QuickCaptureSource.WECHAT_NOTIFICATION
            ALIPAY_PACKAGE -> QuickCaptureSource.ALIPAY_NOTIFICATION
            else -> return null
        }
        val combined = "$title $text".trim()
        if (combined.isBlank()) return null

        if (IGNORE_NOTIFICATION_KEYWORDS.any { combined.contains(it, ignoreCase = true) }) {
            return null
        }
        if (PAYMENT_SIGNAL_KEYWORDS.none { combined.contains(it, ignoreCase = true) }) {
            return null
        }

        val amountCents = extractAmountCents(combined, strictFirst = true) ?: return null
        val type = inferType(combined)
        val merchant = extractMerchant(combined)
        val sourceLabel = if (source == QuickCaptureSource.WECHAT_NOTIFICATION) "微信支付" else "支付宝"
        val note = when {
            !merchant.isNullOrBlank() -> "$merchant（$sourceLabel）"
            text.isNotBlank() -> text.trim().take(48)
            else -> title.trim().take(48)
        }

        val matchedCategory = matchCategory(combined, type, categories)
        val matchedAccount = matchAccount(
            text = "$sourceLabel $combined",
            accounts = accounts,
            preferredKeyword = if (source == QuickCaptureSource.WECHAT_NOTIFICATION) "微信" else "支付宝"
        )

        val minuteBucket = nowEpochMs / 60_000L
        val dedupKey = sha256Short("${source.name}|$type|$amountCents|${merchant ?: combined.take(24)}|$minuteBucket")

        return QuickParsedTransaction(
            type = type,
            amountCents = amountCents,
            suggestedCategoryId = matchedCategory?.id,
            suggestedCategoryName = matchedCategory?.name ?: if (type == TransactionType.INCOME) "其他收入" else "餐饮",
            suggestedAccountId = matchedAccount?.id,
            suggestedAccountName = matchedAccount?.name ?: "",
            note = note,
            source = source,
            sourceLabel = sourceLabel,
            dedupKey = dedupKey
        )
    }

    /**
     * Parses a natural one-line bookkeeping phrase such as:
     * "午饭牛肉面 32 微信", "打车回家 28.5 支付宝", "收到工资 15000 银行卡", "星巴克咖啡35元".
     */
    fun parseQuickPhrase(
        phrase: String,
        categories: List<Category>,
        accounts: List<Account>,
        source: QuickCaptureSource = QuickCaptureSource.SHORTCUT_INTENT,
        nowEpochMs: Long = System.currentTimeMillis()
    ): QuickParsedTransaction? {
        val cleaned = phrase.trim()
        if (cleaned.isBlank()) return null

        val amountCents = extractAmountCents(cleaned, strictFirst = false) ?: return null
        val type = inferType(cleaned)
        val matchedCategory = matchCategory(cleaned, type, categories)
        val matchedAccount = matchAccount(cleaned, accounts, preferredKeyword = null)

        val strippedNote = cleanPhraseForNote(cleaned, matchedAccount?.name)
        val note = strippedNote.ifBlank { matchedCategory?.name ?: "快捷记账" }
        val sourceLabel = when (source) {
            QuickCaptureSource.WECHAT_NOTIFICATION -> "微信支付"
            QuickCaptureSource.ALIPAY_NOTIFICATION -> "支付宝"
            QuickCaptureSource.SHORTCUT_INTENT -> "快捷指令"
            QuickCaptureSource.MANUAL_TEXT -> "一句话快记"
        }
        val minuteBucket = nowEpochMs / 60_000L
        val dedupKey = sha256Short("${source.name}|$type|$amountCents|$note|$minuteBucket")

        return QuickParsedTransaction(
            type = type,
            amountCents = amountCents,
            suggestedCategoryId = matchedCategory?.id,
            suggestedCategoryName = matchedCategory?.name ?: if (type == TransactionType.INCOME) "其他收入" else "餐饮",
            suggestedAccountId = matchedAccount?.id,
            suggestedAccountName = matchedAccount?.name ?: "",
            note = note,
            source = source,
            sourceLabel = sourceLabel,
            dedupKey = dedupKey
        )
    }

    private fun extractAmountCents(text: String, strictFirst: Boolean): Long? {
        val strictMatch = STRICT_PAYMENT_AMOUNT_REGEX.find(text)
        val rawNumber = if (strictFirst) {
            strictMatch?.groupValues?.getOrNull(1)
                ?: CURRENCY_AMOUNT_REGEX.find(text)?.groupValues?.getOrNull(1)
        } else {
            CURRENCY_AMOUNT_REGEX.find(text)?.groupValues?.getOrNull(1)
                ?: strictMatch?.groupValues?.getOrNull(1)
        } ?: return null

        val normalized = rawNumber.replace(",", "")
        val yuan = normalized.toDoubleOrNull() ?: return null
        if (yuan <= 0.0 || yuan > 10_000_000.0) return null
        return (yuan * 100.0).roundToLong().takeIf { it > 0L }
    }

    private fun inferType(text: String): TransactionType {
        val hasIncome = INCOME_KEYWORDS.any { text.contains(it, ignoreCase = true) }
        val hasExpense = EXPENSE_KEYWORDS.any { text.contains(it, ignoreCase = true) }
        return when {
            hasIncome && !hasExpense -> TransactionType.INCOME
            hasIncome && (text.contains("收款") || text.contains("收到") || text.contains("入账") || text.contains("到账")) && !text.contains("向") -> TransactionType.INCOME
            else -> TransactionType.EXPENSE
        }
    }

    private fun extractMerchant(text: String): String? {
        MERCHANT_TO_REGEX.find(text)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        MERCHANT_FROM_REGEX.find(text)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        return null
    }

    private fun matchCategory(
        text: String,
        txType: TransactionType,
        categories: List<Category>
    ): Category? {
        val targetType = if (txType == TransactionType.INCOME) CategoryType.INCOME else CategoryType.EXPENSE
        val active = categories.filter { !it.isArchived && it.type == targetType }
        if (active.isEmpty()) return null

        // 1. Direct exact/substring match on user's own category names (prefer child/more specific names first)
        active.sortedByDescending { it.name.length }
            .firstOrNull { cat -> cat.name.isNotBlank() && text.contains(cat.name, ignoreCase = true) }
            ?.let { return it }

        // 2. Built-in keyword rules
        for ((keywords, targetName) in CATEGORY_RULES) {
            if (keywords.any { text.contains(it, ignoreCase = true) }) {
                active.firstOrNull { it.name.contains(targetName, ignoreCase = true) }?.let { return it }
            }
        }

        // 3. Fallback to first active top-level category
        return active.firstOrNull { it.parentId == null } ?: active.firstOrNull()
    }

    private fun matchAccount(
        text: String,
        accounts: List<Account>,
        preferredKeyword: String?
    ): Account? {
        val active = accounts.filter { !it.isArchived }
        if (active.isEmpty()) return null

        // Check specific wallet / card hints in text
        val hints = listOfNotNull(
            if (text.contains("花呗")) "信用" else null,
            if (text.contains("信用卡")) "信用" else null,
            if (text.contains("微信") || text.contains("零钱")) "微信" else null,
            if (text.contains("支付宝") || text.contains("余额宝")) "支付宝" else null,
            if (text.contains("银行卡") || text.contains("储蓄卡")) "卡" else null,
            if (text.contains("现金")) "现金" else null,
            preferredKeyword
        )

        // Direct match against account name first
        active.sortedByDescending { it.name.length }
            .firstOrNull { acc -> acc.name.isNotBlank() && text.contains(acc.name, ignoreCase = true) }
            ?.let { return it }

        for (hint in hints) {
            active.firstOrNull { it.name.contains(hint, ignoreCase = true) }?.let { return it }
            if (hint == "信用") {
                active.firstOrNull { it.type == AccountType.CREDIT_CARD }?.let { return it }
            }
            if (hint == "卡") {
                active.firstOrNull { it.type == AccountType.DEBIT_CARD }?.let { return it }
            }
        }

        return active.firstOrNull()
    }

    private fun cleanPhraseForNote(phrase: String, matchedAccountName: String?): String {
        var result = CURRENCY_AMOUNT_REGEX.replace(phrase, " ")
        if (!matchedAccountName.isNullOrBlank()) {
            result = result.replace(matchedAccountName, " ", ignoreCase = true)
        }
        val noiseWords = listOf("微信支付", "支付宝", "微信", "银行卡", "信用卡", "现金", "支出", "收入", "花了", "花费", "消费")
        for (word in noiseWords) {
            result = result.replace(word, " ")
        }
        return result.replace(Regex("\\s+"), " ").trim().take(48)
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }
}
