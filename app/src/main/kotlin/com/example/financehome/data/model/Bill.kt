package com.example.financehome.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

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
 * [dueDayOfMonth] ranges from 1 to 31.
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
     * based on [recurrence].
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
        if (nextDueDateEpochDay > 0L) {
            return LocalDate.ofEpochDay(nextDueDateEpochDay)
        }
        val thisMonthDue = try {
            currentDate.withDayOfMonth(minOf(dueDayOfMonth, currentDate.lengthOfMonth()))
        } catch (_: Exception) {
            currentDate
        }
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
        if (lastSettledDateEpochDay != null) {
            return date.toEpochDay() == lastSettledDateEpochDay
        }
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
                listOf(ym.atDay(minOf(dueDayOfMonth.coerceIn(1, 31), ym.lengthOfMonth())))
            }
            BillRecurrence.WEEKLY, BillRecurrence.BI_WEEKLY -> {
                val stepDays = if (recurrence == BillRecurrence.WEEKLY) 7L else 14L
                val anchor = when {
                    nextDueDateEpochDay > 0L -> LocalDate.ofEpochDay(nextDueDateEpochDay)
                    lastSettledDateEpochDay != null -> LocalDate.ofEpochDay(lastSettledDateEpochDay)
                    createdAtMillis > 0L -> Instant.ofEpochMilli(createdAtMillis).atZone(ZoneId.systemDefault()).toLocalDate()
                        .let { created -> created.withDayOfMonth(minOf(dueDayOfMonth.coerceIn(1, 31), created.lengthOfMonth())) }
                    else -> ym.atDay(minOf(dueDayOfMonth.coerceIn(1, 31), ym.lengthOfMonth()))
                }
                val diff = monthStart.toEpochDay() - anchor.toEpochDay()
                val rem = Math.floorMod(diff, stepDays)
                var cursor = if (rem == 0L) monthStart else monthStart.plusDays(stepDays - rem)
                val result = mutableListOf<LocalDate>()
                while (!cursor.isAfter(monthEnd)) {
                    result.add(cursor)
                    cursor = cursor.plusDays(stepDays)
                }
                result
            }
            BillRecurrence.YEARLY -> {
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
     * (supporting all recurrence cadences).
     */
    fun findNearestDueDate(referenceDate: LocalDate, maxWindowDays: Long? = null): LocalDate? {
        val baseYm = YearMonth.from(referenceDate)
        val candidates = listOf(baseYm.minusMonths(1), baseYm, baseYm.plusMonths(1))
            .flatMap { ym -> getDueDatesInMonth(ym.year, ym.monthValue) }
            .distinct()
        val window = maxWindowDays ?: when (recurrence) {
            BillRecurrence.WEEKLY -> 4L
            BillRecurrence.BI_WEEKLY -> 7L
            BillRecurrence.MONTHLY, BillRecurrence.YEARLY -> 15L
        }
        return candidates
            .map { d -> d to abs(ChronoUnit.DAYS.between(referenceDate, d)) }
            .filter { it.second <= window }
            .minByOrNull { it.second }
            ?.first
    }

    /**
     * Advances a concrete due date by one recurrence interval.
     */
    fun advanceDueDate(currentDue: LocalDate): LocalDate {
        return when (recurrence) {
            BillRecurrence.MONTHLY -> {
                val nextMonth = currentDue.plusMonths(1)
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
