/**
 * PLAIN-ENGLISH OVERVIEW:
 * This file is the heart of the app's financial "Math Engine." It answers the big everyday
 * paycheck questions:
 * 1. **Scheduling Paydays & Bank Holiday Shifts**: Given one known payday (`anchorPayDate`) and
 *    how often you get paid (`WEEKLY`, `BI_WEEKLY`, `SEMI_MONTHLY`, `MONTHLY`), what are all
 *    your past/future paydays—and if one lands on a weekend or US federal holiday, which earlier
 *    business day does the bank actually deposit it?
 * 2. **Work Periods (Week 1 & Week 2)**: Aligns time-clock shifts and travel weeks to your real
 *    work schedule (for example, Sun–Sat paid the following Friday).
 * 3. **Safe-to-Spend Cushion & Deficit Smoothing**: Equalizes annual bills/debts into a steady
 *    per-paycheck reserve, deducts real spending, optionally lifts the cushion with spare cash
 *    buffer above your safety floor, and warns/pre-reserves cash before heavy-bill future checks.
 * 4. **Monthly Per-Cycle Income & Multi-Month Outlook**: Combines wages (including overtime,
 *    holiday, and sick pay) + travel per diem + travel bonuses + settled/pending work refunds to
 *    project where your checking balance will end up this month and in future months.
 *
 * WHY IT LIVES SEPARATELY FROM UI SCREENS ("MATH ENGINE"):
 * Putting ~2,000 lines of calendar, payroll, and cash-runway formulas in a pure Kotlin file—
 * completely separate from Jetpack Compose UI screens—means:
 * - Multiple screens (Home Dashboard, Paycheck Planner, Cash Flow, Bills & Debts, Work Travel)
 *   all get the exact same numbers without copy-pasting math.
 * - Automated unit tests can run thousands of calendar/holiday edge cases in milliseconds without
 *   needing a phone or emulator.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Calls `BankHolidayUtil` for weekend/federal-holiday payday shifts.
 * - Calls `WageCalculator` (`summarizePeriodPunches`) for logged time-clock shift pay.
 * - Calls `TravelCalculator` (`calculatePayPeriodCompensation`) for per diem & weekly bonuses.
 * - Calls `DateRangeHelper` (`getPayPeriodRange`, `getCalendarMonthRange`, `getCustomRange`) so
 *   transactions line up with the exact same boundaries used in Analytics.
 * - Calls `TransactionSpendingRules` (`isQualifiedSpending`, `isInternalTransfer`,
 *   `isWorkReimbursable`, `isRefundOrCredit`) so transfers, card payments, and work expenses
 *   don't skew personal Safe-to-Spend numbers.
 *
 * SAFE VS. UNSAFE TO EDIT:
 * - SAFE: Nothing here should usually need beginner tweaks—user-editable values live in
 *   `PaycheckConfig`, `WageConfig`, `TravelPayConfig`, and `SpendingAlertConfig` defaults.
 * - LEAVE ALONE: Modular arithmetic (`Math.floorMod`), exclusive vs. inclusive date boundaries,
 *   deficit smoothing phases, and spending filter calls.
 */
package com.example.financehome.domain

import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.BillOccurrenceEntity
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.RefundableExpenseEntity
import com.example.financehome.data.model.ShiftStatus
import com.example.financehome.data.model.TimePunchEntity
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionType
import com.example.financehome.data.model.TravelWeekEntity
import com.example.financehome.data.model.isBillPaidForDate
import com.example.financehome.util.DateTimeUtils
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Master pure-Kotlin calculation engine for paydays, work periods, Safe-to-Spend,
 * multi-period deficit smoothing, monthly per-cycle income, and multi-month cash runway.
 */
object PaycheckCalculator {

    /**
     * Calculates the equalized and window-matched paycheck allocation for fixed obligations.
     *
     * Equalized Reserve Formula:
     * - Annual Fixed Nut = `(Monthly Bills + Monthly Minimum Debt Payments) * 12`
     * - Per-Paycheck Reserve = `Annual Fixed Nut / Paychecks Per Year`
     * - Safe-To-Spend = `Take-Home Pay - Per-Paycheck Reserve`
     *
     * WHY IT CALLS OTHER HELPERS:
     * - [calculateNextEffectivePayDate], [calculateFollowingPayDate], and [adjustPayDateForSchedule]
     *   pinpoint the exact bank-holiday-adjusted current and next paydays.
     * - [getScheduledObligationsForPeriod] finds which specific bills/debts are due before the next check.
     * - [projectUpcomingPayPeriods] simulates the next 3 paychecks and runs deficit smoothing.
     * - [findThreePaycheckMonths] highlights upcoming bonus 3-paycheck months for bi-weekly earners.
     */
    fun calculateBreakdown(
        bills: List<Bill>,
        debts: List<Debt>,
        config: PaycheckConfig,
        currentDate: LocalDate = LocalDate.now(),
        currentTakeHomePay: Double = config.typicalTakeHomePay,
        baselineTakeHomePay: Double = config.typicalTakeHomePay,
        isCurrentPeriodOvertime: Boolean = false,
        currentPeriodOvertimeHours: Double = 0.0,
        availableCashBuffer: Double = 0.0,
        occurrences: List<BillOccurrenceEntity> = emptyList(),
        wageEstimate: WageEstimate? = null,
        travelCompensation: PayPeriodTravelCompensation = PayPeriodTravelCompensation()
    ): PaycheckBreakdown {
        // Step 1: Convert all bills (even weekly/yearly) to monthly equivalents, add debt minimums,
        // multiply by 12 for the yearly fixed nut, then divide evenly across all paychecks per year.
        val totalMonthlyBills = bills.sumOf { it.monthlyEquivalentAmount() }
        val totalMonthlyDebtMinimums = debts.sumOf { it.minimumPayment }
        val totalMonthlyFixedNut = totalMonthlyBills + totalMonthlyDebtMinimums
        val annualFixedNut = totalMonthlyFixedNut * 12.0

        val perPaycheckReserve = if (config.frequency.paychecksPerYear > 0) {
            annualFixedNut / config.frequency.paychecksPerYear
        } else {
            0.0
        }

        // Step 2: Baseline safe to spend (standard recurring cushion before temporary overtime/bonuses)
        val baselineSafeToSpend = baselineTakeHomePay - perPaycheckReserve
        val effectiveIsCurrentPeriodOvertime = isCurrentPeriodOvertime || (currentTakeHomePay > baselineTakeHomePay + 0.01)

        // Step 3: Anchor payday & upcoming effective pay dates (advancing past already-deposited holiday early paydays)
        val anchorPayDate = LocalDate.ofEpochDay(config.anchorPayDateEpochDay)
        val (nominalCurrentPayDate, currentPayDate) = calculateNextEffectivePayDate(anchorPayDate, config.frequency, currentDate)
        val nominalFollowingPayDate = calculateFollowingPayDate(nominalCurrentPayDate, config.frequency, anchorPayDate.dayOfMonth)
        val followingPayDate = adjustPayDateForSchedule(nominalFollowingPayDate, anchorPayDate, config.frequency)
        val daysUntilPay = ChronoUnit.DAYS.between(currentDate, currentPayDate).coerceAtLeast(0)

        // Step 4: Obligations (bills + debts) due in this exact pay window
        val obligationsDueInPeriod = getScheduledObligationsForPeriod(
            bills = bills,
            debts = debts,
            nominalStart = nominalCurrentPayDate,
            nominalEnd = nominalFollowingPayDate,
            effectiveStart = currentPayDate,
            effectiveEnd = followingPayDate,
            frequency = config.frequency,
            currentDate = currentDate,
            occurrences = occurrences
        )
        val windowBillsTotal = obligationsDueInPeriod.filter { it.type == ObligationType.BILL }.sumOf { it.amount }
        val windowDebtsTotal = obligationsDueInPeriod.filter { it.type == ObligationType.DEBT }.sumOf { it.amount }
        val windowObligationsTotal = windowBillsTotal + windowDebtsTotal

        val unpaidWindowBillsTotal = obligationsDueInPeriod.filter { it.type == ObligationType.BILL && !it.isPaid }.sumOf { it.amount }
        val unpaidWindowDebtsTotal = obligationsDueInPeriod.filter { it.type == ObligationType.DEBT && !it.isPaid }.sumOf { it.amount }
        val unpaidWindowObligationsTotal = unpaidWindowBillsTotal + unpaidWindowDebtsTotal

        // Variance between steady deposit reserve and cash actually needed in this specific window
        val windowVariance = perPaycheckReserve - windowObligationsTotal

        // Recommended buffer in bills checking account (at least the largest single bill or heavy-window shortfall)
        val maxSingleObligation = maxOf(
            bills.maxOfOrNull { it.amount } ?: 0.0,
            debts.maxOfOrNull { it.minimumPayment } ?: 0.0
        )
        val recommendedBuffer = maxOf(maxSingleObligation, (windowObligationsTotal - perPaycheckReserve).coerceAtLeast(0.0))

        // Step 5: Multi-pay period forward projection:
        // Period 1 uses currentTakeHomePay (actual hours logged).
        // Periods 2+ strictly use baselineTakeHomePay (standard 40 hrs/wk baseline).
        val upcomingPayPeriods = projectUpcomingPayPeriods(
            bills = bills,
            debts = debts,
            firstPayDate = nominalCurrentPayDate,
            frequency = config.frequency,
            currentTakeHomePay = currentTakeHomePay,
            baselineTakeHomePay = baselineTakeHomePay,
            periodCount = 3,
            availableCashBuffer = availableCashBuffer,
            preferredAnchorDay = anchorPayDate.dayOfMonth,
            anchorPayDate = anchorPayDate,
            occurrences = occurrences
        )

        // Step 6: Current pay period safe to spend (incorporates current hours/overtime/verified pay)
        val currentSafeToSpend = currentTakeHomePay - perPaycheckReserve
        val safeToSpend = currentSafeToSpend
        val isSurplus = safeToSpend >= 0.0
        val deficitAmount = if (!isSurplus) -safeToSpend else 0.0

        val daysInPeriod = config.frequency.daysInPeriod
        val dailySafeToSpend = if (daysInPeriod > 0) {
            maxOf(0.0, safeToSpend / daysInPeriod)
        } else {
            0.0
        }

        // Step 7: 3-Paycheck Bonus Months (for bi-weekly schedules)
        val threePayMonths = if (config.frequency == PayFrequency.BI_WEEKLY) {
            findThreePaycheckMonths(currentDate.year, anchorPayDate, includeNextYearIfLate = true, currentDate = currentDate)
        } else {
            emptyList()
        }

        // Step 8: Merge wage estimate details and travel per diem / bonus totals
        val week1GrossPay = wageEstimate?.week1Breakdown?.totalGrossPay ?: 0.0
        val week2GrossPay = wageEstimate?.week2Breakdown?.totalGrossPay ?: 0.0
        val holidayHoursTotal = wageEstimate?.holidayHours ?: 0.0
        val holidayPayTotal = wageEstimate?.holidayPay ?: 0.0
        val travelPerDiemTotal = travelCompensation.perDiemTotal
        val travelBonusTotal = travelCompensation.bonusTotal
        val travelCompensationTotal = travelCompensation.totalExtraIncome
        val combinedAnticipatedPayout = if (wageEstimate != null) {
            wageEstimate.grossPay + travelCompensationTotal
        } else {
            currentTakeHomePay
        }

        return PaycheckBreakdown(
            totalMonthlyBills = totalMonthlyBills,
            totalMonthlyDebtMinimums = totalMonthlyDebtMinimums,
            totalMonthlyFixedNut = totalMonthlyFixedNut,
            annualFixedNut = annualFixedNut,
            perPaycheckReserve = perPaycheckReserve,
            perPaycheckSafeToSpend = safeToSpend,
            dailySafeToSpend = dailySafeToSpend,
            isSurplus = isSurplus,
            deficitAmount = deficitAmount,
            currentPayDate = currentPayDate,
            followingPayDate = followingPayDate,
            daysUntilPay = daysUntilPay,
            windowBillsTotal = windowBillsTotal,
            windowDebtsTotal = windowDebtsTotal,
            windowObligationsTotal = windowObligationsTotal,
            obligationsDueInPeriod = obligationsDueInPeriod,
            windowVariance = windowVariance,
            recommendedBuffer = recommendedBuffer,
            upcomingPayPeriods = upcomingPayPeriods,
            threePaycheckMonths = threePayMonths,
            currentTakeHomePay = currentTakeHomePay,
            baselineTakeHomePay = baselineTakeHomePay,
            currentSafeToSpend = currentSafeToSpend,
            baselineSafeToSpend = baselineSafeToSpend,
            isCurrentPeriodOvertime = effectiveIsCurrentPeriodOvertime,
            currentPeriodOvertimeHours = currentPeriodOvertimeHours,
            currentPeriodReserveHeldForFutureChecks = upcomingPayPeriods.firstOrNull()?.reserveHeldForFutureChecks ?: 0.0,
            unpaidWindowBillsTotal = unpaidWindowBillsTotal,
            unpaidWindowDebtsTotal = unpaidWindowDebtsTotal,
            unpaidWindowObligationsTotal = unpaidWindowObligationsTotal,
            week1GrossPay = week1GrossPay,
            week2GrossPay = week2GrossPay,
            holidayHoursTotal = holidayHoursTotal,
            holidayPayTotal = holidayPayTotal,
            travelPerDiemTotal = travelPerDiemTotal,
            travelBonusTotal = travelBonusTotal,
            travelCompensationTotal = travelCompensationTotal,
            combinedAnticipatedPayout = combinedAnticipatedPayout
        )
    }

    /**
     * Splits [hours] worked in a week into standard regular hours and overtime hours
     * above [regularThreshold] (usually 40 hrs) without mixing non-worked holiday credit hours.
     */
    fun splitStandardAndOvertimeHours(
        hours: Double,
        regularThreshold: Double = 40.0
    ): Pair<Double, Double> {
        val clampedHours = maxOf(0.0, hours)
        val threshold = maxOf(0.0, regularThreshold)
        val regular = minOf(clampedHours, threshold)
        val overtime = maxOf(0.0, clampedHours - threshold)
        return regular to overtime
    }

