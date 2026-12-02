package com.example.financehome.domain

import com.example.financehome.data.model.RefundableExpenseEntity
import com.example.financehome.data.model.TravelWeekEntity

enum class TravelBonusMode(val label: String, val shortLabel: String) {
    PER_DAY_OUT("Rate per day out", "$/day out"),
    WEEKLY_PRORATED("Weekly bonus prorated by days out", "Weekly prorated"),
    FLAT_WHEN_OUT("Flat weekly bonus when traveling", "Flat weekly");

    companion object {
        fun fromString(raw: String?): TravelBonusMode =
            entries.firstOrNull { it.name == raw } ?: PER_DAY_OUT
    }
}

enum class TravelInfoType(val label: String) {
    FLIGHT("Flight"),
    HOTEL("Hotel"),
    CAR_RENTAL("Rental Car"),
    LOYALTY_ID("ID / KTN / Loyalty"),
    OTHER("Other Travel Info");

    companion object {
        fun fromString(raw: String?): TravelInfoType =
            entries.firstOrNull { it.name == raw } ?: OTHER
    }
}

object RefundableStatus {
    const val NONE = "NONE"
    const val PENDING = "PENDING"
    const val SUBMITTED = "SUBMITTED"
    const val REIMBURSED = "REIMBURSED"
    const val OUTSTANDING = "OUTSTANDING"

    fun isOutstanding(status: String): Boolean = status == PENDING || status == SUBMITTED

    fun displayLabel(status: String): String = when (status) {
        PENDING -> "Pending Reimbursement"
        SUBMITTED -> "Submitted"
        REIMBURSED -> "Reimbursed"
        else -> "Not Reimbursable"
    }
}

data class TravelPayConfig(
    val dailyPerDiemRate: Double = 60.0,
    val weeklyBonusRate: Double = 50.0,
    val bonusMode: TravelBonusMode = TravelBonusMode.PER_DAY_OUT,
    val targetDaysForFullBonus: Int = 5,
    val includeActiveTravelIncomeInPaycheck: Boolean = true
)

data class TravelWeekBreakdown(
    val week: TravelWeekEntity,
    val clampedDaysOut: Int,
    val perDiemTotal: Double,
    val weeklyBonusTotal: Double,
    val totalExtraIncome: Double
)

data class TravelDashboardSummary(
    val activeWeeksCount: Int = 0,
    val activeDaysOutTotal: Int = 0,
    val activePerDiemIncome: Double = 0.0,
    val activeBonusIncome: Double = 0.0,
    val activeExtraIncomeTotal: Double = 0.0,
    val pendingReimbursementTotal: Double = 0.0,
    val pendingReimbursementCount: Int = 0,
    val submittedReimbursementTotal: Double = 0.0,
    val reimbursedTotal: Double = 0.0
)

data class PayPeriodTravelCompensation(
    val perDiemTotal: Double = 0.0,
    val bonusTotal: Double = 0.0,
    val totalExtraIncome: Double = perDiemTotal + bonusTotal,
    val activeDaysOut: Int = 0,
    val matchedWeeksCount: Int = 0
)

object TravelCalculator {

    fun calculatePayPeriodCompensation(
        weeks: List<TravelWeekEntity>,
        config: TravelPayConfig,
        cycleStartDate: java.time.LocalDate? = null,
        cycleEndDate: java.time.LocalDate? = null
    ): PayPeriodTravelCompensation {
        if (!config.includeActiveTravelIncomeInPaycheck) {
            return PayPeriodTravelCompensation()
        }
        val cycleStartEpoch = cycleStartDate?.toEpochDay()
        val cycleEndEpoch = cycleEndDate?.toEpochDay()
        val includedWeeks = weeks.filter { week ->
            if (week.isPaidOut || !week.isIncludedInPaycheck) return@filter false
            when {
                cycleStartEpoch != null && week.payPeriodStartEpochDay != null ->
                    week.payPeriodStartEpochDay == cycleStartEpoch
                cycleEndEpoch != null ->
                    week.weekStartEpochDay < cycleEndEpoch
                else -> true
            }
        }
        if (includedWeeks.isEmpty()) return PayPeriodTravelCompensation()

        val breakdowns = includedWeeks.map { calculateWeekBreakdown(it) }
        val perDiem = breakdowns.sumOf { it.perDiemTotal }
        val bonus = breakdowns.sumOf { it.weeklyBonusTotal }
        return PayPeriodTravelCompensation(
            perDiemTotal = perDiem,
            bonusTotal = bonus,
            totalExtraIncome = perDiem + bonus,
            activeDaysOut = breakdowns.sumOf { it.clampedDaysOut },
            matchedWeeksCount = breakdowns.size
        )
    }

    fun calculateWeekBreakdown(week: TravelWeekEntity): TravelWeekBreakdown {
        val days = week.daysOut.coerceIn(0, 7)
        val perDiemTotal = days * maxOf(0.0, week.perDiemDailyRate)
        val bonusRate = maxOf(0.0, week.weeklyBonusRate)
        val targetDays = maxOf(1, week.targetDaysForFullBonus)

        val formulaBonus = when (TravelBonusMode.fromString(week.bonusMode)) {
            TravelBonusMode.PER_DAY_OUT -> days * bonusRate
            TravelBonusMode.WEEKLY_PRORATED -> (bonusRate * days) / targetDays.toDouble()
            TravelBonusMode.FLAT_WHEN_OUT -> if (days > 0) bonusRate else 0.0
        }
        val weeklyBonusTotal = week.bonusOverrideAmount?.let { maxOf(0.0, it) } ?: formulaBonus

        return TravelWeekBreakdown(
            week = week,
            clampedDaysOut = days,
            perDiemTotal = perDiemTotal,
            weeklyBonusTotal = weeklyBonusTotal,
            totalExtraIncome = perDiemTotal + weeklyBonusTotal
        )
    }

    fun summarize(
        weeks: List<TravelWeekEntity>,
        expenses: List<RefundableExpenseEntity>
    ): TravelDashboardSummary {
        val activeWeeks = weeks.filter { !it.isPaidOut }
        val activeBreakdowns = activeWeeks.map { calculateWeekBreakdown(it) }

        val pending = expenses.filter { it.status == RefundableStatus.PENDING }
        val submitted = expenses.filter { it.status == RefundableStatus.SUBMITTED }
        val reimbursed = expenses.filter { it.status == RefundableStatus.REIMBURSED }

        return TravelDashboardSummary(
            activeWeeksCount = activeWeeks.size,
            activeDaysOutTotal = activeBreakdowns.sumOf { it.clampedDaysOut },
            activePerDiemIncome = activeBreakdowns.sumOf { it.perDiemTotal },
            activeBonusIncome = activeBreakdowns.sumOf { it.weeklyBonusTotal },
            activeExtraIncomeTotal = activeBreakdowns.sumOf { it.totalExtraIncome },
            pendingReimbursementTotal = pending.sumOf { it.amount },
            pendingReimbursementCount = pending.size + submitted.size,
            submittedReimbursementTotal = submitted.sumOf { it.amount },
            reimbursedTotal = reimbursed.sumOf { if (it.reimbursedAmount > 0.0) it.reimbursedAmount else it.amount }
        )
    }
}
