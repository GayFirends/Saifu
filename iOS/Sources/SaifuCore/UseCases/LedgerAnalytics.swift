import Foundation

public enum LedgerAnalytics {

    public static func toDetails(
        transactions: [Transaction],
        categories: [Category],
        accounts: [Account],
        tags: [Tag] = [],
        allTransactionsForLinking: [Transaction]? = nil
    ) -> [TransactionDetail] {
        let linkSource = allTransactionsForLinking ?? transactions
        let categoryMap = Dictionary(uniqueKeysWithValues: categories.map { ($0.id, $0) })
        let accountMap = Dictionary(uniqueKeysWithValues: accounts.map { ($0.id, $0) })
        let tagMap = Dictionary(uniqueKeysWithValues: tags.map { ($0.id, $0) })
        let txById = Dictionary(uniqueKeysWithValues: linkSource.map { ($0.id, $0) })

        var refundSumByOriginalId: [Int64: Int64] = [:]
        for tx in linkSource where tx.type == .refund {
            if let origId = tx.relatedTransactionId {
                refundSumByOriginalId[origId, default: 0] += tx.amountCents
            }
        }

        return transactions.map { tx in
            let cat = tx.categoryId.flatMap { categoryMap[$0] }
            let parentCat = cat?.parentId.flatMap { categoryMap[$0] }
            let resolvedTags = tx.tagIds.compactMap { tagMap[$0] }
            let refunded = tx.type == .expense ? (refundSumByOriginalId[tx.id] ?? 0) : 0
            let relatedOrig = tx.relatedTransactionId.flatMap { txById[$0] }
            return TransactionDetail(
                transaction: tx,
                category: cat,
                parentCategory: parentCat,
                account: accountMap[tx.accountId],
                toAccount: tx.toAccountId.flatMap { accountMap[$0] },
                tags: resolvedTags,
                refundedCents: refunded,
                relatedOriginalTransaction: relatedOrig
            )
        }
    }

    private static func convertTxCents(
        _ tx: Transaction,
        baseCurrencyCode: String,
        rates: [String: CurrencyRate]
    ) -> Int64 {
        CurrencyConverter.convertCents(
            amountCents: tx.amountCents,
            fromCurrency: tx.currencyCode,
            toCurrency: baseCurrencyCode,
            rates: rates
        )
    }

    public static func summarize(
        _ transactions: [Transaction],
        baseCurrencyCode: String = CurrencyConverter.defaultCurrency,
        rates: [String: CurrencyRate] = [:]
    ) -> LedgerSummary {
        var rawExpense: Int64 = 0
        var refundOffset: Int64 = 0
        var income: Int64 = 0
        for tx in transactions {
            let cents = convertTxCents(tx, baseCurrencyCode: baseCurrencyCode, rates: rates)
            switch tx.type {
            case .expense: rawExpense += cents
            case .refund: refundOffset += cents
            case .income: income += cents
            case .transfer: break
            }
        }
        let netExpense = max(rawExpense - refundOffset, 0)
        return LedgerSummary(
            totalExpenseCents: netExpense,
            totalIncomeCents: income,
            balanceCents: income - netExpense,
            transactionCount: transactions.count,
            totalRefundOffsetCents: refundOffset
        )
    }

    public static func summarizeReimbursements(
        _ transactions: [Transaction],
        baseCurrencyCode: String = CurrencyConverter.defaultCurrency,
        rates: [String: CurrencyRate] = [:]
    ) -> ReimbursementSummary {
        var offsetsByOrig: [Int64: Int64] = [:]
        for tx in transactions where tx.type == .refund {
            if let origId = tx.relatedTransactionId {
                offsetsByOrig[origId, default: 0] += convertTxCents(tx, baseCurrencyCode: baseCurrencyCode, rates: rates)
            }
        }
        var pendingCount = 0
        var pendingTotal: Int64 = 0
        var reimbursedCount = 0
        var reimbursedTotal: Int64 = 0

        for tx in transactions where tx.type == .expense {
            let cents = convertTxCents(tx, baseCurrencyCode: baseCurrencyCode, rates: rates)
            switch tx.reimbursementStatus {
            case .pending:
                pendingCount += 1
                let already = offsetsByOrig[tx.id] ?? 0
                pendingTotal += max(cents - already, 0)
            case .reimbursed:
                reimbursedCount += 1
                reimbursedTotal += cents
            case .none:
                break
            }
        }
        return ReimbursementSummary(
            pendingCount: pendingCount,
            pendingTotalCents: pendingTotal,
            reimbursedCount: reimbursedCount,
            reimbursedTotalCents: reimbursedTotal
        )
    }

