import Foundation

/// Deterministic LWW (Last-Write-Wins via updatedAtEpochMs) + Tombstone incremental merge engine
/// for Schema v5 cross-platform WebDAV synchronization between Apple and Android clients.
public enum SnapshotMerger {

    public static func budgetSemanticKey(ledgerId: Int64, yearMonth: String, categoryId: Int64?) -> String {
        "\(ledgerId)|\(yearMonth)|\(categoryId.map(String.init) ?? "TOTAL")"
    }

    public static func normalizePortableAttachmentName(_ pathOrFileName: String) -> String {
        let trimmed = pathOrFileName
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .trimmingCharacters(in: CharacterSet(charactersIn: "/\\"))
        let afterSlash = trimmed.split(separator: "/").last.map(String.init) ?? trimmed
        return (afterSlash.split(separator: "\\").last.map(String.init) ?? afterSlash)
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }

    public static func extractAttachmentHash(_ pathOrFileName: String) -> String? {
        let base = normalizePortableAttachmentName(pathOrFileName)
        let parts = base.split(separator: ".", omittingEmptySubsequences: false)
        guard !parts.isEmpty, parts.count <= 3 else { return nil }
        let stem = String(parts[0])
        guard stem.count == 64 else { return nil }
        let hexChars = CharacterSet(charactersIn: "0123456789abcdefABCDEF")
        guard stem.unicodeScalars.allSatisfy({ hexChars.contains($0) }) else { return nil }
        let asciiAlnum = CharacterSet(charactersIn: "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ")
        for extPart in parts.dropFirst() {
            guard !extPart.isEmpty, extPart.unicodeScalars.allSatisfy({ asciiAlnum.contains($0) }) else {
                return nil
            }
        }
        return stem.lowercased()
    }

