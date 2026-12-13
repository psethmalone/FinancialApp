/**
 * PLAIN-ENGLISH OVERVIEW:
 * This file turns your hourly wage, overtime rules, holiday/sick pay, and time-clock shifts into
 * estimated gross pay and after-tax take-home pay—and organizes your past clocked shifts into
 * neat pay-period history buckets.
 *
 * WHY IT LIVES SEPARATELY FROM UI SCREENS ("MATH ENGINE"):
 * Keeping payroll and overtime math here instead of inside the Time Clock or Paycheck UI screens
 * ensures your Dashboard, Paycheck Planner, and Monthly Income Breakdown always agree to the penny.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Calls `PaycheckCalculator.calculateWeeklyGrossPay(...)` so regular/overtime/holiday/sick pay
 *   uses one central formula.
 * - Calls `PaycheckCalculator.getActiveWorkPeriod(...)` so shifts land in the right Week 1 or Week 2.
 * - Calls `TravelCalculator.formatPeriodRangeLabel(...)` to format date headers for past shift groups.
 * - Produces `WageEstimate` and `WorkPeriodShiftHistoryGroup` objects (defined in `WageModels.kt`)
 *   used by `DashboardViewModel`, `TimeClockViewModel`, and `PaycheckCalculator.calculateMonthlyIncomeBreakdown`.
 *
 * SAFE VS. UNSAFE TO EDIT:
 * - SAFE: Nothing normally needs changing here—edit rates/hours via `WageConfig` or the app Settings.
 * - LEAVE ALONE: Rounding math (`* 100.0 / 100.0`), `3_600_000.0` (milliseconds in 1 hour), and
 *   method signatures.
 */
package com.example.financehome.domain

import com.example.financehome.data.model.TimePunchEntity
import java.time.LocalDate
import kotlin.math.roundToLong

/**
 * Pure payroll calculator converting [WageConfig] and [TimePunchEntity] shifts into pay estimates.
 */
object WageCalculator {

    /**
     * Estimates gross pay, tax/benefit deductions, and net take-home pay for the active pay period
     * defined by [config] and [frequency].
     *
     * Calls [PaycheckCalculator.calculateWeeklyGrossPay] separately for Week 1 and Week 2 so
     * overtime (hours > `standardWeeklyHours`) is calculated per calendar week, just like real payroll.
     */
    fun calculateEstimate(
        config: WageConfig,
        frequency: PayFrequency = PayFrequency.BI_WEEKLY
    ): WageEstimate {
        val holidayRate = config.effectiveHolidayRate
        // Compute Week 1 wages using the central weekly gross formula.
        // Sick/Vacation hours pay at regular hourlyWage without inflating the weekly OT threshold.
        val week1 = PaycheckCalculator.calculateWeeklyGrossPay(
            workedHours = config.week1Hours,
            hourlyRate = config.hourlyWage,
            overtimeMultiplier = config.overtimeMultiplier,
            holidayHours = config.week1HolidayHours,
            holidayPayRate = holidayRate,
            holidayBonusAmount = config.week1HolidayBonusAmount,
            overtimeThresholdHours = config.standardWeeklyHours,
            sickHours = config.week1SickHours,
            sickPayRate = config.hourlyWage
        )
        // Weekly pay schedules only have Week 1; Bi-weekly/others also compute Week 2.
        val week2 = if (frequency == PayFrequency.WEEKLY) {
            WeeklyGrossBreakdown()
        } else {
            PaycheckCalculator.calculateWeeklyGrossPay(
                workedHours = config.week2Hours,
                hourlyRate = config.hourlyWage,
                overtimeMultiplier = config.overtimeMultiplier,
                holidayHours = config.week2HolidayHours,
                holidayPayRate = holidayRate,
                holidayBonusAmount = config.week2HolidayBonusAmount,
                overtimeThresholdHours = config.standardWeeklyHours,
                sickHours = config.week2SickHours,
                sickPayRate = config.hourlyWage
            )
        }

        val totalRegular = week1.regularHours + week2.regularHours
        val totalOvertime = week1.overtimeHours + week2.overtimeHours
        val totalHolidayHours = week1.holidayHours + week2.holidayHours
        val totalSickHours = week1.sickHours + week2.sickHours
        val totalWorkedHours = if (frequency == PayFrequency.WEEKLY) {
            maxOf(0.0, config.week1Hours)
        } else {
            maxOf(0.0, config.week1Hours) + maxOf(0.0, config.week2Hours)
        }
        val totalHours = totalWorkedHours + totalHolidayHours + totalSickHours

        val regularPay = week1.regularPay + week2.regularPay
        val overtimePay = week1.overtimePay + week2.overtimePay
        val holidayPay = week1.totalHolidayPay + week2.totalHolidayPay
        val sickPay = week1.totalSickPay + week2.totalSickPay
        val grossPay = week1.totalGrossPay + week2.totalGrossPay

        // Apply the user's estimated tax/deduction percentage (clamped between 0% and 100%).
        val deductionFraction = (config.estimatedDeductionPercent / 100.0).coerceIn(0.0, 1.0)
        val estimatedDeductions = grossPay * deductionFraction
        val estimatedNetPay = maxOf(0.0, grossPay - estimatedDeductions)

        // If the user verified their exact deposited paycheck amount, use that real number instead of the estimate.
        val effectiveTakeHome = if (config.isPaycheckVerified && config.verifiedNetPay != null && config.verifiedNetPay > 0.0) {
            config.verifiedNetPay
        } else {
            estimatedNetPay
        }

        return WageEstimate(
            totalHours = totalHours,
            regularHours = totalRegular,
            overtimeHours = totalOvertime,
            grossPay = grossPay,
            estimatedDeductions = estimatedDeductions,
            estimatedNetPay = estimatedNetPay,
            isVerified = config.isPaycheckVerified,
            verifiedNetPay = config.verifiedNetPay,
            effectiveTakeHomePay = effectiveTakeHome,
            regularPay = regularPay,
            overtimePay = overtimePay,
            holidayHours = totalHolidayHours,
            holidayPayRate = holidayRate,
            holidayPay = holidayPay,
            week1Breakdown = week1,
            week2Breakdown = week2,
            sickHours = totalSickHours,
            sickPay = sickPay
        )
    }

