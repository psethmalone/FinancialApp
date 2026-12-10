/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: ReceiptDao.kt
 * ============================================================================
 * (a) What this file is:
 *     The database librarian (`@Dao`) for the `receipt_items` table, saving and
 *     analyzing itemized line items attached to store purchases.
 *
 *     DAO basics:
 *     - `@Query` / `@Insert` / `@Update` / `@Delete`: Database commands Room
 *       writes for us.
 *     - `Flow`: Streams live item lists and category spending totals to the UI.
 *     - `suspend`: Runs one-off reads/writes in the background.
 *
 * (b) How it connects to the rest of the app:
 *     Provided by `AppDatabase.receiptDao()` and used by the Receipt Scanner /
 *     Itemizer dialog, Receipt Analytics screen, and backup/restore utilities.
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Comments only.
 *     - Leave alone: `CategorySpendTotal` property names (they must match the
 *       `AS totalAmount` and `AS itemCount` column aliases in the SQL query)
 *       and all DAO method signatures.
 * ============================================================================
 */
package com.example.financehome.data.local

import androidx.room.*
import com.example.financehome.data.model.ReceiptItem
import com.example.financehome.data.model.ReceiptItemCategory
import kotlinx.coroutines.flow.Flow

/**
 * Simple summary container returned by [ReceiptDao.getAllCategorySpends].
 * Room fills these 3 fields directly from the SQL `GROUP BY category` query:
 * - [category]: One [ReceiptItemCategory] (e.g., `GROCERY`, `FUEL`).
 * - [totalAmount]: Total dollars spent across all receipt items in that category.
 * - [itemCount]: Number of individual receipt items in that category.
 */
data class CategorySpendTotal(
    val category: ReceiptItemCategory,
    val totalAmount: Double,
    val itemCount: Int
)

/**
 * Data Access Object (`@Dao`) for itemized [ReceiptItem] rows.
 */
@Dao
interface ReceiptDao {

    /**
     * Live stream (`Flow`) of all receipt line items belonging to [transactionId],
     * sorted from most expensive item to least expensive (`price DESC`).
     */
    @Query("SELECT * FROM receipt_items WHERE transactionId = :transactionId ORDER BY price DESC")
    fun getReceiptItemsForTransaction(transactionId: String): Flow<List<ReceiptItem>>

    /**
     * One-time background (`suspend`) list of receipt items for [transactionId],
     * sorted highest price first.
     */
    @Query("SELECT * FROM receipt_items WHERE transactionId = :transactionId ORDER BY price DESC")
    suspend fun getReceiptItemsForTransactionSync(transactionId: String): List<ReceiptItem>

    /** One-time background (`suspend`) list of every receipt item in the database (for backup export). */
    @Query("SELECT * FROM receipt_items")
    suspend fun getAllReceiptItemsList(): List<ReceiptItem>

    /** Batch-inserts or replaces a list of [items] (for saving a scanned receipt or restoring backup). */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReceiptItems(items: List<ReceiptItem>)

    /** Inserts or replaces a single receipt [item]. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReceiptItem(item: ReceiptItem)

    /** Updates an existing receipt [item]. */
    @Update
    suspend fun updateReceiptItem(item: ReceiptItem)

    /** Deletes a single receipt [item]. */
    @Delete
    suspend fun deleteReceiptItem(item: ReceiptItem)

    /** Deletes every receipt item attached to [transactionId] (useful before saving edited items). */
    @Query("DELETE FROM receipt_items WHERE transactionId = :transactionId")
    suspend fun deleteReceiptItemsForTransaction(transactionId: String)

    /**
     * Live stream (`Flow`) summing item prices and counting items per
     * [ReceiptItemCategory] across all saved receipts.
     */
    @Query("SELECT category, SUM(price) as totalAmount, COUNT(*) as itemCount FROM receipt_items GROUP BY category")
    fun getAllCategorySpends(): Flow<List<CategorySpendTotal>>
}