    public static func merge(
        local: BackupSnapshot,
        remote: BackupSnapshot,
        nowEpochMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) -> SnapshotMergeResult {
        let preferRemoteOnTie = remote.exportedAtEpochMs > local.exportedAtEpochMs

        struct TombstoneKey: Hashable {
            let entityType: SyncEntityType
            let entityKey: String
        }

        // 1. Union tombstones keeping the latest deletedAtEpochMs
        var tombstoneMap: [TombstoneKey: SyncTombstone] = [:]
        for t in (local.tombstones + remote.tombstones) {
            let k = TombstoneKey(entityType: t.entityType, entityKey: t.entityKey)
            if let prev = tombstoneMap[k] {
                if t.deletedAtEpochMs > prev.deletedAtEpochMs ||
                    (t.deletedAtEpochMs == prev.deletedAtEpochMs && prev.ledgerId == nil && t.ledgerId != nil) {
                    tombstoneMap[k] = t
                }
            } else {
                tombstoneMap[k] = t
            }
        }

        func isTombstoned(
            entityType: SyncEntityType,
            key: String,
            updatedAtEpochMs: Int64,
            entityLedgerId: Int64? = nil
        ) -> Bool {
            guard let tomb = tombstoneMap[TombstoneKey(entityType: entityType, entityKey: key)] else {
                return false
            }
            if let entityLedgerId = entityLedgerId,
               let tombLedgerId = tomb.ledgerId,
               tombLedgerId != entityLedgerId {
                return false
            }
            return tomb.deletedAtEpochMs >= updatedAtEpochMs
        }

        var addedFromRemote = 0
        var updatedFromRemote = 0
        var deletedByTombstone = 0
        var collisionReassigned = 0

        func mergeCollection<T: Equatable, S: Comparable>(
            entityType: SyncEntityType,
            localList: [T],
            remoteList: [T],
            keyOf: (T) -> String,
            updatedAtOf: (T) -> Int64,
            ledgerIdOf: ((T) -> Int64?)? = nil,
            sortBy: (T) -> S
        ) -> [T] {
            var localByKey: [String: T] = [:]
            for item in localList { localByKey[keyOf(item)] = item }
            var remoteByKey: [String: T] = [:]
            for item in remoteList { remoteByKey[keyOf(item)] = item }

            var allKeys: [String] = []
            var seen: Set<String> = []
            for k in localByKey.keys where seen.insert(k).inserted { allKeys.append(k) }
            for k in remoteByKey.keys where seen.insert(k).inserted { allKeys.append(k) }

            var merged: [T] = []
            for key in allKeys {
                let l = localByKey[key]
                let r = remoteByKey[key]
                let winner: T
                let winnerIsRemote: Bool
                if let l = l, let r = r {
                    let lTs = updatedAtOf(l)
                    let rTs = updatedAtOf(r)
                    if rTs > lTs {
                        winner = r
                        winnerIsRemote = true
                    } else if lTs > rTs {
                        winner = l
                        winnerIsRemote = false
                    } else {
                        winnerIsRemote = preferRemoteOnTie && (l != r)
                        winner = winnerIsRemote ? r : l
                    }
                } else if let r = r {
                    winner = r
                    winnerIsRemote = true
                } else if let l = l {
                    winner = l
                    winnerIsRemote = false
                } else {
                    continue
                }

                if isTombstoned(
                    entityType: entityType,
                    key: key,
                    updatedAtEpochMs: updatedAtOf(winner),
                    entityLedgerId: ledgerIdOf?(winner)
                ) {
                    deletedByTombstone += 1
                    continue
                }

                if winnerIsRemote {
                    if l == nil {
                        addedFromRemote += 1
                    } else if l != r {
                        updatedFromRemote += 1
                    }
                }
                merged.append(winner)
            }
            return merged.sorted { sortBy($0) < sortBy($1) }
        }

        struct MergedEntry<T> {
            let item: T
            let winnerIsRemote: Bool
            let originalId: Int64
        }

        func mergeAutoIncrementCollection<T: Equatable>(
            entityType: SyncEntityType,
            localList: [T],
            remoteList: [T],
            idOf: (T) -> Int64,
            createdAtOf: (T) -> Int64,
            updatedAtOf: (T) -> Int64,
            ledgerIdOf: ((T) -> Int64?)? = nil,
            isCollision: (T, T) -> Bool,
            withId: (T, Int64) -> T
        ) -> (entries: [MergedEntry<T>], remap: [Int64: Int64]) {
            var localById: [Int64: T] = [:]
            for item in localList { localById[idOf(item)] = item }
            var remoteById: [Int64: T] = [:]
            for item in remoteList { remoteById[idOf(item)] = item }

            let allIds = Set(localById.keys).union(remoteById.keys).sorted()
            var nextId: Int64 = (allIds.max() ?? 0) + 1
            var remap: [Int64: Int64] = [:]
            var results: [MergedEntry<T>] = []

            for id in allIds {
                let l = localById[id]
                let r = remoteById[id]
                if let l = l, let r = r {
                    let distinctOffline = createdAtOf(l) > 0
                        && createdAtOf(r) > 0
                        && createdAtOf(l) != createdAtOf(r)
                        && isCollision(l, r)

                    if distinctOffline {
                        if !isTombstoned(
                            entityType: entityType,
                            key: String(id),
                            updatedAtEpochMs: updatedAtOf(l),
                            entityLedgerId: ledgerIdOf?(l)
                        ) {
                            results.append(MergedEntry(item: l, winnerIsRemote: false, originalId: id))
                        } else {
                            deletedByTombstone += 1
                        }
                        if !isTombstoned(
                            entityType: entityType,
                            key: String(id),
                            updatedAtEpochMs: updatedAtOf(r),
                            entityLedgerId: ledgerIdOf?(r)
                        ) {
                            let assignedId = nextId
                            nextId += 1
                            remap[id] = assignedId
                            results.append(MergedEntry(item: withId(r, assignedId), winnerIsRemote: true, originalId: id))
                            addedFromRemote += 1
                            collisionReassigned += 1
                        } else {
                            deletedByTombstone += 1
                        }
                        continue
                    }

                    let lTs = updatedAtOf(l)
                    let rTs = updatedAtOf(r)
                    let winnerIsRemote: Bool
                    if rTs > lTs {
                        winnerIsRemote = true
                    } else if lTs > rTs {
                        winnerIsRemote = false
                    } else {
                        winnerIsRemote = preferRemoteOnTie && (l != r)
                    }
                    let winner = winnerIsRemote ? r : l
                    if isTombstoned(
                        entityType: entityType,
                        key: String(id),
                        updatedAtEpochMs: updatedAtOf(winner),
                        entityLedgerId: ledgerIdOf?(winner)
                    ) {
                        deletedByTombstone += 1
                        continue
                    }
                    if winnerIsRemote && l != r {
                        updatedFromRemote += 1
                    }
                    results.append(MergedEntry(item: winner, winnerIsRemote: winnerIsRemote, originalId: id))
                } else if let single = l ?? r {
                    let isRemote = (l == nil)
                    if isTombstoned(
                        entityType: entityType,
                        key: String(id),
                        updatedAtEpochMs: updatedAtOf(single),
                        entityLedgerId: ledgerIdOf?(single)
                    ) {
                        deletedByTombstone += 1
                        continue
                    }
                    if isRemote {
                        addedFromRemote += 1
                    }
                    results.append(MergedEntry(item: single, winnerIsRemote: isRemote, originalId: id))
                }
            }
            return (results.sorted { idOf($0.item) < idOf($1.item) }, remap)
        }

        // 2. Merge categories, tags, currency rates
        let mergedCategories = mergeCollection(
            entityType: .category,
            localList: local.categories,
            remoteList: remote.categories,
            keyOf: { String($0.id) },
            updatedAtOf: { $0.updatedAtEpochMs },
            sortBy: { $0.id }
        )

        let mergedTags = mergeCollection(
            entityType: .tag,
            localList: local.tags,
            remoteList: remote.tags,
            keyOf: { String($0.id) },
            updatedAtOf: { $0.updatedAtEpochMs },
            sortBy: { $0.id }
        )

        let mergedCurrencyRates = mergeCollection(
            entityType: .currencyRate,
            localList: local.currencyRates,
            remoteList: remote.currencyRates,
            keyOf: { $0.currencyCode.uppercased() },
            updatedAtOf: { $0.updatedAtEpochMs },
            sortBy: { $0.currencyCode }
        )

        // 3. Merge ledgers (detect offline collisions on non-default user ledgers)
        let (ledgerEntries, remoteLedgerIdRemap) = mergeAutoIncrementCollection(
            entityType: .ledger,
            localList: local.ledgers,
            remoteList: remote.ledgers,
            idOf: { $0.id },
            createdAtOf: { $0.createdAtEpochMs },
            updatedAtOf: { $0.updatedAtEpochMs },
            isCollision: { l, r in
                let bothDefaultSeed = l.id == Transaction.defaultLedgerId && (l.isDefault || r.isDefault)
                let lCode = l.sharedRoomCode?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                let rCode = r.sharedRoomCode?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                let sameRoom = !lCode.isEmpty && lCode.caseInsensitiveCompare(rCode) == .orderedSame
                return !bothDefaultSeed && !sameRoom
            },
            withId: { item, newId in
                var copy = item
                copy.id = newId
                copy.isDefault = false
                return copy
            }
        )
        let mergedLedgers = ledgerEntries.map(\.item)

        // 4. Merge accounts (detect offline collisions on user accounts; defer balance reconciliation)
        let (accountEntries, remoteAccountIdRemap) = mergeAutoIncrementCollection(
            entityType: .account,
            localList: local.accounts,
            remoteList: remote.accounts,
            idOf: { $0.id },
            createdAtOf: { $0.createdAtEpochMs },
            updatedAtOf: { $0.updatedAtEpochMs },
            isCollision: { l, r in
                let bothDefaultSeed = (1...5).contains(l.id)
                    && l.type == r.type
                    && l.currencyCode.caseInsensitiveCompare(r.currencyCode) == .orderedSame
                return !bothDefaultSeed
            },
            withId: { item, newId in
                var copy = item
                copy.id = newId
                return copy
            }
        )

        // Cascade ledger & account remaps to remote entities
        let remappedRemoteRules: [RecurringRule] = remote.recurringRules.map { rule in
            var copy = rule
            copy.ledgerId = remoteLedgerIdRemap[rule.ledgerId] ?? rule.ledgerId
            copy.accountId = remoteAccountIdRemap[rule.accountId] ?? rule.accountId
            if let toId = rule.toAccountId {
                copy.toAccountId = remoteAccountIdRemap[toId] ?? toId
            }
            return copy
        }
        let remappedRemotePlans: [InstallmentPlan] = remote.installmentPlans.map { plan in
            var copy = plan
            copy.ledgerId = remoteLedgerIdRemap[plan.ledgerId] ?? plan.ledgerId
            copy.accountId = remoteAccountIdRemap[plan.accountId] ?? plan.accountId
            return copy
        }
        let remappedRemoteGoals: [SavingsGoal] = remote.savingsGoals.map { goal in
            var copy = goal
            copy.ledgerId = remoteLedgerIdRemap[goal.ledgerId] ?? goal.ledgerId
            if let linkedId = goal.linkedAccountId {
                copy.linkedAccountId = remoteAccountIdRemap[linkedId] ?? linkedId
            }
            return copy
        }
        let remappedRemoteMembers: [LedgerMember] = remote.ledgerMembers.map { member in
            var copy = member
            copy.ledgerId = remoteLedgerIdRemap[member.ledgerId] ?? member.ledgerId
            return copy
        }
        let remappedRemoteBudgets: [Budget] = remote.budgets.map { budget in
            var copy = budget
            copy.ledgerId = remoteLedgerIdRemap[budget.ledgerId] ?? budget.ledgerId
            return copy
        }

        // 5. Merge recurring rules, installment plans, savings goals, contributions, ledger members
        let (ruleEntries, remoteRuleIdRemap) = mergeAutoIncrementCollection(
            entityType: .recurringRule,
            localList: local.recurringRules,
            remoteList: remappedRemoteRules,
            idOf: { $0.id },
            createdAtOf: { $0.createdAtEpochMs },
            updatedAtOf: { $0.updatedAtEpochMs },
            ledgerIdOf: { $0.ledgerId },
            isCollision: { _, _ in true },
            withId: { item, newId in var c = item; c.id = newId; return c }
        )
        let mergedRecurringRules = ruleEntries.map(\.item)

        let (planEntries, remotePlanIdRemap) = mergeAutoIncrementCollection(
            entityType: .installmentPlan,
            localList: local.installmentPlans,
            remoteList: remappedRemotePlans,
            idOf: { $0.id },
            createdAtOf: { $0.createdAtEpochMs },
            updatedAtOf: { $0.updatedAtEpochMs },
            ledgerIdOf: { $0.ledgerId },
            isCollision: { _, _ in true },
            withId: { item, newId in var c = item; c.id = newId; return c }
        )
        let mergedInstallmentPlans = planEntries.map(\.item)

        let (goalEntries, remoteGoalIdRemap) = mergeAutoIncrementCollection(
            entityType: .savingsGoal,
            localList: local.savingsGoals,
            remoteList: remappedRemoteGoals,
            idOf: { $0.id },
            createdAtOf: { $0.createdAtEpochMs },
            updatedAtOf: { $0.updatedAtEpochMs },
            ledgerIdOf: { $0.ledgerId },
            isCollision: { _, _ in true },
            withId: { item, newId in var c = item; c.id = newId; return c }
        )

        let remappedRemoteContributions: [SavingsContribution] = remote.savingsContributions.map { c in
            var copy = c
            copy.goalId = remoteGoalIdRemap[c.goalId] ?? c.goalId
            return copy
        }
        var goalLedgerById: [Int64: Int64] = [:]
        for g in local.savingsGoals { goalLedgerById[g.id] = g.ledgerId }
        for g in remappedRemoteGoals where goalLedgerById[g.id] == nil { goalLedgerById[g.id] = g.ledgerId }
        for entry in goalEntries { goalLedgerById[entry.item.id] = entry.item.ledgerId }

        let (contribEntries, _) = mergeAutoIncrementCollection(
            entityType: .savingsContribution,
            localList: local.savingsContributions,
            remoteList: remappedRemoteContributions,
            idOf: { $0.id },
            createdAtOf: { $0.createdAtEpochMs },
            updatedAtOf: { $0.updatedAtEpochMs },
            ledgerIdOf: { goalLedgerById[$0.goalId] },
            isCollision: { _, _ in true },
            withId: { item, newId in var c = item; c.id = newId; return c }
        )
        let mergedSavingsContributions = contribEntries.map(\.item)

        // Reconcile manual SavingsGoal.savedAmountCents from merged contributions
        var localGoalContribSums: [Int64: Int64] = [:]
        for c in local.savingsContributions { localGoalContribSums[c.goalId, default: 0] += c.amountCents }
        var remoteGoalContribSums: [Int64: Int64] = [:]
        for c in remote.savingsContributions { remoteGoalContribSums[c.goalId, default: 0] += c.amountCents }
        var mergedGoalContribSums: [Int64: Int64] = [:]
        for c in mergedSavingsContributions { mergedGoalContribSums[c.goalId, default: 0] += c.amountCents }

        let mergedSavingsGoals: [SavingsGoal] = goalEntries.map { entry in
            var goal = entry.item
            if goal.linkedAccountId == nil, let mergedSum = mergedGoalContribSums[goal.id] {
                let winnerSideSum = entry.winnerIsRemote
                    ? (remoteGoalContribSums[entry.originalId] ?? 0)
                    : (localGoalContribSums[entry.originalId] ?? 0)
                let winnerBase = max(goal.savedAmountCents - winnerSideSum, 0)
                goal.savedAmountCents = max(winnerBase + mergedSum, 0)
            }
            return goal
        }

        let (memberEntries, remoteMemberIdRemap) = mergeAutoIncrementCollection(
            entityType: .ledgerMember,
            localList: local.ledgerMembers,
            remoteList: remappedRemoteMembers,
            idOf: { $0.id },
            createdAtOf: { $0.createdAtEpochMs },
            updatedAtOf: { $0.updatedAtEpochMs },
            ledgerIdOf: { $0.ledgerId },
            isCollision: { l, r in
                let sameName = l.name.trimmingCharacters(in: .whitespacesAndNewlines)
                    .caseInsensitiveCompare(r.name.trimmingCharacters(in: .whitespacesAndNewlines)) == .orderedSame
                return !(l.ledgerId == r.ledgerId && sameName)
            },
            withId: { item, newId in var c = item; c.id = newId; return c }
        )
        let mergedLedgerMembers = memberEntries.map(\.item)

        // 6. Merge budgets by semantic key
        let rawMergedBudgets = mergeCollection(
            entityType: .budget,
            localList: local.budgets,
            remoteList: remappedRemoteBudgets,
            keyOf: { budgetSemanticKey(ledgerId: $0.ledgerId, yearMonth: $0.yearMonth, categoryId: $0.categoryId) },
            updatedAtOf: { $0.updatedAtEpochMs },
            ledgerIdOf: { $0.ledgerId },
            sortBy: { budgetSemanticKey(ledgerId: $0.ledgerId, yearMonth: $0.yearMonth, categoryId: $0.categoryId) }
        )
        var usedBudgetIds: Set<Int64> = []
        var nextBudgetId: Int64 = (rawMergedBudgets.map(\.id).max() ?? 0) + 1
        let mergedBudgets: [Budget] = rawMergedBudgets.map { b in
            if b.id > 0 && usedBudgetIds.insert(b.id).inserted {
                return b
            }
            var copy = b
            copy.id = nextBudgetId
            usedBudgetIds.insert(nextBudgetId)
            nextBudgetId += 1
            return copy
        }

        // 7. Merge transactions with offline ID-collision detection, FK cascade, & externalId dedup
        let remappedRemoteTransactions: [Transaction] = remote.transactions.map { tx in
            var copy = tx
            copy.ledgerId = remoteLedgerIdRemap[tx.ledgerId] ?? tx.ledgerId
            copy.accountId = remoteAccountIdRemap[tx.accountId] ?? tx.accountId
            if let toId = tx.toAccountId { copy.toAccountId = remoteAccountIdRemap[toId] ?? toId }
            if let rAcc = tx.reimbursedAccountId { copy.reimbursedAccountId = remoteAccountIdRemap[rAcc] ?? rAcc }
            if let ruleId = tx.recurringRuleId { copy.recurringRuleId = remoteRuleIdRemap[ruleId] ?? ruleId }
            if let planId = tx.installmentPlanId { copy.installmentPlanId = remotePlanIdRemap[planId] ?? planId }
            if let payerId = tx.paidByMemberId { copy.paidByMemberId = remoteMemberIdRemap[payerId] ?? payerId }
            if !tx.splits.isEmpty && !remoteMemberIdRemap.isEmpty {
                copy.splits = tx.splits.map { s in
                    var sc = s
                    sc.memberId = remoteMemberIdRemap[s.memberId] ?? s.memberId
                    return sc
                }
            }
            return copy
        }

        struct TxCandidate {
            var tx: Transaction
            let fromRemote: Bool
        }

        var localTxById: [Int64: Transaction] = [:]
        for tx in local.transactions { localTxById[tx.id] = tx }
        var remoteTxById: [Int64: Transaction] = [:]
        for tx in remappedRemoteTransactions { remoteTxById[tx.id] = tx }

        let allTxIds = Set(localTxById.keys).union(remoteTxById.keys).sorted()
        var nextTxId: Int64 = (allTxIds.max() ?? 0) + 1
        var remoteTxIdRemap: [Int64: Int64] = [:]
        var txCandidates: [TxCandidate] = []

        for id in allTxIds {
            let l = localTxById[id]
            let r = remoteTxById[id]

            if let l = l, let r = r {
                let lExt = l.externalId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                let rExt = r.externalId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                let sameExternalId = !lExt.isEmpty && lExt == rExt
                let distinctOfflineCreation = !sameExternalId
                    && l.createdAtEpochMs > 0
                    && r.createdAtEpochMs > 0
                    && l.createdAtEpochMs != r.createdAtEpochMs

                if distinctOfflineCreation {
                    if !isTombstoned(
                        entityType: .transaction,
                        key: String(id),
                        updatedAtEpochMs: l.updatedAtEpochMs,
                        entityLedgerId: l.ledgerId
                    ) {
                        txCandidates.append(TxCandidate(tx: l, fromRemote: false))
                    } else {
                        deletedByTombstone += 1
                    }
                    if !isTombstoned(
                        entityType: .transaction,
                        key: String(id),
                        updatedAtEpochMs: r.updatedAtEpochMs,
                        entityLedgerId: r.ledgerId
                    ) {
                        var reassigned = r
                        let assignedId = nextTxId
                        reassigned.id = assignedId
                        nextTxId += 1
                        remoteTxIdRemap[id] = assignedId
                        txCandidates.append(TxCandidate(tx: reassigned, fromRemote: true))
                        addedFromRemote += 1
                        collisionReassigned += 1
                    } else {
                        deletedByTombstone += 1
                    }
                    continue
                }

                let winnerIsRemote: Bool
                if r.updatedAtEpochMs > l.updatedAtEpochMs {
                    winnerIsRemote = true
                } else if l.updatedAtEpochMs > r.updatedAtEpochMs {
                    winnerIsRemote = false
                } else {
                    winnerIsRemote = preferRemoteOnTie && (l != r)
                }
                let winner = winnerIsRemote ? r : l
                if isTombstoned(
                    entityType: .transaction,
                    key: String(id),
                    updatedAtEpochMs: winner.updatedAtEpochMs,
                    entityLedgerId: winner.ledgerId
                ) {
                    deletedByTombstone += 1
                    continue
                }
                if winnerIsRemote && l != r {
                    updatedFromRemote += 1
                }
                txCandidates.append(TxCandidate(tx: winner, fromRemote: winnerIsRemote))
            } else if let single = l ?? r {
                let isRemote = (l == nil)
                if isTombstoned(
                    entityType: .transaction,
                    key: String(id),
                    updatedAtEpochMs: single.updatedAtEpochMs,
                    entityLedgerId: single.ledgerId
                ) {
                    deletedByTombstone += 1
                    continue
                }
                if isRemote {
                    addedFromRemote += 1
                }
                txCandidates.append(TxCandidate(tx: single, fromRemote: isRemote))
            }
        }

        // Cascade reassigned remote transaction IDs onto remote refund/reimbursement relatedTransactionId
        if !remoteTxIdRemap.isEmpty {
            for idx in txCandidates.indices {
                if txCandidates[idx].fromRemote,
                   let relId = txCandidates[idx].tx.relatedTransactionId,
                   let newRelId = remoteTxIdRemap[relId] {
                    txCandidates[idx].tx.relatedTransactionId = newRelId
                }
            }
        }

        // Deduplicate by non-blank externalId (keep newer updatedAtEpochMs; respect preferRemoteOnTie on tie)
        var seenExternal: Set<String> = []
        var dedupedTxs: [Transaction] = []
        let orderedCandidates = txCandidates.sorted { lhs, rhs in
            if lhs.tx.updatedAtEpochMs != rhs.tx.updatedAtEpochMs {
                return lhs.tx.updatedAtEpochMs > rhs.tx.updatedAtEpochMs
            }
            if lhs.fromRemote != rhs.fromRemote {
                return preferRemoteOnTie ? lhs.fromRemote : !lhs.fromRemote
            }
            return lhs.tx.id < rhs.tx.id
        }
        for candidate in orderedCandidates {
            let tx = candidate.tx
            let ext = tx.externalId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            if ext.isEmpty {
                dedupedTxs.append(tx)
            } else if seenExternal.insert(ext).inserted {
                dedupedTxs.append(tx)
            }
        }
        let mergedTransactions: [Transaction] = dedupedTxs
            .map { tx in
                guard !tx.attachmentPaths.isEmpty else { return tx }
                var copy = tx
                var seenPaths: Set<String> = []
                copy.attachmentPaths = tx.attachmentPaths
                    .map { normalizePortableAttachmentName($0) }
                    .filter { seenPaths.insert($0).inserted }
                return copy
            }
            .sorted { $0.id < $1.id }

        // 8. Deterministically reconcile account balances using currency-aware deltas
        let mergedRatesByCode = Dictionary(mergedCurrencyRates.map { ($0.currencyCode.uppercased(), $0) }, uniquingKeysWith: { _, last in last })
        var localRatesByCode = mergedRatesByCode
        for r in local.currencyRates { localRatesByCode[r.currencyCode.uppercased()] = r }
        var remoteRatesByCode = mergedRatesByCode
        for r in remote.currencyRates { remoteRatesByCode[r.currencyCode.uppercased()] = r }

        let localAccountsById = Dictionary(local.accounts.map { ($0.id, $0) }, uniquingKeysWith: { _, last in last })
        let remoteAccountsById = Dictionary(remote.accounts.map { ($0.id, $0) }, uniquingKeysWith: { _, last in last })
        let mergedAccountsById = Dictionary(accountEntries.map { ($0.item.id, $0.item) }, uniquingKeysWith: { _, last in last })

        let localTxDeltas = computeAccountDeltas(local.transactions, accountsById: localAccountsById, rates: localRatesByCode)
        let remoteTxDeltas = computeAccountDeltas(remote.transactions, accountsById: remoteAccountsById, rates: remoteRatesByCode)
        let mergedTxDeltas = computeAccountDeltas(mergedTransactions, accountsById: mergedAccountsById, rates: mergedRatesByCode)

        let mergedAccounts: [Account] = accountEntries.map { entry in
            var reconciled = entry.item
            let winnerSideDelta = entry.winnerIsRemote
                ? (remoteTxDeltas[entry.originalId] ?? 0)
                : (localTxDeltas[entry.originalId] ?? 0)
            let winnerBaseBalance = reconciled.balanceCents - winnerSideDelta
            reconciled.balanceCents = winnerBaseBalance + (mergedTxDeltas[reconciled.id] ?? 0)
            return reconciled
        }.sorted { $0.id < $1.id }

        // 9. Merge attachment manifests & prune unreferenced manifests cleanly
        let referencedHashes = Set(
            mergedTransactions
                .flatMap(\.attachmentPaths)
                .compactMap { extractAttachmentHash($0) }
        )

        var localManifestByHash: [String: AttachmentManifestItem] = [:]
        for item in local.attachments { localManifestByHash[item.sha256.lowercased()] = item }
        var remoteManifestByHash: [String: AttachmentManifestItem] = [:]
        for item in remote.attachments { remoteManifestByHash[item.sha256.lowercased()] = item }

        var mergedAttachments: [AttachmentManifestItem] = []
        let allHashes = Set(localManifestByHash.keys).union(remoteManifestByHash.keys)
        for hash in allHashes.sorted() {
            if !referencedHashes.contains(hash) { continue }
            let lItem = localManifestByHash[hash]
            let rItem = remoteManifestByHash[hash]
            let chosen: AttachmentManifestItem
            if let lItem = lItem, let rItem = rItem {
                chosen = rItem.updatedAtEpochMs > lItem.updatedAtEpochMs ? rItem : lItem
            } else {
                chosen = lItem ?? rItem!
            }
            mergedAttachments.append(AttachmentManifestItem(
                sha256: hash,
                fileName: normalizePortableAttachmentName(chosen.fileName),
                sizeBytes: chosen.sizeBytes,
                updatedAtEpochMs: chosen.updatedAtEpochMs
            ))
        }

        let requiredUploadHashes = referencedHashes.filter {
            localManifestByHash[$0] != nil && remoteManifestByHash[$0] == nil
        }
        let requiredDownloadHashes = referencedHashes.filter {
            remoteManifestByHash[$0] != nil && localManifestByHash[$0] == nil
        }

        let mergedBudgetStartDay = remote.exportedAtEpochMs > local.exportedAtEpochMs
            ? remote.budgetStartDay
            : local.budgetStartDay

        let sortedTombstones = tombstoneMap.values.sorted {
            if $0.entityType.rawValue != $1.entityType.rawValue {
                return $0.entityType.rawValue < $1.entityType.rawValue
            }
            return $0.entityKey < $1.entityKey
        }

        let mergedSnapshot = BackupSnapshot(
            schemaVersion: BackupSnapshot.currentSchemaVersion,
            appName: "Saifu",
            exportedAtEpochMs: max(nowEpochMs, max(local.exportedAtEpochMs, remote.exportedAtEpochMs)),
            budgetStartDay: BudgetCycleCalculator.normalizeStartDay(mergedBudgetStartDay),
            accounts: mergedAccounts,
            categories: mergedCategories,
            budgets: mergedBudgets,
            transactions: mergedTransactions,
            tags: mergedTags,
            recurringRules: mergedRecurringRules,
            installmentPlans: mergedInstallmentPlans,
            ledgers: mergedLedgers,
            currencyRates: mergedCurrencyRates,
            tombstones: sortedTombstones,
            attachments: mergedAttachments,
            savingsGoals: mergedSavingsGoals,
            savingsContributions: mergedSavingsContributions,
            ledgerMembers: mergedLedgerMembers
        )

        return SnapshotMergeResult(
            mergedSnapshot: mergedSnapshot,
            summary: SnapshotMergeSummary(
                addedFromRemoteCount: addedFromRemote,
                updatedFromRemoteCount: updatedFromRemote,
                deletedByTombstoneCount: deletedByTombstone,
                collisionReassignedCount: collisionReassigned,
                requiredUploadAttachmentHashes: requiredUploadHashes,
                requiredDownloadAttachmentHashes: requiredDownloadHashes
            )
        )
    }

    internal static func computeAccountDeltas(
        _ transactions: [Transaction],
        accountsById: [Int64: Account] = [:],
        rates: [String: CurrencyRate] = [:]
    ) -> [Int64: Int64] {
        var deltas: [Int64: Int64] = [:]
        for tx in transactions {
            for (accountId, delta) in BalanceDeltaCalculator.deltasForInsert(
                tx,
                accountsById: accountsById,
                rates: rates
            ) {
                deltas[accountId, default: 0] += delta
            }
        }
        return deltas
    }
}
