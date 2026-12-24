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

public enum AppLanguage: String, Codable, CaseIterable, Sendable, Hashable, Identifiable {
    case system = "SYSTEM"
    case zhCN = "ZH_CN"
    case en = "EN"
    case ja = "JA"

    public var id: String { rawValue }

    public var localeCode: String {
        switch self {
        case .system: return "system"
        case .zhCN: return "zh-Hans"
        case .en: return "en"
        case .ja: return "ja"
        }
    }

    public var displayName: String {
        switch self {
        case .system: return "跟随系统"
        case .zhCN: return "简体中文"
        case .en: return "English"
        case .ja: return "日本語"
        }
    }
}

public enum SavingsGoalStatus: String, Codable, CaseIterable, Sendable, Hashable {
    case active = "ACTIVE"
    case completed = "COMPLETED"
    case archived = "ARCHIVED"
}

public enum SplitMethod: String, Codable, CaseIterable, Sendable, Hashable {
    case equal = "EQUAL"
    case percentage = "PERCENTAGE"
    case exact = "EXACT"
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
    // Phase 5: Shared ledger metadata (defaulted for v1-v4 compatibility)
    public var isShared: Bool
    public var sharedRoomCode: String?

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
        updatedAtEpochMs: Int64 = 0,
        isShared: Bool = false,
        sharedRoomCode: String? = nil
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
        self.isShared = isShared
        self.sharedRoomCode = sharedRoomCode
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int64.self, forKey: .id) ?? 0
        name = try c.decode(String.self, forKey: .name)
        iconKey = try c.decodeIfPresent(String.self, forKey: .iconKey) ?? "wallet"
        colorHex = try c.decodeIfPresent(String.self, forKey: .colorHex) ?? "#0F766E"
        baseCurrencyCode = try c.decodeIfPresent(String.self, forKey: .baseCurrencyCode) ?? "CNY"
        isDefault = try c.decodeIfPresent(Bool.self, forKey: .isDefault) ?? false
        isArchived = try c.decodeIfPresent(Bool.self, forKey: .isArchived) ?? false
        sortOrder = try c.decodeIfPresent(Int.self, forKey: .sortOrder) ?? 0
        createdAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .createdAtEpochMs) ?? 0
        updatedAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .updatedAtEpochMs) ?? 0
        isShared = try c.decodeIfPresent(Bool.self, forKey: .isShared) ?? false
        sharedRoomCode = try c.decodeIfPresent(String.self, forKey: .sharedRoomCode)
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

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        currencyCode = try c.decode(String.self, forKey: .currencyCode)
        displayName = try c.decode(String.self, forKey: .displayName)
        symbol = try c.decode(String.self, forKey: .symbol)
        rateToCny = try c.decode(Double.self, forKey: .rateToCny)
        updatedAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .updatedAtEpochMs) ?? 0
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
    public var updatedAtEpochMs: Int64

    public init(
        id: Int64 = 0,
        name: String,
        type: CategoryType,
        iconKey: String,
        colorHex: String,
        parentId: Int64? = nil,
        isSystem: Bool = false,
        isArchived: Bool = false,
        sortOrder: Int = 0,
        updatedAtEpochMs: Int64 = 0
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
        self.updatedAtEpochMs = updatedAtEpochMs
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
        updatedAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .updatedAtEpochMs) ?? 0
    }
}

public struct Tag: Codable, Identifiable, Equatable, Hashable, Sendable {
    public var id: Int64
    public var name: String
    public var colorHex: String
    public var isArchived: Bool
    public var sortOrder: Int
    public var updatedAtEpochMs: Int64

    public init(
        id: Int64 = 0,
        name: String,
        colorHex: String = "#0F766E",
        isArchived: Bool = false,
        sortOrder: Int = 0,
        updatedAtEpochMs: Int64 = 0
    ) {
        self.id = id
        self.name = name
        self.colorHex = colorHex
        self.isArchived = isArchived
        self.sortOrder = sortOrder
        self.updatedAtEpochMs = updatedAtEpochMs
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int64.self, forKey: .id) ?? 0
        name = try c.decode(String.self, forKey: .name)
        colorHex = try c.decodeIfPresent(String.self, forKey: .colorHex) ?? "#0F766E"
        isArchived = try c.decodeIfPresent(Bool.self, forKey: .isArchived) ?? false
        sortOrder = try c.decodeIfPresent(Int.self, forKey: .sortOrder) ?? 0
        updatedAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .updatedAtEpochMs) ?? 0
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
    // Phase 5 fields (shared ledger payer & member expense splitting)
    public var paidByMemberId: Int64?
    public var splitMethod: SplitMethod?
    public var splits: [TransactionSplit]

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
        externalId: String? = nil,
        paidByMemberId: Int64? = nil,
        splitMethod: SplitMethod? = nil,
        splits: [TransactionSplit] = []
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
        self.paidByMemberId = paidByMemberId
        self.splitMethod = splitMethod
        self.splits = splits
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
        paidByMemberId = try c.decodeIfPresent(Int64.self, forKey: .paidByMemberId)
        splitMethod = try c.decodeIfPresent(SplitMethod.self, forKey: .splitMethod)
        splits = try c.decodeIfPresent([TransactionSplit].self, forKey: .splits) ?? []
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

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int64.self, forKey: .id) ?? 0
        ledgerId = try c.decodeIfPresent(Int64.self, forKey: .ledgerId) ?? Transaction.defaultLedgerId
        name = try c.decode(String.self, forKey: .name)
        type = try c.decode(TransactionType.self, forKey: .type)
        amountCents = try c.decode(Int64.self, forKey: .amountCents)
        categoryId = try c.decodeIfPresent(Int64.self, forKey: .categoryId)
        accountId = try c.decode(Int64.self, forKey: .accountId)
        toAccountId = try c.decodeIfPresent(Int64.self, forKey: .toAccountId)
        note = try c.decodeIfPresent(String.self, forKey: .note) ?? ""
        tagIds = try c.decodeIfPresent([Int64].self, forKey: .tagIds) ?? []
        frequency = try c.decodeIfPresent(RecurrenceFrequency.self, forKey: .frequency) ?? .monthly
        interval = try c.decodeIfPresent(Int.self, forKey: .interval) ?? 1
        dayOfMonth = try c.decodeIfPresent(Int.self, forKey: .dayOfMonth)
        dayOfWeek = try c.decodeIfPresent(Int.self, forKey: .dayOfWeek)
        startDateIso = try c.decode(String.self, forKey: .startDateIso)
        endDateIso = try c.decodeIfPresent(String.self, forKey: .endDateIso)
        nextRunDateIso = try c.decode(String.self, forKey: .nextRunDateIso)
        lastRunDateIso = try c.decodeIfPresent(String.self, forKey: .lastRunDateIso)
        isEnabled = try c.decodeIfPresent(Bool.self, forKey: .isEnabled) ?? true
        createdAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .createdAtEpochMs) ?? 0
        updatedAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .updatedAtEpochMs) ?? 0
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

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int64.self, forKey: .id) ?? 0
        ledgerId = try c.decodeIfPresent(Int64.self, forKey: .ledgerId) ?? Transaction.defaultLedgerId
        name = try c.decode(String.self, forKey: .name)
        accountId = try c.decode(Int64.self, forKey: .accountId)
        categoryId = try c.decode(Int64.self, forKey: .categoryId)
        totalPrincipalCents = try c.decode(Int64.self, forKey: .totalPrincipalCents)
        totalPeriods = try c.decode(Int.self, forKey: .totalPeriods)
        completedPeriods = try c.decodeIfPresent(Int.self, forKey: .completedPeriods) ?? 0
        feePerPeriodCents = try c.decodeIfPresent(Int64.self, forKey: .feePerPeriodCents) ?? 0
        startDateIso = try c.decode(String.self, forKey: .startDateIso)
        nextDueDateIso = try c.decode(String.self, forKey: .nextDueDateIso)
        autoPost = try c.decodeIfPresent(Bool.self, forKey: .autoPost) ?? true
        status = try c.decodeIfPresent(InstallmentStatus.self, forKey: .status) ?? .active
        note = try c.decodeIfPresent(String.self, forKey: .note) ?? ""
        createdAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .createdAtEpochMs) ?? 0
        updatedAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .updatedAtEpochMs) ?? 0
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

