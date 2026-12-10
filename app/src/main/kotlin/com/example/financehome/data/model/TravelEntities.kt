/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: TravelEntities.kt
 * ============================================================================
 * (a) What this file is:
 *     Three database table blueprints (`@Entity`) that power the Work Travel
 *     & Per-Diem section of the app:
 *     1. `TravelWeekEntity` (`travel_weeks`): Tracks weeks spent working out
 *        of town, daily per-diem allowances, and weekly travel bonuses.
 *     2. `RefundableExpenseEntity` (`refundable_expenses`): Tracks out-of-pocket
 *        work/travel charges (hotels, flights, rental cars, meals) waiting to
 *        be reimbursed by your employer.
 *     3. `TravelInfoRecordEntity` (`travel_info_records`): A personal "Travel
 *        Vault" storing flight confirmations, Known Traveler Numbers (KTN),
 *        hotel loyalty IDs, and rental car details.
 *
 * (b) How it connects to the rest of the app:
 *     - `TravelDao` reads and writes all three tables.
 *     - `TravelWeekEntity` can feed per-diem & bonus income into the Paycheck
 *       Planner when `isIncludedInPaycheck = true`.
 *     - `RefundableExpenseEntity` links to `Transaction` via `linkedTransactionId`
 *       so marking an expense reimbursed stays in sync across both screens.
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Comments only.
 *     - Leave alone: `tableName` strings, expected status/type string values
 *       (`"PENDING"`, `"SUBMITTED"`, `"REIMBURSED"`, `"FLIGHT"`, etc.), and
 *       column names/types (which must match `AppDatabase.kt`).
 * ============================================================================
 */
package com.example.financehome.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Database table (`travel_weeks`) representing one week of work travel,
 * used to compute per-diem and travel-bonus pay.
 *
 * Fields:
 * - [id]: Unique row ID (`@PrimaryKey`).
 * - [weekStartEpochDay]: Monday (or week start) date counted in days since Jan 1, 1970.
 * - [weekLabel]: Display label for the week (e.g., `"May 4 - May 10"`).
 * - [daysOut]: Number of days traveled on the road during this week.
 * - [perDiemDailyRate]: Daily meal/incidental per-diem dollar rate.
 * - [weeklyBonusRate]: Full weekly travel bonus amount in dollars.
 * - [bonusMode]: How partial weeks are calculated (e.g., prorated vs. full threshold).
 * - [targetDaysForFullBonus]: Minimum days out needed to earn 100% of [weeklyBonusRate].
 * - [bonusOverrideAmount]: Optional manual bonus dollar amount overriding the formula; defaults to `null`.
 * - [isIncludedInPaycheck]: `true` to count this week's per-diem/bonus in paycheck estimates; defaults to `true`.
 * - [isPaidOut]: `true` once this week's travel pay has been received; defaults to `false`.
 * - [notes]: Optional trip notes; defaults to `null`.
 * - [createdAtMillis]: Timestamp when created; defaults to current phone time.
 * - [payPeriodStartEpochDay]: Optional start date of the pay period this week belongs to; defaults to `null`.
 * - [isCatSupport]: `true` if this trip was CAT-support deployment; defaults to `false`.
 * - [autoIncrementDays]: When `true`, days out auto-starts at `1` on [tripStartEpochDay] and adds
 *   `+1` each calendar day (up to `7`) for both per diem and bonus; defaults to `false` for legacy rows.
 * - [tripStartEpochDay]: Calendar day (`LocalDate.toEpochDay()`) treated as Day 1 when [autoIncrementDays] is `true`.
 */
@Entity(tableName = "travel_weeks")
data class TravelWeekEntity(
    @PrimaryKey val id: String,
    val weekStartEpochDay: Long,
    val weekLabel: String,
    val daysOut: Int,
    val perDiemDailyRate: Double,
    val weeklyBonusRate: Double,
    val bonusMode: String,
    val targetDaysForFullBonus: Int,
    val bonusOverrideAmount: Double? = null,
    val isIncludedInPaycheck: Boolean = true,
    val isPaidOut: Boolean = false,
    val notes: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val payPeriodStartEpochDay: Long? = null,
    val isCatSupport: Boolean = false,
    val autoIncrementDays: Boolean = false,
    val tripStartEpochDay: Long? = null
)

