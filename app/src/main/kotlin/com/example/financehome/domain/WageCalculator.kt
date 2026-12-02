package com.example.financehome.domain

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
}