    /**
     * Computes weekly gross wage components across worked regular/overtime hours,
     * dedicated holiday hours/bonuses, and paid sick hours/pay without altering standard overtime thresholds.
     *
     * Calls [splitStandardAndOvertimeHours] first, and is called by `WageCalculator` for both
     * manual hour configs and punched time-clock shift summaries.
     */
    fun calculateWeeklyGrossPay(
        workedHours: Double,
        hourlyRate: Double,
        overtimeMultiplier: Double = 1.5,
        holidayHours: Double = 0.0,
        holidayPayRate: Double = maxOf(0.0, hourlyRate) * maxOf(0.0, overtimeMultiplier),
        holidayBonusAmount: Double = 0.0,
        overtimeThresholdHours: Double = 40.0,
        sickHours: Double = 0.0,
        sickPayRate: Double = maxOf(0.0, hourlyRate),
        sickBonusAmount: Double = 0.0
    ): WeeklyGrossBreakdown {
        val (regularHours, overtimeHours) = splitStandardAndOvertimeHours(workedHours, overtimeThresholdHours)
        val safeRate = maxOf(0.0, hourlyRate)
        val safeOtMult = maxOf(0.0, overtimeMultiplier)
        val regularPay = regularHours * safeRate
        val overtimePay = overtimeHours * safeRate * safeOtMult
        val safeHolidayHours = maxOf(0.0, holidayHours)
        val safeHolidayRate = maxOf(0.0, holidayPayRate)
        val holidayHourlyPay = safeHolidayHours * safeHolidayRate
        val safeHolidayBonus = maxOf(0.0, holidayBonusAmount)
        val safeSickHours = maxOf(0.0, sickHours)
        val safeSickRate = maxOf(0.0, sickPayRate)
        val sickHourlyPay = safeSickHours * safeSickRate
        val safeSickBonus = maxOf(0.0, sickBonusAmount)
        val totalHolidayPay = holidayHourlyPay + safeHolidayBonus
        val totalSickPay = sickHourlyPay + safeSickBonus
        return WeeklyGrossBreakdown(
            regularHours = regularHours,
            overtimeHours = overtimeHours,
            holidayHours = safeHolidayHours,
            regularPay = regularPay,
            overtimePay = overtimePay,
            holidayHourlyPay = holidayHourlyPay,
            holidayBonusAmount = safeHolidayBonus,
            totalHolidayPay = totalHolidayPay,
            sickHours = safeSickHours,
            sickHourlyPay = sickHourlyPay,
            sickBonusAmount = safeSickBonus,
            totalSickPay = totalSickPay,
            totalGrossPay = regularPay + overtimePay + totalHolidayPay + totalSickPay
        )
    }

    /**
     * Calculates the next scheduled ("nominal") payday on or after [currentDate] based on
     * [anchorPayDate] and [frequency], before any bank holiday shifts.
     *
     * For `WEEKLY` and `BI_WEEKLY`, uses `Math.floorMod` (day-remainder math) so even if the
     * anchor date was set years ago, it jumps straight to the right cycle without looping.
     * For `SEMI_MONTHLY` and `MONTHLY`, clamps to the length of shorter months (like February).
     */
    fun calculateNextPayDate(
        anchorPayDate: LocalDate,
        frequency: PayFrequency,
        currentDate: LocalDate = LocalDate.now()
    ): LocalDate {
        val daysDiff = currentDate.toEpochDay() - anchorPayDate.toEpochDay()

        return when (frequency) {
            PayFrequency.BI_WEEKLY -> {
                val rem = Math.floorMod(daysDiff, 14L)
                if (rem == 0L) currentDate else currentDate.plusDays(14L - rem)
            }
            PayFrequency.WEEKLY -> {
                val rem = Math.floorMod(daysDiff, 7L)
                if (rem == 0L) currentDate else currentDate.plusDays(7L - rem)
            }
            PayFrequency.SEMI_MONTHLY -> {
                // Usually 1st & 15th or 15th & Last Day. Anchor gives the baseline days of month.
                val anchorDay = anchorPayDate.dayOfMonth
                val secondPayDay = if (anchorDay <= 15) {
                    (anchorDay + 15).coerceAtMost(30)
                } else {
                    (anchorDay - 15).coerceAtLeast(1)
                }
                val d1 = minOf(anchorDay, secondPayDay)
                val d2 = maxOf(anchorDay, secondPayDay)

                val cDay = currentDate.dayOfMonth
                when {
                    cDay <= d1 -> currentDate.withDayOfMonth(minOf(d1, currentDate.lengthOfMonth()))
                    cDay <= d2 -> currentDate.withDayOfMonth(minOf(d2, currentDate.lengthOfMonth()))
                    else -> {
                        val nextMonth = currentDate.plusMonths(1)
                        nextMonth.withDayOfMonth(minOf(d1, nextMonth.lengthOfMonth()))
                    }
                }
            }
            PayFrequency.MONTHLY -> {
                val anchorDay = anchorPayDate.dayOfMonth
                if (currentDate.dayOfMonth <= anchorDay) {
                    currentDate.withDayOfMonth(minOf(anchorDay, currentDate.lengthOfMonth()))
                } else {
                    val nextMonth = currentDate.plusMonths(1)
                    nextMonth.withDayOfMonth(minOf(anchorDay, nextMonth.lengthOfMonth()))
                }
            }
        }
    }

    /**
     * Shifts a scheduled [nominalDate] backward if it lands on a bank holiday or weekend,
     * calling [BankHolidayUtil].
     *
     * Special rule: if the user explicitly anchored a Weekly or Bi-Weekly payday on a Saturday
     * or Sunday (for example, a weekend paycard payout), we preserve that weekend day UNLESS it
     * happens to be a federal bank holiday.
     */
    fun adjustPayDateForSchedule(
        nominalDate: LocalDate,
        anchorPayDate: LocalDate,
        frequency: PayFrequency
    ): LocalDate {
        val isFixedWeekendSchedule = (frequency == PayFrequency.WEEKLY || frequency == PayFrequency.BI_WEEKLY) &&
            (anchorPayDate.dayOfWeek == DayOfWeek.SATURDAY || anchorPayDate.dayOfWeek == DayOfWeek.SUNDAY)
        return if (isFixedWeekendSchedule) {
            if (BankHolidayUtil.isBankHoliday(nominalDate)) {
                var d = nominalDate.minusDays(1)
                while (!BankHolidayUtil.isBankingBusinessDay(d)) d = d.minusDays(1)
                d
            } else {
                nominalDate
            }
        } else {
            BankHolidayUtil.adjustPayDateForBankHoliday(nominalDate)
        }
    }

    /**
     * Returns `(nominalPayDate, effectivePayDate)` such that `effectivePayDate >= currentDate`,
     * avoiding stale dates in the past when a weekend/holiday backward shift already settled yesterday.
     *
     * Calls [calculateNextPayDate], [adjustPayDateForSchedule], and [calculateFollowingPayDate].
     */
    fun calculateNextEffectivePayDate(
        anchorPayDate: LocalDate,
        frequency: PayFrequency,
        currentDate: LocalDate = LocalDate.now()
    ): Pair<LocalDate, LocalDate> {
        var nominal = calculateNextPayDate(anchorPayDate, frequency, currentDate)
        var effective = adjustPayDateForSchedule(nominal, anchorPayDate, frequency)
        var guard = 0
        // Example: if payday was Saturday May 2 (shifted to Friday May 1) and today is Saturday May 2,
        // Friday's check already deposited! Advance to the following paycheck cycle.
        while (effective.isBefore(currentDate) && guard < 4) {
            nominal = calculateFollowingPayDate(nominal, frequency, anchorPayDate.dayOfMonth)
            effective = adjustPayDateForSchedule(nominal, anchorPayDate, frequency)
            guard++
        }
        return nominal to effective
    }

    /**
     * Calculates the nominal pay date immediately following [payDate], preserving
     * [preferredAnchorDay] so a 31st-of-month schedule doesn't permanently shrink to the 28th
     * after passing through February.
     */
    fun calculateFollowingPayDate(
        payDate: LocalDate,
        frequency: PayFrequency,
        preferredAnchorDay: Int? = null
    ): LocalDate {
        return when (frequency) {
            PayFrequency.BI_WEEKLY -> payDate.plusDays(14)
            PayFrequency.WEEKLY -> payDate.plusDays(7)
            PayFrequency.SEMI_MONTHLY -> {
                val baseDay = preferredAnchorDay ?: payDate.dayOfMonth
                val secondDay = if (baseDay <= 15) {
                    (baseDay + 15).coerceAtMost(30)
                } else {
                    (baseDay - 15).coerceAtLeast(1)
                }
                val d1 = minOf(baseDay, secondDay)
                val d2 = maxOf(baseDay, secondDay)
                val thisMonthSecond = minOf(d2, payDate.lengthOfMonth())
                if (payDate.dayOfMonth < thisMonthSecond) {
                    payDate.withDayOfMonth(thisMonthSecond)
                } else {
                    val nextMonth = payDate.plusMonths(1)
                    nextMonth.withDayOfMonth(minOf(d1, nextMonth.lengthOfMonth()))
                }
            }
            PayFrequency.MONTHLY -> {
                val targetDay = preferredAnchorDay ?: payDate.dayOfMonth
                val nextMonth = payDate.plusMonths(1)
                nextMonth.withDayOfMonth(minOf(targetDay, nextMonth.lengthOfMonth()))
            }
        }
    }

    /**
     * Calculates the nominal pay date immediately preceding [payDate], mirroring [calculateFollowingPayDate].
     */
    fun calculatePreviousPayDate(
        payDate: LocalDate,
        frequency: PayFrequency,
        preferredAnchorDay: Int? = null
    ): LocalDate {
        return when (frequency) {
            PayFrequency.BI_WEEKLY -> payDate.minusDays(14)
            PayFrequency.WEEKLY -> payDate.minusDays(7)
            PayFrequency.SEMI_MONTHLY -> {
                val baseDay = preferredAnchorDay ?: payDate.dayOfMonth
                val secondDay = if (baseDay <= 15) {
                    (baseDay + 15).coerceAtMost(30)
                } else {
                    (baseDay - 15).coerceAtLeast(1)
                }
                val d1 = minOf(baseDay, secondDay)
                val d2 = maxOf(baseDay, secondDay)
                val thisMonthSecond = minOf(d2, payDate.lengthOfMonth())
                if (payDate.dayOfMonth > d1) {
                    if (payDate.dayOfMonth > thisMonthSecond) {
                        payDate.withDayOfMonth(thisMonthSecond)
                    } else {
                        payDate.withDayOfMonth(minOf(d1, payDate.lengthOfMonth()))
                    }
                } else {
                    val prevMonth = payDate.minusMonths(1)
                    prevMonth.withDayOfMonth(minOf(d2, prevMonth.lengthOfMonth()))
                }
            }
            PayFrequency.MONTHLY -> {
                val targetDay = preferredAnchorDay ?: payDate.dayOfMonth
                val prevMonth = payDate.minusMonths(1)
                prevMonth.withDayOfMonth(minOf(targetDay, prevMonth.lengthOfMonth()))
            }
        }
    }

    /**
     * Determines the exact active pay cycle window `[startDate, endDate)` containing [currentDate],
     * accounting for pay frequency and bank holiday adjustments.
     *
     * Calls [getEffectivePayDatesForMonth] across a 5-month window (`-2..+2`) so holiday shifts
     * across month/year boundaries are always captured accurately.
     */
    fun getActivePayCycle(
        anchorPayDate: LocalDate,
        frequency: PayFrequency,
        currentDate: LocalDate = LocalDate.now()
    ): PayCycleWindow {
        val ym = YearMonth.from(currentDate)
        val searchMonths = listOf(
            ym.minusMonths(2),
            ym.minusMonths(1),
            ym,
            ym.plusMonths(1),
            ym.plusMonths(2)
        )
        val allEffectivePayDates = searchMonths.flatMap {
            getEffectivePayDatesForMonth(it.year, it.monthValue, anchorPayDate, frequency)
        }.distinct().sorted()

        val onPayday = allEffectivePayDates.contains(currentDate)
        val startDate = if (onPayday) {
            currentDate
        } else {
            allEffectivePayDates.filter { it.isBefore(currentDate) }.maxOrNull()
                ?: calculatePreviousPayDate(currentDate, frequency)
        }
        val endDate = allEffectivePayDates.firstOrNull { it.isAfter(startDate) }
            ?: calculateFollowingPayDate(startDate, frequency)

        return PayCycleWindow(startDate, endDate)
    }

