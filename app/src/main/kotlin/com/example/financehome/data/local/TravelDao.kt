package com.example.financehome.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.financehome.data.model.RefundableExpenseEntity
import com.example.financehome.data.model.TravelInfoRecordEntity
import com.example.financehome.data.model.TravelWeekEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TravelDao {

    // ── Travel Weeks (Per Diem & Weekly Bonus) ────────────────────────────────
    @Query("SELECT * FROM travel_weeks ORDER BY weekStartEpochDay DESC, createdAtMillis DESC")
    fun getAllTravelWeeks(): Flow<List<TravelWeekEntity>>

    @Query("SELECT * FROM travel_weeks ORDER BY weekStartEpochDay DESC")
    suspend fun getAllTravelWeeksList(): List<TravelWeekEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTravelWeek(week: TravelWeekEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTravelWeeks(weeks: List<TravelWeekEntity>)

    @Delete
    suspend fun deleteTravelWeek(week: TravelWeekEntity)

    // ── Refundable Work Expenses ──────────────────────────────────────────────
    @Query("SELECT * FROM refundable_expenses ORDER BY expenseDateMillis DESC, createdAtMillis DESC")
    fun getAllRefundableExpenses(): Flow<List<RefundableExpenseEntity>>

    @Query("SELECT * FROM refundable_expenses ORDER BY expenseDateMillis DESC")
    suspend fun getAllRefundableExpensesList(): List<RefundableExpenseEntity>

    @Query("SELECT * FROM refundable_expenses WHERE id = :id LIMIT 1")
    suspend fun getRefundableById(id: String): RefundableExpenseEntity?

    @Query("SELECT * FROM refundable_expenses WHERE linkedTransactionId = :txId LIMIT 1")
    suspend fun getRefundableByTransactionId(txId: String): RefundableExpenseEntity?

    @Query("UPDATE refundable_expenses SET receiptImageUri = :receiptImageUri WHERE id = :id")
    suspend fun updateReceiptImageUri(id: String, receiptImageUri: String?)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRefundableExpense(expense: RefundableExpenseEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRefundableExpenses(expenses: List<RefundableExpenseEntity>)

    @Delete
    suspend fun deleteRefundableExpense(expense: RefundableExpenseEntity)

    // ── Travel Info Vault (Airline, Ticket #, KTN, Hotels) ────────────────────
    @Query("SELECT * FROM travel_info_records ORDER BY isPinned DESC, createdAtMillis DESC")
    fun getAllTravelInfoRecords(): Flow<List<TravelInfoRecordEntity>>

    @Query("SELECT * FROM travel_info_records ORDER BY isPinned DESC, createdAtMillis DESC")
    suspend fun getAllTravelInfoRecordsList(): List<TravelInfoRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTravelInfo(record: TravelInfoRecordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTravelInfoRecords(records: List<TravelInfoRecordEntity>)

    @Delete
    suspend fun deleteTravelInfo(record: TravelInfoRecordEntity)
}
