package com.example.financehome.domain

import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionType

enum class BufferHealthLevel {
    HEALTHY,
    TIGHT,
    BELOW_THRESHOLD
}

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
    val liveBalance: Double = 0.0,
    val pendingMonthEndObligations: Double = 0.0,
    val minimumThreshold: Double = 250.0,
    val availableAboveThreshold: Double = liveBalance - minimumThreshold,
    val projectedMonthEndBuffer: Double = liveBalance - pendingMonthEndObligations,
    val bufferHealth: BufferHealthLevel = BufferHealthLevel.HEALTHY
)

/**
 * Computes the live cash buffer starting from a reconciled bank balance snapshot
 * and applying all subsequent non-transfer inflows (CREDIT) and outflows (DEBIT),
 * along with month-end buffer threshold evaluation.
 */
object CashBufferCalculator {

    fun evaluateMonthEndBuffer(
        liveBalance: Double,
        pendingMonthEndObligations: Double,
        remainingExpectedIncome: Double = 0.0,
        minimumThreshold: Double = 250.0
    ): BufferHealthLevel {
        val threshold = minimumThreshold.coerceAtLeast(0.0)
        val projectedEnd = liveBalance + remainingExpectedIncome - pendingMonthEndObligations
        return when {
            projectedEnd < 0.0 || (threshold > 0.0 && liveBalance < 0.0) -> BufferHealthLevel.BELOW_THRESHOLD
            threshold > 0.0 && projectedEnd <= threshold -> BufferHealthLevel.TIGHT
            else -> BufferHealthLevel.HEALTHY
        }
    }

    fun calculateLiveBuffer(
        snapshot: CashBufferSnapshot,
        transactions: List<Transaction>,
        pendingMonthEndObligations: Double = 0.0,
        remainingExpectedIncome: Double = 0.0,
        minimumThreshold: Double = 250.0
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
        val liveBalance = snapshot.anchorBalance + netDelta

        return withMonthEndThreshold(
            state = LiveCashBufferState(
                anchorBalance = snapshot.anchorBalance,
                anchorTimestampMillis = snapshot.anchorTimestampMillis,
                postAnchorIncome = income,
                postAnchorSpending = spending,
                netDeltaSinceAnchor = netDelta,
                liveBalance = liveBalance
            ),
            pendingMonthEndObligations = pendingMonthEndObligations,
            remainingExpectedIncome = remainingExpectedIncome,
            minimumThreshold = minimumThreshold
        )
    }

    fun withMonthEndThreshold(
        state: LiveCashBufferState,
        pendingMonthEndObligations: Double,
        remainingExpectedIncome: Double = 0.0,
        minimumThreshold: Double = 250.0
    ): LiveCashBufferState {
        val threshold = minimumThreshold.coerceAtLeast(0.0)
        val projectedMonthEnd = state.liveBalance + remainingExpectedIncome - pendingMonthEndObligations
        val availableAboveThreshold = (state.liveBalance - pendingMonthEndObligations - threshold).coerceAtLeast(0.0)
        val health = evaluateMonthEndBuffer(
            liveBalance = state.liveBalance,
            pendingMonthEndObligations = pendingMonthEndObligations,
            remainingExpectedIncome = remainingExpectedIncome,
            minimumThreshold = threshold
        )
        return state.copy(
            pendingMonthEndObligations = pendingMonthEndObligations,
            minimumThreshold = threshold,
            availableAboveThreshold = availableAboveThreshold,
            projectedMonthEndBuffer = projectedMonthEnd,
            bufferHealth = health
        )
    }
}
