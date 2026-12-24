/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: Debt.kt
 * ============================================================================
 * (a) What this file is:
 *     The database table blueprint (`@Entity`) for a debt account—such as a
 *     credit card, car loan, student loan, or mortgage—plus helper functions
 *     to track its monthly due dates.
 *
 *     What is a database table (`@Entity`)?
 *     `@Entity(tableName = "debts")` tells Android's Room library to create a
 *     saved spreadsheet table named `debts` on the phone. Each `Debt` object
 *     is one row, and each property is a column.
 *
 * (b) How it connects to the rest of the app:
 *     - `DebtDao` saves, updates, and reads `Debt` rows.
 *     - Debt payoff calculators and the Bills/Calendar screens use `Debt`
 *       balances, `apr`, `minimumPayment`, and the date methods (`isPaidForDate`,
 *       `getEffectiveNextDueDate`, etc.) to show upcoming debt payments and
 *       payoff timelines.
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Default fallback `dueDayOfMonth: Int = 15` if you prefer
 *       a different default due day when one isn't supplied.
 *     - Leave alone: `tableName = "debts"`, `DebtType` enum names (they are
 *       saved as text in SQLite via `Converters.kt`), and field names/types.
 * ============================================================================
 */
package com.example.financehome.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

// ---------------------------------------------------------------------------
// Enum
// ---------------------------------------------------------------------------

/**
 * Fixed list of supported debt account categories.
 * Saved as text (e.g., `"CREDIT_CARD"`) inside the database using [Converters].
 */
enum class DebtType { CREDIT_CARD, LOAN, MORTGAGE, OTHER }

// ---------------------------------------------------------------------------
// Entity
// ---------------------------------------------------------------------------

/**
 * Represents a single debt account tracked by the user (credit card, loan,
 * mortgage, or other) in the `debts` database table.
 *
 * [apr] is stored as a decimal fraction, e.g. 0.2199 represents 21.99% APR.
 *
 * [isSynced] tracks whether this record has been successfully pushed to the
 * remote backend; defaults to false on creation.
 *
 * Fields:
 * - [id]: Unique row ID (`@PrimaryKey`).
 * - [name]: Account nickname (e.g., `"Chase Sapphire"` or `"Auto Loan"`).
 * - [originalBalance]: Starting balance when added (used to calculate payoff progress).
 * - [currentBalance]: Remaining balance owed right now.
 * - [apr]: Annual Percentage Rate as a decimal (`0.2199` = 21.99%).
 * - [minimumPayment]: Minimum monthly payment required by the lender.
 * - [type]: One of [DebtType] (`CREDIT_CARD`, `LOAN`, `MORTGAGE`, `OTHER`).
 * - [createdAtMillis]: Timestamp (milliseconds since 1970) when created.
 * - [isSynced]: Whether backed up remotely; defaults to `false`.
 * - [dueDayOfMonth]: Day of month (1-31) when payment is due; defaults to `15`.
 * - [isPaidThisMonth]: Legacy flag for current month's payment; defaults to `false`.
 * - [lastPaidTimestampMillis]: Clock timestamp when a payment was last logged; defaults to `null`.
 * - [nextDueDateEpochDay]: Stored next due date in epoch days (`0L` = not yet anchored).
 * - [lastSettledDateEpochDay]: Epoch day of the last cycle marked paid; defaults to `null`.
 */
@Entity(tableName = "debts")
data class Debt(
    @PrimaryKey val id: String,
    val name: String,
    val originalBalance: Double,
    val currentBalance: Double,
    val apr: Double,
    val minimumPayment: Double,
    val type: DebtType,
    val createdAtMillis: Long,
    val isSynced: Boolean = false,
    val dueDayOfMonth: Int = 15,
    val isPaidThisMonth: Boolean = false,
    val lastPaidTimestampMillis: Long? = null,
    val nextDueDateEpochDay: Long = 0L,
    val lastSettledDateEpochDay: Long? = null
) {
    /**
     * Resolves the upcoming concrete due date for this debt.
     * If [nextDueDateEpochDay] is stored (> 0), converts it to [java.time.LocalDate].
     * Otherwise, calculates the upcoming chronological occurrence based on [dueDayOfMonth] and [currentDate].
     */
    fun getEffectiveNextDueDate(currentDate: java.time.LocalDate = java.time.LocalDate.now()): java.time.LocalDate {
        // Prefer the explicitly saved next due date when available.
        if (nextDueDateEpochDay > 0L) {
            return java.time.LocalDate.ofEpochDay(nextDueDateEpochDay)
        }
        // Otherwise calculate this month's due date, clamping day 31 down for shorter months like February.
        val thisMonthDue = try {
            currentDate.withDayOfMonth(minOf(dueDayOfMonth, currentDate.lengthOfMonth()))
        } catch (_: Exception) {
            currentDate
        }
        // If this month is already marked paid, move forward to next month's due date.
        return if (isPaidThisMonth) {
            advanceDueDate(thisMonthDue)
        } else {
            thisMonthDue
        }
    }

    /**
     * Advances a concrete due date by one month, clamping [dueDayOfMonth] to
     * the target month's length (e.g., 31st becomes 28th/29th in February).
     */
    fun advanceDueDate(currentDue: java.time.LocalDate): java.time.LocalDate {
        val nextMonth = currentDue.plusMonths(1)
        val targetDay = minOf(dueDayOfMonth, nextMonth.lengthOfMonth())
        return nextMonth.withDayOfMonth(targetDay)
    }

    /**
     * Steps back a concrete due date by one month to roll back / undo a settlement.
     */
    fun rollbackDueDate(currentDue: java.time.LocalDate): java.time.LocalDate {
        val prevMonth = currentDue.minusMonths(1)
        val targetDay = minOf(dueDayOfMonth, prevMonth.lengthOfMonth())
        return prevMonth.withDayOfMonth(targetDay)
    }

    /**
     * Determines whether a specific scheduled date occurrence has been settled.
     * Strictly scoped to the explicit [lastSettledDateEpochDay] (or the single cycle
     * directly preceding [nextDueDateEpochDay] when legacy-initialized) — never cascades
     * onto unrelated past or future months.
     */
    fun isPaidForDate(date: java.time.LocalDate, currentDate: java.time.LocalDate = java.time.LocalDate.now()): Boolean {
        // 1) Exact match against the most recently settled due date; also preserve the active current
        //    month as paid if next month was paid early without cascading to future or unrelated past months.
        if (lastSettledDateEpochDay != null) {
            if (date.toEpochDay() == lastSettledDateEpochDay) return true
            return isPaidThisMonth &&
                date.year == currentDate.year &&
                date.monthValue == currentDate.monthValue &&
                date.toEpochDay() < lastSettledDateEpochDay
        }
        // 2) If next due date is anchored, the single cycle right before it is treated as paid.
        if (nextDueDateEpochDay > 0L) {
            val nextDue = java.time.LocalDate.ofEpochDay(nextDueDateEpochDay)
            return date == rollbackDueDate(nextDue)
        }
        // Fallback for debts where single-cycle tracking is not yet initialized:
        // ONLY valid for the active current month. NEVER marks future or past months as paid!
        if (date.year == currentDate.year && date.monthValue == currentDate.monthValue) {
            return isPaidThisMonth
        }
        return false
    }
}
