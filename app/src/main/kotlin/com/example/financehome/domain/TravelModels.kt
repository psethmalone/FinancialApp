/**
 * PLAIN-ENGLISH OVERVIEW:
 * This file defines the models and math engine for "Work Travel & Per Diem"—calculating daily
 * travel per diem ($/day on the road), weekly travel bonuses (regular vs. CAT Support),
 * work-period history buckets, and matching receipted travel expenses (gas, hotel, rental car,
 * flights) to deployment records in the Travel Vault.
 *
 * WHY IT LIVES SEPARATELY FROM UI SCREENS ("MATH ENGINE"):
 * Separating travel pay rules from the Work Travel UI screen ensures that `PaycheckCalculator`,
 * `WageCalculator`, and the Home `WORK_TRAVEL` card all compute the exact same per diem and
 * bonus totals without duplicating logic.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Calls `PaycheckCalculator.getActiveWorkPeriod(...)` to partition travel weeks into the active
 *   pay period vs. past pay-period history groups.
 * - Called by `PaycheckCalculator.calculateMonthlyIncomeBreakdown` (`calculatePayPeriodCompensation`)
 *   to add travel per diem and weekly bonuses onto each paycheck cycle.
 * - Called by `WageCalculator.partitionPunchesByPayPeriod` (`formatPeriodRangeLabel`) for uniform labels.
 *
 * SAFE VS. UNSAFE TO EDIT:
 * - SAFE: Changing starter defaults in [TravelPayConfig] (such as `dailyPerDiemRate = 45.0` or
 *   `catSupportWeeklyBonus = 250.0`), or adding travel expense keywords in `isVaultEligibleExpenseCategory`.
 * - LEAVE ALONE: `RefundableStatus` constant strings (`"PENDING"`, `"SUBMITTED"`, `"REIMBURSED"`)
 *   and enum names, because saved Room database rows store those exact strings.
 */
package com.example.financehome.domain

import com.example.financehome.data.model.RefundableExpenseEntity
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TravelInfoRecordEntity
import com.example.financehome.data.model.TravelWeekEntity
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * How weekly travel bonuses are earned based on the number of days spent on the road:
 * - `PER_DAY_OUT`: Multiply `daysOut * bonusRate` directly.
 * - `WEEKLY_PRORATED`: Earn `(daysOut / targetDaysForFullBonus)` fraction of the weekly bonus.
 * - `FLAT_WHEN_OUT`: Earn the full weekly bonus as long as `daysOut > 0`.
 */
enum class TravelBonusMode(val label: String, val shortLabel: String) {
    PER_DAY_OUT("Rate per day out", "$/day out"),
    WEEKLY_PRORATED("Weekly bonus prorated by days out", "Weekly prorated"),
    FLAT_WHEN_OUT("Flat weekly bonus when traveling", "Flat weekly");

    companion object {
        /** Safely parses a saved string name back into a [TravelBonusMode], defaulting to `PER_DAY_OUT`. */
        fun fromString(raw: String?): TravelBonusMode =
            entries.firstOrNull { it.name == raw } ?: PER_DAY_OUT
    }
}

/**
 * Category tags for confirmation numbers and loyalty codes stored in the Travel Info Vault.
 */
enum class TravelInfoType(val label: String) {
    FLIGHT("Flight"),
    HOTEL("Hotel"),
    CAR_RENTAL("Rental Car"),
    LOYALTY_ID("ID / KTN / Loyalty"),
    OTHER("Other Travel Info");

    companion object {
        /** Safely parses a saved string name back into a [TravelInfoType], defaulting to `OTHER`. */
        fun fromString(raw: String?): TravelInfoType =
            entries.firstOrNull { it.name == raw } ?: OTHER
    }
}

/**
 * String status constants stored in Room database rows for reimbursable work expenses.
 */
object RefundableStatus {
    const val NONE = "NONE"
    const val PENDING = "PENDING"
    const val SUBMITTED = "SUBMITTED"
    const val REIMBURSED = "REIMBURSED"
    const val OUTSTANDING = "OUTSTANDING"

    /** Returns `true` if the user is still waiting to be paid back (`PENDING` or `SUBMITTED`). */
    fun isOutstanding(status: String): Boolean = status == PENDING || status == SUBMITTED

    /** Converts a raw status string into a clean UI badge label. */
    fun displayLabel(status: String): String = when (status) {
        PENDING -> "Pending Reimbursement"
        SUBMITTED -> "Submitted"
        REIMBURSED -> "Reimbursed"
        else -> "Not Reimbursable"
    }
}

