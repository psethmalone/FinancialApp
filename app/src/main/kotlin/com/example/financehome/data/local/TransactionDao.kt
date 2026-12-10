/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: TransactionDao.kt
 * ============================================================================
 * (a) What this file is:
 *     The main database librarian (`@Dao`) for the `transactions` table—where
 *     every spending purchase, bill payment, refund, and deposit is saved,
 *     searched, filtered, and summed.
 *
 *     DAO basics:
 *     - `@Query` / `@Insert` / `@Update` / `@Delete`: Tell Room what SQL
 *       operation to run on the `transactions` table.
 *     - `Flow<...>`: Live-updating data stream. Whenever a notification logs a
 *       new purchase, the Dashboard, Charts, and Transaction list automatically
 *       refresh on screen.
 *     - `suspend`: Marks one-time actions that run in the background so saving
 *       or querying never stutters the UI.
 *
 * (b) How it connects to the rest of the app:
 *     Provided by `AppDatabase.transactionDao()` and used everywhere:
 *     notification listener, CSV importer, Dashboard spending totals, Receipts,
 *     Bills/Debts auto-linking, Travel Reimbursements, and Backup/Restore.
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Default parameter `limit: Int = 10` in
 *       `getTransactionsMissingReceipts` if you want more/fewer reminders at once.
 *     - Leave alone: `CategoryTotal` property names, SQL column names, and all
 *       method signatures.
 * ============================================================================
 */
package com.example.financehome.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.financehome.data.model.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * Simple summary container returned by [TransactionDao.getSpendingTotalByCategory].
 * - [category]: Budget category name (e.g., `"Groceries"`).
 * - [total]: Sum of all `DEBIT` transaction amounts in that category.
 */
data class CategoryTotal(
    val category: String,
    val total: Double
)

/**
 * Data Access Object (`@Dao`) for [Transaction] rows in the `transactions` table.
 */
@Dao
interface TransactionDao {

    /** Saves a single transaction [t], overwriting if an identical `id` already exists. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTransaction(t: Transaction)

    /** Shorthand alias that delegates directly to [insertTransaction]. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(t: Transaction) = insertTransaction(t)

    /** Batch-inserts a [list] of transactions (used by CSV import and backup restore). */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTransactions(list: List<Transaction>)

    /** Updates all fields of an existing transaction [t]. */
    @Update
    suspend fun updateTransaction(t: Transaction)

    /** Permanently deletes transaction [t] from the database. */
    @Delete
    suspend fun deleteTransaction(t: Transaction)

    /** One-shot (`suspend`) lookup for a single transaction by [id]; returns `null` if not found. */
    @Query("SELECT * FROM transactions WHERE id = :id LIMIT 1")
    suspend fun getTransactionById(id: String): Transaction?

    /** Live stream (`Flow`) of every transaction in the database, newest first. */
    @Query("SELECT * FROM transactions ORDER BY timestampMillis DESC")
    fun getAllTransactions(): Flow<List<Transaction>>

    /**
     * Live stream (`Flow`) of recent `DEBIT` purchases that do not yet have a
     * receipt photo (`receiptImageUri IS NULL`), have not been itemized
     * (`hasItemizedReceipt = 0`), and were not marked "No receipt needed"
     * (`noReceiptNeeded = 0`). Powers the missing-receipts reminder card.
     */
    @Query(
        """
        SELECT * FROM transactions
        WHERE receiptImageUri IS NULL
          AND hasItemizedReceipt = 0
          AND noReceiptNeeded = 0
          AND type = 'DEBIT'
        ORDER BY timestampMillis DESC
        LIMIT :limit
        """
    )
    fun getTransactionsMissingReceipts(limit: Int = 10): Flow<List<Transaction>>

    /** Sets or clears the `noReceiptNeeded` flag on transaction [id]. */
    @Query("UPDATE transactions SET noReceiptNeeded = :noReceipt WHERE id = :id")
    suspend fun markNoReceiptNeeded(id: String, noReceipt: Boolean = true)

    /** Bulk-dismisses all currently missing-receipt reminders by setting `noReceiptNeeded = 1`. */
    @Query("UPDATE transactions SET noReceiptNeeded = 1 WHERE receiptImageUri IS NULL AND hasItemizedReceipt = 0 AND noReceiptNeeded = 0 AND type = 'DEBIT'")
    suspend fun markAllMissingAsNoReceipt()

    /**
     * Live stream (`Flow`) of all transactions whose timestamp falls between
     * [startMs] and [endMs] (inclusive), newest first.
     */
    @Query(
        """
        SELECT * FROM transactions
        WHERE timestampMillis >= :startMs AND timestampMillis <= :endMs
        ORDER BY timestampMillis DESC
        """
    )
    fun getTransactionsByDateRange(startMs: Long, endMs: Long): Flow<List<Transaction>>

    /**
     * Live stream (`Flow`) calculating total `DEBIT` spending between [startMs]
     * and [endMs]. `COALESCE(..., 0.0)` guarantees `0.0` instead of `null` when
     * there are no matching transactions.
     */
    @Query(
        """
        SELECT COALESCE(SUM(amount), 0.0)
        FROM transactions
        WHERE type = 'DEBIT'
          AND timestampMillis >= :startMs AND timestampMillis <= :endMs
        """
    )
    fun getSpendingBetween(startMs: Long, endMs: Long): Flow<Double>

