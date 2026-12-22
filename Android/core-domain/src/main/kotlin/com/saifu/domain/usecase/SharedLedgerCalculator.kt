package com.saifu.domain.usecase

import com.saifu.domain.model.BackupSnapshot
import com.saifu.domain.model.CurrencyRate
import com.saifu.domain.model.Ledger
import com.saifu.domain.model.LedgerMember
import com.saifu.domain.model.MemberBalance
import com.saifu.domain.model.SettlementTransfer
import com.saifu.domain.model.SnapshotMergeResult
import com.saifu.domain.model.SyncEntityType
import com.saifu.domain.model.Transaction
import com.saifu.domain.model.TransactionSplit
import com.saifu.domain.model.TransactionType
import com.saifu.domain.util.CurrencyConverter
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToLong

object SharedLedgerCalculator {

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
            .filter { it.value > 0.0 }
            .sortedBy { it.key }
        if (positiveEntries.isEmpty()) return emptyList()
        val ratioSum = positiveEntries.sumOf { it.value }
        if (ratioSum <= 0.0) return emptyList()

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
     * Only includes the target shared ledger, its members, transactions, budgets, categories/tags referenced, and currency rates.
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
        val relevantTombstones = fullSnapshot.tombstones.filter {
            it.entityType == SyncEntityType.TRANSACTION ||
                it.entityType == SyncEntityType.LEDGER_MEMBER ||
                it.entityType == SyncEntityType.BUDGET ||
                it.entityType == SyncEntityType.SAVINGS_GOAL ||
                it.entityType == SyncEntityType.SAVINGS_CONTRIBUTION
        }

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
     * any private ledgers or unrelated personal accounts/transactions.
     */
    fun mergeSharedLedgerSnapshot(
        localFull: BackupSnapshot,
        remoteRoom: BackupSnapshot,
        ledgerId: Long,
        nowEpochMs: Long = System.currentTimeMillis()
    ): SnapshotMergeResult {
        val localRoom = extractSharedLedgerSnapshot(localFull, ledgerId, nowEpochMs)
        val normalizedRemote = remoteRoom.copy(
            ledgers = remoteRoom.ledgers.map { it.copy(id = ledgerId, isShared = true) },
            transactions = remoteRoom.transactions.map { it.copy(ledgerId = ledgerId) },
            ledgerMembers = remoteRoom.ledgerMembers.map { it.copy(ledgerId = ledgerId) },
            budgets = remoteRoom.budgets.map { it.copy(ledgerId = ledgerId) },
            savingsGoals = remoteRoom.savingsGoals.map { it.copy(ledgerId = ledgerId) }
        )
        val roomMerge = SnapshotMerger.merge(localRoom, normalizedRemote, nowEpochMs)
        val mergedRoom = roomMerge.mergedSnapshot

        // Keep all other ledgers' data untouched; replace only this shared ledger's slice
        val otherLedgers = localFull.ledgers.filter { it.id != ledgerId }
        val updatedLedger = mergedRoom.ledgers.firstOrNull { it.id == ledgerId }
            ?: localFull.ledgers.firstOrNull { it.id == ledgerId }
        val otherTransactions = localFull.transactions.filter { it.ledgerId != ledgerId }
        val otherMembers = localFull.ledgerMembers.filter { it.ledgerId != ledgerId }
        val otherBudgets = localFull.budgets.filter { it.ledgerId != ledgerId }
        val otherGoals = localFull.savingsGoals.filter { it.ledgerId != ledgerId }
        val localGoalIds = localFull.savingsGoals.filter { it.ledgerId == ledgerId }.map { it.id }.toSet()
        val otherContributions = localFull.savingsContributions.filter { it.goalId !in localGoalIds }

        // Ensure remote transactions referencing an account missing locally fall back to first local active account
        val localAccountIds = localFull.accounts.map { it.id }.toSet()
        val fallbackAccountId = localFull.accounts.firstOrNull { !it.isArchived }?.id
            ?: localFull.accounts.firstOrNull()?.id
            ?: 1L
        val sanitizedRoomTxs = mergedRoom.transactions.map { tx ->
            val validAcc = if (tx.accountId in localAccountIds) tx.accountId else fallbackAccountId
            val validTo = tx.toAccountId?.let { if (it in localAccountIds) it else fallbackAccountId }
            tx.copy(accountId = validAcc, toAccountId = validTo)
        }

        // Avoid ID collisions with other local ledgers' transactions
        val otherTxIds = otherTransactions.map { it.id }.toSet()
        var nextId = ((otherTxIds + sanitizedRoomTxs.map { it.id }).maxOrNull() ?: 0L) + 1L
        val nonCollidingRoomTxs = sanitizedRoomTxs.map { tx ->
            if (tx.id in otherTxIds) tx.copy(id = nextId++) else tx
        }

        val combinedSnapshot = localFull.copy(
            schemaVersion = BackupSnapshot.CURRENT_SCHEMA_VERSION,
            exportedAtEpochMs = nowEpochMs,
            ledgers = (otherLedgers + listOfNotNull(updatedLedger)).sortedBy { it.id },
            transactions = (otherTransactions + nonCollidingRoomTxs).sortedBy { it.id },
            ledgerMembers = (otherMembers + mergedRoom.ledgerMembers).sortedBy { it.id },
            budgets = (otherBudgets + mergedRoom.budgets).sortedBy { it.id },
            savingsGoals = (otherGoals + mergedRoom.savingsGoals).sortedBy { it.id },
            savingsContributions = (otherContributions + mergedRoom.savingsContributions).sortedBy { it.id },
            tombstones = (localFull.tombstones + mergedRoom.tombstones)
                .groupBy { it.entityType to it.entityKey }
                .values
                .map { group -> group.maxBy { it.deletedAtEpochMs } }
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
        // Scale splits proportionally into the converted base currency total
        val totalSplit = splits.sumOf { it.amountCents }.coerceAtLeast(1L)
        val ratios = splits.associate { it.memberId to (it.amountCents.toDouble() / totalSplit.toDouble()) }
        return buildPercentageSplits(convertedTotal, ratios)
    }
}
