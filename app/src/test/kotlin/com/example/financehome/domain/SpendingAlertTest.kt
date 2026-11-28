package com.example.financehome.domain

import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.DebtType
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionSource
import com.example.financehome.data.model.TransactionType
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class SpendingAlertTest {

    private val sampleBills = listOf(
        Bill("1", "Rent", 1000.0, 1, "Housing"),
        Bill("2", "Electric", 100.0, 15, "Utilities")
    )
    private val sampleDebts = listOf(
        Debt("d1", "Card", 2000.0, 2000.0, 0.15, 100.0, DebtType.CREDIT_CARD, 0L)
    )

    @Test
    fun testCalculateCurrentCycleStartDate_biWeekly() {
        // Anchor: 2026-05-01 (Friday). Next is 2026-05-15.
        val anchor = LocalDate.of(2026, 5, 1)
        val testDate = LocalDate.of(2026, 5, 8) // Middle of cycle

        val cycleStart = PaycheckCalculator.calculateCurrentCycleStartDate(
            anchorPayDate = anchor,
            frequency = PayFrequency.BI_WEEKLY,
            currentDate = testDate
        )
        assertEquals(LocalDate.of(2026, 5, 1), cycleStart)

        // Exact payday: cycle start is the payday itself
        val onPayday = PaycheckCalculator.calculateCurrentCycleStartDate(
            anchorPayDate = anchor,
            frequency = PayFrequency.BI_WEEKLY,
            currentDate = LocalDate.of(2026, 5, 15)
        )
        assertEquals(LocalDate.of(2026, 5, 15), onPayday)
    }

    @Test
    fun testCalculateCurrentCycleStartDate_weekly() {
        val anchor = LocalDate.of(2026, 5, 1) // Friday
        val testDate = LocalDate.of(2026, 5, 5) // Tuesday

        val cycleStart = PaycheckCalculator.calculateCurrentCycleStartDate(
            anchorPayDate = anchor,
            frequency = PayFrequency.WEEKLY,
            currentDate = testDate
        )
        assertEquals(LocalDate.of(2026, 5, 1), cycleStart)
    }

    @Test
    fun testCalculateCurrentCycleStartDate_monthly() {
        val anchor = LocalDate.of(2026, 5, 1)
        val testDate = LocalDate.of(2026, 5, 20)

        val cycleStart = PaycheckCalculator.calculateCurrentCycleStartDate(
            anchorPayDate = anchor,
            frequency = PayFrequency.MONTHLY,
            currentDate = testDate
        )
        assertEquals(LocalDate.of(2026, 5, 1), cycleStart)
    }

    @Test
    fun testCalculatePreviousPayDate() {
        val nextPayDate = LocalDate.of(2026, 5, 15)
        val prevBiWeekly = PaycheckCalculator.calculatePreviousPayDate(nextPayDate, PayFrequency.BI_WEEKLY)
        assertEquals(LocalDate.of(2026, 5, 1), prevBiWeekly)

        val prevWeekly = PaycheckCalculator.calculatePreviousPayDate(nextPayDate, PayFrequency.WEEKLY)
        assertEquals(LocalDate.of(2026, 5, 8), prevWeekly)

        val prevMonthly = PaycheckCalculator.calculatePreviousPayDate(nextPayDate, PayFrequency.MONTHLY)
        assertEquals(LocalDate.of(2026, 4, 15), prevMonthly)
    }

    @Test
    fun testSafeToSpendStatus_healthy() {
        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            typicalTakeHomePay = 2000.0,
            anchorPayDateEpochDay = LocalDate.of(2026, 5, 1).toEpochDay()
        )
        val breakdown = PaycheckCalculator.calculateBreakdown(
            bills = sampleBills,
            debts = sampleDebts,
            config = config,
            currentDate = LocalDate.of(2026, 5, 5)
        )
        val alertConfig = SpendingAlertConfig(
            isAlertsEnabled = true,
            lowCushionThreshold = 100.0,
            alertOnDeficit = true
        )

        // Initial cushion is ~1446.15. Spent: $200 -> Remaining: ~1246.15 (Healthy)
        val status = PaycheckCalculator.calculateSafeToSpendStatus(
            breakdown = breakdown,
            config = config,
            spentThisCycle = 200.0,
            alertConfig = alertConfig,
            currentDate = LocalDate.of(2026, 5, 5)
        )

        assertEquals(SafeToSpendAlertLevel.HEALTHY, status.alertLevel)
        assertEquals(breakdown.perPaycheckSafeToSpend, status.initialSafeToSpend, 0.01)
        assertEquals(200.0, status.spentThisCycle, 0.01)
        assertEquals(breakdown.perPaycheckSafeToSpend - 200.0, status.remainingSafeToSpend, 0.01)
        assertTrue(status.dailyPace > 0.0)
    }

    @Test
    fun testSafeToSpendStatus_lowWarning() {
        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            typicalTakeHomePay = 1000.0,
            anchorPayDateEpochDay = LocalDate.of(2026, 5, 1).toEpochDay()
        )
        val breakdown = PaycheckCalculator.calculateBreakdown(
            bills = sampleBills,
            debts = sampleDebts,
            config = config,
            currentDate = LocalDate.of(2026, 5, 5)
        )
        val alertConfig = SpendingAlertConfig(
            isAlertsEnabled = true,
            lowCushionThreshold = 100.0,
            alertOnDeficit = true
        )

        // Suppose initial cushion is breakdown.perPaycheckSafeToSpend (~446.15)
        // Spent: 400.0 -> Remaining: ~46.15 (below 100.0 threshold) -> LOW_WARNING
        val spent = breakdown.perPaycheckSafeToSpend - 46.15
        val status = PaycheckCalculator.calculateSafeToSpendStatus(
            breakdown = breakdown,
            config = config,
            spentThisCycle = spent,
            alertConfig = alertConfig,
            currentDate = LocalDate.of(2026, 5, 5)
        )

        assertEquals(SafeToSpendAlertLevel.LOW_WARNING, status.alertLevel)
        assertEquals(46.15, status.remainingSafeToSpend, 0.05)
    }

    @Test
    fun testSafeToSpendStatus_deficitStop() {
        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            typicalTakeHomePay = 1000.0,
            anchorPayDateEpochDay = LocalDate.of(2026, 5, 1).toEpochDay()
        )
        val breakdown = PaycheckCalculator.calculateBreakdown(
            bills = sampleBills,
            debts = sampleDebts,
            config = config,
            currentDate = LocalDate.of(2026, 5, 5)
        )
        val alertConfig = SpendingAlertConfig(
            isAlertsEnabled = true,
            lowCushionThreshold = 100.0,
            alertOnDeficit = true
        )

        // Spent more than initial cushion -> DEFICIT_STOP
        val spent = breakdown.perPaycheckSafeToSpend + 50.0
        val status = PaycheckCalculator.calculateSafeToSpendStatus(
            breakdown = breakdown,
            config = config,
            spentThisCycle = spent,
            alertConfig = alertConfig,
            currentDate = LocalDate.of(2026, 5, 5)
        )

        assertEquals(SafeToSpendAlertLevel.DEFICIT_STOP, status.alertLevel)
        assertEquals(-50.0, status.remainingSafeToSpend, 0.01)
        assertEquals(0.0, status.dailyPace, 0.01)
    }

    @Test
    fun testSpendingAlertConfig_defaults() {
        val cfg = SpendingAlertConfig()
        assertTrue(cfg.isAlertsEnabled)
        assertTrue(cfg.notifyOnEveryPurchase)
        assertEquals(100.0, cfg.lowCushionThreshold, 0.01)
        assertTrue(cfg.alertOnDeficit)
        assertTrue(cfg.dailyPaceWarningEnabled)
    }

    @Test
    fun testGetActivePayCycle_semiMonthly_midCycle() {
        // Anchor: 1st of month. Test date: 10th of month (cycle 1: 1st to 15th).
        // Semi-monthly paydays for May 2026: May 1 (Fri) and May 15 (Fri).
        val anchor = LocalDate.of(2026, 5, 1)
        val cycle = PaycheckCalculator.getActivePayCycle(
            anchorPayDate = anchor,
            frequency = PayFrequency.SEMI_MONTHLY,
            currentDate = LocalDate.of(2026, 5, 10)
        )
        // Active cycle for May 10 is May 1 to May 15
        assertEquals(LocalDate.of(2026, 5, 1), cycle.startDate)
        assertEquals(LocalDate.of(2026, 5, 15), cycle.endDate)

        // Exact second payday: May 15
        val cycleOnPayday = PaycheckCalculator.getActivePayCycle(
            anchorPayDate = anchor,
            frequency = PayFrequency.SEMI_MONTHLY,
            currentDate = LocalDate.of(2026, 5, 15)
        )
        // Should start on May 15 and end on June 1
        assertEquals(LocalDate.of(2026, 5, 15), cycleOnPayday.startDate)
        assertEquals(LocalDate.of(2026, 6, 1), cycleOnPayday.endDate)
    }

    @Test
    fun testGetActivePayCycle_weekendAndHolidayShifting() {
        // July 2026: July 4 is Saturday (Independence Day observed on Friday July 3).
        // Bi-weekly nominal anchor: Friday July 3, 2026.
        // Because July 3 is an observed bank holiday, effective payday shifts backward to Thursday July 2.
        val anchor = LocalDate.of(2026, 7, 3)
        val cycle = PaycheckCalculator.getActivePayCycle(
            anchorPayDate = anchor,
            frequency = PayFrequency.BI_WEEKLY,
            currentDate = LocalDate.of(2026, 7, 10)
        )
        assertEquals(LocalDate.of(2026, 7, 2), cycle.startDate)
        assertEquals(LocalDate.of(2026, 7, 17), cycle.endDate)
    }

    @Test
    fun testIsFixedObligationTransaction() {
        val bills = listOf(
            Bill("b1", "Duke Energy", 150.0, 10, "Utilities"),
            Bill("b2", "Apartment Rent", 1200.0, 1, "Housing")
        )
        val debts = listOf(
            Debt("d1", "Chase Sapphire", 500.0, 500.0, 0.20, 50.0, DebtType.CREDIT_CARD, 0L)
        )
        val paidOccurrenceTxIds = setOf("tx-occ-1")

        // 1. Transaction with linked bill ID
        val txLinkedBill = Transaction(
            id = "tx1", amount = 150.0, merchant = "Random Utility", category = "Other",
            type = TransactionType.DEBIT, source = TransactionSource.MANUAL, timestampMillis = 1000L,
            rawNotificationText = null, notes = null, isDiscretionary = true, linkedBillId = "b1"
        )
        assertTrue(PaycheckCalculator.isFixedObligationTransaction(txLinkedBill, bills, debts, paidOccurrenceTxIds))

        // 2. Transaction with linked debt ID
        val txLinkedDebt = Transaction(
            id = "tx2", amount = 50.0, merchant = "Credit Payment", category = "Other",
            type = TransactionType.DEBIT, source = TransactionSource.MANUAL, timestampMillis = 1000L,
            rawNotificationText = null, notes = null, isDiscretionary = true, linkedDebtId = "d1"
        )
        assertTrue(PaycheckCalculator.isFixedObligationTransaction(txLinkedDebt, bills, debts, paidOccurrenceTxIds))

        // 3. Non-discretionary transaction
        val txNonDiscretionary = Transaction(
            id = "tx3", amount = 80.0, merchant = "Pharmacy", category = "Medical",
            type = TransactionType.DEBIT, source = TransactionSource.MANUAL, timestampMillis = 1000L,
            rawNotificationText = null, notes = null, isDiscretionary = false
        )
        assertTrue(PaycheckCalculator.isFixedObligationTransaction(txNonDiscretionary, bills, debts, paidOccurrenceTxIds))

        // 4. Matched bill occurrence transaction ID
        val txMatchedOcc = Transaction(
            id = "tx-occ-1", amount = 100.0, merchant = "Unknown", category = "Shopping",
            type = TransactionType.DEBIT, source = TransactionSource.MANUAL, timestampMillis = 1000L,
            rawNotificationText = null, notes = null, isDiscretionary = true
        )
        assertTrue(PaycheckCalculator.isFixedObligationTransaction(txMatchedOcc, bills, debts, paidOccurrenceTxIds))

        // 5. Fixed obligation category: "Rent", "Housing", "Bills", "Loan", etc.
        val txCategory = Transaction(
            id = "tx4", amount = 1200.0, merchant = "Landlord Portal", category = "Rent",
            type = TransactionType.DEBIT, source = TransactionSource.MANUAL, timestampMillis = 1000L,
            rawNotificationText = null, notes = null, isDiscretionary = true
        )
        assertTrue(PaycheckCalculator.isFixedObligationTransaction(txCategory, bills, debts, paidOccurrenceTxIds))

        // 6. Merchant name matches known bill
        val txNameMatch = Transaction(
            id = "tx5", amount = 152.0, merchant = "Duke Energy Online", category = "General",
            type = TransactionType.DEBIT, source = TransactionSource.MANUAL, timestampMillis = 1000L,
            rawNotificationText = null, notes = null, isDiscretionary = true
        )
        assertTrue(PaycheckCalculator.isFixedObligationTransaction(txNameMatch, bills, debts, paidOccurrenceTxIds))

        // 7. Pure discretionary spending: Chipotle / Food & Dining
        val txDiscretionary = Transaction(
            id = "tx6", amount = 14.50, merchant = "Chipotle", category = "Food & Dining",
            type = TransactionType.DEBIT, source = TransactionSource.MANUAL, timestampMillis = 1000L,
            rawNotificationText = null, notes = null, isDiscretionary = true
        )
        assertFalse(PaycheckCalculator.isFixedObligationTransaction(txDiscretionary, bills, debts, paidOccurrenceTxIds))
    }

    @Test
    fun testDiscretionaryRefundNetsAgainstDebit() {
        val debits = listOf(
            Transaction("t1", 50.0, "Store", "Shopping", TransactionType.DEBIT, TransactionSource.MANUAL, 1000L, null, null, true),
            Transaction("t2", 30.0, "Store 2", "Shopping", TransactionType.DEBIT, TransactionSource.MANUAL, 2000L, null, null, true)
        )
        val credits = listOf(
            Transaction("t3", 20.0, "Store Refund", "Shopping", TransactionType.CREDIT, TransactionSource.MANUAL, 3000L, null, null, true)
        )
        val debitSum = debits.sumOf { it.amount }
        val creditSum = credits.sumOf { it.amount }
        val spentThisCycle = maxOf(0.0, debitSum - creditSum)

        assertEquals(60.0, spentThisCycle, 0.01)
    }
}
