import Foundation

// MARK: - Enums (JSON raw values match Android Kotlin enum names 1:1)

public enum TransactionType: String, Codable, CaseIterable, Sendable, Hashable {
    case expense = "EXPENSE"
    case income = "INCOME"
    case transfer = "TRANSFER"
    case refund = "REFUND"

    public var displayName: String {
        switch self {
        case .expense: return "支出"
        case .income: return "收入"
        case .transfer: return "转账"
        case .refund: return "退款"
        }
    }
}

public enum ReimbursementStatus: String, Codable, CaseIterable, Sendable, Hashable {
    case none = "NONE"
    case pending = "PENDING"
    case reimbursed = "REIMBURSED"
}

public enum AccountType: String, Codable, CaseIterable, Sendable, Hashable {
    case cash = "CASH"
    case debitCard = "DEBIT_CARD"
    case digitalWallet = "DIGITAL_WALLET"
    case creditCard = "CREDIT_CARD"
    case investment = "INVESTMENT"
    case other = "OTHER"

    public var displayName: String {
        switch self {
        case .cash: return "现金"
        case .debitCard: return "储蓄卡"
        case .digitalWallet: return "电子钱包"
        case .creditCard: return "信用卡"
        case .investment: return "投资理财"
        case .other: return "其他"
        }
    }
}

public enum CategoryType: String, Codable, CaseIterable, Sendable, Hashable {
    case expense = "EXPENSE"
    case income = "INCOME"
}

public enum ThemeMode: String, Codable, CaseIterable, Sendable, Hashable {
    case system = "SYSTEM"
    case light = "LIGHT"
    case dark = "DARK"

    public var displayName: String {
        switch self {
        case .system: return "跟随系统"
        case .light: return "浅色模式"
        case .dark: return "深色模式"
        }
    }
}

public enum RecurrenceFrequency: String, Codable, CaseIterable, Sendable, Hashable {
    case daily = "DAILY"
    case weekly = "WEEKLY"
    case monthly = "MONTHLY"
    case yearly = "YEARLY"
    case workdays = "WORKDAYS"
}

public enum InstallmentStatus: String, Codable, CaseIterable, Sendable, Hashable {
    case active = "ACTIVE"
    case completed = "COMPLETED"
    case cancelled = "CANCELLED"
}

public enum BudgetAlertLevel: String, Codable, Sendable, Hashable {
    case normal = "NORMAL"
    case warning = "WARNING"
    case exceeded = "EXCEEDED"
}

// MARK: - Core Entities (Schema v1/v2/v3 Compatible)

public struct Ledger: Codable, Identifiable, Equatable, Hashable, Sendable {
    public var id: Int64
    public var name: String
    public var iconKey: String
    public var colorHex: String
    public var baseCurrencyCode: String
    public var isDefault: Bool
    public var isArchived: Bool
    public var sortOrder: Int
    public var createdAtEpochMs: Int64
    public var updatedAtEpochMs: Int64

    public init(
        id: Int64 = 0,
        name: String,
        iconKey: String = "wallet",
        colorHex: String = "#0F766E",
        baseCurrencyCode: String = "CNY",
        isDefault: Bool = false,
        isArchived: Bool = false,
        sortOrder: Int = 0,
        createdAtEpochMs: Int64 = 0,
        updatedAtEpochMs: Int64 = 0
    ) {
        self.id = id
        self.name = name
        self.iconKey = iconKey
        self.colorHex = colorHex
        self.baseCurrencyCode = baseCurrencyCode
        self.isDefault = isDefault
        self.isArchived = isArchived
        self.sortOrder = sortOrder
        self.createdAtEpochMs = createdAtEpochMs
        self.updatedAtEpochMs = updatedAtEpochMs
    }
}

public struct CurrencyRate: Codable, Identifiable, Equatable, Hashable, Sendable {
    public var id: String { currencyCode }
    public var currencyCode: String
    public var displayName: String
    public var symbol: String
    public var rateToCny: Double
    public var updatedAtEpochMs: Int64

    public init(
        currencyCode: String,
        displayName: String,
        symbol: String,
        rateToCny: Double,
        updatedAtEpochMs: Int64 = 0
    ) {
        self.currencyCode = currencyCode
        self.displayName = displayName
        self.symbol = symbol
        self.rateToCny = rateToCny
        self.updatedAtEpochMs = updatedAtEpochMs
    }
}

