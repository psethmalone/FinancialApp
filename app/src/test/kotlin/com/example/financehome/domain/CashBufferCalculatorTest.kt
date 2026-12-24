package com.example.financehome.domain

import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionSource
import com.example.financehome.data.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Test

class CashBufferCalculatorTest {

    private fun makeTx(
        id: String,
        amount: Double,
        type: TransactionType,
        timestamp: Long,
        merchant: String = "Test Merchant",
        category: String = "Food & Dining"
    ) = Transaction(
        id = id,
        amount = amount,
        merchant = merchant,
        category = category,
        type = type,
        source = TransactionSource.MANUAL,
        timestampMillis = timestamp,
        rawNotificationText = null,
        notes = null,
        isDiscretionary = true
    )

    @Test
    fun spendingDecreasesBufferAndIncomeIncreasesBuffer() {
        val anchorTime = 1_000_000L
        val snapshot = CashBufferSnapshot(anchorBalance = 1500.0, anchorTimestampMillis = anchorTime)

        val txs = listOf(
            // Old historical tx before anchor -> should be ignored
            makeTx("old1", 200.0, TransactionType.DEBIT, 500_000L),
            // Exact anchor timestamp -> ignored
            makeTx("edge", 50.0, TransactionType.DEBIT, anchorTime),
            // Post-anchor spending -> reduces buffer
            makeTx("spend1", 45.25, TransactionType.DEBIT, 1_001_000L, merchant = "Trader Joe's"),
            makeTx("spend2", 14.75, TransactionType.DEBIT, 1_002_000L, merchant = "Chipotle"),
            // Post-anchor credit/refund -> increases buffer
            makeTx("credit1", 120.00, TransactionType.CREDIT, 1_003_000L, merchant = "Refund"),
            // Internal transfer -> should not affect net buffer
            makeTx("xfer1", 300.0, TransactionType.DEBIT, 1_004_000L, merchant = "Transfer to Savings", category = "Transfers")
        )

        val state = CashBufferCalculator.calculateLiveBuffer(snapshot, txs)

        assertEquals(1500.0, state.anchorBalance, 0.001)
        assertEquals(120.0, state.postAnchorIncome, 0.001)
        assertEquals(60.0, state.postAnchorSpending, 0.001)
        assertEquals(60.0, state.netDeltaSinceAnchor, 0.001)
        assertEquals(1560.0, state.liveBalance, 0.001)
    }

    @Test
    fun deletingTransactionRestoresBuffer() {
        val anchorTime = 1_000_000L
        val snapshot = CashBufferSnapshot(anchorBalance = 500.0, anchorTimestampMillis = anchorTime)
        val spend = makeTx("tx1", 80.0, TransactionType.DEBIT, 1_001_000L)

        val afterSpend = CashBufferCalculator.calculateLiveBuffer(snapshot, listOf(spend))
        assertEquals(420.0, afterSpend.liveBalance, 0.001)

        val afterDelete = CashBufferCalculator.calculateLiveBuffer(snapshot, emptyList())
        assertEquals(500.0, afterDelete.liveBalance, 0.001)
    }

    @Test
    fun nullTransactionTypeInCorruptedRowIsIgnoredSafely() {
        val anchorTime = 1_000_000L
        val snapshot = CashBufferSnapshot(anchorBalance = 500.0, anchorTimestampMillis = anchorTime)
        val validSpend = makeTx("tx1", 40.0, TransactionType.DEBIT, 1_001_000L)
        val corrupted = makeTx("tx2", 99.0, TransactionType.DEBIT, 1_002_000L)

        // Simulate legacy Room row with null type via reflection
        val field = Transaction::class.java.getDeclaredField("type")
        field.isAccessible = true
        field.set(corrupted, null)

        val result = CashBufferCalculator.calculateLiveBuffer(snapshot, listOf(validSpend, corrupted))
        assertEquals(460.0, result.liveBalance, 0.001)
        assertEquals(40.0, result.postAnchorSpending, 0.001)
        assertEquals(0.0, result.postAnchorIncome, 0.001)
    }

