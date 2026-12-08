package com.example.financehome.domain

data class WageConfig(
    val hourlyWage: Double = 25.0,
    val overtimeMultiplier: Double = 1.5,
    val estimatedDeductionPercent: Double = 18.0,
    val standardWeeklyHours: Double = 40.0,
    val week1Hours: Double = 40.0,
    val week2Hours: Double = 40.0,
    val isPaycheckVerified: Boolean = false,
    val verifiedNetPay: Double? = null,
    val lastVerifiedEpochDay: Long? = null,
    val autoSyncPaycheckPlanner: Boolean = true,
    val holidayPayMultiplier: Double = 1.5,
    val holidayPayRate: Double? = null,
    val week1HolidayHours: Double = 0.0,
    val week2HolidayHours: Double = 0.0,
    val week1HolidayBonusAmount: Double = 0.0,
    val week2HolidayBonusAmount: Double = 0.0
) {
    val effectiveHolidayRate: Double
        get() = holidayPayRate?.takeIf { it > 0.0 } ?: (maxOf(0.0, hourlyWage) * maxOf(0.0, holidayPayMultiplier))
}

data class WeeklyGrossBreakdown(
    val regularHours: Double = 0.0,
    val overtimeHours: Double = 0.0,
    val holidayHours: Double = 0.0,
    val regularPay: Double = 0.0,
    val overtimePay: Double = 0.0,
    val holidayHourlyPay: Double = 0.0,
    val holidayBonusAmount: Double = 0.0,
    val totalHolidayPay: Double = holidayHourlyPay + holidayBonusAmount,
    val totalGrossPay: Double = regularPay + overtimePay + holidayHourlyPay + holidayBonusAmount
)

data class WageEstimate(
    val totalHours: Double,
    val regularHours: Double,
    val overtimeHours: Double,
    val grossPay: Double,
    val estimatedDeductions: Double,
    val estimatedNetPay: Double,
    val isVerified: Boolean,
    val verifiedNetPay: Double?,
    val effectiveTakeHomePay: Double,
    val regularPay: Double = 0.0,
    val overtimePay: Double = 0.0,
    val holidayHours: Double = 0.0,
    val holidayPayRate: Double = 0.0,
    val holidayPay: Double = 0.0,
    val week1Breakdown: WeeklyGrossBreakdown = WeeklyGrossBreakdown(),
    val week2Breakdown: WeeklyGrossBreakdown = WeeklyGrossBreakdown()
)

data class WorkPeriodShiftHistoryGroup(
    val periodStartEpochDay: Long,
    val periodEndEpochDay: Long,
    val periodLabel: String,
    val week1Hours: Double,
    val week2Hours: Double,
    val totalHours: Double,
    val estimatedGrossPay: Double,
    val shifts: List<com.example.financehome.data.model.TimePunchEntity>,
    val isWeeklySchedule: Boolean
)