public struct Account: Codable, Identifiable, Equatable, Hashable, Sendable {
    public var id: Int64
    public var name: String
    public var type: AccountType
    public var balanceCents: Int64
    public var initialBalanceCents: Int64
    public var currencyCode: String
    public var iconKey: String
    public var colorHex: String
    public var includeInNetWorth: Bool
    public var isArchived: Bool
    public var sortOrder: Int
    public var createdAtEpochMs: Int64
    public var updatedAtEpochMs: Int64
    // Phase 2 fields
    public var creditLimitCents: Int64?
    public var billingDay: Int?
    public var repaymentDay: Int?
    public var reminderEnabled: Bool
    public var reminderDaysBefore: Int

    public init(
        id: Int64 = 0,
        name: String,
        type: AccountType,
        balanceCents: Int64 = 0,
        initialBalanceCents: Int64 = 0,
        currencyCode: String = "CNY",
        iconKey: String = "wallet",
        colorHex: String = "#0F766E",
        includeInNetWorth: Bool = true,
        isArchived: Bool = false,
        sortOrder: Int = 0,
        createdAtEpochMs: Int64 = 0,
        updatedAtEpochMs: Int64 = 0,
        creditLimitCents: Int64? = nil,
        billingDay: Int? = nil,
        repaymentDay: Int? = nil,
        reminderEnabled: Bool = false,
        reminderDaysBefore: Int = 3
    ) {
        self.id = id
        self.name = name
        self.type = type
        self.balanceCents = balanceCents
        self.initialBalanceCents = initialBalanceCents
        self.currencyCode = currencyCode
        self.iconKey = iconKey
        self.colorHex = colorHex
        self.includeInNetWorth = includeInNetWorth
        self.isArchived = isArchived
        self.sortOrder = sortOrder
        self.createdAtEpochMs = createdAtEpochMs
        self.updatedAtEpochMs = updatedAtEpochMs
        self.creditLimitCents = creditLimitCents
        self.billingDay = billingDay
        self.repaymentDay = repaymentDay
        self.reminderEnabled = reminderEnabled
        self.reminderDaysBefore = reminderDaysBefore
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int64.self, forKey: .id) ?? 0
        name = try c.decode(String.self, forKey: .name)
        type = try c.decode(AccountType.self, forKey: .type)
        balanceCents = try c.decodeIfPresent(Int64.self, forKey: .balanceCents) ?? 0
        initialBalanceCents = try c.decodeIfPresent(Int64.self, forKey: .initialBalanceCents) ?? 0
        currencyCode = try c.decodeIfPresent(String.self, forKey: .currencyCode) ?? "CNY"
        iconKey = try c.decodeIfPresent(String.self, forKey: .iconKey) ?? "wallet"
        colorHex = try c.decodeIfPresent(String.self, forKey: .colorHex) ?? "#0F766E"
        includeInNetWorth = try c.decodeIfPresent(Bool.self, forKey: .includeInNetWorth) ?? true
        isArchived = try c.decodeIfPresent(Bool.self, forKey: .isArchived) ?? false
        sortOrder = try c.decodeIfPresent(Int.self, forKey: .sortOrder) ?? 0
        createdAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .createdAtEpochMs) ?? 0
        updatedAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .updatedAtEpochMs) ?? 0
        creditLimitCents = try c.decodeIfPresent(Int64.self, forKey: .creditLimitCents)
        billingDay = try c.decodeIfPresent(Int.self, forKey: .billingDay)
        repaymentDay = try c.decodeIfPresent(Int.self, forKey: .repaymentDay)
        reminderEnabled = try c.decodeIfPresent(Bool.self, forKey: .reminderEnabled) ?? false
        reminderDaysBefore = try c.decodeIfPresent(Int.self, forKey: .reminderDaysBefore) ?? 3
    }
}

public struct Category: Codable, Identifiable, Equatable, Hashable, Sendable {
    public var id: Int64
    public var name: String
    public var type: CategoryType
    public var iconKey: String
    public var colorHex: String
    public var parentId: Int64?
    public var isSystem: Bool
    public var isArchived: Bool
    public var sortOrder: Int

