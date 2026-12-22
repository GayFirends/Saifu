package com.saifu.domain.seed

import com.saifu.domain.model.Account
import com.saifu.domain.model.AccountType
import com.saifu.domain.model.Budget
import com.saifu.domain.model.Category
import com.saifu.domain.model.CategoryType
import com.saifu.domain.model.CurrencyRate
import com.saifu.domain.model.InstallmentPlan
import com.saifu.domain.model.Ledger
import com.saifu.domain.model.RecurrenceFrequency
import com.saifu.domain.model.RecurringRule
import com.saifu.domain.model.ReimbursementStatus
import com.saifu.domain.model.SavingsGoal
import com.saifu.domain.model.SavingsGoalStatus
import com.saifu.domain.model.Tag
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionType
import com.saifu.domain.usecase.InstallmentCalculator
import com.saifu.domain.usecase.RecurringScheduleCalculator
import com.saifu.domain.util.CurrencyConverter
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

object DefaultSeedData {

    fun defaultLedgers(nowEpochMs: Long): List<Ledger> = listOf(
        Ledger(
            id = Transaction.DEFAULT_LEDGER_ID,
            name = "日常账本",
            iconKey = "wallet",
            colorHex = "#0F766E",
            baseCurrencyCode = CurrencyConverter.DEFAULT_CURRENCY,
            isDefault = true,
            sortOrder = 1,
            createdAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs
        )
    )

    fun defaultCurrencyRates(nowEpochMs: Long): List<CurrencyRate> =
        CurrencyConverter.defaultCurrencies(nowEpochMs)

    fun defaultAccounts(nowEpochMs: Long): List<Account> = listOf(
        Account(
            id = 1L,
            name = "微信",
            type = AccountType.DIGITAL_WALLET,
            balanceCents = 0L,
            initialBalanceCents = 0L,
            iconKey = "wechat",
            colorHex = "#10B981",
            sortOrder = 1,
            createdAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs
        ),
        Account(
            id = 2L,
            name = "支付宝",
            type = AccountType.DIGITAL_WALLET,
            balanceCents = 0L,
            initialBalanceCents = 0L,
            iconKey = "alipay",
            colorHex = "#0EA5E9",
            sortOrder = 2,
            createdAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs
        ),
        Account(
            id = 3L,
            name = "储蓄卡",
            type = AccountType.DEBIT_CARD,
            balanceCents = 0L,
            initialBalanceCents = 0L,
            iconKey = "bank",
            colorHex = "#0F766E",
            sortOrder = 3,
            createdAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs
        ),
        Account(
            id = 4L,
            name = "现金",
            type = AccountType.CASH,
            balanceCents = 0L,
            initialBalanceCents = 0L,
            iconKey = "cash",
            colorHex = "#F59E0B",
            sortOrder = 4,
            createdAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs
        ),
        Account(
            id = 5L,
            name = "信用卡",
            type = AccountType.CREDIT_CARD,
            balanceCents = 0L,
            initialBalanceCents = 0L,
            iconKey = "credit_card",
            colorHex = "#E11D48",
            sortOrder = 5,
            createdAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs,
            creditLimitCents = 3_000_000L, // ¥30,000 默认演示额度
            billingDay = 5,
            repaymentDay = 23,
            reminderEnabled = true,
            reminderDaysBefore = 3
        )
    )

