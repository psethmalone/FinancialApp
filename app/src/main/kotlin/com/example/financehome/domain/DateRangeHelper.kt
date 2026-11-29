package com.example.financehome.domain

import com.example.financehome.data.model.Transaction
import com.example.financehome.util.DateTimeUtils
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * Standard data class representing a date range with millisecond and date containment helpers.
 */
data class DateRange(
    val startDate: LocalDate,
    val endDate: LocalDate,
    val isEndDateInclusive: Boolean = true
) {
    val isEndExclusive: Boolean
        get() = !isEndDateInclusive

    val startMillis: Long = try {
        DateTimeUtils.toStartOfDayMillis(startDate)
    } catch (_: Throwable) {
        startDate.toEpochDay() * 86_400_000L
    }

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
     * Bounds transactions strictly between [cycle.startDate, cycle.endDate) where endDate
     * is the following payday (exclusive).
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
        DateRange(
            startDate = currentDate.minusDays(frequency.daysInPeriod.toLong()),
            endDate = currentDate,
            isEndDateInclusive = false
        )
    }

    /**
     * Standardized "Calendar Month" date range.
     * Bounds from the 1st of the month through the final day of the month (inclusive).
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
     * Standardized "Calendar Month" date range from a [LocalDate].
     */
    fun getCalendarMonthRange(
        date: LocalDate
    ): DateRange {
        return getCalendarMonthRange(YearMonth.from(date))
    }

    /**
     * Standardized "Custom Range" date range.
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
     * Standardized date range generator for [AnalyticsPeriod].
     * Guarantees that "This Month" evaluates the exact same 1st-to-end-of-month window
     * as the calendar month filter.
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
                DateRange(
                    startDate = today.minusDays(29),
                    endDate = today,
                    isEndDateInclusive = true
                )
            }
            AnalyticsPeriod.LAST_90_DAYS -> {
                DateRange(
                    startDate = today.minusDays(89),
                    endDate = today,
                    isEndDateInclusive = true
                )
            }
            AnalyticsPeriod.ALL_TIME -> {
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
