/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: Bill.kt
 * ============================================================================
 * (a) What this file is:
 *     The blueprint for a recurring bill (like Rent, Electric, or Netflix)
 *     stored in the phone's local database.
 *
 *     What is a database table (`@Entity`)?
 *     Think of `@Entity(tableName = "bills")` as a spreadsheet tab named
 *     `bills` saved inside the phone's memory. Each `Bill` object is one row
 *     in that spreadsheet, and each property (`name`, `amount`, `dueDayOfMonth`)
 *     is one column. `@PrimaryKey val id` is the unique ID badge on each row
 *     so the app never confuses two bills with similar names.
 *
 * (b) How it connects to the rest of the app:
 *     - `BillDao` reads and writes rows from the `bills` table.
 *     - `BillOccurrenceEntity` links individual monthly/weekly due dates back
 *       to a `Bill` row.
 *     - The Bills, Calendar, and Paycheck Planner screens call the date helper
 *       functions at the bottom of this file (`getDueDatesInMonth`,
 *       `advanceDueDate`, `monthlyEquivalentAmount`, etc.) to calculate when
 *       bills are due and how much they cost per month.
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Display labels inside `BillRecurrence` (like `"Bi-Weekly"`),
 *       or default values for optional fields if creating new defaults.
 *     - Leave alone: `tableName = "bills"`, field names, field types, and the
 *       date math inside `getDueDatesInMonth` / `advanceDueDate` /
 *       `rollbackDueDate`. Changing column names without a matching migration
 *       in `AppDatabase.kt` will crash the app on startup.
 * ============================================================================
 */
package com.example.financehome.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * How often a bill repeats.
 * [displayName] is the friendly label shown in dropdowns on screen.
 */
enum class BillRecurrence(val displayName: String) {
    MONTHLY("Monthly"),
    BI_WEEKLY("Bi-Weekly"),
    WEEKLY("Weekly"),
    YEARLY("Yearly")
}

/**
 * Represents a recurring fixed bill (e.g. Rent, Electricity, Car Insurance, Internet, Subscriptions).
 *
 * Unlike [Debt], a bill does not carry an APR or a running balance; it is a recurring overhead
 * payment due on a specific recurrence schedule.
 *
 * Database columns & why each exists:
 * - [id]: Unique ID string (UUID) for this bill row (`@PrimaryKey`).
 * - [name]: Human-friendly bill title (e.g., `"Rent"`).
 * - [amount]: Expected payment amount per cycle in dollars.
 * - [dueDayOfMonth]: Calendar day of the month (1 to 31) when the bill is normally due.
 * - [category]: Budget category name (e.g., `"Housing"`, `"Utilities"`).
 * - [isAutoPay]: `true` if paid automatically; defaults to `false` (manual check-off).
 * - [isPaidThisMonth]: Legacy quick flag indicating whether this cycle is marked paid; defaults to `false`.
 * - [lastPaidTimestampMillis]: Exact clock time (in milliseconds since 1970) when last paid; defaults to `null`.
 * - [notes]: Optional user notes; defaults to `null`.
 * - [createdAtMillis]: Timestamp when this bill was first added; defaults to current phone time.
 * - [isSynced]: `true` once backed up to a remote server (if sync is enabled); defaults to `false`.
 * - [recurrence]: How often it repeats (`MONTHLY`, `BI_WEEKLY`, `WEEKLY`, or `YEARLY`); defaults to `MONTHLY`.
 * - [nextDueDateEpochDay]: Stored next due date counted in whole days since Jan 1, 1970; `0L` means "not yet anchored".
 * - [lastSettledDateEpochDay]: Exact due date (in epoch days) that was most recently marked paid; defaults to `null`.
 */