    public init(
        id: Int64 = 0,
        name: String,
        type: CategoryType,
        iconKey: String,
        colorHex: String,
        parentId: Int64? = nil,
        isSystem: Bool = false,
        isArchived: Bool = false,
        sortOrder: Int = 0
    ) {
        self.id = id
        self.name = name
        self.type = type
        self.iconKey = iconKey
        self.colorHex = colorHex
        self.parentId = parentId
        self.isSystem = isSystem
        self.isArchived = isArchived
        self.sortOrder = sortOrder
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int64.self, forKey: .id) ?? 0
        name = try c.decode(String.self, forKey: .name)
        type = try c.decode(CategoryType.self, forKey: .type)
        iconKey = try c.decode(String.self, forKey: .iconKey)
        colorHex = try c.decode(String.self, forKey: .colorHex)
        parentId = try c.decodeIfPresent(Int64.self, forKey: .parentId)
        isSystem = try c.decodeIfPresent(Bool.self, forKey: .isSystem) ?? false
        isArchived = try c.decodeIfPresent(Bool.self, forKey: .isArchived) ?? false
        sortOrder = try c.decodeIfPresent(Int.self, forKey: .sortOrder) ?? 0
    }
}

public struct Tag: Codable, Identifiable, Equatable, Hashable, Sendable {
    public var id: Int64
    public var name: String
    public var colorHex: String
    public var isArchived: Bool
    public var sortOrder: Int

    public init(
        id: Int64 = 0,
        name: String,
        colorHex: String = "#0F766E",
        isArchived: Bool = false,
        sortOrder: Int = 0
    ) {
        self.id = id
        self.name = name
        self.colorHex = colorHex
        self.isArchived = isArchived
        self.sortOrder = sortOrder
    }
}

public struct Transaction: Codable, Identifiable, Equatable, Hashable, Sendable {
    public static let defaultLedgerId: Int64 = 1

    public var id: Int64
    public var ledgerId: Int64
    public var type: TransactionType
    public var amountCents: Int64
    public var currencyCode: String
    public var categoryId: Int64?
    public var accountId: Int64
    public var toAccountId: Int64?
    public var occurredAtEpochMs: Int64
    public var note: String
    public var createdAtEpochMs: Int64
    public var updatedAtEpochMs: Int64
    // Phase 2 fields
    public var tagIds: [Int64]
    public var attachmentPaths: [String]
    public var reimbursementStatus: ReimbursementStatus
    public var reimbursedAtEpochMs: Int64?
    public var reimbursedAccountId: Int64?
    public var relatedTransactionId: Int64?
    public var recurringRuleId: Int64?
    public var installmentPlanId: Int64?
    // Phase 3 fields
    public var externalId: String?

    public var isReimbursementInflow: Bool {
        type == .refund && reimbursementStatus == .reimbursed
    }

    public var isPureRefund: Bool {
        type == .refund && reimbursementStatus != .reimbursed
    }

