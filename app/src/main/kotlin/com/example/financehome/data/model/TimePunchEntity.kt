package com.example.financehome.data.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

enum class ShiftStatus(val displayLabel: String) {
    CLOCKED_OUT("Clocked Out"),
    WORKING("Working"),
    ON_LUNCH("On Lunch"),
    POST_LUNCH("Back From Lunch");

    companion object {
        fun fromString(raw: String?): ShiftStatus =
            entries.firstOrNull { it.name == raw } ?: CLOCKED_OUT
    }
}

/**
 * Persists a daily work shift and its 4 punch timestamps for Home Screen time-clock
 * tracking and automatic pay-period hour aggregation.
 */
@Entity(
    tableName = "time_punches",
    indices = [
        Index(value = ["shiftDateEpochDay"]),
        Index(value = ["status"])
    ]
)
data class TimePunchEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val shiftDate: String,
    val shiftDateEpochDay: Long,
    val clockInTime: Long? = null,
    val lunchOutTime: Long? = null,
    val lunchInTime: Long? = null,
    val clockOutTime: Long? = null,
    val status: String = ShiftStatus.CLOCKED_OUT.name,
    val netWorkedMillis: Long = 0L,
    val holidayHours: Double = 0.0,
    val holidayPayAmount: Double = 0.0,
    val sickHours: Double = 0.0,
    val sickPayAmount: Double = 0.0,
    val notes: String? = null,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

/**
 * Room mirror of the current pay-period wage configuration including
 * standard, overtime, and holiday pay hours/rates.
 */
@Entity(tableName = "pay_period_wages")
data class PayPeriodWageEntity(
    @PrimaryKey val id: String = "current_period",
    val hourlyWage: Double = 25.0,
    val overtimeMultiplier: Double = 1.5,
    val estimatedDeductionPercent: Double = 18.0,
    val standardWeeklyHours: Double = 40.0,
    val week1Hours: Double = 40.0,
    val week2Hours: Double = 40.0,
    val week1HolidayHours: Double = 0.0,
    val week2HolidayHours: Double = 0.0,
    val holidayPayMultiplier: Double = 1.5,
    val holidayPayRate: Double? = null,
    val week1HolidayBonusAmount: Double = 0.0,
    val week2HolidayBonusAmount: Double = 0.0,
    val isPaycheckVerified: Boolean = false,
    val verifiedNetPay: Double? = null,
    val lastVerifiedEpochDay: Long? = null,
    val autoSyncPaycheckPlanner: Boolean = true,
    val updatedAtMillis: Long = System.currentTimeMillis()
)