@Entity(tableName = "bills")
data class Bill(
    @PrimaryKey val id: String,
    val name: String,
    val amount: Double,
    val dueDayOfMonth: Int,
    val category: String,
    val isAutoPay: Boolean = false,
    val isPaidThisMonth: Boolean = false,
    val lastPaidTimestampMillis: Long? = null,
    val notes: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val isSynced: Boolean = false,
    val recurrence: BillRecurrence = BillRecurrence.MONTHLY,
    val nextDueDateEpochDay: Long = 0L,
    val lastSettledDateEpochDay: Long? = null
) {
    /**
     * Normalizes this bill's scheduled payment amount to an average monthly cost
     * based on [recurrence] (for example, 52 weeks / 12 months for weekly bills).
     */
    fun monthlyEquivalentAmount(): Double {
        return when (recurrence) {
            BillRecurrence.MONTHLY -> amount
            BillRecurrence.BI_WEEKLY -> amount * 26.0 / 12.0
            BillRecurrence.WEEKLY -> amount * 52.0 / 12.0
            BillRecurrence.YEARLY -> amount / 12.0
        }
    }

    /**
     * Resolves the upcoming concrete due date for this bill.
     * If [nextDueDateEpochDay] is stored (> 0), converts it to [LocalDate].
     * Otherwise, calculates the upcoming chronological occurrence based on [dueDayOfMonth] and [currentDate].
     */
    fun getEffectiveNextDueDate(currentDate: LocalDate = LocalDate.now()): LocalDate {
        // If we already saved an exact next due date, convert that day-counter back to a calendar date.
        if (nextDueDateEpochDay > 0L) {
            return LocalDate.ofEpochDay(nextDueDateEpochDay)
        }
        // Otherwise build a date in the current month, clamping day 31 down to 28/29/30 for shorter months.
        val thisMonthDue = try {
            currentDate.withDayOfMonth(minOf(dueDayOfMonth, currentDate.lengthOfMonth()))
        } catch (_: Exception) {
            currentDate
        }
        // If this month's cycle is already paid, step forward one cycle; otherwise this month's date is next.
        return if (isPaidThisMonth) {
            advanceDueDate(thisMonthDue)
        } else {
            thisMonthDue
        }
    }

    /**
     * Determines whether a specific scheduled date occurrence has been settled.
     * Never cascades across unrelated historical/future dates: only matches [lastSettledDateEpochDay],
     * the immediate single cycle preceding [nextDueDateEpochDay] when unrecorded, or the current month legacy flag.
     */
    fun isPaidForDate(date: LocalDate, currentDate: LocalDate = LocalDate.now()): Boolean {
        // 1) Best check: compare directly against the exact date that was marked paid.
        if (lastSettledDateEpochDay != null) {
            return date.toEpochDay() == lastSettledDateEpochDay
        }
        // 2) Second check: if we know the upcoming due date, the cycle right before it is the paid one.
        if (nextDueDateEpochDay > 0L) {
            val nextDue = LocalDate.ofEpochDay(nextDueDateEpochDay)
            return date == rollbackDueDate(nextDue)
        }
        // Fallback for bills where single-cycle tracking is not yet initialized
        if (date.year == currentDate.year && date.monthValue == currentDate.monthValue) {
            return isPaidThisMonth
        }
        return false
    }

    /**
     * Returns all scheduled due dates of this bill within the given [year] and [month],
     * respecting [recurrence] (MONTHLY, BI_WEEKLY, WEEKLY, YEARLY).
     */
    fun getDueDatesInMonth(year: Int, month: Int): List<LocalDate> {
        val ym = YearMonth.of(year, month)
        val monthStart = ym.atDay(1)
        val monthEnd = ym.atEndOfMonth()

        return when (recurrence) {
            BillRecurrence.MONTHLY -> {
                // Monthly bills happen once per month; clamp dueDayOfMonth (e.g. 31 -> 28 in Feb).
                listOf(ym.atDay(minOf(dueDayOfMonth.coerceIn(1, 31), ym.lengthOfMonth())))
            }
            BillRecurrence.WEEKLY, BillRecurrence.BI_WEEKLY -> {
                // Step by 7 days for weekly or 14 days for bi-weekly.
                val stepDays = if (recurrence == BillRecurrence.WEEKLY) 7L else 14L
                // Pick a known reference ("anchor") date so every 7- or 14-day jump stays aligned on the same weekday.
                val anchor = when {
                    nextDueDateEpochDay > 0L -> LocalDate.ofEpochDay(nextDueDateEpochDay)
                    lastSettledDateEpochDay != null -> LocalDate.ofEpochDay(lastSettledDateEpochDay)
                    createdAtMillis > 0L -> Instant.ofEpochMilli(createdAtMillis).atZone(ZoneId.systemDefault()).toLocalDate()
                        .let { created -> created.withDayOfMonth(minOf(dueDayOfMonth.coerceIn(1, 31), created.lengthOfMonth())) }
                    else -> ym.atDay(minOf(dueDayOfMonth.coerceIn(1, 31), ym.lengthOfMonth()))
                }
                // Use modular arithmetic (remainder) to jump straight to the first matching weekday in this month.
                val diff = monthStart.toEpochDay() - anchor.toEpochDay()
                val rem = Math.floorMod(diff, stepDays)
                var cursor = if (rem == 0L) monthStart else monthStart.plusDays(stepDays - rem)
                val result = mutableListOf<LocalDate>()
                // Walk forward through the month collecting every occurrence until we pass monthEnd.
                while (!cursor.isAfter(monthEnd)) {
                    result.add(cursor)
                    cursor = cursor.plusDays(stepDays)
                }
                result
            }
            BillRecurrence.YEARLY -> {
                // Yearly bills only appear in the single month that matches their anchor date.
                val anchorMonth = when {
                    nextDueDateEpochDay > 0L -> LocalDate.ofEpochDay(nextDueDateEpochDay).monthValue
                    lastSettledDateEpochDay != null -> LocalDate.ofEpochDay(lastSettledDateEpochDay).monthValue
                    createdAtMillis > 0L -> Instant.ofEpochMilli(createdAtMillis).atZone(ZoneId.systemDefault()).toLocalDate().monthValue
                    else -> month
                }
                if (anchorMonth == month) {
                    listOf(ym.atDay(minOf(dueDayOfMonth.coerceIn(1, 31), ym.lengthOfMonth())))
                } else {
                    emptyList()
                }
            }
        }
    }

    /**
     * Finds the nearest candidate due date to [referenceDate] across adjacent months
     * (supporting all recurrence cadences). Used when matching bank notifications
     * to the closest scheduled bill occurrence.
     */
    fun findNearestDueDate(referenceDate: LocalDate, maxWindowDays: Long? = null): LocalDate? {
        val baseYm = YearMonth.from(referenceDate)
        // Gather due dates from last month, this month, and next month in case a payment happens near a month boundary.
        val candidates = listOf(baseYm.minusMonths(1), baseYm, baseYm.plusMonths(1))
            .flatMap { ym -> getDueDatesInMonth(ym.year, ym.monthValue) }
            .distinct()
        // Allow a tighter matching window for weekly bills than monthly/yearly bills.
        val window = maxWindowDays ?: when (recurrence) {
            BillRecurrence.WEEKLY -> 4L
            BillRecurrence.BI_WEEKLY -> 7L
            BillRecurrence.MONTHLY, BillRecurrence.YEARLY -> 15L
        }
        // Measure distance in days to each candidate, drop any outside the window, and return the closest date.
        return candidates
            .map { d -> d to abs(ChronoUnit.DAYS.between(referenceDate, d)) }
            .filter { it.second <= window }
            .minByOrNull { it.second }
            ?.first
    }

    /**
     * Advances a concrete due date by one recurrence interval (for example,
     * when the user marks the current bill occurrence as paid).
     */
    fun advanceDueDate(currentDue: LocalDate): LocalDate {
        return when (recurrence) {
            BillRecurrence.MONTHLY -> {
                val nextMonth = currentDue.plusMonths(1)
                // Re-apply dueDayOfMonth so a Feb 28 bill snaps back to the 31st in March.
                nextMonth.withDayOfMonth(minOf(dueDayOfMonth, nextMonth.lengthOfMonth()))
            }
            BillRecurrence.BI_WEEKLY -> currentDue.plusWeeks(2)
            BillRecurrence.WEEKLY -> currentDue.plusWeeks(1)
            BillRecurrence.YEARLY -> {
                val nextYear = currentDue.plusYears(1)
                nextYear.withDayOfMonth(minOf(dueDayOfMonth, nextYear.lengthOfMonth()))
            }
        }
    }

    /**
     * Steps back a concrete due date by one recurrence interval to roll back / undo a settlement.
     */
    fun rollbackDueDate(currentDue: LocalDate): LocalDate {
        return when (recurrence) {
            BillRecurrence.MONTHLY -> {
                val prevMonth = currentDue.minusMonths(1)
                // Re-apply dueDayOfMonth safely in case the previous month has fewer days.
                prevMonth.withDayOfMonth(minOf(dueDayOfMonth, prevMonth.lengthOfMonth()))
            }
            BillRecurrence.BI_WEEKLY -> currentDue.minusWeeks(2)
            BillRecurrence.WEEKLY -> currentDue.minusWeeks(1)
            BillRecurrence.YEARLY -> {
                val prevYear = currentDue.minusYears(1)
                prevYear.withDayOfMonth(minOf(dueDayOfMonth, prevYear.lengthOfMonth()))
            }
        }
    }
}