    public static func groupByDay(
        details: [TransactionDetail],
        calendar: Calendar = .current,
        baseCurrencyCode: String = CurrencyConverter.defaultCurrency,
        rates: [String: CurrencyRate] = [:]
    ) -> [DayTransactionGroup] {
        let sorted = details.sorted { $0.transaction.occurredAtEpochMs > $1.transaction.occurredAtEpochMs }
        let grouped = Dictionary(grouping: sorted) { detail in
            let date = Date(timeIntervalSince1970: Double(detail.transaction.occurredAtEpochMs) / 1000.0)
            return calendar.startOfDay(for: date)
        }
        return grouped.keys.sorted(by: >).map { day in
            let items = grouped[day] ?? []
            var rawExpense: Int64 = 0
            var refund: Int64 = 0
            var income: Int64 = 0
            for item in items {
                let cents = convertTxCents(item.transaction, baseCurrencyCode: baseCurrencyCode, rates: rates)
                switch item.transaction.type {
                case .expense: rawExpense += cents
                case .refund: refund += cents
                case .income: income += cents
                case .transfer: break
                }
            }
            return DayTransactionGroup(
                date: day,
                totalExpenseCents: max(rawExpense - refund, 0),
                totalIncomeCents: income,
                items: items
            )
        }
    }

    public static func dailySummaries(
        transactions: [Transaction],
        calendar: Calendar = .current,
        baseCurrencyCode: String = CurrencyConverter.defaultCurrency,
        rates: [String: CurrencyRate] = [:]
    ) -> [Date: DailySummary] {
        let grouped = Dictionary(grouping: transactions) { tx in
            let date = Date(timeIntervalSince1970: Double(tx.occurredAtEpochMs) / 1000.0)
            return calendar.startOfDay(for: date)
        }
        var result: [Date: DailySummary] = [:]
        for (day, list) in grouped {
            let summary = summarize(list, baseCurrencyCode: baseCurrencyCode, rates: rates)
            result[day] = DailySummary(
                date: day,
                expenseCents: summary.totalExpenseCents,
                incomeCents: summary.totalIncomeCents,
                count: list.count
            )
        }
        return result
    }

    public static func filterDetails(
        _ details: [TransactionDetail],
        filter: SearchFilter
    ) -> [TransactionDetail] {
        let q = filter.query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return details.filter { detail in
            let tx = detail.transaction
            if let type = filter.type, tx.type != type { return false }
            if let catId = filter.categoryId {
                let matchesCat = tx.categoryId == catId || detail.parentCategory?.id == catId
                if !matchesCat { return false }
            }
            if let accId = filter.accountId {
                if tx.accountId != accId && tx.toAccountId != accId { return false }
            }
            if let tagId = filter.tagId {
                if !tx.tagIds.contains(tagId) { return false }
            }
            if let status = filter.reimbursementStatus, tx.reimbursementStatus != status {
                return false
            }
            if !q.isEmpty {
                let haystack = [
                    tx.note,
                    detail.category?.name ?? "",
                    detail.parentCategory?.name ?? "",
                    detail.account?.name ?? "",
                    detail.toAccount?.name ?? "",
                    MoneyFormatter.formatPlainYuan(tx.amountCents)
                ].joined(separator: " ").lowercased()
                if !haystack.contains(q) { return false }
            }
            return true
        }
    }