    /**
     * Resolves the active work pay period `[startDate, endDate)` used to assign time-clock punches
     * and travel weeks into Week 1 and Week 2 of the paycheck estimator.
     *
     * When [PaycheckConfig.anchorWorkPeriodStartEpochDay] is configured, Week 1 / Week 2 align
     * directly to the employer's work schedule (e.g., Sun–Sat paid the following Friday);
     * otherwise it falls back to the payday-to-payday window from [getActivePayCycle].
     */
    fun getActiveWorkPeriod(
        config: PaycheckConfig,
        currentDate: LocalDate = LocalDate.now()
    ): WorkPayPeriod {
        val (startDate, endDate) = if (config.anchorWorkPeriodStartEpochDay != null) {
            val anchorStart = LocalDate.ofEpochDay(config.anchorWorkPeriodStartEpochDay)
            when (config.frequency) {
                PayFrequency.WEEKLY, PayFrequency.BI_WEEKLY -> {
                    val step = if (config.frequency == PayFrequency.WEEKLY) 7L else 14L
                    val diff = currentDate.toEpochDay() - anchorStart.toEpochDay()
                    val rem = Math.floorMod(diff, step)
                    val s = currentDate.minusDays(rem)
                    s to s.plusDays(step)
                }
                PayFrequency.SEMI_MONTHLY -> {
                    val ym = YearMonth.from(currentDate)
                    val baseDay = anchorStart.dayOfMonth
                    val d1Day = if (baseDay <= 15) baseDay else (baseDay - 15).coerceAtLeast(1)
                    val d2Day = d1Day + 15
                    val boundaries = listOf(ym.minusMonths(1), ym, ym.plusMonths(1)).flatMap { m ->
                        val len = m.lengthOfMonth()
                        listOf(
                            m.atDay(minOf(d1Day, len)),
                            m.atDay(minOf(d2Day, len))
                        )
                    }.distinct().sorted()
                    val s = boundaries.filter { !it.isAfter(currentDate) }.maxOrNull() ?: currentDate.withDayOfMonth(1)
                    val e = boundaries.firstOrNull { it.isAfter(s) } ?: s.plusDays(15)
                    s to e
                }
                PayFrequency.MONTHLY -> {
                    val ym = YearMonth.from(currentDate)
                    val targetDay = anchorStart.dayOfMonth
                    val boundaries = listOf(ym.minusMonths(1), ym, ym.plusMonths(1)).map { m ->
                        m.atDay(minOf(targetDay, m.lengthOfMonth()))
                    }.distinct().sorted()
                    val s = boundaries.filter { !it.isAfter(currentDate) }.maxOrNull() ?: currentDate.withDayOfMonth(1)
                    val e = boundaries.firstOrNull { it.isAfter(s) } ?: s.plusMonths(1)
                    s to e
                }
            }
        } else {
            val cycle = getActivePayCycle(
                anchorPayDate = LocalDate.ofEpochDay(config.anchorPayDateEpochDay),
                frequency = config.frequency,
                currentDate = currentDate
            )
            cycle.startDate to cycle.endDate
        }

        // Split the work period into Week 1 (first 7 days) and Week 2 (remaining days, if not weekly).
        val safeEnd = if (endDate.isAfter(startDate)) endDate else startDate.plusDays(config.frequency.daysInPeriod.toLong())
        val week1End = if (config.frequency == PayFrequency.WEEKLY) {
            safeEnd
        } else {
            val plus7 = startDate.plusDays(7)
            if (plus7.isBefore(safeEnd)) plus7 else safeEnd
        }
        val hasWeek2 = config.frequency != PayFrequency.WEEKLY && week1End.isBefore(safeEnd)
        return WorkPayPeriod(
            startDate = startDate,
            endDate = safeEnd,
            week1Start = startDate,
            week1End = week1End,
            week2Start = if (hasWeek2) week1End else null,
            week2End = if (hasWeek2) safeEnd else null
        )
    }

    /**
     * Suggests a work pay period start date aligned to a weekly end day (e.g. Saturday for Sun–Sat
     * or Sunday for Mon–Sun) immediately preceding [anchorPayDate]. Used in Settings when the
     * user sets up "paid in arrears" work schedules.
     */
    fun suggestWorkPeriodStart(
        anchorPayDate: LocalDate,
        frequency: PayFrequency,
        weekEndDay: DayOfWeek
    ): LocalDate {
        val periodDays = if (frequency == PayFrequency.WEEKLY) 7L else 14L
        val lastWorkedDay = anchorPayDate
            .minusDays(1)
            .with(java.time.temporal.TemporalAdjusters.previousOrSame(weekEndDay))
        return lastWorkedDay.plusDays(1).minusDays(periodDays)
    }