    fun defaultCategories(): List<Category> = listOf(
        // Top-level Expense categories (1..12)
        Category(1L, "餐饮", CategoryType.EXPENSE, "food", "#F97316", isSystem = true, sortOrder = 1),
        Category(2L, "交通", CategoryType.EXPENSE, "transport", "#3B82F6", isSystem = true, sortOrder = 2),
        Category(3L, "购物", CategoryType.EXPENSE, "shopping", "#EC4899", isSystem = true, sortOrder = 3),
        Category(4L, "日用", CategoryType.EXPENSE, "daily", "#14B8A6", isSystem = true, sortOrder = 4),
        Category(5L, "住房", CategoryType.EXPENSE, "housing", "#8B5CF6", isSystem = true, sortOrder = 5),
        Category(6L, "娱乐", CategoryType.EXPENSE, "entertainment", "#F59E0B", isSystem = true, sortOrder = 6),
        Category(7L, "医疗", CategoryType.EXPENSE, "medical", "#EF4444", isSystem = true, sortOrder = 7),
        Category(8L, "学习", CategoryType.EXPENSE, "education", "#06B6D4", isSystem = true, sortOrder = 8),
        Category(9L, "通讯", CategoryType.EXPENSE, "phone", "#6366F1", isSystem = true, sortOrder = 9),
        Category(10L, "旅行", CategoryType.EXPENSE, "travel", "#10B981", isSystem = true, sortOrder = 10),
        Category(11L, "人情", CategoryType.EXPENSE, "gift", "#F43F5E", isSystem = true, sortOrder = 11),
        Category(12L, "其他", CategoryType.EXPENSE, "other", "#64748B", isSystem = true, sortOrder = 12),

        // Top-level Income categories (101..106)
        Category(101L, "工资", CategoryType.INCOME, "salary", "#059669", isSystem = true, sortOrder = 1),
        Category(102L, "奖金", CategoryType.INCOME, "bonus", "#10B981", isSystem = true, sortOrder = 2),
        Category(103L, "理财", CategoryType.INCOME, "investment", "#0EA5E9", isSystem = true, sortOrder = 3),
        Category(104L, "兼职", CategoryType.INCOME, "parttime", "#8B5CF6", isSystem = true, sortOrder = 4),
        Category(105L, "红包", CategoryType.INCOME, "redpacket", "#EF4444", isSystem = true, sortOrder = 5),
        Category(106L, "其他", CategoryType.INCOME, "other_income", "#64748B", isSystem = true, sortOrder = 6),

        // Phase 2 default sub-categories (201..208)
        Category(201L, "堂食外卖", CategoryType.EXPENSE, "food", "#F97316", parentId = 1L, isSystem = true, sortOrder = 1),
        Category(202L, "咖啡茶饮", CategoryType.EXPENSE, "coffee", "#D97706", parentId = 1L, isSystem = true, sortOrder = 2),
        Category(203L, "公共交通", CategoryType.EXPENSE, "transport", "#3B82F6", parentId = 2L, isSystem = true, sortOrder = 1),
        Category(204L, "打车出行", CategoryType.EXPENSE, "transport", "#0284C7", parentId = 2L, isSystem = true, sortOrder = 2),
        Category(205L, "服饰鞋包", CategoryType.EXPENSE, "shopping", "#EC4899", parentId = 3L, isSystem = true, sortOrder = 1),
        Category(206L, "数码家电", CategoryType.EXPENSE, "phone", "#6366F1", parentId = 3L, isSystem = true, sortOrder = 2),
        Category(207L, "房租房贷", CategoryType.EXPENSE, "housing", "#8B5CF6", parentId = 5L, isSystem = true, sortOrder = 1),
        Category(208L, "水电物业", CategoryType.EXPENSE, "housing", "#14B8A6", parentId = 5L, isSystem = true, sortOrder = 2)
    )

    fun defaultTags(): List<Tag> = listOf(
        Tag(1L, "日常刚需", "#0F766E", sortOrder = 1),
        Tag(2L, "公司出差", "#2563EB", sortOrder = 2),
        Tag(3L, "聚餐社交", "#F97316", sortOrder = 3),
        Tag(4L, "订阅会员", "#8B5CF6", sortOrder = 4),
        Tag(5L, "家庭支出", "#EC4899", sortOrder = 5)
    )

