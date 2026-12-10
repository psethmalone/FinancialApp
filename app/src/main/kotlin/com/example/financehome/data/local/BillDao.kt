/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: BillDao.kt
 * ============================================================================
 * (a) What this file is:
 *     The "librarian" (DAO = Data Access Object) for the `bills` database table.
 *     Screens never talk to SQLite storage directly; instead they call simple
 *     methods here, and Room generates the underlying database code.
 *
 *     Understanding DAO tags & keywords:
 *     - `@Query("...")`: Runs a custom SQL command to search, read, or update rows.
 *     - `@Insert`: Saves a new row (with `REPLACE`, it overwrites if the same ID exists).
 *     - `@Update` / `@Delete`: Updates or removes an existing row.
 *     - `Flow<...>`: Returns a live stream—whenever a bill is added, edited, or
 *       paid anywhere in the app, the screen automatically refreshes!
 *     - `suspend`: Marks a one-time background action (like saving or deleting)
 *       so disk access never freezes the phone screen.
 *
 * (b) How it connects to the rest of the app:
 *     Provided by `AppDatabase.billDao()` and used by the Bills, Calendar,
 *     Paycheck Planner, and Backup/Restore features.
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Comments only.
 *     - Leave alone: SQL table/column names (`bills`, `dueDayOfMonth`, etc.)
 *       and method signatures, because ViewModels and screens call these exact
 *       function names.
 * ============================================================================
 */
package com.example.financehome.data.local

import androidx.room.*
import com.example.financehome.data.model.Bill
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object (`@Dao`) for reading and writing [Bill] rows in the `bills` table.
 */
@Dao
interface BillDao {

    /**
     * Live stream (`Flow`) of every bill sorted by due day of the month (1st to 31st).
     * Any screen watching this automatically updates when bills change.
     */
    @Query("SELECT * FROM bills ORDER BY dueDayOfMonth ASC")
    fun getAllBills(): Flow<List<Bill>>

    /**
     * One-time background (`suspend`) lookup for a single bill matching [id].
     * Returns `null` if no bill has that ID.
     */
    @Query("SELECT * FROM bills WHERE id = :id")
    suspend fun getBillById(id: String): Bill?

    /**
     * Saves one [bill] in the background (`suspend`). If a bill with the same
     * `id` already exists, `OnConflictStrategy.REPLACE` overwrites it cleanly.
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBill(bill: Bill)

    /**
     * Saves a list of [bills] at once (used during backup restore or bulk setup).
     * Overwrites any existing rows with matching `id`s.
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBills(bills: List<Bill>)

    /** Updates an existing [bill] row in the database (`suspend` background write). */
    @Update
    suspend fun updateBill(bill: Bill)

    /** Permanently deletes [bill] from the `bills` table (`suspend` background write). */
    @Delete
    suspend fun deleteBill(bill: Bill)

    /**
     * Quick-updates only the legacy monthly paid flag (`isPaidThisMonth`) and
     * payment timestamp for bill [id].
     */
    @Query("UPDATE bills SET isPaidThisMonth = :isPaid, lastPaidTimestampMillis = :timestamp WHERE id = :id")
    suspend fun markPaid(id: String, isPaid: Boolean, timestamp: Long?)

    /**
     * Atomically updates a bill's cycle-tracking dates ([nextDueDateEpochDay],
     * [lastSettledDateEpochDay]) along with [isPaid] and [timestamp] when a
     * bill payment is settled or undone.
     */
    @Query("UPDATE bills SET nextDueDateEpochDay = :nextDueDateEpochDay, lastSettledDateEpochDay = :lastSettledDateEpochDay, isPaidThisMonth = :isPaid, lastPaidTimestampMillis = :timestamp WHERE id = :id")
    suspend fun updateSettlement(
        id: String,
        nextDueDateEpochDay: Long,
        lastSettledDateEpochDay: Long?,
        isPaid: Boolean,
        timestamp: Long?
    )

    /** Resets every bill's `isPaidThisMonth` flag back to `0` (false) at the start of a new month. */
    @Query("UPDATE bills SET isPaidThisMonth = 0")
    suspend fun resetMonthlyPaidStatus()

    /**
     * Live stream (`Flow`) of the raw sum of `amount` across all bills
     * (returns `null` if the table is empty).
     */
    @Query("SELECT SUM(amount) FROM bills")
    fun getTotalMonthlyBills(): Flow<Double?>
}
