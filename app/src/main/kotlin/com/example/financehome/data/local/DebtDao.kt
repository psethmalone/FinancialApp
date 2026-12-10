/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: DebtDao.kt
 * ============================================================================
 * (a) What this file is:
 *     The database librarian (`@Dao`) for the `debts` table, handling saving,
 *     updating, deleting, and reading credit cards, loans, and mortgages.
 *
 *     DAO basics:
 *     - `@Insert` / `@Update` / `@Delete` / `@Query`: Room compiles these into
 *       safe SQLite commands at build time.
 *     - `Flow<List<Debt>>`: Live stream that notifies the Debt & Paycheck screens
 *       whenever balances or payment flags change.
 *     - `suspend`: Marks one-shot background actions so database reads/writes
 *       never freeze the app's screen.
 *
 * (b) How it connects to the rest of the app:
 *     Provided by `AppDatabase.debtDao()` and used by the Debt Snowball/Avalanche
 *     screens, Calendar/Bills screens, transaction auto-linker, and backup tools.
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
import androidx.room.Update
import com.example.financehome.data.model.Debt
import kotlinx.coroutines.flow.Flow

/**
 * Data-access object (`@Dao`) for [Debt] entities in the `debts` table.
 *
 * Reactive reads return [Flow] (live updates); one-shot reads, writes, and
 * sync helpers are plain `suspend` background functions.
 */
@Dao
interface DebtDao {

    // ── Writes ────────────────────────────────────────────────────────────────

    /**
     * Inserts a debt record [d]. `REPLACE` strategy lets callers upsert (insert
     * or overwrite) by ID without needing a separate update path.
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDebt(d: Debt)

    /** Batch-inserts a list of [debts] (e.g., when restoring from backup). */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDebts(debts: List<Debt>)

    /** Updates all columns of an existing debt record [d]. */
    @Update
    suspend fun updateDebt(d: Debt)

    /** Deletes the debt record [d] from the `debts` table. */
    @Delete
    suspend fun deleteDebt(d: Debt)

    // ── Reads (reactive) ──────────────────────────────────────────────────────

    /** Live stream (`Flow`) emitting all debts ordered by current balance descending (highest first). */
    @Query("SELECT * FROM debts ORDER BY currentBalance DESC")
    fun getAllDebts(): Flow<List<Debt>>

    // ── Reads (one-shot) ──────────────────────────────────────────────────────

    /** Returns the debt with [id], or `null` if not found (`suspend` background lookup). */
    @Query("SELECT * FROM debts WHERE id = :id LIMIT 1")
    suspend fun getDebtById(id: String): Debt?

    /** Returns all debts not yet pushed to the remote backend (`isSynced = 0`). */
    @Query("SELECT * FROM debts WHERE isSynced = 0")
    suspend fun getUnsyncedDebts(): List<Debt>

    /** Marks the debt with [id] as successfully synced (`isSynced = 1`). */
    @Query("UPDATE debts SET isSynced = 1 WHERE id = :id")
    suspend fun markSynced(id: String)

    /** Marks the debt with [id] paid or unpaid for this billing cycle and records [timestamp]. */
    @Query("UPDATE debts SET isPaidThisMonth = :isPaid, lastPaidTimestampMillis = :timestamp WHERE id = :id")
    suspend fun markPaid(id: String, isPaid: Boolean, timestamp: Long?)

    /**
     * Updates debt cycle settlement state ([nextDueDateEpochDay], [lastSettledDateEpochDay],
     * [isPaid], and [timestamp]) when a payment is logged or rolled back.
     */
    @Query("UPDATE debts SET nextDueDateEpochDay = :nextDueDateEpochDay, lastSettledDateEpochDay = :lastSettledDateEpochDay, isPaidThisMonth = :isPaid, lastPaidTimestampMillis = :timestamp WHERE id = :id")
    suspend fun updateDebtSettlement(
        id: String,
        nextDueDateEpochDay: Long,
        lastSettledDateEpochDay: Long?,
        isPaid: Boolean,
        timestamp: Long?
    )
}
