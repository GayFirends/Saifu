import Foundation

public enum DefaultSeedData {

    public static func defaultLedgers(nowEpochMs: Int64) -> [Ledger] {
        [
            Ledger(
                id: Transaction.defaultLedgerId,
                name: "日常账本",
                iconKey: "wallet",
                colorHex: "#0F766E",
                baseCurrencyCode: CurrencyConverter.defaultCurrency,
                isDefault: true,
                sortOrder: 1,
                createdAtEpochMs: nowEpochMs,
                updatedAtEpochMs: nowEpochMs
            )
        ]
    }

    public static func defaultAccounts(nowEpochMs: Int64) -> [Account] {
        [
            Account(id: 1, name: "微信", type: .digitalWallet, balanceCents: 0, initialBalanceCents: 0, iconKey: "wechat", colorHex: "#10B981", sortOrder: 1, createdAtEpochMs: nowEpochMs, updatedAtEpochMs: nowEpochMs),
            Account(id: 2, name: "支付宝", type: .digitalWallet, balanceCents: 0, initialBalanceCents: 0, iconKey: "alipay", colorHex: "#0EA5E9", sortOrder: 2, createdAtEpochMs: nowEpochMs, updatedAtEpochMs: nowEpochMs),
            Account(id: 3, name: "储蓄卡", type: .debitCard, balanceCents: 0, initialBalanceCents: 0, iconKey: "bank", colorHex: "#0F766E", sortOrder: 3, createdAtEpochMs: nowEpochMs, updatedAtEpochMs: nowEpochMs),
            Account(id: 4, name: "现金", type: .cash, balanceCents: 0, initialBalanceCents: 0, iconKey: "cash", colorHex: "#F59E0B", sortOrder: 4, createdAtEpochMs: nowEpochMs, updatedAtEpochMs: nowEpochMs),
            Account(id: 5, name: "信用卡", type: .creditCard, balanceCents: 0, initialBalanceCents: 0, iconKey: "credit_card", colorHex: "#E11D48", sortOrder: 5, createdAtEpochMs: nowEpochMs, updatedAtEpochMs: nowEpochMs, creditLimitCents: 3_000_000, billingDay: 5, repaymentDay: 23, reminderEnabled: true, reminderDaysBefore: 3)
        ]
    }

    public static func defaultCategories() -> [Category] {
        [
            // Top-level Expense categories (1..12)
            Category(id: 1, name: "餐饮", type: .expense, iconKey: "food", colorHex: "#F97316", isSystem: true, sortOrder: 1),
            Category(id: 2, name: "交通", type: .expense, iconKey: "transport", colorHex: "#3B82F6", isSystem: true, sortOrder: 2),
            Category(id: 3, name: "购物", type: .expense, iconKey: "shopping", colorHex: "#EC4899", isSystem: true, sortOrder: 3),
            Category(id: 4, name: "日用", type: .expense, iconKey: "daily", colorHex: "#14B8A6", isSystem: true, sortOrder: 4),
            Category(id: 5, name: "住房", type: .expense, iconKey: "housing", colorHex: "#8B5CF6", isSystem: true, sortOrder: 5),
            Category(id: 6, name: "娱乐", type: .expense, iconKey: "entertainment", colorHex: "#F59E0B", isSystem: true, sortOrder: 6),
            Category(id: 7, name: "医疗", type: .expense, iconKey: "medical", colorHex: "#EF4444", isSystem: true, sortOrder: 7),
            Category(id: 8, name: "学习", type: .expense, iconKey: "education", colorHex: "#06B6D4", isSystem: true, sortOrder: 8),
            Category(id: 9, name: "通讯", type: .expense, iconKey: "phone", colorHex: "#6366F1", isSystem: true, sortOrder: 9),
            Category(id: 10, name: "旅行", type: .expense, iconKey: "travel", colorHex: "#10B981", isSystem: true, sortOrder: 10),
            Category(id: 11, name: "人情", type: .expense, iconKey: "gift", colorHex: "#F43F5E", isSystem: true, sortOrder: 11),
            Category(id: 12, name: "其他", type: .expense, iconKey: "other", colorHex: "#64748B", isSystem: true, sortOrder: 12),

            // Top-level Income categories (101..106)
            Category(id: 101, name: "工资", type: .income, iconKey: "salary", colorHex: "#059669", isSystem: true, sortOrder: 1),
            Category(id: 102, name: "奖金", type: .income, iconKey: "bonus", colorHex: "#10B981", isSystem: true, sortOrder: 2),
            Category(id: 103, name: "理财", type: .income, iconKey: "investment", colorHex: "#0EA5E9", isSystem: true, sortOrder: 3),
            Category(id: 104, name: "兼职", type: .income, iconKey: "parttime", colorHex: "#8B5CF6", isSystem: true, sortOrder: 4),
            Category(id: 105, name: "红包", type: .income, iconKey: "redpacket", colorHex: "#EF4444", isSystem: true, sortOrder: 5),
            Category(id: 106, name: "其他", type: .income, iconKey: "other_income", colorHex: "#64748B", isSystem: true, sortOrder: 6),

            // Phase 2 default sub-categories (201..208)
            Category(id: 201, name: "堂食外卖", type: .expense, iconKey: "food", colorHex: "#F97316", parentId: 1, isSystem: true, sortOrder: 1),
            Category(id: 202, name: "咖啡茶饮", type: .expense, iconKey: "coffee", colorHex: "#D97706", parentId: 1, isSystem: true, sortOrder: 2),
            Category(id: 203, name: "公共交通", type: .expense, iconKey: "transport", colorHex: "#3B82F6", parentId: 2, isSystem: true, sortOrder: 1),
            Category(id: 204, name: "打车出行", type: .expense, iconKey: "transport", colorHex: "#0284C7", parentId: 2, isSystem: true, sortOrder: 2),
            Category(id: 205, name: "服饰鞋包", type: .expense, iconKey: "shopping", colorHex: "#EC4899", parentId: 3, isSystem: true, sortOrder: 1),
            Category(id: 206, name: "数码家电", type: .expense, iconKey: "phone", colorHex: "#6366F1", parentId: 3, isSystem: true, sortOrder: 2),
            Category(id: 207, name: "房租房贷", type: .expense, iconKey: "housing", colorHex: "#8B5CF6", parentId: 5, isSystem: true, sortOrder: 1),
            Category(id: 208, name: "水电物业", type: .expense, iconKey: "housing", colorHex: "#14B8A6", parentId: 5, isSystem: true, sortOrder: 2)
        ]
    }

