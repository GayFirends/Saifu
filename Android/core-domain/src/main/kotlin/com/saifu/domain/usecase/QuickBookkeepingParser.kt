package com.saifu.domain.usecase

import com.saifu.domain.model.Account
import com.saifu.domain.model.AccountType
import com.saifu.domain.model.Category
import com.saifu.domain.model.CategoryType
import com.saifu.domain.model.CurrencyRate
import com.saifu.domain.model.QuickCaptureSource
import com.saifu.domain.model.QuickParsedTransaction
import com.saifu.domain.model.Tag
import com.saifu.domain.model.TransactionType
import com.saifu.domain.util.CurrencyConverter
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.roundToLong

/**
 * Local, privacy-first parser for:
 * 1) Android WeChat Pay / Alipay payment notifications
 * 2) Natural-language / voice / Shortcuts one-line bookkeeping phrases
 *    (multi-currency, #tags, transfer source->target, installment plans, relative dates)
 *
 * Pure Kotlin (zero android.* dependencies), mirrored 1:1 in Swift SaifuCore.
 */
object QuickBookkeepingParser {

    const val WECHAT_PACKAGE = "com.tencent.mm"
    const val ALIPAY_PACKAGE = "com.eg.android.AlipayGphone"

    private val EXPLICIT_CURRENCY_AMOUNT_REGEX = Regex(
        "(?:(?:HK\\$|US\\$|NT\\$|JP¥|S\\$|A\\$|C\\$|¥|￥|\\$|€|£|₩|RMB|CNY|USD|HKD|JPY|EUR|GBP|SGD|AUD|CAD|KRW|TWD|人民币)\\s*(\\d{1,7}(?:,\\d{3})*(?:\\.\\d{1,2})?)(?![\\d.\\-])|(?<![\\d.\\-])(\\d{1,7}(?:,\\d{3})*(?:\\.\\d{1,2})?)\\s*(?:元|块|美元|美金|港币|港元|日元|円|欧元|英镑|新币|新加坡元|澳元|加元|韩元|台币|新台币|RMB|CNY|USD|HKD|JPY|EUR|GBP|SGD|AUD|CAD|KRW|TWD))",
        RegexOption.IGNORE_CASE
    )
    private val GENERAL_AMOUNT_REGEX = Regex(
        "(?:HK\\$|US\\$|NT\\$|JP¥|S\\$|A\\$|C\\$|¥|￥|\\$|€|£|₩|RMB|CNY|USD|HKD|JPY|EUR|GBP|SGD|AUD|CAD|KRW|TWD|人民币)?\\s*(?<![\\d.\\-])(\\d{1,7}(?:,\\d{3})*(?:\\.\\d{1,2})?)(?![\\d.\\-])\\s*(?:元|块|美元|美金|港币|港元|日元|円|欧元|英镑|新币|新加坡元|澳元|加元|韩元|台币|新台币|RMB|CNY|USD|HKD|JPY|EUR|GBP|SGD|AUD|CAD|KRW|TWD)?",
        RegexOption.IGNORE_CASE
    )
    private val STRICT_PAYMENT_AMOUNT_REGEX = Regex(
        "(?:¥|￥|\\$|€|£|支付|付款|消费|支出|收款|到账|入账|转账|扣款|金额|共|花了|花费|买|收到|发来)\\s*[:：]?\\s*(?:HK\\$|US\\$|NT\\$|JP¥|S\\$|A\\$|C\\$|¥|￥|\\$|€|£|₩|RMB|CNY|USD|HKD|JPY|EUR|GBP)?\\s*(\\d{1,7}(?:,\\d{3})*(?:\\.\\d{1,2})?)\\s*(?:元|块|美元|美金|港币|日元|欧元|英镑|RMB|CNY|USD|HKD|JPY|EUR|GBP)?",
        RegexOption.IGNORE_CASE
    )
    private val MERCHANT_TO_REGEX = Regex("(?:向|给|在)\\s*([^\\s,，。:：()（）]{1,20}?)\\s*(?:付款|支付|消费|转账|下单)")
    private val MERCHANT_FROM_REGEX = Regex("(?:收到|来自)\\s*([^\\s,，。:：()（）]{1,20}?)\\s*(?:转账|付款|收款|红包|打款)")

