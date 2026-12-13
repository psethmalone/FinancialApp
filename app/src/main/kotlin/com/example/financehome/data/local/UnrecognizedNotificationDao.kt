/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: UnrecognizedNotificationDao.kt
 * ============================================================================
 * (a) What this file is:
 *     The database librarian (`@Dao`) for the `unrecognized_notifications`
 *     table, managing the inbox of bank/payment alerts that couldn't be parsed
 *     automatically.
 *
 *     DAO basics:
 *     - `Flow<...>`: Live streams (such as the unresolved badge count!) that
 *       update on screen the instant a new unrecognized notification arrives.
 *     - `suspend`: Marks one-time saves, resolves, and deletes so disk work
 *       runs in the background without lagging the UI.
 *
 * (b) How it connects to the rest of the app:
 *     Provided by `AppDatabase.unrecognizedNotificationDao()` and used by the
 *     background Notification Listener service, the Unrecognized Alerts review
 *     screen, and Backup/Restore.
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Default parameter `limit: Int = 50` in `getAllRecent`
 *       if you want to show more or fewer recent alerts in the review list.
 *     - Leave alone: SQL queries and method signatures.
 * ============================================================================
 */
package com.example.financehome.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.financehome.data.model.UnrecognizedNotification
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object (`@Dao`) for [UnrecognizedNotification] rows.
 */
@Dao
interface UnrecognizedNotificationDao {

    /** Live stream (`Flow`) of unresolved (`isResolved = 0`) alerts, newest first. */
    @Query("SELECT * FROM unrecognized_notifications WHERE isResolved = 0 ORDER BY timestampMillis DESC")
    fun getUnresolvedNotifications(): Flow<List<UnrecognizedNotification>>

    /** Live stream (`Flow`) counting how many unresolved alerts are waiting for review (powers notification badges). */
    @Query("SELECT COUNT(*) FROM unrecognized_notifications WHERE isResolved = 0")
    fun getUnresolvedCount(): Flow<Int>

    /** Live stream (`Flow`) of the most recent [limit] alerts (resolved or unresolved), newest first. */
    @Query("SELECT * FROM unrecognized_notifications ORDER BY timestampMillis DESC LIMIT :limit")
    fun getAllRecent(limit: Int = 50): Flow<List<UnrecognizedNotification>>

    /** One-shot (`suspend`) list of every saved notification row (e.g., for backup export). */
    @Query("SELECT * FROM unrecognized_notifications ORDER BY timestampMillis DESC")
    suspend fun getAllList(): List<UnrecognizedNotification>

    /** Saves a single unrecognized [notification], replacing if the same `id` exists. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(notification: UnrecognizedNotification)

    /** Batch-saves a list of [notifications] (e.g., during backup restore). */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(notifications: List<UnrecognizedNotification>)

    /** Marks alert [id] as handled (`isResolved = 1`) so it leaves the pending inbox. */
    @Query("UPDATE unrecognized_notifications SET isResolved = 1 WHERE id = :id")
    suspend fun markResolved(id: String)

    /** Marks all pending (`isResolved = 0`) alerts as handled (`isResolved = 1`) at once. */
    @Query("UPDATE unrecognized_notifications SET isResolved = 1 WHERE isResolved = 0")
    suspend fun markAllResolved()

    /** Permanently deletes a single alert matching [id]. */
    @Query("DELETE FROM unrecognized_notifications WHERE id = :id")
    suspend fun delete(id: String)

    /** Cleans up all alerts that have already been resolved (`isResolved = 1`). */
    @Query("DELETE FROM unrecognized_notifications WHERE isResolved = 1")
    suspend fun clearResolved()
}