public struct CreditCardStatus: Identifiable, Equatable, Sendable {
    public var id: Int64 { account.id }
    public let account: Account
    public let usedCreditCents: Int64
    public let availableCreditCents: Int64?
    public let utilizationRatio: Double?
    public let nextBillingDate: CalendarDate?
    public let nextRepaymentDate: CalendarDate?
    public let daysUntilRepayment: Int?
    public let interestFreeDaysToday: Int?
    public let shouldRemindToday: Bool
}

public struct InstallmentSummary: Equatable, Sendable {
    public let activePlanCount: Int
    public let remainingPrincipalCents: Int64
    public let remainingTotalWithFeesCents: Int64
    public let nextPeriodTotalCents: Int64
}

public struct ReimbursementSummary: Equatable, Sendable {
    public let pendingCount: Int
    public let pendingTotalCents: Int64
    public let reimbursedCount: Int
    public let reimbursedTotalCents: Int64
}

/// Timezone-independent calendar date (`YYYY-MM-DD`) equivalent to Java `LocalDate`.
public struct CalendarDate: Equatable, Hashable, Comparable, Sendable, Codable {
    public let year: Int
    public let month: Int // 1...12
    public let day: Int   // 1...31

    public init(year: Int, month: Int, day: Int) {
        self.year = year
        self.month = min(max(month, 1), 12)
        let maxDay = YearMonthKey(year: year, month: self.month).daysInMonth(calendar: Self.gregorianUtc)
        self.day = min(max(day, 1), maxDay)
    }

    public init?(isoString: String) {
        let parts = isoString.trimmingCharacters(in: .whitespacesAndNewlines).split(separator: "-")
        guard parts.count == 3,
              let y = Int(parts[0]),
              let m = Int(parts[1]),
              let d = Int(parts[2]),
              (1...12).contains(m) else { return nil }
        let maxDay = YearMonthKey(year: y, month: m).daysInMonth(calendar: Self.gregorianUtc)
        guard (1...maxDay).contains(d) else { return nil }
        self.year = y
        self.month = m
        self.day = d
    }

    public static var gregorianUtc: Calendar {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(secondsFromGMT: 0)!
        return cal
    }

    public static func today(calendar: Calendar = .current) -> CalendarDate {
        from(date: Date(), calendar: calendar)
    }

    public static func from(date: Date, calendar: Calendar = .current) -> CalendarDate {
        let c = calendar.dateComponents([.year, .month, .day], from: date)
        return CalendarDate(year: c.year ?? 2026, month: c.month ?? 1, day: c.day ?? 1)
    }

    public var isoString: String {
        String(format: "%04d-%02d-%02d", year, month, day)
    }

    public var yearMonth: YearMonthKey {
        YearMonthKey(year: year, month: month)
    }

    /// ISO weekday: 1 = Monday ... 7 = Sunday
    public var isoWeekday: Int {
        let d = toDate(calendar: Self.gregorianUtc)
        let wd = Self.gregorianUtc.component(.weekday, from: d) // 1 = Sun, 2 = Mon, ..., 7 = Sat
        return wd == 1 ? 7 : wd - 1
    }

    public func toDate(calendar: Calendar = .current, hour: Int = 9) -> Date {
        var c = DateComponents()
        c.year = year
        c.month = month
        c.day = day
        c.hour = hour
        c.minute = 0
        c.second = 0
        return calendar.date(from: c) ?? Date()
    }

    public func addingDays(_ days: Int) -> CalendarDate {
        let d = toDate(calendar: Self.gregorianUtc, hour: 12)
        let shifted = Self.gregorianUtc.date(byAdding: .day, value: days, to: d) ?? d
        return CalendarDate.from(date: shifted, calendar: Self.gregorianUtc)
    }

