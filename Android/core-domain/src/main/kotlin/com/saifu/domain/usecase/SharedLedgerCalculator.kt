package com.saifu.domain.usecase

import com.saifu.domain.model.BackupSnapshot
import com.saifu.domain.model.CurrencyRate
import com.saifu.domain.model.Ledger
import com.saifu.domain.model.LedgerMember
import com.saifu.domain.model.MemberBalance
import com.saifu.domain.model.SettlementTransfer
import com.saifu.domain.model.SnapshotMergeResult
import com.saifu.domain.model.SyncEntityType
import com.saifu.domain.model.SyncTombstone
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionSplit
import com.saifu.domain.model.TransactionType
import com.saifu.domain.util.CurrencyConverter
import kotlin.math.abs
import kotlin.math.min

object SharedLedgerCalculator {

    private val SHARED_TOMBSTONE_TYPES = setOf(
        SyncEntityType.TRANSACTION,
        SyncEntityType.LEDGER_MEMBER,
        SyncEntityType.BUDGET,
        SyncEntityType.SAVINGS_GOAL,
        SyncEntityType.SAVINGS_CONTRIBUTION
    )

    fun buildEqualSplits(totalCents: Long, memberIds: List<Long>): List<TransactionSplit> {
        val uniqueIds = memberIds.distinct().sorted()
        if (uniqueIds.isEmpty() || totalCents <= 0L) return emptyList()
        val count = uniqueIds.size
        val base = totalCents / count
        val remainder = (totalCents % count).toInt()
        val ratio = 1.0 / count.toDouble()
        return uniqueIds.mapIndexed { idx, memberId ->
            TransactionSplit(
                memberId = memberId,
                amountCents = base + if (idx < remainder) 1L else 0L,
                shareRatio = ratio
            )
        }
    }

    fun buildPercentageSplits(
        totalCents: Long,
        ratiosByMember: Map<Long, Double>
    ): List<TransactionSplit> {
        if (totalCents <= 0L || ratiosByMember.isEmpty()) return emptyList()
        val positiveEntries = ratiosByMember.entries
            .filter { it.value.isFinite() && it.value > 0.0 }
            .sortedBy { it.key }
        if (positiveEntries.isEmpty()) return emptyList()
        val ratioSum = positiveEntries.sumOf { it.value }
        if (!ratioSum.isFinite() || ratioSum <= 0.0) return emptyList()

        val raw = positiveEntries.map { (memberId, r) ->
            val normalized = r / ratioSum
            val exact = totalCents.toDouble() * normalized
            Triple(memberId, normalized, exact)
        }
        val floored = raw.map { it.third.toLong() }.toMutableList()
        var diff = totalCents - floored.sum()
        // Distribute remaining cents to largest fractional remainders deterministically
        val order = raw.indices.sortedWith(
            compareByDescending<Int> { raw[it].third - floored[it].toDouble() }
                .thenBy { raw[it].first }
        )
        var cursor = 0
        while (diff > 0L && order.isNotEmpty()) {
            floored[order[cursor % order.size]] += 1L
            diff--
            cursor++
        }
        return raw.mapIndexed { idx, (memberId, normalized, _) ->
            TransactionSplit(
                memberId = memberId,
                amountCents = floored[idx],
                shareRatio = normalized
            )
        }
    }

    fun validateSplits(totalCents: Long, splits: List<TransactionSplit>): String? {
        if (splits.isEmpty()) return null
        if (splits.any { it.amountCents < 0L }) return "成员分摊金额不能为负数"
        if (splits.map { it.memberId }.distinct().size != splits.size) {
            return "分摊列表中存在重复成员"
        }
        val sum = splits.sumOf { it.amountCents }
        if (sum != totalCents) {
            return "分摊总额与账单金额不一致（差额 ${abs(totalCents - sum) / 100.0}）"
        }
        return null
    }