    public static func computeBudgetProgress(
        resolvedBudgets: [ResolvedBudget],
        periodTransactions: [Transaction],
        categories: [Category],
        baseCurrencyCode: String = CurrencyConverter.defaultCurrency,
        rates: [String: CurrencyRate] = [:]
    ) -> [BudgetProgress] {
        let categoryMap = Dictionary(uniqueKeysWithValues: categories.map { ($0.id, $0) })

        // Net expense per category (rollup child categories to parent)
        var totalNetExpense: Int64 = 0
        var netByCategory: [Int64: Int64] = [:]

        for tx in periodTransactions {
            let cents = convertTxCents(tx, baseCurrencyCode: baseCurrencyCode, rates: rates)
            switch tx.type {
            case .expense:
                totalNetExpense += cents
                if let catId = tx.categoryId {
                    netByCategory[catId, default: 0] += cents
                    if let parentId = categoryMap[catId]?.parentId {
                        netByCategory[parentId, default: 0] += cents
                    }
                }
            case .refund:
                totalNetExpense -= cents
                if let catId = tx.categoryId {
                    netByCategory[catId, default: 0] -= cents
                    if let parentId = categoryMap[catId]?.parentId {
                        netByCategory[parentId, default: 0] -= cents
                    }
                }
            case .income, .transfer:
                break
            }
        }
        totalNetExpense = max(totalNetExpense, 0)

        return resolvedBudgets.map { resolved in
            let budget = resolved.effectiveBudget
            let spent: Int64
            if let catId = budget.categoryId {
                spent = max(netByCategory[catId] ?? 0, 0)
            } else {
                spent = totalNetExpense
            }
            let remaining = budget.limitCents - spent
            let ratio = budget.limitCents > 0 ? Double(spent) / Double(budget.limitCents) : 0
            let alert: BudgetAlertLevel
            if ratio >= 1.0 {
                alert = .exceeded
            } else if ratio >= 0.8 {
                alert = .warning
            } else {
                alert = .normal
            }
            return BudgetProgress(
                budget: budget,
                category: budget.categoryId.flatMap { categoryMap[$0] },
                spentCents: spent,
                remainingCents: remaining,
                usageRatio: ratio,
                alertLevel: alert,
                isInherited: resolved.isInherited,
                sourceYearMonth: resolved.sourceYearMonth,
                inheritedFallbackLimitCents: resolved.previousActiveLimitCents
            )
        }
    }

    public static func buildMonthlyStatistics(
        yearMonth: YearMonthKey,
        type: TransactionType,
        transactions: [Transaction],
        categories: [Category],
        groupByParentCategory: Bool = true,
        calendar: Calendar = .current,
        baseCurrencyCode: String = CurrencyConverter.defaultCurrency,
        rates: [String: CurrencyRate] = [:]
    ) -> StatisticsReport {
        let categoryMap = Dictionary(uniqueKeysWithValues: categories.map { ($0.id, $0) })
        let relevant = transactions.filter { tx in
            if type == .expense {
                return tx.type == .expense || tx.type == .refund
            }
            return tx.type == type
        }

        let daysCount = yearMonth.daysInMonth(calendar: calendar)
        var dayBuckets = Array(repeating: Int64(0), count: daysCount)
        var catAmounts: [Int64: Int64] = [:]
        var catCounts: [Int64: Int] = [:]
        var totalCents: Int64 = 0
        var txCount = 0

        for tx in relevant {
            let sign: Int64 = (type == .expense && tx.type == .refund) ? -1 : 1
            let delta = sign * convertTxCents(tx, baseCurrencyCode: baseCurrencyCode, rates: rates)
            totalCents += delta
            if sign > 0 { txCount += 1 }

            let date = Date(timeIntervalSince1970: Double(tx.occurredAtEpochMs) / 1000.0)
            let day = calendar.component(.day, from: date)
            if day >= 1 && day <= daysCount {
                dayBuckets[day - 1] += delta
            }

            if let catId = tx.categoryId {
                let bucketId = groupByParentCategory ? (categoryMap[catId]?.parentId ?? catId) : catId
                catAmounts[bucketId, default: 0] += delta
                if sign > 0 { catCounts[bucketId, default: 0] += 1 }
            }
        }

        totalCents = max(totalCents, 0)
        let average = daysCount > 0 ? totalCents / Int64(daysCount) : 0

        let categoryStats = catAmounts
            .filter { $0.value > 0 }
            .map { (catId, amount) -> CategoryStat in
                let cat = categoryMap[catId]
                let parent = cat?.parentId.flatMap { categoryMap[$0] }
                let displayName = (!groupByParentCategory && parent != nil && cat != nil)
                    ? "\(parent!.name) · \(cat!.name)"
                    : (cat?.name ?? "未分类")
                let pct = totalCents > 0 ? Double(amount) / Double(totalCents) : 0
                return CategoryStat(
                    categoryId: catId,
                    categoryName: displayName,
                    iconKey: cat?.iconKey ?? "other",
                    colorHex: cat?.colorHex ?? "#64748B",
                    amountCents: amount,
                    percentage: pct,
                    count: catCounts[catId] ?? 0
                )
            }
            .sorted { $0.amountCents > $1.amountCents }

        let trendBuckets = (1...daysCount).map { day in
            TrendBucket(
                key: "\(yearMonth.isoString)-\(String(format: "%02d", day))",
                label: "\(day)日",
                amountCents: max(dayBuckets[day - 1], 0)
            )
        }

        return StatisticsReport(
            totalAmountCents: totalCents,
            transactionCount: txCount,
            averageCents: average,
            categoryStats: categoryStats,
            trendBuckets: trendBuckets
        )
    }

