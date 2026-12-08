package com.example.financehome.domain

import com.example.financehome.data.model.TimePunchEntity
import java.time.LocalDate
import kotlin.math.roundToLong

object WageCalculator {

    fun calculateEstimate(
        config: WageConfig,
        frequency: PayFrequency = PayFrequency.BI_WEEKLY
    ): WageEstimate {
        val holidayRate = config.effectiveHolidayRate
        val week1 = PaycheckCalculator.calculateWeeklyGrossPay(
            workedHours = config.week1Hours,
            hourlyRate = config.hourlyWage,
            overtimeMultiplier = config.overtimeMultiplier,
            holidayHours = config.week1HolidayHours,
            holidayPayRate = holidayRate,
            holidayBonusAmount = config.week1HolidayBonusAmount,
            overtimeThresholdHours = config.standardWeeklyHours
        )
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
                overtimeThresholdHours = config.standardWeeklyHours
            )
        }

        val totalRegular = week1.regularHours + week2.regularHours
        val totalOvertime = week1.overtimeHours + week2.overtimeHours
        val totalHolidayHours = week1.holidayHours + week2.holidayHours
        val totalWorkedHours = if (frequency == PayFrequency.WEEKLY) {
            maxOf(0.0, config.week1Hours)
        } else {
            maxOf(0.0, config.week1Hours) + maxOf(0.0, config.week2Hours)
        }
        val totalHours = totalWorkedHours + totalHolidayHours

        val regularPay = week1.regularPay + week2.regularPay
        val overtimePay = week1.overtimePay + week2.overtimePay
        val holidayPay = week1.totalHolidayPay + week2.totalHolidayPay
        val grossPay = week1.totalGrossPay + week2.totalGrossPay

        val deductionFraction = (config.estimatedDeductionPercent / 100.0).coerceIn(0.0, 1.0)
        val estimatedDeductions = grossPay * deductionFraction
        val estimatedNetPay = maxOf(0.0, grossPay - estimatedDeductions)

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
            week2Breakdown = week2
        )
    }

    /**
     * Calculates the baseline/standard paycheck take-home pay based on standard regular hours
     * (e.g. 40 hrs/wk, 80 hrs bi-weekly), completely free of temporary overtime and holiday extras.
     * This is used for all future pay periods and equalized annual reserve targets.
     */
    fun calculateBaselineEstimate(
        config: WageConfig,
        frequency: PayFrequency = PayFrequency.BI_WEEKLY
    ): WageEstimate {
        val stdWeekly = maxOf(0.0, config.standardWeeklyHours)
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

        val w1Punches = periodPunches.filter { it.shiftDateEpochDay in w1Start until w1End }
        val w1Millis = w1Punches.sumOf { maxOf(0L, computeNetWorkedMillis(it)) }
        val w1HolidayHours = (w1Punches.sumOf { maxOf(0.0, it.holidayHours) } * 100.0).roundToLong() / 100.0
        val w1HolidayBonus = w1Punches.sumOf { maxOf(0.0, it.holidayPayAmount) }
        val w1SickHours = (w1Punches.sumOf { maxOf(0.0, it.sickHours) } * 100.0).roundToLong() / 100.0
        val w1SickBonus = w1Punches.sumOf { maxOf(0.0, it.sickPayAmount) }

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
     * Groups time punches that belong to ended work pay periods into collapsible history buckets,
     * computing Week 1 / Week 2 hours and estimated gross pay for each period.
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