    /**
     * Calculates the baseline/standard paycheck take-home pay based on standard regular hours
     * (e.g. 40 hrs/wk, 80 hrs bi-weekly), completely free of temporary overtime and holiday extras.
     *
     * WHY THIS EXISTS:
     * Future paychecks shouldn't assume you'll work overtime every single week! `PaycheckCalculator`
     * uses this steady baseline for future pay periods and for equalized annual reserve targets.
     */
    fun calculateBaselineEstimate(
        config: WageConfig,
        frequency: PayFrequency = PayFrequency.BI_WEEKLY
    ): WageEstimate {
        val stdWeekly = maxOf(0.0, config.standardWeeklyHours)
        // Convert weekly standard hours into standard hours per paycheck for each pay schedule.
        val baselineHours = when (frequency) {
            PayFrequency.WEEKLY -> stdWeekly
            PayFrequency.BI_WEEKLY -> stdWeekly * 2.0
            PayFrequency.SEMI_MONTHLY -> (stdWeekly * 52.0) / 24.0
            PayFrequency.MONTHLY -> (stdWeekly * 52.0) / 12.0
        }

        val grossPay = baselineHours * config.hourlyWage
        val deductionFraction = (config.estimatedDeductionPercent / 100.0).coerceIn(0.0, 1.0)
        val estimatedDeductions = grossPay * deductionFraction
        val estimatedNetPay = maxOf(0.0, grossPay - estimatedDeductions)

        return WageEstimate(
            totalHours = baselineHours,
            regularHours = baselineHours,
            overtimeHours = 0.0,
            grossPay = grossPay,
            estimatedDeductions = estimatedDeductions,
            estimatedNetPay = estimatedNetPay,
            isVerified = false,
            verifiedNetPay = null,
            effectiveTakeHomePay = estimatedNetPay,
            regularPay = grossPay
        )
    }

    /**
     * Returns up to [count] past (ended) work pay periods immediately preceding the active work
     * pay period containing [currentDate], ordered newest first.
     *
     * Calls [PaycheckCalculator.getActiveWorkPeriod] repeatedly, stepping 1 day before each period's
     * start date to walk backward through prior pay periods cleanly.
     */
    fun previousWorkPeriods(
        config: PaycheckConfig,
        currentDate: LocalDate = LocalDate.now(),
        count: Int = 12
    ): List<WorkPayPeriod> {
        val activePeriod = PaycheckCalculator.getActiveWorkPeriod(config, currentDate)
        val result = mutableListOf<WorkPayPeriod>()
        var probeDate = activePeriod.startDate.minusDays(1)
        var guard = 0
        while (result.size < count && guard < count * 2) {
            val prev = PaycheckCalculator.getActiveWorkPeriod(config, probeDate)
            if (prev.endDate.isAfter(activePeriod.startDate)) break
            if (result.none { it.startDate == prev.startDate && it.endDate == prev.endDate }) {
                result.add(prev)
            }
            probeDate = prev.startDate.minusDays(1)
            guard++
        }
        return result
    }

