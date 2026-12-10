/**
 * WHAT THIS FILE IS:
 * This is the in-memory "Notification Diagnostics Log" (a Repository). It keeps the latest 30
 * notification-parsing events in memory so you can inspect whether bank notifications are being
 * captured properly, and lets the Settings "Simulate Notification" tool test the parser safely.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - The background notification listener calls `logEvent` whenever a notification arrives.
 * - Settings / Diagnostics screens observe `logs` (`StateFlow`) to show a live event feed.
 * - `simulateNotification` calls `NotificationParser` and `AutoCategorizer`, then inserts a test
 *   transaction into `AppDatabase` (`transactionDao`).
 *
 * SAFE TO EDIT vs. LEAVE ALONE:
 * - SAFE: The `30` log-history cap or status strings in `simulateNotification`.
 * - LEAVE ALONE: `NotificationParser` and `AutoCategorizer` wiring.
 */
package com.example.financehome.data.repository

import android.content.Context
import android.util.Log
import com.example.financehome.data.local.AppDatabase
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionSource
import com.example.financehome.domain.AutoCategorizer
import com.example.financehome.service.NotificationParser
import com.example.financehome.service.ParsedTransaction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** One row in the temporary in-memory diagnostic log shown on the Notification Test screen. */
data class NotificationLogItem(
    val id: String = UUID.randomUUID().toString(),
    val timestampMillis: Long = System.currentTimeMillis(),
    val packageName: String,
    val summaryText: String,
    val status: String,
    val isSuccess: Boolean
)

/**
 * Singleton Repository holding the recent 30 notification-listener events in RAM (not saved to
 * disk) and offering a simulator for testing notification parsing.
 */
@Singleton
class NotificationLogRepository @Inject constructor() {

    // Live in-memory list of log items; resets when the app process restarts.
    private val _logs = MutableStateFlow<List<NotificationLogItem>>(emptyList())
    val logs: StateFlow<List<NotificationLogItem>> = _logs.asStateFlow()

    private val parser = NotificationParser()

    /**
     * Prepends a diagnostic entry to [logs] and trims the list to the 30 most recent entries so
     * memory usage stays tiny.
     */
    fun logEvent(packageName: String, summaryText: String, status: String, isSuccess: Boolean) {
        Log.d("NotificationLogRepo", "[$packageName] $status: $summaryText")
        val item = NotificationLogItem(
            packageName = packageName,
            summaryText = summaryText,
            status = status,
            isSuccess = isSuccess
        )
        val current = _logs.value.toMutableList()
        current.add(0, item) // newest first
        // Drop the oldest item if we exceed 30 entries.
        if (current.size > 30) {
            current.removeAt(current.lastIndex)
        }
        _logs.value = current
    }

    /**
     * Simulates receiving a notification. Runs exact parser (`NotificationParser`),
     * auto-categorizer (`AutoCategorizer`), and inserts the transaction into `AppDatabase`.
     */
    suspend fun simulateNotification(
        context: Context,
        packageName: String,
        title: String?,
        text: String?
    ): ParsedTransaction? {
        // Step 1: Try to extract dollar amount, merchant, and debit/credit type from the text.
        val parsed = parser.parse(packageName, title, text)
        val fullText = "$title - $text"

        if (parsed == null) {
            logEvent(packageName, fullText, "Could not parse transaction pattern", false)
            return null
        }

        // Step 2: Open Room database DAOs and load user-defined category rules.
        val db = AppDatabase.getDatabase(context)
        val transactionDao = db.transactionDao()
        val ruleDao = db.categoryRuleDao()

        val userRules = ruleDao.getAllRulesList()
        // Step 3: Pick a category (Groceries, Dining, Rent, etc.) using saved rules + built-in keywords.
        val match = AutoCategorizer.categorize(parsed.merchant, userRules)

        val transaction = Transaction(
            id = UUID.randomUUID().toString(),
            amount = parsed.amount,
            merchant = parsed.merchant,
            type = parsed.type,
            category = match.category,
            source = TransactionSource.NOTIFICATION,
            isDiscretionary = match.isDiscretionary,
            timestampMillis = System.currentTimeMillis(),
            rawNotificationText = parsed.rawText,
            notes = if (match.isRecurringRent) "Monthly Rent / Fixed Obligation" else null,
            isSynced = false
        )

        // Step 4: Save the simulated transaction and record a success entry in the diagnostic log.
        transactionDao.insertTransaction(transaction)
        logEvent(
            packageName,
            "${parsed.merchant}: \$${parsed.amount} (${match.category})",
            "CAPTURED",
            true
        )
        return parsed
    }
}
