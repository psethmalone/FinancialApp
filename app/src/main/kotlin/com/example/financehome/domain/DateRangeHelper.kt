/**
 * PLAIN-ENGLISH OVERVIEW:
 * This file is the app's single "Time Window Referee." Whether you're looking at a Pay Period,
 * This Month, Last 30 Days, or a Custom Range, this helper converts those choices into exact
 * start/end dates and millisecond timestamps so every screen counts the exact same transactions.
 *
 * WHY IT LIVES SEPARATELY FROM UI SCREENS ("MATH ENGINE"):
 * If each screen computed its own date boundaries, one screen might include midnight on payday
 * while another excluded it! Centralizing range math here guarantees 100% agreement across screens.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Calls `PaycheckCalculator.getActivePayCycle(...)` when building a Pay Period range.
 * - Uses `DateTimeUtils` from `util/` to convert dates into local start-of-day / end-of-day milliseconds.
 * - Called by `PaycheckCalculator.calculateCycleFinancialSummary`, `AnalyticsEngine.computeDateRange`,
 *   and ViewModels filtering transactions.
 *
 * SAFE VS. UNSAFE TO EDIT:
 * - SAFE: Nothing normally needs beginner edits here.
 * - LEAVE ALONE: `isEndDateInclusive` logic—Pay Periods intentionally treat `endDate` (the next
 *   payday) as exclusive so transactions on the new payday belong to the NEW cycle, not the old one!
 */
package com.example.financehome.domain

