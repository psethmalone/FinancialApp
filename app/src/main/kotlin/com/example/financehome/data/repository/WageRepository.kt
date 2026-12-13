/**
 * WHAT THIS FILE IS:
 * This is the app's "Hourly Wage, Time-Clock & Pay-Period Hours Manager" (a Repository). It
 * handles your hourly pay rate, overtime/holiday multipliers, estimated tax/deduction percent,
 * the live 4-step work shift punch clock (Clock In -> Lunch Out -> Lunch In -> Clock Out),
 * and backfilling past pay periods.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Reads and writes `TimePunchEntity` and `PayPeriodWageEntity` rows in Room via `WageDao`.
 * - Loads and saves default wage preferences in `SharedPreferences` (`"finance_wage_prefs"`):
 *   see `loadWageConfig()` at the bottom of this file for defaults like `$25/hr` (`25f`),
 *   `1.5x` overtime (`1.5f`), `18%` estimated deductions (`18f`), and `40` standard weekly
 *   hours (`40f`).
 * - Calls `PaycheckCalculator.getActiveWorkPeriod` (from `domain`) to figure out which punches
 *   belong to Week 1 vs. Week 2 of your active pay cycle.
 * - Calls `WidgetUpdateHelper.refreshAllWidgets(context)` whenever you punch the clock or change
 *   wage settings so the home-screen widget reflects your live shift status and hours.
 *
 * SAFE TO EDIT vs. LEAVE ALONE:
 * - SAFE: Default fallback numbers inside `loadWageConfig()` (`25f`, `1.5f`, `18f`, `40f`).
 * - LEAVE ALONE: `computeNetWorkedMillis`, `syncLoggedShiftHoursToPayPeriod`, and
 *   `resyncAfterPayScheduleChange` time-bucket math, plus `KEY_*` preference keys.
 */
package com.example.financehome.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.example.financehome.data.local.WageDao
import com.example.financehome.data.model.PayPeriodWageEntity
import com.example.financehome.data.model.ShiftStatus
import com.example.financehome.data.model.TimePunchEntity
import com.example.financehome.domain.PayFrequency
import com.example.financehome.domain.PaycheckCalculator
import com.example.financehome.domain.PaycheckConfig
import com.example.financehome.domain.WageConfig
import com.example.financehome.domain.WorkPayPeriod
import com.example.financehome.widget.WidgetUpdateHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToLong

/**
 * Singleton Repository managing hourly wage settings (`wageConfig`), shift time-clock punches
 * (`TimePunchEntity`), and Week 1 / Week 2 hour totals synced into the paycheck planner.
 */
