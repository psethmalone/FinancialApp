package com.example.financehome.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.financehome.data.model.PayPeriodWageEntity
import com.example.financehome.data.model.TimePunchEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface WageDao {

    @Query("SELECT * FROM time_punches ORDER BY shiftDateEpochDay DESC, updatedAtMillis DESC")
    fun getAllTimePunches(): Flow<List<TimePunchEntity>>

    @Query("SELECT * FROM time_punches ORDER BY shiftDateEpochDay DESC, updatedAtMillis DESC")
    suspend fun getAllTimePunchesList(): List<TimePunchEntity>

    @Query("SELECT * FROM time_punches WHERE status != 'CLOCKED_OUT' ORDER BY updatedAtMillis DESC LIMIT 1")
    suspend fun getActiveShiftSync(): TimePunchEntity?

    @Query("SELECT * FROM time_punches ORDER BY updatedAtMillis DESC LIMIT 1")
    suspend fun getLatestShiftSync(): TimePunchEntity?

    @Query("SELECT * FROM time_punches WHERE id = :id LIMIT 1")
    suspend fun getTimePunchById(id: String): TimePunchEntity?

    @Query("SELECT * FROM time_punches WHERE shiftDateEpochDay >= :startEpochDay AND shiftDateEpochDay < :endEpochDay ORDER BY shiftDateEpochDay ASC, clockInTime ASC")
    fun getPunchesInRange(startEpochDay: Long, endEpochDay: Long): Flow<List<TimePunchEntity>>

    @Query("SELECT * FROM time_punches WHERE shiftDateEpochDay >= :startEpochDay AND shiftDateEpochDay < :endEpochDay ORDER BY shiftDateEpochDay ASC, clockInTime ASC")
    suspend fun getPunchesInRangeSync(startEpochDay: Long, endEpochDay: Long): List<TimePunchEntity>

    @Query("SELECT * FROM time_punches WHERE shiftDateEpochDay = :epochDay ORDER BY clockInTime ASC, updatedAtMillis ASC")
    suspend fun getPunchesForDaySync(epochDay: Long): List<TimePunchEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTimePunch(punch: TimePunchEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTimePunches(punches: List<TimePunchEntity>)

    @Delete
    suspend fun deleteTimePunch(punch: TimePunchEntity)

    @Query("DELETE FROM time_punches")
    suspend fun deleteAllTimePunches()

    @Query("SELECT * FROM pay_period_wages WHERE id = 'current_period' LIMIT 1")
    fun observeCurrentWagePeriod(): Flow<PayPeriodWageEntity?>

    @Query("SELECT * FROM pay_period_wages WHERE id = 'current_period' LIMIT 1")
    suspend fun getCurrentWagePeriodSync(): PayPeriodWageEntity?

    @Query("SELECT * FROM pay_period_wages")
    suspend fun getAllWagePeriodsList(): List<PayPeriodWageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWagePeriod(config: PayPeriodWageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWagePeriods(configs: List<PayPeriodWageEntity>)
}