    /**
     * Resolves the travel work-week start date containing [targetDate], aligned directly to the
     * user's configured work pay period via [getActiveWorkPeriod] (or Sunday–Saturday when no
     * work anchor is explicitly set).
     */
    fun defaultTravelWeekStart(
        config: PaycheckConfig,
        targetDate: LocalDate = LocalDate.now()
    ): LocalDate {
        val period = getActiveWorkPeriod(config, targetDate)
        return when {
            config.anchorWorkPeriodStartEpochDay != null -> period.weekStartFor(targetDate)
            else -> targetDate.with(java.time.temporal.TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
        }
    }

    /**
     * Calculates the start date of the pay cycle that includes [currentDate] by calling [getActivePayCycle].
     * If today IS payday, the new cycle starts today.
     */
    fun calculateCurrentCycleStartDate(
        anchorPayDate: LocalDate,
        frequency: PayFrequency,
        currentDate: LocalDate = LocalDate.now()
    ): LocalDate {
        return getActivePayCycle(anchorPayDate, frequency, currentDate).startDate
    }

    /**
     * Determines whether a given [transaction] represents a fixed obligation (recurring bill,
     * debt minimum payment, rent, loan, or non-discretionary fixed cost).
     *
     * WHY THIS MATTERS FOR SAFE-TO-SPEND:
     * Fixed obligations are ALREADY paid for out of your `perPaycheckReserve` ("Bills Reserve").
     * If we subtracted a rent or electric-bill transaction from your Safe-to-Spend cushion a second
     * time, your Safe-to-Spend would look artificially empty! Checking 5 signals (explicit link,
     * non-discretionary flag, bill-occurrence match, category, or merchant/notes name match)
     * prevents double-counting fixed bills against discretionary cash.
     */
    fun isFixedObligationTransaction(
        transaction: Transaction,
        bills: List<Bill> = emptyList(),
        debts: List<Debt> = emptyList(),
        paidOccurrenceTxIds: Set<String> = emptySet()
    ): Boolean = try {
        // 1. Explicitly linked to a Bill or Debt
        if (!transaction.linkedBillId.isNullOrBlank() || !transaction.linkedDebtId.isNullOrBlank()) {
            true
        } else if (!transaction.isDiscretionary) {
            // 2. Explicitly marked as non-discretionary
            true
        } else if (paidOccurrenceTxIds.contains(transaction.id)) {
            // 3. Matched to a BillOccurrence entity
            true
        } else {
            // 4. Fixed obligation categories (case-insensitive)
            val fixedCategories = setOf(
                "bills", "debts", "housing", "rent", "utilities", "loan", "loans",
                "mortgage", "insurance", "auto loan", "car payment", "credit card payment"
            )
            val cat = (transaction.category as String?).orEmpty().trim().lowercase(Locale.US)
            if (fixedCategories.contains(cat)) {
                true
            } else {
                // 5. Merchant name or notes matching known Bill or Debt names
                val merchantNorm = (transaction.merchant as String?).orEmpty().trim().lowercase(Locale.US)
                val notesNorm = (transaction.notes as String?).orEmpty().trim().lowercase(Locale.US)

                val matchesBill = bills.any { bill ->
                    val billNameNorm = (bill.name as String?).orEmpty().trim().lowercase(Locale.US)
                    billNameNorm.isNotEmpty() && (
                        merchantNorm.contains(billNameNorm) ||
                        billNameNorm.contains(merchantNorm) ||
                        notesNorm.contains(billNameNorm)
                    )
                }
                if (matchesBill) {
                    true
                } else {
                    val matchesDebt = debts.any { debt ->
                        val debtNameNorm = (debt.name as String?).orEmpty().trim().lowercase(Locale.US)
                        debtNameNorm.isNotEmpty() && (
                            merchantNorm.contains(debtNameNorm) ||
                            debtNameNorm.contains(merchantNorm) ||
                            notesNorm.contains(debtNameNorm)
                        )
                    }
                    matchesDebt
                }
            }
        }
    } catch (_: Throwable) {
        false
    }

    /**
     * Calculates the real-time [SafeToSpendStatus] for the current pay cycle,
     * deducting actual discretionary spending ([spentThisCycle]) since the start of the cycle.
     *
     * HOW BUFFER CUSHION LIFT WORKS:
     * If `spentThisCycle` exceeds this single paycheck's `currentSafeToSpend`, we check whether
     * the user has spare cash in their checking account (`availableBufferCushion`, computed by
     * `CashBufferCalculator` ABOVE upcoming bills and ABOVE their safety floor). If so, that
     * safe spare buffer covers the overage without dipping below the safety floor or flashing a
     * false red "Deficit" stop!
     * Calls [getActivePayCycle] when custom cycle start/end dates aren't supplied.
     */
    fun calculateSafeToSpendStatus(
        breakdown: PaycheckBreakdown,
        config: PaycheckConfig,
        spentThisCycle: Double,
        alertConfig: SpendingAlertConfig,
        currentDate: LocalDate = LocalDate.now(),
        cycleStartDate: LocalDate? = null,
        nextPayDate: LocalDate? = null,
        currentCashBalance: Double? = null,
        unpaidCycleObligations: Double? = null,
        availableBufferCushion: Double = 0.0
    ): SafeToSpendStatus {
        val anchorPayDate = LocalDate.ofEpochDay(config.anchorPayDateEpochDay)
        val cycle = if (cycleStartDate != null && nextPayDate != null) {
            PayCycleWindow(cycleStartDate, nextPayDate)
        } else {
            getActivePayCycle(anchorPayDate, config.frequency, currentDate)
        }
        val effectiveCycleStart = cycle.startDate
        val effectiveNextPayDate = cycle.endDate

        val rawInitialCushion = breakdown.currentSafeToSpend
        val rawRemaining = rawInitialCushion - spentThisCycle
        val remainingObls = unpaidCycleObligations ?: breakdown.unpaidWindowObligationsTotal
        val cycleActualSurplus = breakdown.currentTakeHomePay - remainingObls
        val bufferPostObligationHeadroom = currentCashBalance?.let {
            it - remainingObls - alertConfig.lowCushionThreshold
        }

        // Only lift initialCushion with spare buffer cash when:
        // (1) spending exceeded the paycheck-only cushion, (2) buffer cash exists above threshold,
        // (3) live bank balance still covers unpaid cycle bills + low threshold, and (4) total surplus+buffer covers spending.
        val initialCushion = if (
            rawRemaining < 0.0 &&
            availableBufferCushion > 0.0 &&
            (bufferPostObligationHeadroom == null || bufferPostObligationHeadroom >= 0.0) &&
            cycleActualSurplus + availableBufferCushion >= spentThisCycle
        ) {
            rawInitialCushion + minOf(availableBufferCushion, maxOf(0.0, spentThisCycle - rawInitialCushion))
        } else {
            rawInitialCushion
        }

        val remaining = initialCushion - spentThisCycle
        val isDeficit = remaining < 0.0
        val isLowWarning = !isDeficit && remaining <= alertConfig.lowCushionThreshold
        val alertLevel = when {
            isDeficit -> SafeToSpendAlertLevel.DEFICIT_STOP
            isLowWarning -> SafeToSpendAlertLevel.LOW_WARNING
            else -> SafeToSpendAlertLevel.HEALTHY
        }

        val spentPercentage = if (initialCushion > 0.0) {
            (spentThisCycle / initialCushion).toFloat().coerceIn(0f, 2f)
        } else {
            if (spentThisCycle > 0.0) 1f else 0f
        }

        val daysUntilPay = ChronoUnit.DAYS.between(currentDate, effectiveNextPayDate).coerceAtLeast(0)
        val dailyPaceRemaining = if (daysUntilPay > 0) {
            maxOf(0.0, remaining / daysUntilPay)
        } else {
            0.0
        }

        return SafeToSpendStatus(
            initialCushion = initialCushion,
            spentThisCycle = spentThisCycle,
            remainingSafeToSpend = remaining,
            spentPercentage = spentPercentage,
            daysUntilPay = daysUntilPay,
            dailyPaceRemaining = dailyPaceRemaining,
            cycleStartDate = effectiveCycleStart,
            nextPayDate = effectiveNextPayDate,
            isDeficit = isDeficit,
            isLowWarning = isLowWarning,
            warningThreshold = alertConfig.lowCushionThreshold,
            alertLevel = alertLevel
        )
    }

    /**
     * Resolves which already-received paycheck funded the current check-to-check spending window
     * when paid in arrears (`anchorWorkPeriodStartEpochDay != null`).
     */
    data class FundedCycleCheckResult(
        val fundedPayDate: LocalDate? = null,
        val fundedWorkPeriod: WorkPayPeriod? = null,
        val fundedTakeHomePay: Double? = null,
        val fundedTravelExtra: Double = 0.0,
        val activeWorkPeriod: WorkPayPeriod,
        val obligationsInSpendingCycle: List<UpcomingObligationItem> = emptyList()
    )

    /**
     * Single source of truth for estimating one work period's net paycheck deposit:
     * `net wages + 100% tax-free Per Diem + after-tax Weekly Travel Bonus` (or the locked
     * `verifiedNetPay` bank deposit when verified, without double-counting travel on top).
     */
    fun estimatePaycheckForWorkPeriod(
        workPeriod: WorkPayPeriod,
        paycheckConfig: PaycheckConfig,
        wageConfig: WageConfig,
        timePunches: List<TimePunchEntity>,
        travelWeeks: List<TravelWeekEntity>,
        travelPayConfig: TravelPayConfig,
        allowVerifiedPay: Boolean,
        allowManualHolidayOverrides: Boolean,
        includePaidOutTravel: Boolean,
        currentDate: LocalDate = LocalDate.now(),
        computeNetWorkedMillis: (TimePunchEntity) -> Long = { it.netWorkedMillis }
    ): PaycheckEstimateSummary {
        val wageEst = WageCalculator.calculateProjectedPeriodEstimate(
            period = workPeriod,
            allPunches = timePunches,
            wageConfig = wageConfig,
            frequency = paycheckConfig.frequency,
            allowVerifiedPay = allowVerifiedPay,
            allowManualHolidayOverrides = allowManualHolidayOverrides,
            computeNetWorkedMillis = computeNetWorkedMillis
        )
        val verifiedPay = wageEst.verifiedNetPay
        val isVerified = allowVerifiedPay &&
            wageEst.isVerified &&
            verifiedPay != null &&
            verifiedPay > 0.0
        val travelComp = TravelCalculator.calculatePayPeriodCompensation(
            weeks = travelWeeks,
            config = travelPayConfig,
            cycleStartDate = workPeriod.startDate,
            cycleEndDate = workPeriod.endDate,
            includePaidOut = includePaidOutTravel,
            currentDate = currentDate
        )
        val netWages = when {
            isVerified && verifiedPay != null -> verifiedPay
            wageConfig.autoSyncPaycheckPlanner -> wageEst.effectiveTakeHomePay
            else -> paycheckConfig.typicalTakeHomePay
        }
        val taxFreePerDiem = if (isVerified) 0.0 else travelComp.perDiemTotal
        val netTravelBonus = if (isVerified) 0.0 else travelComp.netBonusTotal(wageConfig.estimatedDeductionPercent)
        val totalExpectedDeposit = netWages + taxFreePerDiem + netTravelBonus

        return PaycheckEstimateSummary(
            workPeriod = workPeriod,
            wageEstimate = wageEst,
            travelCompensation = travelComp,
            isVerified = isVerified,
            netWages = netWages,
            taxFreePerDiem = taxFreePerDiem,
            netTravelBonus = netTravelBonus,
            totalExpectedDeposit = totalExpectedDeposit
        )
    }

    /**
     * Single source of truth for any specific payday ([nominalPayDate] -> [effectivePayDate]),
     * applying the exact same period-punches, verified-check, holiday, and travel-tax rules
     * across Monthly Outlook, Cash Flow Calendar, and Home screens.
     */
    fun estimatePaycheckForPayDate(
        nominalPayDate: LocalDate,
        effectivePayDate: LocalDate,
        paycheckConfig: PaycheckConfig,
        wageConfig: WageConfig,
        timePunches: List<TimePunchEntity>,
        travelWeeks: List<TravelWeekEntity>,
        travelPayConfig: TravelPayConfig,
        currentDate: LocalDate = LocalDate.now(),
        computeNetWorkedMillis: (TimePunchEntity) -> Long = { it.netWorkedMillis }
    ): PaycheckEstimateSummary {
        val period = getWorkPeriodForPayDate(paycheckConfig, nominalPayDate, effectivePayDate)
        val activePeriod = getActiveWorkPeriod(paycheckConfig, currentDate)
        val isActiveCycle = period.startDate == activePeriod.startDate && period.endDate == activePeriod.endDate
        val dateOnOrBeforeToday = !effectivePayDate.isAfter(currentDate)
        val startEpoch = period.startDate.toEpochDay()
        val isArrears = paycheckConfig.anchorWorkPeriodStartEpochDay != null
        val verifyWindowStart = if (isArrears) {
            maxOf(startEpoch, effectivePayDate.minusDays(4).toEpochDay())
        } else {
            startEpoch
        }
        val allowVerified = if (isActiveCycle) {
            !isArrears || !currentDate.isBefore(period.endDate.minusDays(2))
        } else {
            dateOnOrBeforeToday &&
                wageConfig.lastVerifiedEpochDay != null &&
                wageConfig.lastVerifiedEpochDay >= verifyWindowStart &&
                wageConfig.lastVerifiedEpochDay <= effectivePayDate.plusDays(3).toEpochDay()
        }
        return estimatePaycheckForWorkPeriod(
            workPeriod = period,
            paycheckConfig = paycheckConfig,
            wageConfig = wageConfig,
            timePunches = timePunches,
            travelWeeks = travelWeeks,
            travelPayConfig = travelPayConfig,
            allowVerifiedPay = allowVerified,
            allowManualHolidayOverrides = isActiveCycle,
            includePaidOutTravel = true,
            currentDate = currentDate,
            computeNetWorkedMillis = computeNetWorkedMillis
        )
    }

    /**
     * Separates the paycheck that funded today's spending window (e.g., Dec 10 payday from
     * Nov 22–Dec 5 work period) from the next check currently being earned (Dec 6–Dec 19 -> Dec 24),
     * so Safe-to-Spend reflects the paycheck you just received rather than the upcoming check.
     */
    fun resolveCurrentFundedCheck(
        bills: List<Bill>,
        debts: List<Debt>,
        paycheckConfig: PaycheckConfig,
        wageConfig: WageConfig,
        timePunches: List<TimePunchEntity>,
        travelWeeks: List<TravelWeekEntity>,
        travelPayConfig: TravelPayConfig,
        occurrences: List<BillOccurrenceEntity> = emptyList(),
        currentDate: LocalDate = LocalDate.now(),
        computeNetWorkedMillis: (TimePunchEntity) -> Long = { it.netWorkedMillis }
    ): FundedCycleCheckResult {
        val activeWorkPeriod = getActiveWorkPeriod(paycheckConfig, currentDate)
        val anchorPayDate = LocalDate.ofEpochDay(paycheckConfig.anchorPayDateEpochDay)
        val spendingCycle = DateRangeHelper.getPayPeriodRange(anchorPayDate, paycheckConfig.frequency, currentDate)
        val obligationsInSpendingCycle = getScheduledObligationsInWindow(
            bills = bills,
            debts = debts,
            startDate = spendingCycle.startDate,
            endDate = spendingCycle.endDate,
            currentDate = currentDate,
            occurrences = occurrences
        )
        if (paycheckConfig.anchorWorkPeriodStartEpochDay == null) {
            return FundedCycleCheckResult(
                activeWorkPeriod = activeWorkPeriod,
                obligationsInSpendingCycle = obligationsInSpendingCycle
            )
        }

        // Resolve the work period corresponding to spendingCycle.startDate (the check funding this cycle),
        // including ON payday itself when spendingCycle.startDate == currentDate.
        val prevNominalEntry = getPayDateEntriesForMonth(
            year = spendingCycle.startDate.year,
            month = spendingCycle.startDate.monthValue,
            anchorPayDate = anchorPayDate,
            frequency = paycheckConfig.frequency
        ).firstOrNull { it.second == spendingCycle.startDate }
        val prevNominalPay = prevNominalEntry?.first ?: spendingCycle.startDate
        val fundedWorkPeriod = getWorkPeriodForPayDate(paycheckConfig, prevNominalPay, spendingCycle.startDate)

        // Check if the user verified the exact net check around this payday (before next check started).
        val verifiedEpoch = wageConfig.lastVerifiedEpochDay
        val isVerifiedForFundedCheck = wageConfig.isPaycheckVerified &&
            wageConfig.verifiedNetPay != null &&
            wageConfig.verifiedNetPay > 0.0 &&
            verifiedEpoch != null &&
            verifiedEpoch >= spendingCycle.startDate.minusDays(4).toEpochDay() &&
            verifiedEpoch < spendingCycle.endDate.toEpochDay()

        val fundedEstimate = estimatePaycheckForWorkPeriod(
            workPeriod = fundedWorkPeriod,
            paycheckConfig = paycheckConfig,
            wageConfig = wageConfig,
            timePunches = timePunches,
            travelWeeks = travelWeeks,
            travelPayConfig = travelPayConfig,
            allowVerifiedPay = isVerifiedForFundedCheck,
            allowManualHolidayOverrides = false,
            includePaidOutTravel = true,
            currentDate = currentDate,
            computeNetWorkedMillis = computeNetWorkedMillis
        )

        return FundedCycleCheckResult(
            fundedPayDate = spendingCycle.startDate,
            fundedWorkPeriod = fundedWorkPeriod,
            fundedTakeHomePay = fundedEstimate.totalExpectedDeposit,
            fundedTravelExtra = fundedEstimate.netTravelExtra,
            activeWorkPeriod = activeWorkPeriod,
            obligationsInSpendingCycle = obligationsInSpendingCycle
        )
    }

    /**
     * Returns `(nominalPayDate, effectivePayDate)` pairs for every payday landing in the given
     * [year] and [month] after US Federal Reserve bank holiday backward adjustments.
     *
     * Calls [BankHolidayUtil.adjustPayDateForBankHoliday] and searches slightly before/after the
     * month boundaries (`-14..+14` days or adjacent months) so a Jan 1 payday that shifts back
     * to Dec 31 is correctly counted in December instead of January!
     */
    fun getPayDateEntriesForMonth(
        year: Int,
        month: Int,
        anchorPayDate: LocalDate,
        frequency: PayFrequency
    ): List<Pair<LocalDate, LocalDate>> {
        val monthStart = LocalDate.of(year, month, 1)
        val monthEnd = monthStart.withDayOfMonth(monthStart.lengthOfMonth())
        val entries = mutableListOf<Pair<LocalDate, LocalDate>>()

        when (frequency) {
            PayFrequency.WEEKLY, PayFrequency.BI_WEEKLY -> {
                val step = if (frequency == PayFrequency.WEEKLY) 7L else 14L
                val searchStart = monthStart.minusDays(14)
                val searchEnd = monthEnd.plusDays(14)

                // Jump directly to the first scheduled payday >= searchStart using modular math.
                val diff = searchStart.toEpochDay() - anchorPayDate.toEpochDay()
                val rem = Math.floorMod(diff, step)
                val firstEpoch = if (rem == 0L) searchStart.toEpochDay() else searchStart.toEpochDay() + (step - rem)
                var cursor = LocalDate.ofEpochDay(firstEpoch)

                while (!cursor.isAfter(searchEnd)) {
                    val effective = BankHolidayUtil.adjustPayDateForBankHoliday(cursor)
                    if (effective.year == year && effective.monthValue == month) {
                        entries.add(cursor to effective)
                    }
                    cursor = cursor.plusDays(step)
                }
            }
            PayFrequency.SEMI_MONTHLY -> {
                val searchMonths = listOf(
                    YearMonth.of(year, month).minusMonths(1),
                    YearMonth.of(year, month),
                    YearMonth.of(year, month).plusMonths(1)
                )
                val anchorDay = anchorPayDate.dayOfMonth
                val d1Day = if (anchorDay <= 15) anchorDay else (anchorDay - 15).coerceAtLeast(1)
                val d2Day = d1Day + 15

                for (ym in searchMonths) {
                    val len = ym.lengthOfMonth()
                    val candidate1 = ym.atDay(minOf(d1Day, len))
                    val candidate2 = ym.atDay(minOf(d2Day, len))

                    for (cand in listOf(candidate1, candidate2)) {
                        val effective = BankHolidayUtil.adjustPayDateForBankHoliday(cand)
                        if (effective.year == year && effective.monthValue == month) {
                            entries.add(cand to effective)
                        }
                    }
                }
            }
            PayFrequency.MONTHLY -> {
                val searchMonths = listOf(
                    YearMonth.of(year, month).minusMonths(1),
                    YearMonth.of(year, month),
                    YearMonth.of(year, month).plusMonths(1)
                )
                for (ym in searchMonths) {
                    val len = ym.lengthOfMonth()
                    val cand = ym.atDay(minOf(anchorPayDate.dayOfMonth, len))
                    val effective = BankHolidayUtil.adjustPayDateForBankHoliday(cand)
                    if (effective.year == year && effective.monthValue == month) {
                        entries.add(cand to effective)
                    }
                }
            }
        }

        return entries.distinctBy { it.second }.sortedBy { it.second }
    }

    /**
     * Returns the list of effective [LocalDate] paydays in the given [year] and [month],
     * adjusting for US Federal Reserve bank holidays and weekends (calls [getPayDateEntriesForMonth]).
     */
    fun getEffectivePayDatesForMonth(
        year: Int,
        month: Int,
        anchorPayDate: LocalDate,
        frequency: PayFrequency
    ): List<LocalDate> =
        getPayDateEntriesForMonth(year, month, anchorPayDate, frequency).map { it.second }

    /**
     * Resolves the work pay period paid by a paycheck on [nominalPayDate] / [effectivePayDate].
     * Handles both arrears work anchors (e.g., Sun–Sat paid the following Friday) and direct
     * payday-to-payday cycles, including bank-holiday shifted paydays.
     *
     * Calls [getActiveWorkPeriod] and steps backward if needed so the work period always ends on or
     * before [nominalPayDate] (you can't be paid for work weeks that haven't finished yet!).
     */
    fun getWorkPeriodForPayDate(
        config: PaycheckConfig,
        nominalPayDate: LocalDate,
        effectivePayDate: LocalDate = nominalPayDate
    ): WorkPayPeriod {
        if (config.anchorWorkPeriodStartEpochDay == null) {
            return getActiveWorkPeriod(config, effectivePayDate.minusDays(1))
        }
        var period = getActiveWorkPeriod(config, nominalPayDate.minusDays(1))
        var guard = 0
        while (period.endDate.isAfter(nominalPayDate) && guard < 4) {
            period = getActiveWorkPeriod(config, period.startDate.minusDays(1))
            guard++
        }
        return period
    }

    /**
     * Returns the set of day-of-month numbers (1..31) that are paydays in the given [year] and [month].
     * Calls [getEffectivePayDatesForMonth].
     */
    fun getPayDatesForMonth(
        year: Int,
        month: Int,
        anchorPayDate: LocalDate,
        frequency: PayFrequency
    ): Set<Int> {
        return getEffectivePayDatesForMonth(year, month, anchorPayDate, frequency)
            .map { it.dayOfMonth }
            .toSet()
    }

    /**
     * Finds which calendar months in [year] will have 3 bi-weekly pay dates from [anchorPayDate].
     * Calls [getEffectivePayDatesForMonth] for each month 1..12 so holiday-shifted bonus months
     * are detected accurately.
     */
    fun findThreePaycheckMonths(
        year: Int,
        anchorPayDate: LocalDate,
        includeNextYearIfLate: Boolean = false,
        currentDate: LocalDate = LocalDate.now()
    ): List<String> {
        val result = mutableListOf<String>()
        val formatter = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)

        fun getThreePayMonthsForYear(targetYear: Int): List<String> {
            val months = mutableListOf<String>()
            for (m in 1..12) {
                val payDates = getEffectivePayDatesForMonth(targetYear, m, anchorPayDate, PayFrequency.BI_WEEKLY)
                if (payDates.size >= 3) {
                    months.add(LocalDate.of(targetYear, m, 1).format(formatter))
                }
            }
            return months
        }

        result.addAll(getThreePayMonthsForYear(year))

        // If later in the year (after August), also include next year's 3-paycheck months for forward visibility
        if (includeNextYearIfLate && currentDate.monthValue >= 9) {
            result.addAll(getThreePayMonthsForYear(year + 1))
        }

        return result
    }