@Singleton
class WageRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val wageDao: WageDao
) {
    // Key-value storage file on the phone for hourly wage, multipliers, hours, and verification state.
    private val prefs: SharedPreferences =
        context.getSharedPreferences("finance_wage_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_HOURLY_WAGE = "wage_hourly"
        private const val KEY_OT_MULTIPLIER = "wage_ot_multiplier"
        private const val KEY_DEDUCTION_PERCENT = "wage_deduction_percent"
        private const val KEY_STANDARD_HOURS = "wage_standard_weekly_hours"
        private const val KEY_WEEK1_HOURS = "wage_week1_hours"
        private const val KEY_WEEK2_HOURS = "wage_week2_hours"
        private const val KEY_IS_VERIFIED = "wage_is_verified"
        private const val KEY_VERIFIED_NET = "wage_verified_net"
        private const val KEY_LAST_VERIFIED_EPOCH = "wage_last_verified_epoch"
        private const val KEY_AUTO_SYNC = "wage_auto_sync"
        private const val KEY_HOLIDAY_MULTIPLIER = "wage_holiday_multiplier"
        private const val KEY_HOLIDAY_RATE = "wage_holiday_rate"
        private const val KEY_WEEK1_HOLIDAY_HOURS = "wage_week1_holiday_hours"
        private const val KEY_WEEK2_HOLIDAY_HOURS = "wage_week2_holiday_hours"
        private const val KEY_WEEK1_HOLIDAY_BONUS = "wage_week1_holiday_bonus"
        private const val KEY_WEEK2_HOLIDAY_BONUS = "wage_week2_holiday_bonus"
        private const val KEY_WEEK1_SICK_HOURS = "wage_week1_sick_hours"
        private const val KEY_WEEK2_SICK_HOURS = "wage_week2_sick_hours"
        private const val KEY_LAST_SYNCED_PERIOD_START = "wage_last_synced_period_start"
        // Number of milliseconds in 1 hour (60 * 60 * 1000) used to convert shift spans into hours.
        private const val MILLIS_PER_HOUR = 3_600_000.0
    }

    // Live StateFlow of wage settings, loaded immediately from SharedPreferences on startup.
    private val _wageConfig = MutableStateFlow(loadWageConfig())
    val wageConfig = _wageConfig.asStateFlow()

    /** Live stream of every time-clock shift punch saved in Room. */
    val allTimePunches: Flow<List<TimePunchEntity>> = wageDao.getAllTimePunches()

    /**
     * Writes [config] to `SharedPreferences`, updates the live `wageConfig` `StateFlow`, and
     * optionally refreshes Android home-screen widgets via `WidgetUpdateHelper`.
     */
    fun updateWageConfig(config: WageConfig, refreshWidgets: Boolean = true) {
        prefs.edit()
            .putFloat(KEY_HOURLY_WAGE, config.hourlyWage.toFloat())
            .putFloat(KEY_OT_MULTIPLIER, config.overtimeMultiplier.toFloat())
            .putFloat(KEY_DEDUCTION_PERCENT, config.estimatedDeductionPercent.toFloat())
            .putFloat(KEY_STANDARD_HOURS, config.standardWeeklyHours.toFloat())
            .putFloat(KEY_WEEK1_HOURS, config.week1Hours.toFloat())
            .putFloat(KEY_WEEK2_HOURS, config.week2Hours.toFloat())
            .putBoolean(KEY_IS_VERIFIED, config.isPaycheckVerified)
            .putFloat(KEY_VERIFIED_NET, config.verifiedNetPay?.toFloat() ?: -1f)
            .putLong(KEY_LAST_VERIFIED_EPOCH, config.lastVerifiedEpochDay ?: 0L)
            .putBoolean(KEY_AUTO_SYNC, config.autoSyncPaycheckPlanner)
            .putFloat(KEY_HOLIDAY_MULTIPLIER, config.holidayPayMultiplier.toFloat())
            .putFloat(KEY_HOLIDAY_RATE, config.holidayPayRate?.toFloat() ?: -1f)
            .putFloat(KEY_WEEK1_HOLIDAY_HOURS, config.week1HolidayHours.toFloat())
            .putFloat(KEY_WEEK2_HOLIDAY_HOURS, config.week2HolidayHours.toFloat())
            .putFloat(KEY_WEEK1_HOLIDAY_BONUS, config.week1HolidayBonusAmount.toFloat())
            .putFloat(KEY_WEEK2_HOLIDAY_BONUS, config.week2HolidayBonusAmount.toFloat())
            .putFloat(KEY_WEEK1_SICK_HOURS, config.week1SickHours.toFloat())
            .putFloat(KEY_WEEK2_SICK_HOURS, config.week2SickHours.toFloat())
            .apply()
        _wageConfig.value = config
        if (refreshWidgets) {
            WidgetUpdateHelper.refreshAllWidgets(context)
        }
    }

    /** Saves [config] both to `SharedPreferences` and as a snapshot row in Room (`wageDao.upsertWagePeriod`). */
    suspend fun saveWageConfig(config: WageConfig, refreshWidgets: Boolean = true) {
        updateWageConfig(config, refreshWidgets = refreshWidgets)
        wageDao.upsertWagePeriod(config.toPayPeriodEntity())
    }

    /** Persists the current in-memory `wageConfig` to Room so backup/history stays up to date. */
    suspend fun persistActiveWageSnapshot() {
        wageDao.upsertWagePeriod(_wageConfig.value.toPayPeriodEntity())
    }

    /** Quickly updates Week 1 and Week 2 hours (clamped `>= 0.0`) and refreshes widgets. */
    fun setHours(week1: Double, week2: Double) {
        val current = _wageConfig.value
        updateWageConfig(current.copy(week1Hours = maxOf(0.0, week1), week2Hours = maxOf(0.0, week2)))
    }

    /** Updates holiday hours and flat holiday bonus amounts for Week 1 and Week 2. */
    fun setHolidayInputs(
        week1HolidayHours: Double = _wageConfig.value.week1HolidayHours,
        week2HolidayHours: Double = _wageConfig.value.week2HolidayHours,
        week1HolidayBonusAmount: Double = _wageConfig.value.week1HolidayBonusAmount,
        week2HolidayBonusAmount: Double = _wageConfig.value.week2HolidayBonusAmount
    ) {
        val current = _wageConfig.value
        updateWageConfig(
            current.copy(
                week1HolidayHours = maxOf(0.0, week1HolidayHours),
                week2HolidayHours = maxOf(0.0, week2HolidayHours),
                week1HolidayBonusAmount = maxOf(0.0, week1HolidayBonusAmount),
                week2HolidayBonusAmount = maxOf(0.0, week2HolidayBonusAmount)
            )
        )
    }

    /**
     * Updates Holiday Hours and Sick/Vacation Hours for Week 1 or Week 2 of the active pay cycle,
     * clearing any legacy flat holiday bonus for that week so pay reflects hours cleanly.
     */
    fun setWeekPtoInputs(
        weekNumber: Int,
        holidayHours: Double,
        sickHours: Double
    ) {
        val current = _wageConfig.value
        val clampedHol = maxOf(0.0, holidayHours)
        val clampedSick = maxOf(0.0, sickHours)
        val updated = if (weekNumber == 2) {
            current.copy(
                week2HolidayHours = clampedHol,
                week2SickHours = clampedSick,
                week2HolidayBonusAmount = 0.0
            )
        } else {
            current.copy(
                week1HolidayHours = clampedHol,
                week1SickHours = clampedSick,
                week1HolidayBonusAmount = 0.0
            )
        }
        updateWageConfig(updated)
    }

    /** Locks in the user's [actualNetPay] from a real paystub so projections match what hit the bank. */
    fun verifyPaycheck(actualNetPay: Double) {
        val current = _wageConfig.value
        updateWageConfig(
            current.copy(
                isPaycheckVerified = true,
                verifiedNetPay = actualNetPay,
                lastVerifiedEpochDay = LocalDate.now().toEpochDay()
            )
        )
    }

    /** Resets hours back to `standardWeeklyHours` and clears PTO/holiday/verified flags for a fresh pay cycle. */
    fun resetForNextPayPeriod() {
        val current = _wageConfig.value
        updateWageConfig(
            current.copy(
                week1Hours = current.standardWeeklyHours,
                week2Hours = current.standardWeeklyHours,
                week1HolidayHours = 0.0,
                week2HolidayHours = 0.0,
                week1HolidayBonusAmount = 0.0,
                week2HolidayBonusAmount = 0.0,
                week1SickHours = 0.0,
                week2SickHours = 0.0,
                isPaycheckVerified = false,
                verifiedNetPay = null
            )
        )
    }

    /** Live stream of all time punches falling inside the pay cycle containing [referenceDate]. */
    fun observePunchesForCycle(
        paycheckConfig: PaycheckConfig,
        referenceDate: LocalDate = LocalDate.now()
    ): Flow<List<TimePunchEntity>> {
        val period = PaycheckCalculator.getActiveWorkPeriod(paycheckConfig, referenceDate)
        return wageDao.getPunchesInRange(
            startEpochDay = period.startDate.toEpochDay(),
            endEpochDay = period.endDate.toEpochDay()
        )
    }

    /** Returns the currently open (not yet clocked-out) shift, or `null` if off the clock. */
    suspend fun getActiveShiftSync(): TimePunchEntity? = wageDao.getActiveShiftSync()

    /** Returns the most recently updated shift punch (open or closed). */
    suspend fun getLatestShiftSync(): TimePunchEntity? = wageDao.getLatestShiftSync()

    /** Returns all punches recorded on calendar day [date]. */
    suspend fun getPunchesForDaySync(date: LocalDate = LocalDate.now()): List<TimePunchEntity> =
        wageDao.getPunchesForDaySync(date.toEpochDay())

    /** One-shot list of punches inside the active work pay period for [referenceDate]. */
    suspend fun getPunchesForCycleSync(
        paycheckConfig: PaycheckConfig,
        referenceDate: LocalDate = LocalDate.now()
    ): List<TimePunchEntity> {
        val period = PaycheckCalculator.getActiveWorkPeriod(paycheckConfig, referenceDate)
        return wageDao.getPunchesInRangeSync(
            startEpochDay = period.startDate.toEpochDay(),
            endEpochDay = period.endDate.toEpochDay()
        )
    }

    /**
     * Computes net worked milliseconds for a shift, subtracting unpaid lunch break duration
     * (`lunchInTime - lunchOutTime`, or `end - lunchOutTime` while actively on lunch).
     */
    fun computeNetWorkedMillis(
        punch: TimePunchEntity,
        nowMillis: Long = System.currentTimeMillis()
    ): Long {
        val clockIn = punch.clockInTime ?: return maxOf(0L, punch.netWorkedMillis)
        val end = (punch.clockOutTime ?: nowMillis).coerceAtLeast(clockIn)
        val grossSpan = (end - clockIn).coerceAtLeast(0L)
        val status = ShiftStatus.fromString(punch.status)
        val lunchDuration = when {
            punch.lunchOutTime != null && punch.lunchInTime != null ->
                (punch.lunchInTime - punch.lunchOutTime).coerceAtLeast(0L)
            punch.lunchOutTime != null && status == ShiftStatus.ON_LUNCH ->
                (end - punch.lunchOutTime).coerceAtLeast(0L)
            else -> 0L
        }
        return (grossSpan - lunchDuration).coerceAtLeast(0L)
    }

    /**
     * Computes net worked hours on [today] (clipping overnight shifts at midnight so only hours
     * actually worked during [today]'s 24-hour window count, minus any overlapping lunch break).
     */
    suspend fun getTodayWorkedHoursSync(
        today: LocalDate = LocalDate.now(),
        nowMillis: Long = System.currentTimeMillis()
    ): Double {
        val zone = ZoneId.systemDefault()
        val todayStartMs = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val tomorrowStartMs = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val punches = wageDao.getPunchesInRangeSync(today.minusDays(1).toEpochDay(), today.toEpochDay() + 1)
        val millis = punches.sumOf { punch ->
            if (punch.shiftDateEpochDay == today.toEpochDay() && punch.clockInTime == null) {
                maxOf(0L, punch.netWorkedMillis)
            } else {
                val clockIn = punch.clockInTime ?: return@sumOf 0L
                val end = (punch.clockOutTime ?: nowMillis).coerceAtLeast(clockIn)
                val overlapStart = maxOf(clockIn, todayStartMs)
                val overlapEnd = minOf(end, tomorrowStartMs)
                if (overlapEnd <= overlapStart) return@sumOf 0L
                val lunchOverlap = when {
                    punch.lunchOutTime != null && punch.lunchInTime != null -> {
                        val lStart = maxOf(punch.lunchOutTime, overlapStart)
                        val lEnd = minOf(punch.lunchInTime, overlapEnd)
                        (lEnd - lStart).coerceAtLeast(0L)
                    }
                    punch.lunchOutTime != null && ShiftStatus.fromString(punch.status) == ShiftStatus.ON_LUNCH -> {
                        val lStart = maxOf(punch.lunchOutTime, overlapStart)
                        (overlapEnd - lStart).coerceAtLeast(0L)
                    }
                    else -> 0L
                }
                (overlapEnd - overlapStart - lunchOverlap).coerceAtLeast(0L)
            }
        }
        return roundHours(millis / MILLIS_PER_HOUR)
    }

    /** Sums net worked hours across all shifts in the current pay cycle (including any live shift). */
    suspend fun getCycleWorkedHoursSync(
        paycheckConfig: PaycheckConfig,
        referenceDate: LocalDate = LocalDate.now(),
        nowMillis: Long = System.currentTimeMillis()
    ): Double {
        val millis = getPunchesForCycleSync(paycheckConfig, referenceDate)
            .sumOf { computeNetWorkedMillis(it, nowMillis) }
        return roundHours(millis / MILLIS_PER_HOUR)
    }

    /**
     * Advances the active work shift through the 4-state time-clock cycle:
     * CLOCKED_OUT -> WORKING -> ON_LUNCH -> POST_LUNCH -> CLOCKED_OUT.
     * Upon clock-out, net hours are calculated and synced to the active Week 1 / Week 2 estimate.
     */
    suspend fun advanceShiftPunch(
        paycheckConfig: PaycheckConfig,
        nowMillis: Long = System.currentTimeMillis(),
        today: LocalDate = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault()).toLocalDate(),
        refreshWidgets: Boolean = true
    ): TimePunchEntity {
        val active = wageDao.getActiveShiftSync()
        val updated = when (ShiftStatus.fromString(active?.status)) {
            ShiftStatus.CLOCKED_OUT -> {
                TimePunchEntity(
                    shiftDate = today.toString(),
                    shiftDateEpochDay = today.toEpochDay(),
                    clockInTime = nowMillis,
                    status = ShiftStatus.WORKING.name,
                    netWorkedMillis = 0L,
                    updatedAtMillis = nowMillis
                )
            }
            ShiftStatus.WORKING -> {
                val base = active!!.copy(
                    clockInTime = active.clockInTime ?: nowMillis,
                    lunchOutTime = nowMillis,
                    status = ShiftStatus.ON_LUNCH.name,
                    updatedAtMillis = nowMillis
                )
                base.copy(netWorkedMillis = computeNetWorkedMillis(base, nowMillis))
            }
            ShiftStatus.ON_LUNCH -> {
                val base = active!!.copy(
                    lunchInTime = nowMillis,
                    status = ShiftStatus.POST_LUNCH.name,
                    updatedAtMillis = nowMillis
                )
                base.copy(netWorkedMillis = computeNetWorkedMillis(base, nowMillis))
            }
            ShiftStatus.POST_LUNCH -> {
                val base = active!!.copy(
                    clockOutTime = nowMillis,
                    status = ShiftStatus.CLOCKED_OUT.name,
                    updatedAtMillis = nowMillis
                )
                base.copy(netWorkedMillis = computeNetWorkedMillis(base, nowMillis))
            }
        }

        wageDao.upsertTimePunch(updated)
        if (updated.status == ShiftStatus.CLOCKED_OUT.name) {
            syncLoggedShiftHoursToPayPeriod(
                paycheckConfig = paycheckConfig,
                referenceDate = LocalDate.ofEpochDay(updated.shiftDateEpochDay),
                affectedEpochDay = updated.shiftDateEpochDay,
                refreshWidgets = refreshWidgets
            )
        } else {
            wageDao.upsertWagePeriod(_wageConfig.value.toPayPeriodEntity())
            if (refreshWidgets) {
                WidgetUpdateHelper.refreshAllWidgets(context)
            }
        }
        return updated
    }

    /**
     * Saves or updates a manually edited work shift, deriving status and net hours from its
     * timestamps and syncing completed weekly hours into the paycheck estimate.
     */
    suspend fun saveManualTimePunch(
        punch: TimePunchEntity,
        paycheckConfig: PaycheckConfig,
        refreshWidgets: Boolean = true,
        activePeriodReferenceDate: LocalDate? = null
    ): TimePunchEntity {
        val previousPunch = wageDao.getTimePunchById(punch.id)
        val resolvedStatus = when {
            punch.clockOutTime != null -> ShiftStatus.CLOCKED_OUT.name
            punch.lunchInTime != null -> ShiftStatus.POST_LUNCH.name
            punch.lunchOutTime != null -> ShiftStatus.ON_LUNCH.name
            punch.clockInTime != null -> ShiftStatus.WORKING.name
            else -> ShiftStatus.CLOCKED_OUT.name
        }
        val normalized = punch.copy(
            status = resolvedStatus,
            updatedAtMillis = System.currentTimeMillis()
        )
        val withNet = normalized.copy(netWorkedMillis = computeNetWorkedMillis(normalized))
        wageDao.upsertTimePunch(withNet)
        val shiftDate = LocalDate.ofEpochDay(withNet.shiftDateEpochDay)
        val prevShiftDate = previousPunch?.let { LocalDate.ofEpochDay(it.shiftDateEpochDay) }
        val activePeriod = activePeriodReferenceDate?.let { PaycheckCalculator.getActiveWorkPeriod(paycheckConfig, it) }
        val shouldSyncActive = activePeriod == null ||
            activePeriod.containsDate(shiftDate) ||
            (prevShiftDate != null && activePeriod.containsDate(prevShiftDate))
        if (shouldSyncActive) {
            syncLoggedShiftHoursToPayPeriod(
                paycheckConfig = paycheckConfig,
                referenceDate = activePeriodReferenceDate ?: shiftDate,
                affectedEpochDay = withNet.shiftDateEpochDay,
                clearWeek1IfEmpty = true,
                clearWeek2IfEmpty = true,
                refreshWidgets = refreshWidgets
            )
        }
        return withNet
    }

    /** Deletes [punch] from Room and re-totals Week 1 / Week 2 hours if it belonged to the active cycle. */
    suspend fun deleteTimePunch(
        punch: TimePunchEntity,
        paycheckConfig: PaycheckConfig,
        refreshWidgets: Boolean = true,
        activePeriodReferenceDate: LocalDate? = null
    ) {
        wageDao.deleteTimePunch(punch)
        val shiftDate = LocalDate.ofEpochDay(punch.shiftDateEpochDay)
        val shouldSyncActive = activePeriodReferenceDate == null ||
            PaycheckCalculator.getActiveWorkPeriod(paycheckConfig, activePeriodReferenceDate).containsDate(shiftDate)
        if (shouldSyncActive) {
            syncLoggedShiftHoursToPayPeriod(
                paycheckConfig = paycheckConfig,
                referenceDate = activePeriodReferenceDate ?: shiftDate,
                affectedEpochDay = punch.shiftDateEpochDay,
                refreshWidgets = refreshWidgets
            )
        }
    }

    /**
     * Records or replaces Week 1 / Week 2 worked, holiday, and sick hours/pay for an ended
     * previous pay period in `time_punches`, allowing backfilling forgotten periods without
     * overwriting active pay-period hours.
     */
    suspend fun savePreviousPayPeriodHours(
        period: WorkPayPeriod,
        week1Hours: Double,
        week2Hours: Double?,
        paycheckConfig: PaycheckConfig,
        activeToday: LocalDate = LocalDate.now(),
        notes: String? = null,
        refreshWidgets: Boolean = true,
        week1HolidayHours: Double = 0.0,
        week1HolidayPayAmount: Double = 0.0,
        week1SickHours: Double = 0.0,
        week1SickPayAmount: Double = 0.0,
        week2HolidayHours: Double = 0.0,
        week2HolidayPayAmount: Double = 0.0,
        week2SickHours: Double = 0.0,
        week2SickPayAmount: Double = 0.0
    ) {
        suspend fun writeWeekManualSummary(
            weekStart: LocalDate,
            weekEndExclusive: LocalDate,
            hours: Double,
            holidayHours: Double,
            holidayPayAmount: Double,
            sickHours: Double,
            sickPayAmount: Double,
            weekTag: String
        ) {
            val existing = wageDao.getPunchesInRangeSync(weekStart.toEpochDay(), weekEndExclusive.toEpochDay())
            existing.forEach { wageDao.deleteTimePunch(it) }
            val cleanHours = maxOf(0.0, hours)
            val cleanHolH = maxOf(0.0, holidayHours)
            val cleanHolPay = maxOf(0.0, holidayPayAmount)
            val cleanSickH = maxOf(0.0, sickHours)
            val cleanSickPay = maxOf(0.0, sickPayAmount)
            val hasAnyPayEntry = cleanHours > 0.0 ||
                cleanHolH > 0.0 ||
                cleanHolPay > 0.0 ||
                cleanSickH > 0.0 ||
                cleanSickPay > 0.0
            if (hasAnyPayEntry) {
                val netMillis = (cleanHours * MILLIS_PER_HOUR).roundToLong()
                val zone = ZoneId.systemDefault()
                val startMillis = if (netMillis > 0L) {
                    weekStart.atTime(8, 0).atZone(zone).toInstant().toEpochMilli()
                } else null
                val endMillis = startMillis?.plus(netMillis)
                wageDao.upsertTimePunch(
                    TimePunchEntity(
                        id = "manual_period_${weekTag}_${period.startDate.toEpochDay()}",
                        shiftDate = weekStart.toString(),
                        shiftDateEpochDay = weekStart.toEpochDay(),
                        clockInTime = startMillis,
                        clockOutTime = endMillis,
                        status = ShiftStatus.CLOCKED_OUT.name,
                        netWorkedMillis = netMillis,
                        holidayHours = cleanHolH,
                        holidayPayAmount = cleanHolPay,
                        sickHours = cleanSickH,
                        sickPayAmount = cleanSickPay,
                        notes = notes?.takeIf { it.isNotBlank() } ?: "Logged Past Period ($weekTag)",
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
            }
        }

        writeWeekManualSummary(
            weekStart = period.week1Start,
            weekEndExclusive = period.week1End,
            hours = week1Hours,
            holidayHours = week1HolidayHours,
            holidayPayAmount = week1HolidayPayAmount,
            sickHours = week1SickHours,
            sickPayAmount = week1SickPayAmount,
            weekTag = "W1"
        )
        if (paycheckConfig.frequency != PayFrequency.WEEKLY && period.week2Start != null && period.week2End != null) {
            writeWeekManualSummary(
                weekStart = period.week2Start,
                weekEndExclusive = period.week2End,
                hours = week2Hours ?: 0.0,
                holidayHours = week2HolidayHours,
                holidayPayAmount = week2HolidayPayAmount,
                sickHours = week2SickHours,
                sickPayAmount = week2SickPayAmount,
                weekTag = "W2"
            )
        }

        if (period.containsDate(activeToday)) {
            syncLoggedShiftHoursToPayPeriod(
                paycheckConfig = paycheckConfig,
                referenceDate = activeToday,
                clearWeek1IfEmpty = true,
                clearWeek2IfEmpty = true,
                refreshWidgets = refreshWidgets
            )
        }
    }

    /** Cancels and deletes an in-progress (not yet clocked-out) shift punch and refreshes widgets. */
    suspend fun resetActiveShift(refreshWidgets: Boolean = true) {
        val active = wageDao.getActiveShiftSync() ?: return
        wageDao.deleteTimePunch(active)
        if (refreshWidgets) {
            WidgetUpdateHelper.refreshAllWidgets(context)
        }
    }

    /**
     * Automatically resets stale prior-period hours, holiday inputs, and paycheck verification
     * the moment the calendar enters a newer work pay period (even before the next clock-out).
     */
    suspend fun ensurePeriodRollover(
        paycheckConfig: PaycheckConfig,
        currentDate: LocalDate = LocalDate.now()
    ) {
        val period = PaycheckCalculator.getActiveWorkPeriod(paycheckConfig, currentDate)
        val cycleStartEpoch = period.startDate.toEpochDay()
        val previousSyncedStart = prefs.getLong(KEY_LAST_SYNCED_PERIOD_START, -1L)
        if (previousSyncedStart > 0L && cycleStartEpoch > previousSyncedStart) {
            resetForNextPayPeriod()
            persistActiveWageSnapshot()
        }
        if (previousSyncedStart != cycleStartEpoch) {
            prefs.edit().putLong(KEY_LAST_SYNCED_PERIOD_START, cycleStartEpoch).apply()
        }
    }

    /**
     * Aggregates completed shift hours from `time_punches` for the active work pay period
     * containing [referenceDate] and updates `week1Hours` / `week2Hours` in the wage configuration.
     */
    suspend fun syncLoggedShiftHoursToPayPeriod(
        paycheckConfig: PaycheckConfig,
        referenceDate: LocalDate = LocalDate.now(),
        affectedEpochDay: Long? = null,
        clearWeek1IfEmpty: Boolean = false,
        clearWeek2IfEmpty: Boolean = false,
        refreshWidgets: Boolean = true
    ) {
        val period = PaycheckCalculator.getActiveWorkPeriod(paycheckConfig, referenceDate)
        val cycleStartEpoch = period.startDate.toEpochDay()
        val cycleEndEpoch = period.endDate.toEpochDay()
        if (cycleEndEpoch <= cycleStartEpoch) return

        // Reset prior-period week hours, holiday bonuses, and verification if the period advanced.
        ensurePeriodRollover(paycheckConfig, referenceDate)

        val week1StartEpoch = period.week1Start.toEpochDay()
        val week1EndEpoch = period.week1End.toEpochDay()
        val week2StartEpoch = period.week2Start?.toEpochDay() ?: week1EndEpoch
        val week2EndEpoch = period.week2End?.toEpochDay() ?: week1EndEpoch

        val punches = wageDao.getPunchesInRangeSync(cycleStartEpoch, cycleEndEpoch)
            .filter {
                ShiftStatus.fromString(it.status) == ShiftStatus.CLOCKED_OUT &&
                    it.clockInTime != null &&
                    it.clockOutTime != null
            }

        val week1Punches = punches.filter { it.shiftDateEpochDay in week1StartEpoch until week1EndEpoch }
        val week2Punches = if (week2EndEpoch > week2StartEpoch) {
            punches.filter { it.shiftDateEpochDay in week2StartEpoch until week2EndEpoch }
        } else {
            emptyList()
        }

        val current = _wageConfig.value
        val newWeek1Hours = when {
            week1Punches.isNotEmpty() ->
                roundHours(week1Punches.sumOf { computeNetWorkedMillis(it) } / MILLIS_PER_HOUR)
            clearWeek1IfEmpty -> 0.0
            affectedEpochDay != null && affectedEpochDay in week1StartEpoch until week1EndEpoch -> 0.0
            else -> current.week1Hours
        }
        val newWeek2Hours = when {
            paycheckConfig.frequency == PayFrequency.WEEKLY -> current.week2Hours
            week2Punches.isNotEmpty() ->
                roundHours(week2Punches.sumOf { computeNetWorkedMillis(it) } / MILLIS_PER_HOUR)
            clearWeek2IfEmpty -> 0.0
            affectedEpochDay != null && affectedEpochDay in week2StartEpoch until week2EndEpoch -> 0.0
            else -> current.week2Hours
        }

        val updated = current.copy(
            week1Hours = newWeek1Hours,
            week2Hours = newWeek2Hours
        )
        saveWageConfig(updated, refreshWidgets = refreshWidgets)
    }

    /**
     * Re-buckets logged shifts after a pay schedule or work-period alignment change,
     * clearing stale week hours only when they originated from relocated time punches.
     */
    suspend fun resyncAfterPayScheduleChange(
        oldConfig: PaycheckConfig,
        newConfig: PaycheckConfig,
        referenceDate: LocalDate = LocalDate.now(),
        refreshWidgets: Boolean = true
    ) {
        val oldPeriod = PaycheckCalculator.getActiveWorkPeriod(oldConfig, referenceDate)
        val oldPunches = wageDao.getPunchesInRangeSync(
            startEpochDay = oldPeriod.startDate.toEpochDay(),
            endEpochDay = oldPeriod.endDate.toEpochDay()
        ).filter {
            ShiftStatus.fromString(it.status) == ShiftStatus.CLOCKED_OUT &&
                it.clockInTime != null &&
                it.clockOutTime != null
        }
        val oldW1Start = oldPeriod.week1Start.toEpochDay()
        val oldW1End = oldPeriod.week1End.toEpochDay()
        val oldW1Punches = oldPunches.filter { it.shiftDateEpochDay in oldW1Start until oldW1End }
        val oldW2Punches = if (oldPeriod.week2Start != null && oldPeriod.week2End != null) {
            val s = oldPeriod.week2Start.toEpochDay()
            val e = oldPeriod.week2End.toEpochDay()
            oldPunches.filter { it.shiftDateEpochDay in s until e }
        } else {
            emptyList()
        }
        val oldW1Hours = roundHours(oldW1Punches.sumOf { computeNetWorkedMillis(it) } / MILLIS_PER_HOUR)
        val oldW2Hours = roundHours(oldW2Punches.sumOf { computeNetWorkedMillis(it) } / MILLIS_PER_HOUR)

        val current = _wageConfig.value
        val clearW1IfEmptied = oldW1Punches.isNotEmpty() && kotlin.math.abs(current.week1Hours - oldW1Hours) < 0.02
        val clearW2IfEmptied = oldW2Punches.isNotEmpty() && kotlin.math.abs(current.week2Hours - oldW2Hours) < 0.02

        syncLoggedShiftHoursToPayPeriod(
            paycheckConfig = newConfig,
            referenceDate = referenceDate,
            clearWeek1IfEmpty = clearW1IfEmptied,
            clearWeek2IfEmpty = clearW2IfEmptied,
            refreshWidgets = refreshWidgets
        )
    }

    /** Rounds [hours] cleanly to 2 decimal places (e.g., `39.75`), never returning a negative number. */
    private fun roundHours(hours: Double): Double =
        (maxOf(0.0, hours) * 100.0).roundToLong() / 100.0

    /** Converts our in-memory [WageConfig] into a Room [PayPeriodWageEntity] snapshot row. */
    private fun WageConfig.toPayPeriodEntity(): PayPeriodWageEntity = PayPeriodWageEntity(
        hourlyWage = hourlyWage,
        overtimeMultiplier = overtimeMultiplier,
        estimatedDeductionPercent = estimatedDeductionPercent,
        standardWeeklyHours = standardWeeklyHours,
        week1Hours = week1Hours,
        week2Hours = week2Hours,
        week1HolidayHours = week1HolidayHours,
        week2HolidayHours = week2HolidayHours,
        holidayPayMultiplier = holidayPayMultiplier,
        holidayPayRate = holidayPayRate,
        week1HolidayBonusAmount = week1HolidayBonusAmount,
        week2HolidayBonusAmount = week2HolidayBonusAmount,
        isPaycheckVerified = isPaycheckVerified,
        verifiedNetPay = verifiedNetPay,
        lastVerifiedEpochDay = lastVerifiedEpochDay,
        autoSyncPaycheckPlanner = autoSyncPaycheckPlanner,
        updatedAtMillis = System.currentTimeMillis()
    )

    /**
     * Loads saved wage settings from `SharedPreferences` (`"finance_wage_prefs"`).
     * If this is a brand-new install, uses built-in defaults: `$25.00/hr` hourly wage (`25f`),
     * `1.5x` overtime (`1.5f`), `18%` estimated deductions (`18f`), and `40.0` standard weekly
     * hours (`40f`) for Week 1 and Week 2.
     */
    private fun loadWageConfig(): WageConfig {
        val wage = prefs.getFloat(KEY_HOURLY_WAGE, 25f).toDouble()
        val otMult = prefs.getFloat(KEY_OT_MULTIPLIER, 1.5f).toDouble()
        val dedPercent = prefs.getFloat(KEY_DEDUCTION_PERCENT, 18f).toDouble()
        val stdHours = prefs.getFloat(KEY_STANDARD_HOURS, 40f).toDouble()
        val w1 = prefs.getFloat(KEY_WEEK1_HOURS, 40f).toDouble()
        val w2 = prefs.getFloat(KEY_WEEK2_HOURS, 40f).toDouble()
        val isVerified = prefs.getBoolean(KEY_IS_VERIFIED, false)
        val verifiedNetRaw = prefs.getFloat(KEY_VERIFIED_NET, -1f)
        val verifiedNet = if (verifiedNetRaw >= 0f) verifiedNetRaw.toDouble() else null
        val lastEpochRaw = prefs.getLong(KEY_LAST_VERIFIED_EPOCH, 0L)
        val lastEpoch = if (lastEpochRaw > 0L) lastEpochRaw else null
        val autoSync = prefs.getBoolean(KEY_AUTO_SYNC, true)
        val holidayMult = prefs.getFloat(KEY_HOLIDAY_MULTIPLIER, 1.5f).toDouble()
        val holidayRateRaw = prefs.getFloat(KEY_HOLIDAY_RATE, -1f)
        val holidayRate = if (holidayRateRaw > 0f) holidayRateRaw.toDouble() else null
        val w1HolidayHours = prefs.getFloat(KEY_WEEK1_HOLIDAY_HOURS, 0f).toDouble()
        val w2HolidayHours = prefs.getFloat(KEY_WEEK2_HOLIDAY_HOURS, 0f).toDouble()
        val w1HolidayBonus = prefs.getFloat(KEY_WEEK1_HOLIDAY_BONUS, 0f).toDouble()
        val w2HolidayBonus = prefs.getFloat(KEY_WEEK2_HOLIDAY_BONUS, 0f).toDouble()
        val w1SickHours = prefs.getFloat(KEY_WEEK1_SICK_HOURS, 0f).toDouble()
        val w2SickHours = prefs.getFloat(KEY_WEEK2_SICK_HOURS, 0f).toDouble()

        return WageConfig(
            hourlyWage = wage,
            overtimeMultiplier = otMult,
            estimatedDeductionPercent = dedPercent,
            standardWeeklyHours = stdHours,
            week1Hours = w1,
            week2Hours = w2,
            isPaycheckVerified = isVerified,
            verifiedNetPay = verifiedNet,
            lastVerifiedEpochDay = lastEpoch,
            autoSyncPaycheckPlanner = autoSync,
            holidayPayMultiplier = holidayMult,
            holidayPayRate = holidayRate,
            week1HolidayHours = w1HolidayHours,
            week2HolidayHours = w2HolidayHours,
            week1HolidayBonusAmount = w1HolidayBonus,
            week2HolidayBonusAmount = w2HolidayBonus,
            week1SickHours = w1SickHours,
            week2SickHours = w2SickHours
        )
    }
}
