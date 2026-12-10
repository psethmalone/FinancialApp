/**
 * PLAIN-ENGLISH OVERVIEW:
 * This file is the app's "US Bank Holiday Calendar." Banks do not process direct deposits
 * on Saturdays, Sundays, or federal holidays. If your scheduled payday falls on one of those
 * closed days, employers typically send your direct deposit on the business day right before it.
 *
 * WHY IT LIVES SEPARATELY FROM UI SCREENS ("MATH ENGINE"):
 * Pure date and math files live in the `domain` folder instead of inside screen files so that
 * multiple screens (Paycheck Planner, Calendar, Multi-Month Outlook) can share one trustworthy
 * source of truth—and we can test the calendar math automatically without launching the app UI.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - `PaycheckCalculator` calls `adjustPayDateForBankHoliday` and `isBankHoliday` / `isBankingBusinessDay`
 *   when figuring out the real-world deposit date for every paycheck and building 3-paycheck month lists.
 *
 * SAFE VS. UNSAFE TO EDIT:
 * - SAFE: Adding or updating holiday rules inside `getFederalHolidaysForYear` if US federal banking
 *   holidays ever change.
 * - LEAVE ALONE: `package`, `import` lines, `object BankHolidayUtil`, and function names/parameters.
 */
package com.example.financehome.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * A single shared helper ("singleton object") that knows all US Federal Reserve bank holidays
 * and can shift weekend/holiday paydays backward to the nearest open banking day.
 */
object BankHolidayUtil {

    /**
     * Checks if a given [date] is an official US Federal Reserve holiday (including observed dates).
     *
     * WHY IT CHECKS YEAR - 1 AND YEAR + 1:
     * If Jan 1 falls on a Saturday, its observed holiday is Dec 31 of the previous year!
     * Checking neighboring years catches those year-boundary observed holidays.
     */
    fun isBankHoliday(date: LocalDate): Boolean {
        val year = date.year
        // Combine holidays for this year plus any observed holidays from adjacent years that land in this year.
        val holidays = getFederalHolidaysForYear(year) +
                // Check edge cases around year boundary (e.g. Dec 31 observed New Year's for next year, or Jan 2 observed New Year's for prior year)
                getFederalHolidaysForYear(year - 1).filter { it.year == year } +
                getFederalHolidaysForYear(year + 1).filter { it.year == year }

        return holidays.contains(date)
    }

    /**
     * Checks if a given [date] is a valid banking business day (Monday-Friday, not a federal holiday).
     * Calls [isBankHoliday] after ruling out Saturday and Sunday.
     */
    fun isBankingBusinessDay(date: LocalDate): Boolean {
        // Banks are closed every Saturday and Sunday.
        if (date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY) {
            return false
        }
        // On weekdays, it's a business day only if it isn't a federal holiday.
        return !isBankHoliday(date)
    }

    /**
     * If a scheduled payday ([scheduledDate]) falls on a weekend or bank holiday, shift effective
     * payday backward to the immediately preceding banking business day.
     *
     * Calls [isBankingBusinessDay] in a loop—for example, if a holiday is on Monday and payday was
     * scheduled Monday, it steps back through Sunday and Saturday to land on Friday.
     */
    fun adjustPayDateForBankHoliday(scheduledDate: LocalDate): LocalDate {
        var date = scheduledDate
        // Keep stepping backward 1 day at a time until we land on an open banking day.
        while (!isBankingBusinessDay(date)) {
            date = date.minusDays(1)
        }
        return date
    }

    /**
     * Returns all 11 observed US Federal Reserve holidays for a given calendar [year].
     * Calls [addFixedHolidayWithObservation] for date-based holidays (like July 4) so Saturday
     * holidays move to Friday and Sunday holidays move to Monday.
     */
    fun getFederalHolidaysForYear(year: Int): Set<LocalDate> {
        val holidays = mutableSetOf<LocalDate>()

        // 1. New Year's Day (Jan 1)
        addFixedHolidayWithObservation(holidays, LocalDate.of(year, 1, 1))

        // 2. Martin Luther King Jr. Day (Third Monday in January)
        holidays.add(
            LocalDate.of(year, 1, 1).with(TemporalAdjusters.dayOfWeekInMonth(3, DayOfWeek.MONDAY))
        )

        // 3. Washington's Birthday / Presidents' Day (Third Monday in February)
        holidays.add(
            LocalDate.of(year, 2, 1).with(TemporalAdjusters.dayOfWeekInMonth(3, DayOfWeek.MONDAY))
        )

        // 4. Memorial Day (Last Monday in May)
        holidays.add(
            LocalDate.of(year, 5, 1).with(TemporalAdjusters.lastInMonth(DayOfWeek.MONDAY))
        )

        // 5. Juneteenth National Independence Day (June 19)
        addFixedHolidayWithObservation(holidays, LocalDate.of(year, 6, 19))

        // 6. Independence Day (July 4)
        addFixedHolidayWithObservation(holidays, LocalDate.of(year, 7, 4))

        // 7. Labor Day (First Monday in September)
        holidays.add(
            LocalDate.of(year, 9, 1).with(TemporalAdjusters.firstInMonth(DayOfWeek.MONDAY))
        )

        // 8. Columbus Day (Second Monday in October)
        holidays.add(
            LocalDate.of(year, 10, 1).with(TemporalAdjusters.dayOfWeekInMonth(2, DayOfWeek.MONDAY))
        )

        // 9. Veterans Day (November 11)
        addFixedHolidayWithObservation(holidays, LocalDate.of(year, 11, 11))

        // 10. Thanksgiving Day (Fourth Thursday in November)
        holidays.add(
            LocalDate.of(year, 11, 1).with(TemporalAdjusters.dayOfWeekInMonth(4, DayOfWeek.THURSDAY))
        )

        // 11. Christmas Day (December 25)
        addFixedHolidayWithObservation(holidays, LocalDate.of(year, 12, 25))

        return holidays
    }

    /**
     * Helper that adds a fixed-date holiday (e.g., Dec 25) to [set], applying Federal Reserve
     * observation rules: Saturday shifts to Friday, Sunday shifts to Monday.
     */
    private fun addFixedHolidayWithObservation(set: MutableSet<LocalDate>, fixedDate: LocalDate) {
        when (fixedDate.dayOfWeek) {
            DayOfWeek.SATURDAY -> set.add(fixedDate.minusDays(1)) // Observed Friday
            DayOfWeek.SUNDAY -> set.add(fixedDate.plusDays(1))   // Observed Monday
            else -> set.add(fixedDate)
        }
    }
}
