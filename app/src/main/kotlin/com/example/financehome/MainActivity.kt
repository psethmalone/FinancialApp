/**
 * PLAIN-ENGLISH OVERVIEW OF THIS FILE:
 * (a) What this file is:
 *     This is the "front door" screen container (Activity) of FinanceHome. Every time you tap
 *     the FinanceHome app icon—or tap a notification or home-screen widget—Android opens this file.
 * (b) How it connects to the rest of the app:
 *     - Sets up background helpers: asks for notification permission, reconnects the bank
 *       notification listener (FinanceNotificationListenerService), schedules daily background
 *       sync (DailySyncWorker), and refreshes widgets.
 *     - Wraps the screen in FinanceHomeTheme (from ui/theme/Theme.kt) so every button, card, and
 *       text label automatically shares the app's colors and fonts.
 *     - Checks CrashHandler (from util/CrashHandler.kt) first: if a previous session crashed, it
 *       displays CrashReportDialog; otherwise it launches AppNavigation (from Navigation.kt), which
 *       draws the bottom tabs and all app screens.
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: the wording of the Toast message ("Crash report copied to clipboard") or the
 *       dialog text/button labels/font sizes inside CrashReportDialog at the bottom of this file.
 *     - Leave alone: "@AndroidEntryPoint", intent extra key names (EXTRA_...), permission checks,
 *       and lifecycle methods (onCreate, onNewIntent, onResume).
 */
package com.example.financehome

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import com.example.financehome.sync.DailySyncWorker
import com.example.financehome.ui.theme.FinanceHomeTheme
import dagger.hilt.android.AndroidEntryPoint

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.example.financehome.service.FinanceNotificationListenerService

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.util.CrashHandler