    /**
     * One-time background (`suspend`) version of [getSpendingBetween] for
     * synchronous calculations and reports.
     */
    @Query(
        """
        SELECT COALESCE(SUM(amount), 0.0)
        FROM transactions
        WHERE type = 'DEBIT'
          AND timestampMillis >= :startMs AND timestampMillis <= :endMs
        """
    )
    suspend fun getSpendingBetweenSync(startMs: Long, endMs: Long): Double

    /** Live stream (`Flow`) of transactions belonging to a single [category], newest first. */
    @Query(
        """
        SELECT * FROM transactions
        WHERE category = :category
        ORDER BY timestampMillis DESC
        """
    )
    fun getTransactionsByCategory(category: String): Flow<List<Transaction>>

    /** Live stream (`Flow`) of discretionary ("Wants") transactions (`isDiscretionary = 1`). */
    @Query(
        """
        SELECT * FROM transactions
        WHERE isDiscretionary = 1
        ORDER BY timestampMillis DESC
        """
    )
    fun getDiscretionaryTransactions(): Flow<List<Transaction>>

    /**
     * Live stream (`Flow`) grouping all `DEBIT` spending by category and sorting
     * highest-spending category first (powers pie/bar charts).
     */
    @Query(
        """
        SELECT category, SUM(amount) AS total
        FROM transactions
        WHERE type = 'DEBIT'
        GROUP BY category
        ORDER BY total DESC
        """
    )
    fun getSpendingTotalByCategory(): Flow<List<CategoryTotal>>

    /**
     * Duplicate-guard check (`suspend`): returns `true` if a transaction with
     * the exact same [amount] and [merchant] already exists at or after [windowStart].
     * Prevents double-logging if a bank fires the same notification twice.
     */
    @Query(
        """
        SELECT EXISTS(
            SELECT 1 FROM transactions
            WHERE amount = :amount
              AND merchant = :merchant
              AND timestampMillis >= :windowStart
        )
        """
    )
    suspend fun existsRecentTransaction(amount: Double, merchant: String, windowStart: Long): Boolean

    /** One-shot (`suspend`) list of transactions not yet synced to remote storage (`isSynced = 0`). */
    @Query("SELECT * FROM transactions WHERE isSynced = 0")
    suspend fun getUnsyncedTransactions(): List<Transaction>

    /** Marks transaction [id] as synced (`isSynced = 1`). */
    @Query("UPDATE transactions SET isSynced = 1 WHERE id = :id")
    suspend fun markSynced(id: String)

    /**
     * Bulk-re-categorizes all past transactions matching [merchant] (case-insensitive)
     * when the user creates or edits a category rule. Returns count of updated rows.
     */
    @Query("UPDATE transactions SET category = :category, isDiscretionary = :isDiscretionary, notes = :notes WHERE LOWER(merchant) = LOWER(:merchant)")
    suspend fun updateCategoryForMerchant(merchant: String, category: String, isDiscretionary: Boolean, notes: String?): Int

    /** Links or unlinks a transaction [id] to a [billId] or [debtId] and updates receipt/discretionary flags. */
    @Query("UPDATE transactions SET linkedBillId = :billId, linkedDebtId = :debtId, isDiscretionary = :isDiscretionary, noReceiptNeeded = :noReceiptNeeded WHERE id = :id")
    suspend fun updateTransactionLinks(id: String, billId: String?, debtId: String?, isDiscretionary: Boolean, noReceiptNeeded: Boolean): Int

    /** Returns all `DEBIT` payments linked to [debtId], newest first. */
    @Query("SELECT * FROM transactions WHERE linkedDebtId = :debtId AND type = 'DEBIT' ORDER BY timestampMillis DESC")
    suspend fun getTransactionsForDebt(debtId: String): List<Transaction>

    /** Live stream (`Flow`) of all transactions flagged as reimbursable work expenses. */
    @Query("SELECT * FROM transactions WHERE isReimbursable = 1 OR reimbursementStatus != 'NONE' ORDER BY timestampMillis DESC")
    fun getReimbursableTransactions(): Flow<List<Transaction>>

    /** Live stream (`Flow`) of reimbursable transactions not yet linked to a Travel Expense item. */
    @Query("SELECT * FROM transactions WHERE (isReimbursable = 1 OR reimbursementStatus != 'NONE') AND linkedTravelExpenseId IS NULL ORDER BY timestampMillis DESC")
    fun getUnlinkedReimbursableTransactions(): Flow<List<Transaction>>

    /** Updates reimbursement tracking fields on transaction [id] when linked to or synced with Travel Expenses. */
    @Query("UPDATE transactions SET isReimbursable = :isReimbursable, reimbursementStatus = :reimbursementStatus, linkedTravelExpenseId = :linkedTravelExpenseId, isDiscretionary = :isDiscretionary WHERE id = :id")
    suspend fun updateReimbursementTracking(
        id: String,
        isReimbursable: Boolean,
        reimbursementStatus: String,
        linkedTravelExpenseId: String?,
        isDiscretionary: Boolean
    ): Int
}
