import Foundation

public enum SharedLedgerCalculator {

    public static func buildEqualSplits(totalCents: Int64, memberIds: [Int64]) -> [TransactionSplit] {
        let uniqueIds = Array(Set(memberIds)).sorted()
        guard !uniqueIds.isEmpty, totalCents > 0 else { return [] }
        let count = Int64(uniqueIds.count)
        let base = totalCents / count
        let remainder = Int(totalCents % count)
        let ratio = 1.0 / Double(count)
        return uniqueIds.enumerated().map { idx, memberId in
            TransactionSplit(
                memberId: memberId,
                amountCents: base + (idx < remainder ? 1 : 0),
                shareRatio: ratio
            )
        }
    }

    public static func buildPercentageSplits(
        totalCents: Int64,
        ratiosByMember: [Int64: Double]
    ) -> [TransactionSplit] {
        guard totalCents > 0, !ratiosByMember.isEmpty else { return [] }
        let positive = ratiosByMember
            .filter { $0.value > 0.0 }
            .sorted { $0.key < $1.key }
        guard !positive.isEmpty else { return [] }
        let ratioSum = positive.reduce(0.0) { $0 + $1.value }
        guard ratioSum > 0.0 else { return [] }

        let raw: [(memberId: Int64, normalized: Double, exact: Double)] = positive.map { memberId, r in
            let normalized = r / ratioSum
            return (memberId, normalized, Double(totalCents) * normalized)
        }
        var floored = raw.map { Int64($0.exact) }
        var diff = totalCents - floored.reduce(0, +)

        let order = raw.indices.sorted { lhs, rhs in
            let fracL = raw[lhs].exact - Double(floored[lhs])
            let fracR = raw[rhs].exact - Double(floored[rhs])
            if fracL != fracR { return fracL > fracR }
            return raw[lhs].memberId < raw[rhs].memberId
        }
        var cursor = 0
        while diff > 0 && !order.isEmpty {
            floored[order[cursor % order.count]] += 1
            diff -= 1
            cursor += 1
        }
        return raw.enumerated().map { idx, item in
            TransactionSplit(
                memberId: item.memberId,
                amountCents: floored[idx],
                shareRatio: item.normalized
            )
        }
    }

    public static func validateSplits(totalCents: Int64, splits: [TransactionSplit]) -> String? {
        if splits.isEmpty { return nil }
        if splits.contains(where: { $0.amountCents < 0 }) {
            return "成员分摊金额不能为负数"
        }
        let sum = splits.reduce(Int64(0)) { $0 + $1.amountCents }
        if sum != totalCents {
            return "分摊总额与账单金额不一致（差额 \(Double(abs(totalCents - sum)) / 100.0)）"
        }
        return nil
    }

