/**
 * WHAT THIS FILE IS:
 * A repository (a clean "middleman" around phone storage) for notifications that the app saw
 * from a bank or messaging app, but could not automatically turn into a transaction (for example,
 * a weird alert wording or missing dollar amount).
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - When `FinanceNotificationListenerService` and `NotificationParser` fail to parse an incoming
 *   notification, it is saved here via `saveUnrecognized(...)`.
 * - It talks directly to `UnrecognizedNotificationDao` (the Room database helper) to read,
 *   update, or delete rows stored on your phone.
 * - The Review Queue screen reads `unresolvedNotifications` and `unresolvedCount` so you can
 *   manually log or dismiss those alerts later.
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to tweak: comments or adding new helper queries that simply forward to the DAO.
 * - Leave alone: `@Singleton`, `@Inject`, `suspend` keywords, and the `Flow` return types—those
 *   are needed by Hilt dependency injection and live UI updates.
 */
package com.example.financehome.data.repository

import com.example.financehome.data.local.UnrecognizedNotificationDao
import com.example.financehome.data.model.UnrecognizedNotification
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single shared manager (`@Singleton`) for unrecognized notifications.
 * `@Inject constructor` tells Android's Hilt system to automatically hand this class the database DAO.
 */
@Singleton
class UnrecognizedNotificationRepository @Inject constructor(
    private val dao: UnrecognizedNotificationDao
) {
    /**
     * A live stream (`Flow`) of all unrecognized notifications you haven't handled yet.
     * Whenever a row is added or resolved in the database, any screen watching this updates automatically.
     */
    val unresolvedNotifications: Flow<List<UnrecognizedNotification>> =
        dao.getUnresolvedNotifications()

    /**
     * A live count (`Flow<Int>`) of how many unhandled notifications are waiting in the queue
     * (used for badges/counters in the UI).
     */
    val unresolvedCount: Flow<Int> =
        dao.getUnresolvedCount()

    /**
     * Saves a newly captured notification that could not be auto-parsed.
     * `suspend` means it runs in the background so saving to disk never freezes the screen.
     */
    suspend fun saveUnrecognized(notification: UnrecognizedNotification) {
        dao.insert(notification)
    }

    /**
     * Marks a specific notification (by its unique `id`) as resolved once the user reviews or logs it.
     * Runs in the background (`suspend`) via the Room DAO.
     */
    suspend fun markResolved(id: String) {
        dao.markResolved(id)
    }

    /**
     * Marks every currently unresolved notification as resolved at once ("Dismiss All").
     * Runs in the background (`suspend`) via the Room DAO.
     */
    suspend fun markAllResolved() {
        dao.markAllResolved()
    }

    /**
     * Permanently removes one unrecognized notification row by its unique `id`.
     * Runs in the background (`suspend`).
     */
    suspend fun delete(id: String) {
        dao.delete(id)
    }

    /**
     * Deletes all notifications that have already been marked resolved to keep storage tidy.
     * Runs in the background (`suspend`).
     */
    suspend fun clearResolved() {
        dao.clearResolved()
    }
}