    /**
     * Filters both [bills] and [debts] due between [startDate] (inclusive) and [endDate] (exclusive)
     * and maps each to a concrete [UpcomingObligationItem] with its exact due date and paid status.
     */
    fun getScheduledObligationsInWindow(
        bills: List<Bill>,
        debts: List<Debt>,
        startDate: LocalDate,
        endDate: LocalDate,
        currentDate: LocalDate = LocalDate.now(),
        occurrences: List<BillOccurrenceEntity> = emptyList()
    ): List<UpcomingObligationItem> {
        val scheduled = mutableListOf<UpcomingObligationItem>()
        val monthsInSpan = mutableListOf<YearMonth>()
        var ymCursor = YearMonth.from(startDate)
        val endYm = YearMonth.from(endDate)
        while (!ymCursor.isAfter(endYm)) {
            monthsInSpan.add(ymCursor)
            ymCursor = ymCursor.plusMonths(1)
        }

        // 1. Process Bills (supporting MONTHLY, BI_WEEKLY, WEEKLY, YEARLY)
        for (bill in bills) {
            val dueDates = monthsInSpan
                .flatMap { ym -> bill.getDueDatesInMonth(ym.year, ym.monthValue) }
                .distinct()
                .filter { !it.isBefore(startDate) && it.isBefore(endDate) }
                .sorted()
            for (dueDate in dueDates) {
                val occPaid = occurrences.isBillPaidForDate(bill.id, dueDate)
                scheduled.add(
                    UpcomingObligationItem(
                        id = bill.id,
                        name = bill.name,
                        amount = bill.amount,
                        dueDayOfMonth = bill.dueDayOfMonth,
                        dueDate = dueDate,
                        type = ObligationType.BILL,
                        isPaid = occPaid ?: bill.isPaidForDate(dueDate, currentDate),
                        subtitle = bill.category,
                        originalBill = bill
                    )
                )
            }
        }

        // 2. Process Debts (only accounts with an active balance and minimum payment)
        for (debt in debts) {
            if (debt.currentBalance <= 0.0 || debt.minimumPayment <= 0.0) continue
            var curr = startDate
            while (curr.isBefore(endDate)) {
                val effectiveDueDay = minOf(debt.dueDayOfMonth, curr.lengthOfMonth())
                if (curr.dayOfMonth == effectiveDueDay) {
                    val debtTypeName = debt.type.name.replace('_', ' ').lowercase()
                        .replaceFirstChar { it.uppercase() }
                    scheduled.add(
                        UpcomingObligationItem(
                            id = debt.id,
                            name = debt.name,
                            amount = debt.minimumPayment,
                            dueDayOfMonth = debt.dueDayOfMonth,
                            dueDate = curr,
                            type = ObligationType.DEBT,
                            isPaid = debt.isPaidForDate(curr, currentDate),
                            subtitle = "$debtTypeName • Min Payment",
                            originalDebt = debt
                        )
                    )
                }
                curr = curr.plusDays(1)
            }
        }

        return scheduled.sortedBy { it.dueDate }
    }

    /**
     * Filters bills due between [startDate] (inclusive) and [endDate] (exclusive)
     * by calling [getScheduledObligationsInWindow] with an empty debt list.
     */
    fun getScheduledBillsInWindow(
        bills: List<Bill>,
        startDate: LocalDate,
        endDate: LocalDate
    ): List<UpcomingBillScheduleItem> {
        return getScheduledObligationsInWindow(bills, emptyList(), startDate, endDate)
            .filter { it.type == ObligationType.BILL && it.originalBill != null }
            .map { UpcomingBillScheduleItem(it.originalBill!!, it.dueDate, it.isPaid) }
    }

    /**
     * Backwards-compatible overload returning `List<Bill>` via [getScheduledBillsInWindow].
     */
    fun getUpcomingBills(
        bills: List<Bill>,
        startDate: LocalDate,
        endDate: LocalDate
    ): List<Bill> {
        return getScheduledBillsInWindow(bills, startDate, endDate).map { it.bill }
    }

    /**
     * Resolves scheduled obligations for a pay period by calling [getScheduledObligationsInWindow].
     * For MONTHLY pay schedules, holiday-shifted effective boundaries can span > 31 days
     * (e.g. Dec 31 .. Feb 1 when Jan 1 shifts to Dec 31); using `[nominalStart, nominalEnd)`
     * prevents double-counting day-30/31 bills or dropping month-end obligations across boundaries.
     */
    private fun getScheduledObligationsForPeriod(
        bills: List<Bill>,
        debts: List<Debt>,
        nominalStart: LocalDate,
        nominalEnd: LocalDate,
        effectiveStart: LocalDate,
        effectiveEnd: LocalDate,
        frequency: PayFrequency,
        currentDate: LocalDate = LocalDate.now(),
        occurrences: List<BillOccurrenceEntity> = emptyList()
    ): List<UpcomingObligationItem> {
        return if (frequency == PayFrequency.MONTHLY) {
            getScheduledObligationsInWindow(bills, debts, nominalStart, nominalEnd, currentDate, occurrences)
        } else {
            getScheduledObligationsInWindow(bills, debts, effectiveStart, effectiveEnd, currentDate, occurrences)
        }
    }

    /**
     * Projects forward multi-paycheck schedules (e.g. next 3 pay periods) with bills and debts mapped to each check.
     * Period 1 uses [currentTakeHomePay] (reflecting logged hours/overtime/verified pay).
     * Periods 2+ strictly use [baselineTakeHomePay] (reflecting standard 40 hrs/wk baseline).
     *
     * HOW DEFICIT SMOOTHING WORKS (4 PHASES):
     * - Phase 1: Build raw take-home vs. unpaid bills/debts for each upcoming paycheck window.
     * - Phase 2 (Backward Deficit Smoothing): Walk backward from future checks—if Pay #3 has more
     *   bills than income (a deficit), earlier checks with surplus reserve cash (`reserveHeldForFuture`)
     *   so you don't accidentally spend that cash before the heavy-bill check arrives.
     * - Phase 3 (Forward Buffer & Carry-Over Pass): If a check still falls short, absorb what we can
     *   from [availableCashBuffer] (spare cash above your safety floor); any remaining shortfall
     *   carries forward so the next check accounts for it.
     * - Phase 4: Build [PayPeriodSchedule] cards with human-readable notes like `(-$150 held for Pay #2)`.
     */
    fun projectUpcomingPayPeriods(
        bills: List<Bill>,
        debts: List<Debt> = emptyList(),
        firstPayDate: LocalDate,
        frequency: PayFrequency,
        currentTakeHomePay: Double,
        baselineTakeHomePay: Double,
        periodCount: Int = 3,
        availableCashBuffer: Double = 0.0,
        preferredAnchorDay: Int? = null,
        anchorPayDate: LocalDate = firstPayDate,
        occurrences: List<BillOccurrenceEntity> = emptyList()
    ): List<PayPeriodSchedule> {
        val currencyFormat = NumberFormat.getCurrencyInstance(Locale.US)

        // Phase 1: Compute window obligations and raw take-home for each period with bank holiday shifts
        data class RawPeriod(
            val periodIndex: Int,
            val payDate: LocalDate,
            val nextPayDate: LocalDate,
            val obligations: List<UpcomingObligationItem>,
            val totalObligations: Double,
            val unpaidTotalObligations: Double,
            val takeHome: Double,
            val isCurrent: Boolean
        )

        val rawPeriods = mutableListOf<RawPeriod>()
        var nominalStart = firstPayDate
        val effectiveAnchorDay = preferredAnchorDay ?: anchorPayDate.dayOfMonth

        for (i in 0 until periodCount) {
            val isCurrent = (i == 0)
            val takeHome = if (isCurrent) currentTakeHomePay else baselineTakeHomePay
            val nominalNext = calculateFollowingPayDate(nominalStart, frequency, effectiveAnchorDay)
            val effectiveStart = adjustPayDateForSchedule(nominalStart, anchorPayDate, frequency)
            val effectiveNext = adjustPayDateForSchedule(nominalNext, anchorPayDate, frequency)

            val windowObligations = getScheduledObligationsForPeriod(
                bills = bills,
                debts = debts,
                nominalStart = nominalStart,
                nominalEnd = nominalNext,
                effectiveStart = effectiveStart,
                effectiveEnd = effectiveNext,
                frequency = frequency,
                occurrences = occurrences
            )
            val totalObligations = windowObligations.sumOf { it.amount }
            val unpaidTotalObligations = windowObligations.filter { !it.isPaid }.sumOf { it.amount }

            rawPeriods.add(
                RawPeriod(
                    periodIndex = i + 1,
                    payDate = effectiveStart,
                    nextPayDate = effectiveNext,
                    obligations = windowObligations,
                    totalObligations = totalObligations,
                    unpaidTotalObligations = unpaidTotalObligations,
                    takeHome = takeHome,
                    isCurrent = isCurrent
                )
            )
            nominalStart = nominalNext
        }

        // Phase 2: Backward Deficit Smoothing
        // Pre-reserve surplus from earlier paychecks to cover future paychecks that have deficits.
        class DeficitRequirement(val targetPeriodIndex: Int, var amountNeeded: Double)

        val pendingDeficits = mutableListOf<DeficitRequirement>()
        val reserveHeldForFuture = DoubleArray(periodCount) { 0.0 }
        val coveredDeficitByPrior = DoubleArray(periodCount) { 0.0 }
        val fundingBreakdown = Array(periodCount) { mutableListOf<Pair<Int, Double>>() }
        val fundedByBreakdown = Array(periodCount) { mutableListOf<Pair<Int, Double>>() }

        // Find raw net (income minus unpaid obligations) for each period
        val rawNet = DoubleArray(periodCount) { i ->
            rawPeriods[i].takeHome - rawPeriods[i].unpaidTotalObligations
        }

        for (i in periodCount - 1 downTo 0) {
            if (rawNet[i] < 0.0) {
                pendingDeficits.add(DeficitRequirement(rawPeriods[i].periodIndex, -rawNet[i]))
            }
        }

        // Backward smoothing from preceding periods with surplus
        for (i in periodCount - 1 downTo 0) {
            if (rawNet[i] > 0.0) {
                var availableSurplus = rawNet[i]
                val relevantDeficits = pendingDeficits
                    .filter { it.targetPeriodIndex > rawPeriods[i].periodIndex && it.amountNeeded > 0.001 }
                    .sortedBy { it.targetPeriodIndex }

                for (def in relevantDeficits) {
                    if (availableSurplus <= 0.001) break
                    val allocation = minOf(availableSurplus, def.amountNeeded)
                    availableSurplus -= allocation
                    def.amountNeeded -= allocation
                    reserveHeldForFuture[i] += allocation
                    val targetIdx = def.targetPeriodIndex - 1
                    coveredDeficitByPrior[targetIdx] += allocation
                    fundingBreakdown[i].add(Pair(def.targetPeriodIndex, allocation))
                    fundedByBreakdown[targetIdx].add(Pair(rawPeriods[i].periodIndex, allocation))
                }
            }
        }

        // Phase 3: Sequential Forward Pass — Existing Buffer Cushion + Deficit Carry-Forward & Zero Safe-to-Spend enforcement
        // Any shortfall covered by existing cash buffer above threshold does NOT create a phantom deficit.
        val adjustedSafeArray = DoubleArray(periodCount) { 0.0 }
        val unfundedDeficitArray = DoubleArray(periodCount) { 0.0 }
        val carriedOverDeficitArray = DoubleArray(periodCount) { 0.0 }
        val coveredByBufferArray = DoubleArray(periodCount) { 0.0 }
        var carriedForward = 0.0
        var remainingBufferCushion = availableCashBuffer.coerceAtLeast(0.0)

        for (i in 0 until periodCount) {
            val p = rawPeriods[i]
            val reserveHeld = reserveHeldForFuture[i]
            val coveredDeficit = coveredDeficitByPrior[i]

            carriedOverDeficitArray[i] = carriedForward

            // Starting available cash for this period
            val startingCash = p.takeHome + coveredDeficit - carriedForward
            val cashAfterObligations = startingCash - p.unpaidTotalObligations

            if (cashAfterObligations < 0.0) {
                val shortfall = -cashAfterObligations
                val absorbedByBuffer = minOf(remainingBufferCushion, shortfall)
                remainingBufferCushion -= absorbedByBuffer
                coveredByBufferArray[i] = absorbedByBuffer
                val residualShortfall = shortfall - absorbedByBuffer

                adjustedSafeArray[i] = 0.0
                if (residualShortfall > 0.001) {
                    unfundedDeficitArray[i] = -residualShortfall
                    carriedForward = residualShortfall
                } else {
                    unfundedDeficitArray[i] = 0.0
                    carriedForward = 0.0
                }
            } else {
                // Surplus! Deduct reserve held for future periods
                val safeRemaining = (cashAfterObligations - reserveHeld).coerceAtLeast(0.0)
                adjustedSafeArray[i] = safeRemaining
                unfundedDeficitArray[i] = 0.0
                carriedForward = 0.0
            }
        }

        // Phase 4: Construct PayPeriodSchedule objects with formatted user notes
        val result = mutableListOf<PayPeriodSchedule>()
        for (i in 0 until periodCount) {
            val p = rawPeriods[i]
            val reserveHeld = reserveHeldForFuture[i]
            val coveredDeficit = coveredDeficitByPrior[i]
            val unfunded = unfundedDeficitArray[i]
            val carriedOver = carriedOverDeficitArray[i]
            val coveredByBuffer = coveredByBufferArray[i]
            val safe = adjustedSafeArray[i]

            val note = when {
                unfunded < -0.001 -> {
                    "(Unfunded deficit ${currencyFormat.format(unfunded)})"
                }
                coveredByBuffer > 0.001 -> {
                    "(+${currencyFormat.format(coveredByBuffer)} covered by buffer)"
                }
                reserveHeld > 0.001 -> {
                    val targets = fundingBreakdown[i]
                    if (targets.size == 1) {
                        "(-${currencyFormat.format(reserveHeld)} held for Pay #${targets[0].first})"
                    } else {
                        "(-${currencyFormat.format(reserveHeld)} held for future bills)"
                    }
                }
                coveredDeficit > 0.001 -> {
                    val sources = fundedByBreakdown[i]
                    if (sources.size == 1) {
                        "(+${currencyFormat.format(coveredDeficit)} from Pay #${sources[0].first})"
                    } else {
                        "(+${currencyFormat.format(coveredDeficit)} from prior checks)"
                    }
                }
                carriedOver > 0.001 -> {
                    "(-${currencyFormat.format(carriedOver)} carried from Pay #${i})"
                }
                else -> null
            }

            result.add(
                PayPeriodSchedule(
                    periodIndex = p.periodIndex,
                    payDate = p.payDate,
                    nextPayDate = p.nextPayDate,
                    obligations = p.obligations,
                    totalObligations = p.totalObligations,
                    safeToSpend = safe,
                    projectedTakeHomePay = p.takeHome,
                    isCurrentPeriod = p.isCurrent,
                    rawSafeToSpend = p.takeHome - p.unpaidTotalObligations,
                    reserveHeldForFutureChecks = reserveHeld,
                    coveredDeficitByPriorChecks = coveredDeficit,
                    deficitNote = note,
                    unfundedDeficit = unfunded,
                    carriedOverDeficit = carriedOver
                )
            )
        }

        return result
    }

