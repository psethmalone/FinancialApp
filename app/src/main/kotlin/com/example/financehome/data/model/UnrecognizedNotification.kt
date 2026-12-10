/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: UnrecognizedNotification.kt
 * ============================================================================
 * (a) What this file is:
 *     The database table blueprint (`@Entity`) for an "Unmatched Bank Alert"
 *     inbox. Whenever a banking or payment app sends a phone notification
 *     whose wording the app's automatic parser doesn't recognize yet, the app
 *     saves it here so nothing is silently lost.
 *
 * (b) How it connects to the rest of the app:
 *     - `UnrecognizedNotificationDao` saves and queries these alerts.
 *     - The Notifications Review screen shows unresolved alerts (`isResolved = false`)
 *       so the user can turn them into a `Transaction` with one tap or dismiss them.
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Comments only.
 *     - Leave alone: `tableName = "unrecognized_notifications"` and column
 *       names/types (must stay in sync with `AppDatabase.kt`).
 * ============================================================================
 */
package com.example.financehome.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * Stores notifications from monitored banking or payment apps that could not be parsed
 * by automated regex rules in the `unrecognized_notifications` database table (`@Entity`),
 * allowing the user to review, manually log, or create rules.
 *
 * Fields:
 * - [id]: Auto-generated unique ID (UUID) for this row (`@PrimaryKey`).
 * - [packageName]: Android app ID that posted the notification (e.g., `"com.chase.sig.android"`).
 * - [title]: Notification headline text, if present; defaults to `null`.
 * - [text]: Short body text of the notification; defaults to `null`.
 * - [bigText]: Expanded multi-line notification text, if the bank app provided one; defaults to `null`.
 * - [rawText]: Combined full text snapshot saved for review and parser debugging.
 * - [timestampMillis]: Clock time when the notification arrived; defaults to current phone time.
 * - [isResolved]: `true` once the user has logged or dismissed this alert; defaults to `false`.
 */
@Entity(tableName = "unrecognized_notifications")
data class UnrecognizedNotification(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val packageName: String,
    val title: String? = null,
    val text: String? = null,
    val bigText: String? = null,
    val rawText: String,
    val timestampMillis: Long = System.currentTimeMillis(),
    val isResolved: Boolean = false
)