    @Test
    fun monthEndBufferThresholdClassifiesHealthyTightAndBelowThreshold() {
        val snapshot = CashBufferSnapshot(anchorBalance = 1200.0, anchorTimestampMillis = 1_000_000L)

        val healthy = CashBufferCalculator.calculateLiveBuffer(
            snapshot = snapshot,
            transactions = emptyList(),
            pendingMonthEndObligations = 600.0,
            remainingExpectedIncome = 0.0,
            minimumThreshold = 250.0
        )
        assertEquals(600.0, healthy.projectedMonthEndBuffer, 0.001)
        assertEquals(350.0, healthy.availableAboveThreshold, 0.001)
        assertEquals(BufferHealthLevel.HEALTHY, healthy.bufferHealth)

        val tight = CashBufferCalculator.withMonthEndThreshold(
            state = healthy,
            pendingMonthEndObligations = 1000.0,
            remainingExpectedIncome = 0.0,
            minimumThreshold = 250.0
        )
        assertEquals(200.0, tight.projectedMonthEndBuffer, 0.001)
        assertEquals(0.0, tight.availableAboveThreshold, 0.001)
        assertEquals(BufferHealthLevel.TIGHT, tight.bufferHealth)

        val below = CashBufferCalculator.withMonthEndThreshold(
            state = healthy,
            pendingMonthEndObligations = 1350.0,
            remainingExpectedIncome = 0.0,
            minimumThreshold = 250.0
        )
        assertEquals(-150.0, below.projectedMonthEndBuffer, 0.001)
        assertEquals(BufferHealthLevel.BELOW_THRESHOLD, below.bufferHealth)
    }

    @Test
    fun balanceTracksIncomeMinusObligationsAndDiscretionarySpending() {
        val anchorTime = 1_000_000L
        val snapshot = CashBufferSnapshot(anchorBalance = 500.0, anchorTimestampMillis = anchorTime)
        val txs = listOf(
            makeTx("inc", 1600.0, TransactionType.CREDIT, 1_001_000L, merchant = "Payroll", category = "Income"),
            makeTx("bill", 900.0, TransactionType.DEBIT, 1_002_000L, merchant = "Rent", category = "Housing")
                .copy(isDiscretionary = false, linkedBillId = "b_rent"),
            makeTx("spend", 120.0, TransactionType.DEBIT, 1_003_000L, merchant = "Groceries", category = "Groceries")
        )

        val state = CashBufferCalculator.calculateLiveBuffer(snapshot, txs)

        assertEquals(1600.0, state.postAnchorIncome, 0.001)
        assertEquals(900.0, state.postAnchorObligations, 0.001)
        assertEquals(120.0, state.postAnchorDiscretionarySpending, 0.001)
        assertEquals(1020.0, state.postAnchorSpending, 0.001)
        // 500 + 1600 - 900 - 120 = 1080
        assertEquals(1080.0, state.liveBalance, 0.001)
    }

    @Test
    fun includedBackdatedTxIds_countsOptedInBackdatedTxAndPopulatesLedger() {
        val anchorTime = 1_000_000L
        val snapshot = CashBufferSnapshot(anchorBalance = 1000.0, anchorTimestampMillis = anchorTime)
        val backdatedIgnored = makeTx("old_skip", 75.0, TransactionType.DEBIT, 500_000L, merchant = "Old Ignored")
        val backdatedOptIn = makeTx("old_optin", 40.0, TransactionType.DEBIT, 600_000L, merchant = "Opted-In Yesterday")
        val postAnchorCredit = makeTx("new_inc", 200.0, TransactionType.CREDIT, 1_100_000L, merchant = "Refund")

        val state = CashBufferCalculator.calculateLiveBuffer(
            snapshot = snapshot,
            transactions = listOf(backdatedIgnored, backdatedOptIn, postAnchorCredit),
            includedBackdatedTxIds = setOf("old_optin")
        )
        // 1000 + 200 - 40 = 1160 (old_skip excluded)
        assertEquals(1160.0, state.liveBalance, 0.001)
        assertEquals(listOf("new_inc", "old_optin"), state.postAnchorTransactions.map { it.id })

        val withThreshold = CashBufferCalculator.withMonthEndThreshold(
            state = state,
            pendingMonthEndObligations = 300.0,
            minimumThreshold = 250.0
        )
        assertEquals(listOf("new_inc", "old_optin"), withThreshold.postAnchorTransactions.map { it.id })
    }
}