    /**
     * Backwards-compatible overload using a single take-home pay amount for both current and future checks.
     */
    fun projectUpcomingPayPeriods(
        bills: List<Bill>,
        debts: List<Debt> = emptyList(),
        firstPayDate: LocalDate,
        frequency: PayFrequency,
        takeHomePay: Double,
        periodCount: Int = 3
    ): List<PayPeriodSchedule> = projectUpcomingPayPeriods(
        bills = bills,
        debts = debts,
        firstPayDate = firstPayDate,
        frequency = frequency,
        currentTakeHomePay = takeHomePay,
        baselineTakeHomePay = takeHomePay,
        periodCount = periodCount
    )

    /**
     * Finds the next 3-paycheck month (or 5-paycheck month for weekly) starting from [fromDate].
     * Calls [getPayDatesForMonth] across up to 24 months ahead.
     * If the current month is an active 3-paycheck month and [fromDate] has not passed its final
     * payday, returns countdown with `isCurrentMonth = true`.
     */
    fun calculateThreePaycheckCountdown(
        anchorPayDate: LocalDate,
        frequency: PayFrequency,
        fromDate: LocalDate = LocalDate.now()
    ): ThreePaycheckMonthCountdown? {
        if (frequency != PayFrequency.BI_WEEKLY && frequency != PayFrequency.WEEKLY) {
            return null
        }
        val targetThreshold = if (frequency == PayFrequency.BI_WEEKLY) 3 else 5
        val startYearMonth = YearMonth.from(fromDate)
        val formatter = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)