    fun demoTransactions(
        nowEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<Transaction> {
        val today = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
        val ym = YearMonth.from(today)

        fun dayMs(dayOffsetFromStart: Int, hour: Int, minute: Int = 0): Long {
            val clampedDay = dayOffsetFromStart.coerceIn(1, minOf(today.dayOfMonth, ym.lengthOfMonth()))
            return ym.atDay(clampedDay).atTime(hour, minute).atZone(zoneId).toInstant().toEpochMilli()
        }

        val lastMonth = ym.minusMonths(1)
        fun prevMonthMs(day: Int, hour: Int): Long {
            val d = day.coerceIn(1, lastMonth.lengthOfMonth())
            return lastMonth.atDay(d).atTime(hour, 30).atZone(zoneId).toInstant().toEpochMilli()
        }

        return listOf(
            Transaction(
                type = TransactionType.INCOME,
                amountCents = 1_500_000L, // ¥15,000.00
                categoryId = 101L,
                accountId = 3L,
                occurredAtEpochMs = dayMs(1, 9, 30),
                note = "本月工资",
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs
            ),
            Transaction(
                type = TransactionType.EXPENSE,
                amountCents = 320_000L, // ¥3,200.00
                categoryId = 207L, // 住房 · 房租房贷
                accountId = 3L,
                occurredAtEpochMs = dayMs(2, 10, 0),
                note = "本月房租",
                tagIds = listOf(1L, 5L),
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs
            ),
            Transaction(
                type = TransactionType.TRANSFER,
                amountCents = 200_000L, // ¥2,000.00
                categoryId = null,
                accountId = 3L,
                toAccountId = 1L,
                occurredAtEpochMs = dayMs(2, 11, 15),
                note = "转入微信日常零花",
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs
            ),
            Transaction(
                type = TransactionType.EXPENSE,
                amountCents = 3_850L, // ¥38.50
                categoryId = 201L, // 餐饮 · 堂食外卖
                accountId = 1L,
                occurredAtEpochMs = dayMs(today.dayOfMonth, 12, 20),
                note = "工作午餐",
                tagIds = listOf(1L),
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs
            ),
            Transaction(
                type = TransactionType.EXPENSE,
                amountCents = 1_800L, // ¥18.00
                categoryId = 202L, // 餐饮 · 咖啡茶饮
                accountId = 1L,
                occurredAtEpochMs = dayMs(today.dayOfMonth, 8, 45),
                note = "美式咖啡 + 面包",
                tagIds = listOf(1L),
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs
            ),
            Transaction(
                type = TransactionType.EXPENSE,
                amountCents = 14_800L, // ¥148.00 (待报销演示)
                categoryId = 204L, // 交通 · 打车出行
                accountId = 2L,
                occurredAtEpochMs = dayMs((today.dayOfMonth - 1).coerceAtLeast(1), 18, 30),
                note = "拜访客户机场打车",
                tagIds = listOf(2L),
                reimbursementStatus = ReimbursementStatus.PENDING,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs
            ),
            Transaction(
                type = TransactionType.EXPENSE,
                amountCents = 68_900L, // ¥689.00
                categoryId = 205L, // 购物 · 服饰鞋包
                accountId = 5L,
                occurredAtEpochMs = dayMs((today.dayOfMonth - 2).coerceAtLeast(1), 20, 10),
                note = "冬季外套",
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs
            ),
            Transaction(
                type = TransactionType.EXPENSE,
                amountCents = 12_600L, // ¥126.00
                categoryId = 4L,
                accountId = 2L,
                occurredAtEpochMs = dayMs((today.dayOfMonth - 3).coerceAtLeast(1), 15, 0),
                note = "超市日用品采购",
                tagIds = listOf(1L, 5L),
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs
            ),
            Transaction(
                type = TransactionType.EXPENSE,
                amountCents = 22_800L, // ¥228.00
                categoryId = 6L,
                accountId = 1L,
                occurredAtEpochMs = dayMs((today.dayOfMonth - 4).coerceAtLeast(1), 19, 40),
                note = "周末电影与晚餐",
                tagIds = listOf(3L),
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs
            ),
            Transaction(
                type = TransactionType.INCOME,
                amountCents = 35_000L, // ¥350.00
                categoryId = 103L,
                accountId = 2L,
                occurredAtEpochMs = dayMs((today.dayOfMonth - 5).coerceAtLeast(1), 14, 0),
                note = "货币基金收益",
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs
            ),
            Transaction(
                type = TransactionType.INCOME,
                amountCents = 1_500_000L,
                categoryId = 101L,
                accountId = 3L,
                occurredAtEpochMs = prevMonthMs(5, 9),
                note = "上月工资",
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs
            ),
            Transaction(
                type = TransactionType.EXPENSE,
                amountCents = 320_000L,
                categoryId = 207L,
                accountId = 3L,
                occurredAtEpochMs = prevMonthMs(6, 10),
                note = "上月房租",
                tagIds = listOf(1L),
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs
            ),
            Transaction(
                type = TransactionType.EXPENSE,
                amountCents = 148_500L,
                categoryId = 1L,
                accountId = 1L,
                occurredAtEpochMs = prevMonthMs(18, 12),
                note = "上月餐饮汇总",
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs
            )
        )
    }

    fun demoBudgets(
        nowEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<Budget> {
        val baseYm = YearMonth.from(Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate())
            .minusMonths(1)
            .toString()
        return listOf(
            Budget(yearMonth = baseYm, categoryId = null, limitCents = 500_000L, updatedAtEpochMs = nowEpochMs),
            Budget(yearMonth = baseYm, categoryId = 1L, limitCents = 150_000L, updatedAtEpochMs = nowEpochMs),
            Budget(yearMonth = baseYm, categoryId = 3L, limitCents = 80_000L, updatedAtEpochMs = nowEpochMs)
        )
    }

    fun demoRecurringRules(
        nowEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<RecurringRule> {
        val today = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
        val nextMonth1st = YearMonth.from(today).plusMonths(1).atDay(1)
        val nextMonth15th = RecurringScheduleCalculator.computeInitialNextRunDate(
            RecurrenceFrequency.MONTHLY,
            today.plusDays(1),
            dayOfMonth = 15
        )
        return listOf(
            RecurringRule(
                name = "每月房租",
                type = TransactionType.EXPENSE,
                amountCents = 320_000L,
                categoryId = 207L,
                accountId = 3L,
                note = "固定月租",
                tagIds = listOf(1L, 5L),
                frequency = RecurrenceFrequency.MONTHLY,
                dayOfMonth = 1,
                startDateIso = nextMonth1st.toString(),
                nextRunDateIso = nextMonth1st.toString(),
                isEnabled = true,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs
            ),
            RecurringRule(
                name = "云存储订阅",
                type = TransactionType.EXPENSE,
                amountCents = 2_100L,
                categoryId = 9L,
                accountId = 5L,
                note = "自动续费订阅",
                tagIds = listOf(4L),
                frequency = RecurrenceFrequency.MONTHLY,
                dayOfMonth = 15,
                startDateIso = nextMonth15th.toString(),
                nextRunDateIso = nextMonth15th.toString(),
                isEnabled = true,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs
            )
        )
    }

    fun demoInstallmentPlans(
        nowEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<InstallmentPlan> {
        val today = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
        val startDate = today.minusMonths(2)
        val nextDue = InstallmentCalculator.dueDateForPeriod(startDate.toString(), 4)
        return listOf(
            InstallmentPlan(
                name = "降噪耳机 12期免息",
                accountId = 5L,
                categoryId = 206L,
                totalPrincipalCents = 240_000L, // ¥2,400
                totalPeriods = 12,
                completedPeriods = 3,
                feePerPeriodCents = 0L,
                startDateIso = startDate.toString(),
                nextDueDateIso = nextDue.toString(),
                autoPost = true,
                note = "信用卡免息分期演示",
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs
            )
        )
    }

    fun demoSavingsGoals(
        nowEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<SavingsGoal> {
        val today = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
        return listOf(
            SavingsGoal(
                name = "年度旅行基金",
                iconKey = "travel",
                colorHex = "#0EA5E9",
                targetAmountCents = 1_500_000L, // ¥15,000
                savedAmountCents = 620_000L, // ¥6,200
                currencyCode = CurrencyConverter.DEFAULT_CURRENCY,
                targetDateIso = today.plusMonths(8).toString(),
                monthlyPlanCents = 120_000L, // ¥1,200/月
                status = SavingsGoalStatus.ACTIVE,
                note = "京都秋季旅行预算与机酒储备",
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs
            ),
            SavingsGoal(
                name = "应急备用金",
                iconKey = "savings",
                colorHex = "#10B981",
                targetAmountCents = 5_000_000L, // ¥50,000
                savedAmountCents = 2_400_000L, // ¥24,000
                currencyCode = CurrencyConverter.DEFAULT_CURRENCY,
                targetDateIso = today.plusMonths(18).toString(),
                monthlyPlanCents = 150_000L, // ¥1,500/月
                status = SavingsGoalStatus.ACTIVE,
                note = "6 个月生活应急资金池",
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs
            )
        )
    }
}