    public init(
        id: Int64 = 0,
        ledgerId: Int64 = Transaction.defaultLedgerId,
        type: TransactionType,
        amountCents: Int64,
        currencyCode: String = "CNY",
        categoryId: Int64? = nil,
        accountId: Int64,
        toAccountId: Int64? = nil,
        occurredAtEpochMs: Int64,
        note: String = "",
        createdAtEpochMs: Int64 = 0,
        updatedAtEpochMs: Int64 = 0,
        tagIds: [Int64] = [],
        attachmentPaths: [String] = [],
        reimbursementStatus: ReimbursementStatus = .none,
        reimbursedAtEpochMs: Int64? = nil,
        reimbursedAccountId: Int64? = nil,
        relatedTransactionId: Int64? = nil,
        recurringRuleId: Int64? = nil,
        installmentPlanId: Int64? = nil,
        externalId: String? = nil
    ) {
        self.id = id
        self.ledgerId = ledgerId
        self.type = type
        self.amountCents = amountCents
        self.currencyCode = currencyCode
        self.categoryId = categoryId
        self.accountId = accountId
        self.toAccountId = toAccountId
        self.occurredAtEpochMs = occurredAtEpochMs
        self.note = note
        self.createdAtEpochMs = createdAtEpochMs
        self.updatedAtEpochMs = updatedAtEpochMs
        self.tagIds = tagIds
        self.attachmentPaths = attachmentPaths
        self.reimbursementStatus = reimbursementStatus
        self.reimbursedAtEpochMs = reimbursedAtEpochMs
        self.reimbursedAccountId = reimbursedAccountId
        self.relatedTransactionId = relatedTransactionId
        self.recurringRuleId = recurringRuleId
        self.installmentPlanId = installmentPlanId
        self.externalId = externalId
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int64.self, forKey: .id) ?? 0
        ledgerId = try c.decodeIfPresent(Int64.self, forKey: .ledgerId) ?? Transaction.defaultLedgerId
        type = try c.decode(TransactionType.self, forKey: .type)
        amountCents = try c.decode(Int64.self, forKey: .amountCents)
        currencyCode = try c.decodeIfPresent(String.self, forKey: .currencyCode) ?? "CNY"
        categoryId = try c.decodeIfPresent(Int64.self, forKey: .categoryId)
        accountId = try c.decode(Int64.self, forKey: .accountId)
        toAccountId = try c.decodeIfPresent(Int64.self, forKey: .toAccountId)
        occurredAtEpochMs = try c.decode(Int64.self, forKey: .occurredAtEpochMs)
        note = try c.decodeIfPresent(String.self, forKey: .note) ?? ""
        createdAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .createdAtEpochMs) ?? 0
        updatedAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .updatedAtEpochMs) ?? 0
        tagIds = try c.decodeIfPresent([Int64].self, forKey: .tagIds) ?? []
        attachmentPaths = try c.decodeIfPresent([String].self, forKey: .attachmentPaths) ?? []
        reimbursementStatus = try c.decodeIfPresent(ReimbursementStatus.self, forKey: .reimbursementStatus) ?? .none
        reimbursedAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .reimbursedAtEpochMs)
        reimbursedAccountId = try c.decodeIfPresent(Int64.self, forKey: .reimbursedAccountId)
        relatedTransactionId = try c.decodeIfPresent(Int64.self, forKey: .relatedTransactionId)
        recurringRuleId = try c.decodeIfPresent(Int64.self, forKey: .recurringRuleId)
        installmentPlanId = try c.decodeIfPresent(Int64.self, forKey: .installmentPlanId)
        externalId = try c.decodeIfPresent(String.self, forKey: .externalId)
    }
}

public struct Budget: Codable, Identifiable, Equatable, Hashable, Sendable {
    public var id: Int64
    public var ledgerId: Int64
    public var yearMonth: String
    public var categoryId: Int64?
    public var limitCents: Int64
    public var updatedAtEpochMs: Int64

    public init(
        id: Int64 = 0,
        ledgerId: Int64 = Transaction.defaultLedgerId,
        yearMonth: String,
        categoryId: Int64? = nil,
        limitCents: Int64,
        updatedAtEpochMs: Int64 = 0
    ) {
        self.id = id
        self.ledgerId = ledgerId
        self.yearMonth = yearMonth
        self.categoryId = categoryId
        self.limitCents = limitCents
        self.updatedAtEpochMs = updatedAtEpochMs
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int64.self, forKey: .id) ?? 0
        ledgerId = try c.decodeIfPresent(Int64.self, forKey: .ledgerId) ?? Transaction.defaultLedgerId
        yearMonth = try c.decode(String.self, forKey: .yearMonth)
        categoryId = try c.decodeIfPresent(Int64.self, forKey: .categoryId)
        limitCents = try c.decode(Int64.self, forKey: .limitCents)
        updatedAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .updatedAtEpochMs) ?? 0
    }
}

public struct RecurringRule: Codable, Identifiable, Equatable, Hashable, Sendable {
    public var id: Int64
    public var ledgerId: Int64
    public var name: String
    public var type: TransactionType
    public var amountCents: Int64
    public var categoryId: Int64?
    public var accountId: Int64
    public var toAccountId: Int64?
    public var note: String
    public var tagIds: [Int64]
    public var frequency: RecurrenceFrequency
    public var interval: Int
    public var dayOfMonth: Int?
    public var dayOfWeek: Int?
    public var startDateIso: String
    public var endDateIso: String?
    public var nextRunDateIso: String
    public var lastRunDateIso: String?
    public var isEnabled: Bool
    public var createdAtEpochMs: Int64
    public var updatedAtEpochMs: Int64

