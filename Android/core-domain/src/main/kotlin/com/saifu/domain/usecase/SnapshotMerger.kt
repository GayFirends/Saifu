package com.saifu.domain.usecase

import com.saifu.domain.model.Account
import com.saifu.domain.model.AttachmentManifestItem
import com.saifu.domain.model.BackupSnapshot
import com.saifu.domain.model.Budget
import com.saifu.domain.model.Category
import com.saifu.domain.model.CurrencyRate
import com.saifu.domain.model.InstallmentPlan
import com.saifu.domain.model.Ledger
import com.saifu.domain.model.RecurringRule
import com.saifu.domain.model.SnapshotMergeResult
import com.saifu.domain.model.SnapshotMergeSummary
import com.saifu.domain.model.SyncEntityType
import com.saifu.domain.model.SyncTombstone
import com.saifu.domain.model.Tag
import com.saifu.domain.model.Transaction

/**
 * Deterministic LWW (Last-Write-Wins via updatedAtEpochMs) + Tombstone incremental merge engine
 * for Schema v4 cross-platform WebDAV synchronization between Android and Apple clients.
 */
object SnapshotMerger {

    private val SHA256_FILENAME_REGEX = Regex("^([0-9a-fA-F]{64})(?:\\.[a-zA-Z0-9]+)?$")

    fun budgetSemanticKey(ledgerId: Long, yearMonth: String, categoryId: Long?): String {
        return "$ledgerId|$yearMonth|${categoryId ?: "TOTAL"}"
    }

    fun extractAttachmentHash(pathOrFileName: String): String? {
        val base = pathOrFileName.substringAfterLast('/').substringAfterLast('\\').trim()
        val match = SHA256_FILENAME_REGEX.matchEntire(base) ?: return null
        return match.groupValues[1].lowercase()
    }

    fun normalizePortableAttachmentName(pathOrFileName: String): String {
        return pathOrFileName.substringAfterLast('/').substringAfterLast('\\').trim()
    }

