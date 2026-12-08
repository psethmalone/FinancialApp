package com.example.financehome.domain

import com.example.financehome.data.model.RefundableExpenseEntity
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TravelInfoRecordEntity
import com.example.financehome.data.model.TravelWeekEntity
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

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
    val dailyPerDiemRate: Double = 45.0,
    val weeklyBonusRate: Double = 100.0,
    val bonusMode: TravelBonusMode = TravelBonusMode.WEEKLY_PRORATED,
    val targetDaysForFullBonus: Int = 7,
    val includeActiveTravelIncomeInPaycheck: Boolean = true,
    val catSupportWeeklyBonus: Double = 250.0
) {
    val businessSupportWeeklyBonus: Double
        get() = weeklyBonusRate

    fun bonusRateFor(isCatSupport: Boolean): Double =
        if (isCatSupport) catSupportWeeklyBonus else weeklyBonusRate
}

data class TravelWeekBreakdown(
    val week: TravelWeekEntity,
    val clampedDaysOut: Int,
    val perDiemTotal: Double,
    val weeklyBonusTotal: Double,
    val totalExtraIncome: Double,
    val perDiemMaxForWeek: Double = 7 * maxOf(0.0, week.perDiemDailyRate),
    val weeklyBonusMaxForWeek: Double = maxOf(0.0, week.weeklyBonusRate)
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

data class TravelPayPeriodHistoryGroup(
    val periodStartEpochDay: Long,
    val periodEndEpochDay: Long,
    val periodLabel: String,
    val weekBreakdowns: List<TravelWeekBreakdown>,
    val totalDaysOut: Int,
    val perDiemTotal: Double,
    val bonusTotal: Double,
    val combinedTotal: Double,
    val isAllPaidOut: Boolean
)

data class TravelSchedulePartition(
    val activePeriod: WorkPayPeriod = PaycheckCalculator.getActiveWorkPeriod(PaycheckConfig()),
    val activePeriodLabel: String = "",
    val activeWeeks: List<TravelWeekBreakdown> = emptyList(),
    val activePerDiemTotal: Double = 0.0,
    val activeBonusTotal: Double = 0.0,
    val activeCombinedTotal: Double = 0.0,
    val activeDaysOutTotal: Int = 0,
    val historyGroups: List<TravelPayPeriodHistoryGroup> = emptyList()
)

object TravelCalculator {

    private val shortDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d", Locale.US)
    private val fullDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

    fun formatPeriodRangeLabel(startDate: LocalDate, inclusiveEndDate: LocalDate): String {
        val startStr = if (startDate.year == inclusiveEndDate.year) {
            startDate.format(shortDateFormatter)
        } else {
            startDate.format(fullDateFormatter)
        }
        return "$startStr – ${inclusiveEndDate.format(fullDateFormatter)}"
    }

    fun partitionWeeksByPayPeriod(
        weeks: List<TravelWeekEntity>,
        paycheckConfig: PaycheckConfig,
        currentDate: LocalDate = LocalDate.now()
    ): TravelSchedulePartition {
        val activePeriod = PaycheckCalculator.getActiveWorkPeriod(paycheckConfig, currentDate)
        val activeLabel = formatPeriodRangeLabel(activePeriod.startDate, activePeriod.inclusiveEndDate)
        val breakdowns = weeks.map { calculateWeekBreakdown(it) }

        val activeList = mutableListOf<TravelWeekBreakdown>()
        val historyBuckets = linkedMapOf<WorkPayPeriod, MutableList<TravelWeekBreakdown>>()

        breakdowns.forEach { bd ->
            val weekDate = LocalDate.ofEpochDay(bd.week.weekStartEpochDay)
            val weekPeriod = PaycheckCalculator.getActiveWorkPeriod(paycheckConfig, weekDate)
            val hasEnded = !weekPeriod.endDate.isAfter(activePeriod.startDate)
            if (bd.week.isPaidOut || hasEnded) {
                historyBuckets.getOrPut(weekPeriod) { mutableListOf() }.add(bd)
            } else {
                activeList.add(bd)
            }
        }

        val sortedActive = activeList.sortedByDescending { it.week.weekStartEpochDay }
        val sortedHistory = historyBuckets.entries
            .sortedByDescending { it.key.startDate.toEpochDay() }
            .map { (period, items) ->
                val ordered = items.sortedBy { it.week.weekStartEpochDay }
                val pd = ordered.sumOf { it.perDiemTotal }
                val bonus = ordered.sumOf { it.weeklyBonusTotal }
                TravelPayPeriodHistoryGroup(
                    periodStartEpochDay = period.startDate.toEpochDay(),
                    periodEndEpochDay = period.endDate.toEpochDay(),
                    periodLabel = formatPeriodRangeLabel(period.startDate, period.inclusiveEndDate),
                    weekBreakdowns = ordered,
                    totalDaysOut = ordered.sumOf { it.clampedDaysOut },
                    perDiemTotal = pd,
                    bonusTotal = bonus,
                    combinedTotal = pd + bonus,
                    isAllPaidOut = ordered.all { it.week.isPaidOut }
                )
            }

        val activePerDiem = sortedActive.sumOf { it.perDiemTotal }
        val activeBonus = sortedActive.sumOf { it.weeklyBonusTotal }

        return TravelSchedulePartition(
            activePeriod = activePeriod,
            activePeriodLabel = activeLabel,
            activeWeeks = sortedActive,
            activePerDiemTotal = activePerDiem,
            activeBonusTotal = activeBonus,
            activeCombinedTotal = activePerDiem + activeBonus,
            activeDaysOutTotal = sortedActive.sumOf { it.clampedDaysOut },
            historyGroups = sortedHistory
        )
    }

    fun isVaultEligibleExpenseCategory(
        category: String,
        recordType: TravelInfoType = TravelInfoType.OTHER
    ): Boolean {
        val norm = category.trim().lowercase(Locale.US)
        if (norm.isEmpty()) return false
        val coreMatch = norm.contains("gas") ||
            norm.contains("fuel") ||
            norm.contains("airfare") ||
            norm.contains("flight") ||
            norm.contains("laundry")
        if (coreMatch) return true
        return when (recordType) {
            TravelInfoType.HOTEL -> norm.contains("hotel") || norm.contains("lodg")
            TravelInfoType.CAR_RENTAL -> norm.contains("rental") || norm.contains("car")
            else -> false
        }
    }

    fun hasReceiptAttached(
        expense: RefundableExpenseEntity,
        linkedTransaction: Transaction? = null
    ): Boolean =
        !expense.receiptImageUri.isNullOrBlank() ||
            !linkedTransaction?.receiptImageUri.isNullOrBlank() ||
            linkedTransaction?.hasItemizedReceipt == true

    fun filterReceiptedVaultExpenses(
        record: TravelInfoRecordEntity,
        expenses: List<RefundableExpenseEntity>,
        linkedTransactionsByExpenseId: Map<String, Transaction> = emptyMap()
    ): List<RefundableExpenseEntity> {
        val targetTrip = record.tripName?.trim()?.takeIf { it.isNotEmpty() }
        val targetYard = record.yardNumber?.trim()?.takeIf { it.isNotEmpty() }
        val fallbackTitle = record.title.trim().takeIf { it.isNotEmpty() }
        val recordType = TravelInfoType.fromString(record.recordType)

        return expenses.filter { expense ->
            val matchesTrip = targetTrip != null &&
                expense.tripName.trim().equals(targetTrip, ignoreCase = true)
            val matchesYard = targetYard != null &&
                !expense.yardNumber.isNullOrBlank() &&
                expense.yardNumber.trim().equals(targetYard, ignoreCase = true)
            val matchesFallbackTitle = targetTrip == null &&
                targetYard == null &&
                fallbackTitle != null &&
                expense.tripName.trim().equals(fallbackTitle, ignoreCase = true)
            val tiedToDeployment = matchesTrip || matchesYard || matchesFallbackTitle
            if (!tiedToDeployment) return@filter false
            if (!isVaultEligibleExpenseCategory(expense.category, recordType)) return@filter false
            hasReceiptAttached(expense, linkedTransactionsByExpenseId[expense.id])
        }.sortedByDescending { it.expenseDateMillis }
    }

    fun calculatePayPeriodCompensation(
        weeks: List<TravelWeekEntity>,
        config: TravelPayConfig,
        cycleStartDate: LocalDate? = null,
        cycleEndDate: LocalDate? = null,
        includePaidOut: Boolean = false
    ): PayPeriodTravelCompensation {
        if (!config.includeActiveTravelIncomeInPaycheck) {
            return PayPeriodTravelCompensation()
        }
        val cycleStartEpoch = cycleStartDate?.toEpochDay()
        val cycleEndEpoch = cycleEndDate?.toEpochDay()
        val includedWeeks = weeks.filter { week ->
            if ((!includePaidOut && week.isPaidOut) || !week.isIncludedInPaycheck) return@filter false
            when {
                cycleStartEpoch != null && cycleEndEpoch != null -> {
                    if (week.payPeriodStartEpochDay != null) {
                        week.payPeriodStartEpochDay == cycleStartEpoch ||
                            (week.weekStartEpochDay in cycleStartEpoch until cycleEndEpoch)
                    } else {
                        week.weekStartEpochDay in cycleStartEpoch until cycleEndEpoch
                    }
                }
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
        val safePerDiem = maxOf(0.0, week.perDiemDailyRate)
        val perDiemTotal = days * safePerDiem
        val perDiemMax = 7 * safePerDiem
        val bonusRate = maxOf(0.0, week.weeklyBonusRate)
        val targetDays = maxOf(1, week.targetDaysForFullBonus)

        val formulaBonus = when (TravelBonusMode.fromString(week.bonusMode)) {
            TravelBonusMode.PER_DAY_OUT -> days * bonusRate
            TravelBonusMode.WEEKLY_PRORATED -> (bonusRate * days) / targetDays.toDouble()
            TravelBonusMode.FLAT_WHEN_OUT -> if (days > 0) bonusRate else 0.0
        }
        val weeklyBonusTotal = week.bonusOverrideAmount?.let { maxOf(0.0, it) } ?: formulaBonus
        val weeklyBonusMax = when (TravelBonusMode.fromString(week.bonusMode)) {
            TravelBonusMode.PER_DAY_OUT -> maxOf(weeklyBonusTotal, targetDays * bonusRate)
            TravelBonusMode.WEEKLY_PRORATED -> maxOf(weeklyBonusTotal, bonusRate)
            TravelBonusMode.FLAT_WHEN_OUT -> maxOf(weeklyBonusTotal, bonusRate)
        }

        return TravelWeekBreakdown(
            week = week,
            clampedDaysOut = days,
            perDiemTotal = perDiemTotal,
            weeklyBonusTotal = weeklyBonusTotal,
            totalExtraIncome = perDiemTotal + weeklyBonusTotal,
            perDiemMaxForWeek = perDiemMax,
            weeklyBonusMaxForWeek = weeklyBonusMax
        )
    }

    fun summarize(
        weeks: List<TravelWeekEntity>,
        expenses: List<RefundableExpenseEntity>,
        paycheckConfig: PaycheckConfig? = null,
        currentDate: LocalDate = LocalDate.now()
    ): TravelDashboardSummary {
        val activePeriod = paycheckConfig?.let { PaycheckCalculator.getActiveWorkPeriod(it, currentDate) }
        val activeWeeks = weeks.filter { week ->
            if (week.isPaidOut) return@filter false
            if (activePeriod == null) return@filter true
            val weekPeriod = PaycheckCalculator.getActiveWorkPeriod(paycheckConfig, LocalDate.ofEpochDay(week.weekStartEpochDay))
            weekPeriod.endDate.isAfter(activePeriod.startDate)
        }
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
