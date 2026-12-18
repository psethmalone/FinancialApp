package com.example.financehome.domain

import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.BillOccurrenceEntity
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.DebtType
import com.example.financehome.data.model.RefundableExpenseEntity
import com.example.financehome.data.model.ShiftStatus
import com.example.financehome.data.model.TimePunchEntity
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionSource
import com.example.financehome.data.model.TransactionType
import com.example.financehome.data.model.TravelWeekEntity
import com.example.financehome.util.DateTimeUtils
import org.junit.Assert.*
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class PaycheckCalculatorTest {

    private val sampleBills = listOf(
        Bill("1", "Rent", 1200.0, 1, "Housing"),
        Bill("2", "Electric", 150.0, 10, "Utilities"),
        Bill("3", "Internet", 75.0, 20, "Utilities")
    )

    private val sampleDebts = listOf(
        Debt("d1", "Credit Card", 5000.0, 5000.0, 0.22, 175.0, DebtType.CREDIT_CARD, 0L),
        Debt("d2", "Auto Loan", 12000.0, 12000.0, 0.05, 300.0, DebtType.LOAN, 0L)
    )

    @Test
    fun testBiWeeklyAllocationMath() {
        // Total bills = 1200 + 150 + 75 = 1425
        // Total debt min = 175 + 300 = 475
        // Total fixed nut = 1900/mo
        // Annual fixed nut = 1900 * 12 = 22,800
        // Bi-weekly paychecks = 26
        // Expected per-paycheck reserve = 22,800 / 26 = 876.923...
        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            typicalTakeHomePay = 1800.0,
            anchorPayDateEpochDay = LocalDate.of(2026, 5, 1).toEpochDay()
        )

        val breakdown = PaycheckCalculator.calculateBreakdown(sampleBills, sampleDebts, config)

        assertEquals(1425.0, breakdown.totalMonthlyBills, 0.01)
        assertEquals(475.0, breakdown.totalMonthlyDebtMinimums, 0.01)
        assertEquals(1900.0, breakdown.totalMonthlyFixedNut, 0.01)
        assertEquals(22800.0, breakdown.annualFixedNut, 0.01)
        assertEquals(876.92, breakdown.perPaycheckReserve, 0.05)
        assertEquals(1800.0 - 876.923, breakdown.perPaycheckSafeToSpend, 0.05)
        assertTrue(breakdown.isSurplus)
        assertEquals(0.0, breakdown.deficitAmount, 0.01)
        assertEquals((1800.0 - 876.923) / 14.0, breakdown.dailySafeToSpend, 0.05)
    }

    @Test
    fun testDeficitDetection() {
        // If take-home ($700) is less than per-paycheck reserve (~$876.92)
        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            typicalTakeHomePay = 700.0,
            anchorPayDateEpochDay = LocalDate.of(2026, 5, 1).toEpochDay()
        )

        val breakdown = PaycheckCalculator.calculateBreakdown(sampleBills, sampleDebts, config)

        assertFalse(breakdown.isSurplus)
        assertTrue("Deficit should be positive", breakdown.deficitAmount > 0.0)
        assertEquals(0.0, breakdown.dailySafeToSpend, 0.01)
    }

    @Test
    fun testSemiMonthlyAllocationMath() {
        // 24 paychecks per year
        // 22,800 / 24 = 950.00
        val config = PaycheckConfig(
            frequency = PayFrequency.SEMI_MONTHLY,
            typicalTakeHomePay = 2000.0,
            anchorPayDateEpochDay = LocalDate.of(2026, 5, 1).toEpochDay()
        )

        val breakdown = PaycheckCalculator.calculateBreakdown(sampleBills, sampleDebts, config)

        assertEquals(950.0, breakdown.perPaycheckReserve, 0.01)
        assertEquals(1050.0, breakdown.perPaycheckSafeToSpend, 0.01)
    }

    @Test
    fun testUpcomingBillsInWindow() {
        // Window: May 1 to May 15 (inclusive 1, exclusive 15)
        // Rent is due on 1st, Electric is due on 10th, Internet is due on 20th.
        val start = LocalDate.of(2026, 5, 1)
        val end = LocalDate.of(2026, 5, 15)

        val upcoming = PaycheckCalculator.getUpcomingBills(sampleBills, start, end)

        assertEquals(2, upcoming.size)
        assertEquals("Rent", upcoming[0].name)
        assertEquals("Electric", upcoming[1].name)
    }

    @Test
    fun testThreePaycheckMonthsDetection() {
        val anchor = LocalDate.of(2026, 1, 2)
        val threePayMonths = PaycheckCalculator.findThreePaycheckMonths(2026, anchor)

        // In 2026, January (2, 16, 30) and July (2, 17, 31) have 3 paydays.
        // Additionally, Jan 1, 2027 is New Year's Day (holiday), shifting that payday to Dec 31, 2026,
        // which makes December 2026 also have 3 paydays (Dec 4, 18, 31).
        assertEquals(3, threePayMonths.size)
        assertTrue(threePayMonths.contains("January 2026"))
        assertTrue(threePayMonths.contains("July 2026"))
        assertTrue(threePayMonths.contains("December 2026"))
    }

    @Test
    fun testCohortBThreePaycheckMonths() {
        // If anchor is Friday Jan 9, 2026 (or Nov 27, 2026):
        // Pay dates fall on Jan 9, 23; Feb 6, 20; Mar 6, 20; Apr 3, 17; May 1, 15, 29 (3 in May!); Oct 2, 16, 30 (3 in Oct!)
        val anchor = LocalDate.of(2026, 11, 27)
        val threePayMonths = PaycheckCalculator.findThreePaycheckMonths(2026, anchor)

        assertEquals(2, threePayMonths.size)
        assertTrue(threePayMonths.contains("May 2026"))
        assertTrue(threePayMonths.contains("October 2026"))
    }

    @Test
    fun testPayDateAdvancementFromPastAnchor() {
        // If anchor was set to Friday Nov 13, 2026
        // Today is Tuesday Nov 24, 2026
        // Next payday must automatically advance to Friday Nov 27, 2026!
        val anchor = LocalDate.of(2026, 11, 13)
        val today = LocalDate.of(2026, 11, 24)

        val nextPay = PaycheckCalculator.calculateNextPayDate(anchor, PayFrequency.BI_WEEKLY, today)
        assertEquals(LocalDate.of(2026, 11, 27), nextPay)

        // And following payday must be Dec 11, 2026
        val followingPay = PaycheckCalculator.calculateFollowingPayDate(nextPay, PayFrequency.BI_WEEKLY)
        assertEquals(LocalDate.of(2026, 12, 11), followingPay)
    }

    @Test
    fun testScheduledBillsInWindowAndVariance() {
        // Rent (1st: 1200), Electric (10th: 150), Internet (20th: 75)
        // Paycheck window: Nov 27, 2026 to Dec 11, 2026
        // Bills inside window: Rent (Dec 1: $1200) and Electric (Dec 10: $150) -> Total $1350
        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            typicalTakeHomePay = 1800.0,
            anchorPayDateEpochDay = LocalDate.of(2026, 11, 27).toEpochDay()
        )
        val today = LocalDate.of(2026, 11, 24)
        val breakdown = PaycheckCalculator.calculateBreakdown(sampleBills, sampleDebts, config, today)

        assertEquals(1350.0, breakdown.windowBillsTotal, 0.01)
        assertEquals(2, breakdown.billsDueInPeriod.size)
        assertEquals("Rent", breakdown.billsDueInPeriod[0].bill.name)
        assertEquals(LocalDate.of(2026, 12, 1), breakdown.billsDueInPeriod[0].dueDate)
        assertEquals("Electric", breakdown.billsDueInPeriod[1].bill.name)
        assertEquals(LocalDate.of(2026, 12, 10), breakdown.billsDueInPeriod[1].dueDate)

        // Steady reserve is $876.92. Window bills is $1350. Variance = 876.92 - 1350 = -473.08 (rent peak!)
        assertEquals(-473.08, breakdown.windowVariance, 0.05)
        assertEquals(3, breakdown.daysUntilPay)
    }

    @Test
    fun testMultiPayPeriodProjection() {
        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            typicalTakeHomePay = 1800.0,
            anchorPayDateEpochDay = LocalDate.of(2026, 11, 27).toEpochDay()
        )
        val today = LocalDate.of(2026, 11, 24)
        val breakdown = PaycheckCalculator.calculateBreakdown(sampleBills, sampleDebts, config, today)

        assertEquals(3, breakdown.upcomingPayPeriods.size)

        // Period 1 (Nov 27 - Dec 11): Rent ($1200) + Electric ($150) = $1350
        val p1 = breakdown.upcomingPayPeriods[0]
        assertEquals(1, p1.periodIndex)
        assertEquals(LocalDate.of(2026, 11, 27), p1.payDate)
        assertEquals(LocalDate.of(2026, 12, 11), p1.nextPayDate)
        assertEquals(1350.0, p1.totalBills, 0.01)
        assertEquals(450.0, p1.safeToSpend, 0.01)

        // Period 2 (Dec 11 - Dec 24, shifted from Dec 25 Christmas): Internet ($75) + Credit Card ($175) + Auto Loan ($300) = $550 total obligations
        val p2 = breakdown.upcomingPayPeriods[1]
        assertEquals(2, p2.periodIndex)
        assertEquals(LocalDate.of(2026, 12, 11), p2.payDate)
        assertEquals(LocalDate.of(2026, 12, 24), p2.nextPayDate)
        assertEquals(550.0, p2.totalBills, 0.01)
        assertEquals(550.0, p2.totalObligations, 0.01)
        assertEquals(1250.0, p2.safeToSpend, 0.01)

        // Period 3 (Dec 24 - Jan 8)
        val p3 = breakdown.upcomingPayPeriods[2]
        assertEquals(3, p3.periodIndex)
        assertEquals(LocalDate.of(2026, 12, 24), p3.payDate)
        assertEquals(LocalDate.of(2027, 1, 8), p3.nextPayDate)
    }

    @Test
    fun testDebtsDueInPaycheckWindow() {
        val bills = listOf(
            Bill("1", "Rent", 1000.0, 1, "Housing")
        )
        val debts = listOf(
            // Due on 5th (inside Nov 27 - Dec 11 window on Dec 5)
            Debt("d1", "Credit Card", 2000.0, 2000.0, 0.20, 150.0, DebtType.CREDIT_CARD, 0L, dueDayOfMonth = 5),
            // Due on 20th (outside window)
            Debt("d2", "Student Loan", 8000.0, 8000.0, 0.06, 200.0, DebtType.LOAN, 0L, dueDayOfMonth = 20),
            // Paid off debt (balance 0, should not appear in window obligations)
            Debt("d3", "Paid Off Loan", 5000.0, 0.0, 0.05, 100.0, DebtType.LOAN, 0L, dueDayOfMonth = 5)
        )

        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            typicalTakeHomePay = 1800.0,
            anchorPayDateEpochDay = LocalDate.of(2026, 11, 27).toEpochDay()
        )
        val today = LocalDate.of(2026, 11, 24)
        val breakdown = PaycheckCalculator.calculateBreakdown(bills, debts, config, today)

        // Rent (Dec 1: $1000)
        assertEquals(1000.0, breakdown.windowBillsTotal, 0.01)
        // Debt d1 (Dec 5: $150)
        assertEquals(150.0, breakdown.windowDebtsTotal, 0.01)
        // Total obligations in window = $1150
        assertEquals(1150.0, breakdown.windowObligationsTotal, 0.01)

        // Check obligationsDueInPeriod list
        assertEquals(2, breakdown.obligationsDueInPeriod.size)
        val rentObligation = breakdown.obligationsDueInPeriod[0]
        assertEquals("Rent", rentObligation.name)
        assertEquals(ObligationType.BILL, rentObligation.type)
        assertEquals(LocalDate.of(2026, 12, 1), rentObligation.dueDate)

        val debtObligation = breakdown.obligationsDueInPeriod[1]
        assertEquals("Credit Card", debtObligation.name)
        assertEquals(ObligationType.DEBT, debtObligation.type)
        assertEquals(LocalDate.of(2026, 12, 5), debtObligation.dueDate)
        assertEquals(150.0, debtObligation.amount, 0.01)
    }

    @Test
    fun testDecoupledPaycheckOvertimeProjections() {
        // Bills: $500 Rent (due 1st), Debts: $200 Loan (due 15th)
        val bills = listOf(Bill("1", "Rent", 500.0, 1, "Housing"))
        val debts = listOf(Debt("d1", "Auto Loan", 5000.0, 5000.0, 0.05, 200.0, DebtType.LOAN, 0L, dueDayOfMonth = 15))

        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            typicalTakeHomePay = 1600.0, // baseline
            anchorPayDateEpochDay = LocalDate.of(2026, 11, 27).toEpochDay()
        )
        val today = LocalDate.of(2026, 11, 24)

        // User worked 70 hours this period, giving an overtime take-home of $2400
        // But baseline is $1600 (40 hrs/wk, 0 overtime)
        val currentOvertimeTakeHome = 2400.0
        val baselineTakeHome = 1600.0

        val breakdown = PaycheckCalculator.calculateBreakdown(
            bills = bills,
            debts = debts,
            config = config,
            currentDate = today,
            currentTakeHomePay = currentOvertimeTakeHome,
            baselineTakeHomePay = baselineTakeHome
        )

        // Breakdown take-home checks
        assertEquals(2400.0, breakdown.currentTakeHomePay, 0.01)
        assertEquals(1600.0, breakdown.baselineTakeHomePay, 0.01)
        assertTrue("Current period has overtime compared to baseline", breakdown.isCurrentPeriodOvertime)

        // Equalized reserve: (500 + 200) * 12 / 26 = 323.0769
        val reserve = breakdown.perPaycheckReserve
        assertEquals(2400.0 - reserve, breakdown.currentSafeToSpend, 0.05)
        assertEquals(1600.0 - reserve, breakdown.baselineSafeToSpend, 0.05)

        // Check forward schedule: Period 1 uses currentTakeHome (2400), Period 2+ use baseline (1600)
        val upcoming = breakdown.upcomingPayPeriods
        assertTrue(upcoming.size >= 3)

        val period1 = upcoming[0]
        assertEquals(1, period1.periodIndex)
        assertTrue("Period 1 is current period", period1.isCurrentPeriod)
        assertEquals(2400.0, period1.projectedTakeHomePay, 0.01)

        val period2 = upcoming[1]
        assertEquals(2, period2.periodIndex)
        assertFalse("Period 2 is future period", period2.isCurrentPeriod)
        assertEquals(1600.0, period2.projectedTakeHomePay, 0.01)

        val period3 = upcoming[2]
        assertEquals(3, period3.periodIndex)
        assertFalse("Period 3 is future period", period3.isCurrentPeriod)
        assertEquals(1600.0, period3.projectedTakeHomePay, 0.01)
    }

    @Test
    fun testForwardSchedule_userScenario_pay3DeficitCoveredByPay2() {
        // Bi-weekly schedule starting May 2, 2026
        // Pay 1: May 2 to May 16
        // Pay 2: May 16 to May 30
        // Pay 3: May 30 to June 13
        val bills = listOf(
            Bill("b1", "Phone", 400.0, 15, "Utilities"),     // May 15 -> Pay 1 window
            Bill("b2", "Electric", 500.0, 18, "Utilities"),  // May 18 -> Pay 2 window
            Bill("b3", "Rent", 1800.0, 1, "Housing")         // June 1 -> Pay 3 window
        )

        val schedule = PaycheckCalculator.projectUpcomingPayPeriods(
            bills = bills,
            debts = emptyList(),
            firstPayDate = LocalDate.of(2026, 5, 2),
            frequency = PayFrequency.BI_WEEKLY,
            takeHomePay = 1500.0,
            periodCount = 3
        )

        assertEquals(3, schedule.size)

        val p1 = schedule[0]
        val p2 = schedule[1]
        val p3 = schedule[2]

        // Raw calculations:
        // P1: 1500 - 400 = 1100
        // P2: 1500 - 500 = 1000
        // P3: 1500 - 1800 = -300 (Deficit!)
        assertEquals(1100.0, p1.rawSafeToSpend, 0.01)
        assertEquals(1000.0, p2.rawSafeToSpend, 0.01)
        assertEquals(-300.0, p3.rawSafeToSpend, 0.01)

        // After Deficit Smoothing:
        // Pay 2 sets aside $300 for Pay 3
        assertEquals(300.0, p2.reserveHeldForFutureChecks, 0.01)
        assertEquals(700.0, p2.safeToSpend, 0.01)
        assertNotNull(p2.deficitNote)
        assertTrue("Pay 2 note references Pay #3", p2.deficitNote!!.contains("Pay #3"))

        // Pay 3 has its $300 deficit fully covered by Pay 2 -> safeToSpend is 0.00 (not -300!)
        assertEquals(300.0, p3.coveredDeficitByPriorChecks, 0.01)
        assertEquals(0.0, p3.safeToSpend, 0.01)
        assertNotNull(p3.deficitNote)
        assertTrue("Pay 3 note references Pay #2", p3.deficitNote!!.contains("Pay #2"))

        // Pay 1 is unaffected because Pay 2 had enough surplus to cover Pay 3 completely
        assertEquals(0.0, p1.reserveHeldForFutureChecks, 0.01)
        assertEquals(1100.0, p1.safeToSpend, 0.01)
        assertNull(p1.deficitNote)
    }

    @Test
    fun testForwardSchedule_cascadingDeficitCoveredByMultipleChecks() {
        // Pay 1 (May 2-16): 1500 take-home, 500 bills -> +1000 raw
        // Pay 2 (May 16-30): 1500 take-home, 1400 bills -> +100 raw
        // Pay 3 (May 30-Jun 13): 1500 take-home, 1800 bills -> -300 raw
        val bills = listOf(
            Bill("b1", "Phone", 500.0, 15, "Utilities"),
            Bill("b2", "Credit", 1400.0, 20, "Debts"),
            Bill("b3", "Rent", 1800.0, 1, "Housing")
        )

        val schedule = PaycheckCalculator.projectUpcomingPayPeriods(
            bills = bills,
            debts = emptyList(),
            firstPayDate = LocalDate.of(2026, 5, 2),
            frequency = PayFrequency.BI_WEEKLY,
            takeHomePay = 1500.0,
            periodCount = 3
        )

        val p1 = schedule[0]
        val p2 = schedule[1]
        val p3 = schedule[2]

        // Raw calculations
        assertEquals(1000.0, p1.rawSafeToSpend, 0.01)
        assertEquals(100.0, p2.rawSafeToSpend, 0.01)
        assertEquals(-300.0, p3.rawSafeToSpend, 0.01)

        // Pay 2 only has 100 surplus, so it contributes 100 (safe = 0.0)
        assertEquals(100.0, p2.reserveHeldForFutureChecks, 0.01)
        assertEquals(0.0, p2.safeToSpend, 0.01)

        // Remaining 200 cascades back to Pay 1
        assertEquals(200.0, p1.reserveHeldForFutureChecks, 0.01)
        assertEquals(800.0, p1.safeToSpend, 0.01)

        // Pay 3 is fully covered: 100 from P2 + 200 from P1 = 300
        assertEquals(300.0, p3.coveredDeficitByPriorChecks, 0.01)
        assertEquals(0.0, p3.safeToSpend, 0.01)
    }

    @Test
    fun testForwardSchedule_unavoidableDeficit() {
        // Pay 1 (May 2-16): 1000 take-home, 900 bills -> +100 raw
        // Pay 2 (May 16-30): 1000 take-home, 950 bills -> +50 raw
        // Pay 3 (May 30-Jun 13): 1000 take-home, 1500 bills -> -500 raw
        // Total surplus = 150, but needed = 500. Shortfall = -350.
        val bills = listOf(
            Bill("b1", "Bill 1", 900.0, 15, "Utilities"),
            Bill("b2", "Bill 2", 950.0, 20, "Utilities"),
            Bill("b3", "Rent", 1500.0, 1, "Housing")
        )

        val schedule = PaycheckCalculator.projectUpcomingPayPeriods(
            bills = bills,
            debts = emptyList(),
            firstPayDate = LocalDate.of(2026, 5, 2),
            frequency = PayFrequency.BI_WEEKLY,
            takeHomePay = 1000.0,
            periodCount = 3
        )

        val p1 = schedule[0]
        val p2 = schedule[1]
        val p3 = schedule[2]

        assertEquals(100.0, p1.reserveHeldForFutureChecks, 0.01)
        assertEquals(0.0, p1.safeToSpend, 0.01)

        assertEquals(50.0, p2.reserveHeldForFutureChecks, 0.01)
        assertEquals(0.0, p2.safeToSpend, 0.01)

        // P3 gets 150 covered, still has -350 deficit
        assertEquals(150.0, p3.coveredDeficitByPriorChecks, 0.01)
        assertEquals(0.0, p3.safeToSpend, 0.01)
        assertEquals(-350.0, p3.unfundedDeficit, 0.01)
        assertTrue(p3.deficitNote!!.contains("remaining deficit") || p3.deficitNote!!.contains("Unfunded deficit"))
    }

    @Test
    fun testCalculateThreePaycheckCountdown() {
        val anchor = LocalDate.of(2026, 11, 13)
        val today = LocalDate.of(2026, 11, 1)
        val countdown = PaycheckCalculator.calculateThreePaycheckCountdown(
            anchorPayDate = anchor,
            frequency = PayFrequency.BI_WEEKLY,
            fromDate = today
        )

        assertNotNull(countdown)
        assertEquals(java.time.YearMonth.of(2027, 4), countdown!!.targetYearMonth)
        assertEquals("April 2027", countdown.formattedMonth)
        assertEquals(5L, countdown.monthsRemaining)
        assertFalse(countdown.isCurrentMonth)
        assertEquals(listOf(2, 16, 30), countdown.payDates)

        val insideDate = LocalDate.of(2027, 4, 5)
        val activeCountdown = PaycheckCalculator.calculateThreePaycheckCountdown(
            anchorPayDate = anchor,
            frequency = PayFrequency.BI_WEEKLY,
            fromDate = insideDate
        )
        assertNotNull(activeCountdown)
        assertTrue(activeCountdown!!.isCurrentMonth)
        assertEquals(0L, activeCountdown.monthsRemaining)
        assertEquals(25L, activeCountdown.daysRemaining)
    }

    @Test
    fun testCalculateMonthlyGlimpse() {
        val bills = listOf(
            Bill("b1", "Rent", 1000.0, 1, "Housing"),
            Bill("b2", "Electric", 150.0, 15, "Utilities")
        )
        val debts = listOf(
            Debt("d1", "Card", 2000.0, 1500.0, 0.20, 100.0, DebtType.CREDIT_CARD, 0L, dueDayOfMonth = 10)
        )
        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            typicalTakeHomePay = 2000.0,
            anchorPayDateEpochDay = LocalDate.of(2026, 11, 13).toEpochDay()
        )

        val glimpseApril = PaycheckCalculator.calculateMonthlyGlimpse(
            year = 2027,
            month = 4,
            bills = bills,
            debts = debts,
            config = config,
            anchorPayDate = LocalDate.of(2026, 11, 13)
        )

        assertEquals(3, glimpseApril.payDaysCount)
        assertEquals(6000.0, glimpseApril.estimatedIncome, 0.01)
        assertEquals(1150.0, glimpseApril.totalBills, 0.01)
        assertEquals(100.0, glimpseApril.totalDebts, 0.01)
        assertEquals(1250.0, glimpseApril.totalObligations, 0.01)
        assertEquals(4750.0, glimpseApril.netSurplus, 0.01)
    }

    @Test
    fun testSingleCycleBillSettlement() {
        val initialDue = LocalDate.of(2026, 12, 1)
        val bill = Bill(
            id = "b1",
            name = "Rent",
            amount = 1200.0,
            dueDayOfMonth = 1,
            category = "Housing",
            recurrence = com.example.financehome.data.model.BillRecurrence.MONTHLY,
            nextDueDateEpochDay = initialDue.toEpochDay()
        )

        val decStart = LocalDate.of(2026, 12, 1)
        val janStart = LocalDate.of(2027, 1, 1)
        val febStart = LocalDate.of(2027, 2, 1)
        val marStart = LocalDate.of(2027, 3, 1)

        // 1. Initial State: All cycles are unpaid
        val decUnpaidInitial = PaycheckCalculator.calculateUpcomingUnpaidLiabilities(listOf(bill), emptyList(), decStart, janStart)
        val janUnpaidInitial = PaycheckCalculator.calculateUpcomingUnpaidLiabilities(listOf(bill), emptyList(), janStart, febStart)
        val febUnpaidInitial = PaycheckCalculator.calculateUpcomingUnpaidLiabilities(listOf(bill), emptyList(), febStart, marStart)
        val threeMonthTotalInitial = PaycheckCalculator.calculateUpcomingUnpaidLiabilities(listOf(bill), emptyList(), decStart, marStart)

        assertEquals(1200.0, decUnpaidInitial, 0.01)
        assertEquals(1200.0, janUnpaidInitial, 0.01)
        assertEquals(1200.0, febUnpaidInitial, 0.01)
        assertEquals(3600.0, threeMonthTotalInitial, 0.01)

        // 2. Mark Single Cycle Paid: Dec 1 settled, nextDueDate advances to Jan 1 (+1 month)
        val currentDue = bill.getEffectiveNextDueDate(decStart)
        val nextDue = bill.advanceDueDate(currentDue)
        assertEquals(LocalDate.of(2027, 1, 1), nextDue)

        val paidBill = bill.copy(
            nextDueDateEpochDay = nextDue.toEpochDay(),
            lastSettledDateEpochDay = currentDue.toEpochDay(),
            isPaidThisMonth = true
        )

        // Verify: Dec 1 cycle removed from upcoming unpaid liabilities
        val decUnpaidAfter = PaycheckCalculator.calculateUpcomingUnpaidLiabilities(listOf(paidBill), emptyList(), decStart, janStart)
        assertEquals(0.0, decUnpaidAfter, 0.01)

        // Verify: Month +1 (Jan) and Month +2 (Feb) remain projected as unpaid outflows
        val janUnpaidAfter = PaycheckCalculator.calculateUpcomingUnpaidLiabilities(listOf(paidBill), emptyList(), janStart, febStart)
        val febUnpaidAfter = PaycheckCalculator.calculateUpcomingUnpaidLiabilities(listOf(paidBill), emptyList(), febStart, marStart)
        assertEquals(1200.0, janUnpaidAfter, 0.01)
        assertEquals(1200.0, febUnpaidAfter, 0.01)

        val threeMonthTotalAfter = PaycheckCalculator.calculateUpcomingUnpaidLiabilities(listOf(paidBill), emptyList(), decStart, marStart)
        assertEquals(2400.0, threeMonthTotalAfter, 0.01)

        // 3. Rollback / Unmark Paid: restores prior nextDueDate (Dec 1)
        val restoredDue = LocalDate.ofEpochDay(paidBill.lastSettledDateEpochDay!!)
        assertEquals(LocalDate.of(2026, 12, 1), restoredDue)

        val unmarkBill = paidBill.copy(
            nextDueDateEpochDay = restoredDue.toEpochDay(),
            lastSettledDateEpochDay = null,
            isPaidThisMonth = false
        )

        val decUnpaidRolledBack = PaycheckCalculator.calculateUpcomingUnpaidLiabilities(listOf(unmarkBill), emptyList(), decStart, janStart)
        val threeMonthTotalRolledBack = PaycheckCalculator.calculateUpcomingUnpaidLiabilities(listOf(unmarkBill), emptyList(), decStart, marStart)
        assertEquals(1200.0, decUnpaidRolledBack, 0.01)
        assertEquals(3600.0, threeMonthTotalRolledBack, 0.01)
    }

    @Test
    fun testBiWeeklyBillSettlement() {
        val initialDue = LocalDate.of(2026, 12, 1)
        val bill = Bill(
            id = "bw1",
            name = "Gym Membership",
            amount = 50.0,
            dueDayOfMonth = 1,
            category = "Fitness",
            recurrence = com.example.financehome.data.model.BillRecurrence.BI_WEEKLY,
            nextDueDateEpochDay = initialDue.toEpochDay()
        )

        val nextDue = bill.advanceDueDate(initialDue)
        assertEquals(LocalDate.of(2026, 12, 15), nextDue)

        val paidBill = bill.copy(
            nextDueDateEpochDay = nextDue.toEpochDay(),
            lastSettledDateEpochDay = initialDue.toEpochDay()
        )

        assertTrue(paidBill.isPaidForDate(LocalDate.of(2026, 12, 1)))
        assertFalse(paidBill.isPaidForDate(LocalDate.of(2026, 12, 15)))
    }

    @Test
    fun testOverdueUnpaidBillEffectiveDueDateDoesNotSkipCurrentMonth() {
        val today = LocalDate.of(2026, 11, 25)
        val overdueBill = Bill(
            id = "b_overdue",
            name = "Water Bill",
            amount = 65.0,
            dueDayOfMonth = 10,
            category = "Utilities",
            isPaidThisMonth = false,
            nextDueDateEpochDay = 0L
        )

        // Prior bug: Because today (Nov 25) > Nov 10, getEffectiveNextDueDate erroneously skipped to Dec 10!
        // Fixed behavior: An overdue unpaid bill in the current month must resolve to Nov 10 so paying it settles November.
        val effectiveDue = overdueBill.getEffectiveNextDueDate(today)
        assertEquals(LocalDate.of(2026, 11, 10), effectiveDue)
        assertFalse(overdueBill.isPaidForDate(LocalDate.of(2026, 11, 10), today))

        // If it was already paid this month, it advances to Dec 10
        val paidBill = overdueBill.copy(isPaidThisMonth = true)
        val paidEffectiveDue = paidBill.getEffectiveNextDueDate(today)
        assertEquals(LocalDate.of(2026, 12, 10), paidEffectiveDue)
        assertTrue(paidBill.isPaidForDate(LocalDate.of(2026, 11, 10), today))
    }

    @Test
    fun testUnpaidWindowObligationsDecreaseWhenSettled() {
        val nov20 = LocalDate.of(2026, 11, 20)
        val bill = Bill(
            id = "b1",
            name = "Phone",
            amount = 100.0,
            dueDayOfMonth = 25,
            category = "Utilities",
            nextDueDateEpochDay = LocalDate.of(2026, 11, 25).toEpochDay()
        )
        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            typicalTakeHomePay = 2000.0,
            anchorPayDateEpochDay = LocalDate.of(2026, 11, 20).toEpochDay() // pay cycle: Nov 20 to Dec 4
        )

        val breakdownInitial = PaycheckCalculator.calculateBreakdown(
            bills = listOf(bill),
            debts = emptyList(),
            config = config,
            currentDate = nov20
        )

        assertEquals(100.0, breakdownInitial.windowObligationsTotal, 0.01)
        assertEquals(100.0, breakdownInitial.unpaidWindowObligationsTotal, 0.01)

        // Settle the bill
        val settledBill = bill.copy(
            nextDueDateEpochDay = LocalDate.of(2026, 12, 25).toEpochDay(),
            lastSettledDateEpochDay = LocalDate.of(2026, 11, 25).toEpochDay(),
            isPaidThisMonth = true
        )

        val breakdownAfter = PaycheckCalculator.calculateBreakdown(
            bills = listOf(settledBill),
            debts = emptyList(),
            config = config,
            currentDate = nov20
        )

        // Window total is still 100, but unpaid is now 0.0
        assertEquals(100.0, breakdownAfter.windowObligationsTotal, 0.01)
        assertEquals(0.0, breakdownAfter.unpaidWindowObligationsTotal, 0.01)
    }

    @Test
    fun testEffectivePayDatesWithHolidayShifting() {
        // Bi-weekly schedule anchored at Jan 1, 2021 (which is Friday New Year's Day)
        // Bank holiday adjustment should shift Jan 1, 2021 to Thursday Dec 31, 2020!
        // Therefore, December 2020 should contain this shifted payday (Dec 31),
        // and January 2021 should NOT have Jan 1.
        val anchor = LocalDate.of(2021, 1, 1)

        val dec2020PayDates = PaycheckCalculator.getEffectivePayDatesForMonth(
            year = 2020,
            month = 12,
            anchorPayDate = anchor,
            frequency = PayFrequency.BI_WEEKLY
        )
        assertTrue("Dec 2020 should contain Dec 31 (shifted from Jan 1)", dec2020PayDates.contains(LocalDate.of(2020, 12, 31)))

        val jan2021PayDates = PaycheckCalculator.getEffectivePayDatesForMonth(
            year = 2021,
            month = 1,
            anchorPayDate = anchor,
            frequency = PayFrequency.BI_WEEKLY
        )
        assertFalse("Jan 2021 should not contain Jan 1 because it shifted to Dec 31", jan2021PayDates.contains(LocalDate.of(2021, 1, 1)))
        // Next bi-weekly pay is Jan 15
        assertTrue("Jan 2021 should contain Jan 15", jan2021PayDates.contains(LocalDate.of(2021, 1, 15)))
    }

    @Test
    fun testMultiMonthOutlookBufferRolloverMonth1vsMonth2() {
        // Today is Nov 20, 2026
        val today = LocalDate.of(2026, 11, 20)
        // Bi-weekly pay on Fridays: Nov 13, Nov 27, Dec 11, Dec 25 (shifted to Dec 24 due to Christmas)
        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            typicalTakeHomePay = 2000.0,
            anchorPayDateEpochDay = LocalDate.of(2026, 11, 13).toEpochDay()
        )

        // Bills:
        // Rent: $1200 on 1st
        // Electric: $150 on 10th
        // Water: $100 on 25th
        val bills = listOf(
            Bill("b1", "Rent", 1200.0, 1, "Housing", nextDueDateEpochDay = LocalDate.of(2026, 12, 1).toEpochDay()),
            Bill("b2", "Electric", 150.0, 10, "Utilities", nextDueDateEpochDay = LocalDate.of(2026, 12, 10).toEpochDay()),
            Bill("b3", "Water", 100.0, 25, "Utilities", nextDueDateEpochDay = LocalDate.of(2026, 11, 25).toEpochDay())
        )

        val currentBalance = 1500.0

        // Month 0 (Current Month: November 2026)
        // Paydays in Nov 2026: Nov 13, Nov 27
        // Nov 13 is before today (Nov 20), so it is already in currentBalance.
        // Remaining unreceived paychecks in Nov: 1 (Nov 27) -> $2000.0
        // Unpaid bills remaining in Nov: Water ($100 on Nov 25)
        // Rent (Dec 1) and Electric (Dec 10) are in Dec.
        // Expected projectedEndOfMonthBuffer = currentBalance (1500) + remainingPay (2000) - remainingBills (100) = 3400.0
        val month0Outlook = PaycheckCalculator.calculateMultiMonthOutlook(
            currentBalance = currentBalance,
            bills = bills,
            debts = emptyList(),
            config = config,
            takeHomePay = 2000.0,
            targetMonthOffset = 0,
            currentDate = today
        )

        assertEquals(java.time.YearMonth.of(2026, 11), month0Outlook.targetYearMonth)
        assertEquals(0, month0Outlook.monthOffset)
        assertEquals(currentBalance, month0Outlook.startingBalance, 0.01)
        assertEquals(2000.0, month0Outlook.expectedInflows, 0.01) // Only remaining paycheck!
        assertEquals(100.0, month0Outlook.remainingBills, 0.01) // Only remaining unpaid bill!
        assertEquals(3400.0, month0Outlook.projectedEndOfMonthBuffer, 0.01)

        // Month 1 (Future Month: December 2026)
        // Rollover buffer from Month 0 = 3400.0
        // Scheduled paydays in Dec: Dec 11 ($2000) and Dec 24/25 ($2000) -> Total $4000.0
        // Scheduled bills in Dec: Rent ($1200) + Electric ($150) + Water ($100) = $1450.0
        // Expected projectedEndOfMonthBuffer = 3400.0 + 4000.0 - 1450.0 = 5950.0
        val month1Outlook = PaycheckCalculator.calculateMultiMonthOutlook(
            currentBalance = currentBalance,
            bills = bills,
            debts = emptyList(),
            config = config,
            takeHomePay = 2000.0,
            targetMonthOffset = 1,
            currentDate = today
        )

        assertEquals(java.time.YearMonth.of(2026, 12), month1Outlook.targetYearMonth)
        assertEquals(1, month1Outlook.monthOffset)
        assertEquals(3400.0, month1Outlook.startingBalance, 0.01)
        assertEquals(4000.0, month1Outlook.expectedInflows, 0.01)
        assertEquals(1450.0, month1Outlook.remainingBills, 0.01)
        assertEquals(5950.0, month1Outlook.projectedEndOfMonthBuffer, 0.01)
    }

    @Test
    fun testForwardScheduleZeroSafeOnDeficit() {
        // Pay #1 take-home is $1000, but bills due in window are $1400 (Rent $1200 + Electric $200)
        // Must enforce: safeToSpend = 0.00 and unfundedDeficit = -400.00
        val bills = listOf(
            Bill("1", "Rent", 1200.0, 1, "Housing"),
            Bill("2", "Electric", 200.0, 5, "Utilities")
        )
        val schedule = PaycheckCalculator.projectUpcomingPayPeriods(
            bills = bills,
            debts = emptyList(),
            firstPayDate = LocalDate.of(2026, 5, 1),
            frequency = PayFrequency.BI_WEEKLY,
            currentTakeHomePay = 1000.0,
            baselineTakeHomePay = 1800.0,
            periodCount = 2
        )

        val p1 = schedule[0]
        assertEquals(1, p1.periodIndex)
        assertEquals(1400.0, p1.totalObligations, 0.01)
        assertEquals(0.0, p1.safeToSpend, 0.001)
        assertEquals(-400.0, p1.unfundedDeficit, 0.01)
        assertNotNull(p1.deficitNote)
        assertTrue("Note should state unfunded deficit", p1.deficitNote!!.contains("Unfunded deficit"))
    }

    @Test
    fun testDeficitCarryForwardAcrossPaychecks() {
        // Pay #1: Take-home $1000, bills $1400 -> Unfunded deficit -$400 carried forward
        // Pay #2: Take-home $1800, carried deficit -$400 -> starting cash is $1400.
        // Pay #2 bills: $600 -> safe-to-spend = $1400 - $600 = $800.00!
        val bills = listOf(
            Bill("1", "Rent", 1400.0, 1, "Housing"),
            Bill("2", "Electric", 600.0, 16, "Utilities")
        )
        val schedule = PaycheckCalculator.projectUpcomingPayPeriods(
            bills = bills,
            debts = emptyList(),
            firstPayDate = LocalDate.of(2026, 5, 1),
            frequency = PayFrequency.BI_WEEKLY,
            currentTakeHomePay = 1000.0,
            baselineTakeHomePay = 1800.0,
            periodCount = 2
        )

        val p1 = schedule[0]
        assertEquals(0.0, p1.safeToSpend, 0.001)
        assertEquals(-400.0, p1.unfundedDeficit, 0.01)

        val p2 = schedule[1]
        assertEquals(400.0, p2.carriedOverDeficit, 0.01)
        assertEquals(0.0, p2.unfundedDeficit, 0.01)
        assertEquals(800.0, p2.safeToSpend, 0.01)
        assertNotNull(p2.deficitNote)
        assertTrue("Note should reflect carried deficit", p2.deficitNote!!.contains("carried from Pay #1"))
    }

    @Test
    fun testBankHolidayShiftInForwardSchedule() {
        // Pay schedule starting Dec 11, 2026.
        // Pay 1: Dec 11, 2026 to Dec 24, 2026 (Dec 25 Christmas holiday shifts to Dec 24!)
        // Pay 2: Dec 24, 2026 to Jan 8, 2027
        val schedule = PaycheckCalculator.projectUpcomingPayPeriods(
            bills = emptyList(),
            debts = emptyList(),
            firstPayDate = LocalDate.of(2026, 12, 11),
            frequency = PayFrequency.BI_WEEKLY,
            currentTakeHomePay = 1800.0,
            baselineTakeHomePay = 1800.0,
            periodCount = 2
        )

        val p1 = schedule[0]
        assertEquals(LocalDate.of(2026, 12, 11), p1.payDate)
        assertEquals(LocalDate.of(2026, 12, 24), p1.nextPayDate)

        val p2 = schedule[1]
        assertEquals(LocalDate.of(2026, 12, 24), p2.payDate)
        assertEquals(LocalDate.of(2027, 1, 8), p2.nextPayDate)
    }

    @Test
    fun testMultiMonthOutlookNextUpUpcomingOnly() {
        // Today is Nov 20, 2026.
        // Rent (Nov 1: $1200) was marked PAID.
        // Electric (Nov 10: $150) was marked PAID.
        // Today is Nov 28, 2026.
        // Rent (Nov 1: $1200) was marked PAID.
        // Electric (Nov 10: $150) was marked PAID.
        // Payday (Nov 27: $2000) occurred yesterday.
        // No upcoming events remain in November!
        // Next month (December): Rent due Dec 1 ($1200) is unpaid.
        // immediateNextEvent must look ahead and find Dec 1 Rent, NOT Rent PAID (Nov 1)!
        val today = LocalDate.of(2026, 11, 28)
        val bills = listOf(
            Bill("1", "Rent", 1200.0, 1, "Housing", isPaidThisMonth = true),
            Bill("2", "Electric", 150.0, 10, "Utilities", isPaidThisMonth = true)
        )
        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            typicalTakeHomePay = 2000.0,
            anchorPayDateEpochDay = LocalDate.of(2026, 11, 13).toEpochDay()
        )
        // Mark Nov occurrences as paid
        val paidEpochs = setOf(
            LocalDate.of(2026, 11, 1).toEpochDay(),
            LocalDate.of(2026, 11, 10).toEpochDay()
        )

        val outlook = PaycheckCalculator.calculateMultiMonthOutlook(
            currentBalance = 1500.0,
            bills = bills,
            debts = emptyList(),
            config = config,
            takeHomePay = 2000.0,
            targetMonthOffset = 0,
            currentDate = today,
            paidOccurrenceEpochDays = paidEpochs
        )

        assertNotNull(outlook.immediateNextEvent)
        val next = outlook.immediateNextEvent!!
        assertFalse("Immediate next event must NOT be paid", next.isPaid)
        assertTrue("Immediate next event must be upcoming (>= today)", !next.date.isBefore(today))
        assertEquals(LocalDate.of(2026, 12, 1), next.date)
        assertEquals("Rent", next.title)
    }

    @Test
    fun testCalculateCycleFinancialSummary_payPeriodMode_separatesFixedAndDiscretionary() {
        val anchorDate = LocalDate.of(2026, 11, 13) // Payday 1
        val nextPayDate = LocalDate.of(2026, 11, 27) // Payday 2
        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            typicalTakeHomePay = 2000.0,
            anchorPayDateEpochDay = anchorDate.toEpochDay()
        )
        val today = LocalDate.of(2026, 11, 18)
        val bills = listOf(
            Bill("b1", "Internet", 75.0, 16, "Utilities") // due Nov 16 (in window)
        )
        val debts = listOf(
            Debt("d1", "Card", 1000.0, 1000.0, 0.20, 50.0, DebtType.CREDIT_CARD, 0L, dueDayOfMonth = 20) // due Nov 20 (in window)
        )
        val breakdown = PaycheckCalculator.calculateBreakdown(bills, debts, config, currentDate = today)

        // Transactions:
        // 1. Outside window (Nov 10)
        // 2. Fixed Bill linked (Nov 16, $75)
        // 3. Discretionary debit (Nov 17, $50)
        // 4. Discretionary debit (Nov 18, $25)
        val outsideTx = Transaction(
            id = "tx_out",
            amount = 999.0,
            merchant = "Old Expense",
            category = "Shopping",
            type = TransactionType.DEBIT,
            source = TransactionSource.MANUAL,
            timestampMillis = DateTimeUtils.toStartOfDayMillis(LocalDate.of(2026, 11, 10)),
            rawNotificationText = null,
            notes = null,
            isDiscretionary = true
        )
        val billTx = Transaction(
            id = "tx_bill",
            amount = 75.0,
            merchant = "Internet Payment",
            category = "Utilities",
            type = TransactionType.DEBIT,
            source = TransactionSource.MANUAL,
            timestampMillis = DateTimeUtils.toStartOfDayMillis(LocalDate.of(2026, 11, 16)),
            rawNotificationText = null,
            notes = null,
            isDiscretionary = false,
            linkedBillId = "b1"
        )
        val discTx1 = Transaction(
            id = "tx_disc1",
            amount = 50.0,
            merchant = "Coffee",
            category = "Dining",
            type = TransactionType.DEBIT,
            source = TransactionSource.MANUAL,
            timestampMillis = DateTimeUtils.toStartOfDayMillis(LocalDate.of(2026, 11, 17)),
            rawNotificationText = null,
            notes = null,
            isDiscretionary = true
        )
        val discTx2 = Transaction(
            id = "tx_disc2",
            amount = 25.0,
            merchant = "Snacks",
            category = "Groceries",
            type = TransactionType.DEBIT,
            source = TransactionSource.MANUAL,
            timestampMillis = DateTimeUtils.toStartOfDayMillis(LocalDate.of(2026, 11, 18)),
            rawNotificationText = null,
            notes = null,
            isDiscretionary = true
        )

        val summary = PaycheckCalculator.calculateCycleFinancialSummary(
            filterState = CycleFilterState(mode = CycleFilterMode.PAY_PERIOD),
            paycheckConfig = config,
            breakdown = breakdown,
            alertConfig = SpendingAlertConfig(),
            bills = bills,
            debts = debts,
            transactions = listOf(outsideTx, billTx, discTx1, discTx2),
            paidOccurrenceTxIds = emptySet(),
            currentDate = today
        )

        assertEquals(CycleFilterMode.PAY_PERIOD, summary.mode)
        assertEquals(anchorDate, summary.windowStartDate)
        assertEquals(nextPayDate, summary.windowEndDate)

        // Outside transaction must NOT bleed in
        assertEquals(150.0, summary.totalSpent, 0.001) // 75 + 50 + 25
        assertEquals(75.0, summary.fixedSpent, 0.001)
        assertEquals(75.0, summary.discretionarySpent, 0.001)
        assertEquals(1, summary.fixedTransactions.size)
        assertEquals(2, summary.discretionaryTransactions.size)
    }

    @Test
    fun testCalculateCycleFinancialSummary_customRangeMode() {
        val customStart = LocalDate.of(2026, 11, 15)
        val customEnd = LocalDate.of(2026, 11, 17)
        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            typicalTakeHomePay = 2000.0,
            anchorPayDateEpochDay = LocalDate.of(2026, 11, 13).toEpochDay()
        )
        val today = LocalDate.of(2026, 11, 18)
        val breakdown = PaycheckCalculator.calculateBreakdown(emptyList(), emptyList(), config, currentDate = today)

        val tx1 = Transaction(
            id = "t1",
            amount = 40.0,
            merchant = "Store A",
            category = "Shopping",
            type = TransactionType.DEBIT,
            source = TransactionSource.MANUAL,
            timestampMillis = DateTimeUtils.toStartOfDayMillis(LocalDate.of(2026, 11, 15)),
            rawNotificationText = null,
            notes = null,
            isDiscretionary = true
        )
        val tx2 = Transaction(
            id = "t2",
            amount = 60.0,
            merchant = "Store B",
            category = "Shopping",
            type = TransactionType.DEBIT,
            source = TransactionSource.MANUAL,
            timestampMillis = DateTimeUtils.toStartOfDayMillis(LocalDate.of(2026, 11, 17)),
            rawNotificationText = null,
            notes = null,
            isDiscretionary = true
        )
        val txOutside = Transaction(
            id = "t3",
            amount = 100.0,
            merchant = "Store C",
            category = "Shopping",
            type = TransactionType.DEBIT,
            source = TransactionSource.MANUAL,
            timestampMillis = DateTimeUtils.toStartOfDayMillis(LocalDate.of(2026, 11, 18)),
            rawNotificationText = null,
            notes = null,
            isDiscretionary = true
        )

        val summary = PaycheckCalculator.calculateCycleFinancialSummary(
            filterState = CycleFilterState(
                mode = CycleFilterMode.CUSTOM_RANGE,
                customStartDate = customStart,
                customEndDate = customEnd
            ),
            paycheckConfig = config,
            breakdown = breakdown,
            alertConfig = SpendingAlertConfig(),
            bills = emptyList(),
            debts = emptyList(),
            transactions = listOf(tx1, tx2, txOutside),
            paidOccurrenceTxIds = emptySet(),
            currentDate = today
        )

        assertEquals(CycleFilterMode.CUSTOM_RANGE, summary.mode)
        assertEquals(customStart, summary.windowStartDate)
        assertEquals(customEnd, summary.windowEndDate)
        assertEquals(100.0, summary.totalSpent, 0.001) // 40 + 60
        assertEquals(2, summary.discretionaryTransactions.size)
    }

    @Test
    fun testHolidayAndMonthEndShiftsEliminatePhantomDeficitsAndStalePaydates() {
        // Monthly payday on the 1st: Nov 1, 2026 is Sunday -> shifts to Friday Oct 30.
        // On Saturday Oct 31, the Oct 30 paycheck already arrived; next payday must advance to Dec 1 (not Oct 30!).
        val anchor = LocalDate.of(2026, 10, 1)
        val oct31 = LocalDate.of(2026, 10, 31)
        val (nominalNext, effectiveNext) = PaycheckCalculator.calculateNextEffectivePayDate(
            anchorPayDate = anchor,
            frequency = PayFrequency.MONTHLY,
            currentDate = oct31
        )
        assertEquals(LocalDate.of(2026, 12, 1), nominalNext)
        assertEquals(LocalDate.of(2026, 12, 1), effectiveNext)

        // Monthly Jan 1, 2027 holiday shifts check to Dec 31, 2026; a bill due on day 31 must NOT be double-counted.
        val bills = listOf(
            Bill("b1", "Rent", 1200.0, 1, "Housing"),
            Bill("b2", "Car Lease", 900.0, 31, "Auto")
        )
        val janConfig = PaycheckConfig(
            frequency = PayFrequency.MONTHLY,
            typicalTakeHomePay = 2500.0,
            anchorPayDateEpochDay = LocalDate.of(2026, 12, 1).toEpochDay()
        )
        val breakdown = PaycheckCalculator.calculateBreakdown(
            bills = bills,
            debts = emptyList(),
            config = janConfig,
            currentDate = LocalDate.of(2026, 12, 20),
            availableCashBuffer = 1000.0
        )
        val p1 = breakdown.upcomingPayPeriods.first()
        assertEquals(2100.0, p1.totalObligations, 0.01)
        assertEquals(0.0, p1.unfundedDeficit, 0.01)
        assertTrue(p1.safeToSpend > 0.0)

        // Semi-monthly 16th & 31st across February must NOT skip Feb 28th!
        val feb16 = LocalDate.of(2027, 2, 16)
        val febEndCheck = PaycheckCalculator.calculateFollowingPayDate(feb16, PayFrequency.SEMI_MONTHLY, preferredAnchorDay = 31)
        assertEquals(LocalDate.of(2027, 2, 28), febEndCheck)

        // Safe-to-spend status must absorb timing shortfalls when bank buffer above threshold covers cycle obligations
        val timingShiftBreakdown = breakdown.copy(
            currentSafeToSpend = -120.0,
            unpaidWindowObligationsTotal = 600.0
        )
        val safeStatus = PaycheckCalculator.calculateSafeToSpendStatus(
            breakdown = timingShiftBreakdown,
            config = janConfig,
            spentThisCycle = 0.0,
            alertConfig = SpendingAlertConfig(lowCushionThreshold = 250.0),
            currentDate = LocalDate.of(2026, 12, 20),
            currentCashBalance = 2000.0,
            availableBufferCushion = 1750.0
        )
        assertFalse("Existing cash buffer should prevent phantom DEFICIT_STOP", safeStatus.isDeficit)
    }

    @Test
    fun testWeeklyGrossPayIncludesHolidayAndSickPayWithoutSkewingOvertime() {
        val breakdown = PaycheckCalculator.calculateWeeklyGrossPay(
            workedHours = 42.0,
            hourlyRate = 30.0,
            overtimeMultiplier = 1.5,
            holidayHours = 8.0,
            holidayPayRate = 45.0,
            holidayBonusAmount = 100.0,
            overtimeThresholdHours = 40.0,
            sickHours = 8.0,
            sickPayRate = 30.0,
            sickBonusAmount = 50.0
        )

        assertEquals(40.0, breakdown.regularHours, 0.001)
        assertEquals(2.0, breakdown.overtimeHours, 0.001)
        assertEquals(1200.0, breakdown.regularPay, 0.001)
        assertEquals(90.0, breakdown.overtimePay, 0.001)
        assertEquals(8.0, breakdown.holidayHours, 0.001)
        assertEquals(360.0, breakdown.holidayHourlyPay, 0.001)
        assertEquals(100.0, breakdown.holidayBonusAmount, 0.001)
        assertEquals(460.0, breakdown.totalHolidayPay, 0.001)
        assertEquals(8.0, breakdown.sickHours, 0.001)
        assertEquals(240.0, breakdown.sickHourlyPay, 0.001)
        assertEquals(50.0, breakdown.sickBonusAmount, 0.001)
        assertEquals(290.0, breakdown.totalSickPay, 0.001)
        // 1200 + 90 + 460 + 290 = 2040
        assertEquals(2040.0, breakdown.totalGrossPay, 0.001)
    }

    @Test
    fun testMultiMonthOutlookUsesBaselinePayForFutureMonthsAndCalendarMonthCountsActualPaydays() {
        val anchorFriday = LocalDate.of(2026, 10, 2) // 3-paycheck October: Oct 2, 16, 30
        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            typicalTakeHomePay = 2000.0,
            anchorPayDateEpochDay = anchorFriday.toEpochDay()
        )
        val today = LocalDate.of(2026, 10, 10)
        // Month 0 has elevated takeHomePay (2600 including travel/OT); future Month 1 uses futureTakeHomePay (2000)
        val month0 = PaycheckCalculator.calculateMultiMonthOutlook(
            currentBalance = 1000.0,
            bills = emptyList(),
            debts = emptyList(),
            config = config,
            takeHomePay = 2600.0,
            futureTakeHomePay = 2000.0,
            targetMonthOffset = 0,
            currentDate = today
        )
        val month1 = PaycheckCalculator.calculateMultiMonthOutlook(
            currentBalance = 1000.0,
            bills = emptyList(),
            debts = emptyList(),
            config = config,
            takeHomePay = 2600.0,
            futureTakeHomePay = 2000.0,
            targetMonthOffset = 1,
            currentDate = today
        )
        // Remaining paydays in Oct after Oct 10 = Oct 16 & Oct 30 -> 2 * 2600 = 5200
        assertEquals(5200.0, month0.expectedInflows, 0.01)
        // Nov 2026 has 2 bi-weekly paydays (Nov 13, Nov 27) * 2000 = 4000
        assertEquals(4000.0, month1.expectedInflows, 0.01)

        val breakdown = PaycheckCalculator.calculateBreakdown(
            bills = emptyList(),
            debts = emptyList(),
            config = config,
            currentDate = today,
            currentTakeHomePay = 2000.0
        )
        val calendarSummary = PaycheckCalculator.calculateCycleFinancialSummary(
            filterState = CycleFilterState(mode = CycleFilterMode.CALENDAR_MONTH),
            paycheckConfig = config,
            breakdown = breakdown,
            alertConfig = SpendingAlertConfig(lowCushionThreshold = 250.0),
            bills = emptyList(),
            debts = emptyList(),
            transactions = emptyList(),
            paidOccurrenceTxIds = emptySet(),
            currentDate = today,
            availableBufferCushion = 500.0
        )
        // October 2026 has 3 paychecks -> 3 * 2000 = 6000 (not flat 2.167x)
        assertEquals(6000.0, calendarSummary.expectedDeposit, 0.01)
    }

    @Test
    fun calculateMonthlyIncomeBreakdown_includesEveryCyclePerDiemBonusAndRefundsWithoutDoubleCounting() {
        val dec11Payday = LocalDate.of(2026, 12, 11)
        val nov22Start = PaycheckCalculator.suggestWorkPeriodStart(
            anchorPayDate = dec11Payday,
            frequency = PayFrequency.BI_WEEKLY,
            weekEndDay = DayOfWeek.SATURDAY
        )
        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            typicalTakeHomePay = 1500.0, // deliberately stale vs WageConfig to ensure WageConfig/cycles win
            anchorPayDateEpochDay = dec11Payday.toEpochDay(),
            anchorWorkPeriodStartEpochDay = nov22Start.toEpochDay()
        )
        val wageConfig = WageConfig(
            hourlyWage = 25.0,
            overtimeMultiplier = 1.5,
            estimatedDeductionPercent = 0.0,
            standardWeeklyHours = 40.0,
            week1Hours = 40.0,
            week2Hours = 40.0,
            autoSyncPaycheckPlanner = true
        )
        val today = LocalDate.of(2026, 12, 12) // Dec 11 already paid; Dec 25 upcoming
        val zone = ZoneId.of("UTC")

        // Past work period (Nov 22 - Dec 5, paid Dec 11): 40h + 48h (8h OT) = $2,300
        val punches = listOf(
            TimePunchEntity(
                id = "p-w1",
                shiftDate = "2026-11-23",
                shiftDateEpochDay = LocalDate.of(2026, 11, 23).toEpochDay(),
                status = ShiftStatus.CLOCKED_OUT.name,
                netWorkedMillis = 40L * 3_600_000L
            ),
            TimePunchEntity(
                id = "p-w2",
                shiftDate = "2026-11-30",
                shiftDateEpochDay = LocalDate.of(2026, 11, 30).toEpochDay(),
                status = ShiftStatus.CLOCKED_OUT.name,
                netWorkedMillis = 48L * 3_600_000L
            )
        )
        val travelConfig = TravelPayConfig(
            dailyPerDiemRate = 45.0,
            weeklyBonusRate = 100.0,
            bonusMode = TravelBonusMode.FLAT_WHEN_OUT,
            targetDaysForFullBonus = 7,
            includeActiveTravelIncomeInPaycheck = true
        )
        val travelWeeks = listOf(
            // Settled/PaidOut week in Nov 22 - Dec 5 cycle -> 7*45 + 100 = $415 earned in Dec 11 check
            TravelWeekEntity(
                id = "tw-1",
                weekStartEpochDay = LocalDate.of(2026, 11, 22).toEpochDay(),
                weekLabel = "Nov 22 – Nov 28",
                daysOut = 7,
                perDiemDailyRate = 45.0,
                weeklyBonusRate = 100.0,
                bonusMode = TravelBonusMode.FLAT_WHEN_OUT.name,
                targetDaysForFullBonus = 7,
                isIncludedInPaycheck = true,
                isPaidOut = true,
                payPeriodStartEpochDay = nov22Start.toEpochDay()
            ),
            // Active week in Dec 6 - Dec 19 cycle (paid Dec 25) -> 2*45 + 100 = $190
            TravelWeekEntity(
                id = "tw-2",
                weekStartEpochDay = LocalDate.of(2026, 12, 6).toEpochDay(),
                weekLabel = "Dec 6 – Dec 12",
                daysOut = 2,
                perDiemDailyRate = 45.0,
                weeklyBonusRate = 100.0,
                bonusMode = TravelBonusMode.FLAT_WHEN_OUT.name,
                targetDaysForFullBonus = 7,
                isIncludedInPaycheck = true,
                isPaidOut = false,
                payPeriodStartEpochDay = nov22Start.plusDays(14).toEpochDay()
            )
        )
        val dec10Millis = LocalDate.of(2026, 12, 10).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val refundables = listOf(
            RefundableExpenseEntity(
                id = "exp-pending",
                merchant = "Shell Gas",
                amount = 180.0,
                category = "Gas",
                tripName = "TX-01",
                expenseDateMillis = dec10Millis,
                status = RefundableStatus.PENDING
            ),
            RefundableExpenseEntity(
                id = "exp-reimb",
                merchant = "Hotel Stay",
                amount = 220.0,
                category = "Hotel",
                tripName = "TX-01",
                expenseDateMillis = dec10Millis,
                status = RefundableStatus.REIMBURSED,
                reimbursedAmount = 220.0,
                reimbursedDateMillis = dec10Millis,
                linkedTransactionId = "tx-r1"
            )
        )
        val transactions = listOf(
            // Linked reimbursement credit -> must NOT double-count exp-reimb
            Transaction(
                id = "tx-r1",
                amount = 220.0,
                merchant = "Work Reimbursement: Hotel Stay",
                category = "Reimbursement",
                type = TransactionType.CREDIT,
                source = TransactionSource.MANUAL,
                timestampMillis = dec10Millis,
                rawNotificationText = null,
                notes = null,
                isDiscretionary = false,
                linkedTravelExpenseId = "exp-reimb"
            ),
            // Unlinked pending reimbursable card swipe -> adds $75 pending refund
            Transaction(
                id = "tx-unlinked-pending",
                amount = 75.0,
                merchant = "Airport Laundry",
                category = "Work Travel",
                type = TransactionType.DEBIT,
                source = TransactionSource.MANUAL,
                timestampMillis = dec10Millis,
                rawNotificationText = null,
                notes = null,
                isDiscretionary = false,
                isReimbursable = true,
                reimbursementStatus = RefundableStatus.PENDING
            )
        )

        val breakdown = PaycheckCalculator.calculateMonthlyIncomeBreakdown(
            yearMonth = YearMonth.of(2026, 12),
            paycheckConfig = config,
            wageConfig = wageConfig,
            timePunches = punches,
            travelWeeks = travelWeeks,
            travelPayConfig = travelConfig,
            refundableExpenses = refundables,
            transactions = transactions,
            currentDate = today,
            zoneId = zone
        )

        assertEquals(2, breakdown.payCycles.size)
        assertEquals(4300.0, breakdown.totalWages, 0.01) // $2,300 (Dec 11) + $2,000 (Dec 25)
        assertEquals(405.0, breakdown.totalTravelPerDiem, 0.01) // $315 + $90
        assertEquals(200.0, breakdown.totalTravelBonus, 0.01) // $100 + $100
        assertEquals(220.0, breakdown.settledRefunds, 0.01)
        assertEquals(255.0, breakdown.pendingRefunds, 0.01) // $180 + $75
        assertEquals(5380.0, breakdown.totalEstimatedIncome, 0.01)
        // Remaining inflows = ONLY upcoming Dec 25 paycheck ($2,000 + $190) + pending refunds ($255) = $2,445
        assertEquals(2445.0, breakdown.remainingInflows, 0.01)

        // Month 1 (Jan 2027) must NOT carry Month 0 pending refunds into recurring income
        val janBreakdown = PaycheckCalculator.calculateMonthlyIncomeBreakdown(
            yearMonth = YearMonth.of(2027, 1),
            paycheckConfig = config,
            wageConfig = wageConfig,
            timePunches = punches,
            travelWeeks = travelWeeks,
            travelPayConfig = travelConfig,
            refundableExpenses = refundables,
            transactions = transactions,
            currentDate = today,
            zoneId = zone
        )
        assertEquals(0.0, janBreakdown.pendingRefunds, 0.01)
        assertEquals(0.0, janBreakdown.settledRefunds, 0.01)
        assertEquals(2, janBreakdown.payCycles.size) // Jan 8 & Jan 22 (Jan 1 shifted to Dec 31!)
        assertEquals(4000.0, janBreakdown.totalEstimatedIncome, 0.01)

        val provider: (YearMonth) -> MonthlyIncomeBreakdown = { ym ->
            PaycheckCalculator.calculateMonthlyIncomeBreakdown(
                yearMonth = ym,
                paycheckConfig = config,
                wageConfig = wageConfig,
                timePunches = punches,
                travelWeeks = travelWeeks,
                travelPayConfig = travelConfig,
                refundableExpenses = refundables,
                transactions = transactions,
                currentDate = today,
                zoneId = zone
            )
        }
        val decOutlook = PaycheckCalculator.calculateMultiMonthOutlook(
            currentBalance = 1000.0,
            bills = emptyList(),
            debts = emptyList(),
            config = config,
            takeHomePay = 2190.0,
            targetMonthOffset = 0,
            currentDate = today,
            monthlyIncomeProvider = provider
        )
        assertEquals(2445.0, decOutlook.expectedInflows, 0.01)
        assertEquals(3445.0, decOutlook.projectedEndOfMonthBuffer, 0.01)
        // Dec 25 is Christmas Day, so BankHolidayUtil shifts effective payday back to Dec 24
        assertEquals(LocalDate.of(2026, 12, 24), decOutlook.immediateNextEvent?.date)

        val janOutlook = PaycheckCalculator.calculateMultiMonthOutlook(
            currentBalance = 1000.0,
            bills = emptyList(),
            debts = emptyList(),
            config = config,
            takeHomePay = 2190.0,
            targetMonthOffset = 1,
            currentDate = today,
            monthlyIncomeProvider = provider
        )
        assertEquals(4000.0, janOutlook.expectedInflows, 0.01)
        assertEquals(7445.0, janOutlook.projectedEndOfMonthBuffer, 0.01)
    }

    @Test
    fun calculateMonthlyIncomeBreakdown_handlesHolidayShiftedThirdPaydayWithoutDuplicatingWorkPeriod() {
        // Dec 4, Dec 18, and Jan 1 (New Year's Day -> shifted backward to Dec 31, 2026)
        val anchorDec4 = LocalDate.of(2026, 12, 4)
        val nov15WorkStart = PaycheckCalculator.suggestWorkPeriodStart(
            anchorPayDate = anchorDec4,
            frequency = PayFrequency.BI_WEEKLY,
            weekEndDay = DayOfWeek.SATURDAY
        )
        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            typicalTakeHomePay = 2000.0,
            anchorPayDateEpochDay = anchorDec4.toEpochDay(),
            anchorWorkPeriodStartEpochDay = nov15WorkStart.toEpochDay()
        )
        val decBreakdown = PaycheckCalculator.calculateMonthlyIncomeBreakdown(
            yearMonth = YearMonth.of(2026, 12),
            paycheckConfig = config,
            wageConfig = WageConfig(hourlyWage = 25.0, estimatedDeductionPercent = 0.0, autoSyncPaycheckPlanner = true),
            currentDate = LocalDate.of(2026, 12, 1)
        )

        assertEquals(3, decBreakdown.payCycles.size)
        assertEquals(
            listOf(LocalDate.of(2026, 12, 4), LocalDate.of(2026, 12, 18), LocalDate.of(2026, 12, 31)),
            decBreakdown.payCycles.map { it.payDate }
        )
        // Every cycle must resolve to a distinct 14-day work period even when Jan 1 shifts to Dec 31
        val distinctWorkStarts = decBreakdown.payCycles.map { it.workPeriod.startDate }.distinct()
        assertEquals(3, distinctWorkStarts.size)
        assertEquals(6000.0, decBreakdown.totalEstimatedIncome, 0.01)
    }

    @Test
    fun testResolveCurrentFundedCheck_arrearsSeparatesFundedCheckFromCurrentWorkPeriod() {
        // User's scenario: Dec 11 falls inside work period Dec 6–Dec 19 (paid Dec 24),
        // while current cash spending window Dec 10–Dec 23 is funded by the Dec 10 check (earned Nov 22–Dec 5).
        val today = LocalDate.of(2026, 12, 11)
        val anchorPayDec10 = LocalDate.of(2026, 12, 10)
        val workStartDec6 = LocalDate.of(2026, 12, 6)
        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            typicalTakeHomePay = 1600.0,
            anchorPayDateEpochDay = anchorPayDec10.toEpochDay(),
            anchorWorkPeriodStartEpochDay = workStartDec6.toEpochDay()
        )
        val wageConfig = WageConfig(
            hourlyWage = 25.0,
            overtimeMultiplier = 1.5,
            estimatedDeductionPercent = 20.0,
            standardWeeklyHours = 40.0,
            autoSyncPaycheckPlanner = true
        )
        // Current work period (Dec 6–19) has 50h in Week 1, whereas prior funded period (Nov 22–Dec 5) has 40h/40h.
        val currentWorkOtPunch = TimePunchEntity(
            shiftDate = "2026-12-07",
            shiftDateEpochDay = LocalDate.of(2026, 12, 7).toEpochDay(),
            netWorkedMillis = 50L * 3_600_000L
        )
        val bills = listOf(
            Bill("b_cycle", "Electric", 120.0, 15, "Utilities"),
            Bill("b_next_cycle", "Rent", 1200.0, 28, "Housing")
        )

        val fundedExplicit = PaycheckCalculator.resolveCurrentFundedCheck(
            bills = bills,
            debts = emptyList(),
            paycheckConfig = config,
            wageConfig = wageConfig,
            timePunches = listOf(currentWorkOtPunch),
            travelWeeks = emptyList(),
            travelPayConfig = TravelPayConfig(),
            currentDate = today
        )
        assertEquals(LocalDate.of(2026, 12, 6), fundedExplicit.activeWorkPeriod.startDate)
        assertEquals(LocalDate.of(2026, 12, 19), fundedExplicit.activeWorkPeriod.inclusiveEndDate)
        assertEquals(LocalDate.of(2026, 12, 10), fundedExplicit.fundedPayDate)
        assertEquals(LocalDate.of(2026, 11, 22), fundedExplicit.fundedWorkPeriod?.startDate)
        assertEquals(LocalDate.of(2026, 12, 5), fundedExplicit.fundedWorkPeriod?.inclusiveEndDate)
        // Funded Dec 10 check assumes 40h/40h ($1600 net), unaffected by Dec 7 OT for Dec 24 check.
        assertEquals(1600.0, fundedExplicit.fundedTakeHomePay ?: 0.0, 0.01)
        // Only bills in the spending cycle [Dec 10, Dec 24) are included.
        assertEquals(listOf("b_cycle"), fundedExplicit.obligationsInSpendingCycle.map { it.id })
    }

    @Test
    fun testCalculateMonthlyIncomeBreakdown_assumes80hPerPaycheckUnlessOvertimeOrTravelEarned() {
        val today = LocalDate.of(2026, 12, 11)
        val anchorPayDec10 = LocalDate.of(2026, 12, 10)
        val workStartDec6 = LocalDate.of(2026, 12, 6)
        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            typicalTakeHomePay = 1600.0,
            anchorPayDateEpochDay = anchorPayDec10.toEpochDay(),
            anchorWorkPeriodStartEpochDay = workStartDec6.toEpochDay()
        )
        val wageConfig = WageConfig(
            hourlyWage = 25.0,
            overtimeMultiplier = 1.5,
            estimatedDeductionPercent = 20.0,
            standardWeeklyHours = 40.0,
            autoSyncPaycheckPlanner = true
        )
        // Partial 16h logged in Nov 22-Dec 5 (paid Dec 10) and 24h in Dec 6-19 (paid Dec 24)
        // -> STILL assumes 80h ($1600 net) on BOTH checks ($3200 total for December).
        val partialPriorPunch = TimePunchEntity(
            shiftDate = "2026-12-01",
            shiftDateEpochDay = LocalDate.of(2026, 12, 1).toEpochDay(),
            netWorkedMillis = 16L * 3_600_000L
        )
        val partialActivePunch = TimePunchEntity(
            shiftDate = "2026-12-07",
            shiftDateEpochDay = LocalDate.of(2026, 12, 7).toEpochDay(),
            netWorkedMillis = 24L * 3_600_000L
        )
        val unstartedTravel = TravelWeekEntity(
            id = "tw-test",
            weekStartEpochDay = workStartDec6.toEpochDay(),
            weekLabel = "Dec 6 – Dec 12",
            daysOut = 0,
            perDiemDailyRate = 45.0,
            weeklyBonusRate = 100.0,
            bonusMode = TravelBonusMode.WEEKLY_PRORATED.name,
            targetDaysForFullBonus = 7,
            autoIncrementDays = false,
            isIncludedInPaycheck = true
        )

        val baseMonth = PaycheckCalculator.calculateMonthlyIncomeBreakdown(
            yearMonth = YearMonth.of(2026, 12),
            paycheckConfig = config,
            wageConfig = wageConfig,
            timePunches = listOf(partialPriorPunch, partialActivePunch),
            travelWeeks = listOf(unstartedTravel),
            currentDate = today
        )
        assertEquals(2, baseMonth.payCycles.size)
        assertEquals(3200.0, baseMonth.totalWages, 0.01)
        assertEquals(0.0, baseMonth.totalTravelPerDiem, 0.01)
        assertEquals(0.0, baseMonth.totalTravelBonus, 0.01)
        assertEquals(3200.0, baseMonth.totalEstimatedIncome, 0.01)
        // Only Dec 24 paycheck ($1600) remains unpaid on Dec 11
        assertEquals(1600.0, baseMonth.remainingInflows, 0.01)

        // Adding 6h overtime in Dec 6-19 (+$180 net) + active 2d travel (+$90 per diem + $28.57 bonus) adds ONLY those earned amounts
        val otPunch = TimePunchEntity(
            shiftDate = "2026-12-08",
            shiftDateEpochDay = LocalDate.of(2026, 12, 8).toEpochDay(),
            netWorkedMillis = 22L * 3_600_000L
        )
        val activeTravel = unstartedTravel.copy(daysOut = 2)
        val otAndTravelMonth = PaycheckCalculator.calculateMonthlyIncomeBreakdown(
            yearMonth = YearMonth.of(2026, 12),
            paycheckConfig = config,
            wageConfig = wageConfig,
            timePunches = listOf(partialPriorPunch, partialActivePunch, otPunch),
            travelWeeks = listOf(activeTravel),
            currentDate = today
        )
        // Dec 10 = $1600 + Dec 24 = $1780 -> $3380 wages + $90 tax-free per diem + $22.86 net bonus ($200/7 * 0.80)
        val expectedNetBonus = (200.0 / 7.0) * 0.80
        assertEquals(3380.0, otAndTravelMonth.totalWages, 0.01)
        assertEquals(90.0, otAndTravelMonth.totalTravelPerDiem, 0.01)
        assertEquals(expectedNetBonus, otAndTravelMonth.totalTravelBonus, 0.05)
        assertEquals(3380.0 + 90.0 + expectedNetBonus, otAndTravelMonth.totalEstimatedIncome, 0.05)
    }

    @Test
    fun testCalculateMonthlyIncomeBreakdown_excludesPaychecksFromRefundsAndAvoidsPaydayDoubleCount() {
        val paydayDec10 = LocalDate.of(2026, 12, 10)
        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            typicalTakeHomePay = 1500.0,
            anchorPayDateEpochDay = paydayDec10.toEpochDay(),
            anchorWorkPeriodStartEpochDay = LocalDate.of(2026, 12, 6).toEpochDay()
        )
        val wageConfig = WageConfig(
            hourlyWage = 25.0,
            estimatedDeductionPercent = 25.0,
            standardWeeklyHours = 40.0,
            autoSyncPaycheckPlanner = true
        )
        val zone = ZoneId.systemDefault()
        val dec10PaycheckTx = Transaction(
            id = "auto_payday_${paydayDec10.toEpochDay()}",
            amount = 1500.0,
            merchant = "Paycheck Deposit",
            category = "Income",
            type = TransactionType.CREDIT,
            source = TransactionSource.MANUAL,
            timestampMillis = paydayDec10.atTime(9, 0).atZone(zone).toInstant().toEpochMilli(),
            rawNotificationText = null,
            notes = "Auto-added expected payday deposit (payday_epoch:${paydayDec10.toEpochDay()})",
            isDiscretionary = false
        )
        val directDepositUnlinked = Transaction(
            id = "tx_dd_prior",
            amount = 1500.0,
            merchant = "Direct Deposit",
            category = "Uncategorized",
            type = TransactionType.CREDIT,
            source = TransactionSource.NOTIFICATION,
            timestampMillis = LocalDate.of(2026, 12, 3).atTime(8, 0).atZone(zone).toInstant().toEpochMilli(),
            rawNotificationText = null,
            notes = null,
            isDiscretionary = false
        )
        val realRefundTx = Transaction(
            id = "tx_real_refund",
            amount = 45.0,
            merchant = "United Airlines Refund",
            category = "Refund",
            type = TransactionType.CREDIT,
            source = TransactionSource.MANUAL,
            timestampMillis = LocalDate.of(2026, 12, 5).atTime(10, 0).atZone(zone).toInstant().toEpochMilli(),
            rawNotificationText = null,
            notes = null,
            isDiscretionary = false
        )

        // Evaluated ON Dec 10 payday after the $1,500 check already landed in transactions:
        val breakdown = PaycheckCalculator.calculateMonthlyIncomeBreakdown(
            yearMonth = YearMonth.of(2026, 12),
            paycheckConfig = config,
            wageConfig = wageConfig,
            transactions = listOf(dec10PaycheckTx, directDepositUnlinked, realRefundTx),
            currentDate = paydayDec10,
            zoneId = zone
        )
        // Paychecks must NOT inflate settledRefunds ($3,000); only the real $45 refund counts!
        assertEquals(45.0, breakdown.settledRefunds, 0.01)
        assertTrue(breakdown.refundSourceLabels.any { it.contains("United Airlines Refund") })
        // Dec 10 check already landed -> isRemaining = false; only Dec 24 ($1,500) remains!
        assertFalse(breakdown.payCycles.first { it.payDate == paydayDec10 }.isRemaining)
        assertEquals(1500.0, breakdown.remainingInflows, 0.01)

        // On Dec 24 payday (Dec 6-19 work period), resolveCurrentFundedCheck must fund from Dec 24 check.
        val paydayDec24 = LocalDate.of(2026, 12, 24)
        val onDec24Funded = PaycheckCalculator.resolveCurrentFundedCheck(
            bills = emptyList(),
            debts = emptyList(),
            paycheckConfig = config,
            wageConfig = wageConfig,
            timePunches = emptyList(),
            travelWeeks = emptyList(),
            travelPayConfig = TravelPayConfig(),
            currentDate = paydayDec24
        )
        assertEquals(paydayDec24, onDec24Funded.fundedPayDate)
        assertEquals(1500.0, onDec24Funded.fundedTakeHomePay ?: 0.0, 0.01)
        assertEquals(LocalDate.of(2026, 12, 6), onDec24Funded.fundedWorkPeriod?.startDate)
    }

    @Test
    fun resolveCurrentFundedCheck_keepsPerDiemTaxFreeWhileTaxingTravelBonus() {
        val paydayDec10 = LocalDate.of(2026, 12, 10)
        val nov22Start = LocalDate.of(2026, 11, 22)
        val dec6Start = LocalDate.of(2026, 12, 6)
        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            typicalTakeHomePay = 1600.0,
            anchorPayDateEpochDay = paydayDec10.toEpochDay(),
            anchorWorkPeriodStartEpochDay = dec6Start.toEpochDay()
        )
        // 80h @ $25/hr = $2000 gross; 20% deductions -> $1600 net wages
        val wageConfig = WageConfig(
            hourlyWage = 25.0,
            overtimeMultiplier = 1.5,
            estimatedDeductionPercent = 20.0,
            standardWeeklyHours = 40.0,
            autoSyncPaycheckPlanner = true
        )
        val travelWeekInNov22Period = TravelWeekEntity(
            id = "tw-nov22-tax",
            weekStartEpochDay = nov22Start.toEpochDay(),
            weekLabel = "Nov 22 – Nov 28",
            daysOut = 7,
            perDiemDailyRate = 45.0,      // $315.00 tax-free
            weeklyBonusRate = 250.0,      // $250.00 taxable at 20% -> $200.00 net
            bonusMode = TravelBonusMode.FLAT_WHEN_OUT.name,
            targetDaysForFullBonus = 7,
            autoIncrementDays = false,
            isIncludedInPaycheck = true,
            isPaidOut = true
        )

        val funded = PaycheckCalculator.resolveCurrentFundedCheck(
            bills = emptyList(),
            debts = emptyList(),
            paycheckConfig = config,
            wageConfig = wageConfig,
            timePunches = emptyList(),
            travelWeeks = listOf(travelWeekInNov22Period),
            travelPayConfig = TravelPayConfig(),
            currentDate = LocalDate.of(2026, 12, 12)
        )
        // Expected: $1600 net wages + $315 tax-free per diem + $200 net bonus ($250 * 0.80) = $2115.00
        assertEquals(2115.0, funded.fundedTakeHomePay ?: 0.0, 0.01)
    }

    @Test
    fun unifiedEstimator_matchesMonthlyOutlookCalendarAndFundedCheckIncludingVerifiedDeposit() {
        val paydayDec10 = LocalDate.of(2026, 12, 10)
        val paydayDec24 = LocalDate.of(2026, 12, 24)
        val dec6Start = LocalDate.of(2026, 12, 6)
        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            typicalTakeHomePay = 1600.0,
            anchorPayDateEpochDay = paydayDec10.toEpochDay(),
            anchorWorkPeriodStartEpochDay = dec6Start.toEpochDay()
        )
        // Base 80h @ $25/hr * 0.80 = $1600; 10h OT @ $37.50 * 0.80 = +$300 -> $1900 net wages
        val unverifiedWage = WageConfig(
            hourlyWage = 25.0,
            overtimeMultiplier = 1.5,
            estimatedDeductionPercent = 20.0,
            standardWeeklyHours = 40.0,
            autoSyncPaycheckPlanner = true
        )
        val otPunch = TimePunchEntity(
            shiftDate = "2026-12-08",
            shiftDateEpochDay = LocalDate.of(2026, 12, 8).toEpochDay(),
            status = ShiftStatus.CLOCKED_OUT.name,
            netWorkedMillis = 50L * 3_600_000L // Week 1 = 50h -> 40h reg + 10h OT
        )
        val travelWeek = TravelWeekEntity(
            id = "tw-dec6-unified",
            weekStartEpochDay = dec6Start.toEpochDay(),
            weekLabel = "Dec 6 – Dec 12",
            daysOut = 7,
            perDiemDailyRate = 45.0, // $315.00 tax-free
            weeklyBonusRate = 100.0, // $100.00 * 0.80 = $80.00 net bonus
            bonusMode = TravelBonusMode.FLAT_WHEN_OUT.name,
            targetDaysForFullBonus = 7,
            autoIncrementDays = false,
            isIncludedInPaycheck = true,
            isPaidOut = false
        )

        val today = LocalDate.of(2026, 12, 18)
        val dec24Unified = PaycheckCalculator.estimatePaycheckForPayDate(
            nominalPayDate = paydayDec24,
            effectivePayDate = paydayDec24,
            paycheckConfig = config,
            wageConfig = unverifiedWage,
            timePunches = listOf(otPunch),
            travelWeeks = listOf(travelWeek),
            travelPayConfig = TravelPayConfig(),
            currentDate = today
        )
        val monthly = PaycheckCalculator.calculateMonthlyIncomeBreakdown(
            yearMonth = YearMonth.of(2026, 12),
            paycheckConfig = config,
            wageConfig = unverifiedWage,
            timePunches = listOf(otPunch),
            travelWeeks = listOf(travelWeek),
            travelPayConfig = TravelPayConfig(),
            currentDate = today
        )
        val dec24MonthlyCycle = monthly.payCycles.first { it.payDate == paydayDec24 }
        // On Dec 24 payday, funded check resolves the Dec 6-19 work period check.
        val fundedOnDec24 = PaycheckCalculator.resolveCurrentFundedCheck(
            bills = emptyList(),
            debts = emptyList(),
            paycheckConfig = config,
            wageConfig = unverifiedWage,
            timePunches = listOf(otPunch),
            travelWeeks = listOf(travelWeek),
            travelPayConfig = TravelPayConfig(),
            currentDate = paydayDec24
        )
        // $1900 net wages + $315 tax-free per diem + $80 net bonus = $2295.00 everywhere
        assertEquals(2295.0, dec24Unified.totalExpectedDeposit, 0.01)
        assertEquals(dec24Unified.totalExpectedDeposit, dec24MonthlyCycle.totalPaycheckAmount, 0.01)
        assertEquals(dec24Unified.totalExpectedDeposit, fundedOnDec24.fundedTakeHomePay ?: 0.0, 0.01)
        assertEquals(395.0, fundedOnDec24.fundedTravelExtra, 0.01)

        // When actual deposit is verified on Dec 24 ($1,950.00), travel is NOT added twice.
        val verifiedWage = unverifiedWage.copy(
            isPaycheckVerified = true,
            verifiedNetPay = 1950.0,
            lastVerifiedEpochDay = paydayDec24.toEpochDay()
        )
        val verifiedUnified = PaycheckCalculator.estimatePaycheckForPayDate(
            nominalPayDate = paydayDec24,
            effectivePayDate = paydayDec24,
            paycheckConfig = config,
            wageConfig = verifiedWage,
            timePunches = listOf(otPunch),
            travelWeeks = listOf(travelWeek),
            travelPayConfig = TravelPayConfig(),
            currentDate = paydayDec24
        )
        val verifiedMonthly = PaycheckCalculator.calculateMonthlyIncomeBreakdown(
            yearMonth = YearMonth.of(2026, 12),
            paycheckConfig = config,
            wageConfig = verifiedWage,
            timePunches = listOf(otPunch),
            travelWeeks = listOf(travelWeek),
            travelPayConfig = TravelPayConfig(),
            currentDate = paydayDec24
        )
        val verifiedFunded = PaycheckCalculator.resolveCurrentFundedCheck(
            bills = emptyList(),
            debts = emptyList(),
            paycheckConfig = config,
            wageConfig = verifiedWage,
            timePunches = listOf(otPunch),
            travelWeeks = listOf(travelWeek),
            travelPayConfig = TravelPayConfig(),
            currentDate = paydayDec24
        )
        assertTrue(verifiedUnified.isVerified)
        assertEquals(1950.0, verifiedUnified.totalExpectedDeposit, 0.01)
        assertEquals(1950.0, verifiedMonthly.payCycles.first { it.payDate == paydayDec24 }.totalPaycheckAmount, 0.01)
        assertEquals(1950.0, verifiedFunded.fundedTakeHomePay ?: 0.0, 0.01)
        assertEquals(0.0, verifiedFunded.fundedTravelExtra, 0.01)
    }
}


