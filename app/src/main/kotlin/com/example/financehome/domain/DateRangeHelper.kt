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

    val startMillis: Long
        get() = DateTimeUtils.toStartOfDayMillis(startDate)

    val endMillis: Long
        get() = if (isEndDateInclusive) {
            DateTimeUtils.toEndOfDayMillis(endDate)
        } else {
            DateTimeUtils.toStartOfDayMillis(endDate)
        }

    fun contains(date: LocalDate): Boolean =
        if (isEndDateInclusive) {
            !date.isBefore(startDate) && !date.isAfter(endDate)
        } else {
            !date.isBefore(startDate) && date.isBefore(endDate)
        }

    fun containsMillis(timestampMillis: Long): Boolean =
        if (isEndDateInclusive) {
            timestampMillis in startMillis..endMillis
        } else {
            timestampMillis in startMillis until endMillis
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
    ): DateRange {
        val cycle = PaycheckCalculator.getActivePayCycle(anchorPayDate, frequency, currentDate)
        return DateRange(
            startDate = cycle.startDate,
            endDate = cycle.endDate,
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
        return DateRange(
            startDate = startDate,
            endDate = endDate,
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
