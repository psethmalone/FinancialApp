/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: MerchantBillRuleDao.kt
 * ============================================================================
 * (a) What this file is:
 *     The database librarian (`@Dao`) for the `merchant_bill_rules` table,
 *     saving and looking up remembered pairings between merchant names and
 *     specific recurring Bills or Debts.
 *
 *     DAO basics:
 *     - `@Query` / `@Insert` / `@Delete`: Reads, saves, or deletes rows.
 *     - `Flow`: Streams live rule changes to UI screens.
 *     - `suspend`: Runs one-off reads/writes safely in the background.
 *
 * (b) How it connects to the rest of the app:
 *     Provided by `AppDatabase.merchantBillRuleDao()` and used when incoming
 *     transactions are matched against recurring bills/debts, as well as in
 *     backup/restore.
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
import com.example.financehome.data.model.MerchantBillRuleEntity
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object (`@Dao`) for [MerchantBillRuleEntity] rows.
 */
@Dao
interface MerchantBillRuleDao {

    /**
     * One-shot (`suspend`) lookup for a remembered bill/debt rule matching
     * [normalizedMerchant]. Returns `null` if no rule exists yet.
     */
    @Query("SELECT * FROM merchant_bill_rules WHERE normalizedMerchant = :normalizedMerchant")
    suspend fun getRule(normalizedMerchant: String): MerchantBillRuleEntity?

    /** Live stream (`Flow`) of every saved merchant-to-bill rule. */
    @Query("SELECT * FROM merchant_bill_rules")
    fun getAllRules(): Flow<List<MerchantBillRuleEntity>>

    /** One-time background (`suspend`) list of all rules (for auto-matching or backup export). */
    @Query("SELECT * FROM merchant_bill_rules")
    suspend fun getAllRulesList(): List<MerchantBillRuleEntity>

    /** Inserts or replaces [rule] for its `normalizedMerchant` key. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRule(rule: MerchantBillRuleEntity)

    /** Deletes the given [rule] from the database. */
    @Delete
    suspend fun deleteRule(rule: MerchantBillRuleEntity)
}