    public static func computeMemberBalances(
        ledger: Ledger,
        members: [LedgerMember],
        transactions: [Transaction],
        rates: [String: CurrencyRate] = [:]
    ) -> [MemberBalance] {
        let ledgerMembers = members
            .filter { $0.ledgerId == ledger.id && !$0.isArchived }
            .sorted { lhs, rhs in
                if lhs.isOwner != rhs.isOwner { return lhs.isOwner && !rhs.isOwner }
                return lhs.id < rhs.id
            }
        guard !ledgerMembers.isEmpty else { return [] }

        let activeMemberIds = ledgerMembers.map(\.id)
        let activeMemberSet = Set(activeMemberIds)
        var paidMap: [Int64: Int64] = Dictionary(uniqueKeysWithValues: activeMemberIds.map { ($0, 0) })
        var owedMap: [Int64: Int64] = Dictionary(uniqueKeysWithValues: activeMemberIds.map { ($0, 0) })

        for tx in transactions where tx.ledgerId == ledger.id {
            guard let payerId = tx.paidByMemberId, activeMemberSet.contains(payerId) else { continue }
            let convertedAmount = CurrencyConverter.convertCents(
                amountCents: tx.amountCents,
                fromCurrency: tx.currencyCode,
                toCurrency: ledger.baseCurrencyCode,
                rates: rates
            )
            guard convertedAmount > 0 else { continue }

            switch tx.type {
            case .expense:
                paidMap[payerId, default: 0] += convertedAmount
                let effectiveSplits = resolveConvertedSplits(
                    convertedTotal: convertedAmount,
                    originalTotal: tx.amountCents,
                    splits: tx.splits.filter { activeMemberSet.contains($0.memberId) },
                    fallbackMemberIds: activeMemberIds
                )
                for s in effectiveSplits {
                    owedMap[s.memberId, default: 0] += s.amountCents
                }
            case .refund:
                paidMap[payerId, default: 0] -= convertedAmount
                let effectiveSplits = resolveConvertedSplits(
                    convertedTotal: convertedAmount,
                    originalTotal: tx.amountCents,
                    splits: tx.splits.filter { activeMemberSet.contains($0.memberId) },
                    fallbackMemberIds: activeMemberIds
                )
                for s in effectiveSplits {
                    owedMap[s.memberId, default: 0] -= s.amountCents
                }
            case .transfer:
                if let recipientId = tx.splits.first?.memberId,
                   activeMemberSet.contains(recipientId),
                   recipientId != payerId {
                    paidMap[payerId, default: 0] += convertedAmount
                    paidMap[recipientId, default: 0] -= convertedAmount
                }
            case .income:
                break
            }
        }

        return ledgerMembers.map { m in
            let paid = paidMap[m.id] ?? 0
            let owed = owedMap[m.id] ?? 0
            return MemberBalance(
                member: m,
                totalPaidCents: paid,
                totalOwedCents: owed,
                netBalanceCents: paid - owed
            )
        }
    }

    public static func computeMinimalSettlements(
        balances: [MemberBalance],
        currencyCode: String
    ) -> [SettlementTransfer] {
        var creditors: [(member: LedgerMember, amount: Int64)] = balances
            .filter { $0.netBalanceCents > 0 }
            .map { ($0.member, $0.netBalanceCents) }
            .sorted { lhs, rhs in
                if lhs.amount != rhs.amount { return lhs.amount > rhs.amount }
                return lhs.member.id < rhs.member.id
            }
        var debtors: [(member: LedgerMember, amount: Int64)] = balances
            .filter { $0.netBalanceCents < 0 }
            .map { ($0.member, -$0.netBalanceCents) }
            .sorted { lhs, rhs in
                if lhs.amount != rhs.amount { return lhs.amount > rhs.amount }
                return lhs.member.id < rhs.member.id
            }

        var transfers: [SettlementTransfer] = []
        var cIdx = 0
        var dIdx = 0
        while cIdx < creditors.count && dIdx < debtors.count {
            let transferAmount = min(creditors[cIdx].amount, debtors[dIdx].amount)
            if transferAmount > 0 {
                transfers.append(
                    SettlementTransfer(
                        fromMember: debtors[dIdx].member,
                        toMember: creditors[cIdx].member,
                        amountCents: transferAmount,
                        currencyCode: currencyCode
                    )
                )
            }
            creditors[cIdx].amount -= transferAmount
            debtors[dIdx].amount -= transferAmount
            if creditors[cIdx].amount == 0 { cIdx += 1 }
            if debtors[dIdx].amount == 0 { dIdx += 1 }
        }
        return transfers
    }

