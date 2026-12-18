/**
 * PLAIN-ENGLISH OVERVIEW:
 * This file defines every data model used by the app's Paycheck & Cash Runway system—such as
 * your pay schedule (`WEEKLY`, `BI_WEEKLY`, `SEMI_MONTHLY`, `MONTHLY`), your work-period Week 1 /
 * Week 2 calendar windows, upcoming multi-paycheck projections, 3-paycheck month countdowns,
 * and monthly per-cycle income breakdowns (wages + travel per diem + bonuses + refunds).
 *
 * WHY IT LIVES SEPARATELY FROM UI SCREENS ("MATH ENGINE"):
 * Keeping all paycheck data models in `domain` lets `PaycheckCalculator`, `WageCalculator`,
 * `TravelCalculator`, `ObligationInsightsCalculator`, and the Dashboard/Paycheck screens speak
 * the exact same language.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - [PaycheckConfig] is saved in `UserPreferencesRepository` and passed into `PaycheckCalculator`.
 * - [PaycheckBreakdown], [MonthlyIncomeBreakdown], and [MultiMonthOutlookResult] are produced
 *   by `PaycheckCalculator` and consumed by `DashboardViewModel`, `PaycheckViewModel`, and UI cards.
 *
 * SAFE VS. UNSAFE TO EDIT:
 * - SAFE: Changing starter defaults in [PaycheckConfig] (e.g., `typicalTakeHomePay = 1800.0`) or
 *   display labels in [PayFrequency] / [OutlookStatusLevel].
 * - LEAVE ALONE: Enum names (`WEEKLY`, `BI_WEEKLY`, etc.), `paychecksPerYear` values, and property names.
 */
package com.example.financehome.domain

import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.Debt
import java.time.LocalDate
import java.time.YearMonth

/**
 * Countdown details telling the user when their next "extra paycheck month" (3 paychecks in a
 * month for bi-weekly, or 5 for weekly) arrives.
 */
data class ThreePaycheckMonthCountdown(
    val targetYearMonth: YearMonth,
    val formattedMonth: String,
    val monthsRemaining: Long,
    val daysRemaining: Long,
    val isCurrentMonth: Boolean,
    val payDates: List<Int>
)

/**
 * Quick monthly snapshot of paydays count, estimated income, total bills/debts, and net surplus.
 */
data class MonthlyGlimpse(
    val year: Int,
    val month: Int,
    val payDaysCount: Int,
    val estimatedIncome: Double,
    val totalBills: Double,
    val totalDebts: Double,
    val totalObligations: Double,
    val netSurplus: Double,
    val unpaidBills: Double = totalBills,
    val unpaidDebts: Double = totalDebts,
    val unpaidObligations: Double = totalObligations
)

/**
 * Supported payroll schedules, along with how many paychecks occur per year (used to equalize
 * annual fixed bills across every paycheck) and approximate days per period.
 */
enum class PayFrequency(
    val paychecksPerYear: Double,
    val daysInPeriod: Int,
    val displayName: String
) {
    WEEKLY(52.0, 7, "Weekly (52x/yr)"),
    BI_WEEKLY(26.0, 14, "Bi-Weekly (26x/yr)"),
    SEMI_MONTHLY(24.0, 15, "Semi-Monthly (24x/yr)"),
    MONTHLY(12.0, 30, "Monthly (12x/yr)")
}

/**
 * User's saved paycheck schedule configuration.
 *
 * @property frequency How often paychecks arrive ([PayFrequency]).
 * @property typicalTakeHomePay Fallback/baseline net paycheck amount if Wage Sync is off.
 * @property anchorPayDateEpochDay Any known real payday (epoch day) used to project all past/future paydays.
 * @property anchorWorkPeriodStartEpochDay Optional start day of the employer's work week/period
 *   (e.g., Sunday for Sun–Sat paid the following Friday), so Time Clock & Travel weeks align accurately.
 */
