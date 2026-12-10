/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: WageDao.kt
 * ============================================================================
 * (a) What this file is:
 *     The database librarian (`@Dao`) for work shifts (`time_punches`) and
 *     pay-period wage settings (`pay_period_wages`).
 *
 *     DAO basics:
 *     - `Flow<...>`: Live streams that keep the Home Screen punch widget and
 *       Paycheck Planner automatically updated as you clock in/out or edit hours.
 *     - `suspend`: Marks one-shot background reads/writes so database access
 *       never freezes the screen.
 *
 * (b) How it connects to the rest of the app:
 *     Provided by `AppDatabase.wageDao()` and used by the Home Screen time
 *     clock, Paycheck Planner screen, and Backup/Restore.
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Comments only.
 *     - Leave alone: SQL queries (especially `'CLOCKED_OUT'` and `'current_period'`
 *       literal checks) and method signatures.
 * ============================================================================
 */
package com.example.financehome.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.financehome.data.model.PayPeriodWageEntity
import com.example.financehome.data.model.TimePunchEntity
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object (`@Dao`) for [TimePunchEntity] shifts and [PayPeriodWageEntity]
 * wage configuration rows.
 */
@Dao
interface WageDao {

    /** Live stream (`Flow`) of all time punches, most recent day and edit first. */
    @Query("SELECT * FROM time_punches ORDER BY shiftDateEpochDay DESC, updatedAtMillis DESC")
    fun getAllTimePunches(): Flow<List<TimePunchEntity>>

    /** One-shot (`suspend`) list of all time punches (for backup export or full recalculation). */
    @Query("SELECT * FROM time_punches ORDER BY shiftDateEpochDay DESC, updatedAtMillis DESC")
    suspend fun getAllTimePunchesList(): List<TimePunchEntity>

    /**
     * One-shot (`suspend`) lookup for the currently active (non-clocked-out) shift,
     * if the user is currently working or on lunch. Returns `null` if clocked out.
     */
    @Query("SELECT * FROM time_punches WHERE status != 'CLOCKED_OUT' ORDER BY updatedAtMillis DESC LIMIT 1")
    suspend fun getActiveShiftSync(): TimePunchEntity?

    /** One-shot (`suspend`) lookup for the single most recently updated shift row. */
    @Query("SELECT * FROM time_punches ORDER BY updatedAtMillis DESC LIMIT 1")
    suspend fun getLatestShiftSync(): TimePunchEntity?

    /** One-shot (`suspend`) lookup for a specific shift by its [id]. */
    @Query("SELECT * FROM time_punches WHERE id = :id LIMIT 1")
    suspend fun getTimePunchById(id: String): TimePunchEntity?

    /**
     * Live stream (`Flow`) of all shifts falling between [startEpochDay] (inclusive)
     * and [endEpochDay] (exclusive), sorted chronologically—used to sum hours for
     * a 2-week pay period.
     */
    @Query("SELECT * FROM time_punches WHERE shiftDateEpochDay >= :startEpochDay AND shiftDateEpochDay < :endEpochDay ORDER BY shiftDateEpochDay ASC, clockInTime ASC")
    fun getPunchesInRange(startEpochDay: Long, endEpochDay: Long): Flow<List<TimePunchEntity>>

    /** One-shot (`suspend`) version of [getPunchesInRange] for background paycheck math. */
    @Query("SELECT * FROM time_punches WHERE shiftDateEpochDay >= :startEpochDay AND shiftDateEpochDay < :endEpochDay ORDER BY shiftDateEpochDay ASC, clockInTime ASC")
    suspend fun getPunchesInRangeSync(startEpochDay: Long, endEpochDay: Long): List<TimePunchEntity>

    /** One-shot (`suspend`) lookup for all shifts logged on one specific calendar day ([epochDay]). */
    @Query("SELECT * FROM time_punches WHERE shiftDateEpochDay = :epochDay ORDER BY clockInTime ASC, updatedAtMillis ASC")
    suspend fun getPunchesForDaySync(epochDay: Long): List<TimePunchEntity>

    /** Inserts a new [punch] or overwrites an existing one with the same `id`. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTimePunch(punch: TimePunchEntity)

    /** Batch-inserts or replaces a list of [punches] (e.g., during backup restore). */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTimePunches(punches: List<TimePunchEntity>)

    /** Deletes a single [punch] row. */
    @Delete
    suspend fun deleteTimePunch(punch: TimePunchEntity)

    /** Deletes every shift from `time_punches` (used when clearing/resetting time-clock data). */
    @Query("DELETE FROM time_punches")
    suspend fun deleteAllTimePunches()

    /**
     * Live stream (`Flow`) of the active `'current_period'` wage settings row
     * (emits `null` before the user first configures or saves wages).
     */
    @Query("SELECT * FROM pay_period_wages WHERE id = 'current_period' LIMIT 1")
    fun observeCurrentWagePeriod(): Flow<PayPeriodWageEntity?>

    /** One-shot (`suspend`) lookup of the `'current_period'` wage settings row. */
    @Query("SELECT * FROM pay_period_wages WHERE id = 'current_period' LIMIT 1")
    suspend fun getCurrentWagePeriodSync(): PayPeriodWageEntity?

    /** One-shot (`suspend`) list of all saved wage config rows (for backup export). */
    @Query("SELECT * FROM pay_period_wages")
    suspend fun getAllWagePeriodsList(): List<PayPeriodWageEntity>

    /** Inserts or updates the wage settings [config] row. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWagePeriod(config: PayPeriodWageEntity)

    /** Batch-inserts or replaces wage [configs] (e.g., during backup restore). */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWagePeriods(configs: List<PayPeriodWageEntity>)
}
