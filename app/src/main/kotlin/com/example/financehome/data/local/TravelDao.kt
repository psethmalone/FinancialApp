/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: TravelDao.kt
 * ============================================================================
 * (a) What this file is:
 *     The database librarian (`@Dao`) for all three work-travel tables:
 *     `travel_weeks` (per-diem & weekly travel bonuses), `refundable_expenses`
 *     (reimbursable out-of-pocket expenses), and `travel_info_records`
 *     (flights, hotels, rental cars, and loyalty/KTN numbers).
 *
 *     DAO basics:
 *     - `Flow<...>`: Live streams so the Travel & Paycheck screens refresh
 *       automatically whenever a trip week, expense, or booking changes.
 *     - `suspend`: Marks one-time reads, inserts, updates, and deletes so disk
 *       work runs cleanly in the background.
 *
 * (b) How it connects to the rest of the app:
 *     Provided by `AppDatabase.travelDao()` and used by the Travel screen,
 *     Paycheck Planner (for per-diem/bonus totals), Transaction reimbursement
 *     sync, and Backup/Restore.
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Comments only.
 *     - Leave alone: SQL queries and method signatures.
 * ============================================================================
 */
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

/**
 * Data Access Object (`@Dao`) for travel weeks, refundable work expenses,
 * and travel info vault records.
 */
@Dao
interface TravelDao {

    // ── Travel Weeks (Per Diem & Weekly Bonus) ────────────────────────────────

    /** Live stream (`Flow`) of all travel weeks, newest week start date first. */
    @Query("SELECT * FROM travel_weeks ORDER BY weekStartEpochDay DESC, createdAtMillis DESC")
    fun getAllTravelWeeks(): Flow<List<TravelWeekEntity>>

    /** One-shot (`suspend`) list of all travel weeks (used for calculations and backup export). */
    @Query("SELECT * FROM travel_weeks ORDER BY weekStartEpochDay DESC")
    suspend fun getAllTravelWeeksList(): List<TravelWeekEntity>

    /** Inserts a new travel [week] or overwrites an existing one with the same `id`. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTravelWeek(week: TravelWeekEntity)

    /** Batch-inserts or replaces a list of travel [weeks] (e.g., during backup restore). */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTravelWeeks(weeks: List<TravelWeekEntity>)

    /** Deletes the given travel [week] from the database. */
    @Delete
    suspend fun deleteTravelWeek(week: TravelWeekEntity)

    // ── Refundable Work Expenses ──────────────────────────────────────────────

    /** Live stream (`Flow`) of all reimbursable work expenses, most recent first. */
    @Query("SELECT * FROM refundable_expenses ORDER BY expenseDateMillis DESC, createdAtMillis DESC")
    fun getAllRefundableExpenses(): Flow<List<RefundableExpenseEntity>>

    /** One-shot (`suspend`) list of all reimbursable expenses (for backup export or sync). */
    @Query("SELECT * FROM refundable_expenses ORDER BY expenseDateMillis DESC")
    suspend fun getAllRefundableExpensesList(): List<RefundableExpenseEntity>

    /** One-shot (`suspend`) lookup for a single refundable expense by [id]; `null` if missing. */
    @Query("SELECT * FROM refundable_expenses WHERE id = :id LIMIT 1")
    suspend fun getRefundableById(id: String): RefundableExpenseEntity?

    /** Finds the refundable expense linked to bank transaction [txId], or `null` if none. */
    @Query("SELECT * FROM refundable_expenses WHERE linkedTransactionId = :txId LIMIT 1")
    suspend fun getRefundableByTransactionId(txId: String): RefundableExpenseEntity?

    /** Updates just the attached receipt photo path ([receiptImageUri]) for expense [id]. */
    @Query("UPDATE refundable_expenses SET receiptImageUri = :receiptImageUri WHERE id = :id")
    suspend fun updateReceiptImageUri(id: String, receiptImageUri: String?)

    /** Inserts a new refundable [expense] or overwrites an existing one with the same `id`. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRefundableExpense(expense: RefundableExpenseEntity)

    /** Batch-inserts or replaces a list of refundable [expenses]. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRefundableExpenses(expenses: List<RefundableExpenseEntity>)

    /** Deletes the given refundable [expense] from the database. */
    @Delete
    suspend fun deleteRefundableExpense(expense: RefundableExpenseEntity)

    // ── Travel Info Vault (Airline, Ticket #, KTN, Hotels) ────────────────────

    /** Live stream (`Flow`) of travel vault cards, showing pinned items first and newest first. */
    @Query("SELECT * FROM travel_info_records ORDER BY isPinned DESC, createdAtMillis DESC")
    fun getAllTravelInfoRecords(): Flow<List<TravelInfoRecordEntity>>

    /** One-shot (`suspend`) list of all travel vault cards (e.g., for backup export). */
    @Query("SELECT * FROM travel_info_records ORDER BY isPinned DESC, createdAtMillis DESC")
    suspend fun getAllTravelInfoRecordsList(): List<TravelInfoRecordEntity>

    /** Inserts or updates a travel vault [record]. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTravelInfo(record: TravelInfoRecordEntity)

    /** Batch-inserts or replaces a list of travel vault [records]. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTravelInfoRecords(records: List<TravelInfoRecordEntity>)

    /** Deletes the given travel vault [record] from the database. */
    @Delete
    suspend fun deleteTravelInfo(record: TravelInfoRecordEntity)
}
