package com.example.financehome.util

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Standard utility providing consistent date-time conversions across
 * database DAOs, domain calculators, ViewModels, and UI.
 */
object DateTimeUtils {

    /**
     * Converts a [LocalDate] to start-of-day epoch milliseconds in the given [zoneId].
     */
    fun toStartOfDayMillis(date: LocalDate, zoneId: ZoneId = ZoneId.systemDefault()): Long =
        date.atStartOfDay(zoneId).toInstant().toEpochMilli()

    /**
     * Converts a [LocalDate] to end-of-day epoch milliseconds (23:59:59.999) in the given [zoneId].
     */
    fun toEndOfDayMillis(date: LocalDate, zoneId: ZoneId = ZoneId.systemDefault()): Long =
        date.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1

    /**
     * Converts an epoch milliseconds timestamp to a [LocalDate] in the given [zoneId].
     */
    fun toLocalDate(timestampMillis: Long, zoneId: ZoneId = ZoneId.systemDefault()): LocalDate =
        Instant.ofEpochMilli(timestampMillis).atZone(zoneId).toLocalDate()

    /**
     * Converts a [LocalDate] to UTC epoch day.
     */
    fun toEpochDay(date: LocalDate): Long = date.toEpochDay()

    /**
     * Converts a UTC epoch day to [LocalDate].
     */
    fun fromEpochDay(epochDay: Long): LocalDate = LocalDate.ofEpochDay(epochDay)
}
