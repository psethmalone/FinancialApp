package com.example.financehome.domain

import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.BillOccurrenceEntity
import com.example.financehome.data.model.BillRecurrence
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.DebtType
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionSource
import com.example.financehome.data.model.TransactionType
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ObligationInsightsTest {

    @Test
    fun billMonthlyEquivalentAmount_scalesAcrossAllRecurrences() {
        val monthly = Bill("b1", "Rent", 1500.0, 1, "Housing", recurrence = BillRecurrence.MONTHLY)
        val biWeekly = Bill("b2", "Lawn", 100.0, 1, "Other", recurrence = BillRecurrence.BI_WEEKLY)
        val weekly = Bill("b3", "Childcare", 50.0, 1, "Other", recurrence = BillRecurrence.WEEKLY)
        val yearly = Bill("b4", "Prime", 120.0, 1, "Subscriptions", recurrence = BillRecurrence.YEARLY)

        assertEquals(1500.0, monthly.monthlyEquivalentAmount(), 0.01)
        assertEquals(216.67, biWeekly.monthlyEquivalentAmount(), 0.02)
        assertEquals(216.67, weekly.monthlyEquivalentAmount(), 0.02)
        assertEquals(10.0, yearly.monthlyEquivalentAmount(), 0.01)
    }

    @Test
    fun prioritizeActiveDebts_respectsAvalancheAndSnowballAndIgnoresZeroBalance() {
        val highApr = Debt("d1", "Credit Card", 4000.0, 3000.0, 0.24, 100.0, DebtType.CREDIT_CARD, 0L)
        val lowBal = Debt("d2", "Medical", 1000.0, 600.0, 0.06, 40.0, DebtType.OTHER, 0L)
        val paidOff = Debt("d3", "Old Loan", 2000.0, 0.0, 0.30, 80.0, DebtType.LOAN, 0L)

        val avalanche = DebtCalculator.prioritizeActiveDebts(listOf(lowBal, highApr, paidOff), PayoffStrategy.AVALANCHE)
        assertEquals(listOf("d1", "d2"), avalanche.map { it.id })

        val snowball = DebtCalculator.prioritizeActiveDebts(listOf(lowBal, highApr, paidOff), PayoffStrategy.SNOWBALL)
        assertEquals(listOf("d2", "d1"), snowball.map { it.id })
    }

    @Test
    fun estimateLumpSumPaymentImpact_calculatesSavingsAndGuardsUnderpayment() {
        val minImpact = DebtCalculator.estimateLumpSumPaymentImpact(
            balance = 5000.0,
            annualApr = 0.20,
            minimumPayment = 150.0,
            paymentAmount = 150.0
        )
        assertEquals(4850.0, minImpact.newBalance, 0.01)
        assertEquals(0.0, minImpact.extraOverMinimum, 0.01)
        assertEquals(0.0, minImpact.interestSavedVsMinimum, 0.01)
        assertFalse(minImpact.paysOffInFull)

        val extraImpact = DebtCalculator.estimateLumpSumPaymentImpact(
            balance = 5000.0,
            annualApr = 0.20,
            minimumPayment = 150.0,
            paymentAmount = 450.0
        )
        assertEquals(4550.0, extraImpact.newBalance, 0.01)
        assertEquals(300.0, extraImpact.extraOverMinimum, 0.01)
        assertTrue(extraImpact.interestSavedVsMinimum > 100.0)
        assertTrue(extraImpact.monthsShavedVsMinimum >= 2)

        val fullImpact = DebtCalculator.estimateLumpSumPaymentImpact(
            balance = 5000.0,
            annualApr = 0.20,
            minimumPayment = 150.0,
            paymentAmount = 5000.0
        )
        assertTrue(fullImpact.paysOffInFull)
        assertEquals(0.0, fullImpact.newBalance, 0.01)
        assertTrue(fullImpact.interestSavedVsMinimum > 1000.0)

        // Under-interest minimum payment safeguard (should not return Infinity/NaN)
        val underInterestImpact = DebtCalculator.estimateLumpSumPaymentImpact(
            balance = 10000.0,
            annualApr = 0.24,
            minimumPayment = 150.0,
            paymentAmount = 250.0
        )
        assertTrue(underInterestImpact.interestSavedVsMinimum.isFinite())
        assertEquals(5.0, underInterestImpact.monthlyInterestReduction, 0.01)
    }

    @Test
    fun computeAllInsights_resolvesUrgencyPaydayWindowProgressAndDebtRanks() {
        val today = LocalDate.of(2026, 12, 10)
        val nextPayday = LocalDate.of(2026, 12, 18) // Friday Dec 18
        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            typicalTakeHomePay = 2200.0,
            anchorPayDateEpochDay = nextPayday.toEpochDay()
        )

        val rentPaid = Bill(
            id = "b_rent",
            name = "Rent",
            amount = 1400.0,
            dueDayOfMonth = 1,
            category = "Housing",
            isPaidThisMonth = true,
            nextDueDateEpochDay = LocalDate.of(2027, 1, 1).toEpochDay(),
            lastSettledDateEpochDay = LocalDate.of(2026, 12, 1).toEpochDay()
        )
        val waterOverdue = Bill(
            id = "b_water",
            name = "Water",
            amount = 65.0,
            dueDayOfMonth = 5,
            category = "Utilities"
        )
        val internetDueToday = Bill(
            id = "b_net",
            name = "Internet",
            amount = 80.0,
            dueDayOfMonth = 10,
            category = "Phone/Internet"
        )
        val powerDueSoon = Bill(
            id = "b_power",
            name = "Electric",
            amount = 120.0,
            dueDayOfMonth = 14,
            category = "Utilities"
        )
        val phoneLater = Bill(
            id = "b_phone",
            name = "Mobile",
            amount = 70.0,
            dueDayOfMonth = 25,
            category = "Phone/Internet"
        )

        val cardHighApr = Debt(
            id = "d_card",
            name = "Visa Rewards",
            originalBalance = 4000.0,
            currentBalance = 2000.0, // 50% paid
            apr = 0.24,
            minimumPayment = 100.0,
            type = DebtType.CREDIT_CARD,
            createdAtMillis = 0L,
            dueDayOfMonth = 12
        )
        val autoLowBal = Debt(
            id = "d_auto",
            name = "Small Loan",
            originalBalance = 1500.0,
            currentBalance = 500.0, // 67% paid
            apr = 0.06,
            minimumPayment = 75.0,
            type = DebtType.LOAN,
            createdAtMillis = 0L,
            dueDayOfMonth = 22
        )

        val bills = listOf(rentPaid, waterOverdue, internetDueToday, powerDueSoon, phoneLater)
        val debts = listOf(cardHighApr, autoLowBal)
        val breakdown = PaycheckCalculator.calculateBreakdown(bills, debts, config, currentDate = today)

        val (billStatuses, debtStatuses, summary) = ObligationInsightsCalculator.computeAllInsights(
            bills = bills,
            debts = debts,
            occurrences = emptyList(),
            paycheckConfig = config,
            paycheckBreakdown = breakdown,
            strategy = PayoffStrategy.AVALANCHE,
            currentDate = today
        )

        // Urgency classification
        val statusById = billStatuses.associateBy { it.bill.id }
        assertEquals(DueUrgency.PAID, statusById["b_rent"]?.urgency)
        assertEquals(DueUrgency.OVERDUE, statusById["b_water"]?.urgency)
        assertEquals(-5L, statusById["b_water"]?.daysUntilDue)
        assertEquals(DueUrgency.DUE_TODAY, statusById["b_net"]?.urgency)
        assertEquals(DueUrgency.DUE_SOON, statusById["b_power"]?.urgency)
        assertEquals(DueUrgency.UPCOMING, statusById["b_phone"]?.urgency)

        // Unpaid items sort first by earliest date, paid last
        assertEquals("b_water", billStatuses.first().bill.id)
        assertEquals("b_rent", billStatuses.last().bill.id)

        // Before next payday (Dec 18): Water ($65, Dec 5), Internet ($80, Dec 10), Electric ($120, Dec 14), Visa ($100, Dec 12) = $365 across 4 items
        assertEquals(4, summary.dueBeforeNextPaycheckCount)
        assertEquals(365.0, summary.dueBeforeNextPaycheckTotal, 0.01)

        // This month totals: Bills (1400+65+80+120+70=1735) + Debts (100+75=175) = 1910; Paid = 1400; Remaining = 510
        assertEquals(1910.0, summary.thisMonthObligationsTotal, 0.01)
        assertEquals(1400.0, summary.thisMonthPaidTotal, 0.01)
        assertEquals(510.0, summary.thisMonthRemainingTotal, 0.01)
        assertEquals(1, summary.paidCountThisMonth)
        assertEquals(7, summary.totalCountThisMonth)

        // Avalanche priority rank & paydown progress
        val debtStatusMap = debtStatuses.associateBy { it.debt.id }
        assertTrue(debtStatusMap["d_card"]!!.isPriorityTarget)
        assertEquals(1, debtStatusMap["d_card"]!!.payoffOrderRank)
        assertEquals(0.5f, debtStatusMap["d_card"]!!.payoffProgressFraction, 0.01f)
        assertEquals(40.0, debtStatusMap["d_card"]!!.estimatedMonthlyInterest, 0.01) // 2000 * 0.24 / 12
        assertEquals(2, debtStatusMap["d_auto"]!!.payoffOrderRank)
    }

    @Test
    fun buildBillPaymentHistory_deduplicatesMatchedOccurrencesAndSortsNewestFirst() {
        val bill = Bill("b1", "Electric", 120.0, 15, "Utilities")
        val decDate = LocalDate.of(2026, 12, 15)
        val novDate = LocalDate.of(2026, 11, 15)
        val zone = ZoneId.systemDefault()

        val txDec = Transaction(
            id = "tx_dec",
            amount = 134.50,
            merchant = "Electric",
            category = "Utilities",
            type = TransactionType.DEBIT,
            source = TransactionSource.MANUAL,
            timestampMillis = decDate.atStartOfDay(zone).toInstant().toEpochMilli(),
            rawNotificationText = null,
            notes = "Variable winter spike",
            isDiscretionary = false,
            linkedBillId = "b1"
        )
        // Occurrence pointing to tx_dec -> must NOT duplicate txDec!
        val occDec = BillOccurrenceEntity(
            billId = "b1",
            dueDateEpochDay = decDate.toEpochDay(),
            isPaid = true,
            paidDateEpochDay = decDate.toEpochDay(),
            matchedTransactionId = "tx_dec",
            amount = 134.50
        )
        // Occurrence toggled manually without transaction link -> included cleanly
        val occNov = BillOccurrenceEntity(
            billId = "b1",
            dueDateEpochDay = novDate.toEpochDay(),
            isPaid = true,
            paidDateEpochDay = novDate.toEpochDay(),
            matchedTransactionId = null,
            amount = 112.00
        )

        val history = ObligationInsightsCalculator.buildBillPaymentHistory(
            bills = listOf(bill),
            occurrences = listOf(occDec, occNov),
            transactions = listOf(txDec)
        )["b1"].orEmpty()

        assertEquals(2, history.size)
        assertEquals(134.50, history[0].amount, 0.01)
        assertFalse(history[0].isOccurrenceOnly)
        assertEquals(112.00, history[1].amount, 0.01)
        assertTrue(history[1].isOccurrenceOnly)
    }

    @Test
    fun buildDebtPaymentHistory_filtersLinkedDebitsAndSortsNewestFirst() {
        val debt = Debt("d1", "Chase Card", 2000.0, 1500.0, 0.22, 75.0, DebtType.CREDIT_CARD, 0L)
        val zone = ZoneId.systemDefault()
        val olderMs = LocalDate.of(2026, 11, 5).atStartOfDay(zone).toInstant().toEpochMilli()
        val newerMs = LocalDate.of(2026, 12, 3).atStartOfDay(zone).toInstant().toEpochMilli()

        val txOld = Transaction(
            id = "tx1",
            amount = 100.0,
            merchant = "Chase Card Payment",
            category = "Debts",
            type = TransactionType.DEBIT,
            source = TransactionSource.MANUAL,
            timestampMillis = olderMs,
            rawNotificationText = null,
            notes = "Extra $25",
            isDiscretionary = false,
            linkedDebtId = "d1"
        )
        val txNew = Transaction(
            id = "tx2",
            amount = 250.0,
            merchant = "Chase Card Payment",
            category = "Debts",
            type = TransactionType.DEBIT,
            source = TransactionSource.MANUAL,
            timestampMillis = newerMs,
            rawNotificationText = null,
            notes = "Extra $175",
            isDiscretionary = false,
            linkedDebtId = "d1"
        )
        val txOther = Transaction(
            id = "tx3",
            amount = 50.0,
            merchant = "Other",
            category = "Debts",
            type = TransactionType.DEBIT,
            source = TransactionSource.MANUAL,
            timestampMillis = newerMs,
            rawNotificationText = null,
            notes = null,
            isDiscretionary = false,
            linkedDebtId = "d_other"
        )

        val history = ObligationInsightsCalculator.buildDebtPaymentHistory(
            debts = listOf(debt),
            transactions = listOf(txOld, txNew, txOther)
        )["d1"].orEmpty()

        assertEquals(2, history.size)
        assertEquals(250.0, history[0].amount, 0.01)
        assertEquals(100.0, history[1].amount, 0.01)
    }
}