    public func addingMonthsClamped(_ months: Int, anchorDay: Int? = nil) -> CalendarDate {
        let targetYm = yearMonth.addingMonths(months)
        let maxDay = targetYm.daysInMonth(calendar: Self.gregorianUtc)
        let desired = min(max(anchorDay ?? day, 1), maxDay)
        return CalendarDate(year: targetYm.year, month: targetYm.month, day: desired)
    }

    public func daysUntil(_ other: CalendarDate) -> Int {
        let d1 = toDate(calendar: Self.gregorianUtc, hour: 12)
        let d2 = other.toDate(calendar: Self.gregorianUtc, hour: 12)
        return Self.gregorianUtc.dateComponents([.day], from: d1, to: d2).day ?? 0
    }

    public static func < (lhs: CalendarDate, rhs: CalendarDate) -> Bool {
        if lhs.year != rhs.year { return lhs.year < rhs.year }
        if lhs.month != rhs.month { return lhs.month < rhs.month }
        return lhs.day < rhs.day
    }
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

// MARK: - Phase 3 Models (Bill Import, WebDAV Sync, Widget Snapshot)

public enum BillImportSource: String, Codable, Sendable, Hashable {
    case wechat = "WECHAT"
    case alipay = "ALIPAY"
    case appleCard = "APPLE_CARD"
    case bankCsv = "BANK_CSV"
    case bankPdf = "BANK_PDF"
    case customCsv = "CUSTOM_CSV"
    case unknown = "UNKNOWN"

    public var displayName: String {
        switch self {
        case .wechat: return "微信支付"
        case .alipay: return "支付宝"
        case .appleCard: return "Apple Card"
        case .bankCsv: return "银行流水 CSV"
        case .bankPdf: return "银行账单 PDF"
        case .customCsv: return "自定义 CSV 模板"
        case .unknown: return "未知来源"
        }
    }
}

public struct ImportedBillItem: Identifiable, Equatable, Hashable, Sendable {
    public var id: String { externalId }
    public let externalId: String
    public let source: BillImportSource
    public let occurredAtEpochMs: Int64
    public let type: TransactionType
    public let amountCents: Int64
    public let counterparty: String
    public let description: String
    public let paymentMethod: String
    public let suggestedCategoryId: Int64?
    public let suggestedCategoryName: String
    public let note: String
    public let isDuplicate: Bool
    public let currencyCode: String

    public init(
        externalId: String,
        source: BillImportSource,
        occurredAtEpochMs: Int64,
        type: TransactionType,
        amountCents: Int64,
        counterparty: String,
        description: String,
        paymentMethod: String,
        suggestedCategoryId: Int64?,
        suggestedCategoryName: String,
        note: String,
        isDuplicate: Bool,
        currencyCode: String = "CNY"
    ) {
        self.externalId = externalId
        self.source = source
        self.occurredAtEpochMs = occurredAtEpochMs
        self.type = type
        self.amountCents = amountCents
        self.counterparty = counterparty
        self.description = description
        self.paymentMethod = paymentMethod
        self.suggestedCategoryId = suggestedCategoryId
        self.suggestedCategoryName = suggestedCategoryName
        self.note = note
        self.isDuplicate = isDuplicate
        self.currencyCode = currencyCode
    }
}

public struct BillParseResult: Equatable, Sendable {
    public let source: BillImportSource
    public let items: [ImportedBillItem]
    public let skippedCount: Int
    public let duplicateCount: Int
    public let errorMessage: String?

    public init(
        source: BillImportSource,
        items: [ImportedBillItem],
        skippedCount: Int,
        duplicateCount: Int,
        errorMessage: String? = nil
    ) {
        self.source = source
        self.items = items
        self.skippedCount = skippedCount
        self.duplicateCount = duplicateCount
        self.errorMessage = errorMessage
    }
}

public struct CustomCsvMappingTemplate: Codable, Identifiable, Equatable, Hashable, Sendable {
    public var id: String
    public var name: String
    public var headerRowIndex: Int
    public var dateColumnIndex: Int
    public var amountColumnIndex: Int
    public var directionColumnIndex: Int?
    public var incomeAmountColumnIndex: Int?
    public var counterpartyColumnIndex: Int?
    public var descriptionColumnIndex: Int?
    public var categoryColumnIndex: Int?
    public var noteColumnIndex: Int?
    public var currencyColumnIndex: Int?
    public var defaultCurrencyCode: String
    public var expenseKeywords: [String]
    public var incomeKeywords: [String]
    public var positiveAmountIsExpense: Bool

    public init(
        id: String = UUID().uuidString,
        name: String,
        headerRowIndex: Int = 0,
        dateColumnIndex: Int,
        amountColumnIndex: Int,
        directionColumnIndex: Int? = nil,
        incomeAmountColumnIndex: Int? = nil,
        counterpartyColumnIndex: Int? = nil,
        descriptionColumnIndex: Int? = nil,
        categoryColumnIndex: Int? = nil,
        noteColumnIndex: Int? = nil,
        currencyColumnIndex: Int? = nil,
        defaultCurrencyCode: String = "CNY",
        expenseKeywords: [String] = ["支出", "消费", "借", "借方", "Purchase", "Debit", "转出", "扣款"],
        incomeKeywords: [String] = ["收入", "转入", "贷", "贷方", "Credit", "Refund", "存入", "工资", "利息"],
        positiveAmountIsExpense: Bool = false
    ) {
        self.id = id
        self.name = name
        self.headerRowIndex = headerRowIndex
        self.dateColumnIndex = dateColumnIndex
        self.amountColumnIndex = amountColumnIndex
        self.directionColumnIndex = directionColumnIndex
        self.incomeAmountColumnIndex = incomeAmountColumnIndex
        self.counterpartyColumnIndex = counterpartyColumnIndex
        self.descriptionColumnIndex = descriptionColumnIndex
        self.categoryColumnIndex = categoryColumnIndex
        self.noteColumnIndex = noteColumnIndex
        self.currencyColumnIndex = currencyColumnIndex
        self.defaultCurrencyCode = defaultCurrencyCode
        self.expenseKeywords = expenseKeywords
        self.incomeKeywords = incomeKeywords
        self.positiveAmountIsExpense = positiveAmountIsExpense
    }
}

public struct CsvTablePreview: Equatable, Sendable {
    public let headerRowIndex: Int
    public let headers: [String]
    public let sampleRows: [[String]]
    public let totalDataRows: Int

