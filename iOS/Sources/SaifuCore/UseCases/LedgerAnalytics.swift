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
        let categoryMap = Dictionary(categories.map { ($0.id, $0) }, uniquingKeysWith: { _, last in last })
        let accountMap = Dictionary(accounts.map { ($0.id, $0) }, uniquingKeysWith: { _, last in last })
        let tagMap = Dictionary(tags.map { ($0.id, $0) }, uniquingKeysWith: { _, last in last })
        let txById = Dictionary(linkSource.map { ($0.id, $0) }, uniquingKeysWith: { _, last in last })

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
        let categoryMap = Dictionary(categories.map { ($0.id, $0) }, uniquingKeysWith: { _, last in last })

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
        let categoryMap = Dictionary(categories.map { ($0.id, $0) }, uniquingKeysWith: { _, last in last })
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
        let categoryMap = Dictionary(categories.map { ($0.id, $0) }, uniquingKeysWith: { _, last in last })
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

    public static func buildQuarterlyStatistics(
        year: Int,
        quarter: Int, // 1..4
        type: TransactionType,
        transactions: [Transaction],
        categories: [Category],
        groupByParentCategory: Bool = true,
        calendar: Calendar = .current,
        baseCurrencyCode: String = CurrencyConverter.defaultCurrency,
        rates: [String: CurrencyRate] = [:]
    ) -> StatisticsReport {
        let safeQuarter = min(max(quarter, 1), 4)
        let startMonth = (safeQuarter - 1) * 3 + 1
        let endMonth = startMonth + 2

        let categoryMap = Dictionary(categories.map { ($0.id, $0) }, uniquingKeysWith: { _, last in last })
        let relevant = transactions.filter { tx in
            let date = Date(timeIntervalSince1970: Double(tx.occurredAtEpochMs) / 1000.0)
            let y = calendar.component(.year, from: date)
            let m = calendar.component(.month, from: date)
            guard y == year && (startMonth...endMonth).contains(m) else { return false }
            if type == .expense {
                return tx.type == .expense || tx.type == .refund
            }
            return tx.type == type
        }

        var monthBuckets = Array(repeating: Int64(0), count: 13)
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
            if (startMonth...endMonth).contains(month) {
                monthBuckets[month] += delta
            }
            if let catId = tx.categoryId {
                let bucketId = groupByParentCategory ? (categoryMap[catId]?.parentId ?? catId) : catId
                catAmounts[bucketId, default: 0] += delta
                if sign > 0 { catCounts[bucketId, default: 0] += 1 }
            }
        }

        totalCents = max(totalCents, 0)
        let average = totalCents / 3
        let categoryStats = buildCategoryStatList(
            catAmounts: catAmounts,
            catCounts: catCounts,
            totalCents: totalCents,
            categoryMap: categoryMap,
            groupByParentCategory: groupByParentCategory
        )
        let trendBuckets = (startMonth...endMonth).map { month in
            TrendBucket(
                key: String(format: "%04d-%02d", year, month),
                label: "\(month)月",
                amountCents: max(monthBuckets[month], 0)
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

    public static func buildRangeStatistics(
        startDate: Date,
        endDateInclusive: Date,
        type: TransactionType,
        transactions: [Transaction],
        categories: [Category],
        groupByParentCategory: Bool = true,
        calendar: Calendar = .current,
        baseCurrencyCode: String = CurrencyConverter.defaultCurrency,
        rates: [String: CurrencyRate] = [:]
    ) -> StatisticsReport {
        let s0 = calendar.startOfDay(for: min(startDate, endDateInclusive))
        let e0 = calendar.startOfDay(for: max(startDate, endDateInclusive))
        let endExclusive = calendar.date(byAdding: .day, value: 1, to: e0) ?? e0

        let categoryMap = Dictionary(categories.map { ($0.id, $0) }, uniquingKeysWith: { _, last in last })
        let relevant = transactions.filter { tx in
            let d = Date(timeIntervalSince1970: Double(tx.occurredAtEpochMs) / 1000.0)
            guard d >= s0 && d < endExclusive else { return false }
            if type == .expense {
                return tx.type == .expense || tx.type == .refund
            }
            return tx.type == type
        }

        var catAmounts: [Int64: Int64] = [:]
        var catCounts: [Int64: Int] = [:]
        var totalCents: Int64 = 0
        var txCount = 0

        for tx in relevant {
            let sign: Int64 = (type == .expense && tx.type == .refund) ? -1 : 1
            let delta = sign * convertTxCents(tx, baseCurrencyCode: baseCurrencyCode, rates: rates)
            totalCents += delta
            if sign > 0 { txCount += 1 }
            if let catId = tx.categoryId {
                let bucketId = groupByParentCategory ? (categoryMap[catId]?.parentId ?? catId) : catId
                catAmounts[bucketId, default: 0] += delta
                if sign > 0 { catCounts[bucketId, default: 0] += 1 }
            }
        }

        totalCents = max(totalCents, 0)
        let totalDays = max((calendar.dateComponents([.day], from: s0, to: e0).day ?? 0) + 1, 1)
        let average = totalCents / Int64(totalDays)

        let categoryStats = buildCategoryStatList(
            catAmounts: catAmounts,
            catCounts: catCounts,
            totalCents: totalCents,
            categoryMap: categoryMap,
            groupByParentCategory: groupByParentCategory
        )

        let trendBuckets: [TrendBucket]
        if totalDays <= 45 {
            var dailyMap: [Date: Int64] = [:]
            for tx in relevant {
                let sign: Int64 = (type == .expense && tx.type == .refund) ? -1 : 1
                let d = calendar.startOfDay(for: Date(timeIntervalSince1970: Double(tx.occurredAtEpochMs) / 1000.0))
                dailyMap[d, default: 0] += sign * convertTxCents(tx, baseCurrencyCode: baseCurrencyCode, rates: rates)
            }
            trendBuckets = (0..<totalDays).compactMap { offset -> TrendBucket? in
                guard let d = calendar.date(byAdding: .day, value: offset, to: s0) else { return nil }
                let y = calendar.component(.year, from: d)
                let m = calendar.component(.month, from: d)
                let day = calendar.component(.day, from: d)
                return TrendBucket(
                    key: String(format: "%04d-%02d-%02d", y, m, day),
                    label: "\(m)/\(day)",
                    amountCents: max(dailyMap[d] ?? 0, 0)
                )
            }
        } else if totalDays <= 180 {
            let weeksCount = (totalDays + 6) / 7
            var weekTotals = Array(repeating: Int64(0), count: weeksCount)
            for tx in relevant {
                let sign: Int64 = (type == .expense && tx.type == .refund) ? -1 : 1
                let d = calendar.startOfDay(for: Date(timeIntervalSince1970: Double(tx.occurredAtEpochMs) / 1000.0))
                let diff = calendar.dateComponents([.day], from: s0, to: d).day ?? 0
                let idx = min(max(diff / 7, 0), weeksCount - 1)
                weekTotals[idx] += sign * convertTxCents(tx, baseCurrencyCode: baseCurrencyCode, rates: rates)
            }
            trendBuckets = (0..<weeksCount).compactMap { w -> TrendBucket? in
                guard let ws = calendar.date(byAdding: .day, value: w * 7, to: s0) else { return nil }
                let y = calendar.component(.year, from: ws)
                let m = calendar.component(.month, from: ws)
                let day = calendar.component(.day, from: ws)
                return TrendBucket(
                    key: String(format: "%04d-%02d-%02d", y, m, day),
                    label: "\(m)/\(day)",
                    amountCents: max(weekTotals[w], 0)
                )
            }
        } else {
            var months: [YearMonthKey] = []
            var cursor = YearMonthKey.from(date: s0, calendar: calendar)
            let endYm = YearMonthKey.from(date: e0, calendar: calendar)
            while cursor <= endYm {
                months.append(cursor)
                cursor = cursor.addingMonths(1)
            }
            var monthMap: [YearMonthKey: Int64] = [:]
            for tx in relevant {
                let sign: Int64 = (type == .expense && tx.type == .refund) ? -1 : 1
                let ym = YearMonthKey.from(date: Date(timeIntervalSince1970: Double(tx.occurredAtEpochMs) / 1000.0), calendar: calendar)
                monthMap[ym, default: 0] += sign * convertTxCents(tx, baseCurrencyCode: baseCurrencyCode, rates: rates)
            }
            trendBuckets = months.map { ym in
                TrendBucket(
                    key: ym.isoString,
                    label: months.count > 12 ? "\(ym.year % 100)/\(ym.month)" : "\(ym.month)月",
                    amountCents: max(monthMap[ym] ?? 0, 0)
                )
            }
        }

        return StatisticsReport(
            totalAmountCents: totalCents,
            transactionCount: txCount,
            averageCents: average,
            categoryStats: categoryStats,
            trendBuckets: trendBuckets
        )
    }

    public static func buildAnnualHeatmap(
        year: Int,
        transactions: [Transaction],
        calendar: Calendar = .current,
        baseCurrencyCode: String = CurrencyConverter.defaultCurrency,
        rates: [String: CurrencyRate] = [:]
    ) -> AnnualHeatmapData {
        var rawExpByDay: [Date: Int64] = [:]
        var refByDay: [Date: Int64] = [:]
        var incByDay: [Date: Int64] = [:]
        var countByDay: [Date: Int] = [:]

        for tx in transactions {
            let d = Date(timeIntervalSince1970: Double(tx.occurredAtEpochMs) / 1000.0)
            guard calendar.component(.year, from: d) == year else { continue }
            let dayStart = calendar.startOfDay(for: d)
            let cents = convertTxCents(tx, baseCurrencyCode: baseCurrencyCode, rates: rates)
            countByDay[dayStart, default: 0] += 1
            switch tx.type {
            case .expense: rawExpByDay[dayStart, default: 0] += cents
            case .refund: refByDay[dayStart, default: 0] += cents
            case .income: incByDay[dayStart, default: 0] += cents
            case .transfer: break
            }
        }

        guard let jan1 = calendar.date(from: DateComponents(year: year, month: 1, day: 1)),
              let nextJan1 = calendar.date(from: DateComponents(year: year + 1, month: 1, day: 1)) else {
            return AnnualHeatmapData(year: year, cells: [], maxDailyExpenseCents: 0, maxDailyIncomeCents: 0, totalExpenseCents: 0, totalIncomeCents: 0, activeDaysCount: 0)
        }

        var days: [Date] = []
        var cursor = jan1
        while cursor < nextJan1 {
            days.append(cursor)
            guard let next = calendar.date(byAdding: .day, value: 1, to: cursor) else { break }
            cursor = next
        }

        var netExpMap: [Date: Int64] = [:]
        var incMap: [Date: Int64] = [:]
        for d in days {
            netExpMap[d] = max((rawExpByDay[d] ?? 0) - (refByDay[d] ?? 0), 0)
            incMap[d] = incByDay[d] ?? 0
        }

        let posExp = netExpMap.values.filter { $0 > 0 }.sorted()
        let posInc = incMap.values.filter { $0 > 0 }.sorted()

        func quantileLevel(_ value: Int64, sortedPositives: [Int64]) -> Int {
            guard value > 0, !sortedPositives.isEmpty else { return 0 }
            if sortedPositives.count < 4 {
                let ratio = Double(value) / Double(sortedPositives.last!)
                if ratio <= 0.25 { return 1 }
                if ratio <= 0.50 { return 2 }
                if ratio <= 0.75 { return 3 }
                return 4
            }
            let q1 = sortedPositives[min(Int(Double(sortedPositives.count) * 0.25), sortedPositives.count - 1)]
            let q2 = sortedPositives[min(Int(Double(sortedPositives.count) * 0.50), sortedPositives.count - 1)]
            let q3 = sortedPositives[min(Int(Double(sortedPositives.count) * 0.75), sortedPositives.count - 1)]
            if value <= q1 { return 1 }
            if value <= q2 { return 2 }
            if value <= q3 { return 3 }
            return 4
        }

        var totalExp: Int64 = 0
        var totalInc: Int64 = 0
        var maxExp: Int64 = 0
        var maxInc: Int64 = 0
        var activeDays = 0

        let cells: [HeatmapDayCell] = days.map { d in
            let exp = netExpMap[d] ?? 0
            let inc = incMap[d] ?? 0
            let cnt = countByDay[d] ?? 0
            totalExp += exp
            totalInc += inc
            if exp > maxExp { maxExp = exp }
            if inc > maxInc { maxInc = inc }
            if cnt > 0 { activeDays += 1 }
            let m = calendar.component(.month, from: d)
            let dayOfMonth = calendar.component(.day, from: d)
            // Apple weekday: 1=Sun, 2=Mon..7=Sat -> normalize to ISO 1=Mon..7=Sun
            let rawWd = calendar.component(.weekday, from: d)
            let isoWd = rawWd == 1 ? 7 : (rawWd - 1)
            return HeatmapDayCell(
                dateIso: String(format: "%04d-%02d-%02d", year, m, dayOfMonth),
                month: m,
                dayOfMonth: dayOfMonth,
                dayOfWeek: isoWd,
                expenseCents: exp,
                incomeCents: inc,
                expenseLevel: quantileLevel(exp, sortedPositives: posExp),
                incomeLevel: quantileLevel(inc, sortedPositives: posInc),
                count: cnt
            )
        }

        return AnnualHeatmapData(
            year: year,
            cells: cells,
            maxDailyExpenseCents: maxExp,
            maxDailyIncomeCents: maxInc,
            totalExpenseCents: totalExp,
            totalIncomeCents: totalInc,
            activeDaysCount: activeDays
        )
    }

    /// Reconstructs month-end Net Worth / Assets / Liabilities across `monthsCount` months ending at `endYearMonth`,
    /// rolling back live balances using `BalanceDeltaCalculator.deltasForDelete` for exact historical accuracy.
    public static func buildNetWorthTrend(
        accounts: [Account],
        allTransactions: [Transaction],
        endYearMonth: YearMonthKey,
        monthsCount: Int = 12,
        calendar: Calendar = .current,
        baseCurrencyCode: String = CurrencyConverter.defaultCurrency,
        rates: [String: CurrencyRate] = [:]
    ) -> [NetWorthPoint] {
        let count = min(max(monthsCount, 1), 36)
        let includedAccounts = accounts.filter { !$0.isArchived && $0.includeInNetWorth }
        let accountMeta = Dictionary(includedAccounts.map { ($0.id, $0) }, uniquingKeysWith: { _, last in last })
        var runningBalances = Dictionary(includedAccounts.map { ($0.id, $0.balanceCents) }, uniquingKeysWith: { _, last in last })

        let sortedTxs = allTransactions.sorted { $0.occurredAtEpochMs > $1.occurredAtEpochMs }
        var txCursor = 0
        var pointsNewestFirst: [NetWorthPoint] = []

        for i in 0..<count {
            let ym = endYearMonth.addingMonths(-i)
            let nextYm = ym.addingMonths(1)
            let nextStartDate = calendar.date(from: DateComponents(year: nextYm.year, month: nextYm.month, day: 1)) ?? Date()
            let cutoffExclusiveMs = Int64(nextStartDate.timeIntervalSince1970 * 1000)

            while txCursor < sortedTxs.count && sortedTxs[txCursor].occurredAtEpochMs >= cutoffExclusiveMs {
                let tx = sortedTxs[txCursor]
                for (accId, reverseDelta) in BalanceDeltaCalculator.deltasForDelete(tx, accountsById: accountMeta, rates: rates) {
                    if let current = runningBalances[accId] {
                        runningBalances[accId] = current + reverseDelta
                    }
                }
                txCursor += 1
            }

            var assets: Int64 = 0
            var liabilities: Int64 = 0
            for (accId, balCents) in runningBalances {
                let currency = accountMeta[accId]?.currencyCode ?? CurrencyConverter.defaultCurrency
                let converted = CurrencyConverter.convertCents(
                    amountCents: balCents,
                    fromCurrency: currency,
                    toCurrency: baseCurrencyCode,
                    rates: rates
                )
                if converted >= 0 {
                    assets += converted
                } else {
                    liabilities += -converted
                }
            }

            pointsNewestFirst.append(
                NetWorthPoint(
                    key: ym.isoString,
                    label: count > 12 ? "\(ym.year % 100)/\(ym.month)" : "\(ym.month)月",
                    assetsCents: assets,
                    liabilitiesCents: liabilities,
                    netWorthCents: assets - liabilities
                )
            )
        }

        return pointsNewestFirst.reversed()
    }

    public static func buildCashFlowSankey(
        transactions: [Transaction],
        categories: [Category],
        maxCategories: Int = 6,
        baseCurrencyCode: String = CurrencyConverter.defaultCurrency,
        rates: [String: CurrencyRate] = [:]
    ) -> CashFlowSankeyData {
        let categoryMap = Dictionary(categories.map { ($0.id, $0) }, uniquingKeysWith: { _, last in last })

        var incomeByCat: [Int64: Int64] = [:]
        var expenseByCat: [Int64: Int64] = [:]

        for tx in transactions {
            let cents = convertTxCents(tx, baseCurrencyCode: baseCurrencyCode, rates: rates)
            let topCatId: Int64 = {
                guard let cid = tx.categoryId else { return 0 }
                return categoryMap[cid]?.parentId ?? cid
            }()
            switch tx.type {
            case .income: incomeByCat[topCatId, default: 0] += cents
            case .expense: expenseByCat[topCatId, default: 0] += cents
            case .refund: expenseByCat[topCatId, default: 0] -= cents
            case .transfer: break
            }
        }

        let cleanIncomes = incomeByCat.map { ($0.key, max($0.value, 0)) }
            .filter { $0.1 > 0 }
            .sorted { $0.1 > $1.1 }
        let cleanExpenses = expenseByCat.map { ($0.key, max($0.value, 0)) }
            .filter { $0.1 > 0 }
            .sorted { $0.1 > $1.1 }

        let totalIncome = cleanIncomes.reduce(Int64(0)) { $0 + $1.1 }
        let totalExpense = cleanExpenses.reduce(Int64(0)) { $0 + $1.1 }
        let netSurplus = totalIncome - totalExpense

        guard totalIncome > 0 || totalExpense > 0 else {
            return CashFlowSankeyData(totalIncomeCents: 0, totalExpenseCents: 0, netSurplusCents: 0, nodes: [], links: [])
        }

        var nodes: [SankeyNode] = []
        var links: [SankeyLink] = []
        let poolId = "pool"
        let poolAmount = max(totalIncome, totalExpense)
        let limit = min(max(maxCategories, 2), 10)

        let topIncomes = cleanIncomes.prefix(limit)
        let restIncome = cleanIncomes.dropFirst(limit).reduce(Int64(0)) { $0 + $1.1 }
        for (catId, amt) in topIncomes {
            let cat = catId > 0 ? categoryMap[catId] : nil
            let nodeId = "in_\(catId)"
            let color = cat?.colorHex ?? "#10B981"
            nodes.append(SankeyNode(id: nodeId, label: cat?.name ?? "其他收入", column: 0, amountCents: amt, colorHex: color))
            links.append(SankeyLink(fromId: nodeId, toId: poolId, amountCents: amt, colorHex: color))
        }
        if restIncome > 0 {
            nodes.append(SankeyNode(id: "in_other", label: "其余收入", column: 0, amountCents: restIncome, colorHex: "#0EA5E9"))
            links.append(SankeyLink(fromId: "in_other", toId: poolId, amountCents: restIncome, colorHex: "#0EA5E9"))
        }
        if totalExpense > totalIncome {
            let deficit = totalExpense - totalIncome
            nodes.append(SankeyNode(id: "in_deficit", label: "动用存量", column: 0, amountCents: deficit, colorHex: "#F59E0B"))
            links.append(SankeyLink(fromId: "in_deficit", toId: poolId, amountCents: deficit, colorHex: "#F59E0B"))
        }

        nodes.append(SankeyNode(id: poolId, label: "总资金池", column: 1, amountCents: poolAmount, colorHex: "#0F766E"))

        let topExpenses = cleanExpenses.prefix(limit)
        let restExpense = cleanExpenses.dropFirst(limit).reduce(Int64(0)) { $0 + $1.1 }
        for (catId, amt) in topExpenses {
            let cat = catId > 0 ? categoryMap[catId] : nil
            let nodeId = "out_\(catId)"
            let color = cat?.colorHex ?? "#F97316"
            nodes.append(SankeyNode(id: nodeId, label: cat?.name ?? "其他支出", column: 2, amountCents: amt, colorHex: color))
            links.append(SankeyLink(fromId: poolId, toId: nodeId, amountCents: amt, colorHex: color))
        }
        if restExpense > 0 {
            nodes.append(SankeyNode(id: "out_other", label: "其余支出", column: 2, amountCents: restExpense, colorHex: "#64748B"))
            links.append(SankeyLink(fromId: poolId, toId: "out_other", amountCents: restExpense, colorHex: "#64748B"))
        }
        if totalIncome > totalExpense {
            let surplus = totalIncome - totalExpense
            nodes.append(SankeyNode(id: "out_surplus", label: "本期结余", column: 2, amountCents: surplus, colorHex: "#10B981"))
            links.append(SankeyLink(fromId: poolId, toId: "out_surplus", amountCents: surplus, colorHex: "#10B981"))
        }

        return CashFlowSankeyData(
            totalIncomeCents: totalIncome,
            totalExpenseCents: totalExpense,
            netSurplusCents: netSurplus,
            nodes: nodes,
            links: links
        )
    }

    private static func buildCategoryStatList(
        catAmounts: [Int64: Int64],
        catCounts: [Int64: Int],
        totalCents: Int64,
        categoryMap: [Int64: Category],
        groupByParentCategory: Bool
    ) -> [CategoryStat] {
        catAmounts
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
    }
}