    /**
     * Computes member net balances in the ledger's base currency.
     * - EXPENSE with paidByMemberId: payer paid total; each split owes its share (default: equal split across active members).
     * - REFUND linked to a shared expense or carrying paidByMemberId: reduces payer's paid and splits proportionally.
     * - TRANSFER with paidByMemberId + single split: settlement transfer from paidByMemberId to split[0].memberId.
     */
    fun computeMemberBalances(
        ledger: Ledger,
        members: List<LedgerMember>,
        transactions: List<Transaction>,
        rates: Map<String, CurrencyRate> = emptyMap()
    ): List<MemberBalance> {
        val ledgerMembers = members.filter { it.ledgerId == ledger.id && !it.isArchived }
            .sortedWith(compareByDescending<LedgerMember> { it.isOwner }.thenBy { it.id })
        if (ledgerMembers.isEmpty()) return emptyList()

        val activeMemberIds = ledgerMembers.map { it.id }
        val activeMemberSet = activeMemberIds.toSet()
        val paidMap = activeMemberIds.associateWith { 0L }.toMutableMap()
        val owedMap = activeMemberIds.associateWith { 0L }.toMutableMap()

        val ledgerTxs = transactions.filter { it.ledgerId == ledger.id }
        for (tx in ledgerTxs) {
            val payerId = tx.paidByMemberId ?: continue
            if (payerId !in activeMemberSet) continue

            val convertedAmount = CurrencyConverter.convertCents(
                amountCents = tx.amountCents,
                fromCurrency = tx.currencyCode,
                toCurrency = ledger.baseCurrencyCode,
                rates = rates
            )
            if (convertedAmount <= 0L) continue

            when (tx.type) {
                TransactionType.EXPENSE -> {
                    paidMap[payerId] = (paidMap[payerId] ?: 0L) + convertedAmount
                    val effectiveSplits = resolveConvertedSplits(
                        convertedTotal = convertedAmount,
                        originalTotal = tx.amountCents,
                        splits = tx.splits.filter { it.memberId in activeMemberSet },
                        fallbackMemberIds = activeMemberIds
                    )
                    for (s in effectiveSplits) {
                        owedMap[s.memberId] = (owedMap[s.memberId] ?: 0L) + s.amountCents
                    }
                }
                TransactionType.REFUND -> {
                    paidMap[payerId] = (paidMap[payerId] ?: 0L) - convertedAmount
                    val effectiveSplits = resolveConvertedSplits(
                        convertedTotal = convertedAmount,
                        originalTotal = tx.amountCents,
                        splits = tx.splits.filter { it.memberId in activeMemberSet },
                        fallbackMemberIds = activeMemberIds
                    )
                    for (s in effectiveSplits) {
                        owedMap[s.memberId] = (owedMap[s.memberId] ?: 0L) - s.amountCents
                    }
                }
                TransactionType.TRANSFER -> {
                    // Settlement recording: payerId pays recipient (splits.first().memberId)
                    val recipientId = tx.splits.firstOrNull()?.memberId
                    if (recipientId != null && recipientId in activeMemberSet && recipientId != payerId) {
                        paidMap[payerId] = (paidMap[payerId] ?: 0L) + convertedAmount
                        paidMap[recipientId] = (paidMap[recipientId] ?: 0L) - convertedAmount
                    }
                }
                TransactionType.INCOME -> {
                    // Shared income is not counted as debt by default
                }
            }
        }

        return ledgerMembers.map { m ->
            val paid = paidMap[m.id] ?: 0L
            val owed = owedMap[m.id] ?: 0L
            MemberBalance(
                member = m,
                totalPaidCents = paid,
                totalOwedCents = owed,
                netBalanceCents = paid - owed
            )
        }
    }

    /**
     * Greedy minimal-transaction debt settlement algorithm.
     * Matches largest debtor with largest creditor repeatedly until all balances settle to 0.
     */
    fun computeMinimalSettlements(
        balances: List<MemberBalance>,
        currencyCode: String
    ): List<SettlementTransfer> {
        data class Node(val member: LedgerMember, var amount: Long)

        val creditors = balances
            .filter { it.netBalanceCents > 0L }
            .map { Node(it.member, it.netBalanceCents) }
            .sortedWith(compareByDescending<Node> { it.amount }.thenBy { it.member.id })
            .toMutableList()
        val debtors = balances
            .filter { it.netBalanceCents < 0L }
            .map { Node(it.member, -it.netBalanceCents) }
            .sortedWith(compareByDescending<Node> { it.amount }.thenBy { it.member.id })
            .toMutableList()

        val transfers = mutableListOf<SettlementTransfer>()
        var cIdx = 0
        var dIdx = 0
        while (cIdx < creditors.size && dIdx < debtors.size) {
            val creditor = creditors[cIdx]
            val debtor = debtors[dIdx]
            val transferAmount = min(creditor.amount, debtor.amount)
            if (transferAmount > 0L) {
                transfers.add(
                    SettlementTransfer(
                        fromMember = debtor.member,
                        toMember = creditor.member,
                        amountCents = transferAmount,
                        currencyCode = currencyCode
                    )
                )
            }
            creditor.amount -= transferAmount
            debtor.amount -= transferAmount
            if (creditor.amount == 0L) cIdx++
            if (debtor.amount == 0L) dIdx++
        }
        return transfers
    }

