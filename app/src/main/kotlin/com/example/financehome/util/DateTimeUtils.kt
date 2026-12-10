/**
 * PLAIN-ENGLISH OVERVIEW OF THIS FILE:
 * (a) What this file is:
 *     A shared "date converter" toolkit. Computers store timestamps as huge numbers called
 *     "epoch milliseconds" (milliseconds since January 1, 1970), while humans think in calendar
 *     dates like "2026-12-08". This file converts cleanly back and forth so every part of the
 *     app agrees on when a day starts and ends.
 * (b) How it connects to the rest of the app:
 *     - Used by database queries (DAOs), calculators, ViewModels, and UI screens whenever
 *       filtering transactions, bills, or cash flow by day, week, or month.
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Leave this file alone! Changing the math here (even by 1 millisecond) could cause
 *       transactions near midnight to be counted in the wrong day or month.
 */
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
     * Converts a calendar [LocalDate] to the exact millisecond timestamp of 00:00:00.000
     * (midnight at the start of that day) in the given time zone [zoneId].
     */
    fun toStartOfDayMillis(date: LocalDate, zoneId: ZoneId = ZoneId.systemDefault()): Long =
        date.atStartOfDay(zoneId).toInstant().toEpochMilli()

    /**
     * Converts a calendar [LocalDate] to the exact millisecond timestamp of 23:59:59.999
     * (one millisecond before the next day starts) by taking tomorrow's midnight and subtracting 1.
     */
    fun toEndOfDayMillis(date: LocalDate, zoneId: ZoneId = ZoneId.systemDefault()): Long =
        date.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1

    /**
     * Converts a stored millisecond timestamp back into a human calendar [LocalDate] in [zoneId].
     */
    fun toLocalDate(timestampMillis: Long, zoneId: ZoneId = ZoneId.systemDefault()): LocalDate =
        Instant.ofEpochMilli(timestampMillis).atZone(zoneId).toLocalDate()

    /**
     * Converts a [LocalDate] to a whole-number "epoch day" (days since Jan 1, 1970 UTC), useful
     * for compact date storage and simple day-difference math.
     */
    fun toEpochDay(date: LocalDate): Long = date.toEpochDay()

    /**
     * Converts a UTC epoch day number back into a calendar [LocalDate].
     */
    fun fromEpochDay(epochDay: Long): LocalDate = LocalDate.ofEpochDay(epochDay)
}
