package com.example.financehome.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "travel_weeks")
data class TravelWeekEntity(
    @PrimaryKey val id: String,
    val weekStartEpochDay: Long,
    val weekLabel: String,
    val daysOut: Int,
    val perDiemDailyRate: Double,
    val weeklyBonusRate: Double,
    val bonusMode: String,
    val targetDaysForFullBonus: Int,
    val bonusOverrideAmount: Double? = null,
    val isIncludedInPaycheck: Boolean = true,
    val isPaidOut: Boolean = false,
    val notes: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val payPeriodStartEpochDay: Long? = null,
    val isCatSupport: Boolean = false
)

@Entity(tableName = "refundable_expenses")
data class RefundableExpenseEntity(
    @PrimaryKey val id: String,
    val merchant: String,
    val amount: Double,
    val category: String,
    val tripName: String,
    val expenseDateMillis: Long,
    val status: String, // "PENDING", "SUBMITTED", "REIMBURSED"
    val reimbursedAmount: Double = 0.0,
    val reimbursedDateMillis: Long? = null,
    val linkedTransactionId: String? = null,
    val notes: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val receiptImageUri: String? = null,
    val yardNumber: String? = null,
    val confirmationCode: String? = null,
    val ticketNumber: String? = null
)

@Entity(tableName = "travel_info_records")
data class TravelInfoRecordEntity(
    @PrimaryKey val id: String,
    val recordType: String, // "FLIGHT", "HOTEL", "CAR_RENTAL", "LOYALTY_ID", "OTHER"
    val title: String,
    val providerName: String,
    val confirmationCode: String,
    val ticketNumber: String,
    val travelDateText: String,
    val secondaryDetails: String,
    val notes: String? = null,
    val isPinned: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val tripName: String? = null,
    val yardNumber: String? = null
)