    public static func buildYearlyStatistics(
        year: Int,
        type: TransactionType,
        transactions: [Transaction],
        categories: [Category],
        groupByParentCategory: Bool = true,
        calendar: Calendar = .current,
        baseCurrencyCode: String = CurrencyConverter.defaultCurrency,
        rates: [String: CurrencyRate] = [:]
    ) -> StatisticsReport {
        let categoryMap = Dictionary(uniqueKeysWithValues: categories.map { ($0.id, $0) })
        let relevant = transactions.filter { tx in
            if type == .expense {
                return tx.type == .expense || tx.type == .refund
            }
            return tx.type == type
        }

        var monthBuckets = Array(repeating: Int64(0), count: 12)
        var catAmounts: [Int64: Int64] = [:]
        var catCounts: [Int64: Int] = [:]
        var totalCents: Int64 = 0
        var txCount = 0

        for tx in relevant {
            let sign: Int64 = (type == .expense && tx.type == .refund) ? -1 : 1
            let delta = sign * convertTxCents(tx, baseCurrencyCode: baseCurrencyCode, rates: rates)
            totalCents += delta
            if sign > 0 { txCount += 1 }

            let date = Date(timeIntervalSince1970: Double(tx.occurredAtEpochMs) / 1000.0)
            let month = calendar.component(.month, from: date)
            if month >= 1 && month <= 12 {
                monthBuckets[month - 1] += delta
            }

            if let catId = tx.categoryId {
                let bucketId = groupByParentCategory ? (categoryMap[catId]?.parentId ?? catId) : catId
                catAmounts[bucketId, default: 0] += delta
                if sign > 0 { catCounts[bucketId, default: 0] += 1 }
            }
        }

        totalCents = max(totalCents, 0)
        let average = totalCents / 12

        let categoryStats = catAmounts
            .filter { $0.value > 0 }
            .map { (catId, amount) -> CategoryStat in
                let cat = categoryMap[catId]
                let parent = cat?.parentId.flatMap { categoryMap[$0] }
                let displayName = (!groupByParentCategory && parent != nil && cat != nil)
                    ? "\(parent!.name) · \(cat!.name)"
                    : (cat?.name ?? "未分类")
                let pct = totalCents > 0 ? Double(amount) / Double(totalCents) : 0
                return CategoryStat(
                    categoryId: catId,
                    categoryName: displayName,
                    iconKey: cat?.iconKey ?? "other",
                    colorHex: cat?.colorHex ?? "#64748B",
                    amountCents: amount,
                    percentage: pct,
                    count: catCounts[catId] ?? 0
                )
            }
            .sorted { $0.amountCents > $1.amountCents }

        let trendBuckets = (1...12).map { month in
            TrendBucket(
                key: String(format: "%04d-%02d", year, month),
                label: "\(month)月",
                amountCents: max(monthBuckets[month - 1], 0)
            )
        }

        return StatisticsReport(
            totalAmountCents: totalCents,
            transactionCount: txCount,
            averageCents: average,
            categoryStats: categoryStats,
            trendBuckets: trendBuckets
        )
    }
}
