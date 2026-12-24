/**
 * PLAIN-ENGLISH OVERVIEW:
 * This file calculates your "Live Cash Buffer"—basically answering: "If I told the app my bank
 * balance was $X at 9:00 AM Tuesday, and I earned or spent money after that, what is my real
 * cash balance right now, and will I stay above my safety cushion ($250) after upcoming bills?"
 *
 * WHY IT LIVES SEPARATELY FROM UI SCREENS ("MATH ENGINE"):
 * Keeping the running-balance and month-end safety math in `domain` lets both the Home Dashboard
 * (`MONTHLY_OUTLOOK_HERO`, `CASH_BUFFER_QUICK`) and `PaycheckCalculator` share the exact same
 * live balance and cushion rules without duplicating formulas in UI screens.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Uses `Transaction.isInternalTransfer()` from `TransactionSpendingRules.kt` so moving money
 *   between your own accounts doesn't falsely add or subtract cash.
 * - Called by `DashboardViewModel` to compute `LiveCashBufferState` and feed `availableAboveThreshold`
 *   into `PaycheckCalculator` for Safe-to-Spend and Multi-Month Outlook calculations.
 *
 * SAFE VS. UNSAFE TO EDIT:
 * - SAFE: Changing the default `minimumThreshold = 250.0` safety floor if you prefer a different
 *   fallback cushion when the user hasn't set one.
 * - LEAVE ALONE: `BufferHealthLevel` enum names, data class properties, and math formulas.
 */
package com.example.financehome.domain

import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionType

/**
 * Three-level health rating for your projected cash buffer at the end of the month:
 * - `HEALTHY`: Enough cash left after bills to stay safely above your minimum cushion.
 * - `TIGHT`: Projected to stay positive ($0+), but dipping at or below your safety threshold.
 * - `BELOW_THRESHOLD`: Projected to go negative (or live balance is already negative).
 */
enum class BufferHealthLevel {
    HEALTHY,
    TIGHT,
    BELOW_THRESHOLD
}

/**
 * The user's last manually entered or reconciled checking account balance ("anchor")
 * and the exact time (`anchorTimestampMillis`) when that balance was true.
 */
data class CashBufferSnapshot(
    val anchorBalance: Double = 0.0,
    val anchorTimestampMillis: Long = 0L
)

/**
 * The live, up-to-the-minute result produced by [CashBufferCalculator].
 *
 * @property anchorBalance Starting reconciled bank balance.
 * @property anchorTimestampMillis Timestamp of that anchor balance.
 * @property postAnchorIncome New deposits/credits recorded AFTER the anchor timestamp.
 * @property postAnchorSpending Total outflows (`postAnchorObligations + postAnchorDiscretionarySpending`) AFTER the anchor timestamp.
 * @property postAnchorObligations Paid bills/debts and non-discretionary obligations AFTER the anchor timestamp.
 * @property postAnchorDiscretionarySpending Discretionary spending debits AFTER the anchor timestamp.
 * @property netDeltaSinceAnchor `postAnchorIncome - postAnchorSpending`.
 * @property liveBalance Estimated real-time cash balance right now (`anchorBalance + netDeltaSinceAnchor`).
 * @property pendingMonthEndObligations Unpaid bills/debts still due before the end of the month.
 * @property minimumThreshold User's chosen safety floor (e.g., $250) they never want to dip below.
 * @property availableAboveThreshold Extra cash buffer available above obligations AND above the safety floor.
 * @property projectedMonthEndBuffer Estimated cash left at month-end after remaining income and pending bills.
 * @property bufferHealth Overall `HEALTHY`, `TIGHT`, or `BELOW_THRESHOLD` rating.
 */
data class LiveCashBufferState(
    val anchorBalance: Double = 0.0,
    val anchorTimestampMillis: Long = 0L,
    val postAnchorIncome: Double = 0.0,
    val postAnchorSpending: Double = 0.0,
    val postAnchorObligations: Double = 0.0,
    val postAnchorDiscretionarySpending: Double = 0.0,
    val netDeltaSinceAnchor: Double = 0.0,
    val liveBalance: Double = 0.0,
    val pendingMonthEndObligations: Double = 0.0,
    val minimumThreshold: Double = 250.0,
    val availableAboveThreshold: Double = liveBalance - minimumThreshold,
    val projectedMonthEndBuffer: Double = liveBalance - pendingMonthEndObligations,
    val bufferHealth: BufferHealthLevel = BufferHealthLevel.HEALTHY,
    val postAnchorTransactions: List<Transaction> = emptyList()
)

/**
 * Computes the live cash buffer starting from a reconciled bank balance snapshot
 * and applying all subsequent non-transfer inflows (CREDIT) and outflows (DEBIT),
 * along with month-end buffer threshold evaluation.
 */
