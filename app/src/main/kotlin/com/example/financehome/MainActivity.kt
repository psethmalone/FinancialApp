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

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_TRANSACTION_ID = "com.example.financehome.EXTRA_TRANSACTION_ID"
        const val EXTRA_OPEN_RECEIPT_CAPTURE = "com.example.financehome.EXTRA_OPEN_RECEIPT_CAPTURE"
        const val EXTRA_INITIAL_TAB = "com.example.financehome.EXTRA_INITIAL_TAB"
    }

    private val pendingTransactionId = mutableStateOf<String?>(null)
    private val pendingInitialTab = mutableStateOf<String?>(null)
    private val pendingOpenReceiptCapture = mutableStateOf(false)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        // Permission result handled
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        pendingTransactionId.value = intent?.getStringExtra(EXTRA_TRANSACTION_ID)
        pendingInitialTab.value = intent?.getStringExtra(EXTRA_INITIAL_TAB)
        pendingOpenReceiptCapture.value = intent?.getBooleanExtra(EXTRA_OPEN_RECEIPT_CAPTURE, false) == true

        // Request POST_NOTIFICATIONS on Android 13+ (API 33+) so spending alerts & receipts can post
        requestNotificationPermissionIfNeeded()

        // Ensure notification listener service connection is refreshed
        FinanceNotificationListenerService.rebindService(applicationContext)

        // Schedule periodic background refresh of SPY price cache and cloud sync
        DailySyncWorker.schedule(applicationContext)

        setContent {
            FinanceHomeTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val crashLog = remember { mutableStateOf(CrashHandler.getLastCrash(this@MainActivity)) }

                    if (crashLog.value != null) {
                        CrashReportDialog(
                            crashLog = crashLog.value!!,
                            onDismiss = {
                                CrashHandler.clearLastCrash(this@MainActivity)
                                crashLog.value = null
                            },
                            onCopy = {
                                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clip = ClipData.newPlainText("Crash Log", crashLog.value)
                                clipboard.setPrimaryClip(clip)
                                Toast.makeText(this@MainActivity, "Crash report copied to clipboard", Toast.LENGTH_SHORT).show()
                            }
                        )
                    } else {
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

    override fun onResume() {
        super.onResume()
        // Refresh listener connection when app returns to foreground
        FinanceNotificationListenerService.rebindService(applicationContext)
        com.example.financehome.widget.WidgetUpdateHelper.refreshAllWidgets(applicationContext)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val permission = Manifest.permission.POST_NOTIFICATIONS
            if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(permission)
            }
        }
    }
}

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