    /**
     * Extracts a self-contained single-ledger BackupSnapshot suitable for isolated shared-room WebDAV sync.
     * Only includes the target shared ledger, its members, transactions, budgets, categories/tags,
     * currency rates, and strictly tombstones scoped to this ledger (never leaking private ledger tombstones).
     */
    fun extractSharedLedgerSnapshot(
        fullSnapshot: BackupSnapshot,
        ledgerId: Long,
        nowEpochMs: Long = System.currentTimeMillis()
    ): BackupSnapshot {
        val targetLedger = fullSnapshot.ledgers.firstOrNull { it.id == ledgerId }
        val ledgerTxs = fullSnapshot.transactions.filter { it.ledgerId == ledgerId }
        val ledgerMembers = fullSnapshot.ledgerMembers.filter { it.ledgerId == ledgerId }
        val ledgerBudgets = fullSnapshot.budgets.filter { it.ledgerId == ledgerId }
        val ledgerGoals = fullSnapshot.savingsGoals.filter { it.ledgerId == ledgerId }
        val goalIds = ledgerGoals.map { it.id }.toSet()
        val ledgerContributions = fullSnapshot.savingsContributions.filter { it.goalId in goalIds }
        val referencedAccountIds = ledgerTxs.flatMap { listOfNotNull(it.accountId, it.toAccountId) }.toSet()
        val relevantAccounts = fullSnapshot.accounts.filter { it.id in referencedAccountIds }
        val budgetPrefix = "$ledgerId|"
        val relevantTombstones = fullSnapshot.tombstones
            .filter { t ->
                t.entityType in SHARED_TOMBSTONE_TYPES && (
                    t.ledgerId == ledgerId ||
                        (t.entityType == SyncEntityType.BUDGET && t.entityKey.startsWith(budgetPrefix))
                    )
            }
            .map { it.copy(ledgerId = ledgerId) }

        return BackupSnapshot(
            schemaVersion = BackupSnapshot.CURRENT_SCHEMA_VERSION,
            appName = "Saifu",
            exportedAtEpochMs = nowEpochMs,
            budgetStartDay = fullSnapshot.budgetStartDay,
            accounts = relevantAccounts,
            categories = fullSnapshot.categories,
            budgets = ledgerBudgets,
            transactions = ledgerTxs,
            tags = fullSnapshot.tags,
            recurringRules = emptyList(),
            installmentPlans = emptyList(),
            ledgers = listOfNotNull(targetLedger),
            currencyRates = fullSnapshot.currencyRates,
            tombstones = relevantTombstones,
            attachments = emptyList(),
            savingsGoals = ledgerGoals,
            savingsContributions = ledgerContributions,
            ledgerMembers = ledgerMembers
        )
    }

