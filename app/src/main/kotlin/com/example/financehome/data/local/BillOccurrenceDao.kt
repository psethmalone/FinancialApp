/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: BillOccurrenceDao.kt
 * ============================================================================
 * (a) What this file is:
 *     The database librarian (`@Dao`) for the `bill_occurrences` table, which
 *     tracks individual scheduled bill due dates (paid vs. unpaid, and which
 *     transaction paid them).
 *
 *     DAO basics:
 *     - `@Query`: Custom SQL read/update/delete against `bill_occurrences`.
 *     - `@Insert`: Inserts or replaces occurrence rows.
 *     - `Flow<...>`: Live-updating stream so calendar badges update automatically.
 *     - `suspend`: Runs once in the background without freezing the screen.
 *
 * (b) How it connects to the rest of the app:
 *     Provided by `AppDatabase.billOccurrenceDao()` and called by the Bill
 *     Calendar, Paycheck Planner, and auto-matching logic when bank charges
 *     arrive or the user checks off a specific due date.
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Comments only.
 *     - Leave alone: SQL queries and method signatures.
 * ============================================================================
 */
package com.example.financehome.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.financehome.data.model.BillOccurrenceEntity
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object (`@Dao`) for [BillOccurrenceEntity] rows.
 */
@Dao
interface BillOccurrenceDao {

    /**
     * One-shot (`suspend`) lookup for one specific bill occurrence identified
     * by [billId] and exact [dueDateEpochDay]. Returns `null` if not recorded yet.
     */
    @Query("SELECT * FROM bill_occurrences WHERE billId = :billId AND dueDateEpochDay = :dueDateEpochDay")
    suspend fun getOccurrence(billId: String, dueDateEpochDay: Long): BillOccurrenceEntity?

    /** Live stream (`Flow`) of all recorded occurrences for a single [billId]. */
    @Query("SELECT * FROM bill_occurrences WHERE billId = :billId")
    fun getOccurrencesForBill(billId: String): Flow<List<BillOccurrenceEntity>>

    /**
     * Live stream (`Flow`) of all bill occurrences falling between [startEpochDay]
     * and [endEpochDay] (inclusive)—used to color-code the monthly Bill Calendar.
     */
    @Query("SELECT * FROM bill_occurrences WHERE dueDateEpochDay BETWEEN :startEpochDay AND :endEpochDay")
    fun getOccurrencesInRange(startEpochDay: Long, endEpochDay: Long): Flow<List<BillOccurrenceEntity>>

    /** Live stream (`Flow`) of every occurrence row in the table. */
    @Query("SELECT * FROM bill_occurrences")
    fun getAllOccurrences(): Flow<List<BillOccurrenceEntity>>

    /** One-time background (`suspend`) snapshot list of all occurrences (e.g., for export/backup). */
    @Query("SELECT * FROM bill_occurrences")
    suspend fun getAllOccurrencesList(): List<BillOccurrenceEntity>

    /** Finds all unpaid (`isPaid = 0`) occurrences for a given [billId]. */
    @Query("SELECT * FROM bill_occurrences WHERE billId = :billId AND isPaid = 0")
    suspend fun getUnpaidOccurrencesForBill(billId: String): List<BillOccurrenceEntity>

    /** Finds all paid (`isPaid = 1`) occurrences for a given [billId]. */
    @Query("SELECT * FROM bill_occurrences WHERE billId = :billId AND isPaid = 1")
    suspend fun getPaidOccurrencesForBill(billId: String): List<BillOccurrenceEntity>

    /** Finds any bill occurrences that were settled by a specific transaction ([txId]). */
    @Query("SELECT * FROM bill_occurrences WHERE matchedTransactionId = :txId")
    suspend fun getOccurrencesByTransactionId(txId: String): List<BillOccurrenceEntity>

    /**
     * "Upserts" (updates or inserts) one [occurrence] in the background.
     * `REPLACE` updates the row if `(billId, dueDateEpochDay)` already exists.
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOccurrence(occurrence: BillOccurrenceEntity)

    /** Batch-upserts a list of [occurrences] in the background. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOccurrences(occurrences: List<BillOccurrenceEntity>)

    /** Deletes a single occurrence matching [billId] and [dueDateEpochDay]. */
    @Query("DELETE FROM bill_occurrences WHERE billId = :billId AND dueDateEpochDay = :dueDateEpochDay")
    suspend fun deleteOccurrence(billId: String, dueDateEpochDay: Long)

    /**
     * Updates only the paid status ([isPaid]), [paidDateEpochDay], and linked
     * [matchedTransactionId] for the occurrence matching [billId] + [dueDateEpochDay].
     */
    @Query("UPDATE bill_occurrences SET isPaid = :isPaid, paidDateEpochDay = :paidDateEpochDay, matchedTransactionId = :matchedTransactionId WHERE billId = :billId AND dueDateEpochDay = :dueDateEpochDay")
    suspend fun updatePaidStatus(
        billId: String,
        dueDateEpochDay: Long,
        isPaid: Boolean,
        paidDateEpochDay: Long?,
        matchedTransactionId: String?
    )
}