/**
 * Database table (`refundable_expenses`) tracking a reimbursable work expense.
 *
 * Fields:
 * - [id]: Unique row ID (`@PrimaryKey`).
 * - [merchant]: Vendor name (e.g., `"Delta"`, `"Marriott"`).
 * - [amount]: Total charged amount in dollars.
 * - [category]: Expense category (e.g., `"Lodging"`, `"Flights"`, `"Meals"`).
 * - [tripName]: Name of the trip or project this expense belongs to.
 * - [expenseDateMillis]: Date/time of the charge in milliseconds since 1970.
 * - [status]: Current reimbursement stage (`"PENDING"`, `"SUBMITTED"`, or `"REIMBURSED"`).
 * - [reimbursedAmount]: Dollars actually paid back so far; defaults to `0.0`.
 * - [reimbursedDateMillis]: Timestamp when reimbursement arrived; defaults to `null`.
 * - [linkedTransactionId]: ID of the matching bank [Transaction], if linked; defaults to `null`.
 * - [notes]: Optional memo; defaults to `null`.
 * - [createdAtMillis]: Timestamp when created; defaults to current phone time.
 * - [receiptImageUri]: File path/URI to attached receipt photo; defaults to `null`.
 * - [yardNumber]: Optional work yard/job number for expense reports; defaults to `null`.
 * - [confirmationCode]: Optional booking confirmation code; defaults to `null`.
 * - [ticketNumber]: Optional airline/rail ticket number; defaults to `null`.
 */
@Entity(tableName = "refundable_expenses")
data class RefundableExpenseEntity(
    @PrimaryKey val id: String,
    val merchant: String,
    val amount: Double,
    val category: String,
    val tripName: String,
    val expenseDateMillis: Long,
    val status: String, // "PENDING", "SUBMITTED", "REIMBURSED"
    val reimbursedAmount: Double = 0.0,
    val reimbursedDateMillis: Long? = null,
    val linkedTransactionId: String? = null,
    val notes: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val receiptImageUri: String? = null,
    val yardNumber: String? = null,
    val confirmationCode: String? = null,
    val ticketNumber: String? = null
)

/**
 * Database table (`travel_info_records`) storing quick-access travel vault items
 * like flight confirmations, rental car reservations, hotel stays, and TSA KTN / loyalty IDs.
 *
 * Fields:
 * - [id]: Unique row ID (`@PrimaryKey`).
 * - [recordType]: Category tag (`"FLIGHT"`, `"HOTEL"`, `"CAR_RENTAL"`, `"LOYALTY_ID"`, or `"OTHER"`).
 * - [title]: Card headline (e.g., `"ORD -> DFW Flight"` or `"TSA PreCheck"`).
 * - [providerName]: Airline, hotel chain, or rental company name.
 * - [confirmationCode]: Reservation confirmation code or loyalty member ID.
 * - [ticketNumber]: Ticket or voucher number (if applicable).
 * - [travelDateText]: Human-friendly travel dates text (e.g., `"May 12 - May 16"`).
 * - [secondaryDetails]: Extra details like seat number, terminal, or pickup address.
 * - [notes]: Optional notes; defaults to `null`.
 * - [isPinned]: `true` to keep this card pinned at the top of the vault; defaults to `false`.
 * - [createdAtMillis]: Timestamp when created; defaults to current phone time.
 * - [tripName]: Optional trip name grouping; defaults to `null`.
 * - [yardNumber]: Optional work yard/job number; defaults to `null`.
 */
@Entity(tableName = "travel_info_records")
data class TravelInfoRecordEntity(
    @PrimaryKey val id: String,
    val recordType: String, // "FLIGHT", "HOTEL", "CAR_RENTAL", "LOYALTY_ID", "OTHER"
    val title: String,
    val providerName: String,
    val confirmationCode: String,
    val ticketNumber: String,
    val travelDateText: String,
    val secondaryDetails: String,
    val notes: String? = null,
    val isPinned: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val tripName: String? = null,
    val yardNumber: String? = null
)