    public init(
        id: Int64 = 0,
        ledgerId: Int64 = Transaction.defaultLedgerId,
        name: String,
        type: TransactionType,
        amountCents: Int64,
        categoryId: Int64? = nil,
        accountId: Int64,
        toAccountId: Int64? = nil,
        note: String = "",
        tagIds: [Int64] = [],
        frequency: RecurrenceFrequency = .monthly,
        interval: Int = 1,
        dayOfMonth: Int? = nil,
        dayOfWeek: Int? = nil,
        startDateIso: String,
        endDateIso: String? = nil,
        nextRunDateIso: String,
        lastRunDateIso: String? = nil,
        isEnabled: Bool = true,
        createdAtEpochMs: Int64 = 0,
        updatedAtEpochMs: Int64 = 0
    ) {
        self.id = id
        self.ledgerId = ledgerId
        self.name = name
        self.type = type
        self.amountCents = amountCents
        self.categoryId = categoryId
        self.accountId = accountId
        self.toAccountId = toAccountId
        self.note = note
        self.tagIds = tagIds
        self.frequency = frequency
        self.interval = interval
        self.dayOfMonth = dayOfMonth
        self.dayOfWeek = dayOfWeek
        self.startDateIso = startDateIso
        self.endDateIso = endDateIso
        self.nextRunDateIso = nextRunDateIso
        self.lastRunDateIso = lastRunDateIso
        self.isEnabled = isEnabled
        self.createdAtEpochMs = createdAtEpochMs
        self.updatedAtEpochMs = updatedAtEpochMs
    }
}

public struct InstallmentPlan: Codable, Identifiable, Equatable, Hashable, Sendable {
    public var id: Int64
    public var ledgerId: Int64
    public var name: String
    public var accountId: Int64
    public var categoryId: Int64
    public var totalPrincipalCents: Int64
    public var totalPeriods: Int
    public var completedPeriods: Int
    public var feePerPeriodCents: Int64
    public var startDateIso: String
    public var nextDueDateIso: String
    public var autoPost: Bool
    public var status: InstallmentStatus
    public var note: String
    public var createdAtEpochMs: Int64
    public var updatedAtEpochMs: Int64

    public init(
        id: Int64 = 0,
        ledgerId: Int64 = Transaction.defaultLedgerId,
        name: String,
        accountId: Int64,
        categoryId: Int64,
        totalPrincipalCents: Int64,
        totalPeriods: Int,
        completedPeriods: Int = 0,
        feePerPeriodCents: Int64 = 0,
        startDateIso: String,
        nextDueDateIso: String,
        autoPost: Bool = true,
        status: InstallmentStatus = .active,
        note: String = "",
        createdAtEpochMs: Int64 = 0,
        updatedAtEpochMs: Int64 = 0
    ) {
        self.id = id
        self.ledgerId = ledgerId
        self.name = name
        self.accountId = accountId
        self.categoryId = categoryId
        self.totalPrincipalCents = totalPrincipalCents
        self.totalPeriods = totalPeriods
        self.completedPeriods = completedPeriods
        self.feePerPeriodCents = feePerPeriodCents
        self.startDateIso = startDateIso
        self.nextDueDateIso = nextDueDateIso
        self.autoPost = autoPost
        self.status = status
        self.note = note
        self.createdAtEpochMs = createdAtEpochMs
        self.updatedAtEpochMs = updatedAtEpochMs
    }
}

// MARK: - Derived View / Analytics Models

public struct YearMonthKey: Equatable, Hashable, Comparable, Sendable {
    public let year: Int
    public let month: Int // 1...12

    public init(year: Int, month: Int) {
        self.year = year
        self.month = min(max(month, 1), 12)
    }

    public init?(isoString: String) {
        let parts = isoString.split(separator: "-")
        guard parts.count == 2,
              let y = Int(parts[0]),
              let m = Int(parts[1]),
              (1...12).contains(m) else {
            return nil
        }
        self.year = y
        self.month = m
    }

    public static func from(date: Date, calendar: Calendar = .current) -> YearMonthKey {
        let comps = calendar.dateComponents([.year, .month], from: date)
        return YearMonthKey(year: comps.year ?? 2026, month: comps.month ?? 1)
    }

