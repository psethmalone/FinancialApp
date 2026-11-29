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

    fun init(context: Context) {
        if (isInitialized) return
        isInitialized = true

        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                Log.e(TAG, "FATAL UNCAUGHT EXCEPTION on thread ${thread.name}", throwable)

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
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit()
                    .putString(KEY_LAST_CRASH, formattedLog)
                    .putLong(KEY_LAST_CRASH_TIMESTAMP, System.currentTimeMillis())
                    .commit()

                // 2. Write to local file
                val crashFile = File(context.filesDir, CRASH_FILE_NAME)
                crashFile.writeText(formattedLog)
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to persist crash dump", t)
            } finally {
                defaultHandler?.uncaughtException(thread, throwable)
            }
        }
    }

    /**
     * Retrieves the last recorded crash log, if one exists.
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
     * Clears any saved crash records after the user has reviewed or dismissed them.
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