    /**
     * Merges a remote shared-room snapshot back into the local full snapshot without touching
     * any private ledgers or unrelated personal accounts/transactions, while preventing PK collisions,
     * preserving FK integrity, reconciling account balances, and isolating room tombstones.
     */
    fun mergeSharedLedgerSnapshot(
        localFull: BackupSnapshot,
        remoteRoom: BackupSnapshot,
        ledgerId: Long,
        nowEpochMs: Long = System.currentTimeMillis()
    ): SnapshotMergeResult {
        val localRoom = extractSharedLedgerSnapshot(localFull, ledgerId, nowEpochMs)
        val normalizedRemoteTombstones = remoteRoom.tombstones
            .filter { it.entityType in SHARED_TOMBSTONE_TYPES }
            .map { t ->
                val key = if (t.entityType == SyncEntityType.BUDGET) {
                    val rest = t.entityKey.substringAfter('|', missingDelimiterValue = "")
                    if (rest.isNotEmpty()) "$ledgerId|$rest" else t.entityKey
                } else {
                    t.entityKey
                }
                t.copy(entityKey = key, ledgerId = ledgerId)
            }
        val normalizedRemote = remoteRoom.copy(
            ledgers = remoteRoom.ledgers.map { it.copy(id = ledgerId, isShared = true) },
            transactions = remoteRoom.transactions.map { it.copy(ledgerId = ledgerId) },
            ledgerMembers = remoteRoom.ledgerMembers.map { it.copy(ledgerId = ledgerId) },
            budgets = remoteRoom.budgets.map { it.copy(ledgerId = ledgerId) },
            savingsGoals = remoteRoom.savingsGoals.map { it.copy(ledgerId = ledgerId) },
            tombstones = normalizedRemoteTombstones
        )
        val roomMerge = SnapshotMerger.merge(localRoom, normalizedRemote, nowEpochMs)
        val mergedRoom = roomMerge.mergedSnapshot

        // Keep all other ledgers' data untouched; replace only this shared ledger's slice
        val otherLedgers = localFull.ledgers.filter { it.id != ledgerId }
        val updatedLedger = mergedRoom.ledgers.firstOrNull { it.id == ledgerId }
            ?: localFull.ledgers.firstOrNull { it.id == ledgerId }
        val localRoomTransactions = localFull.transactions.filter { it.ledgerId == ledgerId }
        val otherTransactions = localFull.transactions.filter { it.ledgerId != ledgerId }
        val otherMembers = localFull.ledgerMembers.filter { it.ledgerId != ledgerId }
        val otherBudgets = localFull.budgets.filter { it.ledgerId != ledgerId }
        val otherGoals = localFull.savingsGoals.filter { it.ledgerId != ledgerId }
        val localGoalIds = localFull.savingsGoals.filter { it.ledgerId == ledgerId }.map { it.id }.toSet()
        val otherContributions = localFull.savingsContributions.filter { it.goalId !in localGoalIds }

        // 1. Remap colliding ledgerMembers against otherMembers
        val otherMemberIds = otherMembers.map { it.id }.toSet()
        var nextMemberId = ((otherMemberIds + mergedRoom.ledgerMembers.map { it.id }).maxOrNull() ?: 0L) + 1L
        val memberIdRemap = mutableMapOf<Long, Long>()
        val nonCollidingRoomMembers = mergedRoom.ledgerMembers.map { m ->
            if (m.id in otherMemberIds) {
                val assigned = nextMemberId++
                memberIdRemap[m.id] = assigned
                m.copy(id = assigned)
            } else {
                m
            }
        }

        // 2. Remap colliding savingsGoals & savingsContributions against other ledgers
        val otherGoalIds = otherGoals.map { it.id }.toSet()
        var nextGoalId = ((otherGoalIds + mergedRoom.savingsGoals.map { it.id }).maxOrNull() ?: 0L) + 1L
        val goalIdRemap = mutableMapOf<Long, Long>()
        val nonCollidingRoomGoals = mergedRoom.savingsGoals.map { g ->
            if (g.id in otherGoalIds) {
                val assigned = nextGoalId++
                goalIdRemap[g.id] = assigned
                g.copy(id = assigned)
            } else {
                g
            }
        }

        val otherContribIds = otherContributions.map { it.id }.toSet()
        var nextContribId = ((otherContribIds + mergedRoom.savingsContributions.map { it.id }).maxOrNull() ?: 0L) + 1L
        val contribIdRemap = mutableMapOf<Long, Long>()
        val nonCollidingRoomContributions = mergedRoom.savingsContributions.map { c ->
            val remappedGoalId = goalIdRemap[c.goalId] ?: c.goalId
            if (c.id in otherContribIds) {
                val assigned = nextContribId++
                contribIdRemap[c.id] = assigned
                c.copy(id = assigned, goalId = remappedGoalId)
            } else {
                c.copy(goalId = remappedGoalId)
            }
        }

        // 3. Remap colliding budgets against otherBudgets
        val otherBudgetIds = otherBudgets.map { it.id }.toSet()
        var nextBudgetId = ((otherBudgetIds + mergedRoom.budgets.map { it.id }).maxOrNull() ?: 0L) + 1L
        val nonCollidingRoomBudgets = mergedRoom.budgets.map { b ->
            if (b.id in otherBudgetIds) b.copy(id = nextBudgetId++) else b
        }

        // 4. Sanitize account references without corrupting transfers into invalid self-transfers,
        // and cascade memberIdRemap into paidByMemberId & splits
        val localAccountIds = localFull.accounts.map { it.id }.toSet()
        val fallbackAccountId = localFull.accounts.firstOrNull { !it.isArchived }?.id
            ?: localFull.accounts.firstOrNull()?.id
            ?: 1L
        val fallbackSecondAccountId = localFull.accounts.firstOrNull { !it.isArchived && it.id != fallbackAccountId }?.id
            ?: localFull.accounts.firstOrNull { it.id != fallbackAccountId }?.id

        val sanitizedRoomTxs = mergedRoom.transactions.map { tx ->
            val validAcc = if (tx.accountId in localAccountIds) tx.accountId else fallbackAccountId
            val isSettlement = tx.type == TransactionType.TRANSFER &&
                tx.paidByMemberId != null &&
                tx.splits.isNotEmpty()
            val validTo = tx.toAccountId?.let { origTo ->
                if (isSettlement) {
                    if (origTo == tx.accountId || origTo !in localAccountIds) validAcc else origTo
                } else {
                    val candidate = if (origTo in localAccountIds) origTo else (fallbackSecondAccountId ?: validAcc)
                    if (candidate == validAcc && origTo != tx.accountId && fallbackSecondAccountId != null) {
                        fallbackSecondAccountId
                    } else {
                        candidate
                    }
                }
            }
            val remappedPayer = tx.paidByMemberId?.let { memberIdRemap[it] ?: it }
            val remappedSplits = if (tx.splits.isEmpty() || memberIdRemap.isEmpty()) {
                tx.splits
            } else {
                tx.splits.map { s -> s.copy(memberId = memberIdRemap[s.memberId] ?: s.memberId) }
            }
            tx.copy(
                accountId = validAcc,
                toAccountId = validTo,
                paidByMemberId = remappedPayer,
                splits = remappedSplits
            )
        }

        // 5. Remap colliding transaction IDs against otherTransactions AND cascade relatedTransactionId
        val otherTxIds = otherTransactions.map { it.id }.toSet()
        var nextId = ((otherTxIds + sanitizedRoomTxs.map { it.id }).maxOrNull() ?: 0L) + 1L
        val txIdRemap = mutableMapOf<Long, Long>()
        val idAssignedRoomTxs = sanitizedRoomTxs.map { tx ->
            if (tx.id in otherTxIds) {
                val assigned = nextId++
                txIdRemap[tx.id] = assigned
                tx.copy(id = assigned)
            } else {
                tx
            }
        }
        val nonCollidingRoomTxs = if (txIdRemap.isEmpty()) {
            idAssignedRoomTxs
        } else {
            idAssignedRoomTxs.map { tx ->
                val rel = tx.relatedTransactionId
                if (rel != null && rel in txIdRemap) tx.copy(relatedTransactionId = txIdRemap[rel]) else tx
            }
        }

        // 6. Preserve any custom remote categories / tags missing locally
        val localCategoryIds = localFull.categories.map { it.id }.toSet()
        val missingRemoteCategories = mergedRoom.categories.filter { it.id !in localCategoryIds }
        val localTagIds = localFull.tags.map { it.id }.toSet()
        val missingRemoteTags = mergedRoom.tags.filter { it.id !in localTagIds }

        // 7. Reconcile local account balances with the net delta of shared-room transactions
        val ratesByCode = (localFull.currencyRates + mergedRoom.currencyRates)
            .associateBy { it.currencyCode.uppercase() }
        val localAccountsById = localFull.accounts.associateBy { it.id }
        val oldRoomDeltas = SnapshotMerger.computeAccountDeltas(localRoomTransactions, localAccountsById, ratesByCode)
        val newRoomDeltas = SnapshotMerger.computeAccountDeltas(nonCollidingRoomTxs, localAccountsById, ratesByCode)
        val reconciledAccounts = localFull.accounts.map { acc ->
            val oldDelta = oldRoomDeltas[acc.id] ?: 0L
            val newDelta = newRoomDeltas[acc.id] ?: 0L
            if (oldDelta == newDelta) acc else acc.copy(balanceCents = acc.balanceCents - oldDelta + newDelta)
        }

        // 8. Safely combine tombstones without polluting or colliding with other ledgers' live entities
        val otherBudgetKeys = otherBudgets.map { SnapshotMerger.budgetSemanticKey(it.ledgerId, it.yearMonth, it.categoryId) }.toSet()
        val safeRoomTombstones = mergedRoom.tombstones
            .filter { it.entityType in SHARED_TOMBSTONE_TYPES }
            .mapNotNull { t ->
                val remappedKey = when (t.entityType) {
                    SyncEntityType.TRANSACTION -> t.entityKey.toLongOrNull()?.let { (txIdRemap[it] ?: it).toString() } ?: t.entityKey
                    SyncEntityType.LEDGER_MEMBER -> t.entityKey.toLongOrNull()?.let { (memberIdRemap[it] ?: it).toString() } ?: t.entityKey
                    SyncEntityType.SAVINGS_GOAL -> t.entityKey.toLongOrNull()?.let { (goalIdRemap[it] ?: it).toString() } ?: t.entityKey
                    SyncEntityType.SAVINGS_CONTRIBUTION -> t.entityKey.toLongOrNull()?.let { (contribIdRemap[it] ?: it).toString() } ?: t.entityKey
                    else -> t.entityKey
                }
                val collidesWithOtherLedgerLiveEntity = when (t.entityType) {
                    SyncEntityType.TRANSACTION -> remappedKey.toLongOrNull()?.let { it in otherTxIds } == true
                    SyncEntityType.LEDGER_MEMBER -> remappedKey.toLongOrNull()?.let { it in otherMemberIds } == true
                    SyncEntityType.SAVINGS_GOAL -> remappedKey.toLongOrNull()?.let { it in otherGoalIds } == true
                    SyncEntityType.SAVINGS_CONTRIBUTION -> remappedKey.toLongOrNull()?.let { it in otherContribIds } == true
                    SyncEntityType.BUDGET -> remappedKey in otherBudgetKeys
                    else -> false
                }
                if (collidesWithOtherLedgerLiveEntity) null
                else t.copy(entityKey = remappedKey, ledgerId = ledgerId)
            }

        val combinedTombstoneMap = linkedMapOf<Pair<SyncEntityType, String>, SyncTombstone>()
        for (t in localFull.tombstones) {
            combinedTombstoneMap[t.entityType to t.entityKey] = t
        }
        for (t in safeRoomTombstones) {
            val k = t.entityType to t.entityKey
            val prev = combinedTombstoneMap[k]
            // Never overwrite another ledger's tombstone
            if (prev != null && prev.ledgerId != null && prev.ledgerId != ledgerId) continue
            if (prev == null || t.deletedAtEpochMs > prev.deletedAtEpochMs) {
                combinedTombstoneMap[k] = t
            }
        }

        val combinedSnapshot = localFull.copy(
            schemaVersion = BackupSnapshot.CURRENT_SCHEMA_VERSION,
            exportedAtEpochMs = nowEpochMs,
            accounts = reconciledAccounts,
            categories = (localFull.categories + missingRemoteCategories).sortedBy { it.id },
            tags = (localFull.tags + missingRemoteTags).sortedBy { it.id },
            ledgers = (otherLedgers + listOfNotNull(updatedLedger)).sortedBy { it.id },
            transactions = (otherTransactions + nonCollidingRoomTxs).sortedBy { it.id },
            ledgerMembers = (otherMembers + nonCollidingRoomMembers).sortedBy { it.id },
            budgets = (otherBudgets + nonCollidingRoomBudgets).sortedBy { it.id },
            savingsGoals = (otherGoals + nonCollidingRoomGoals).sortedBy { it.id },
            savingsContributions = (otherContributions + nonCollidingRoomContributions).sortedBy { it.id },
            tombstones = combinedTombstoneMap.values
                .sortedWith(compareBy({ it.entityType.name }, { it.entityKey }))
        )

        return SnapshotMergeResult(
            mergedSnapshot = combinedSnapshot,
            summary = roomMerge.summary
        )
    }

    private fun resolveConvertedSplits(
        convertedTotal: Long,
        originalTotal: Long,
        splits: List<TransactionSplit>,
        fallbackMemberIds: List<Long>
    ): List<TransactionSplit> {
        if (splits.isEmpty()) {
            return buildEqualSplits(convertedTotal, fallbackMemberIds)
        }
        if (convertedTotal == originalTotal && splits.sumOf { it.amountCents } == originalTotal) {
            return splits
        }
        // Scale splits proportionally into the converted base currency total (aggregating any duplicate memberIds)
        val totalSplit = splits.sumOf { it.amountCents }.coerceAtLeast(1L)
        val aggregated = linkedMapOf<Long, Long>()
        for (s in splits) {
            aggregated[s.memberId] = (aggregated[s.memberId] ?: 0L) + s.amountCents
        }
        val ratios = aggregated.mapValues { (_, amt) -> amt.toDouble() / totalSplit.toDouble() }
        return buildPercentageSplits(convertedTotal, ratios)
    }
}