import com.example.financehome.data.model.Transaction
import com.example.financehome.util.DateTimeUtils
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * Standard data class representing a date range with millisecond and date containment helpers.
 *
 * @property startDate First day inside the range (always included).
 * @property endDate Last day of the range.
 * @property isEndDateInclusive If `true`, [endDate] is included (e.g., Calendar Month: 1st..31st);
 *   if `false`, [endDate] is excluded (e.g., Pay Period stops right before next payday's midnight).
 */
data class DateRange(
    val startDate: LocalDate,
    val endDate: LocalDate,
    val isEndDateInclusive: Boolean = true
) {
    /** Opposite of [isEndDateInclusive] for callers that prefer exclusive-end terminology. */
    val isEndExclusive: Boolean
        get() = !isEndDateInclusive

    /** Midnight timestamp (in milliseconds) at the start of [startDate]. */
    val startMillis: Long = try {
        DateTimeUtils.toStartOfDayMillis(startDate)
    } catch (_: Throwable) {
        // Fallback math (86,400,000 ms per day) in case Android timezone utilities fail in plain unit tests.
        startDate.toEpochDay() * 86_400_000L
    }

    /** Timestamp boundary at the end of the range (23:59:59.999 if inclusive, or 00:00:00.000 of endDate if exclusive). */
    val endMillis: Long = try {
        if (isEndDateInclusive) {
            DateTimeUtils.toEndOfDayMillis(endDate)
        } else {
            DateTimeUtils.toStartOfDayMillis(endDate)
        }
    } catch (_: Throwable) {
        if (isEndDateInclusive) {
            (endDate.toEpochDay() + 1L) * 86_400_000L - 1L
        } else {
            endDate.toEpochDay() * 86_400_000L
        }
    }

    /** Returns `true` if a calendar [date] falls inside this range (auto-swaps if start > end). */
    fun contains(date: LocalDate): Boolean = try {
        val s = if (startDate.isAfter(endDate)) endDate else startDate
        val e = if (startDate.isAfter(endDate)) startDate else endDate
        if (isEndDateInclusive) {
            !date.isBefore(s) && !date.isAfter(e)
        } else {
            !date.isBefore(s) && date.isBefore(e)
        }
    } catch (_: Throwable) {
        false
    }

    /** Returns `true` if a transaction's [timestampMillis] falls inside this range. */
    fun containsMillis(timestampMillis: Long): Boolean = try {
        val s = minOf(startMillis, endMillis)
        val e = maxOf(startMillis, endMillis)
        if (isEndDateInclusive) {
            timestampMillis in s..e
        } else {
            timestampMillis >= s && timestampMillis < e
        }
    } catch (_: Throwable) {
        false
    }
}

/**
 * Centralized domain utility providing standardized date ranges across all screens
 * (CashFlowScreen, Dashboard, AnalyticsEngine) so all features evaluate identical time boundaries.
 */
object DateRangeHelper {

    /**
     * Standardized "Pay Period" date range.
     * Calls [PaycheckCalculator.getActivePayCycle] so holidays/weekends are already accounted for,
     * and bounds transactions strictly between `[cycle.startDate, cycle.endDate)` where `endDate`
     * is the following payday (exclusive, so payday purchases count toward the new check).
     */
    fun getPayPeriodRange(
        anchorPayDate: LocalDate,
        frequency: PayFrequency,
        currentDate: LocalDate = LocalDate.now()
    ): DateRange = try {
        val cycle = PaycheckCalculator.getActivePayCycle(anchorPayDate, frequency, currentDate)
        val s = if (cycle.startDate.isAfter(cycle.endDate)) cycle.endDate else cycle.startDate
        val e = if (cycle.startDate.isAfter(cycle.endDate)) cycle.startDate else cycle.endDate
        DateRange(
            startDate = s,
            endDate = if (s == e) e.plusDays(frequency.daysInPeriod.toLong()) else e,
            isEndDateInclusive = false
        )
    } catch (_: Throwable) {
        // Safe fallback if pay cycle resolution hits an unexpected error.
        DateRange(
            startDate = currentDate.minusDays(frequency.daysInPeriod.toLong()),
            endDate = currentDate,
            isEndDateInclusive = false
        )
    }

    /**
     * Standardized "Calendar Month" date range.
     * Bounds from the 1st of [yearMonth] through the final day of that month (inclusive).
     */
    fun getCalendarMonthRange(
        yearMonth: YearMonth = YearMonth.now()
    ): DateRange {
        return DateRange(
            startDate = yearMonth.atDay(1),
            endDate = yearMonth.atEndOfMonth(),
            isEndDateInclusive = true
        )
    }

    /**
     * Standardized "Calendar Month" date range from any [LocalDate] (calls the [YearMonth] overload).
     */
    fun getCalendarMonthRange(
        date: LocalDate
    ): DateRange {
        return getCalendarMonthRange(YearMonth.from(date))
    }

    /**
     * Standardized "Custom Range" date range, automatically ordering [startDate] and [endDate]
     * if the user picked them in reverse order.
     */
    fun getCustomRange(
        startDate: LocalDate,
        endDate: LocalDate
    ): DateRange {
        val s = if (startDate.isAfter(endDate)) endDate else startDate
        val e = if (startDate.isAfter(endDate)) startDate else endDate
        return DateRange(
            startDate = s,
            endDate = e,
            isEndDateInclusive = true
        )
    }

    /**
     * Standardized date range generator for [AnalyticsPeriod] (used by `AnalyticsEngine`).
     * Calls [getCalendarMonthRange] for "This Month" and "Last Month" so Analytics evaluates the
     * exact same 1st-to-end-of-month window as the Cash Flow calendar-month filter.
     */
    fun getRangeForAnalytics(
        period: AnalyticsPeriod,
        today: LocalDate = LocalDate.now(),
        transactions: List<Transaction> = emptyList(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        anchorPayDate: LocalDate? = null,
        frequency: PayFrequency? = null
    ): DateRange {
        return when (period) {
            AnalyticsPeriod.THIS_MONTH -> {
                getCalendarMonthRange(YearMonth.from(today))
            }
            AnalyticsPeriod.LAST_MONTH -> {
                getCalendarMonthRange(YearMonth.from(today.minusMonths(1)))
            }
            AnalyticsPeriod.LAST_30_DAYS -> {
                // Subtracting 29 days + including today equals 30 calendar days total.
                DateRange(
                    startDate = today.minusDays(29),
                    endDate = today,
                    isEndDateInclusive = true
                )
            }
            AnalyticsPeriod.LAST_90_DAYS -> {
                // Subtracting 89 days + including today equals 90 calendar days total.
                DateRange(
                    startDate = today.minusDays(89),
                    endDate = today,
                    isEndDateInclusive = true
                )
            }
            AnalyticsPeriod.ALL_TIME -> {
                // Start from the oldest recorded transaction date (or 6 months ago if none exist).
                val earliest = transactions.minOfOrNull {
                    Instant.ofEpochMilli(it.timestampMillis).atZone(zoneId).toLocalDate()
                } ?: today.minusMonths(6)
                DateRange(
                    startDate = earliest,
                    endDate = today,
                    isEndDateInclusive = true
                )
            }
        }
    }
}