    /**
     * Intermediate summary bundle returned by [summarizePeriodPunches] containing Week 1 / Week 2
     * hours, gross pay, holiday totals, and sick pay totals for one work period.
     */
    data class PeriodPunchesGrossSummary(
        val week1Hours: Double,
        val week2Hours: Double,
        val totalHours: Double,
        val week1Gross: WeeklyGrossBreakdown,
        val week2Gross: WeeklyGrossBreakdown?,
        val totalGrossPay: Double,
        val totalHolidayHours: Double,
        val totalHolidayPay: Double,
        val totalSickHours: Double,
        val totalSickPay: Double,
        val week1HolidayHours: Double,
        val week1HolidayBonusAmount: Double,
        val week1SickHours: Double,
        val week1SickPayAmount: Double,
        val week2HolidayHours: Double,
        val week2HolidayBonusAmount: Double,
        val week2SickHours: Double,
        val week2SickPayAmount: Double
    )

    /**
     * Aggregates hours, holiday pay, and sick pay from [periodPunches] within [period]
     * using the employer's overtime thresholds and premium rates from [wageConfig].
     *
     * Calls [PaycheckCalculator.calculateWeeklyGrossPay] for Week 1 (and Week 2 if not weekly)
     * so punched time-clock shifts follow the exact same payroll rules as manual hours.
     */
    fun summarizePeriodPunches(
        period: WorkPayPeriod,
        periodPunches: List<TimePunchEntity>,
        wageConfig: WageConfig,
        isWeekly: Boolean,
        computeNetWorkedMillis: (TimePunchEntity) -> Long = { it.netWorkedMillis }
    ): PeriodPunchesGrossSummary {
        val w1Start = period.week1Start.toEpochDay()
        val w1End = period.week1End.toEpochDay()
        val w2Start = period.week2Start?.toEpochDay() ?: w1End
        val w2End = period.week2End?.toEpochDay() ?: w1End

        // Collect all punches whose shift date falls inside Week 1 [w1Start, w1End).
        val w1Punches = periodPunches.filter { it.shiftDateEpochDay in w1Start until w1End }
        val w1Millis = w1Punches.sumOf { maxOf(0L, computeNetWorkedMillis(it)) }
        val w1HolidayHours = (w1Punches.sumOf { maxOf(0.0, it.holidayHours) } * 100.0).roundToLong() / 100.0
        val w1HolidayBonus = w1Punches.sumOf { maxOf(0.0, it.holidayPayAmount) }
        val w1SickHours = (w1Punches.sumOf { maxOf(0.0, it.sickHours) } * 100.0).roundToLong() / 100.0
        val w1SickBonus = w1Punches.sumOf { maxOf(0.0, it.sickPayAmount) }

        // Collect all punches whose shift date falls inside Week 2 [w2Start, w2End), if applicable.
        val w2Punches = if (!isWeekly && w2End > w2Start) {
            periodPunches.filter { it.shiftDateEpochDay in w2Start until w2End }
        } else {
            emptyList()
        }
        val w2Millis = w2Punches.sumOf { maxOf(0L, computeNetWorkedMillis(it)) }
        val w2HolidayHours = (w2Punches.sumOf { maxOf(0.0, it.holidayHours) } * 100.0).roundToLong() / 100.0
        val w2HolidayBonus = w2Punches.sumOf { maxOf(0.0, it.holidayPayAmount) }
        val w2SickHours = (w2Punches.sumOf { maxOf(0.0, it.sickHours) } * 100.0).roundToLong() / 100.0
        val w2SickBonus = w2Punches.sumOf { maxOf(0.0, it.sickPayAmount) }

        // Convert milliseconds to decimal hours rounded to 2 decimal places (3,600,000 ms = 1 hour).
        val w1Hrs = (w1Millis / 3_600_000.0 * 100.0).roundToLong() / 100.0
        val w2Hrs = (w2Millis / 3_600_000.0 * 100.0).roundToLong() / 100.0
        val totalHrs = ((w1Hrs + w2Hrs) * 100.0).roundToLong() / 100.0

        val holidayRate = wageConfig.effectiveHolidayRate
        val w1Gross = PaycheckCalculator.calculateWeeklyGrossPay(
            workedHours = w1Hrs,
            hourlyRate = wageConfig.hourlyWage,
            overtimeMultiplier = wageConfig.overtimeMultiplier,
            holidayHours = w1HolidayHours,
            holidayPayRate = holidayRate,
            holidayBonusAmount = w1HolidayBonus,
            overtimeThresholdHours = wageConfig.standardWeeklyHours,
            sickHours = w1SickHours,
            sickPayRate = wageConfig.hourlyWage,
            sickBonusAmount = w1SickBonus
        )
        val w2Gross = if (isWeekly) {
            null
        } else {
            PaycheckCalculator.calculateWeeklyGrossPay(
                workedHours = w2Hrs,
                hourlyRate = wageConfig.hourlyWage,
                overtimeMultiplier = wageConfig.overtimeMultiplier,
                holidayHours = w2HolidayHours,
                holidayPayRate = holidayRate,
                holidayBonusAmount = w2HolidayBonus,
                overtimeThresholdHours = wageConfig.standardWeeklyHours,
                sickHours = w2SickHours,
                sickPayRate = wageConfig.hourlyWage,
                sickBonusAmount = w2SickBonus
            )
        }

        return PeriodPunchesGrossSummary(
            week1Hours = w1Hrs,
            week2Hours = w2Hrs,
            totalHours = totalHrs,
            week1Gross = w1Gross,
            week2Gross = w2Gross,
            totalGrossPay = w1Gross.totalGrossPay + (w2Gross?.totalGrossPay ?: 0.0),
            totalHolidayHours = ((w1HolidayHours + w2HolidayHours) * 100.0).roundToLong() / 100.0,
            totalHolidayPay = w1Gross.totalHolidayPay + (w2Gross?.totalHolidayPay ?: 0.0),
            totalSickHours = ((w1SickHours + w2SickHours) * 100.0).roundToLong() / 100.0,
            totalSickPay = w1Gross.totalSickPay + (w2Gross?.totalSickPay ?: 0.0),
            week1HolidayHours = w1HolidayHours,
            week1HolidayBonusAmount = w1HolidayBonus,
            week1SickHours = w1SickHours,
            week1SickPayAmount = w1SickBonus,
            week2HolidayHours = w2HolidayHours,
            week2HolidayBonusAmount = w2HolidayBonus,
            week2SickHours = w2SickHours,
            week2SickPayAmount = w2SickBonus
        )
    }