    public init(
        headerRowIndex: Int,
        headers: [String],
        sampleRows: [[String]],
        totalDataRows: Int
    ) {
        self.headerRowIndex = headerRowIndex
        self.headers = headers
        self.sampleRows = sampleRows
        self.totalDataRows = totalDataRows
    }
}

public enum ReportPeriodMode: String, Codable, CaseIterable, Sendable, Hashable {
    case monthly = "MONTHLY"
    case quarterly = "QUARTERLY"
    case yearly = "YEARLY"
    case custom = "CUSTOM"

    public var displayName: String {
        switch self {
        case .monthly: return "按月"
        case .quarterly: return "按季"
        case .yearly: return "按年"
        case .custom: return "自定义"
        }
    }
}

public struct HeatmapDayCell: Identifiable, Equatable, Hashable, Sendable {
    public var id: String { dateIso }
    public let dateIso: String
    public let month: Int
    public let dayOfMonth: Int
    public let dayOfWeek: Int // 1=Mon..7=Sun
    public let expenseCents: Int64
    public let incomeCents: Int64
    public let expenseLevel: Int // 0..4
    public let incomeLevel: Int // 0..4
    public let count: Int

    public init(
        dateIso: String,
        month: Int,
        dayOfMonth: Int,
        dayOfWeek: Int,
        expenseCents: Int64,
        incomeCents: Int64,
        expenseLevel: Int,
        incomeLevel: Int,
        count: Int
    ) {
        self.dateIso = dateIso
        self.month = month
        self.dayOfMonth = dayOfMonth
        self.dayOfWeek = dayOfWeek
        self.expenseCents = expenseCents
        self.incomeCents = incomeCents
        self.expenseLevel = expenseLevel
        self.incomeLevel = incomeLevel
        self.count = count
    }
}

public struct AnnualHeatmapData: Equatable, Sendable {
    public let year: Int
    public let cells: [HeatmapDayCell]
    public let maxDailyExpenseCents: Int64
    public let maxDailyIncomeCents: Int64
    public let totalExpenseCents: Int64
    public let totalIncomeCents: Int64
    public let activeDaysCount: Int

    public init(
        year: Int,
        cells: [HeatmapDayCell],
        maxDailyExpenseCents: Int64,
        maxDailyIncomeCents: Int64,
        totalExpenseCents: Int64,
        totalIncomeCents: Int64,
        activeDaysCount: Int
    ) {
        self.year = year
        self.cells = cells
        self.maxDailyExpenseCents = maxDailyExpenseCents
        self.maxDailyIncomeCents = maxDailyIncomeCents
        self.totalExpenseCents = totalExpenseCents
        self.totalIncomeCents = totalIncomeCents
        self.activeDaysCount = activeDaysCount
    }
}

public struct NetWorthPoint: Identifiable, Equatable, Hashable, Sendable {
    public var id: String { key }
    public let key: String
    public let label: String
    public let assetsCents: Int64
    public let liabilitiesCents: Int64
    public let netWorthCents: Int64

    public init(
        key: String,
        label: String,
        assetsCents: Int64,
        liabilitiesCents: Int64,
        netWorthCents: Int64
    ) {
        self.key = key
        self.label = label
        self.assetsCents = assetsCents
        self.liabilitiesCents = liabilitiesCents
        self.netWorthCents = netWorthCents
    }
}

public struct SankeyNode: Identifiable, Equatable, Hashable, Sendable {
    public let id: String
    public let label: String
    public let column: Int // 0=left inflow, 1=middle pool, 2=right outflow
    public let amountCents: Int64
    public let colorHex: String

    public init(id: String, label: String, column: Int, amountCents: Int64, colorHex: String) {
        self.id = id
        self.label = label
        self.column = column
        self.amountCents = amountCents
        self.colorHex = colorHex
    }
}

public struct SankeyLink: Identifiable, Equatable, Hashable, Sendable {
    public var id: String { "\(fromId)->\(toId)" }
    public let fromId: String
    public let toId: String
    public let amountCents: Int64
    public let colorHex: String

    public init(fromId: String, toId: String, amountCents: Int64, colorHex: String) {
        self.fromId = fromId
        self.toId = toId
        self.amountCents = amountCents
        self.colorHex = colorHex
    }
}

public struct CashFlowSankeyData: Equatable, Sendable {
    public let totalIncomeCents: Int64
    public let totalExpenseCents: Int64
    public let netSurplusCents: Int64
    public let nodes: [SankeyNode]
    public let links: [SankeyLink]

    public init(
        totalIncomeCents: Int64,
        totalExpenseCents: Int64,
        netSurplusCents: Int64,
        nodes: [SankeyNode],
        links: [SankeyLink]
    ) {
        self.totalIncomeCents = totalIncomeCents
        self.totalExpenseCents = totalExpenseCents
        self.netSurplusCents = netSurplusCents
        self.nodes = nodes
        self.links = links
    }
}

public struct WebDavConfig: Codable, Equatable, Sendable {
    public var serverUrl: String
    public var username: String
    public var password: String
    public var remoteFolder: String
    public var lastSyncEpochMs: Int64?
    public var syncAttachments: Bool
    // Phase 5: End-to-End Encryption (E2EE)
    public var e2eeEnabled: Bool
    public var e2eePassphrase: String

    public var isConfigured: Bool {
        !serverUrl.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            && !username.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            && !password.isEmpty
    }

    public var isE2eeReady: Bool {
        e2eeEnabled && e2eePassphrase.count >= 6
    }

