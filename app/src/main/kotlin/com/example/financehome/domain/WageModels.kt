/**
 * PLAIN-ENGLISH OVERVIEW:
 * This file defines the data blueprints for hourly wages, overtime, holiday pay, sick pay, and
 * past shift history groups—turning raw time-clock hours into estimated gross and take-home pay.
 *
 * WHY IT LIVES SEPARATELY FROM UI SCREENS ("MATH ENGINE"):
 * Separating these data structures from UI screens allows `WageCalculator` and `PaycheckCalculator`
 * to pass detailed pay breakdowns between ViewModels and screens cleanly.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - [WageConfig] holds the user's hourly rate, tax/deduction %, Week 1 & Week 2 hours, and verified pay override.
 * - `WageCalculator` reads [WageConfig] and outputs [WageEstimate] and [WorkPeriodShiftHistoryGroup].
 * - `PaycheckCalculator` produces [WeeklyGrossBreakdown] for each week and combines it with travel pay.
 *
 * SAFE VS. UNSAFE TO EDIT:
 * - SAFE: Changing starter defaults in [WageConfig] (like `hourlyWage = 25.0`, `estimatedDeductionPercent = 18.0`).
 * - LEAVE ALONE: Property names and `effectiveHolidayRate` fallback formula.
 */
package com.example.financehome.domain

/**
 * User's hourly wage settings and current-cycle hours/verification state.
 *
 * @property hourlyWage Base pay per regular hour ($).
 * @property overtimeMultiplier Multiplier applied to hours over [standardWeeklyHours] (e.g., `1.5` for time-and-a-half).
 * @property estimatedDeductionPercent Estimated percentage withheld for taxes/benefits (e.g., `18.0` = 18%).
 * @property standardWeeklyHours Hours per week before overtime starts (usually `40.0`).
 * @property week1Hours Worked hours in Week 1 of the current pay period.
 * @property week2Hours Worked hours in Week 2 of the current pay period.
 * @property isPaycheckVerified If `true`, the user typed in their exact deposit in [verifiedNetPay].
 * @property verifiedNetPay Exact take-home pay from a real paystub/deposit (overrides the estimate).
 * @property lastVerifiedEpochDay Calendar day (epoch day) when the paycheck was last verified.
 * @property autoSyncPaycheckPlanner When `true`, wage estimates automatically feed into `PaycheckCalculator`.
 * @property holidayPayMultiplier Multiplier used for holiday pay if [holidayPayRate] isn't explicitly set.
 * @property holidayPayRate Optional custom $/hr rate for holiday hours.
 * @property week1HolidayHours Paid holiday hours in Week 1.
 * @property week2HolidayHours Paid holiday hours in Week 2.
 * @property week1HolidayBonusAmount Flat dollar holiday bonus in Week 1 (legacy compatibility field).
 * @property week2HolidayBonusAmount Flat dollar holiday bonus in Week 2 (legacy compatibility field).
 * @property week1SickHours Paid sick/vacation hours in Week 1.
 * @property week2SickHours Paid sick/vacation hours in Week 2.
 */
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
    val week2HolidayBonusAmount: Double = 0.0,
    val week1SickHours: Double = 0.0,
    val week2SickHours: Double = 0.0
) {
    /** Uses the explicit [holidayPayRate] if provided (> 0), otherwise `hourlyWage * holidayPayMultiplier`. */
    val effectiveHolidayRate: Double
        get() = holidayPayRate?.takeIf { it > 0.0 } ?: (maxOf(0.0, hourlyWage) * maxOf(0.0, holidayPayMultiplier))
}

/**
 * Itemized gross pay for a single 7-day work week, separating regular, overtime, holiday, and sick pay.
 */
data class WeeklyGrossBreakdown(
    val regularHours: Double = 0.0,
    val overtimeHours: Double = 0.0,
    val holidayHours: Double = 0.0,
    val regularPay: Double = 0.0,
    val overtimePay: Double = 0.0,
    val holidayHourlyPay: Double = 0.0,
    val holidayBonusAmount: Double = 0.0,
    val totalHolidayPay: Double = holidayHourlyPay + holidayBonusAmount,
    val sickHours: Double = 0.0,
    val sickHourlyPay: Double = 0.0,
    val sickBonusAmount: Double = 0.0,
    val totalSickPay: Double = sickHourlyPay + sickBonusAmount,
    val totalGrossPay: Double = regularPay + overtimePay + totalHolidayPay + totalSickPay
)

/**
 * Complete paycheck wage calculation combining Week 1 and Week 2, estimated tax deductions,
 * overtime, sick/vacation PTO, holiday hours, and whether a verified net deposit overrides it.
 */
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
    val week2Breakdown: WeeklyGrossBreakdown = WeeklyGrossBreakdown(),
    val sickHours: Double = 0.0,
    val sickPay: Double = 0.0
)

/**
 * One collapsible past-pay-period bucket shown in Time Clock Shift History,
 * grouping all punched shifts inside that ended work period together with Week 1 / Week 2 totals.
 */
data class WorkPeriodShiftHistoryGroup(
    val periodStartEpochDay: Long,
    val periodEndEpochDay: Long,
    val periodLabel: String,
    val week1Hours: Double,
    val week2Hours: Double,
    val totalHours: Double,
    val estimatedGrossPay: Double,
    val shifts: List<com.example.financehome.data.model.TimePunchEntity>,
    val isWeeklySchedule: Boolean,
    val week1HolidayHours: Double = 0.0,
    val week1HolidayBonusAmount: Double = 0.0,
    val week1SickHours: Double = 0.0,
    val week1SickPayAmount: Double = 0.0,
    val week2HolidayHours: Double = 0.0,
    val week2HolidayBonusAmount: Double = 0.0,
    val week2SickHours: Double = 0.0,
    val week2SickPayAmount: Double = 0.0,
    val totalHolidayHours: Double = 0.0,
    val totalHolidayPay: Double = 0.0,
    val totalSickHours: Double = 0.0,
    val totalSickPay: Double = 0.0
)