    /**
     * Projects net paycheck take-home pay for [period] directly from [allPunches] inside that
     * period's `[startDate, endDate)` window.
     *
     * Rules:
     * - Assumes `wageConfig.standardWeeklyHours` (typically 40.0 hrs/wk) per week whenever
     *   punched hours in that week are `<= standardWeeklyHours`.
     * - Increases above `standardWeeklyHours` ONLY when the punch clock hours for that specific
     *   week exceed `standardWeeklyHours`.
     * - Pulls holiday/sick extras strictly from punches in [period] (never stale prior-period
     *   `SharedPreferences` fields) and ignores expired `verifiedNetPay` values from older checks.
     */
    fun calculateProjectedPeriodEstimate(
        period: WorkPayPeriod,
        allPunches: List<TimePunchEntity>,
        wageConfig: WageConfig,
        frequency: PayFrequency = PayFrequency.BI_WEEKLY,
        allowVerifiedPay: Boolean = false,
        allowManualHolidayOverrides: Boolean = false,
        computeNetWorkedMillis: (TimePunchEntity) -> Long = { it.netWorkedMillis }
    ): WageEstimate {
        val isWeekly = frequency == PayFrequency.WEEKLY
        val startEpoch = period.startDate.toEpochDay()
        val endEpoch = period.endDate.toEpochDay()
        val periodPunches = allPunches.filter { it.shiftDateEpochDay in startEpoch until endEpoch }
        val summary = summarizePeriodPunches(
            period = period,
            periodPunches = periodPunches,
            wageConfig = wageConfig,
            isWeekly = isWeekly,
            computeNetWorkedMillis = computeNetWorkedMillis
        )
        val stdWeekly = maxOf(0.0, wageConfig.standardWeeklyHours)
        val effectiveW1 = maxOf(stdWeekly, summary.week1Hours)
        val effectiveW2 = if (isWeekly) 0.0 else maxOf(stdWeekly, summary.week2Hours)
        val holidayRate = wageConfig.effectiveHolidayRate
        val w1HolidayHours = if (summary.week1HolidayHours > 0.0) summary.week1HolidayHours else if (allowManualHolidayOverrides) wageConfig.week1HolidayHours else 0.0
        val w1HolidayBonus = if (summary.week1HolidayBonusAmount > 0.0) summary.week1HolidayBonusAmount else if (allowManualHolidayOverrides) wageConfig.week1HolidayBonusAmount else 0.0
        val w1SickHours = if (summary.week1SickHours > 0.0) summary.week1SickHours else if (allowManualHolidayOverrides) wageConfig.week1SickHours else 0.0
        val w2HolidayHours = if (summary.week2HolidayHours > 0.0) summary.week2HolidayHours else if (allowManualHolidayOverrides) wageConfig.week2HolidayHours else 0.0
        val w2HolidayBonus = if (summary.week2HolidayBonusAmount > 0.0) summary.week2HolidayBonusAmount else if (allowManualHolidayOverrides) wageConfig.week2HolidayBonusAmount else 0.0
        val w2SickHours = if (summary.week2SickHours > 0.0) summary.week2SickHours else if (allowManualHolidayOverrides) wageConfig.week2SickHours else 0.0

        val w1Gross = PaycheckCalculator.calculateWeeklyGrossPay(
            workedHours = effectiveW1,
            hourlyRate = wageConfig.hourlyWage,
            overtimeMultiplier = wageConfig.overtimeMultiplier,
            holidayHours = w1HolidayHours,
            holidayPayRate = holidayRate,
            holidayBonusAmount = w1HolidayBonus,
            overtimeThresholdHours = stdWeekly,
            sickHours = w1SickHours,
            sickPayRate = wageConfig.hourlyWage,
            sickBonusAmount = summary.week1SickPayAmount
        )
        val w2Gross = if (isWeekly) {
            WeeklyGrossBreakdown()
        } else {
            PaycheckCalculator.calculateWeeklyGrossPay(
                workedHours = effectiveW2,
                hourlyRate = wageConfig.hourlyWage,
                overtimeMultiplier = wageConfig.overtimeMultiplier,
                holidayHours = w2HolidayHours,
                holidayPayRate = holidayRate,
                holidayBonusAmount = w2HolidayBonus,
                overtimeThresholdHours = stdWeekly,
                sickHours = w2SickHours,
                sickPayRate = wageConfig.hourlyWage,
                sickBonusAmount = summary.week2SickPayAmount
            )
        }

        val regularHours = w1Gross.regularHours + w2Gross.regularHours
        val overtimeHours = w1Gross.overtimeHours + w2Gross.overtimeHours
        val holidayHours = w1Gross.holidayHours + w2Gross.holidayHours
        val sickHours = w1Gross.sickHours + w2Gross.sickHours
        val sickPay = w1Gross.totalSickPay + w2Gross.totalSickPay
        val totalHours = effectiveW1 + effectiveW2 + holidayHours + sickHours
        val grossPay = w1Gross.totalGrossPay + w2Gross.totalGrossPay
        val deductionFraction = (wageConfig.estimatedDeductionPercent / 100.0).coerceIn(0.0, 1.0)
        val estimatedDeductions = grossPay * deductionFraction
        val estimatedNetPay = maxOf(0.0, grossPay - estimatedDeductions)

        // Only honor verifiedNetPay when caller explicitly allows it and verification date falls within/after this period start.
        val isVerifiedForPeriod = allowVerifiedPay &&
            wageConfig.isPaycheckVerified &&
            wageConfig.verifiedNetPay != null &&
            wageConfig.verifiedNetPay > 0.0 &&
            wageConfig.lastVerifiedEpochDay != null &&
            wageConfig.lastVerifiedEpochDay >= startEpoch
        val effectiveTakeHome = if (isVerifiedForPeriod) {
            wageConfig.verifiedNetPay!!
        } else {
            estimatedNetPay
        }

        return WageEstimate(
            totalHours = totalHours,
            regularHours = regularHours,
            overtimeHours = overtimeHours,
            grossPay = grossPay,
            estimatedDeductions = estimatedDeductions,
            estimatedNetPay = estimatedNetPay,
            isVerified = isVerifiedForPeriod,
            verifiedNetPay = if (isVerifiedForPeriod) wageConfig.verifiedNetPay else null,
            effectiveTakeHomePay = effectiveTakeHome,
            regularPay = w1Gross.regularPay + w2Gross.regularPay,
            overtimePay = w1Gross.overtimePay + w2Gross.overtimePay,
            holidayHours = holidayHours,
            holidayPayRate = holidayRate,
            holidayPay = w1Gross.totalHolidayPay + w2Gross.totalHolidayPay,
            week1Breakdown = w1Gross,
            week2Breakdown = w2Gross,
            sickHours = sickHours,
            sickPay = sickPay
        )
    }