        for (i in 0..24) {
            val ym = startYearMonth.plusMonths(i.toLong())
            val payDays = getPayDatesForMonth(ym.year, ym.monthValue, anchorPayDate, frequency).sorted()
            if (payDays.size >= targetThreshold) {
                // If checking the current month
                if (i == 0) {
                    val lastPayDate = ym.atDay(payDays.last())
                    if (!fromDate.isAfter(lastPayDate)) {
                        val daysRemaining = ChronoUnit.DAYS.between(fromDate, lastPayDate).coerceAtLeast(0)
                        return ThreePaycheckMonthCountdown(
                            targetYearMonth = ym,
                            formattedMonth = ym.format(formatter),
                            monthsRemaining = 0L,
                            daysRemaining = daysRemaining,
                            isCurrentMonth = true,
                            payDates = payDays
                        )
                    }
                    continue
                }

                val monthsRemaining = ChronoUnit.MONTHS.between(startYearMonth, ym)
                val daysRemaining = ChronoUnit.DAYS.between(fromDate, ym.atDay(payDays.first())).coerceAtLeast(0)
                return ThreePaycheckMonthCountdown(
                    targetYearMonth = ym,
                    formattedMonth = ym.format(formatter),
                    monthsRemaining = monthsRemaining,
                    daysRemaining = daysRemaining,
                    isCurrentMonth = false,
                    payDates = payDays
                )
            }
        }
        return null
    }

    /**
     * Calculates the total upcoming unpaid liabilities (unsettled bills and active debt minimums)
     * between [startDate] (inclusive) and [endDate] (exclusive) via [getScheduledObligationsInWindow].
     */
    fun calculateUpcomingUnpaidLiabilities(
        bills: List<Bill>,
        debts: List<Debt> = emptyList(),
        startDate: LocalDate,
        endDate: LocalDate
    ): Double {
        val obligations = getScheduledObligationsInWindow(bills, debts, startDate, endDate)
        return obligations.filter { !it.isPaid }.sumOf { it.amount }
    }

    /**
     * Calculates a [MonthlyGlimpse] for a specified [year] and [month], calling [getPayDatesForMonth]
     * to count paychecks, summing scheduled bills & active debt minimums, and counting unpaid items.
     */
    fun calculateMonthlyGlimpse(
        year: Int,
        month: Int,
        bills: List<Bill>,
        debts: List<Debt>,
        config: PaycheckConfig,
        anchorPayDate: LocalDate,
        currentTakeHomePay: Double = config.typicalTakeHomePay,
        currentDate: LocalDate = LocalDate.now(),
        occurrences: List<BillOccurrenceEntity> = emptyList()
    ): MonthlyGlimpse {
        val payDays = getPayDatesForMonth(year, month, anchorPayDate, config.frequency)
        val isCurrentMonth = currentDate.year == year && currentDate.monthValue == month
        val estimatedIncome = if (isCurrentMonth) {
            if (payDays.isNotEmpty()) {
                currentTakeHomePay + (payDays.size - 1) * config.typicalTakeHomePay
            } else {
                0.0
            }
        } else {
            payDays.size * config.typicalTakeHomePay
        }

        val totalBills = bills.sumOf { bill ->
            bill.getDueDatesInMonth(year, month).size * bill.amount
        }
        val totalDebts = debts.filter { it.currentBalance > 0.0 }.sumOf { it.minimumPayment }
        val totalObligations = totalBills + totalDebts
        val netSurplus = estimatedIncome - totalObligations

        val daysInMonth = YearMonth.of(year, month).lengthOfMonth()
        val unpaidBills = bills.sumOf { bill ->
            val dueDates = bill.getDueDatesInMonth(year, month)
            val unpaidCount = dueDates.count { dueDate ->
                val isPaid = occurrences.isBillPaidForDate(bill.id, dueDate)
                    ?: bill.isPaidForDate(dueDate, currentDate)
                !isPaid
            }
            unpaidCount * bill.amount
        }

        val unpaidDebts = debts.filter {
            val dueDay = minOf(it.dueDayOfMonth, daysInMonth)
            val dueDate = LocalDate.of(year, month, dueDay)
            it.currentBalance > 0.0 && !it.isPaidForDate(dueDate, currentDate)
        }.sumOf { it.minimumPayment }
        val unpaidObligations = unpaidBills + unpaidDebts

        return MonthlyGlimpse(
            year = year,
            month = month,
            payDaysCount = payDays.size,
            estimatedIncome = estimatedIncome,
            totalBills = totalBills,
            totalDebts = totalDebts,
            totalObligations = totalObligations,
            netSurplus = netSurplus,
            unpaidBills = unpaidBills,
            unpaidDebts = unpaidDebts,
            unpaidObligations = unpaidObligations
        )
    }

    /**
     * Computes full-month estimated income across EVERY pay cycle landing in [yearMonth],
     * including each cycle's wages, period-aligned travel per diem & weekly bonuses, plus
     * settled and pending work refunds/reimbursements.
     *
     * HOW EACH PAY CYCLE IN A MONTH IS PRICED:
     * 1. Calls [getPayDateEntriesForMonth] to find every bank-holiday-adjusted payday in [yearMonth].
     * 2. Calls [getWorkPeriodForPayDate] to match each paycheck to its exact work period (Week 1/2).
     * 3. Picks wages for that cycle:
     *    - If it's the active work cycle (`isActiveCycle`): uses `activeTakeHome` (+ any logged sick pay).
     *    - If it's another cycle with logged time-clock shifts: calls [WageCalculator.summarizePeriodPunches]
     *      and applies `netFactor` (after-tax %) so real punched overtime/holiday hours count!
     *    - Otherwise (future untouched cycles): uses `baselineTakeHome` (standard 40 hr/wk pay).
     * 4. Calls [TravelCalculator.calculatePayPeriodCompensation] twice (`includePaidOut = true` for total
     *    travel earned, `false` for unpaid travel still expected) so per diem and weekly bonuses
     *    land on the right check.
     * 5. Adds settled work refunds received in [yearMonth] plus (for the current month only) pending
     *    outstanding reimbursements, avoiding double-counting any `Transaction` already linked to a
     *    [RefundableExpenseEntity].
     */
    /**
     * Checks whether a paycheck deposit (either an automatic `auto_payday_` deposit or a bank
     * direct-deposit / matching `CREDIT` transaction) has already landed within +-2 days of [payDate].
     * Prevents payday deposits from being counted twice (once in `Balance` and again in `expectedInflows`).
     */
    fun hasSettledDepositForPayDate(
        payDate: LocalDate,
        expectedAmount: Double,
        transactions: List<Transaction>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Boolean {
        val windowStart = payDate.minusDays(2)
        val windowEnd = payDate.plusDays(2)
        val autoId = "auto_payday_${payDate.toEpochDay()}"
        val noteTag = "payday_epoch:${payDate.toEpochDay()}"

        return transactions.any { tx ->
            if (tx.id == autoId || tx.notes?.contains(noteTag) == true) return@any true
            if (tx.type != TransactionType.CREDIT || tx.isInternalTransfer() || tx.isExplicitRefundOrReimbursement()) {
                return@any false
            }
            val txDate = Instant.ofEpochMilli(tx.timestampMillis).atZone(zoneId).toLocalDate()
            if (txDate.isBefore(windowStart) || txDate.isAfter(windowEnd)) return@any false
            tx.isPayrollOrIncomeDeposit() ||
                (expectedAmount > 0.0 && tx.amount in (expectedAmount * 0.65)..(expectedAmount * 1.50))
        }
    }

    fun calculateMonthlyIncomeBreakdown(
        yearMonth: YearMonth,
        paycheckConfig: PaycheckConfig,
        wageConfig: WageConfig = WageConfig(),
        activeWageEstimate: WageEstimate = WageCalculator.calculateEstimate(wageConfig, paycheckConfig.frequency),
        baselineWageEstimate: WageEstimate = WageCalculator.calculateBaselineEstimate(wageConfig, paycheckConfig.frequency),
        timePunches: List<TimePunchEntity> = emptyList(),
        travelWeeks: List<TravelWeekEntity> = emptyList(),
        travelPayConfig: TravelPayConfig = TravelPayConfig(),
        refundableExpenses: List<RefundableExpenseEntity> = emptyList(),
        transactions: List<Transaction> = emptyList(),
        currentDate: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): MonthlyIncomeBreakdown {
        val anchorPayDate = if (paycheckConfig.anchorPayDateEpochDay > 0L) {
            LocalDate.ofEpochDay(paycheckConfig.anchorPayDateEpochDay)
        } else {
            currentDate
        }
        val payDateEntries = getPayDateEntriesForMonth(
            year = yearMonth.year,
            month = yearMonth.monthValue,
            anchorPayDate = anchorPayDate,
            frequency = paycheckConfig.frequency
        )
        val activeWorkPeriod = getActiveWorkPeriod(paycheckConfig, currentDate)
        val isWeekly = paycheckConfig.frequency == PayFrequency.WEEKLY
        val deductionFraction = (wageConfig.estimatedDeductionPercent / 100.0).coerceIn(0.0, 1.0)
        val netFactor = 1.0 - deductionFraction
        val baselineTakeHome = if (wageConfig.autoSyncPaycheckPlanner) {
            baselineWageEstimate.effectiveTakeHomePay
        } else {
            paycheckConfig.typicalTakeHomePay
        }
        val activeTakeHome = if (wageConfig.autoSyncPaycheckPlanner) {
            activeWageEstimate.effectiveTakeHomePay
        } else {
            paycheckConfig.typicalTakeHomePay
        }

        // Build per-cycle income breakdown (wages + travel per diem + weekly bonuses) for every payday in the month.
        val payCycles = payDateEntries.map { (nominalPayDate, effectivePayDate) ->
            val period = getWorkPeriodForPayDate(paycheckConfig, nominalPayDate, effectivePayDate)
            val isActiveCycle = period.startDate == activeWorkPeriod.startDate && period.endDate == activeWorkPeriod.endDate
            val dateBeforeToday = effectivePayDate.isBefore(currentDate)

            val startEpoch = period.startDate.toEpochDay()
            val endEpoch = period.endDate.toEpochDay()
            val periodPunches = timePunches.filter { it.shiftDateEpochDay in startEpoch until endEpoch }
            val hasMeaningfulPunches = periodPunches.any {
                ShiftStatus.fromString(it.status) == ShiftStatus.CLOCKED_OUT ||
                    it.netWorkedMillis > 0L ||
                    it.holidayHours > 0.0 ||
                    it.holidayPayAmount > 0.0 ||
                    it.sickHours > 0.0 ||
                    it.sickPayAmount > 0.0
            }

            // Route every monthly pay cycle through the unified estimator so wages, clock-stamp OT,
            // verified deposits, tax-free Per Diem, and taxed Weekly Bonuses stay identical everywhere.
            val cycleEstimate = estimatePaycheckForPayDate(
                nominalPayDate = nominalPayDate,
                effectivePayDate = effectivePayDate,
                paycheckConfig = paycheckConfig,
                wageConfig = wageConfig,
                timePunches = timePunches,
                travelWeeks = travelWeeks,
                travelPayConfig = travelPayConfig,
                currentDate = currentDate
            )
            val wageTakeHome = cycleEstimate.netWages
            val expectedCycleTotal = cycleEstimate.totalExpectedDeposit
            // If this check has already landed (via notification or auto payday sync), Balance already
            // reflects it so it should not remain in `remainingInflows`.
            val hasLandedDeposit = !effectivePayDate.isAfter(currentDate.plusDays(2)) &&
                hasSettledDepositForPayDate(effectivePayDate, expectedCycleTotal, transactions, zoneId)
            val isRemaining = !dateBeforeToday && !hasLandedDeposit
            val remainingTravel = if (isRemaining && !cycleEstimate.isVerified) {
                TravelCalculator.calculatePayPeriodCompensation(
                    weeks = travelWeeks,
                    config = travelPayConfig,
                    cycleStartDate = period.startDate,
                    cycleEndDate = period.endDate,
                    includePaidOut = false,
                    currentDate = currentDate
                )
            } else {
                PayPeriodTravelCompensation()
            }
            val remainingNetBonus = if (cycleEstimate.isVerified) {
                0.0
            } else {
                remainingTravel.netBonusTotal(wageConfig.estimatedDeductionPercent)
            }

            MonthlyPayCycleBreakdown(
                payDate = effectivePayDate,
                nominalPayDate = nominalPayDate,
                workPeriod = period,
                wageTakeHome = wageTakeHome,
                travelPerDiem = cycleEstimate.taxFreePerDiem,
                travelBonus = cycleEstimate.netTravelBonus,
                remainingTravelPerDiem = remainingTravel.perDiemTotal,
                remainingTravelBonus = remainingNetBonus,
                isRemaining = isRemaining,
                isActiveCycle = isActiveCycle,
                hasLoggedShifts = hasMeaningfulPunches
            )
        }

        // Settled reimbursements in this month (Travel Vault expenses marked REIMBURSED + explicit refund credits only).
        val compactFmt = NumberFormat.getCurrencyInstance(Locale.US).apply { maximumFractionDigits = 0 }
        val reimbursedExpensesInMonth = refundableExpenses.filter { expense ->
            if (expense.status != RefundableStatus.REIMBURSED) return@filter false
            val dateMillis = expense.reimbursedDateMillis ?: expense.expenseDateMillis
            val expenseYm = YearMonth.from(Instant.ofEpochMilli(dateMillis).atZone(zoneId).toLocalDate())
            expenseYm == yearMonth
        }
        val countedExpenseIds = reimbursedExpensesInMonth.map { it.id }.toSet()
        val reimbursedExpenseTotal = reimbursedExpensesInMonth.sumOf {
            if (it.reimbursedAmount > 0.0) it.reimbursedAmount else it.amount
        }
        val unlinkedRefundCredits = transactions.filter { tx ->
            if (tx.type != TransactionType.CREDIT || tx.isInternalTransfer() || !tx.isExplicitRefundOrReimbursement()) {
                return@filter false
            }
            val txYm = YearMonth.from(Instant.ofEpochMilli(tx.timestampMillis).atZone(zoneId).toLocalDate())
            txYm == yearMonth && (tx.linkedTravelExpenseId == null || tx.linkedTravelExpenseId !in countedExpenseIds)
        }
        val unlinkedRefundCreditTotal = unlinkedRefundCredits.sumOf { it.amount }
        val settledRefunds = reimbursedExpenseTotal + unlinkedRefundCreditTotal

        // Pending work reimbursements (only included for the active current month so future months aren't overstated).
        val isCurrentMonth = yearMonth == YearMonth.from(currentDate)
        val outstandingExpenses = if (isCurrentMonth) {
            refundableExpenses.filter { RefundableStatus.isOutstanding(it.status) }
        } else {
            emptyList()
        }
        val unlinkedReimbursableDebits = if (isCurrentMonth) {
            transactions.filter { tx ->
                tx.type == TransactionType.DEBIT &&
                    tx.isWorkReimbursable() &&
                    tx.linkedTravelExpenseId == null &&
                    (tx.reimbursementStatus == RefundableStatus.PENDING ||
                        tx.reimbursementStatus == RefundableStatus.SUBMITTED ||
                        tx.reimbursementStatus == RefundableStatus.NONE)
            }
        } else {
            emptyList()
        }
        val pendingRefunds = outstandingExpenses.sumOf { it.amount } + unlinkedReimbursableDebits.sumOf { it.amount }

        val refundSources = buildList {
            reimbursedExpensesInMonth.forEach { exp ->
                val amt = if (exp.reimbursedAmount > 0.0) exp.reimbursedAmount else exp.amount
                val label = exp.tripName.trim().ifBlank { exp.category.ifBlank { "Travel Expense" } }
                add("$label (${compactFmt.format(amt)} • Reimbursed)")
            }
            unlinkedRefundCredits.forEach { tx ->
                val label = tx.merchant.trim().ifBlank { "Refund" }
                add("$label (${compactFmt.format(tx.amount)} • Refund)")
            }
            outstandingExpenses.forEach { exp ->
                val label = exp.tripName.trim().ifBlank { exp.category.ifBlank { "Travel Expense" } }
                add("$label (${compactFmt.format(exp.amount)} • Pending)")
            }
            unlinkedReimbursableDebits.forEach { tx ->
                val label = tx.merchant.trim().ifBlank { "Reimbursable Charge" }
                add("$label (${compactFmt.format(tx.amount)} • Pending)")
            }
        }.take(6)

        return MonthlyIncomeBreakdown(
            yearMonth = yearMonth,
            payCycles = payCycles,
            totalWages = payCycles.sumOf { it.wageTakeHome },
            totalTravelPerDiem = payCycles.sumOf { it.travelPerDiem },
            totalTravelBonus = payCycles.sumOf { it.travelBonus },
            settledRefunds = settledRefunds,
            pendingRefunds = pendingRefunds,
            refundSourceLabels = refundSources
        )
    }

    /**
     * Calculates multi-month rollover cash outlook (`offset = 0` is this month, `1` is next month, etc.):
     * - Month 1 (Current Month):
     *     `projectedEndOfMonthBuffer = currentBalance + remainingInflowsThisMonth - remainingUnpaidBillsThisMonth`
     * - Month 2+ (Future Months):
     *     `projectedEndOfMonthBuffer = priorMonthProjectedBuffer + scheduledInflowsInMonth - scheduledBillsInMonth`
     *
     * When [monthlyIncomeProvider] is supplied (typically backed by [calculateMonthlyIncomeBreakdown]),
     * each pay cycle uses its own wages, travel per diem & bonuses, and expected refunds instead
     * of assuming identical paycheck sizes. Calls [getEffectivePayDatesForMonth] as fallback.
     */
    fun calculateMultiMonthOutlook(
        currentBalance: Double,
        bills: List<Bill>,
        debts: List<Debt>,
        config: PaycheckConfig,
        takeHomePay: Double,
        targetMonthOffset: Int,
        currentDate: LocalDate = LocalDate.now(),
        occurrences: List<BillOccurrenceEntity> = emptyList(),
        paidOccurrenceEpochDays: Set<Long> = emptySet(),
        lowBufferThreshold: Double = 250.0,
        futureTakeHomePay: Double = takeHomePay,
        monthlyIncomeProvider: ((YearMonth) -> MonthlyIncomeBreakdown)? = null
    ): MultiMonthOutlookResult {
        var runningBuffer = currentBalance
        val startYm = YearMonth.from(currentDate)
        val compactFmt = NumberFormat.getCurrencyInstance(Locale.US).apply { maximumFractionDigits = 0 }

        var result: MultiMonthOutlookResult? = null

        for (offset in 0..maxOf(0, targetMonthOffset)) {
            val ym = startYm.plusMonths(offset.toLong())
            val year = ym.year
            val month = ym.monthValue
            val daysInMonth = ym.lengthOfMonth()
            val isCurrentMonth = (offset == 0)
            val eventTakeHomePay = if (isCurrentMonth) takeHomePay else futureTakeHomePay

            val incomeBreakdown = monthlyIncomeProvider?.invoke(ym)
            val payEvents: List<MonthlyEventItem>
            val refundEvents: List<MonthlyEventItem>
            val expectedInflows: Double

            if (incomeBreakdown != null) {
                payEvents = incomeBreakdown.payCycles.map { cycle ->
                    val travelAmt = if (cycle.isRemaining) cycle.remainingTravelExtra else cycle.totalTravelExtra
                    val subtitle = buildString {
                        append("Wages ${compactFmt.format(cycle.wageTakeHome)}")
                        if (travelAmt > 0.01) {
                            append(" + Travel ${compactFmt.format(travelAmt)}")
                        }
                        if (!cycle.isRemaining) {
                            append(" • Deposited")
                        }
                    }
                    MonthlyEventItem(
                        id = "payday_${cycle.payDate}",
                        title = "Paycheck",
                        subtitle = subtitle,
                        date = cycle.payDate,
                        amount = if (cycle.isRemaining) cycle.remainingPaycheckAmount else cycle.totalPaycheckAmount,
                        isIncome = true,
                        isPaid = !cycle.isRemaining,
                        originalBill = null,
                        originalDebt = null
                    )
                }
                val extras = mutableListOf<MonthlyEventItem>()
                if (incomeBreakdown.pendingRefunds > 0.01) {
                    extras.add(
                        MonthlyEventItem(
                            id = "pending_refunds_${ym}",
                            title = "Pending Work Refunds",
                            subtitle = "Expected Reimbursements",
                            date = currentDate,
                            amount = incomeBreakdown.pendingRefunds,
                            isIncome = true,
                            isPaid = false
                        )
                    )
                }
                if (incomeBreakdown.settledRefunds > 0.01) {
                    extras.add(
                        MonthlyEventItem(
                            id = "settled_refunds_${ym}",
                            title = "Refunds & Reimbursements",
                            subtitle = "Received This Month",
                            date = minOf(currentDate, ym.atEndOfMonth()),
                            amount = incomeBreakdown.settledRefunds,
                            isIncome = true,
                            isPaid = true
                        )
                    )
                }
                refundEvents = extras
                expectedInflows = incomeBreakdown.remainingInflows
            } else {
                // 1. Paychecks for this month with bank holiday adjustment (uniform check-size fallback)
                val anchorPayDate = LocalDate.ofEpochDay(config.anchorPayDateEpochDay)
                val allMonthPayDates = getEffectivePayDatesForMonth(year, month, anchorPayDate, config.frequency)
                val payDatesInScope = if (isCurrentMonth) {
                    allMonthPayDates.filter { !it.isBefore(currentDate) }
                } else {
                    allMonthPayDates
                }

                payEvents = payDatesInScope.map { date ->
                    MonthlyEventItem(
                        id = "payday_${date}",
                        title = "Paycheck",
                        subtitle = "Scheduled Income",
                        date = date,
                        amount = eventTakeHomePay,
                        isIncome = true,
                        isPaid = false,
                        originalBill = null,
                        originalDebt = null
                    )
                }
                refundEvents = emptyList()
                expectedInflows = payEvents.sumOf { it.amount }
            }

            // 2. Bills & Debts in this month
            val obligationEvents = mutableListOf<MonthlyEventItem>()
            for (bill in bills) {
                for (dueDate in bill.getDueDatesInMonth(year, month)) {
                    val isPaid = occurrences.isBillPaidForDate(bill.id, dueDate)
                        ?: if (occurrences.isEmpty() && paidOccurrenceEpochDays.isNotEmpty()) {
                            paidOccurrenceEpochDays.contains(dueDate.toEpochDay())
                        } else {
                            bill.isPaidForDate(dueDate, currentDate)
                        }
                    val isConsideredPaid = if (isCurrentMonth) isPaid else false
                    obligationEvents.add(
                        MonthlyEventItem(
                            id = "bill_${bill.id}_${dueDate}",
                            title = bill.name,
                            subtitle = bill.category,
                            date = dueDate,
                            amount = bill.amount,
                            isIncome = false,
                            isPaid = isConsideredPaid,
                            originalBill = bill,
                            originalDebt = null
                        )
                    )
                }
            }

            for (debt in debts) {
                if (debt.currentBalance <= 0.0 || debt.minimumPayment <= 0.0) continue
                val dueDay = minOf(debt.dueDayOfMonth, daysInMonth)
                val dueDate = LocalDate.of(year, month, dueDay)
                val isPaid = debt.isPaidForDate(dueDate, currentDate)
                val isConsideredPaid = if (isCurrentMonth) isPaid else false
                val debtTypeName = debt.type.name.replace('_', ' ').lowercase()
                    .replaceFirstChar { it.uppercase() }
                obligationEvents.add(
                    MonthlyEventItem(
                        id = "debt_${debt.id}_${dueDate}",
                        title = debt.name,
                        subtitle = "$debtTypeName • Min Payment",
                        date = dueDate,
                        amount = debt.minimumPayment,
                        isIncome = false,
                        isPaid = isConsideredPaid,
                        originalBill = null,
                        originalDebt = debt
                    )
                )
            }

            val remainingBills = if (isCurrentMonth) {
                obligationEvents.filter { !it.isPaid }.sumOf { it.amount }
            } else {
                obligationEvents.sumOf { it.amount }
            }

            val startingBalanceForMonth = if (isCurrentMonth) currentBalance else runningBuffer
            val endOfMonthBuffer = startingBalanceForMonth + expectedInflows - remainingBills

            if (offset == targetMonthOffset) {
                val threshold = lowBufferThreshold.coerceAtLeast(0.0)
                val statusLevel = when {
                    endOfMonthBuffer < 0.0 -> OutlookStatusLevel.SHORTFALL
                    threshold > 0.0 && endOfMonthBuffer <= threshold -> OutlookStatusLevel.TIGHT
                    else -> OutlookStatusLevel.ON_TRACK
                }

                val bufferCoverageRatio = if (remainingBills > 0.0) {
                    (startingBalanceForMonth / remainingBills).coerceIn(0.0, 2.0).toFloat()
                } else {
                    1.0f
                }

                val anchorPayDate = LocalDate.ofEpochDay(config.anchorPayDateEpochDay)
                val allEvents = (payEvents + refundEvents + obligationEvents).sortedBy { it.date }
                var immediateNext = allEvents.firstOrNull {
                    !it.isPaid && !it.date.isBefore(currentDate) && !it.id.startsWith("pending_refunds_")
                } ?: allEvents.firstOrNull { !it.isPaid && !it.date.isBefore(currentDate) }
                if (immediateNext == null) {
                    // Look ahead to next month (offset + 1) to find the first upcoming unpaid event when this month is done
                    val nextYm = ym.plusMonths(1)
                    val nextYear = nextYm.year
                    val nextMonth = nextYm.monthValue
                    val nextDaysInMonth = nextYm.lengthOfMonth()
                    val nextIncome = monthlyIncomeProvider?.invoke(nextYm)
                    val nextPayEvents = if (nextIncome != null) {
                        nextIncome.payCycles.map { cycle ->
                            MonthlyEventItem(
                                id = "payday_${cycle.payDate}",
                                title = "Paycheck",
                                subtitle = if (cycle.totalTravelExtra > 0.01) {
                                    "Wages + Travel"
                                } else {
                                    "Scheduled Income"
                                },
                                date = cycle.payDate,
                                amount = cycle.totalPaycheckAmount,
                                isIncome = true,
                                isPaid = false
                            )
                        }
                    } else {
                        val nextPayDates = getEffectivePayDatesForMonth(nextYear, nextMonth, anchorPayDate, config.frequency)
                        nextPayDates.map { date ->
                            MonthlyEventItem(
                                id = "payday_${date}",
                                title = "Paycheck",
                                subtitle = "Scheduled Income",
                                date = date,
                                amount = futureTakeHomePay,
                                isIncome = true,
                                isPaid = false,
                                originalBill = null,
                                originalDebt = null
                            )
                        }
                    }
                    val nextObligationEvents = mutableListOf<MonthlyEventItem>()
                    for (bill in bills) {
                        for (dueDate in bill.getDueDatesInMonth(nextYear, nextMonth)) {
                            val isPaid = occurrences.isBillPaidForDate(bill.id, dueDate)
                                ?: if (occurrences.isEmpty() && paidOccurrenceEpochDays.isNotEmpty()) {
                                    paidOccurrenceEpochDays.contains(dueDate.toEpochDay())
                                } else {
                                    bill.isPaidForDate(dueDate, currentDate)
                                }
                            nextObligationEvents.add(
                                MonthlyEventItem(
                                    id = "bill_${bill.id}_${dueDate}",
                                    title = bill.name,
                                    subtitle = bill.category,
                                    date = dueDate,
                                    amount = bill.amount,
                                    isIncome = false,
                                    isPaid = isPaid,
                                    originalBill = bill,
                                    originalDebt = null
                                )
                            )
                        }
                    }
                    for (debt in debts) {
                        if (debt.currentBalance <= 0.0 || debt.minimumPayment <= 0.0) continue
                        val dueDay = minOf(debt.dueDayOfMonth, nextDaysInMonth)
                        val dueDate = LocalDate.of(nextYear, nextMonth, dueDay)
                        val debtTypeName = debt.type.name.replace('_', ' ').lowercase()
                            .replaceFirstChar { it.uppercase() }
                        nextObligationEvents.add(
                            MonthlyEventItem(
                                id = "debt_${debt.id}_${dueDate}",
                                title = debt.name,
                                subtitle = "$debtTypeName • Min Payment",
                                date = dueDate,
                                amount = debt.minimumPayment,
                                isIncome = false,
                                isPaid = false,
                                originalBill = null,
                                originalDebt = debt
                            )
                        )
                    }
                    val nextMonthAllEvents = (nextPayEvents + nextObligationEvents).sortedBy { it.date }
                    immediateNext = nextMonthAllEvents.firstOrNull { !it.isPaid && !it.date.isBefore(currentDate) }
                }

                result = MultiMonthOutlookResult(
                    targetYearMonth = ym,
                    monthOffset = offset,
                    startingBalance = startingBalanceForMonth,
                    expectedInflows = expectedInflows,
                    remainingBills = remainingBills,
                    projectedEndOfMonthBuffer = endOfMonthBuffer,
                    statusLevel = statusLevel,
                    bufferCoverageRatio = bufferCoverageRatio,
                    chronologicalEvents = allEvents,
                    immediateNextEvent = immediateNext,
                    monthlyIncomeBreakdown = incomeBreakdown
                )
            }

            runningBuffer = endOfMonthBuffer
        }

        return result ?: MultiMonthOutlookResult(
            targetYearMonth = startYm,
            monthOffset = 0,
            startingBalance = currentBalance,
            expectedInflows = 0.0,
            remainingBills = 0.0,
            projectedEndOfMonthBuffer = currentBalance,
            statusLevel = OutlookStatusLevel.ON_TRACK,
            bufferCoverageRatio = 1.0f,
            chronologicalEvents = emptyList(),
            immediateNextEvent = null
        )
    }

    /**
     * Calculates the full [CycleFinancialSummary] (fixed vs. discretionary spending, reimbursable
     * work expenses, cushion, expected deposits, safe-to-spend, and upcoming obligations) for the
     * selected [CycleFilterMode] (`PAY_PERIOD`, `CALENDAR_MONTH`, or `CUSTOM_RANGE`).
     *
     * WHY IT CALLS OTHER HELPERS:
     * - [DateRangeHelper] supplies the standardized date window so Cash Flow matches Analytics/Dashboard.
     * - `isWorkReimbursable()`, `isQualifiedSpending()`, and `isInternalTransfer()` (from
     *   `TransactionSpendingRules`) ensure work expenses, transfers, and card payments don't
     *   corrupt personal Safe-to-Spend math.
     * - [isFixedObligationTransaction] separates fixed bills from discretionary spending so bills
     *   covered by the bills reserve aren't subtracted twice.
     * - [getScheduledObligationsInWindow] and [getEffectivePayDatesForMonth] list upcoming bills
     *   and count paydays inside Calendar Month mode.
     */
    fun calculateCycleFinancialSummary(
        filterState: CycleFilterState,
        paycheckConfig: PaycheckConfig,
        breakdown: PaycheckBreakdown,
        alertConfig: SpendingAlertConfig,
        bills: List<Bill>,
        debts: List<Debt>,
        transactions: List<Transaction>,
        paidOccurrenceTxIds: Set<String>,
        currentDate: LocalDate = LocalDate.now(),
        wageEstimate: WageEstimate? = null,
        occurrences: List<BillOccurrenceEntity> = emptyList(),
        availableBufferCushion: Double = 0.0
    ): CycleFinancialSummary = try {
        val anchorPayDate = LocalDate.ofEpochDay(paycheckConfig.anchorPayDateEpochDay)
        val dateRange = when (filterState.mode) {
            CycleFilterMode.PAY_PERIOD -> DateRangeHelper.getPayPeriodRange(anchorPayDate, paycheckConfig.frequency, currentDate)
            CycleFilterMode.CALENDAR_MONTH -> DateRangeHelper.getCalendarMonthRange(currentDate)
            CycleFilterMode.CUSTOM_RANGE -> DateRangeHelper.getCustomRange(filterState.customStartDate, filterState.customEndDate)
        }
        val windowStart = dateRange.startDate
        val windowEnd = dateRange.endDate
        val windowLabel = when (filterState.mode) {
            CycleFilterMode.PAY_PERIOD -> {
                val dtf = DateTimeFormatter.ofPattern("MMM d", Locale.US)
                if (paycheckConfig.anchorWorkPeriodStartEpochDay != null) {
                    "${windowStart.format(dtf)} – ${windowEnd.minusDays(1).format(dtf)} (Check Window)"
                } else {
                    "${windowStart.format(dtf)} – ${windowEnd.format(dtf)} (Pay Period)"
                }
            }
            CycleFilterMode.CALENDAR_MONTH -> {
                val dtf = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)
                "${windowStart.format(dtf)} (Calendar Month)"
            }
            CycleFilterMode.CUSTOM_RANGE -> {
                val dtf = DateTimeFormatter.ofPattern("MMM d", Locale.US)
                "${windowStart.format(dtf)} – ${windowEnd.format(dtf)} (Custom Range)"
            }
        }

        // Filter transactions strictly within the window using DateRangeHelper
        val cycleTxs = transactions.filter { dateRange.containsMillis(it.timestampMillis) }

        // Partition into reimbursable work expenses, fixed obligations, vs personal discretionary
        val reimbursableTxs = cycleTxs.filter { tx -> tx.isWorkReimbursable() }
        val nonReimbursableCycleTxs = cycleTxs.filterNot { tx -> tx.isWorkReimbursable() }

        val fixedTxs = nonReimbursableCycleTxs.filter { tx ->
            isFixedObligationTransaction(tx, bills, debts, paidOccurrenceTxIds)
        }
        val discretionaryTxs = nonReimbursableCycleTxs.filter { tx ->
            !isFixedObligationTransaction(tx, bills, debts, paidOccurrenceTxIds)
        }

        val reimbursableTotal = reimbursableTxs
            .filter { (it.type as TransactionType?) == TransactionType.DEBIT }
            .sumOf { it.amount }

        val debtsById = debts.associateBy { it.id }

        // Subtract any non-transfer refund credits in each bucket from that bucket's qualified debits.
        val fixedDebits = fixedTxs.filter { it.isQualifiedSpending(debtsById) }.sumOf { it.amount }
        val fixedCredits = fixedTxs.filter { (it.type as TransactionType?) == TransactionType.CREDIT && !it.isInternalTransfer() }.sumOf { it.amount }
        val fixedSpent = maxOf(0.0, fixedDebits - fixedCredits)

        val discDebits = discretionaryTxs.filter { it.isQualifiedSpending(debtsById) }.sumOf { it.amount }
        val discCredits = discretionaryTxs.filter { (it.type as TransactionType?) == TransactionType.CREDIT && !it.isInternalTransfer() }.sumOf { it.amount }
        val discretionarySpent = maxOf(0.0, discDebits - discCredits)

        val totalSpent = fixedSpent + discretionarySpent

        // Upcoming obligations due within the window (Calendar Month & Custom Range are inclusive, so +1 day for exclusive end).
        val obligationsEndDate = if (filterState.mode == CycleFilterMode.PAY_PERIOD) windowEnd else windowEnd.plusDays(1)
        val upcomingInWindow = getScheduledObligationsInWindow(
            bills = bills,
            debts = debts,
            startDate = windowStart,
            endDate = obligationsEndDate,
            currentDate = currentDate,
            occurrences = occurrences
        )

        val effectiveTakeHome = if (breakdown.currentTakeHomePay > 0.0) breakdown.currentTakeHomePay else paycheckConfig.typicalTakeHomePay
        val annualTakeHome = effectiveTakeHome * paycheckConfig.frequency.paychecksPerYear
        val safeCushion = availableBufferCushion.coerceAtLeast(0.0)

        // Calculate Cushion, Expected Deposit, and Fixed Obligations Reserve for window
        val (initialCushion, expectedDeposit, fixedObligationsTotal) = when (filterState.mode) {
            CycleFilterMode.PAY_PERIOD -> {
                val reserve = breakdown.perPaycheckReserve
                Triple(safeCushion, effectiveTakeHome, reserve)
            }
            CycleFilterMode.CALENDAR_MONTH -> {
                val monthPayCount = getEffectivePayDatesForMonth(
                    year = currentDate.year,
                    month = currentDate.monthValue,
                    anchorPayDate = anchorPayDate,
                    frequency = paycheckConfig.frequency
                ).size
                val monthlyTakeHome = if (monthPayCount > 0) monthPayCount * effectiveTakeHome else annualTakeHome / 12.0
                val monthlyFixedNut = breakdown.totalMonthlyFixedNut
                Triple(safeCushion, monthlyTakeHome, monthlyFixedNut)
            }
            CycleFilterMode.CUSTOM_RANGE -> {
                // Prorate annual take-home and annual fixed nut evenly by calendar days in the custom range.
                val daysInWindow = maxOf(1L, ChronoUnit.DAYS.between(windowStart, windowEnd) + 1L)
                val dailyIncome = annualTakeHome / 365.0
                val dailyFixedNut = breakdown.annualFixedNut / 365.0
                val proratedIncome = dailyIncome * daysInWindow
                val proratedFixedNut = dailyFixedNut * daysInWindow
                Triple(0.0, proratedIncome, proratedFixedNut)
            }
        }

        val remainingSafeToSpend = initialCushion + expectedDeposit - fixedObligationsTotal - discretionarySpent
        val daysRemaining = maxOf(1L, ChronoUnit.DAYS.between(currentDate, windowEnd))
        val dailyPace = if (remainingSafeToSpend > 0) remainingSafeToSpend / daysRemaining else 0.0

        val alertLevel = when {
            remainingSafeToSpend <= 0.0 -> SafeToSpendAlertLevel.DEFICIT_STOP
            remainingSafeToSpend <= alertConfig.lowCushionThreshold -> SafeToSpendAlertLevel.LOW_WARNING
            else -> SafeToSpendAlertLevel.HEALTHY
        }

        CycleFinancialSummary(
            mode = filterState.mode,
            windowStartDate = windowStart,
            windowEndDate = windowEnd,
            windowLabel = windowLabel,
            initialCushion = initialCushion,
            expectedDeposit = expectedDeposit,
            fixedObligationsTotal = fixedObligationsTotal,
            fixedSpent = fixedSpent,
            discretionarySpent = discretionarySpent,
            totalSpent = totalSpent,
            remainingSafeToSpend = remainingSafeToSpend,
            dailyPace = dailyPace,
            daysRemaining = daysRemaining,
            alertLevel = alertLevel,
            fixedTransactions = fixedTxs,
            discretionaryTransactions = discretionaryTxs,
            upcomingObligationsInWindow = upcomingInWindow,
            reimbursableTransactions = reimbursableTxs,
            reimbursableTotal = reimbursableTotal
        )
    } catch (_: Throwable) {
        CycleFinancialSummary.empty()
    }
}