/**
 * User's default Work Travel compensation settings.
 *
 * @property dailyPerDiemRate Daily meal/travel allowance per day on the road.
 * @property weeklyBonusRate Standard Business Support weekly bonus rate.
 * @property bonusMode How weekly bonuses scale with days out ([TravelBonusMode]).
 * @property targetDaysForFullBonus Denominator for prorated bonuses (typically 7 days).
 * @property includeActiveTravelIncomeInPaycheck If `true`, active travel pay adds to projected paycheck income.
 * @property catSupportWeeklyBonus Higher weekly bonus rate used when a week is marked CAT Support.
 */
data class TravelPayConfig(
    val dailyPerDiemRate: Double = 45.0,
    val weeklyBonusRate: Double = 100.0,
    val bonusMode: TravelBonusMode = TravelBonusMode.WEEKLY_PRORATED,
    val targetDaysForFullBonus: Int = 7,
    val includeActiveTravelIncomeInPaycheck: Boolean = true,
    val catSupportWeeklyBonus: Double = 250.0
) {
    /** Alias for [weeklyBonusRate] representing non-CAT Business Support bonus pay. */
    val businessSupportWeeklyBonus: Double
        get() = weeklyBonusRate

    /** Picks the right weekly bonus rate depending on whether the week is CAT Support. */
    fun bonusRateFor(isCatSupport: Boolean): Double =
        if (isCatSupport) catSupportWeeklyBonus else weeklyBonusRate
}

/**
 * Computed per diem and weekly bonus breakdown for a single [TravelWeekEntity].
 */
data class TravelWeekBreakdown(
    val week: TravelWeekEntity,
    val clampedDaysOut: Int,
    val perDiemTotal: Double,
    val weeklyBonusTotal: Double,
    val totalExtraIncome: Double,
    val perDiemMaxForWeek: Double = 7 * maxOf(0.0, week.perDiemDailyRate),
    val weeklyBonusMaxForWeek: Double = maxOf(0.0, week.weeklyBonusRate)
)

/**
 * High-level summary of active (unpaid) travel weeks and reimbursement totals for the Dashboard.
 */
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

/**
 * Travel per diem + bonus totals matched to a specific paycheck cycle.
 */
data class PayPeriodTravelCompensation(
    val perDiemTotal: Double = 0.0,
    val bonusTotal: Double = 0.0,
    val totalExtraIncome: Double = perDiemTotal + bonusTotal,
    val activeDaysOut: Int = 0,
    val matchedWeeksCount: Int = 0
) {
    /** Estimated tax/deduction withheld on the taxable Weekly Travel Bonus only (Per Diem is 0% tax-free). */
    fun estimatedBonusDeductions(deductionPercent: Double): Double {
        val fraction = (deductionPercent / 100.0).coerceIn(0.0, 1.0)
        return maxOf(0.0, bonusTotal) * fraction
    }

    /** After-tax Weekly Travel Bonus after applying [deductionPercent]. */
    fun netBonusTotal(deductionPercent: Double): Double {
        return maxOf(0.0, bonusTotal - estimatedBonusDeductions(deductionPercent))
    }

    /** Expected net take-home travel deposit: 100% tax-free Per Diem + after-tax Travel Bonus. */
    fun netTakeHomeExtra(deductionPercent: Double): Double {
        return maxOf(0.0, perDiemTotal) + netBonusTotal(deductionPercent)
    }
}

/**
 * One collapsible past pay-period group in Work Travel History.
 */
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

/**
 * Complete split of travel weeks into the current active pay period vs. past pay-period history.
 */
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

/**
 * Pure calculator for travel per diem, bonuses, pay-period partitioning, and receipted vault expenses.
 */
object TravelCalculator {

    private val shortDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d", Locale.US)
    private val fullDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

    /**
     * Formats an inclusive date span nicely—omitting the duplicate year if both dates share the same year
     * (e.g., `"May 1 – May 14, 2026"`).
     */
    fun formatPeriodRangeLabel(startDate: LocalDate, inclusiveEndDate: LocalDate): String {
        val startStr = if (startDate.year == inclusiveEndDate.year) {
            startDate.format(shortDateFormatter)
        } else {
            startDate.format(fullDateFormatter)
        }
        return "$startStr – ${inclusiveEndDate.format(fullDateFormatter)}"
    }

