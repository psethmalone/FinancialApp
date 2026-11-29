package com.example.financehome.domain

import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionSource
import com.example.financehome.data.model.TransactionType
import com.example.financehome.util.DateTimeUtils
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class DateRangeHelperTest {

    private val zoneId = ZoneOffset.UTC

    @Test
    fun testGetPayPeriodRange_biWeekly() {
        val anchor = LocalDate.of(2026, 11, 13) // Friday
        val current = LocalDate.of(2026, 11, 20) // Friday between anchor and next pay date
        val range = DateRangeHelper.getPayPeriodRange(anchor, PayFrequency.BI_WEEKLY, current)

        assertEquals(LocalDate.of(2026, 11, 13), range.startDate)
        assertEquals(LocalDate.of(2026, 11, 27), range.endDate)
        assertTrue(range.isEndExclusive)

        // Contains checks
        assertTrue(range.contains(LocalDate.of(2026, 11, 13)))
        assertTrue(range.contains(LocalDate.of(2026, 11, 26)))
        assertFalse(range.contains(LocalDate.of(2026, 11, 27))) // Exclusive
        assertFalse(range.contains(LocalDate.of(2026, 11, 12)))

        // Millis contains checks
        val startMs = DateTimeUtils.toStartOfDayMillis(LocalDate.of(2026, 11, 13))
        val midMs = DateTimeUtils.toStartOfDayMillis(LocalDate.of(2026, 11, 20))
        val endMs = DateTimeUtils.toStartOfDayMillis(LocalDate.of(2026, 11, 27))
        assertTrue(range.containsMillis(startMs))
        assertTrue(range.containsMillis(midMs))
        assertFalse(range.containsMillis(endMs)) // Exclusive
    }

    @Test
    fun testGetCalendarMonthRange() {
        val current = LocalDate.of(2026, 2, 14) // 2026 is non-leap year (28 days in Feb)
        val range = DateRangeHelper.getCalendarMonthRange(current)

        assertEquals(LocalDate.of(2026, 2, 1), range.startDate)
        assertEquals(LocalDate.of(2026, 2, 28), range.endDate)
        assertFalse(range.isEndExclusive) // Inclusive

        assertTrue(range.contains(LocalDate.of(2026, 2, 1)))
        assertTrue(range.contains(LocalDate.of(2026, 2, 28)))
        assertFalse(range.contains(LocalDate.of(2026, 3, 1)))

        val endOfDayFeb28 = DateTimeUtils.toEndOfDayMillis(LocalDate.of(2026, 2, 28))
        assertTrue(range.containsMillis(endOfDayFeb28))
        val startOfMarch1 = DateTimeUtils.toStartOfDayMillis(LocalDate.of(2026, 3, 1))
        assertFalse(range.containsMillis(startOfMarch1))
    }

    @Test
    fun testGetCustomRange() {
        val start = LocalDate.of(2026, 5, 10)
        val end = LocalDate.of(2026, 5, 20)
        val range = DateRangeHelper.getCustomRange(start, end)

        assertEquals(start, range.startDate)
        assertEquals(end, range.endDate)
        assertFalse(range.isEndExclusive)

        assertTrue(range.contains(start))
        assertTrue(range.contains(end))
        assertFalse(range.contains(LocalDate.of(2026, 5, 9)))
        assertFalse(range.contains(LocalDate.of(2026, 5, 21)))

        val endOfEnd = DateTimeUtils.toEndOfDayMillis(end)
        assertTrue(range.containsMillis(endOfEnd))
    }

    @Test
    fun testGetRangeForAnalytics_allPeriods() {
        val today = LocalDate.of(2026, 5, 20)

        // THIS_MONTH: May 1 to May 31 (full calendar month)
        val thisMonth = DateRangeHelper.getRangeForAnalytics(AnalyticsPeriod.THIS_MONTH, today)
        assertEquals(LocalDate.of(2026, 5, 1), thisMonth.startDate)
        assertEquals(LocalDate.of(2026, 5, 31), thisMonth.endDate)

        // LAST_MONTH: April 1 to April 30
        val lastMonth = DateRangeHelper.getRangeForAnalytics(AnalyticsPeriod.LAST_MONTH, today)
        assertEquals(LocalDate.of(2026, 4, 1), lastMonth.startDate)
        assertEquals(LocalDate.of(2026, 4, 30), lastMonth.endDate)

        // LAST_30_DAYS: April 21 to May 20
        val last30 = DateRangeHelper.getRangeForAnalytics(AnalyticsPeriod.LAST_30_DAYS, today)
        assertEquals(today.minusDays(29), last30.startDate)
        assertEquals(today, last30.endDate)

        // LAST_90_DAYS: 89 days ago to today
        val last90 = DateRangeHelper.getRangeForAnalytics(AnalyticsPeriod.LAST_90_DAYS, today)
        assertEquals(today.minusDays(89), last90.startDate)
        assertEquals(today, last90.endDate)

        // ALL_TIME: earliest tx to today
        val earliestDate = LocalDate.of(2025, 1, 10)
        val tx = Transaction(
            id = "tx1",
            amount = 10.0,
            merchant = "Old Store",
            category = "Other",
            type = TransactionType.DEBIT,
            source = TransactionSource.MANUAL,
            timestampMillis = earliestDate.atStartOfDay(zoneId).toInstant().toEpochMilli(),
            rawNotificationText = null,
            notes = null,
            isDiscretionary = false
        )
        val allTime = DateRangeHelper.getRangeForAnalytics(AnalyticsPeriod.ALL_TIME, today, listOf(tx), zoneId)
        assertEquals(earliestDate, allTime.startDate)
        assertEquals(today, allTime.endDate)
    }

    @Test
    fun testInvertedDates_normalizedSafely() {
        val start = LocalDate.of(2026, 12, 1)
        val end = LocalDate.of(2026, 11, 1)

        val custom = DateRangeHelper.getCustomRange(start, end)
        assertTrue(custom.startDate <= custom.endDate)
        assertEquals(LocalDate.of(2026, 11, 1), custom.startDate)
        assertEquals(LocalDate.of(2026, 12, 1), custom.endDate)

        val directRange = DateRange(start, end, isEndDateInclusive = false)
        assertFalse(directRange.containsMillis(-1L))
    }
}