    public var isoString: String {
        String(format: "%04d-%02d", year, month)
    }

    public var displayTitle: String {
        "\(year)年\(month)月"
    }

    public func addingMonths(_ offset: Int) -> YearMonthKey {
        let total = year * 12 + (month - 1) + offset
        let newYear = total >= 0 ? total / 12 : (total - 11) / 12
        let newMonth = ((total % 12) + 12) % 12 + 1
        return YearMonthKey(year: newYear, month: newMonth)
    }

    public func daysInMonth(calendar: Calendar = .current) -> Int {
        var comps = DateComponents()
        comps.year = year
        comps.month = month
        comps.day = 1
        guard let date = calendar.date(from: comps),
              let range = calendar.range(of: .day, in: .month, for: date) else {
            return 30
        }
        return range.count
    }

    public func date(day: Int, calendar: Calendar = .current) -> Date {
        let clampedDay = min(max(day, 1), daysInMonth(calendar: calendar))
        var comps = DateComponents()
        comps.year = year
        comps.month = month
        comps.day = clampedDay
        return calendar.date(from: comps) ?? Date()
    }

    public static func < (lhs: YearMonthKey, rhs: YearMonthKey) -> Bool {
        if lhs.year != rhs.year { return lhs.year < rhs.year }
        return lhs.month < rhs.month
    }
}

public struct BudgetPeriod: Equatable, Hashable, Sendable {
    public let periodKey: String
    public let startDate: Date
    public let endDateInclusive: Date
    public let startDaySetting: Int

    public var isCustomCycle: Bool { startDaySetting != 1 }

    public init(periodKey: String, startDate: Date, endDateInclusive: Date, startDaySetting: Int) {
        self.periodKey = periodKey
        self.startDate = startDate
        self.endDateInclusive = endDateInclusive
        self.startDaySetting = startDaySetting
    }
}

public struct TransactionDetail: Identifiable, Equatable, Sendable {
    public var id: Int64 { transaction.id }
    public let transaction: Transaction
    public let category: Category?
    public let parentCategory: Category?
    public let account: Account?
    public let toAccount: Account?
    public let tags: [Tag]
    public let refundedCents: Int64
    public let relatedOriginalTransaction: Transaction?

    public var categoryDisplayName: String {
        if let parent = parentCategory, let cat = category {
            return "\(parent.name) · \(cat.name)"
        }
        if let cat = category {
            return cat.name
        }
        if transaction.type == .transfer {
            return "转账"
        }
        return "未分类"
    }

    public var netExpenseCents: Int64 {
        if transaction.type == .expense {
            return max(transaction.amountCents - refundedCents, 0)
        }
        return transaction.amountCents
    }
}

public struct DayTransactionGroup: Identifiable, Equatable, Sendable {
    public var id: Date { date }
    public let date: Date
    public let totalExpenseCents: Int64
    public let totalIncomeCents: Int64
    public let items: [TransactionDetail]
}

public struct DailySummary: Identifiable, Equatable, Sendable {
    public var id: Date { date }
    public let date: Date
    public let expenseCents: Int64
    public let incomeCents: Int64
    public let count: Int
}

public struct LedgerSummary: Equatable, Sendable {
    public let totalExpenseCents: Int64
    public let totalIncomeCents: Int64
    public let balanceCents: Int64
    public let transactionCount: Int
    public let totalRefundOffsetCents: Int64
}

public struct NetWorthSummary: Equatable, Sendable {
    public let totalAssetsCents: Int64
    public let totalLiabilitiesCents: Int64
    public let netWorthCents: Int64
}

public struct BudgetProgress: Identifiable, Equatable, Sendable {
    public var id: String { "\(budget.yearMonth)-\(budget.categoryId ?? -1)" }
    public let budget: Budget
    public let category: Category?
    public let spentCents: Int64
    public let remainingCents: Int64
    public let usageRatio: Double
    public let alertLevel: BudgetAlertLevel
    public let isInherited: Bool
    public let sourceYearMonth: String
    public let inheritedFallbackLimitCents: Int64?
}

public struct CategoryStat: Identifiable, Equatable, Sendable {
    public var id: Int64 { categoryId ?? -1 }
    public let categoryId: Int64?
    public let categoryName: String
    public let iconKey: String
    public let colorHex: String
    public let amountCents: Int64
    public let percentage: Double
    public let count: Int
}

