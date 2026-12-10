/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: CategoryRuleDao.kt
 * ============================================================================
 * (a) What this file is:
 *     The database librarian (`@Dao`) for the `category_rules` table, which
 *     stores automatic keyword-to-category rules (e.g., `"uber"` -> `"Travel"`).
 *
 *     DAO basics:
 *     - `@Insert` / `@Update` / `@Delete` / `@Query`: Room turns these into
 *       SQLite database operations automatically.
 *     - `Flow<List<CategoryRule>>`: Keeps the Rules list screen updated live.
 *     - `suspend`: Runs reads/writes safely in the background so the UI stays smooth.
 *
 * (b) How it connects to the rest of the app:
 *     Provided by `AppDatabase.categoryRuleDao()` and used by the Rules
 *     Settings UI, notification transaction parser, and backup/restore tools.
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Comments only.
 *     - Leave alone: The list of junk keywords inside `purgeMalformedRules`
 *       (unless you intentionally want to filter additional broken tokens) and
 *       all method signatures.
 * ============================================================================
 */
package com.example.financehome.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.financehome.data.model.CategoryRule
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object (`@Dao`) for managing [CategoryRule] rows.
 */
@Dao
interface CategoryRuleDao {

    /** Saves a single [rule], replacing any existing rule with the same `id`. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRule(rule: CategoryRule)

    /** Saves a batch of [rules] (e.g., during initial seeding or backup restore). */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRules(rules: List<CategoryRule>)

    /** Updates an existing [rule] in the background. */
    @Update
    suspend fun updateRule(rule: CategoryRule)

    /** Deletes the given [rule] object from the database. */
    @Delete
    suspend fun deleteRule(rule: CategoryRule)

    /** Deletes a rule directly by its unique [id] without needing the full object. */
    @Query("DELETE FROM category_rules WHERE id = :id")
    suspend fun deleteRuleById(id: String)

    /**
     * Live stream (`Flow`) of all sorting rules, newest first (`createdAtMillis DESC`).
     */
    @Query("SELECT * FROM category_rules ORDER BY createdAtMillis DESC")
    fun getAllRules(): Flow<List<CategoryRule>>

    /**
     * One-time background (`suspend`) list of all rules, newest first—used when
     * categorizing incoming notifications or exporting a backup.
     */
    @Query("SELECT * FROM category_rules ORDER BY createdAtMillis DESC")
    suspend fun getAllRulesList(): List<CategoryRule>

    /**
     * Cleanup query: deletes overly generic or blank keywords (like `"com"`, `"app"`,
     * or empty text) that would accidentally match almost every notification.
     * Returns the number of deleted rows.
     */
    @Query("DELETE FROM category_rules WHERE LOWER(TRIM(keyword)) IN ('com', 'net', 'org', 'android', 'app', 'mobile', '')")
    suspend fun purgeMalformedRules(): Int
}