    /**
     * Groups time punches that belong to ended work pay periods into collapsible history buckets,
     * computing Week 1 / Week 2 hours and estimated gross pay for each period.
     *
     * Calls [PaycheckCalculator.getActiveWorkPeriod] to assign each punch to its exact period,
     * [summarizePeriodPunches] to total its wages, and [TravelCalculator.formatPeriodRangeLabel]
     * for clean date-range headers.
     */
    fun partitionPunchesByPayPeriod(
        punches: List<TimePunchEntity>,
        paycheckConfig: PaycheckConfig,
        wageConfig: WageConfig,
        currentDate: LocalDate = LocalDate.now(),
        computeNetWorkedMillis: (TimePunchEntity) -> Long = { it.netWorkedMillis }
    ): List<WorkPeriodShiftHistoryGroup> {
        val activePeriod = PaycheckCalculator.getActiveWorkPeriod(paycheckConfig, currentDate)
        val buckets = linkedMapOf<WorkPayPeriod, MutableList<TimePunchEntity>>()

        // Put every punch from ENDED periods (before the active period started) into its period bucket.
        punches.forEach { punch ->
            val shiftDate = LocalDate.ofEpochDay(punch.shiftDateEpochDay)
            val period = PaycheckCalculator.getActiveWorkPeriod(paycheckConfig, shiftDate)
            if (!period.endDate.isAfter(activePeriod.startDate)) {
                buckets.getOrPut(period) { mutableListOf() }.add(punch)
            }
        }

        val isWeekly = paycheckConfig.frequency == PayFrequency.WEEKLY
        return buckets.entries
            .sortedByDescending { it.key.startDate.toEpochDay() }
            .map { (period, periodPunches) ->
                val summary = summarizePeriodPunches(
                    period = period,
                    periodPunches = periodPunches,
                    wageConfig = wageConfig,
                    isWeekly = isWeekly,
                    computeNetWorkedMillis = computeNetWorkedMillis
                )

                WorkPeriodShiftHistoryGroup(
                    periodStartEpochDay = period.startDate.toEpochDay(),
                    periodEndEpochDay = period.endDate.toEpochDay(),
                    periodLabel = TravelCalculator.formatPeriodRangeLabel(period.startDate, period.inclusiveEndDate),
                    week1Hours = summary.week1Hours,
                    week2Hours = summary.week2Hours,
                    totalHours = summary.totalHours,
                    estimatedGrossPay = summary.totalGrossPay,
                    shifts = periodPunches.sortedWith(
                        compareByDescending<TimePunchEntity> { it.shiftDateEpochDay }
                            .thenByDescending { it.clockInTime ?: it.updatedAtMillis }
                    ),
                    isWeeklySchedule = isWeekly,
                    week1HolidayHours = summary.week1HolidayHours,
                    week1HolidayBonusAmount = summary.week1HolidayBonusAmount,
                    week1SickHours = summary.week1SickHours,
                    week1SickPayAmount = summary.week1SickPayAmount,
                    week2HolidayHours = summary.week2HolidayHours,
                    week2HolidayBonusAmount = summary.week2HolidayBonusAmount,
                    week2SickHours = summary.week2SickHours,
                    week2SickPayAmount = summary.week2SickPayAmount,
                    totalHolidayHours = summary.totalHolidayHours,
                    totalHolidayPay = summary.totalHolidayPay,
                    totalSickHours = summary.totalSickHours,
                    totalSickPay = summary.totalSickPay
                )
            }
    }
}