    /**
     * Splits all logged [weeks] into:
     * - `activeWeeks`: weeks in the current/future work pay period that haven't been marked paid out yet
     * - `historyGroups`: weeks that are already paid out OR belong to an ended work pay period
     *
     * Calls [PaycheckCalculator.getActiveWorkPeriod] so travel weeks align to the user's real pay
     * periods, [calculateWeekBreakdown] for per diem/bonus math, and [formatPeriodRangeLabel] for headers.
     */
    fun partitionWeeksByPayPeriod(
        weeks: List<TravelWeekEntity>,
        paycheckConfig: PaycheckConfig,
        currentDate: LocalDate = LocalDate.now()
    ): TravelSchedulePartition {
        val activePeriod = PaycheckCalculator.getActiveWorkPeriod(paycheckConfig, currentDate)
        val activeLabel = formatPeriodRangeLabel(activePeriod.startDate, activePeriod.inclusiveEndDate)
        val breakdowns = weeks.map { calculateWeekBreakdown(it, currentDate) }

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

    /**
     * Checks if a reimbursable expense [category] belongs in a Travel Vault deployment card
     * (always allows Gas/Fuel, Airfare/Flight, Laundry; also allows Hotel for hotel records
     * and Rental Car for car-rental records).
     */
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

    /**
     * Returns `true` if a receipt photo or itemized receipt is attached either directly on the
     * [expense] or on its [linkedTransaction].
     */
    fun hasReceiptAttached(
        expense: RefundableExpenseEntity,
        linkedTransaction: Transaction? = null
    ): Boolean =
        !expense.receiptImageUri.isNullOrBlank() ||
            !linkedTransaction?.receiptImageUri.isNullOrBlank() ||
            linkedTransaction?.hasItemizedReceipt == true

    /**
     * Finds receipted reimbursable [expenses] that belong to a Travel Vault [record] (matching by
     * trip name, yard number, or fallback title, plus calling [isVaultEligibleExpenseCategory] and
     * [hasReceiptAttached]).
     */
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

    /**
     * Calculates total travel per diem and weekly bonus pay belonging to a pay window
     * `[cycleStartDate, cycleEndDate)`. Calls [calculateWeekBreakdown] on every matching week.
     *
     * Used by `PaycheckCalculator.calculateMonthlyIncomeBreakdown` twice per pay cycle:
     * once with `includePaidOut = true` (total earned for the cycle) and once with
     * `includePaidOut = false` (remaining unpaid travel pay still expected).
     */
    fun calculatePayPeriodCompensation(
        weeks: List<TravelWeekEntity>,
        config: TravelPayConfig,
        cycleStartDate: LocalDate? = null,
        cycleEndDate: LocalDate? = null,
        includePaidOut: Boolean = false,
        currentDate: LocalDate = LocalDate.now()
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

        val breakdowns = includedWeeks.map { calculateWeekBreakdown(it, currentDate) }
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

    /**
     * Resolves the effective `0..7` days-out count for [week] on [currentDate].
     * When `autoIncrementDays` is `true` (for active unpaid trips with a `tripStartEpochDay`),
     * day count starts at `1` on the start date and increases by `+1` each calendar day up to `7`,
     * automatically growing both daily per diem and weekly bonus together.
     */
    fun resolveEffectiveDaysOut(
        week: TravelWeekEntity,
        currentDate: LocalDate = LocalDate.now()
    ): Int {
        if (!week.autoIncrementDays || week.isPaidOut || week.tripStartEpochDay == null) {
            return week.daysOut.coerceIn(0, 7)
        }
        val todayEpoch = currentDate.toEpochDay()
        val startEpoch = week.tripStartEpochDay
        if (todayEpoch < startEpoch) return 0
        return ((todayEpoch - startEpoch) + 1L).coerceIn(1L, 7L).toInt()
    }

    /**
     * Calculates per diem (`clampedDaysOut * perDiemDailyRate`) and weekly bonus for a single [week],
     * respecting auto-incremented days out and manual `bonusOverrideAmount` edits.
     */
    fun calculateWeekBreakdown(
        week: TravelWeekEntity,
        currentDate: LocalDate = LocalDate.now()
    ): TravelWeekBreakdown {
        // Resolve effective days out (auto-counting +1/day when enabled, else stored daysOut clamped 0..7).
        val days = resolveEffectiveDaysOut(week, currentDate)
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
        // Use the user's manual bonus override if set; otherwise use the formula result.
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

    /**
     * Builds the high-level [TravelDashboardSummary] for the Home tile by summing active (unpaid)
     * travel weeks (using [PaycheckCalculator.getActiveWorkPeriod] and [calculateWeekBreakdown])
     * and tallying pending, submitted, and reimbursed expenses.
     */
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
        val activeBreakdowns = activeWeeks.map { calculateWeekBreakdown(it, currentDate) }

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