object CashBufferCalculator {

    /**
     * Decides whether the projected end-of-month balance is `HEALTHY`, `TIGHT`, or `BELOW_THRESHOLD`.
     *
     * Formula: `projectedEnd = liveBalance + remainingExpectedIncome - pendingMonthEndObligations`.
     */
    fun evaluateMonthEndBuffer(
        liveBalance: Double,
        pendingMonthEndObligations: Double,
        remainingExpectedIncome: Double = 0.0,
        minimumThreshold: Double = 250.0
    ): BufferHealthLevel {
        // Safety threshold can never be negative.
        val threshold = minimumThreshold.coerceAtLeast(0.0)
        val projectedEnd = liveBalance + remainingExpectedIncome - pendingMonthEndObligations
        return when {
            projectedEnd < 0.0 || (threshold > 0.0 && liveBalance < 0.0) -> BufferHealthLevel.BELOW_THRESHOLD
            threshold > 0.0 && projectedEnd <= threshold -> BufferHealthLevel.TIGHT
            else -> BufferHealthLevel.HEALTHY
        }
    }

    /**
     * Builds a complete [LiveCashBufferState] by starting from [snapshot], adding/subtracting every
     * transaction after `snapshot.anchorTimestampMillis`, and calling [withMonthEndThreshold] to
     * evaluate month-end safety.
     *
     * WHY IT CALLS `tx.isInternalTransfer()`:
     * Moving money between your own checking and savings doesn't change your real cash position,
     * so internal transfers are skipped.
     */
    fun calculateLiveBuffer(
        snapshot: CashBufferSnapshot,
        transactions: List<Transaction>,
        pendingMonthEndObligations: Double = 0.0,
        remainingExpectedIncome: Double = 0.0,
        minimumThreshold: Double = 250.0,
        includedBackdatedTxIds: Set<String> = emptySet()
    ): LiveCashBufferState {
        var income = 0.0
        var obligations = 0.0
        var discretionarySpending = 0.0
        val countedTxs = mutableListOf<Transaction>()

        for (tx in transactions) {
            // Only count transactions that happened AFTER the anchor snapshot was saved,
            // unless the user explicitly opted a backdated manual entry into Bank Balance.
            if (tx.timestampMillis <= snapshot.anchorTimestampMillis && tx.id !in includedBackdatedTxIds) continue
            // Skip internal transfers so shuffling money between accounts doesn't distort totals.
            if (tx.isInternalTransfer()) continue

            countedTxs.add(tx)

            // Add credits to income, and separate debits into fixed obligations vs. discretionary spending.
            when (tx.type as TransactionType?) {
                TransactionType.CREDIT -> income += tx.amount
                TransactionType.DEBIT -> {
                    val isObligation = !tx.linkedBillId.isNullOrBlank() ||
                        !tx.linkedDebtId.isNullOrBlank() ||
                        !tx.isDiscretionary
                    if (isObligation) {
                        obligations += tx.amount
                    } else {
                        discretionarySpending += tx.amount
                    }
                }
                null -> Unit
            }
        }

        val spending = obligations + discretionarySpending
        val netDelta = income - spending
        val liveBalance = snapshot.anchorBalance + netDelta

        // Pass the live balance to `withMonthEndThreshold` to layer in upcoming bills and health status.
        return withMonthEndThreshold(
            state = LiveCashBufferState(
                anchorBalance = snapshot.anchorBalance,
                anchorTimestampMillis = snapshot.anchorTimestampMillis,
                postAnchorIncome = income,
                postAnchorSpending = spending,
                postAnchorObligations = obligations,
                postAnchorDiscretionarySpending = discretionarySpending,
                netDeltaSinceAnchor = netDelta,
                liveBalance = liveBalance,
                postAnchorTransactions = countedTxs.sortedByDescending { it.timestampMillis }
            ),
            pendingMonthEndObligations = pendingMonthEndObligations,
            remainingExpectedIncome = remainingExpectedIncome,
            minimumThreshold = minimumThreshold
        )
    }

    /**
     * Takes an existing [state] and layers on [pendingMonthEndObligations], [remainingExpectedIncome],
     * and [minimumThreshold], calling [evaluateMonthEndBuffer] to compute the final [BufferHealthLevel].
     */
    fun withMonthEndThreshold(
        state: LiveCashBufferState,
        pendingMonthEndObligations: Double,
        remainingExpectedIncome: Double = 0.0,
        minimumThreshold: Double = 250.0
    ): LiveCashBufferState {
        val threshold = minimumThreshold.coerceAtLeast(0.0)
        val projectedMonthEnd = state.liveBalance + remainingExpectedIncome - pendingMonthEndObligations
        // How much extra cushion exists RIGHT NOW above unpaid bills AND the safety floor (never below $0).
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
