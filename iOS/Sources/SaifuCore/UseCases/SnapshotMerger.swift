import Foundation

/// Deterministic LWW (Last-Write-Wins via updatedAtEpochMs) + Tombstone incremental merge engine
/// for Schema v4 cross-platform WebDAV synchronization between Apple and Android clients.
public enum SnapshotMerger {

    public static func budgetSemanticKey(ledgerId: Int64, yearMonth: String, categoryId: Int64?) -> String {
        "\(ledgerId)|\(yearMonth)|\(categoryId.map(String.init) ?? "TOTAL")"
    }

    public static func normalizePortableAttachmentName(_ pathOrFileName: String) -> String {
        let trimmed = pathOrFileName.trimmingCharacters(in: .whitespacesAndNewlines)
        let afterSlash = trimmed.split(separator: "/").last.map(String.init) ?? trimmed
        return afterSlash.split(separator: "\\").last.map(String.init) ?? afterSlash
    }

    public static func extractAttachmentHash(_ pathOrFileName: String) -> String? {
        let base = normalizePortableAttachmentName(pathOrFileName)
        let stem: String
        if let dotIdx = base.firstIndex(of: ".") {
            stem = String(base[..<dotIdx])
        } else {
            stem = base
        }
        guard stem.count == 64 else { return nil }
        let hexChars = CharacterSet(charactersIn: "0123456789abcdefABCDEF")
        guard stem.unicodeScalars.allSatisfy({ hexChars.contains($0) }) else { return nil }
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
                if t.deletedAtEpochMs > prev.deletedAtEpochMs {
                    tombstoneMap[k] = t
                }
            } else {
                tombstoneMap[k] = t
            }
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
            sortBy: (T) -> S
        ) -> [T] {
            var localByKey: [String: T] = [:]
            for item in localList { localByKey[keyOf(item)] = item }
            var remoteByKey: [String: T] = [:]
            for item in remoteList { remoteByKey[keyOf(item)] = item }

            var allKeys: [String] = []
            var seen: Set<String> = []
            for k in localByKey.keys {
                if seen.insert(k).inserted { allKeys.append(k) }
            }
            for k in remoteByKey.keys {
                if seen.insert(k).inserted { allKeys.append(k) }
            }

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

                if let tomb = tombstoneMap[TombstoneKey(entityType: entityType, entityKey: key)],
                   tomb.deletedAtEpochMs >= updatedAtOf(winner) {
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

        // 2. Merge core collections
        let mergedLedgers = mergeCollection(
            entityType: .ledger,
            localList: local.ledgers,
            remoteList: remote.ledgers,
            keyOf: { String($0.id) },
            updatedAtOf: { $0.updatedAtEpochMs },
            sortBy: { $0.id }
        )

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

        let mergedRecurringRules = mergeCollection(
            entityType: .recurringRule,
            localList: local.recurringRules,
            remoteList: remote.recurringRules,
            keyOf: { String($0.id) },
            updatedAtOf: { $0.updatedAtEpochMs },
            sortBy: { $0.id }
        )

        let mergedInstallmentPlans = mergeCollection(
            entityType: .installmentPlan,
            localList: local.installmentPlans,
            remoteList: remote.installmentPlans,
            keyOf: { String($0.id) },
            updatedAtOf: { $0.updatedAtEpochMs },
            sortBy: { $0.id }
        )

        let mergedSavingsGoals = mergeCollection(
            entityType: .savingsGoal,
            localList: local.savingsGoals,
            remoteList: remote.savingsGoals,
            keyOf: { String($0.id) },
            updatedAtOf: { $0.updatedAtEpochMs },
            sortBy: { $0.id }
        )

        let mergedSavingsContributions = mergeCollection(
            entityType: .savingsContribution,
            localList: local.savingsContributions,
            remoteList: remote.savingsContributions,
            keyOf: { String($0.id) },
            updatedAtOf: { $0.updatedAtEpochMs },
            sortBy: { $0.id }
        )

        let mergedLedgerMembers = mergeCollection(
            entityType: .ledgerMember,
            localList: local.ledgerMembers,
            remoteList: remote.ledgerMembers,
            keyOf: { String($0.id) },
            updatedAtOf: { $0.updatedAtEpochMs },
            sortBy: { $0.id }
        )

        // 3. Merge budgets by semantic key
        let rawMergedBudgets = mergeCollection(
            entityType: .budget,
            localList: local.budgets,
            remoteList: remote.budgets,
            keyOf: { budgetSemanticKey(ledgerId: $0.ledgerId, yearMonth: $0.yearMonth, categoryId: $0.categoryId) },
            updatedAtOf: { $0.updatedAtEpochMs },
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

        // 4. Merge transactions with offline ID-collision detection & externalId dedup
        var localTxById: [Int64: Transaction] = [:]
        for tx in local.transactions { localTxById[tx.id] = tx }
        var remoteTxById: [Int64: Transaction] = [:]
        for tx in remote.transactions { remoteTxById[tx.id] = tx }

        let allTxIds = Set(localTxById.keys).union(remoteTxById.keys).sorted()
        var nextTxId: Int64 = (allTxIds.max() ?? 0) + 1
        var txCandidates: [Transaction] = []

        for id in allTxIds {
            let l = localTxById[id]
            let r = remoteTxById[id]
            let tomb = tombstoneMap[TombstoneKey(entityType: .transaction, entityKey: String(id))]

            if let l = l, let r = r {
                let lExt = l.externalId?.trimmingCharacters(in: .whitespacesAndNewlines)
                let rExt = r.externalId?.trimmingCharacters(in: .whitespacesAndNewlines)
                let sameExternalId = !(lExt ?? "").isEmpty && lExt == rExt
                let distinctOfflineCreation = !sameExternalId
                    && l.createdAtEpochMs > 0
                    && r.createdAtEpochMs > 0
                    && l.createdAtEpochMs != r.createdAtEpochMs

                if distinctOfflineCreation {
                    if tomb == nil || tomb!.deletedAtEpochMs < l.updatedAtEpochMs {
                        txCandidates.append(l)
                    } else {
                        deletedByTombstone += 1
                    }
                    var reassigned = r
                    reassigned.id = nextTxId
                    nextTxId += 1
                    txCandidates.append(reassigned)
                    addedFromRemote += 1
                    collisionReassigned += 1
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
                if let tomb = tomb, tomb.deletedAtEpochMs >= winner.updatedAtEpochMs {
                    deletedByTombstone += 1
                    continue
                }
                if winnerIsRemote && l != r {
                    updatedFromRemote += 1
                }
                txCandidates.append(winner)
            } else if let single = l ?? r {
                let isRemote = (l == nil)
                if let tomb = tomb, tomb.deletedAtEpochMs >= single.updatedAtEpochMs {
                    deletedByTombstone += 1
                    continue
                }
                if isRemote {
                    addedFromRemote += 1
                }
                txCandidates.append(single)
            }
        }

        // Deduplicate by non-blank externalId (keep newer updatedAtEpochMs)
        var seenExternal: Set<String> = []
        var dedupedTxs: [Transaction] = []
        for tx in txCandidates.sorted(by: { $0.updatedAtEpochMs > $1.updatedAtEpochMs }) {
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

        // 5. Merge accounts & reconcile balanceCents from merged transactions
        let localTxDeltas = computeAccountDeltas(local.transactions)
        let remoteTxDeltas = computeAccountDeltas(remote.transactions)
        let mergedTxDeltas = computeAccountDeltas(mergedTransactions)

        var localAccById: [Int64: Account] = [:]
        for a in local.accounts { localAccById[a.id] = a }
        var remoteAccById: [Int64: Account] = [:]
        for a in remote.accounts { remoteAccById[a.id] = a }

        let allAccIds = Set(localAccById.keys).union(remoteAccById.keys).sorted()
        var mergedAccounts: [Account] = []

        for id in allAccIds {
            let l = localAccById[id]
            let r = remoteAccById[id]
            let winner: Account
            let winnerIsRemote: Bool
            if let l = l, let r = r {
                if r.updatedAtEpochMs > l.updatedAtEpochMs {
                    winnerIsRemote = true
                    winner = r
                } else if l.updatedAtEpochMs > r.updatedAtEpochMs {
                    winnerIsRemote = false
                    winner = l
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

            if let tomb = tombstoneMap[TombstoneKey(entityType: .account, entityKey: String(id))],
               tomb.deletedAtEpochMs >= winner.updatedAtEpochMs {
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

            let winnerSideDelta = winnerIsRemote ? (remoteTxDeltas[id] ?? 0) : (localTxDeltas[id] ?? 0)
            let winnerBaseBalance = winner.balanceCents - winnerSideDelta
            var reconciled = winner
            reconciled.balanceCents = winnerBaseBalance + (mergedTxDeltas[id] ?? 0)
            mergedAccounts.append(reconciled)
        }

        // 6. Merge attachment manifests & compute upload/download diff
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
            if !referencedHashes.isEmpty && !referencedHashes.contains(hash) { continue }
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
            accounts: mergedAccounts.sorted { $0.id < $1.id },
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

    private static func computeAccountDeltas(_ transactions: [Transaction]) -> [Int64: Int64] {
        var deltas: [Int64: Int64] = [:]
        for tx in transactions {
            for (accountId, delta) in BalanceDeltaCalculator.deltasForInsert(tx) {
                deltas[accountId, default: 0] += delta
            }
        }
        return deltas
    }
}
