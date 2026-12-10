/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: TimePunchEntity.kt
 * ============================================================================
 * (a) What this file is:
 *     The database table blueprints (`@Entity`) for the work Time-Clock and
 *     Paycheck Wage Settings:
 *     1. `TimePunchEntity` (`time_punches` table): Stores one workday shift
 *        with Clock-In, Lunch-Out, Lunch-In, and Clock-Out timestamps, plus
 *        any Holiday or Sick hours/pay.
 *     2. `PayPeriodWageEntity` (`pay_period_wages` table): Stores your hourly
 *        rate, overtime multiplier, estimated tax/deduction %, and weekly hour
 *        totals used to project your next paycheck.
 *
 * (b) How it connects to the rest of the app:
 *     - `WageDao` reads and writes both tables.
 *     - The Home Screen quick-punch card and Paycheck Planner screen use
 *       `ShiftStatus` and these two entities to compute worked hours and
 *       estimated take-home pay.
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Display labels inside `ShiftStatus` (e.g., `"On Lunch"`),
 *       or starting defaults in `PayPeriodWageEntity` (like `hourlyWage = 25.0`,
 *       `overtimeMultiplier = 1.5`, `estimatedDeductionPercent = 18.0`,
 *       `standardWeeklyHours = 40.0`) before first launch.
 *     - Leave alone: `tableName`, `indices`, `ShiftStatus` enum names, and
 *       database column names/types.
 * ============================================================================
 */
package com.example.financehome.data.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * Tracks where the user currently is in their workday shift.
 * [displayLabel] is the friendly text shown on the Home Screen time-clock button.
 */
enum class ShiftStatus(val displayLabel: String) {
    CLOCKED_OUT("Clocked Out"),
    WORKING("Working"),
    ON_LUNCH("On Lunch"),
    POST_LUNCH("Back From Lunch");

    companion object {
        /**
         * Safely converts a raw text string from the database back into a [ShiftStatus].
         * Falls back to [CLOCKED_OUT] if the text is missing or unrecognized.
         */
        fun fromString(raw: String?): ShiftStatus =
            // Look through all enum options; if none match the saved text, return CLOCKED_OUT.
            entries.firstOrNull { it.name == raw } ?: CLOCKED_OUT
    }
}

/**
 * Persists a daily work shift and its 4 punch timestamps in the `time_punches`
 * database table (`@Entity`) for Home Screen time-clock tracking and automatic
 * pay-period hour aggregation.
 *
 * Fields:
 * - [id]: Auto-generated unique ID (UUID) for this shift row (`@PrimaryKey`).
 * - [shiftDate]: Human-readable date text (e.g., `"2026-05-04"`).
 * - [shiftDateEpochDay]: Calendar date as whole days since Jan 1, 1970 (indexed for fast range queries).
 * - [clockInTime]: Clock timestamp (ms) when shift started; `null` if not punched yet.
 * - [lunchOutTime]: Clock timestamp (ms) when lunch break started; `null` if none.
 * - [lunchInTime]: Clock timestamp (ms) when returning from lunch; `null` if none.
 * - [clockOutTime]: Clock timestamp (ms) when shift ended; `null` while still clocked in.
 * - [status]: Saved [ShiftStatus] name string; defaults to `"CLOCKED_OUT"`.
 * - [netWorkedMillis]: Total paid work time in milliseconds (excluding unpaid lunch); defaults to `0L`.
 * - [holidayHours]: Paid holiday hours logged for this day; defaults to `0.0`.
 * - [holidayPayAmount]: Extra holiday pay dollars for this day; defaults to `0.0`.
 * - [sickHours]: Paid sick hours logged for this day; defaults to `0.0`.
 * - [sickPayAmount]: Sick pay dollars for this day; defaults to `0.0`.
 * - [notes]: Optional shift note; defaults to `null`.
 * - [updatedAtMillis]: Timestamp of the last edit to this shift; defaults to current phone time.
 */