    public static func defaultTags() -> [Tag] {
        [
            Tag(id: 1, name: "日常刚需", colorHex: "#0F766E", sortOrder: 1),
            Tag(id: 2, name: "公司出差", colorHex: "#2563EB", sortOrder: 2),
            Tag(id: 3, name: "聚餐社交", colorHex: "#F97316", sortOrder: 3),
            Tag(id: 4, name: "订阅会员", colorHex: "#8B5CF6", sortOrder: 4),
            Tag(id: 5, name: "家庭支出", colorHex: "#EC4899", sortOrder: 5)
        ]
    }

    public static func createDemoSnapshot(now: Date = Date(), calendar: Calendar = .current) -> BackupSnapshot {
        let nowMs = Int64(now.timeIntervalSince1970 * 1000)
        var accounts = defaultAccounts(nowEpochMs: nowMs)
        accounts[0].balanceCents = 248_500; accounts[0].initialBalanceCents = 248_500
        accounts[1].balanceCents = 186_000; accounts[1].initialBalanceCents = 186_000
        accounts[2].balanceCents = 3_500_000; accounts[2].initialBalanceCents = 3_500_000
        accounts[3].balanceCents = 50_000; accounts[3].initialBalanceCents = 50_000
        accounts[4].balanceCents = -125_000; accounts[4].initialBalanceCents = -125_000

        let ym = YearMonthKey.from(date: now, calendar: calendar)
        func epoch(daysAgo: Int) -> Int64 {
            let d = calendar.date(byAdding: .day, value: -daysAgo, to: now) ?? now
            return Int64(d.timeIntervalSince1970 * 1000)
        }

        let transactions: [Transaction] = [
            Transaction(id: 1, type: .income, amountCents: 1_800_000, categoryId: 101, accountId: 3, occurredAtEpochMs: epoch(daysAgo: 10), note: "本月工资", createdAtEpochMs: nowMs, updatedAtEpochMs: nowMs),
            Transaction(id: 2, type: .expense, amountCents: 380_000, categoryId: 207, accountId: 3, occurredAtEpochMs: epoch(daysAgo: 9), note: "房租", createdAtEpochMs: nowMs, updatedAtEpochMs: nowMs, tagIds: [1]),
            Transaction(id: 3, type: .expense, amountCents: 4_850, categoryId: 201, accountId: 1, occurredAtEpochMs: epoch(daysAgo: 3), note: "工作日午餐", createdAtEpochMs: nowMs, updatedAtEpochMs: nowMs, tagIds: [1]),
            Transaction(id: 4, type: .expense, amountCents: 2_800, categoryId: 202, accountId: 2, occurredAtEpochMs: epoch(daysAgo: 2), note: "手冲咖啡", createdAtEpochMs: nowMs, updatedAtEpochMs: nowMs, tagIds: [3]),
            Transaction(id: 5, type: .expense, amountCents: 12_600, categoryId: 204, accountId: 1, occurredAtEpochMs: epoch(daysAgo: 1), note: "出差打车（待报销）", createdAtEpochMs: nowMs, updatedAtEpochMs: nowMs, tagIds: [2], reimbursementStatus: .pending),
            Transaction(id: 6, type: .expense, amountCents: 29_900, categoryId: 206, accountId: 5, occurredAtEpochMs: epoch(daysAgo: 0), note: "日用品与数码配件", createdAtEpochMs: nowMs, updatedAtEpochMs: nowMs, tagIds: [5]),
            Transaction(id: 7, type: .transfer, amountCents: 100_000, categoryId: nil, accountId: 3, toAccountId: 1, occurredAtEpochMs: epoch(daysAgo: 5), note: "储蓄卡转入微信零钱", createdAtEpochMs: nowMs, updatedAtEpochMs: nowMs)
        ]

        let budgets: [Budget] = [
            Budget(id: 1, yearMonth: ym.isoString, categoryId: nil, limitCents: 600_000, updatedAtEpochMs: nowMs),
            Budget(id: 2, yearMonth: ym.isoString, categoryId: 1, limitCents: 150_000, updatedAtEpochMs: nowMs),
            Budget(id: 3, yearMonth: ym.isoString, categoryId: 3, limitCents: 100_000, updatedAtEpochMs: nowMs)
        ]

        let today = CalendarDate.from(date: now, calendar: calendar)
        let nextMonthDate = today.addingMonthsClamped(1, anchorDay: 1)
        let recurringRules: [RecurringRule] = [
            RecurringRule(
                id: 1,
                name: "每月房租",
                type: .expense,
                amountCents: 380_000,
                categoryId: 207,
                accountId: 3,
                note: "周期自动入账",
                tagIds: [1],
                frequency: .monthly,
                interval: 1,
                dayOfMonth: 1,
                startDateIso: today.isoString,
                nextRunDateIso: nextMonthDate.isoString,
                isEnabled: true,
                createdAtEpochMs: nowMs,
                updatedAtEpochMs: nowMs
            ),
            RecurringRule(
                id: 2,
                name: "iCloud+ 订阅",
                type: .expense,
                amountCents: 2_100,
                categoryId: 9,
                accountId: 5,
                note: "云存储订阅",
                tagIds: [4],
                frequency: .monthly,
                interval: 1,
                dayOfMonth: 15,
                startDateIso: today.isoString,
                nextRunDateIso: today.addingMonthsClamped(1, anchorDay: 15).isoString,
                isEnabled: true,
                createdAtEpochMs: nowMs,
                updatedAtEpochMs: nowMs
            )
        ]

        let installmentPlans: [InstallmentPlan] = [
            InstallmentPlan(
                id: 1,
                name: "MacBook Pro 12 期分期",
                accountId: 5,
                categoryId: 206,
                totalPrincipalCents: 1_200_000,
                totalPeriods: 12,
                completedPeriods: 2,
                feePerPeriodCents: 0,
                startDateIso: today.addingMonthsClamped(-2).isoString,
                nextDueDateIso: today.addingMonthsClamped(1).isoString,
                autoPost: true,
                status: .active,
                note: "免息 12 期",
                createdAtEpochMs: nowMs,
                updatedAtEpochMs: nowMs
            )
        ]

        let savingsGoals: [SavingsGoal] = [
            SavingsGoal(
                id: 1,
                ledgerId: Transaction.defaultLedgerId,
                name: "年度旅行基金",
                iconKey: "travel",
                colorHex: "#0EA5E9",
                targetAmountCents: 1_500_000,
                savedAmountCents: 620_000,
                currencyCode: CurrencyConverter.defaultCurrency,
                targetDateIso: today.addingMonthsClamped(8).isoString,
                monthlyPlanCents: 120_000,
                status: .active,
                note: "京都秋季旅行预算与机酒储备",
                createdAtEpochMs: nowMs,
                updatedAtEpochMs: nowMs
            ),
            SavingsGoal(
                id: 2,
                ledgerId: Transaction.defaultLedgerId,
                name: "应急备用金",
                iconKey: "savings",
                colorHex: "#10B981",
                targetAmountCents: 5_000_000,
                savedAmountCents: 2_400_000,
                currencyCode: CurrencyConverter.defaultCurrency,
                targetDateIso: today.addingMonthsClamped(18).isoString,
                monthlyPlanCents: 150_000,
                status: .active,
                note: "6 个月生活应急资金池",
                createdAtEpochMs: nowMs,
                updatedAtEpochMs: nowMs
            )
        ]

        return BackupSnapshot(
            schemaVersion: BackupSnapshot.currentSchemaVersion,
            exportedAtEpochMs: nowMs,
            budgetStartDay: 1,
            accounts: accounts,
            categories: defaultCategories(),
            budgets: budgets,
            transactions: transactions,
            tags: defaultTags(),
            recurringRules: recurringRules,
            installmentPlans: installmentPlans,
            ledgers: defaultLedgers(nowEpochMs: nowMs),
            currencyRates: CurrencyConverter.defaultCurrencies(nowEpochMs: nowMs),
            savingsGoals: savingsGoals
        )
    }
}