    public static func extractSharedLedgerSnapshot(
        fullSnapshot: BackupSnapshot,
        ledgerId: Int64,
        nowEpochMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) -> BackupSnapshot {
        let targetLedger = fullSnapshot.ledgers.first(where: { $0.id == ledgerId })
        let ledgerTxs = fullSnapshot.transactions.filter { $0.ledgerId == ledgerId }
        let ledgerMembers = fullSnapshot.ledgerMembers.filter { $0.ledgerId == ledgerId }
        let ledgerBudgets = fullSnapshot.budgets.filter { $0.ledgerId == ledgerId }
        let ledgerGoals = fullSnapshot.savingsGoals.filter { $0.ledgerId == ledgerId }
        let goalIds = Set(ledgerGoals.map(\.id))
        let ledgerContributions = fullSnapshot.savingsContributions.filter { goalIds.contains($0.goalId) }

        var referencedAccIds: Set<Int64> = []
        for tx in ledgerTxs {
            referencedAccIds.insert(tx.accountId)
            if let toId = tx.toAccountId { referencedAccIds.insert(toId) }
        }
        let relevantAccounts = fullSnapshot.accounts.filter { referencedAccIds.contains($0.id) }
        let relevantTombstones = fullSnapshot.tombstones.filter {
            $0.entityType == .transaction
                || $0.entityType == .ledgerMember
                || $0.entityType == .budget
                || $0.entityType == .savingsGoal
                || $0.entityType == .savingsContribution
        }

        return BackupSnapshot(
            schemaVersion: BackupSnapshot.currentSchemaVersion,
            appName: "Saifu",
            exportedAtEpochMs: nowEpochMs,
            budgetStartDay: fullSnapshot.budgetStartDay,
            accounts: relevantAccounts,
            categories: fullSnapshot.categories,
            budgets: ledgerBudgets,
            transactions: ledgerTxs,
            tags: fullSnapshot.tags,
            recurringRules: [],
            installmentPlans: [],
            ledgers: targetLedger.map { [$0] } ?? [],
            currencyRates: fullSnapshot.currencyRates,
            tombstones: relevantTombstones,
            attachments: [],
            savingsGoals: ledgerGoals,
            savingsContributions: ledgerContributions,
            ledgerMembers: ledgerMembers
        )
    }

