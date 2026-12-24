package com.saifu.domain.usecase

import com.saifu.domain.model.Account
import com.saifu.domain.model.AttachmentManifestItem
import com.saifu.domain.model.BackupSnapshot
import com.saifu.domain.model.Budget
import com.saifu.domain.model.Category
import com.saifu.domain.model.CurrencyRate
import com.saifu.domain.model.InstallmentPlan
import com.saifu.domain.model.Ledger
import com.saifu.domain.model.LedgerMember
import com.saifu.domain.model.RecurringRule
import com.saifu.domain.model.SavingsContribution
import com.saifu.domain.model.SavingsGoal
import com.saifu.domain.model.SnapshotMergeResult
import com.saifu.domain.model.SnapshotMergeSummary
import com.saifu.domain.model.SyncEntityType
import com.saifu.domain.model.SyncTombstone
import com.saifu.domain.model.Tag
import com.saifu.domain.model.Transaction

/**
 * Deterministic LWW (Last-Write-Wins via updatedAtEpochMs) + Tombstone incremental merge engine
 * for Schema v5 cross-platform WebDAV synchronization between Android and Apple clients.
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
        val trimmed = pathOrFileName.trim().trimEnd('/', '\\')
        return trimmed.substringAfterLast('/').substringAfterLast('\\').trim()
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
            if (prev == null ||
                t.deletedAtEpochMs > prev.deletedAtEpochMs ||
                (t.deletedAtEpochMs == prev.deletedAtEpochMs && prev.ledgerId == null && t.ledgerId != null)
            ) {
                tombstoneMap[k] = t
            }
        }

        fun isTombstoned(
            entityType: SyncEntityType,
            key: String,
            updatedAtEpochMs: Long,
            entityLedgerId: Long? = null
        ): Boolean {
            val tomb = tombstoneMap[entityType to key] ?: return false
            if (entityLedgerId != null && tomb.ledgerId != null && tomb.ledgerId != entityLedgerId) {
                return false
            }
            return tomb.deletedAtEpochMs >= updatedAtEpochMs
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
            ledgerIdOf: ((T) -> Long?)? = null,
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

                if (isTombstoned(entityType, key, updatedAtOf(winner), ledgerIdOf?.invoke(winner))) {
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

        data class MergedEntry<T>(
            val item: T,
            val winnerIsRemote: Boolean,
            val originalId: Long
        )

        fun <T> mergeAutoIncrementCollection(
            entityType: SyncEntityType,
            localList: List<T>,
            remoteList: List<T>,
            idOf: (T) -> Long,
            createdAtOf: (T) -> Long,
            updatedAtOf: (T) -> Long,
            ledgerIdOf: ((T) -> Long?)? = null,
            isCollision: (T, T) -> Boolean,
            withId: (T, Long) -> T
        ): Pair<List<MergedEntry<T>>, Map<Long, Long>> {
            val localById = localList.associateBy(idOf)
            val remoteById = remoteList.associateBy(idOf)
            val allIds = (localById.keys + remoteById.keys).sorted()
            var nextId = (allIds.maxOrNull() ?: 0L) + 1L
            val remap = mutableMapOf<Long, Long>()
            val results = mutableListOf<MergedEntry<T>>()

            for (id in allIds) {
                val l = localById[id]
                val r = remoteById[id]
                if (l != null && r != null) {
                    val distinctOffline = createdAtOf(l) > 0L &&
                        createdAtOf(r) > 0L &&
                        createdAtOf(l) != createdAtOf(r) &&
                        isCollision(l, r)

                    if (distinctOffline) {
                        if (!isTombstoned(entityType, id.toString(), updatedAtOf(l), ledgerIdOf?.invoke(l))) {
                            results.add(MergedEntry(l, winnerIsRemote = false, originalId = id))
                        } else {
                            deletedByTombstone++
                        }
                        if (!isTombstoned(entityType, id.toString(), updatedAtOf(r), ledgerIdOf?.invoke(r))) {
                            val assignedId = nextId++
                            remap[id] = assignedId
                            results.add(MergedEntry(withId(r, assignedId), winnerIsRemote = true, originalId = id))
                            addedFromRemote++
                            collisionReassigned++
                        } else {
                            deletedByTombstone++
                        }
                        continue
                    }

                    val lTs = updatedAtOf(l)
                    val rTs = updatedAtOf(r)
                    val winnerIsRemote = when {
                        rTs > lTs -> true
                        lTs > rTs -> false
                        else -> preferRemoteOnTie && (l != r)
                    }
                    val winner = if (winnerIsRemote) r else l
                    if (isTombstoned(entityType, id.toString(), updatedAtOf(winner), ledgerIdOf?.invoke(winner))) {
                        deletedByTombstone++
                        continue
                    }
                    if (winnerIsRemote && l != r) updatedFromRemote++
                    results.add(MergedEntry(winner, winnerIsRemote = winnerIsRemote, originalId = id))
                } else {
                    val single = l ?: r ?: continue
                    val isRemote = (l == null)
                    if (isTombstoned(entityType, id.toString(), updatedAtOf(single), ledgerIdOf?.invoke(single))) {
                        deletedByTombstone++
                        continue
                    }
                    if (isRemote) addedFromRemote++
                    results.add(MergedEntry(single, winnerIsRemote = isRemote, originalId = id))
                }
            }
            return results.sortedBy { idOf(it.item) } to remap
        }

        // 2. Merge categories, tags, currency rates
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

        // 3. Merge ledgers (detect offline ID collisions on non-default user ledgers)
        val (ledgerEntries, remoteLedgerIdRemap) = mergeAutoIncrementCollection(
            entityType = SyncEntityType.LEDGER,
            localList = local.ledgers,
            remoteList = remote.ledgers,
            idOf = { it.id },
            createdAtOf = { it.createdAtEpochMs },
            updatedAtOf = { it.updatedAtEpochMs },
            isCollision = { l, r ->
                val bothDefaultSeed = l.id == Transaction.DEFAULT_LEDGER_ID && (l.isDefault || r.isDefault)
                val sameRoom = !l.sharedRoomCode.isNullOrBlank() &&
                    l.sharedRoomCode.equals(r.sharedRoomCode, ignoreCase = true)
                !bothDefaultSeed && !sameRoom
            },
            withId = { item, newId -> item.copy(id = newId, isDefault = false) }
        )
        val mergedLedgers = ledgerEntries.map { it.item }

        // 4. Merge accounts (detect offline ID collisions on user accounts; defer balance reconciliation)
        val (accountEntries, remoteAccountIdRemap) = mergeAutoIncrementCollection(
            entityType = SyncEntityType.ACCOUNT,
            localList = local.accounts,
            remoteList = remote.accounts,
            idOf = { it.id },
            createdAtOf = { it.createdAtEpochMs },
            updatedAtOf = { it.updatedAtEpochMs },
            isCollision = { l, r ->
                val bothDefaultSeed = l.id in 1L..5L &&
                    l.type == r.type &&
                    l.currencyCode.equals(r.currencyCode, ignoreCase = true)
                !bothDefaultSeed
            },
            withId = { item, newId -> item.copy(id = newId) }
        )

        // Remap remote entities referencing remapped ledgers / accounts
        val remappedRemoteRules = remote.recurringRules.map { rule ->
            rule.copy(
                ledgerId = remoteLedgerIdRemap[rule.ledgerId] ?: rule.ledgerId,
                accountId = remoteAccountIdRemap[rule.accountId] ?: rule.accountId,
                toAccountId = rule.toAccountId?.let { remoteAccountIdRemap[it] ?: it }
            )
        }
        val remappedRemotePlans = remote.installmentPlans.map { plan ->
            plan.copy(
                ledgerId = remoteLedgerIdRemap[plan.ledgerId] ?: plan.ledgerId,
                accountId = remoteAccountIdRemap[plan.accountId] ?: plan.accountId
            )
        }
        val remappedRemoteGoals = remote.savingsGoals.map { goal ->
            goal.copy(
                ledgerId = remoteLedgerIdRemap[goal.ledgerId] ?: goal.ledgerId,
                linkedAccountId = goal.linkedAccountId?.let { remoteAccountIdRemap[it] ?: it }
            )
        }
        val remappedRemoteMembers = remote.ledgerMembers.map { m ->
            m.copy(ledgerId = remoteLedgerIdRemap[m.ledgerId] ?: m.ledgerId)
        }
        val remappedRemoteBudgets = remote.budgets.map { b ->
            b.copy(ledgerId = remoteLedgerIdRemap[b.ledgerId] ?: b.ledgerId)
        }

        // 5. Merge recurring rules, installment plans, savings goals, contributions, ledger members
        val (ruleEntries, remoteRuleIdRemap) = mergeAutoIncrementCollection(
            entityType = SyncEntityType.RECURRING_RULE,
            localList = local.recurringRules,
            remoteList = remappedRemoteRules,
            idOf = { it.id },
            createdAtOf = { it.createdAtEpochMs },
            updatedAtOf = { it.updatedAtEpochMs },
            ledgerIdOf = { it.ledgerId },
            isCollision = { _, _ -> true },
            withId = { item, newId -> item.copy(id = newId) }
        )
        val mergedRecurringRules = ruleEntries.map { it.item }

        val (planEntries, remotePlanIdRemap) = mergeAutoIncrementCollection(
            entityType = SyncEntityType.INSTALLMENT_PLAN,
            localList = local.installmentPlans,
            remoteList = remappedRemotePlans,
            idOf = { it.id },
            createdAtOf = { it.createdAtEpochMs },
            updatedAtOf = { it.updatedAtEpochMs },
            ledgerIdOf = { it.ledgerId },
            isCollision = { _, _ -> true },
            withId = { item, newId -> item.copy(id = newId) }
        )
        val mergedInstallmentPlans = planEntries.map { it.item }

        val (goalEntries, remoteGoalIdRemap) = mergeAutoIncrementCollection(
            entityType = SyncEntityType.SAVINGS_GOAL,
            localList = local.savingsGoals,
            remoteList = remappedRemoteGoals,
            idOf = { it.id },
            createdAtOf = { it.createdAtEpochMs },
            updatedAtOf = { it.updatedAtEpochMs },
            ledgerIdOf = { it.ledgerId },
            isCollision = { _, _ -> true },
            withId = { item, newId -> item.copy(id = newId) }
        )

        val remappedRemoteContributions = remote.savingsContributions.map { c ->
            c.copy(goalId = remoteGoalIdRemap[c.goalId] ?: c.goalId)
        }
        val goalLedgerById = buildMap<Long, Long> {
            for (g in local.savingsGoals) put(g.id, g.ledgerId)
            for (g in remappedRemoteGoals) putIfAbsent(g.id, g.ledgerId)
            for (entry in goalEntries) put(entry.item.id, entry.item.ledgerId)
        }
        val (contribEntries, _) = mergeAutoIncrementCollection(
            entityType = SyncEntityType.SAVINGS_CONTRIBUTION,
            localList = local.savingsContributions,
            remoteList = remappedRemoteContributions,
            idOf = { it.id },
            createdAtOf = { it.createdAtEpochMs },
            updatedAtOf = { it.updatedAtEpochMs },
            ledgerIdOf = { goalLedgerById[it.goalId] },
            isCollision = { _, _ -> true },
            withId = { item, newId -> item.copy(id = newId) }
        )
        val mergedSavingsContributions = contribEntries.map { it.item }

        // Reconcile manual SavingsGoal.savedAmountCents from merged contributions
        val localGoalContribSums = local.savingsContributions
            .groupBy { it.goalId }
            .mapValues { (_, list) -> list.sumOf { it.amountCents } }
        val remoteGoalContribSums = remote.savingsContributions
            .groupBy { it.goalId }
            .mapValues { (_, list) -> list.sumOf { it.amountCents } }
        val mergedGoalContribSums = mergedSavingsContributions
            .groupBy { it.goalId }
            .mapValues { (_, list) -> list.sumOf { it.amountCents } }

        val mergedSavingsGoals = goalEntries.map { entry ->
            val goal = entry.item
            if (goal.linkedAccountId == null && mergedGoalContribSums.containsKey(goal.id)) {
                val winnerSideSum = if (entry.winnerIsRemote) {
                    remoteGoalContribSums[entry.originalId] ?: 0L
                } else {
                    localGoalContribSums[entry.originalId] ?: 0L
                }
                val winnerBase = (goal.savedAmountCents - winnerSideSum).coerceAtLeast(0L)
                val reconciledSaved = (winnerBase + (mergedGoalContribSums[goal.id] ?: 0L)).coerceAtLeast(0L)
                goal.copy(savedAmountCents = reconciledSaved)
            } else {
                goal
            }
        }

        val (memberEntries, remoteMemberIdRemap) = mergeAutoIncrementCollection(
            entityType = SyncEntityType.LEDGER_MEMBER,
            localList = local.ledgerMembers,
            remoteList = remappedRemoteMembers,
            idOf = { it.id },
            createdAtOf = { it.createdAtEpochMs },
            updatedAtOf = { it.updatedAtEpochMs },
            ledgerIdOf = { it.ledgerId },
            isCollision = { l, r ->
                !(l.ledgerId == r.ledgerId && l.name.trim().equals(r.name.trim(), ignoreCase = true))
            },
            withId = { item, newId -> item.copy(id = newId) }
        )
        val mergedLedgerMembers = memberEntries.map { it.item }

        // 6. Merge budgets by semantic key (ledgerId|yearMonth|categoryId)
        val rawMergedBudgets = mergeCollection(
            entityType = SyncEntityType.BUDGET,
            localList = local.budgets,
            remoteList = remappedRemoteBudgets,
            keyOf = { budgetSemanticKey(it.ledgerId, it.yearMonth, it.categoryId) },
            updatedAtOf = { it.updatedAtEpochMs },
            ledgerIdOf = { it.ledgerId },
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

        // 7. Merge transactions with offline ID-collision detection, FK cascade, & externalId deduplication
        val remappedRemoteTransactions = remote.transactions.map { tx ->
            tx.copy(
                ledgerId = remoteLedgerIdRemap[tx.ledgerId] ?: tx.ledgerId,
                accountId = remoteAccountIdRemap[tx.accountId] ?: tx.accountId,
                toAccountId = tx.toAccountId?.let { remoteAccountIdRemap[it] ?: it },
                reimbursedAccountId = tx.reimbursedAccountId?.let { remoteAccountIdRemap[it] ?: it },
                recurringRuleId = tx.recurringRuleId?.let { remoteRuleIdRemap[it] ?: it },
                installmentPlanId = tx.installmentPlanId?.let { remotePlanIdRemap[it] ?: it },
                paidByMemberId = tx.paidByMemberId?.let { remoteMemberIdRemap[it] ?: it },
                splits = if (tx.splits.isEmpty() || remoteMemberIdRemap.isEmpty()) {
                    tx.splits
                } else {
                    tx.splits.map { s -> s.copy(memberId = remoteMemberIdRemap[s.memberId] ?: s.memberId) }
                }
            )
        }

        data class TxCandidate(val tx: Transaction, val fromRemote: Boolean)

        val localTxById = local.transactions.associateBy { it.id }
        val remoteTxById = remappedRemoteTransactions.associateBy { it.id }
        val allTxIds = (localTxById.keys + remoteTxById.keys).sorted()
        var nextTxId = (allTxIds.maxOrNull() ?: 0L) + 1L
        val remoteTxIdRemap = mutableMapOf<Long, Long>()
        val txCandidates = mutableListOf<TxCandidate>()

        for (id in allTxIds) {
            val l = localTxById[id]
            val r = remoteTxById[id]

            if (l != null && r != null) {
                val lExt = l.externalId?.trim().orEmpty()
                val rExt = r.externalId?.trim().orEmpty()
                val sameExternalId = lExt.isNotEmpty() && lExt == rExt
                val distinctOfflineCreation = !sameExternalId &&
                    l.createdAtEpochMs > 0L &&
                    r.createdAtEpochMs > 0L &&
                    l.createdAtEpochMs != r.createdAtEpochMs

                if (distinctOfflineCreation) {
                    if (!isTombstoned(SyncEntityType.TRANSACTION, id.toString(), l.updatedAtEpochMs, l.ledgerId)) {
                        txCandidates.add(TxCandidate(l, fromRemote = false))
                    } else {
                        deletedByTombstone++
                    }
                    if (!isTombstoned(SyncEntityType.TRANSACTION, id.toString(), r.updatedAtEpochMs, r.ledgerId)) {
                        val assignedId = nextTxId++
                        remoteTxIdRemap[id] = assignedId
                        txCandidates.add(TxCandidate(r.copy(id = assignedId), fromRemote = true))
                        addedFromRemote++
                        collisionReassigned++
                    } else {
                        deletedByTombstone++
                    }
                    continue
                }

                val winnerIsRemote = when {
                    r.updatedAtEpochMs > l.updatedAtEpochMs -> true
                    l.updatedAtEpochMs > r.updatedAtEpochMs -> false
                    else -> preferRemoteOnTie && (l != r)
                }
                val winner = if (winnerIsRemote) r else l
                if (isTombstoned(SyncEntityType.TRANSACTION, id.toString(), winner.updatedAtEpochMs, winner.ledgerId)) {
                    deletedByTombstone++
                    continue
                }
                if (winnerIsRemote && l != r) updatedFromRemote++
                txCandidates.add(TxCandidate(winner, fromRemote = winnerIsRemote))
            } else {
                val single = l ?: r ?: continue
                val isRemote = (l == null)
                if (isTombstoned(SyncEntityType.TRANSACTION, id.toString(), single.updatedAtEpochMs, single.ledgerId)) {
                    deletedByTombstone++
                    continue
                }
                if (isRemote) addedFromRemote++
                txCandidates.add(TxCandidate(single, fromRemote = isRemote))
            }
        }

        // Cascade reassigned remote transaction IDs onto remote refund/reimbursement relatedTransactionId
        val fkResolvedCandidates = if (remoteTxIdRemap.isEmpty()) {
            txCandidates
        } else {
            txCandidates.map { candidate ->
                val relId = candidate.tx.relatedTransactionId
                if (candidate.fromRemote && relId != null && relId in remoteTxIdRemap) {
                    candidate.copy(tx = candidate.tx.copy(relatedTransactionId = remoteTxIdRemap[relId]))
                } else {
                    candidate
                }
            }
        }

        // Deduplicate by non-blank externalId (keep newer updatedAtEpochMs; respect preferRemoteOnTie on tie)
        val seenExternal = linkedMapOf<String, Transaction>()
        val dedupedTxs = mutableListOf<Transaction>()
        val orderedCandidates = fkResolvedCandidates.sortedWith(
            compareByDescending<TxCandidate> { it.tx.updatedAtEpochMs }
                .thenByDescending { if (preferRemoteOnTie) it.fromRemote else !it.fromRemote }
        )
        for (candidate in orderedCandidates) {
            val tx = candidate.tx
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

        // 8. Deterministically reconcile account balances using currency-aware deltas
        val mergedRatesByCode = mergedCurrencyRates.associateBy { it.currencyCode.uppercase() }
        val localRatesByCode = mergedRatesByCode + local.currencyRates.associateBy { it.currencyCode.uppercase() }
        val remoteRatesByCode = mergedRatesByCode + remote.currencyRates.associateBy { it.currencyCode.uppercase() }

        val localAccountsById = local.accounts.associateBy { it.id }
        val remoteAccountsById = remote.accounts.associateBy { it.id }
        val mergedAccountsById = accountEntries.associate { it.item.id to it.item }

        val localTxDeltas = computeAccountDeltas(local.transactions, localAccountsById, localRatesByCode)
        val remoteTxDeltas = computeAccountDeltas(remote.transactions, remoteAccountsById, remoteRatesByCode)
        val mergedTxDeltas = computeAccountDeltas(mergedTransactions, mergedAccountsById, mergedRatesByCode)

        val mergedAccounts = accountEntries.map { entry ->
            val winner = entry.item
            val winnerSideDelta = if (entry.winnerIsRemote) {
                remoteTxDeltas[entry.originalId] ?: 0L
            } else {
                localTxDeltas[entry.originalId] ?: 0L
            }
            val winnerBaseBalance = winner.balanceCents - winnerSideDelta
            val reconciledBalance = winnerBaseBalance + (mergedTxDeltas[winner.id] ?: 0L)
            winner.copy(balanceCents = reconciledBalance)
        }.sortedBy { it.id }

        // 9. Merge attachment manifests & prune unreferenced manifests cleanly
        val referencedHashes = mergedTransactions
            .flatMap { it.attachmentPaths }
            .mapNotNull { extractAttachmentHash(it) }
            .toSet()

        val localManifestByHash = local.attachments.associateBy { it.sha256.lowercase() }
        val remoteManifestByHash = remote.attachments.associateBy { it.sha256.lowercase() }
        val mergedAttachmentsMap = linkedMapOf<String, AttachmentManifestItem>()

        for (hash in (localManifestByHash.keys + remoteManifestByHash.keys)) {
            if (hash !in referencedHashes) continue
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
            accounts = mergedAccounts,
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

    internal fun computeAccountDeltas(
        transactions: List<Transaction>,
        accountsById: Map<Long, Account> = emptyMap(),
        rates: Map<String, CurrencyRate> = emptyMap()
    ): Map<Long, Long> {
        val deltas = mutableMapOf<Long, Long>()
        for (tx in transactions) {
            for ((accountId, delta) in BalanceDeltaCalculator.deltasForInsert(tx, accountsById, rates)) {
                deltas[accountId] = (deltas[accountId] ?: 0L) + delta
            }
        }
        return deltas
    }
}
