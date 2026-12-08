package com.example.financehome.domain

import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.Debt
import java.time.LocalDate
import java.time.YearMonth

data class ThreePaycheckMonthCountdown(
    val targetYearMonth: YearMonth,
    val formattedMonth: String,
    val monthsRemaining: Long,
    val daysRemaining: Long,
    val isCurrentMonth: Boolean,
    val payDates: List<Int>
)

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

data class PaycheckConfig(
    val frequency: PayFrequency = PayFrequency.BI_WEEKLY,
    val typicalTakeHomePay: Double = 1800.0,
    val anchorPayDateEpochDay: Long = LocalDate.now().toEpochDay(),
    val anchorWorkPeriodStartEpochDay: Long? = null
) {
    // Backwards compatibility property
    val nextPayDateEpochDay: Long get() = anchorPayDateEpochDay
}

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

    fun weekNumberFor(date: LocalDate): Int? {
        if (!date.isBefore(week1Start) && date.isBefore(week1End)) return 1
        if (week2Start != null && week2End != null && !date.isBefore(week2Start) && date.isBefore(week2End)) return 2
        return null
    }

    fun containsDate(date: LocalDate): Boolean =
        !date.isBefore(startDate) && date.isBefore(endDate)

    fun weekStartFor(date: LocalDate): LocalDate =
        if (weekNumberFor(date) == 2 && week2Start != null) week2Start else week1Start
}

enum class ObligationType { BILL, DEBT }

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

data class UpcomingBillScheduleItem(
    val bill: Bill,
    val dueDate: LocalDate,
    val isPaid: Boolean = false
)

data class PayCycleWindow(
    val startDate: LocalDate,
    val endDate: LocalDate
)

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
    val combinedAnticipatedPayout: Double = currentTakeHomePay
) {
    // Backwards compatibility properties
    val billsDueInPeriod: List<UpcomingBillScheduleItem>
        get() = obligationsDueInPeriod
            .filter { it.type == ObligationType.BILL && it.originalBill != null }
            .map { UpcomingBillScheduleItem(it.originalBill!!, it.dueDate, it.isPaid) }

    val upcomingBillsInPeriod: List<Bill> get() = billsDueInPeriod.map { it.bill }
}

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

enum class OutlookStatusLevel(val label: String) {
    ON_TRACK("On Track"),
    TIGHT("Tight"),
    SHORTFALL("Shortfall")
}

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

data class MonthlyIncomeBreakdown(
    val yearMonth: YearMonth,
    val payCycles: List<MonthlyPayCycleBreakdown> = emptyList(),
    val totalWages: Double = 0.0,
    val totalTravelPerDiem: Double = 0.0,
    val totalTravelBonus: Double = 0.0,
    val settledRefunds: Double = 0.0,
    val pendingRefunds: Double = 0.0
) {
    val totalRefunds: Double get() = settledRefunds + pendingRefunds
    val totalEstimatedIncome: Double get() = totalWages + totalTravelPerDiem + totalTravelBonus + totalRefunds
    val remainingInflows: Double get() = payCycles.sumOf { it.remainingPaycheckAmount } + pendingRefunds
    val settledPaychecksIncome: Double get() = payCycles.filter { !it.isRemaining }.sumOf { it.totalPaycheckAmount }
}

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