    public static func mergeSharedLedgerSnapshot(
        localFull: BackupSnapshot,
        remoteRoom: BackupSnapshot,
        ledgerId: Int64,
        nowEpochMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) -> SnapshotMergeResult {
        let localRoom = extractSharedLedgerSnapshot(fullSnapshot: localFull, ledgerId: ledgerId, nowEpochMs: nowEpochMs)
        var normalizedRemote = remoteRoom
        normalizedRemote.ledgers = remoteRoom.ledgers.map {
            var copy = $0; copy.id = ledgerId; copy.isShared = true; return copy
        }
        normalizedRemote.transactions = remoteRoom.transactions.map {
            var copy = $0; copy.ledgerId = ledgerId; return copy
        }
        normalizedRemote.ledgerMembers = remoteRoom.ledgerMembers.map {
            var copy = $0; copy.ledgerId = ledgerId; return copy
        }
        normalizedRemote.budgets = remoteRoom.budgets.map {
            var copy = $0; copy.ledgerId = ledgerId; return copy
        }
        normalizedRemote.savingsGoals = remoteRoom.savingsGoals.map {
            var copy = $0; copy.ledgerId = ledgerId; return copy
        }

        let roomMerge = SnapshotMerger.merge(local: localRoom, remote: normalizedRemote, nowEpochMs: nowEpochMs)
        let mergedRoom = roomMerge.mergedSnapshot

        let otherLedgers = localFull.ledgers.filter { $0.id != ledgerId }
        let updatedLedger = mergedRoom.ledgers.first(where: { $0.id == ledgerId })
            ?? localFull.ledgers.first(where: { $0.id == ledgerId })
        let otherTransactions = localFull.transactions.filter { $0.ledgerId != ledgerId }
        let otherMembers = localFull.ledgerMembers.filter { $0.ledgerId != ledgerId }
        let otherBudgets = localFull.budgets.filter { $0.ledgerId != ledgerId }
        let otherGoals = localFull.savingsGoals.filter { $0.ledgerId != ledgerId }
        let localGoalIds = Set(localFull.savingsGoals.filter { $0.ledgerId == ledgerId }.map(\.id))
        let otherContributions = localFull.savingsContributions.filter { !localGoalIds.contains($0.goalId) }

        let localAccIds = Set(localFull.accounts.map(\.id))
        let fallbackAccountId = localFull.accounts.first(where: { !$0.isArchived })?.id
            ?? localFull.accounts.first?.id
            ?? 1
        let sanitizedRoomTxs: [Transaction] = mergedRoom.transactions.map { tx in
            var copy = tx
            if !localAccIds.contains(copy.accountId) { copy.accountId = fallbackAccountId }
            if let toId = copy.toAccountId, !localAccIds.contains(toId) { copy.toAccountId = fallbackAccountId }
            return copy
        }

        let otherTxIds = Set(otherTransactions.map(\.id))
        var nextId = max(otherTxIds.max() ?? 0, sanitizedRoomTxs.map(\.id).max() ?? 0) + 1
        let nonCollidingRoomTxs: [Transaction] = sanitizedRoomTxs.map { tx in
            guard otherTxIds.contains(tx.id) else { return tx }
            var copy = tx
            copy.id = nextId
            nextId += 1
            return copy
        }

        struct TKey: Hashable {
            let type: SyncEntityType
            let key: String
        }
        var tMap: [TKey: SyncTombstone] = [:]
        for t in (localFull.tombstones + mergedRoom.tombstones) {
            let k = TKey(type: t.entityType, key: t.entityKey)
            if let prev = tMap[k] {
                if t.deletedAtEpochMs > prev.deletedAtEpochMs { tMap[k] = t }
            } else {
                tMap[k] = t
            }
        }
        let sortedTombstones = tMap.values.sorted {
            if $0.entityType.rawValue != $1.entityType.rawValue {
                return $0.entityType.rawValue < $1.entityType.rawValue
            }
            return $0.entityKey < $1.entityKey
        }

        var combined = localFull
        combined.schemaVersion = BackupSnapshot.currentSchemaVersion
        combined.exportedAtEpochMs = nowEpochMs
        combined.ledgers = (otherLedgers + (updatedLedger.map { [$0] } ?? [])).sorted { $0.id < $1.id }
        combined.transactions = (otherTransactions + nonCollidingRoomTxs).sorted { $0.id < $1.id }
        combined.ledgerMembers = (otherMembers + mergedRoom.ledgerMembers).sorted { $0.id < $1.id }
        combined.budgets = (otherBudgets + mergedRoom.budgets).sorted { $0.id < $1.id }
        combined.savingsGoals = (otherGoals + mergedRoom.savingsGoals).sorted { $0.id < $1.id }
        combined.savingsContributions = (otherContributions + mergedRoom.savingsContributions).sorted { $0.id < $1.id }
        combined.tombstones = sortedTombstones

        return SnapshotMergeResult(mergedSnapshot: combined, summary: roomMerge.summary)
    }

    private static func resolveConvertedSplits(
        convertedTotal: Int64,
        originalTotal: Int64,
        splits: [TransactionSplit],
        fallbackMemberIds: [Int64]
    ) -> [TransactionSplit] {
        if splits.isEmpty {
            return buildEqualSplits(totalCents: convertedTotal, memberIds: fallbackMemberIds)
        }
        if convertedTotal == originalTotal && splits.reduce(Int64(0), { $0 + $1.amountCents }) == originalTotal {
            return splits
        }
        let totalSplit = max(splits.reduce(Int64(0), { $0 + $1.amountCents }), 1)
        let ratios = Dictionary(uniqueKeysWithValues: splits.map { ($0.memberId, Double($0.amountCents) / Double(totalSplit)) })
        return buildPercentageSplits(totalCents: convertedTotal, ratiosByMember: ratios)
    }
}