    public init(
        serverUrl: String = "",
        username: String = "",
        password: String = "",
        remoteFolder: String = "/Saifu",
        lastSyncEpochMs: Int64? = nil,
        syncAttachments: Bool = true,
        e2eeEnabled: Bool = false,
        e2eePassphrase: String = ""
    ) {
        self.serverUrl = serverUrl
        self.username = username
        self.password = password
        self.remoteFolder = remoteFolder
        self.lastSyncEpochMs = lastSyncEpochMs
        self.syncAttachments = syncAttachments
        self.e2eeEnabled = e2eeEnabled
        self.e2eePassphrase = e2eePassphrase
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        serverUrl = try c.decodeIfPresent(String.self, forKey: .serverUrl) ?? ""
        username = try c.decodeIfPresent(String.self, forKey: .username) ?? ""
        password = try c.decodeIfPresent(String.self, forKey: .password) ?? ""
        remoteFolder = try c.decodeIfPresent(String.self, forKey: .remoteFolder) ?? "/Saifu"
        lastSyncEpochMs = try c.decodeIfPresent(Int64.self, forKey: .lastSyncEpochMs)
        syncAttachments = try c.decodeIfPresent(Bool.self, forKey: .syncAttachments) ?? true
        e2eeEnabled = try c.decodeIfPresent(Bool.self, forKey: .e2eeEnabled) ?? false
        e2eePassphrase = try c.decodeIfPresent(String.self, forKey: .e2eePassphrase) ?? ""
    }
}

public struct WidgetLedgerSnapshot: Codable, Equatable, Sendable {
    public var ledgerName: String
    public var baseCurrencyCode: String
    public var currencySymbol: String
    public var monthTitle: String
    public var monthlyExpenseCents: Int64
    public var monthlyIncomeCents: Int64
    public var monthlyBalanceCents: Int64
    public var pendingReimbursementCount: Int
    public var updatedAtEpochMs: Int64

    public init(
        ledgerName: String = "日常账本",
        baseCurrencyCode: String = "CNY",
        currencySymbol: String = "¥",
        monthTitle: String = "",
        monthlyExpenseCents: Int64 = 0,
        monthlyIncomeCents: Int64 = 0,
        monthlyBalanceCents: Int64 = 0,
        pendingReimbursementCount: Int = 0,
        updatedAtEpochMs: Int64 = 0
    ) {
        self.ledgerName = ledgerName
        self.baseCurrencyCode = baseCurrencyCode
        self.currencySymbol = currencySymbol
        self.monthTitle = monthTitle
        self.monthlyExpenseCents = monthlyExpenseCents
        self.monthlyIncomeCents = monthlyIncomeCents
        self.monthlyBalanceCents = monthlyBalanceCents
        self.pendingReimbursementCount = pendingReimbursementCount
        self.updatedAtEpochMs = updatedAtEpochMs
    }
}

// MARK: - Phase 4 Models (Incremental Merge, Tombstones, Attachment Sync, Quick Capture)

public enum SyncEntityType: String, Codable, CaseIterable, Sendable, Hashable {
    case ledger = "LEDGER"
    case account = "ACCOUNT"
    case category = "CATEGORY"
    case tag = "TAG"
    case transaction = "TRANSACTION"
    case budget = "BUDGET"
    case recurringRule = "RECURRING_RULE"
    case installmentPlan = "INSTALLMENT_PLAN"
    case currencyRate = "CURRENCY_RATE"
    case savingsGoal = "SAVINGS_GOAL"
    case savingsContribution = "SAVINGS_CONTRIBUTION"
    case ledgerMember = "LEDGER_MEMBER"
}

public struct SyncTombstone: Codable, Equatable, Hashable, Sendable {
    public var entityType: SyncEntityType
    public var entityKey: String
    public var deletedAtEpochMs: Int64
    public var ledgerId: Int64?

    public init(
        entityType: SyncEntityType,
        entityKey: String,
        deletedAtEpochMs: Int64,
        ledgerId: Int64? = nil
    ) {
        self.entityType = entityType
        self.entityKey = entityKey
        self.deletedAtEpochMs = deletedAtEpochMs
        self.ledgerId = ledgerId
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        entityType = try c.decode(SyncEntityType.self, forKey: .entityType)
        entityKey = try c.decode(String.self, forKey: .entityKey)
        deletedAtEpochMs = try c.decode(Int64.self, forKey: .deletedAtEpochMs)
        ledgerId = try c.decodeIfPresent(Int64.self, forKey: .ledgerId)
    }
}

public struct AttachmentManifestItem: Codable, Equatable, Hashable, Sendable {
    public var sha256: String
    public var fileName: String
    public var sizeBytes: Int64
    public var updatedAtEpochMs: Int64

    public init(
        sha256: String,
        fileName: String,
        sizeBytes: Int64 = 0,
        updatedAtEpochMs: Int64 = 0
    ) {
        self.sha256 = sha256
        self.fileName = fileName
        self.sizeBytes = sizeBytes
        self.updatedAtEpochMs = updatedAtEpochMs
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        sha256 = try c.decode(String.self, forKey: .sha256)
        fileName = try c.decode(String.self, forKey: .fileName)
        sizeBytes = try c.decodeIfPresent(Int64.self, forKey: .sizeBytes) ?? 0
        updatedAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .updatedAtEpochMs) ?? 0
    }
}

public struct SnapshotMergeSummary: Equatable, Sendable {
    public let addedFromRemoteCount: Int
    public let updatedFromRemoteCount: Int
    public let deletedByTombstoneCount: Int
    public let collisionReassignedCount: Int
    public let requiredUploadAttachmentHashes: Set<String>
    public let requiredDownloadAttachmentHashes: Set<String>

    public init(
        addedFromRemoteCount: Int = 0,
        updatedFromRemoteCount: Int = 0,
        deletedByTombstoneCount: Int = 0,
        collisionReassignedCount: Int = 0,
        requiredUploadAttachmentHashes: Set<String> = [],
        requiredDownloadAttachmentHashes: Set<String> = []
    ) {
        self.addedFromRemoteCount = addedFromRemoteCount
        self.updatedFromRemoteCount = updatedFromRemoteCount
        self.deletedByTombstoneCount = deletedByTombstoneCount
        self.collisionReassignedCount = collisionReassignedCount
        self.requiredUploadAttachmentHashes = requiredUploadAttachmentHashes
        self.requiredDownloadAttachmentHashes = requiredDownloadAttachmentHashes
    }
}