data class PaycheckConfig(
    val frequency: PayFrequency = PayFrequency.BI_WEEKLY,
    val typicalTakeHomePay: Double = 1800.0,
    val anchorPayDateEpochDay: Long = LocalDate.now().toEpochDay(),
    val anchorWorkPeriodStartEpochDay: Long? = null
) {
    // Backwards compatibility property
    val nextPayDateEpochDay: Long get() = anchorPayDateEpochDay
}

/**
 * Represents a work pay period `[startDate, endDate)` split into Week 1 and (for non-weekly
 * schedules) Week 2, used by `WageCalculator` and `TravelCalculator`.
 * Note: `endDate` is exclusive, while `inclusiveEndDate` is the final calendar day worked.
 */
data class WorkPayPeriod(
    val startDate: LocalDate,
    val endDate: LocalDate,
    val week1Start: LocalDate,
    val week1End: LocalDate,
    val week2Start: LocalDate?,
    val week2End: LocalDate?
) {
    val inclusiveEndDate: LocalDate get() = endDate.minusDays(1)
    val week1InclusiveEnd: LocalDate get() = week1End.minusDays(1)
    val week2InclusiveEnd: LocalDate? get() = week2End?.minusDays(1)

    /** Returns `1` if [date] falls in Week 1, `2` if it falls in Week 2, or `null` if outside this period. */
    fun weekNumberFor(date: LocalDate): Int? {
        if (!date.isBefore(week1Start) && date.isBefore(week1End)) return 1
        if (week2Start != null && week2End != null && !date.isBefore(week2Start) && date.isBefore(week2End)) return 2
        return null
    }

    /** Returns `true` if [date] is inside `[startDate, endDate)`. */
    fun containsDate(date: LocalDate): Boolean =
        !date.isBefore(startDate) && date.isBefore(endDate)

    /** Returns the start date of whichever week (Week 1 or Week 2) contains [date]. */
    fun weekStartFor(date: LocalDate): LocalDate =
        if (weekNumberFor(date) == 2 && week2Start != null) week2Start else week1Start
}

/** Distinguishes recurring Bills from Debt minimum payments inside obligation lists. */
enum class ObligationType { BILL, DEBT }

/**
 * One scheduled bill or debt minimum payment due inside a paycheck or cash-flow window.
 */
data class UpcomingObligationItem(
    val id: String,
    val name: String,
    val amount: Double,
    val dueDayOfMonth: Int,
    val dueDate: LocalDate,
    val type: ObligationType,
    val isPaid: Boolean = false,
    val subtitle: String = "",
    val originalBill: Bill? = null,
    val originalDebt: Debt? = null
)

/** Legacy wrapper for a scheduled bill due on [dueDate]. */
data class UpcomingBillScheduleItem(
    val bill: Bill,
    val dueDate: LocalDate,
    val isPaid: Boolean = false
)

/**
 * Half-open `[startDate, endDate)` pay cycle window returned by `PaycheckCalculator.getActivePayCycle`.
 */
data class PayCycleWindow(
    val startDate: LocalDate,
    val endDate: LocalDate
)

/**
 * Projection for one upcoming paycheck in the 3-check forward planner, including any funds
 * reserved for future heavy-bill checks (`reserveHeldForFutureChecks`) or covered by earlier checks.
 */
data class PayPeriodSchedule(
    val periodIndex: Int,
    val payDate: LocalDate,
    val nextPayDate: LocalDate,
    val obligations: List<UpcomingObligationItem>,
    val totalObligations: Double,
    val safeToSpend: Double,
    val projectedTakeHomePay: Double = 0.0,
    val isCurrentPeriod: Boolean = false,
    val rawSafeToSpend: Double = 0.0,
    val reserveHeldForFutureChecks: Double = 0.0,
    val coveredDeficitByPriorChecks: Double = 0.0,
    val deficitNote: String? = null,
    val unfundedDeficit: Double = 0.0,
    val carriedOverDeficit: Double = 0.0
) {
    // Backwards compatibility properties
    val bills: List<UpcomingBillScheduleItem>
        get() = obligations.filter { it.type == ObligationType.BILL && it.originalBill != null }
            .map { UpcomingBillScheduleItem(it.originalBill!!, it.dueDate, it.isPaid) }
    val totalBills: Double get() = totalObligations
}