public struct TrendBucket: Identifiable, Equatable, Sendable {
    public var id: String { key }
    public let key: String
    public let label: String
    public let amountCents: Int64
}

public struct StatisticsReport: Equatable, Sendable {
    public let totalAmountCents: Int64
    public let transactionCount: Int
    public let averageCents: Int64
    public let categoryStats: [CategoryStat]
    public let trendBuckets: [TrendBucket]
}

public struct SearchFilter: Equatable, Sendable {
    public var query: String
    public var type: TransactionType?
    public var categoryId: Int64?
    public var accountId: Int64?
    public var tagId: Int64?
    public var reimbursementStatus: ReimbursementStatus?

    public init(
        query: String = "",
        type: TransactionType? = nil,
        categoryId: Int64? = nil,
        accountId: Int64? = nil,
        tagId: Int64? = nil,
        reimbursementStatus: ReimbursementStatus? = nil
    ) {
        self.query = query
        self.type = type
        self.categoryId = categoryId
        self.accountId = accountId
        self.tagId = tagId
        self.reimbursementStatus = reimbursementStatus
    }
}

// MARK: - Versioned Backup Snapshot (Schema v1/v2/v3)

public struct BackupSnapshot: Codable, Equatable, Sendable {
    public static let currentSchemaVersion: Int = 3

    public var schemaVersion: Int
    public var appName: String
    public var exportedAtEpochMs: Int64
    public var budgetStartDay: Int
    public var accounts: [Account]
    public var categories: [Category]
    public var budgets: [Budget]
    public var transactions: [Transaction]
    public var tags: [Tag]
    public var recurringRules: [RecurringRule]
    public var installmentPlans: [InstallmentPlan]
    public var ledgers: [Ledger]
    public var currencyRates: [CurrencyRate]

    public init(
        schemaVersion: Int = BackupSnapshot.currentSchemaVersion,
        appName: String = "Saifu",
        exportedAtEpochMs: Int64,
        budgetStartDay: Int = 1,
        accounts: [Account],
        categories: [Category],
        budgets: [Budget],
        transactions: [Transaction],
        tags: [Tag] = [],
        recurringRules: [RecurringRule] = [],
        installmentPlans: [InstallmentPlan] = [],
        ledgers: [Ledger] = [],
        currencyRates: [CurrencyRate] = []
    ) {
        self.schemaVersion = schemaVersion
        self.appName = appName
        self.exportedAtEpochMs = exportedAtEpochMs
        self.budgetStartDay = budgetStartDay
        self.accounts = accounts
        self.categories = categories
        self.budgets = budgets
        self.transactions = transactions
        self.tags = tags
        self.recurringRules = recurringRules
        self.installmentPlans = installmentPlans
        self.ledgers = ledgers
        self.currencyRates = currencyRates
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        schemaVersion = try c.decodeIfPresent(Int.self, forKey: .schemaVersion) ?? BackupSnapshot.currentSchemaVersion
        appName = try c.decodeIfPresent(String.self, forKey: .appName) ?? "Saifu"
        exportedAtEpochMs = try c.decode(Int64.self, forKey: .exportedAtEpochMs)
        budgetStartDay = try c.decodeIfPresent(Int.self, forKey: .budgetStartDay) ?? 1
        accounts = try c.decodeIfPresent([Account].self, forKey: .accounts) ?? []
        categories = try c.decodeIfPresent([Category].self, forKey: .categories) ?? []
        budgets = try c.decodeIfPresent([Budget].self, forKey: .budgets) ?? []
        transactions = try c.decodeIfPresent([Transaction].self, forKey: .transactions) ?? []
        tags = try c.decodeIfPresent([Tag].self, forKey: .tags) ?? []
        recurringRules = try c.decodeIfPresent([RecurringRule].self, forKey: .recurringRules) ?? []
        installmentPlans = try c.decodeIfPresent([InstallmentPlan].self, forKey: .installmentPlans) ?? []
        ledgers = try c.decodeIfPresent([Ledger].self, forKey: .ledgers) ?? []
        currencyRates = try c.decodeIfPresent([CurrencyRate].self, forKey: .currencyRates) ?? []
    }
}