public struct SnapshotMergeResult: Equatable, Sendable {
    public let mergedSnapshot: BackupSnapshot
    public let summary: SnapshotMergeSummary

    public init(mergedSnapshot: BackupSnapshot, summary: SnapshotMergeSummary) {
        self.mergedSnapshot = mergedSnapshot
        self.summary = summary
    }
}

public enum QuickCaptureSource: String, Codable, Sendable, Hashable {
    case wechatNotification = "WECHAT_NOTIFICATION"
    case alipayNotification = "ALIPAY_NOTIFICATION"
    case shortcutIntent = "SHORTCUT_INTENT"
    case manualText = "MANUAL_TEXT"
    case voiceInput = "VOICE_INPUT"
    case ocrReceipt = "OCR_RECEIPT"
}

public struct QuickParsedTransaction: Equatable, Sendable {
    public let type: TransactionType
    public let amountCents: Int64
    public let suggestedCategoryId: Int64?
    public let suggestedCategoryName: String
    public let suggestedAccountId: Int64?
    public let suggestedAccountName: String
    public let note: String
    public let source: QuickCaptureSource
    public let sourceLabel: String
    public let dedupKey: String
    public let currencyCode: String
    public let suggestedToAccountId: Int64?
    public let suggestedToAccountName: String
    public let suggestedTagIds: [Int64]
    public let suggestedTagNames: [String]
    public let occurredAtEpochMs: Int64?
    public let installmentPeriods: Int?
    public let installmentFeePerPeriodCents: Int64
    public let merchant: String
    public let confidence: Double

    public init(
        type: TransactionType,
        amountCents: Int64,
        suggestedCategoryId: Int64?,
        suggestedCategoryName: String,
        suggestedAccountId: Int64?,
        suggestedAccountName: String,
        note: String,
        source: QuickCaptureSource,
        sourceLabel: String,
        dedupKey: String,
        currencyCode: String = "CNY",
        suggestedToAccountId: Int64? = nil,
        suggestedToAccountName: String = "",
        suggestedTagIds: [Int64] = [],
        suggestedTagNames: [String] = [],
        occurredAtEpochMs: Int64? = nil,
        installmentPeriods: Int? = nil,
        installmentFeePerPeriodCents: Int64 = 0,
        merchant: String = "",
        confidence: Double = 0.85
    ) {
        self.type = type
        self.amountCents = amountCents
        self.suggestedCategoryId = suggestedCategoryId
        self.suggestedCategoryName = suggestedCategoryName
        self.suggestedAccountId = suggestedAccountId
        self.suggestedAccountName = suggestedAccountName
        self.note = note
        self.source = source
        self.sourceLabel = sourceLabel
        self.dedupKey = dedupKey
        self.currencyCode = currencyCode
        self.suggestedToAccountId = suggestedToAccountId
        self.suggestedToAccountName = suggestedToAccountName
        self.suggestedTagIds = suggestedTagIds
        self.suggestedTagNames = suggestedTagNames
        self.occurredAtEpochMs = occurredAtEpochMs
        self.installmentPeriods = installmentPeriods
        self.installmentFeePerPeriodCents = installmentFeePerPeriodCents
        self.merchant = merchant
        self.confidence = confidence
    }
}

public struct ReceiptLineItem: Equatable, Sendable, Hashable, Identifiable {
    public var id: String { "\(name)-\(amountCents)" }
    public let name: String
    public let amountCents: Int64

    public init(name: String, amountCents: Int64) {
        self.name = name
        self.amountCents = amountCents
    }
}

public struct ReceiptOcrResult: Equatable, Sendable {
    public let parsed: QuickParsedTransaction
    public let merchant: String
    public let occurredAtEpochMs: Int64?
    public let rawText: String
    public let lineItems: [ReceiptLineItem]
    public let candidateAmountsCents: [Int64]
    public let confidence: Double

    public init(
        parsed: QuickParsedTransaction,
        merchant: String,
        occurredAtEpochMs: Int64?,
        rawText: String,
        lineItems: [ReceiptLineItem] = [],
        candidateAmountsCents: [Int64] = [],
        confidence: Double = 0.80
    ) {
        self.parsed = parsed
        self.merchant = merchant
        self.occurredAtEpochMs = occurredAtEpochMs
        self.rawText = rawText
        self.lineItems = lineItems
        self.candidateAmountsCents = candidateAmountsCents
        self.confidence = confidence
    }
}

// MARK: - Phase 5 Models (Savings Goals, Shared Ledgers, Online FX, E2EE Envelope)

public struct SavingsGoal: Codable, Identifiable, Equatable, Hashable, Sendable {
    public var id: Int64
    public var ledgerId: Int64
    public var name: String
    public var iconKey: String
    public var colorHex: String
    public var targetAmountCents: Int64
    public var savedAmountCents: Int64
    public var currencyCode: String
    public var linkedAccountId: Int64?
    public var targetDateIso: String?
    public var monthlyPlanCents: Int64
    public var status: SavingsGoalStatus
    public var note: String
    public var createdAtEpochMs: Int64
    public var updatedAtEpochMs: Int64