/**
 * Complete output of `PaycheckCalculator.calculateBreakdown`, holding equalized reserves,
 * Safe-to-Spend cushion, window obligations, 3-period forward schedule, 3-paycheck months,
 * and wage + travel compensation totals.
 */
data class PaycheckBreakdown(
    val totalMonthlyBills: Double,
    val totalMonthlyDebtMinimums: Double,
    val totalMonthlyFixedNut: Double,
    val annualFixedNut: Double,
    val perPaycheckReserve: Double,
    val perPaycheckSafeToSpend: Double,
    val dailySafeToSpend: Double,
    val isSurplus: Boolean,
    val deficitAmount: Double,
    val currentPayDate: LocalDate,
    val followingPayDate: LocalDate,
    val daysUntilPay: Long,
    val windowBillsTotal: Double,
    val windowDebtsTotal: Double,
    val windowObligationsTotal: Double,
    val obligationsDueInPeriod: List<UpcomingObligationItem>,
    val windowVariance: Double,
    val recommendedBuffer: Double,
    val upcomingPayPeriods: List<PayPeriodSchedule>,
    val threePaycheckMonths: List<String>,
    val currentTakeHomePay: Double = 0.0,
    val baselineTakeHomePay: Double = 0.0,
    val currentSafeToSpend: Double = 0.0,
    val baselineSafeToSpend: Double = 0.0,
    val isCurrentPeriodOvertime: Boolean = false,
    val currentPeriodOvertimeHours: Double = 0.0,
    val currentPeriodReserveHeldForFutureChecks: Double = 0.0,
    val unpaidWindowBillsTotal: Double = windowBillsTotal,
    val unpaidWindowDebtsTotal: Double = windowDebtsTotal,
    val unpaidWindowObligationsTotal: Double = windowObligationsTotal,
    val week1GrossPay: Double = 0.0,
    val week2GrossPay: Double = 0.0,
    val holidayHoursTotal: Double = 0.0,
    val holidayPayTotal: Double = 0.0,
    val travelPerDiemTotal: Double = 0.0,
    val travelBonusTotal: Double = 0.0,
    val travelCompensationTotal: Double = travelPerDiemTotal + travelBonusTotal,
    val combinedAnticipatedPayout: Double = currentTakeHomePay,
    val fundedFromPayDate: LocalDate? = null,
    val fundedFromTakeHomePay: Double? = null,
    val fundedFromTravelExtra: Double = 0.0,
    val activeWorkPeriodStart: LocalDate? = null,
    val activeWorkPeriodInclusiveEnd: LocalDate? = null
) {
    // Backwards compatibility properties
    val billsDueInPeriod: List<UpcomingBillScheduleItem>
        get() = obligationsDueInPeriod
            .filter { it.type == ObligationType.BILL && it.originalBill != null }
            .map { UpcomingBillScheduleItem(it.originalBill!!, it.dueDate, it.isPaid) }

    val upcomingBillsInPeriod: List<Bill> get() = billsDueInPeriod.map { it.bill }
}

/**
 * One chronological timeline row (paycheck, refund, bill, or debt payment) inside a month outlook.
 */
data class MonthlyEventItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val date: LocalDate,
    val amount: Double,
    val isIncome: Boolean,
    val isPaid: Boolean,
    val originalBill: Bill? = null,
    val originalDebt: Debt? = null
)

/**
 * Health rating for a month's projected ending buffer (`ON_TRACK`, `TIGHT`, or `SHORTFALL`).
 */
