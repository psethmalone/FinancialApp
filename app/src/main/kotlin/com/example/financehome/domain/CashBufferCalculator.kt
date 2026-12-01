package com.example.financehome.domain

import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionType

data class CashBufferSnapshot(
    val anchorBalance: Double = 0.0,
    val anchorTimestampMillis: Long = 0L
)

data class LiveCashBufferState(
    val anchorBalance: Double = 0.0,
    val anchorTimestampMillis: Long = 0L,
    val postAnchorIncome: Double = 0.0,
    val postAnchorSpending: Double = 0.0,
    val netDeltaSinceAnchor: Double = 0.0,
    val liveBalance: Double = 0.0
)

/**
 * Computes the live cash buffer starting from a reconciled bank balance snapshot
 * and applying all subsequent non-transfer inflows (CREDIT) and outflows (DEBIT).
 */
object CashBufferCalculator {

    fun calculateLiveBuffer(
        snapshot: CashBufferSnapshot,
        transactions: List<Transaction>
    ): LiveCashBufferState {
        var income = 0.0
        var spending = 0.0

        for (tx in transactions) {
            if (tx.timestampMillis <= snapshot.anchorTimestampMillis) continue
            if (tx.isInternalTransfer()) continue

            when (tx.type as TransactionType?) {
                TransactionType.CREDIT -> income += tx.amount
                TransactionType.DEBIT -> spending += tx.amount
                null -> Unit
            }
        }

        val netDelta = income - spending
        return LiveCashBufferState(
            anchorBalance = snapshot.anchorBalance,
            anchorTimestampMillis = snapshot.anchorTimestampMillis,
            postAnchorIncome = income,
            postAnchorSpending = spending,
            netDeltaSinceAnchor = netDelta,
            liveBalance = snapshot.anchorBalance + netDelta
        )
    }
}