    fun merge(
        local: BackupSnapshot,
        remote: BackupSnapshot,
        nowEpochMs: Long = System.currentTimeMillis()
    ): SnapshotMergeResult {
        val preferRemoteOnTie = remote.exportedAtEpochMs > local.exportedAtEpochMs

        // 1. Union tombstones keeping the latest deletedAtEpochMs for each (entityType, entityKey)
        val tombstoneMap = linkedMapOf<Pair<SyncEntityType, String>, SyncTombstone>()
        for (t in local.tombstones + remote.tombstones) {
            val k = t.entityType to t.entityKey
            val prev = tombstoneMap[k]
            if (prev == null || t.deletedAtEpochMs > prev.deletedAtEpochMs) {
                tombstoneMap[k] = t
            }
        }

        var addedFromRemote = 0
        var updatedFromRemote = 0
        var deletedByTombstone = 0
        var collisionReassigned = 0

        fun <T> mergeCollection(
            entityType: SyncEntityType,
            localList: List<T>,
            remoteList: List<T>,
            keyOf: (T) -> String,
            updatedAtOf: (T) -> Long,
            sortSelector: (T) -> Comparable<*>
        ): List<T> {
            val localByKey = localList.associateBy(keyOf)
            val remoteByKey = remoteList.associateBy(keyOf)
            val allKeys = (localByKey.keys + remoteByKey.keys).toList()
            val merged = mutableListOf<T>()

            for (key in allKeys) {
                val l = localByKey[key]
                val r = remoteByKey[key]
                val winner: T
                val winnerIsRemote: Boolean
                when {
                    l == null && r != null -> {
                        winner = r
                        winnerIsRemote = true
                    }
                    r == null && l != null -> {
                        winner = l
                        winnerIsRemote = false
                    }
                    l != null && r != null -> {
                        val lTs = updatedAtOf(l)
                        val rTs = updatedAtOf(r)
                        when {
                            rTs > lTs -> {
                                winner = r
                                winnerIsRemote = true
                            }
                            lTs > rTs -> {
                                winner = l
                                winnerIsRemote = false
                            }
                            else -> {
                                winnerIsRemote = preferRemoteOnTie && (l != r)
                                winner = if (winnerIsRemote) r else l
                            }
                        }
                    }
                    else -> continue
                }

                val tombstone = tombstoneMap[entityType to key]
                if (tombstone != null && tombstone.deletedAtEpochMs >= updatedAtOf(winner)) {
                    deletedByTombstone++
                    continue
                }

                if (winnerIsRemote) {
                    if (l == null) addedFromRemote++ else if (l != r) updatedFromRemote++
                }
                merged.add(winner)
            }
            @Suppress("UNCHECKED_CAST")
            return merged.sortedBy { sortSelector(it) as Comparable<Any> }
        }

        // 2. Merge ledgers, categories, tags, currency rates, recurring rules, installment plans
        val mergedLedgers = mergeCollection(
            entityType = SyncEntityType.LEDGER,
            localList = local.ledgers,
            remoteList = remote.ledgers,
            keyOf = { it.id.toString() },
            updatedAtOf = { it.updatedAtEpochMs },
            sortSelector = { it.id }
        )

        val mergedCategories = mergeCollection(
            entityType = SyncEntityType.CATEGORY,
            localList = local.categories,
            remoteList = remote.categories,
            keyOf = { it.id.toString() },
            updatedAtOf = { it.updatedAtEpochMs },
            sortSelector = { it.id }
        )

        val mergedTags = mergeCollection(
            entityType = SyncEntityType.TAG,
            localList = local.tags,
            remoteList = remote.tags,
            keyOf = { it.id.toString() },
            updatedAtOf = { it.updatedAtEpochMs },
            sortSelector = { it.id }
        )

        val mergedCurrencyRates = mergeCollection(
            entityType = SyncEntityType.CURRENCY_RATE,
            localList = local.currencyRates,
            remoteList = remote.currencyRates,
            keyOf = { it.currencyCode.uppercase() },
            updatedAtOf = { it.updatedAtEpochMs },
            sortSelector = { it.currencyCode }
        )

        val mergedRecurringRules = mergeCollection(
            entityType = SyncEntityType.RECURRING_RULE,
            localList = local.recurringRules,
            remoteList = remote.recurringRules,
            keyOf = { it.id.toString() },
            updatedAtOf = { it.updatedAtEpochMs },
            sortSelector = { it.id }
        )

        val mergedInstallmentPlans = mergeCollection(
            entityType = SyncEntityType.INSTALLMENT_PLAN,
            localList = local.installmentPlans,
            remoteList = remote.installmentPlans,
            keyOf = { it.id.toString() },
            updatedAtOf = { it.updatedAtEpochMs },
            sortSelector = { it.id }
        )

        val mergedSavingsGoals = mergeCollection(
            entityType = SyncEntityType.SAVINGS_GOAL,
            localList = local.savingsGoals,
            remoteList = remote.savingsGoals,
            keyOf = { it.id.toString() },
            updatedAtOf = { it.updatedAtEpochMs },
            sortSelector = { it.id }
        )

        val mergedSavingsContributions = mergeCollection(
            entityType = SyncEntityType.SAVINGS_CONTRIBUTION,
            localList = local.savingsContributions,
            remoteList = remote.savingsContributions,
            keyOf = { it.id.toString() },
            updatedAtOf = { it.updatedAtEpochMs },
            sortSelector = { it.id }
        )

        val mergedLedgerMembers = mergeCollection(
            entityType = SyncEntityType.LEDGER_MEMBER,
            localList = local.ledgerMembers,
            remoteList = remote.ledgerMembers,
            keyOf = { it.id.toString() },
            updatedAtOf = { it.updatedAtEpochMs },
            sortSelector = { it.id }
        )

        // 3. Merge budgets by semantic key (ledgerId|yearMonth|categoryId)
        val rawMergedBudgets = mergeCollection(
            entityType = SyncEntityType.BUDGET,
            localList = local.budgets,
            remoteList = remote.budgets,
            keyOf = { budgetSemanticKey(it.ledgerId, it.yearMonth, it.categoryId) },
            updatedAtOf = { it.updatedAtEpochMs },
            sortSelector = { budgetSemanticKey(it.ledgerId, it.yearMonth, it.categoryId) }
        )
        val usedBudgetIds = mutableSetOf<Long>()
        var nextBudgetId = (rawMergedBudgets.maxOfOrNull { it.id } ?: 0L) + 1L
        val mergedBudgets = rawMergedBudgets.map { b ->
            if (b.id > 0L && usedBudgetIds.add(b.id)) {
                b
            } else {
                val assigned = nextBudgetId++
                usedBudgetIds.add(assigned)
                b.copy(id = assigned)
            }
        }

        // 4. Merge transactions with offline ID-collision detection & externalId deduplication
        val localTxById = local.transactions.associateBy { it.id }
        val remoteTxById = remote.transactions.associateBy { it.id }
        val allTxIds = (localTxById.keys + remoteTxById.keys).sorted()
        var nextTxId = (allTxIds.maxOrNull() ?: 0L) + 1L
        val txCandidates = mutableListOf<Transaction>()

        for (id in allTxIds) {
            val l = localTxById[id]
            val r = remoteTxById[id]
            val tombstone = tombstoneMap[SyncEntityType.TRANSACTION to id.toString()]

            if (l != null && r != null) {
                val sameExternalId = !l.externalId.isNullOrBlank() && l.externalId == r.externalId
                val distinctOfflineCreation = !sameExternalId &&
                    l.createdAtEpochMs > 0L &&
                    r.createdAtEpochMs > 0L &&
                    l.createdAtEpochMs != r.createdAtEpochMs

                if (distinctOfflineCreation) {
                    // Two different devices both created an offline transaction with the same auto-increment ID.
                    // Keep both; reassign the remote transaction to a fresh non-colliding ID.
                    if (tombstone == null || tombstone.deletedAtEpochMs < l.updatedAtEpochMs) {
                        txCandidates.add(l)
                    } else {
                        deletedByTombstone++
                    }
                    val reassigned = r.copy(id = nextTxId++)
                    txCandidates.add(reassigned)
                    addedFromRemote++
                    collisionReassigned++
                    continue
                }

                val winnerIsRemote = when {
                    r.updatedAtEpochMs > l.updatedAtEpochMs -> true
                    l.updatedAtEpochMs > r.updatedAtEpochMs -> false
                    else -> preferRemoteOnTie && (l != r)
                }
                val winner = if (winnerIsRemote) r else l
                if (tombstone != null && tombstone.deletedAtEpochMs >= winner.updatedAtEpochMs) {
                    deletedByTombstone++
                    continue
                }
                if (winnerIsRemote && l != r) updatedFromRemote++
                txCandidates.add(winner)
            } else {
                val single = l ?: r ?: continue
                val isRemote = (l == null)
                if (tombstone != null && tombstone.deletedAtEpochMs >= single.updatedAtEpochMs) {
                    deletedByTombstone++
                    continue
                }
                if (isRemote) addedFromRemote++
                txCandidates.add(single)
            }
        }

        // Deduplicate by non-blank externalId (keep newer updatedAtEpochMs)
        val seenExternal = linkedMapOf<String, Transaction>()
        val dedupedTxs = mutableListOf<Transaction>()
        for (tx in txCandidates.sortedByDescending { it.updatedAtEpochMs }) {
            val ext = tx.externalId?.trim()?.takeIf { it.isNotEmpty() }
            if (ext == null) {
                dedupedTxs.add(tx)
            } else if (ext !in seenExternal) {
                seenExternal[ext] = tx
                dedupedTxs.add(tx)
            }
        }
        val mergedTransactions = dedupedTxs
            .map { tx ->
                if (tx.attachmentPaths.isEmpty()) tx
                else tx.copy(attachmentPaths = tx.attachmentPaths.map { normalizePortableAttachmentName(it) }.distinct())
            }
            .sortedBy { it.id }

        // 5. Merge accounts and deterministically reconcile balanceCents from merged transactions
        val localTxDeltas = computeAccountDeltas(local.transactions)
        val remoteTxDeltas = computeAccountDeltas(remote.transactions)
        val mergedTxDeltas = computeAccountDeltas(mergedTransactions)

        val localAccById = local.accounts.associateBy { it.id }
        val remoteAccById = remote.accounts.associateBy { it.id }
        val allAccIds = (localAccById.keys + remoteAccById.keys).sorted()
        val mergedAccounts = mutableListOf<Account>()

        for (id in allAccIds) {
            val l = localAccById[id]
            val r = remoteAccById[id]
            val winnerIsRemote: Boolean
            val winner: Account
            when {
                l == null && r != null -> {
                    winner = r
                    winnerIsRemote = true
                }
                r == null && l != null -> {
                    winner = l
                    winnerIsRemote = false
                }
                l != null && r != null -> {
                    winnerIsRemote = when {
                        r.updatedAtEpochMs > l.updatedAtEpochMs -> true
                        l.updatedAtEpochMs > r.updatedAtEpochMs -> false
                        else -> preferRemoteOnTie && (l != r)
                    }
                    winner = if (winnerIsRemote) r else l
                }
                else -> continue
            }

            val tombstone = tombstoneMap[SyncEntityType.ACCOUNT to id.toString()]
            if (tombstone != null && tombstone.deletedAtEpochMs >= winner.updatedAtEpochMs) {
                deletedByTombstone++
                continue
            }

            if (winnerIsRemote) {
                if (l == null) addedFromRemote++ else if (l != r) updatedFromRemote++
            }

            // Reconcile balance: preserve winner's base balance (initialBalance + any manual edits)
            // and apply the exact merged transaction deltas so balances stay 100% consistent.
            val winnerSideDelta = if (winnerIsRemote) {
                remoteTxDeltas[id] ?: 0L
            } else {
                localTxDeltas[id] ?: 0L
            }
            val winnerBaseBalance = winner.balanceCents - winnerSideDelta
            val reconciledBalance = winnerBaseBalance + (mergedTxDeltas[id] ?: 0L)
            mergedAccounts.add(winner.copy(balanceCents = reconciledBalance))
        }

        // 6. Merge attachment manifests & determine incremental upload/download sets
        val referencedHashes = mergedTransactions
            .flatMap { it.attachmentPaths }
            .mapNotNull { extractAttachmentHash(it) }
            .toSet()

        val localManifestByHash = local.attachments.associateBy { it.sha256.lowercase() }
        val remoteManifestByHash = remote.attachments.associateBy { it.sha256.lowercase() }
        val mergedAttachmentsMap = linkedMapOf<String, AttachmentManifestItem>()

        for (hash in (localManifestByHash.keys + remoteManifestByHash.keys)) {
            if (referencedHashes.isNotEmpty() && hash !in referencedHashes) continue
            val lItem = localManifestByHash[hash]
            val rItem = remoteManifestByHash[hash]
            val chosen = when {
                lItem != null && rItem != null -> if (rItem.updatedAtEpochMs > lItem.updatedAtEpochMs) rItem else lItem
                lItem != null -> lItem
                else -> rItem!!
            }
            mergedAttachmentsMap[hash] = chosen.copy(
                sha256 = hash,
                fileName = normalizePortableAttachmentName(chosen.fileName)
            )
        }

        val requiredUploadHashes = referencedHashes
            .filter { it in localManifestByHash && it !in remoteManifestByHash }
            .toSet()
        val requiredDownloadHashes = referencedHashes
            .filter { it in remoteManifestByHash && it !in localManifestByHash }
            .toSet()

        val mergedBudgetStartDay = if (remote.exportedAtEpochMs > local.exportedAtEpochMs) {
            remote.budgetStartDay
        } else {
            local.budgetStartDay
        }

        val mergedSnapshot = BackupSnapshot(
            schemaVersion = BackupSnapshot.CURRENT_SCHEMA_VERSION,
            appName = "Saifu",
            exportedAtEpochMs = maxOf(nowEpochMs, local.exportedAtEpochMs, remote.exportedAtEpochMs),
            budgetStartDay = BudgetCycleCalculator.normalizeStartDay(mergedBudgetStartDay),
            accounts = mergedAccounts.sortedBy { it.id },
            categories = mergedCategories,
            budgets = mergedBudgets,
            transactions = mergedTransactions,
            tags = mergedTags,
            recurringRules = mergedRecurringRules,
            installmentPlans = mergedInstallmentPlans,
            ledgers = mergedLedgers,
            currencyRates = mergedCurrencyRates,
            tombstones = tombstoneMap.values.sortedWith(
                compareBy<SyncTombstone> { it.entityType.name }.thenBy { it.entityKey }
            ),
            attachments = mergedAttachmentsMap.values.sortedBy { it.sha256 },
            savingsGoals = mergedSavingsGoals,
            savingsContributions = mergedSavingsContributions,
            ledgerMembers = mergedLedgerMembers
        )

        return SnapshotMergeResult(
            mergedSnapshot = mergedSnapshot,
            summary = SnapshotMergeSummary(
                addedFromRemoteCount = addedFromRemote,
                updatedFromRemoteCount = updatedFromRemote,
                deletedByTombstoneCount = deletedByTombstone,
                collisionReassignedCount = collisionReassigned,
                requiredUploadAttachmentHashes = requiredUploadHashes,
                requiredDownloadAttachmentHashes = requiredDownloadHashes
            )
        )
    }

    private fun computeAccountDeltas(transactions: List<Transaction>): Map<Long, Long> {
        val deltas = mutableMapOf<Long, Long>()
        for (tx in transactions) {
            for ((accountId, delta) in BalanceDeltaCalculator.deltasForInsert(tx)) {
                deltas[accountId] = (deltas[accountId] ?: 0L) + delta
            }
        }
        return deltas
    }
}