    public init(
        id: Int64 = 0,
        ledgerId: Int64 = Transaction.defaultLedgerId,
        name: String,
        iconKey: String = "savings",
        colorHex: String = "#0F766E",
        targetAmountCents: Int64,
        savedAmountCents: Int64 = 0,
        currencyCode: String = "CNY",
        linkedAccountId: Int64? = nil,
        targetDateIso: String? = nil,
        monthlyPlanCents: Int64 = 0,
        status: SavingsGoalStatus = .active,
        note: String = "",
        createdAtEpochMs: Int64 = 0,
        updatedAtEpochMs: Int64 = 0
    ) {
        self.id = id
        self.ledgerId = ledgerId
        self.name = name
        self.iconKey = iconKey
        self.colorHex = colorHex
        self.targetAmountCents = targetAmountCents
        self.savedAmountCents = savedAmountCents
        self.currencyCode = currencyCode
        self.linkedAccountId = linkedAccountId
        self.targetDateIso = targetDateIso
        self.monthlyPlanCents = monthlyPlanCents
        self.status = status
        self.note = note
        self.createdAtEpochMs = createdAtEpochMs
        self.updatedAtEpochMs = updatedAtEpochMs
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int64.self, forKey: .id) ?? 0
        ledgerId = try c.decodeIfPresent(Int64.self, forKey: .ledgerId) ?? Transaction.defaultLedgerId
        name = try c.decode(String.self, forKey: .name)
        iconKey = try c.decodeIfPresent(String.self, forKey: .iconKey) ?? "savings"
        colorHex = try c.decodeIfPresent(String.self, forKey: .colorHex) ?? "#0F766E"
        targetAmountCents = try c.decode(Int64.self, forKey: .targetAmountCents)
        savedAmountCents = try c.decodeIfPresent(Int64.self, forKey: .savedAmountCents) ?? 0
        currencyCode = try c.decodeIfPresent(String.self, forKey: .currencyCode) ?? "CNY"
        linkedAccountId = try c.decodeIfPresent(Int64.self, forKey: .linkedAccountId)
        targetDateIso = try c.decodeIfPresent(String.self, forKey: .targetDateIso)
        monthlyPlanCents = try c.decodeIfPresent(Int64.self, forKey: .monthlyPlanCents) ?? 0
        status = try c.decodeIfPresent(SavingsGoalStatus.self, forKey: .status) ?? .active
        note = try c.decodeIfPresent(String.self, forKey: .note) ?? ""
        createdAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .createdAtEpochMs) ?? 0
        updatedAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .updatedAtEpochMs) ?? 0
    }
}

public struct SavingsContribution: Codable, Identifiable, Equatable, Hashable, Sendable {
    public var id: Int64
    public var goalId: Int64
    public var amountCents: Int64
    public var occurredAtEpochMs: Int64
    public var note: String
    public var createdAtEpochMs: Int64
    public var updatedAtEpochMs: Int64

    public init(
        id: Int64 = 0,
        goalId: Int64,
        amountCents: Int64,
        occurredAtEpochMs: Int64,
        note: String = "",
        createdAtEpochMs: Int64 = 0,
        updatedAtEpochMs: Int64 = 0
    ) {
        self.id = id
        self.goalId = goalId
        self.amountCents = amountCents
        self.occurredAtEpochMs = occurredAtEpochMs
        self.note = note
        self.createdAtEpochMs = createdAtEpochMs
        self.updatedAtEpochMs = updatedAtEpochMs
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int64.self, forKey: .id) ?? 0
        goalId = try c.decode(Int64.self, forKey: .goalId)
        amountCents = try c.decode(Int64.self, forKey: .amountCents)
        occurredAtEpochMs = try c.decode(Int64.self, forKey: .occurredAtEpochMs)
        note = try c.decodeIfPresent(String.self, forKey: .note) ?? ""
        createdAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .createdAtEpochMs) ?? 0
        updatedAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .updatedAtEpochMs) ?? 0
    }
}

public struct SavingsGoalProgress: Identifiable, Equatable, Sendable {
    public var id: Int64 { goal.id }
    public let goal: SavingsGoal
    public let effectiveSavedCents: Int64
    public let remainingCents: Int64
    public let progressRatio: Double
    public let estimatedCompletionDateIso: String?
    public let requiredMonthlyCents: Int64?
    public let daysRemaining: Int?
    public let isOnTrack: Bool
    public let isLinkedToAccount: Bool
    public let linkedAccountName: String?

    public init(
        goal: SavingsGoal,
        effectiveSavedCents: Int64,
        remainingCents: Int64,
        progressRatio: Double,
        estimatedCompletionDateIso: String?,
        requiredMonthlyCents: Int64?,
        daysRemaining: Int?,
        isOnTrack: Bool,
        isLinkedToAccount: Bool,
        linkedAccountName: String? = nil
    ) {
        self.goal = goal
        self.effectiveSavedCents = effectiveSavedCents
        self.remainingCents = remainingCents
        self.progressRatio = progressRatio
        self.estimatedCompletionDateIso = estimatedCompletionDateIso
        self.requiredMonthlyCents = requiredMonthlyCents
        self.daysRemaining = daysRemaining
        self.isOnTrack = isOnTrack
        self.isLinkedToAccount = isLinkedToAccount
        self.linkedAccountName = linkedAccountName
    }
}

public struct SavingsGoalsSummary: Equatable, Sendable {
    public let activeGoalCount: Int
    public let completedGoalCount: Int
    public let totalTargetCents: Int64
    public let totalSavedCents: Int64
    public let overallProgressRatio: Double
    public let baseCurrencyCode: String

    public init(
        activeGoalCount: Int,
        completedGoalCount: Int,
        totalTargetCents: Int64,
        totalSavedCents: Int64,
        overallProgressRatio: Double,
        baseCurrencyCode: String = "CNY"
    ) {
        self.activeGoalCount = activeGoalCount
        self.completedGoalCount = completedGoalCount
        self.totalTargetCents = totalTargetCents
        self.totalSavedCents = totalSavedCents
        self.overallProgressRatio = overallProgressRatio
        self.baseCurrencyCode = baseCurrencyCode
    }
}

public struct LedgerMember: Codable, Identifiable, Equatable, Hashable, Sendable {
    public var id: Int64
    public var ledgerId: Int64
    public var name: String
    public var avatarColorHex: String
    public var isOwner: Bool
    public var isArchived: Bool
    public var createdAtEpochMs: Int64
    public var updatedAtEpochMs: Int64