/**
 * The single main Android Activity that hosts all Jetpack Compose screens in FinanceHome.
 *
 * "@AndroidEntryPoint" connects this Activity to Dagger/Hilt so any ViewModels created inside
 * AppNavigation can automatically receive their database repositories and other dependencies.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    /**
     * Constants ("labels") attached to Android Intents when another part of the app—such as a
     * notification or a home-screen widget—opens MainActivity and wants it to jump to a
     * specific transaction, tab, or receipt camera screen.
     */
    companion object {
        const val EXTRA_TRANSACTION_ID = "com.example.financehome.EXTRA_TRANSACTION_ID"
        const val EXTRA_OPEN_RECEIPT_CAPTURE = "com.example.financehome.EXTRA_OPEN_RECEIPT_CAPTURE"
        const val EXTRA_INITIAL_TAB = "com.example.financehome.EXTRA_INITIAL_TAB"
    }

    // "mutableStateOf" creates an observable memory box: when its value changes, Compose
    // automatically redraws any screen watching it. These hold pending deep-link requests
    // until AppNavigation consumes and clears them.
    private val pendingTransactionId = mutableStateOf<String?>(null)
    private val pendingInitialTab = mutableStateOf<String?>(null)
    private val pendingOpenReceiptCapture = mutableStateOf(false)

    // Registers an Android system popup launcher to ask the user for notification permission.
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        // Permission result handled
    }

    /**
     * Called by Android when the Activity is first created.
     * Reads any launch instructions from the incoming Intent, starts background services, and
     * hands control over to Jetpack Compose ("setContent") to draw the UI.
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Lets the app draw smoothly behind the phone's top status bar and bottom gesture bar.
        enableEdgeToEdge()

        // Check whether a notification or widget passed instructions to open a specific item/tab.
        pendingTransactionId.value = intent?.getStringExtra(EXTRA_TRANSACTION_ID)
        pendingInitialTab.value = intent?.getStringExtra(EXTRA_INITIAL_TAB)
        pendingOpenReceiptCapture.value = intent?.getBooleanExtra(EXTRA_OPEN_RECEIPT_CAPTURE, false) == true

        // Request POST_NOTIFICATIONS on Android 13+ (API 33+) so spending alerts & receipts can post
        requestNotificationPermissionIfNeeded()

        // Ensure notification listener service connection is refreshed
        FinanceNotificationListenerService.rebindService(applicationContext)

        // Schedule periodic background refresh of SPY price cache and cloud sync
        DailySyncWorker.schedule(applicationContext)

        // setContent switches from Android setup code into Jetpack Compose UI building blocks.
        setContent {
            // Apply the shared FinanceHome colors and typography from Theme.kt to everything inside.
            FinanceHomeTheme {
                // Surface provides the full-screen background canvas using the theme's background color.
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    // "remember" keeps this value alive across screen redraws so it only checks
                    // for a saved crash file once when the screen opens.
                    val crashLog = remember { mutableStateOf(CrashHandler.getLastCrash(this@MainActivity)) }

                    if (crashLog.value != null) {
                        // Show the diagnostic popup first if the previous run crashed.
                        CrashReportDialog(
                            crashLog = crashLog.value!!,
                            onDismiss = {
                                // Delete the saved crash report so the normal app can open.
                                CrashHandler.clearLastCrash(this@MainActivity)
                                crashLog.value = null
                            },
                            onCopy = {
                                // Copy the crash details onto the phone's clipboard for easy sharing.
                                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clip = ClipData.newPlainText("Crash Log", crashLog.value)
                                clipboard.setPrimaryClip(clip)
                                Toast.makeText(this@MainActivity, "Crash report copied to clipboard", Toast.LENGTH_SHORT).show()
                            }
                        )
                    } else {
                        // Normal startup: launch AppNavigation (Navigation.kt), passing any pending
                        // deep-link instructions and callbacks to clear them once handled.
                        AppNavigation(
                            pendingTransactionId = pendingTransactionId.value,
                            onClearPendingTransaction = { pendingTransactionId.value = null },
                            pendingOpenReceiptCapture = pendingOpenReceiptCapture.value,
                            onClearOpenReceiptCapture = { pendingOpenReceiptCapture.value = false },
                            initialTabName = pendingInitialTab.value,
                            onClearInitialTab = { pendingInitialTab.value = null }
                        )
                    }
                }
            }
        }
    }

    /**
     * Called by Android if the app is already open and the user taps a new notification or widget.
     * Updates the pending deep-link values so AppNavigation jumps to the newly requested screen.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val txId = intent.getStringExtra(EXTRA_TRANSACTION_ID)
        if (!txId.isNullOrBlank()) {
            pendingTransactionId.value = txId
        }
        val tab = intent.getStringExtra(EXTRA_INITIAL_TAB)
        if (!tab.isNullOrBlank()) {
            pendingInitialTab.value = tab
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_RECEIPT_CAPTURE, false)) {
            pendingOpenReceiptCapture.value = true
        }
    }

    /**
     * Called every time the user switches back to FinanceHome from another app or the home screen.
     * Refreshes the notification listener and updates home-screen widgets with fresh numbers.
     */
    override fun onResume() {
        super.onResume()
        // Refresh listener connection when app returns to foreground
        FinanceNotificationListenerService.rebindService(applicationContext)
        com.example.financehome.widget.WidgetUpdateHelper.refreshAllWidgets(applicationContext)
    }

    /**
     * Checks if the phone runs Android 13 (Tiramisu) or newer, and if notification permission has
     * not yet been granted, triggers the system permission prompt.
     */
    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val permission = Manifest.permission.POST_NOTIFICATIONS
            if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(permission)
            }
        }
    }
}

/**
 * Popup dialog shown when a previous app session crashed, letting the user read, copy, or dismiss
 * the saved error log.
 *
 * @param crashLog The full technical crash report text retrieved from CrashHandler.
 * @param onDismiss Action run when the user taps "Dismiss" or taps outside the dialog.
 * @param onCopy Action run when the user taps "Copy Crash Log".
 */
@Composable
fun CrashReportDialog(
    crashLog: String,
    onDismiss: () -> Unit,
    onCopy: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("App Crash Diagnostic Report") },
        text = {
            // Column stacks the explanation text above the scrollable crash-log box.
            Column(
                modifier = Modifier
                    .heightIn(max = 350.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "FinanceHome encountered an unhandled error during a previous session. You can copy this stack trace to report or inspect the issue:",
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
                Spacer(modifier = Modifier.heightIn(min = 8.dp))
                // Tinted rounded box to make the monospace crash trace visually distinct.
                androidx.compose.material3.Surface(
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                    color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = crashLog,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCopy) {
                Text("Copy Crash Log")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Dismiss")
            }
        }
    )
}