enum class OutlookStatusLevel(val label: String) {
    ON_TRACK("On Track"),
    TIGHT("Tight"),
    SHORTFALL("Shortfall")
}

/**
 * Income breakdown for ONE individual paycheck landing in a month—combining its wage take-home
 * with any travel per diem and weekly travel bonuses tied to its [workPeriod].
 */
data class MonthlyPayCycleBreakdown(
    val payDate: LocalDate,
    val nominalPayDate: LocalDate,
    val workPeriod: WorkPayPeriod,
    val wageTakeHome: Double,
    val travelPerDiem: Double = 0.0,
    val travelBonus: Double = 0.0,
    val remainingTravelPerDiem: Double = travelPerDiem,
    val remainingTravelBonus: Double = travelBonus,
    val isRemaining: Boolean = true,
    val isActiveCycle: Boolean = false,
    val hasLoggedShifts: Boolean = false
) {
    val totalTravelExtra: Double get() = travelPerDiem + travelBonus
    val remainingTravelExtra: Double get() = remainingTravelPerDiem + remainingTravelBonus
    val totalPaycheckAmount: Double get() = wageTakeHome + totalTravelExtra
    val remainingPaycheckAmount: Double get() = if (isRemaining) wageTakeHome + remainingTravelExtra else 0.0
}

/**
 * Full-month income summary across all [payCycles] landing in [yearMonth], plus settled and
 * pending work reimbursements (`settledRefunds` and `pendingRefunds`).
 */
data class MonthlyIncomeBreakdown(
    val yearMonth: YearMonth,
    val payCycles: List<MonthlyPayCycleBreakdown> = emptyList(),
    val totalWages: Double = 0.0,
    val totalTravelPerDiem: Double = 0.0,
    val totalTravelBonus: Double = 0.0,
    val settledRefunds: Double = 0.0,
    val pendingRefunds: Double = 0.0,
    val refundSourceLabels: List<String> = emptyList()
) {
    val totalRefunds: Double get() = settledRefunds + pendingRefunds
    val totalEstimatedIncome: Double get() = totalWages + totalTravelPerDiem + totalTravelBonus + totalRefunds
    val remainingInflows: Double get() = payCycles.sumOf { it.remainingPaycheckAmount } + pendingRefunds
    val settledPaychecksIncome: Double get() = payCycles.filter { !it.isRemaining }.sumOf { it.totalPaycheckAmount }
}

/**
 * Result of `PaycheckCalculator.calculateMultiMonthOutlook` for a single target month (current
 * month `offset = 0`, next month `offset = 1`, etc.), including projected ending cash buffer
 * and chronological timeline events.
 */
data class MultiMonthOutlookResult(
    val targetYearMonth: YearMonth,
    val monthOffset: Int,
    val startingBalance: Double,
    val expectedInflows: Double,
    val remainingBills: Double,
    val projectedEndOfMonthBuffer: Double,
    val statusLevel: OutlookStatusLevel,
    val bufferCoverageRatio: Float,
    val chronologicalEvents: List<MonthlyEventItem>,
    val immediateNextEvent: MonthlyEventItem?,
    val monthlyIncomeBreakdown: MonthlyIncomeBreakdown? = null
)

/**
 * Single source of truth for one paycheck's expected net deposit:
 * net wages + tax-free per diem + after-tax weekly travel bonus (or locked `verifiedNetPay`).
 */
data class PaycheckEstimateSummary(
    val workPeriod: WorkPayPeriod,
    val wageEstimate: WageEstimate,
    val travelCompensation: PayPeriodTravelCompensation,
    val isVerified: Boolean,
    val netWages: Double,
    val taxFreePerDiem: Double,
    val netTravelBonus: Double,
    val totalExpectedDeposit: Double
) {
    val netTravelExtra: Double get() = if (isVerified) 0.0 else taxFreePerDiem + netTravelBonus
}