    public init(
        id: Int64 = 0,
        ledgerId: Int64,
        name: String,
        avatarColorHex: String = "#0F766E",
        isOwner: Bool = false,
        isArchived: Bool = false,
        createdAtEpochMs: Int64 = 0,
        updatedAtEpochMs: Int64 = 0
    ) {
        self.id = id
        self.ledgerId = ledgerId
        self.name = name
        self.avatarColorHex = avatarColorHex
        self.isOwner = isOwner
        self.isArchived = isArchived
        self.createdAtEpochMs = createdAtEpochMs
        self.updatedAtEpochMs = updatedAtEpochMs
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int64.self, forKey: .id) ?? 0
        ledgerId = try c.decode(Int64.self, forKey: .ledgerId)
        name = try c.decode(String.self, forKey: .name)
        avatarColorHex = try c.decodeIfPresent(String.self, forKey: .avatarColorHex) ?? "#0F766E"
        isOwner = try c.decodeIfPresent(Bool.self, forKey: .isOwner) ?? false
        isArchived = try c.decodeIfPresent(Bool.self, forKey: .isArchived) ?? false
        createdAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .createdAtEpochMs) ?? 0
        updatedAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .updatedAtEpochMs) ?? 0
    }
}

public struct TransactionSplit: Codable, Equatable, Hashable, Sendable {
    public var memberId: Int64
    public var amountCents: Int64
    public var shareRatio: Double?

    public init(memberId: Int64, amountCents: Int64, shareRatio: Double? = nil) {
        self.memberId = memberId
        self.amountCents = amountCents
        self.shareRatio = shareRatio
    }
}

public struct MemberBalance: Identifiable, Equatable, Sendable {
    public var id: Int64 { member.id }
    public let member: LedgerMember
    public let totalPaidCents: Int64
    public let totalOwedCents: Int64
    public let netBalanceCents: Int64

    public init(member: LedgerMember, totalPaidCents: Int64, totalOwedCents: Int64, netBalanceCents: Int64) {
        self.member = member
        self.totalPaidCents = totalPaidCents
        self.totalOwedCents = totalOwedCents
        self.netBalanceCents = netBalanceCents
    }
}

public struct SettlementTransfer: Identifiable, Equatable, Sendable {
    public var id: String { "\(fromMember.id)->\(toMember.id)-\(amountCents)" }
    public let fromMember: LedgerMember
    public let toMember: LedgerMember
    public let amountCents: Int64
    public let currencyCode: String

    public init(fromMember: LedgerMember, toMember: LedgerMember, amountCents: Int64, currencyCode: String) {
        self.fromMember = fromMember
        self.toMember = toMember
        self.amountCents = amountCents
        self.currencyCode = currencyCode
    }
}

public struct ExchangeRateRefreshResult: Equatable, Sendable {
    public let providerName: String
    public let updatedCount: Int
    public let mergedRates: [CurrencyRate]
    public let refreshedAtEpochMs: Int64
    public let sourceDate: String?

    public init(
        providerName: String,
        updatedCount: Int,
        mergedRates: [CurrencyRate],
        refreshedAtEpochMs: Int64,
        sourceDate: String? = nil
    ) {
        self.providerName = providerName
        self.updatedCount = updatedCount
        self.mergedRates = mergedRates
        self.refreshedAtEpochMs = refreshedAtEpochMs
        self.sourceDate = sourceDate
    }
}

public struct EncryptedBackupEnvelope: Codable, Equatable, Sendable {
    public static let formatV1 = "SAIFU_E2EE_V1"
    public static let kdfPbkdf2Sha256 = "PBKDF2-HMAC-SHA256"
    public static let cipherAes256Gcm = "AES-256-GCM"
    public static let defaultIterations = 120_000

    public var format: String
    public var kdf: String
    public var iterations: Int
    public var cipher: String
    public var saltBase64: String
    public var nonceBase64: String
    public var ciphertextBase64: String
    public var tagBase64: String
    public var schemaVersion: Int
    public var encryptedAtEpochMs: Int64

    public init(
        format: String = EncryptedBackupEnvelope.formatV1,
        kdf: String = EncryptedBackupEnvelope.kdfPbkdf2Sha256,
        iterations: Int = EncryptedBackupEnvelope.defaultIterations,
        cipher: String = EncryptedBackupEnvelope.cipherAes256Gcm,
        saltBase64: String,
        nonceBase64: String,
        ciphertextBase64: String,
        tagBase64: String,
        schemaVersion: Int = BackupSnapshot.currentSchemaVersion,
        encryptedAtEpochMs: Int64
    ) {
        self.format = format
        self.kdf = kdf
        self.iterations = iterations
        self.cipher = cipher
        self.saltBase64 = saltBase64
        self.nonceBase64 = nonceBase64
        self.ciphertextBase64 = ciphertextBase64
        self.tagBase64 = tagBase64
        self.schemaVersion = schemaVersion
        self.encryptedAtEpochMs = encryptedAtEpochMs
    }
}

// MARK: - Versioned Backup Snapshot (Schema v1/v2/v3/v4/v5)

public struct BackupSnapshot: Codable, Equatable, Sendable {
    public static let currentSchemaVersion: Int = 5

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
    public var tombstones: [SyncTombstone]
    public var attachments: [AttachmentManifestItem]
    // Phase 5 collections (defaulted so v1-v4 JSON restores cleanly)
    public var savingsGoals: [SavingsGoal]
    public var savingsContributions: [SavingsContribution]
    public var ledgerMembers: [LedgerMember]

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
        currencyRates: [CurrencyRate] = [],
        tombstones: [SyncTombstone] = [],
        attachments: [AttachmentManifestItem] = [],
        savingsGoals: [SavingsGoal] = [],
        savingsContributions: [SavingsContribution] = [],
        ledgerMembers: [LedgerMember] = []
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
        self.tombstones = tombstones
        self.attachments = attachments
        self.savingsGoals = savingsGoals
        self.savingsContributions = savingsContributions
        self.ledgerMembers = ledgerMembers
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
        tombstones = try c.decodeIfPresent([SyncTombstone].self, forKey: .tombstones) ?? []
        attachments = try c.decodeIfPresent([AttachmentManifestItem].self, forKey: .attachments) ?? []
        savingsGoals = try c.decodeIfPresent([SavingsGoal].self, forKey: .savingsGoals) ?? []
        savingsContributions = try c.decodeIfPresent([SavingsContribution].self, forKey: .savingsContributions) ?? []
        ledgerMembers = try c.decodeIfPresent([LedgerMember].self, forKey: .ledgerMembers) ?? []
    }
}