@Entity(
    tableName = "time_punches",
    indices = [
        Index(value = ["shiftDateEpochDay"]),
        Index(value = ["status"])
    ]
)
data class TimePunchEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val shiftDate: String,
    val shiftDateEpochDay: Long,
    val clockInTime: Long? = null,
    val lunchOutTime: Long? = null,
    val lunchInTime: Long? = null,
    val clockOutTime: Long? = null,
    val status: String = ShiftStatus.CLOCKED_OUT.name,
    val netWorkedMillis: Long = 0L,
    val holidayHours: Double = 0.0,
    val holidayPayAmount: Double = 0.0,
    val sickHours: Double = 0.0,
    val sickPayAmount: Double = 0.0,
    val notes: String? = null,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

/**
 * Room database table (`pay_period_wages`) storing the user's current bi-weekly
 * wage settings, worked/holiday hours, and paycheck verification state.
 *
 * Fields:
 * - [id]: Fixed primary key `"current_period"` (single active config row).
 * - [hourlyWage]: Base hourly pay rate in dollars; defaults to `25.0`.
 * - [overtimeMultiplier]: Multiplier for hours above [standardWeeklyHours] (e.g., `1.5` = time-and-a-half).
 * - [estimatedDeductionPercent]: Estimated tax/benefit withholding % (e.g., `18.0` = 18%).
 * - [standardWeeklyHours]: Regular hours per week before overtime kicks in; defaults to `40.0`.
 * - [week1Hours]: Total hours worked in week 1 of the pay period; defaults to `40.0`.
 * - [week2Hours]: Total hours worked in week 2 of the pay period; defaults to `40.0`.
 * - [week1HolidayHours]: Holiday hours in week 1; defaults to `0.0`.
 * - [week2HolidayHours]: Holiday hours in week 2; defaults to `0.0`.
 * - [holidayPayMultiplier]: Holiday rate multiplier (e.g., `1.5`); defaults to `1.5`.
 * - [holidayPayRate]: Optional flat dollar rate for holiday hours overriding multiplier; defaults to `null`.
 * - [week1HolidayBonusAmount]: Flat holiday bonus dollars in week 1; defaults to `0.0`.
 * - [week2HolidayBonusAmount]: Flat holiday bonus dollars in week 2; defaults to `0.0`.
 * - [isPaycheckVerified]: `true` once the user confirms the actual deposited paycheck amount; defaults to `false`.
 * - [verifiedNetPay]: Actual net paycheck received (when verified); defaults to `null`.
 * - [lastVerifiedEpochDay]: Calendar day (epoch days) when last verified; defaults to `null`.
 * - [autoSyncPaycheckPlanner]: `true` to automatically push time-clock totals into the Paycheck Planner; defaults to `true`.
 * - [updatedAtMillis]: Timestamp of last settings update; defaults to current phone time.
 */
@Entity(tableName = "pay_period_wages")
data class PayPeriodWageEntity(
    @PrimaryKey val id: String = "current_period",
    val hourlyWage: Double = 25.0,
    val overtimeMultiplier: Double = 1.5,
    val estimatedDeductionPercent: Double = 18.0,
    val standardWeeklyHours: Double = 40.0,
    val week1Hours: Double = 40.0,
    val week2Hours: Double = 40.0,
    val week1HolidayHours: Double = 0.0,
    val week2HolidayHours: Double = 0.0,
    val holidayPayMultiplier: Double = 1.5,
    val holidayPayRate: Double? = null,
    val week1HolidayBonusAmount: Double = 0.0,
    val week2HolidayBonusAmount: Double = 0.0,
    val isPaycheckVerified: Boolean = false,
    val verifiedNetPay: Double? = null,
    val lastVerifiedEpochDay: Long? = null,
    val autoSyncPaycheckPlanner: Boolean = true,
    val updatedAtMillis: Long = System.currentTimeMillis()
)
