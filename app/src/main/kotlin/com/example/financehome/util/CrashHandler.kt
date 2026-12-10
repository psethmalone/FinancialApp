/**
 * PLAIN-ENGLISH OVERVIEW OF THIS FILE:
 * (a) What this file is:
 *     The app's "black box flight recorder". If FinanceHome ever hits an unexpected bug and
 *     crashes, this utility catches the error details right before the app closes and saves them
 *     on your phone so you can see what went wrong next time you reopen the app.
 * (b) How it connects to the rest of the app:
 *     - FinanceHomeApplication.kt calls [CrashHandler.init] as soon as the app process starts.
 *     - MainActivity.kt calls [CrashHandler.getLastCrash] on startup: if a crash report exists,
 *       MainActivity shows CrashReportDialog, and tapping Dismiss calls [CrashHandler.clearLastCrash].
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Leave this file alone unless you want to change the text header lines inside `formattedLog`.
 *     - Never replace `.commit()` with `.apply()` inside the crash handler: `.commit()` writes
 *       synchronously before Android kills the crashed process.
 */
package com.example.financehome.util

import android.content.Context
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Global uncaught exception handler that persists crash stack traces to disk and SharedPreferences
 * so users and developers can inspect the exact cause of any runtime failure.
 */
object CrashHandler {
    private const val TAG = "CrashHandler"
    private const val CRASH_FILE_NAME = "last_crash.txt"
    private const val PREFS_NAME = "crash_prefs"
    private const val KEY_LAST_CRASH = "last_crash_trace"
    private const val KEY_LAST_CRASH_TIMESTAMP = "last_crash_timestamp"

    private var isInitialized = false

    /**
     * Hooks into Java/Android's global crash listener so any unhandled crash is recorded before
     * the app exits.
     *
     * @param context Application context used to access SharedPreferences and internal file storage.
     */
    fun init(context: Context) {
        if (isInitialized) return
        isInitialized = true

        // Save Android's original crash handler so we can hand control back to it after logging.
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                Log.e(TAG, "FATAL UNCAUGHT EXCEPTION on thread ${thread.name}", throwable)

                // Convert the technical exception stack trace into a readable String.
                val sw = StringWriter()
                val pw = PrintWriter(sw)
                throwable.printStackTrace(pw)
                val stackTrace = sw.toString()

                val timeStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
                val formattedLog = buildString {
                    appendLine("=== CRASH REPORT ===")
                    appendLine("Timestamp: $timeStr")
                    appendLine("Thread: ${thread.name} (id: ${thread.id})")
                    appendLine("Exception: ${throwable::class.java.name}: ${throwable.message}")
                    appendLine("Stack Trace:")
                    appendLine(stackTrace)
                }

                // 1. Write to SharedPreferences
                // Uses commit() (immediate write) instead of apply() because the app is about to die.
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit()
                    .putString(KEY_LAST_CRASH, formattedLog)
                    .putLong(KEY_LAST_CRASH_TIMESTAMP, System.currentTimeMillis())
                    .commit()

                // 2. Write to local file
                // Also saves a backup text file inside the app's private files folder.
                val crashFile = File(context.filesDir, CRASH_FILE_NAME)
                crashFile.writeText(formattedLog)
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to persist crash dump", t)
            } finally {
                // Hand off to Android's default handler so the OS finishes closing the crashed app cleanly.
                defaultHandler?.uncaughtException(thread, throwable)
            }
        }
    }

    /**
     * Retrieves the last recorded crash log, if one exists (checking SharedPreferences first, then
     * the backup file). Returns null when there is no unreviewed crash.
     */
    fun getLastCrash(context: Context): String? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val fromPrefs = prefs.getString(KEY_LAST_CRASH, null)
        if (!fromPrefs.isNullOrBlank()) return fromPrefs

        val crashFile = File(context.filesDir, CRASH_FILE_NAME)
        return if (crashFile.exists()) {
            try {
                crashFile.readText()
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }
    }

    /**
     * Clears any saved crash records from both SharedPreferences and disk after the user has
     * reviewed or dismissed them in CrashReportDialog.
     */
    fun clearLastCrash(context: Context) {
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().remove(KEY_LAST_CRASH).remove(KEY_LAST_CRASH_TIMESTAMP).apply()

            val crashFile = File(context.filesDir, CRASH_FILE_NAME)
            if (crashFile.exists()) {
                crashFile.delete()
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to clear crash record", t)
        }
    }
}