    // Hashtags (#出差 #公司报销)
    private val HASHTAG_REGEX = Regex("#([^\\s#，,。；;]{1,16})")

    // Installment patterns (分12期 / 12期分期 / 6期 + optional 手续费)
    private val INSTALLMENT_FEE_REGEX = Regex("(?:每期)?手续费\\s*[:：]?\\s*(?:¥|￥)?\\s*(\\d{1,5}(?:\\.\\d{1,2})?)\\s*(?:元|块)?")
    private val INSTALLMENT_PERIODS_REGEX = Regex("(?:分\\s*(\\d{1,3})\\s*期|(\\d{1,3})\\s*期分期|(\\d{1,3})\\s*期)")

    // Explicit date patterns (yyyy-MM-dd, yyyy年MM月dd日, MM月dd日)
    private val FULL_DATE_REGEX = Regex("(20\\d{2})[-/.年](\\d{1,2})[-/.月](\\d{1,2})日?")
    private val MONTH_DAY_REGEX = Regex("(?<!\\d)(\\d{1,2})月(\\d{1,2})[日号]?")

    // Transfer phrase patterns: 从A转到B / A转给B / A转B / A提现到B / A还B
    private val TRANSFER_PAIR_REGEX = Regex(
        "(?:从\\s*)?([\\u4E00-\\u9FA5A-Za-z]{1,12}?)\\s*(?:转账到|转账给|转到|转给|提现到|充值到|转入|转|还到|还给|还)\\s*([\\u4E00-\\u9FA5A-Za-z]{1,12})"
    )

    private val IGNORE_NOTIFICATION_KEYWORDS = listOf(
        "验证码", "动态码", "登录提醒", "登录确认", "安全提醒", "密码", "满减券", "优惠券",
        "广告", "抽奖", "签到", "好友申请", "新消息", "正在运行", "账单已出", "还款提醒"
    )

    private val PAYMENT_SIGNAL_KEYWORDS = listOf(
        "支付", "付款", "消费", "支出", "扣款", "收款", "到账", "入账", "转账",
        "零钱", "花呗", "余额宝", "亲属卡", "微信支付", "支付宝", "元", "¥", "￥", "$", "USD"
    )

    private val INCOME_KEYWORDS = listOf(
        "收款", "收到", "到账", "入账", "收益", "工资", "薪资", "奖金", "分红", "报销入账", "红包收入", "收入", "进账", "发薪", "退税"
    )

    private val EXPENSE_KEYWORDS = listOf(
        "付款", "支付", "消费", "支出", "扣款", "花了", "花费", "购买", "买了", "买", "下单", "向"
    )

    private val REFUND_KEYWORDS = listOf(
        "退款成功", "已退款", "退款到账", "退回原支付", "退货退款"
    )

    private val CURRENCY_PATTERNS: List<Pair<Regex, String>> = listOf(
        Regex("HK\\$|\\bHKD\\b|港币|港元", RegexOption.IGNORE_CASE) to "HKD",
        Regex("NT\\$|\\bTWD\\b|新台币|台币", RegexOption.IGNORE_CASE) to "TWD",
        Regex("JP¥|\\bJPY\\b|日元|日币|円", RegexOption.IGNORE_CASE) to "JPY",
        Regex("S\\$|\\bSGD\\b|新加坡元|新币", RegexOption.IGNORE_CASE) to "SGD",
        Regex("A\\$|\\bAUD\\b|澳元|澳币", RegexOption.IGNORE_CASE) to "AUD",
        Regex("C\\$|\\bCAD\\b|加元|加币", RegexOption.IGNORE_CASE) to "CAD",
        Regex("US\\$|\\$|\\bUSD\\b|美元|美金", RegexOption.IGNORE_CASE) to "USD",
        Regex("€|\\bEUR\\b|欧元", RegexOption.IGNORE_CASE) to "EUR",
        Regex("£|\\bGBP\\b|英镑", RegexOption.IGNORE_CASE) to "GBP",
        Regex("₩|\\bKRW\\b|韩元|韩币", RegexOption.IGNORE_CASE) to "KRW",
        Regex("¥|￥|\\bCNY\\b|\\bRMB\\b|人民币", RegexOption.IGNORE_CASE) to "CNY"
    )

    internal val CATEGORY_RULES: List<Pair<List<String>, String>> = listOf(
        listOf("咖啡", "星巴克", "starbucks", "瑞幸", "luckin", "库迪", "奶茶", "喜茶", "霸王茶姬", "茶百道", "蜜雪") to "咖啡",
        listOf("外卖", "美团外卖", "饿了么", "点餐") to "外卖",
        listOf("午饭", "午餐", "晚饭", "晚餐", "早饭", "早餐", "夜宵", "餐饮", "饭", "面", "火锅", "烧烤", "肯德基", "麦当劳", "海底捞", "食堂", "餐厅", "小吃", "水果", "拉面", "牛肉面", "汉堡", "披萨") to "餐饮",
        listOf("打车", "滴滴", "高德打车", "出租车", "地铁", "公交", "高铁", "火车", "12306", "机票", "航空", "加油", "停车", "交通", "网约车", "单车", "哈啰", "uber", "lyft") to "交通",
        listOf("超市", "盒马", "山姆", "沃尔玛", "永辉", "京东", "淘宝", "天猫", "拼多多", "便利店", "全家", "7-11", "罗森", "购物", "商城", "百货", "手机", "电脑", "数码", "apple", "amazon", "costco") to "购物",
        listOf("电影", "猫眼", "淘票票", "游戏", "steam", "腾讯视频", "爱奇艺", "音乐", "娱乐", "ktv", "健身", "netflix", "spotify") to "娱乐",
        listOf("房租", "水费", "电费", "燃气", "物业", "宽带", "话费", "充值", "中国移动", "中国联通", "中国电信", "住房", "居住", "酒店", "民宿") to "住房",
        listOf("医院", "药店", "药房", "诊所", "挂号", "体检", "医疗", "买药") to "医疗",
        listOf("书", "课程", "学费", "培训", "教育", "学习", "文具", "考试") to "学习",
        listOf("工资", "薪资", "发薪", "月薪", "代发") to "工资",
        listOf("奖金", "年终奖", "绩效", "提成", "补贴") to "奖金",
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
        val currency = detectCurrencyCode(combined, defaultCurrency = CurrencyConverter.DEFAULT_CURRENCY)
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
        val dedupKey = sha256Short("${source.name}|$type|$currency|$amountCents|${merchant ?: combined.take(24)}|$minuteBucket")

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
            dedupKey = dedupKey,
            currencyCode = currency,
            occurredAtEpochMs = nowEpochMs,
            merchant = merchant.orEmpty(),
            confidence = 0.90
        )
    }

    /**
     * Parses a natural one-line or voice bookkeeping phrase such as:
     * - "午饭牛肉面 32 微信"
     * - "昨天东京拉面 1500日元 信用卡 #旅行 #日本"
     * - "微信转银行卡 500" / "招行储蓄卡还信用卡 3000"
     * - "买笔记本 9600 信用卡 分12期 每期手续费15 #数码"
     * - "收到工资 15000 银行卡"
     */
    fun parseQuickPhrase(
        phrase: String,
        categories: List<Category>,
        accounts: List<Account>,
        source: QuickCaptureSource = QuickCaptureSource.SHORTCUT_INTENT,
        nowEpochMs: Long = System.currentTimeMillis(),
        tags: List<Tag> = emptyList(),
        currencyRates: List<CurrencyRate> = emptyList(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): QuickParsedTransaction? {
        val cleaned = phrase.trim()
        if (cleaned.isBlank()) return null

        // 1. Extract tags (#hashtag + matching existing tag names)
        val (tagIds, tagNames, afterTags) = extractTags(cleaned, tags)

        // 2. Extract relative / explicit date
        val (extractedDateMs, afterDate) = extractDate(afterTags, nowEpochMs, zoneId)

        // 3. Extract installment semantics (e.g., 分12期 每期手续费15) BEFORE amount extraction
        val (installmentPeriods, installmentFeeCents, afterInstallment) = extractInstallment(afterDate)

        // 4. Detect currency (explicit symbol/code/name or fallback to account currency)
        val explicitCurrency = detectExplicitCurrencyCode(afterInstallment, currencyRates)

        // 5. Extract transaction amount
        val amountCents = extractAmountCents(afterInstallment, strictFirst = false) ?: return null

        // 6. Detect transfer (source -> destination account)
        val transferAccounts = detectTransferAccounts(afterInstallment, accounts)
        val type: TransactionType
        val matchedCategory: Category?
        val matchedAccount: Account?
        val matchedToAccount: Account?

        if (transferAccounts != null && installmentPeriods == null) {
            type = TransactionType.TRANSFER
            matchedAccount = transferAccounts.first
            matchedToAccount = transferAccounts.second
            matchedCategory = null
        } else {
            type = inferType(afterInstallment)
            matchedCategory = matchCategory(cleaned, type, categories)
            matchedAccount = matchAccount(
                text = cleaned,
                accounts = accounts,
                preferredKeyword = if (installmentPeriods != null) "信用" else null
            )
            matchedToAccount = null
        }

        val resolvedCurrency = explicitCurrency
            ?: matchedAccount?.currencyCode?.uppercase()
            ?: CurrencyConverter.DEFAULT_CURRENCY

        val strippedNote = cleanPhraseForNote(
            phrase = afterInstallment,
            matchedAccountName = matchedAccount?.name,
            matchedToAccountName = matchedToAccount?.name
        )
        val effectiveNote = if (
            type == TransactionType.TRANSFER &&
            strippedNote.replace(Regex("[从到给转还提现充值入账\\s]+"), "").isBlank()
        ) {
            ""
        } else {
            strippedNote
        }
        val note = when {
            effectiveNote.isNotBlank() -> effectiveNote
            type == TransactionType.TRANSFER && matchedAccount != null && matchedToAccount != null ->
                "${matchedAccount.name} → ${matchedToAccount.name}"
            else -> matchedCategory?.name ?: "快捷记账"
        }

        val sourceLabel = when (source) {
            QuickCaptureSource.WECHAT_NOTIFICATION -> "微信支付"
            QuickCaptureSource.ALIPAY_NOTIFICATION -> "支付宝"
            QuickCaptureSource.SHORTCUT_INTENT -> "快捷指令"
            QuickCaptureSource.MANUAL_TEXT -> "一句话快记"
            QuickCaptureSource.VOICE_INPUT -> "语音快记"
            QuickCaptureSource.OCR_RECEIPT -> "小票识别"
        }

        val effectiveTimeMs = extractedDateMs ?: nowEpochMs
        val minuteBucket = effectiveTimeMs / 60_000L
        val dedupKey = sha256Short("${source.name}|$type|$resolvedCurrency|$amountCents|$note|$minuteBucket")

        val categoryName = when {
            type == TransactionType.TRANSFER -> "转账"
            matchedCategory != null -> matchedCategory.name
            type == TransactionType.INCOME -> "其他收入"
            else -> "餐饮"
        }

        var confidence = 0.80
        if (explicitCurrency != null) confidence += 0.04
        if (matchedCategory != null || type == TransactionType.TRANSFER) confidence += 0.06
        if (matchedAccount != null) confidence += 0.05
        if (tagNames.isNotEmpty() || installmentPeriods != null) confidence += 0.03

        return QuickParsedTransaction(
            type = type,
            amountCents = amountCents,
            suggestedCategoryId = matchedCategory?.id,
            suggestedCategoryName = categoryName,
            suggestedAccountId = matchedAccount?.id,
            suggestedAccountName = matchedAccount?.name ?: "",
            note = note,
            source = source,
            sourceLabel = sourceLabel,
            dedupKey = dedupKey,
            currencyCode = resolvedCurrency,
            suggestedToAccountId = matchedToAccount?.id,
            suggestedToAccountName = matchedToAccount?.name ?: "",
            suggestedTagIds = tagIds,
            suggestedTagNames = tagNames,
            occurredAtEpochMs = effectiveTimeMs,
            installmentPeriods = installmentPeriods,
            installmentFeePerPeriodCents = installmentFeeCents,
            merchant = strippedNote.take(24),
            confidence = confidence.coerceAtMost(0.98)
        )
    }

    internal fun detectCurrencyCode(
        text: String,
        currencyRates: List<CurrencyRate> = emptyList(),
        defaultCurrency: String = CurrencyConverter.DEFAULT_CURRENCY
    ): String {
        return detectExplicitCurrencyCode(text, currencyRates) ?: defaultCurrency
    }

    internal fun detectExplicitCurrencyCode(
        text: String,
        currencyRates: List<CurrencyRate> = emptyList()
    ): String? {
        for ((regex, code) in CURRENCY_PATTERNS) {
            if (regex.containsMatchIn(text)) return code
        }
        // Check custom user currencies (code or displayName)
        for (rate in currencyRates) {
            val code = rate.currencyCode.uppercase()
            if (code == CurrencyConverter.DEFAULT_CURRENCY) continue
            if (Regex("\\b${Regex.escape(code)}\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                return code
            }
            if (rate.displayName.length >= 2 && text.contains(rate.displayName, ignoreCase = true)) {
                return code
            }
        }
        return null
    }

    internal fun matchCategory(
        text: String,
        txType: TransactionType,
        categories: List<Category>
    ): Category? {
        val targetType = if (txType == TransactionType.INCOME) CategoryType.INCOME else CategoryType.EXPENSE
        val active = categories.filter { !it.isArchived && it.type == targetType }
        if (active.isEmpty()) return null

        // 1. Direct match on user's own category names (prefer child / longer names)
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

    internal fun matchAccount(
        text: String,
        accounts: List<Account>,
        preferredKeyword: String?
    ): Account? {
        val active = accounts.filter { !it.isArchived }
        if (active.isEmpty()) return null

        // Direct match against account name first
        active.sortedByDescending { it.name.length }
            .firstOrNull { acc -> acc.name.isNotBlank() && text.contains(acc.name, ignoreCase = true) }
            ?.let { return it }

        val hints = listOfNotNull(
            if (text.contains("花呗") || text.contains("信用卡") || text.contains("Credit", ignoreCase = true)) "信用" else null,
            if (text.contains("微信") || text.contains("零钱") || text.contains("WeChat", ignoreCase = true)) "微信" else null,
            if (text.contains("支付宝") || text.contains("余额宝") || text.contains("Alipay", ignoreCase = true)) "支付宝" else null,
            if (text.contains("银行卡") || text.contains("储蓄卡") || text.contains("借记卡")) "卡" else null,
            if (text.contains("现金") || text.contains("Cash", ignoreCase = true)) "现金" else null,
            preferredKeyword
        )

        for (hint in hints) {
            active.firstOrNull { it.name.contains(hint, ignoreCase = true) }?.let { return it }
            if (hint == "信用") {
                active.firstOrNull { it.type == AccountType.CREDIT_CARD }?.let { return it }
            }
            if (hint == "卡") {
                active.firstOrNull { it.type == AccountType.DEBIT_CARD }?.let { return it }
            }
            if (hint == "现金") {
                active.firstOrNull { it.type == AccountType.CASH }?.let { return it }
            }
        }

        return active.firstOrNull()
    }

    internal fun extractTags(text: String, existingTags: List<Tag>): Triple<List<Long>, List<String>, String> {
        val activeTags = existingTags.filter { !it.isArchived }
        val matchedIds = linkedSetOf<Long>()
        val matchedNames = linkedSetOf<String>()

        var remaining = text
        val hashMatches = HASHTAG_REGEX.findAll(text).toList()
        for (m in hashMatches) {
            val rawTag = m.groupValues[1].trim()
            if (rawTag.isBlank()) continue
            val existing = activeTags.firstOrNull { it.name.equals(rawTag, ignoreCase = true) }
                ?: activeTags.firstOrNull { it.name.contains(rawTag, ignoreCase = true) || rawTag.contains(it.name, ignoreCase = true) }
            if (existing != null) {
                matchedIds.add(existing.id)
                matchedNames.add(existing.name)
            } else {
                matchedNames.add(rawTag)
            }
        }
        if (hashMatches.isNotEmpty()) {
            remaining = HASHTAG_REGEX.replace(remaining, " ")
        }

        // Also match existing tag names directly present in text (length >= 2 to avoid noise)
        for (tag in activeTags.sortedByDescending { it.name.length }) {
            if (tag.name.length >= 2 && text.contains(tag.name, ignoreCase = true)) {
                matchedIds.add(tag.id)
                matchedNames.add(tag.name)
            }
        }

        return Triple(matchedIds.toList(), matchedNames.toList(), remaining)
    }

    private fun extractDate(
        text: String,
        nowEpochMs: Long,
        zoneId: ZoneId
    ): Pair<Long?, String> {
        val nowZdt = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId)
        val today = nowZdt.toLocalDate()
        val timeOfDay: LocalTime = nowZdt.toLocalTime()

        // Explicit yyyy-MM-dd / yyyy年MM月dd日
        FULL_DATE_REGEX.find(text)?.let { m ->
            val y = m.groupValues[1].toIntOrNull()
            val mo = m.groupValues[2].toIntOrNull()
            val d = m.groupValues[3].toIntOrNull()
            if (y != null && mo != null && d != null) {
                val date = runCatching { LocalDate.of(y, mo, d) }.getOrNull()
                if (date != null) {
                    val epoch = date.atTime(timeOfDay).atZone(zoneId).toInstant().toEpochMilli()
                    val stripped = text.replaceRange(m.range, " ")
                    return epoch to stripped
                }
            }
        }

        // Explicit MM月dd日
        MONTH_DAY_REGEX.find(text)?.let { m ->
            val mo = m.groupValues[1].toIntOrNull()
            val d = m.groupValues[2].toIntOrNull()
            if (mo != null && d != null) {
                val date = runCatching { LocalDate.of(today.year, mo, d) }.getOrNull()
                if (date != null) {
                    val epoch = date.atTime(timeOfDay).atZone(zoneId).toInstant().toEpochMilli()
                    val stripped = text.replaceRange(m.range, " ")
                    return epoch to stripped
                }
            }
        }

        // Relative keywords
        val relativeOffsets = listOf(
            "大前天" to -3L,
            "前天" to -2L,
            "昨天" to -1L,
            "昨日" to -1L,
            "今天" to 0L,
            "今日" to 0L
        )
        for ((keyword, offsetDays) in relativeOffsets) {
            if (text.contains(keyword)) {
                val targetDate = today.plusDays(offsetDays)
                val epoch = targetDate.atTime(timeOfDay).atZone(zoneId).toInstant().toEpochMilli()
                return epoch to text.replace(keyword, " ")
            }
        }

        return null to text
    }

    private fun extractInstallment(text: String): Triple<Int?, Long, String> {
        var working = text
        var feeCents = 0L

        INSTALLMENT_FEE_REGEX.find(working)?.let { m ->
            val feeYuan = m.groupValues[1].toDoubleOrNull()
            if (feeYuan != null && feeYuan >= 0.0) {
                feeCents = (feeYuan * 100.0).roundToLong()
                working = working.replaceRange(m.range, " ")
            }
        }

        var periods: Int? = null
        INSTALLMENT_PERIODS_REGEX.find(working)?.let { m ->
            val raw = m.groupValues[1].ifBlank { m.groupValues[2].ifBlank { m.groupValues[3] } }
            val n = raw.toIntOrNull()
            if (n != null && n in 2..120) {
                periods = n
                working = working.replaceRange(m.range, " ")
            }
        }

        return Triple(periods, feeCents, working)
    }

    private fun detectTransferAccounts(text: String, accounts: List<Account>): Pair<Account, Account>? {
        val active = accounts.filter { !it.isArchived }
        if (active.size < 2) return null

        // Special case: "还信用卡 3000" / "信用卡还款 3000"
        if (text.contains("还信用卡") || text.contains("信用卡还款")) {
            val credit = active.firstOrNull { it.type == AccountType.CREDIT_CARD }
                ?: active.firstOrNull { it.name.contains("信用") }
            if (credit != null) {
                val nonCreditText = text.replace("还信用卡", "").replace("信用卡还款", "")
                val source = matchAccountExcluding(nonCreditText, active, excludeId = credit.id)
                    ?: active.firstOrNull { it.id != credit.id && it.type == AccountType.DEBIT_CARD }
                    ?: active.firstOrNull { it.id != credit.id }
                if (source != null) return source to credit
            }
        }

        // General pair: A转B / 从A转到B / A还B / A提现到B
        val match = TRANSFER_PAIR_REGEX.find(text) ?: return null
        val leftPart = match.groupValues[1].trim()
        val rightPart = match.groupValues[2].trim()
        if (leftPart.isBlank() || rightPart.isBlank()) return null

        val source = matchAccountStrict(leftPart, active) ?: return null
        val dest = matchAccountStrict(rightPart, active.filter { it.id != source.id }) ?: return null
        return source to dest
    }

    private fun matchAccountExcluding(text: String, accounts: List<Account>, excludeId: Long): Account? {
        val candidates = accounts.filter { it.id != excludeId }
        return matchAccountStrict(text, candidates)
    }

    private fun matchAccountStrict(fragment: String, accounts: List<Account>): Account? {
        if (fragment.isBlank() || accounts.isEmpty()) return null
        accounts.sortedByDescending { it.name.length }
            .firstOrNull { acc -> acc.name.isNotBlank() && fragment.contains(acc.name, ignoreCase = true) }
            ?.let { return it }

        val hintChecks: List<Pair<List<String>, (Account) -> Boolean>> = listOf(
            listOf("花呗", "信用卡", "信用") to { it.type == AccountType.CREDIT_CARD || it.name.contains("信用") },
            listOf("微信", "零钱") to { it.name.contains("微信") },
            listOf("支付宝", "余额宝") to { it.name.contains("支付宝") },
            listOf("银行卡", "储蓄卡", "借记卡", "银行", "招行", "工行", "建行", "农行", "中行") to {
                it.type == AccountType.DEBIT_CARD || it.name.contains("卡") || it.name.contains("银行")
            },
            listOf("现金") to { it.type == AccountType.CASH || it.name.contains("现金") }
        )
        for ((keywords, predicate) in hintChecks) {
            if (keywords.any { fragment.contains(it, ignoreCase = true) }) {
                accounts.firstOrNull(predicate)?.let { return it }
            }
        }
        return null
    }

    private fun extractAmountCents(text: String, strictFirst: Boolean): Long? {
        val strictMatch = STRICT_PAYMENT_AMOUNT_REGEX.find(text)
        val explicitCurrencyMatch = EXPLICIT_CURRENCY_AMOUNT_REGEX.find(text)?.let { m ->
            m.groupValues[1].ifBlank { m.groupValues[2] }
        }
        val rawNumber = if (strictFirst) {
            strictMatch?.groupValues?.getOrNull(1)
                ?: explicitCurrencyMatch
                ?: GENERAL_AMOUNT_REGEX.find(text)?.groupValues?.getOrNull(1)
        } else {
            explicitCurrencyMatch
                ?: GENERAL_AMOUNT_REGEX.find(text)?.groupValues?.getOrNull(1)
                ?: strictMatch?.groupValues?.getOrNull(1)
        } ?: return null

        val normalized = rawNumber.replace(",", "")
        val yuan = normalized.toDoubleOrNull() ?: return null
        if (yuan <= 0.0 || yuan > 10_000_000.0) return null
        return (yuan * 100.0).roundToLong().takeIf { it > 0L }
    }

    internal fun inferType(text: String): TransactionType {
        if (REFUND_KEYWORDS.any { text.contains(it, ignoreCase = true) }) {
            return TransactionType.REFUND
        }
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

    private fun cleanPhraseForNote(
        phrase: String,
        matchedAccountName: String?,
        matchedToAccountName: String? = null
    ): String {
        var result = GENERAL_AMOUNT_REGEX.replace(phrase, " ")
        if (!matchedAccountName.isNullOrBlank()) {
            result = result.replace(matchedAccountName, " ", ignoreCase = true)
        }
        if (!matchedToAccountName.isNullOrBlank()) {
            result = result.replace(matchedToAccountName, " ", ignoreCase = true)
        }
        val noiseWords = listOf(
            "微信支付", "支付宝", "微信", "银行卡", "储蓄卡", "信用卡", "现金",
            "支出", "收入", "花了", "花费", "消费", "分期", "免息",
            "USD", "HKD", "JPY", "EUR", "GBP", "CNY", "RMB", "美元", "美金", "港币", "日元", "欧元", "英镑"
        )
        for (word in noiseWords) {
            result = result.replace(word, " ", ignoreCase = true)
        }
        return result.replace(Regex("\\s+"), " ").trim().take(48)
    }

    internal fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }
}
