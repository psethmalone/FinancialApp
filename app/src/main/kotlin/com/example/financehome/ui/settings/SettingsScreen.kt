/**
 * WHAT THIS FILE IS:
 * The main Settings tab UI. It organizes all configuration into clear cards:
 * 1. **Notification Health & Status**: Checks Android permissions (`POST_NOTIFICATIONS` and
 *    Notification Listener Access), lets you reconnect the listener, and opens `MonitoredAppsDialog`
 *    and `SpendingThresholdDialog`.
 * 2. **Rules & Financial Profile**: Opens `ManageRulesScreen` and the Onboarding setup questionnaire.
 * 3. **Cloud Sync & Backups**: Toggles Firebase Firestore sync, exports/restores full JSON snapshots
 *    via `DataBackupManager`, imports bank CSVs (`CsvImportScreen`), and exports CSVs.
 * 4. **App Updates**: Shows current version, auto-check toggle, update source repo/URL, and opens `UpdateDialog`.
 * 5. **Developer & Diagnostics**: Collapsible simulators, live Notification Parser Sandbox, and recent logs.
 * 6. **Danger Zone**: "Backup & Reset" or "Wipe Without Backup" to reset all app data cleanly.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Collects `uiState` from `SettingsViewModel` and sends every user tap as a `SettingsUiEvent`.
 * - Uses `DisposableEffect(lifecycleOwner)` to refresh permission status automatically whenever you
 *   return from Android's system Settings screen (`ON_RESUME`).
 * - Uses Android's `FileProvider` in `shareCsvFile` / `shareJsonFile` to safely share exported files.
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to tweak: card titles, descriptions, button labels, and spacing (`16.dp`, `18.dp`).
 * - Leave alone: the Android `Settings.ACTION_*` intents, `FileProvider` authority (`packageName.fileprovider`),
 *   and `viewModel.onEvent(...)` event dispatches.
 */
package com.example.financehome.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.financehome.BuildConfig
import com.example.financehome.data.model.UpdateCheckResult
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import com.example.financehome.ui.update.UpdateDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.widget.Toast
import java.io.File
import java.text.NumberFormat
import java.util.Locale

/**
 * Main Settings screen composable hosting permissions, monitored apps, spending alerts,
 * backup/restore, CSV import/export, app updates, developer sandbox, and data reset.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onNavigateToCsvImport: () -> Unit,
    onNavigateToManageRules: () -> Unit,
    onNavigateToOnboarding: () -> Unit = {},
    onDataReset: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val uiState by viewModel.uiState.collectAsState()
    val isCloudSyncEnabled = uiState.isCloudSyncEnabled
    val hasNotificationPermission = uiState.hasNotificationPermission
    val isPostNotificationsGranted = uiState.isPostNotificationsGranted
    val isListenerConnected = uiState.isListenerConnected
    val exportState = uiState.exportState

    val updateCheckResult = uiState.updateCheckResult
    val downloadState = uiState.downloadState
    val updateRepo = uiState.updateRepo
    val isAutoCheckUpdatesEnabled = uiState.isAutoCheckUpdatesEnabled
    val showUpdateDialog = uiState.showUpdateDialog

    val notificationLogs = uiState.notificationLogs
    val notificationFilterConfig = uiState.notificationFilterConfig
    val spendingAlertConfig = uiState.spendingAlertConfig
    val simulationFeedback = uiState.simulationFeedback

    // Local dialog visibility & text-input state remembered while SettingsScreen stays on screen.
    var showCloudSyncDialog by remember { mutableStateOf(false) }
    var showEditRepoDialog by remember { mutableStateOf(false) }
    var showCustomSimulatorDialog by remember { mutableStateOf(false) }
    var showAppFilterDialog by remember { mutableStateOf(false) }
    var showSpendingThresholdDialog by remember { mutableStateOf(false) }
    var editingRepoText by remember { mutableStateOf("") }
    var customSimulatorText by remember { mutableStateOf("") }
    var showLogsExpanded by remember { mutableStateOf(false) }
    var showDeveloperTools by remember { mutableStateOf(false) }

    val backupState = uiState.backupState
    val isBackingUp = uiState.isBackingUp
    val isRestoring = uiState.isRestoring
    val isResetting = uiState.isResetting
    val parserTestResult = uiState.parserTestResult

    var showResetDialog by remember { mutableStateOf(false) }
    var keepMonitoredAppsOnReset by remember { mutableStateOf(true) }
    var pendingResetBackupFile by remember { mutableStateOf<File?>(null) }
    var showSandboxDialog by remember { mutableStateOf(false) }

    // Safe Backup & Reset flow: asks the user where to save the JSON backup first, verifies the write
    // succeeds, and only then clears local app data.
    val backupAndResetSaveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        val backupFile = pendingResetBackupFile
        pendingResetBackupFile = null
        if (uri == null || backupFile == null) {
            Toast.makeText(context, "Backup cancelled — no data was reset.", Toast.LENGTH_SHORT).show()
            return@rememberLauncherForActivityResult
        }
        val wroteOk = try {
            val out = context.contentResolver.openOutputStream(uri)
            if (out == null) {
                false
            } else {
                backupFile.inputStream().use { input ->
                    out.use { output ->
                        input.copyTo(output)
                        output.flush()
                    }
                }
                true
            }
        } catch (_: Exception) {
            false
        }
        if (wroteOk) {
            viewModel.onEvent(
                SettingsUiEvent.ResetAllData(keepMonitoredApps = keepMonitoredAppsOnReset) {
                    Toast.makeText(context, "Backup saved and data reset complete!", Toast.LENGTH_SHORT).show()
                    onDataReset()
                }
            )
        } else {
            Toast.makeText(context, "Could not write backup file — data was not reset.", Toast.LENGTH_LONG).show()
        }
    }

    // Android file picker for selecting a `.json` backup file to restore into Room.
    val restoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            viewModel.onEvent(
                SettingsUiEvent.RestoreBackupFromUri(context, it) { summary ->
                    Toast.makeText(context, summary, Toast.LENGTH_LONG).show()
                }
            )
        }
    }

    // Whenever the user returns to this screen (e.g. after toggling Notification Access in Android Settings),
    // reload settings and re-check permissions automatically.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onEvent(SettingsUiEvent.LoadSettings(context))
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        modifier = modifier
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 80.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Top Settings Header (uses "Settings & Preferences" so it never collides with bottom-nav "Settings")
            item {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Settings & Preferences",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "Notification permissions, rules, sync, backups & diagnostics",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Real-Time Notification Detection & Health Check Card
            item {
                val overallHealthy = hasNotificationPermission && isPostNotificationsGranted
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (overallHealthy) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                        else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(
                                    imageVector = if (overallHealthy) Icons.Default.CheckCircle else Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = if (overallHealthy) ColorIncome else ColorExpense
                                )
                                Text(
                                    text = "Notification Health & Status",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            if (hasNotificationPermission) {
                                FilledTonalIconButton(
                                    onClick = { viewModel.onEvent(SettingsUiEvent.RebindListenerService(context)) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = "Reconnect Listener", modifier = Modifier.size(16.dp))
                                }
                            }
                        }

                        // Status Item 1: Outgoing Alerts Permission (POST_NOTIFICATIONS)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Outgoing Push Alerts",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                                    )
                                    Text(
                                        text = if (isPostNotificationsGranted) "✓ Allowed" else "❌ Blocked",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = if (isPostNotificationsGranted) ColorIncome else ColorExpense
                                    )
                                }
                                Text(
                                    text = if (isPostNotificationsGranted)
                                        "App can send safe-to-spend notifications, deficit warnings, and receipt reminders."
                                    else
                                        "Required on Android 13+ to show threshold alerts and receipts in your notification shade.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (!isPostNotificationsGranted) {
                                    Button(
                                        onClick = {
                                            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                            }
                                            context.startActivity(intent)
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Allow Notifications in Android Settings", fontSize = 12.sp)
                                    }
                                }
                            }
                        }

                        // Status Item 2: Incoming Notification Access (Listener Service)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Incoming Bank Detection",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                                    )
                                    Text(
                                        text = if (hasNotificationPermission) {
                                            if (isListenerConnected) "✓ Connected" else "✓ Granted (Sleeping)"
                                        } else "❌ Disabled",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = if (hasNotificationPermission) ColorIncome else ColorExpense
                                    )
                                }
                                Text(
                                    text = if (hasNotificationPermission)
                                        "FinanceHome automatically reads notifications from Cash App, banks, and text alerts to record transactions."
                                    else
                                        "Notification Access is disabled. FinanceHome cannot detect bank purchases or SMS texts until this is enabled.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                if (!hasNotificationPermission) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "💡 Android 13/14+ Tip: If the toggle is grayed out (\"Restricted setting\"):\n1. Open phone Settings > Apps > FinanceHome\n2. Tap the 3 dots (⋮) in the top-right corner\n3. Tap 'Allow restricted settings'\n4. Return here to enable Notification Access.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }

                                    Button(
                                        onClick = {
                                            val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                            context.startActivity(intent)
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Grant Notification Access", fontSize = 12.sp)
                                    }
                                } else if (!isListenerConnected) {
                                    OutlinedButton(
                                        onClick = { viewModel.onEvent(SettingsUiEvent.RebindListenerService(context)) },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Reconnect Listener Service", fontSize = 12.sp)
                                    }
                                }
                            }
                        }

                        FilledTonalButton(
                            onClick = { showAppFilterDialog = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Monitored Apps & SMS Rules (${notificationFilterConfig.monitoredPackages.size} apps)")
                        }

                        FilledTonalButton(
                            onClick = { showSpendingThresholdDialog = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            val thresholdStr = NumberFormat.getCurrencyInstance(Locale.US).format(spendingAlertConfig.lowCushionThreshold)
                            Text("Spending Alerts & Thresholds ($thresholdStr)")
                        }
                    }
                }
            }

            // Rules & Financial Profile Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.RuleFolder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Rules & Financial Profile",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                        Text(
                            text = "Configure merchant auto-categorization, recurring rent tags, and your pay/debt baseline.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = onNavigateToManageRules,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Tune, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Manage Category Rules & Rent")
                        }
                        OutlinedButton(
                            onClick = onNavigateToOnboarding,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Assignment, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Setup Questionnaire (Review & Edit)")
                        }
                    }
                }
            }

            // Cloud Sync & Backups Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CloudSync,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "Cloud Sync & Backups",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                    )
                                }
                                Text(
                                    text = "Mirror data to Firebase Firestore or export/import local JSON and CSV snapshots.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Switch(
                                checked = isCloudSyncEnabled,
                                onCheckedChange = { enable ->
                                    if (enable) {
                                        showCloudSyncDialog = true
                                    } else {
                                        viewModel.onEvent(SettingsUiEvent.SetCloudSyncEnabled(context, false))
                                    }
                                }
                            )
                        }

                        if (isCloudSyncEnabled) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        Icons.Default.CloudDone,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "Cloud sync is active. Room DB remains your fast local source of truth.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

                        // Full Backup (JSON)
                        Button(
                            onClick = {
                                viewModel.onEvent(
                                    SettingsUiEvent.ExportFullBackup { file ->
                                        shareJsonFile(context, file)
                                    }
                                )
                            },
                            enabled = !isBackingUp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (isBackingUp) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                Spacer(modifier = Modifier.width(8.dp))
                            } else {
                                Icon(Icons.Default.Backup, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("Backup All Data (JSON)")
                        }

                        // Restore from Backup (JSON)
                        OutlinedButton(
                            onClick = { restoreLauncher.launch("application/json") },
                            enabled = !isRestoring,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (isRestoring) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                            } else {
                                Icon(Icons.Default.Restore, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("Restore Data from Backup (JSON)")
                        }

                        // Import CSV Button
                        OutlinedButton(
                            onClick = onNavigateToCsvImport,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.UploadFile, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Import Bank Statement (CSV)")
                        }

                        // Export CSV Button
                        OutlinedButton(
                            onClick = {
                                viewModel.onEvent(
                                    SettingsUiEvent.ExportTransactionsAsCsv(context) { file ->
                                        shareCsvFile(context, file)
                                    }
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.FileDownload, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Export Transactions to CSV")
                        }

                        if (backupState != null) {
                            Text(
                                text = backupState,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else if (exportState != null) {
                            Text(
                                text = exportState,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // App Updates Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "App Updates",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                            Icon(
                                imageVector = Icons.Default.SystemUpdate,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }

                        // Version info
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Installed Version",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        // Auto-check toggle
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Check Automatically",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                                )
                                Text(
                                    text = "Silently look for newer versions on launch and resume",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.outline
                                )
                            }
                            Switch(
                                checked = isAutoCheckUpdatesEnabled,
                                onCheckedChange = { viewModel.onEvent(SettingsUiEvent.SetAutoCheckUpdates(it)) }
                            )
                        }

                        // Update Source / GitHub Repo
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Update Source",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                                )
                                Text(
                                    text = updateRepo,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(
                                onClick = {
                                    editingRepoText = updateRepo
                                    showEditRepoDialog = true
                                }
                            ) {
                                Icon(
                                    Icons.Default.Edit,
                                    contentDescription = "Edit Update Source",
                                    tint = MaterialTheme.colorScheme.outline
                                )
                            }
                        }

                        // Check status / Button
                        when (val result = updateCheckResult) {
                            is UpdateCheckResult.Checking -> {
                                Button(
                                    onClick = {},
                                    enabled = false,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text("Checking for updates...")
                                }
                            }
                            is UpdateCheckResult.UpdateAvailable -> {
                                Button(
                                    onClick = { viewModel.onEvent(SettingsUiEvent.OpenUpdateDialog) },
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ColorIncome
                                    )
                                ) {
                                    Icon(Icons.Default.SystemUpdate, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Update Available (v${result.updateInfo.versionName}) — Install")
                                }
                            }
                            is UpdateCheckResult.UpToDate -> {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton(
                                        onClick = { viewModel.onEvent(SettingsUiEvent.CheckForUpdates) },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = null)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Check for Updates")
                                    }
                                    Text(
                                        text = "✓ You are up to date (v${result.currentVersion})",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ColorIncome
                                    )
                                }
                            }
                            is UpdateCheckResult.Error -> {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton(
                                        onClick = { viewModel.onEvent(SettingsUiEvent.CheckForUpdates) },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = null)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Check for Updates")
                                    }
                                    Text(
                                        text = "Error: ${result.message}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                            is UpdateCheckResult.Idle -> {
                                OutlinedButton(
                                    onClick = { viewModel.onEvent(SettingsUiEvent.CheckForUpdates) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Check for Updates")
                                }
                            }
                        }
                    }
                }
            }

            // Collapsible Developer & Diagnostics Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showDeveloperTools = !showDeveloperTools },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Science,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Column {
                                    Text(
                                        text = "Developer & Diagnostics",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                    )
                                    Text(
                                        text = if (showDeveloperTools) {
                                            "Simulators, parser sandbox & recent listener logs"
                                        } else {
                                            "Tap to expand simulators, rule tester & logs (${notificationLogs.size})"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Icon(
                                imageVector = if (showDeveloperTools) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (showDeveloperTools) "Collapse Developer Tools" else "Expand Developer Tools"
                            )
                        }

                        if (showDeveloperTools) {
                            HorizontalDivider()

                            Text(
                                text = "Test Transaction Capture",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = "Simulate incoming bank notifications or text messages to verify parser, auto-categorizer, and swipe queue.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            if (simulationFeedback != null) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = simulationFeedback,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Button(
                                    onClick = { viewModel.onEvent(SettingsUiEvent.SimulateCashApp(context)) },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                                ) {
                                    Text("Cash App", fontSize = 11.sp)
                                }

                                Button(
                                    onClick = { viewModel.onEvent(SettingsUiEvent.SimulateAllyBank(context)) },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                                ) {
                                    Text("Ally Bank", fontSize = 11.sp)
                                }

                                Button(
                                    onClick = { viewModel.onEvent(SettingsUiEvent.SimulateBankSms(context)) },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                                ) {
                                    Text("Bank SMS", fontSize = 11.sp)
                                }
                            }

                            OutlinedButton(
                                onClick = {
                                    customSimulatorText = ""
                                    showCustomSimulatorDialog = true
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Test Custom Notification Text...")
                            }

                            OutlinedButton(
                                onClick = { viewModel.onEvent(SettingsUiEvent.SendTestSpendingAlert()) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Notifications, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Test Push Notification in System Tray")
                            }

                            OutlinedButton(
                                onClick = { showSandboxDialog = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Science, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Notification Rule & Parser Sandbox")
                            }

                            if (notificationLogs.isNotEmpty()) {
                                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { showLogsExpanded = !showLogsExpanded },
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Recent Notifications (${notificationLogs.size})",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                                    )
                                    Icon(
                                        imageVector = if (showLogsExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = null
                                    )
                                }

                                if (showLogsExpanded) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        notificationLogs.take(5).forEach { log ->
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.surface,
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Column(modifier = Modifier.padding(8.dp)) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween
                                                    ) {
                                                        Text(
                                                            text = log.packageName.substringAfterLast('.'),
                                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                            color = MaterialTheme.colorScheme.primary
                                                        )
                                                        Text(
                                                            text = log.status,
                                                            style = MaterialTheme.typography.labelSmall.copy(
                                                                fontWeight = FontWeight.Bold,
                                                                color = if (log.isSuccess) ColorIncome else ColorExpense
                                                            )
                                                        )
                                                    }
                                                    Text(
                                                        text = log.summaryText,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        maxLines = 2
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Danger Zone Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = "Danger Zone",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Text(
                            text = "Permanently wipe local transactions, bills, budgets, and preferences. Export a JSON backup first if you may want to restore.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = { showResetDialog = true },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.DeleteForever, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Reset All App Data")
                        }
                    }
                }
            }

            // About Section
            item {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "FinanceHome v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Privacy-first personal finance with real-time detection",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }
        }
    }

    if (showEditRepoDialog) {
        AlertDialog(
            onDismissRequest = { showEditRepoDialog = false },
            title = { Text("Update Source Repository") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter GitHub repository (owner/repo) or a custom JSON manifest URL:",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedTextField(
                        value = editingRepoText,
                        onValueChange = { editingRepoText = it },
                        label = { Text("Repository / URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (editingRepoText.isNotBlank()) {
                            viewModel.onEvent(SettingsUiEvent.SetUpdateRepo(editingRepoText))
                        }
                        showEditRepoDialog = false
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditRepoDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showUpdateDialog && updateCheckResult is UpdateCheckResult.UpdateAvailable) {
        val info = updateCheckResult.updateInfo
        UpdateDialog(
            updateInfo = info,
            downloadState = downloadState,
            onStartDownload = { viewModel.onEvent(SettingsUiEvent.StartDownload(info.downloadUrl)) },
            onCancelDownload = { viewModel.onEvent(SettingsUiEvent.CancelUpdateDownload) },
            onDismiss = { viewModel.onEvent(SettingsUiEvent.DismissUpdateDialog) }
        )
    }

    if (showCloudSyncDialog) {
        AlertDialog(
            onDismissRequest = { showCloudSyncDialog = false },
            title = { Text("Enable Cloud Sync?") },
            text = {
                Text("When enabled, your transactions and debts will be encrypted and mirrored to your private Firebase Firestore cloud store. This lets you access your data from a browser or another device in the future.\n\nAll data is kept fully offline on your device as well.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.onEvent(SettingsUiEvent.SetCloudSyncEnabled(context, true))
                        showCloudSyncDialog = false
                    }
                ) {
                    Text("Enable Sync")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCloudSyncDialog = false }) {
                    Text("Keep Local Only")
                }
            }
        )
    }

    if (showCustomSimulatorDialog) {
        AlertDialog(
            onDismissRequest = { showCustomSimulatorDialog = false },
            title = { Text("Simulate Bank Notification") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Paste or type any bank notification text to test:",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedTextField(
                        value = customSimulatorText,
                        onValueChange = { customSimulatorText = it },
                        label = { Text("Notification text") },
                        placeholder = { Text("e.g. Card charged $24.99 at Target") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (customSimulatorText.isNotBlank()) {
                            viewModel.onEvent(SettingsUiEvent.SimulateCustom(context, customSimulatorText))
                        }
                        showCustomSimulatorDialog = false
                    }
                ) {
                    Text("Simulate")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomSimulatorDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showAppFilterDialog) {
        MonitoredAppsDialog(
            config = notificationFilterConfig,
            onDismiss = { showAppFilterDialog = false },
            onTogglePackage = { viewModel.onEvent(SettingsUiEvent.ToggleMonitoredPackage(it)) },
            onToggleSmsEnabled = { viewModel.onEvent(SettingsUiEvent.SetSmsEnabled(it)) },
            onToggleRequireDollar = { viewModel.onEvent(SettingsUiEvent.SetRequireDollarSignForSms(it)) },
            onAddKeyword = { viewModel.onEvent(SettingsUiEvent.AddSmsKeyword(it)) },
            onRemoveKeyword = { viewModel.onEvent(SettingsUiEvent.RemoveSmsKeyword(it)) },
            onResetKeywords = { viewModel.onEvent(SettingsUiEvent.ResetSmsKeywords) },
            onAddCustomPackage = { viewModel.onEvent(SettingsUiEvent.SetPackageMonitored(it, true)) }
        )
    }

    if (showSpendingThresholdDialog) {
        SpendingThresholdDialog(
            currentConfig = spendingAlertConfig,
            onDismiss = { showSpendingThresholdDialog = false },
            onSave = { newConfig ->
                viewModel.onEvent(SettingsUiEvent.UpdateSpendingAlertConfig(newConfig))
                showSpendingThresholdDialog = false
            },
            onSendTestAlert = {
                viewModel.onEvent(SettingsUiEvent.SendTestSpendingAlert())
            }
        )
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Reset All App Data?", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "This will erase all transactions, bills, debts, and rules so the app can start completely fresh or re-test the first-load onboarding questionnaire.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "Tip: Choose \"Backup & Reset\" to save a JSON backup file first—data is only wiped after the backup finishes saving.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { keepMonitoredAppsOnReset = !keepMonitoredAppsOnReset }
                            .padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Checkbox(
                            checked = keepMonitoredAppsOnReset,
                            onCheckedChange = { keepMonitoredAppsOnReset = it }
                        )
                        Text(
                            text = "Keep monitored bank & SMS app filters",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showResetDialog = false
                        viewModel.onEvent(
                            SettingsUiEvent.ExportFullBackup { file ->
                                pendingResetBackupFile = file
                                backupAndResetSaveLauncher.launch(file.name.ifBlank { "financehome_backup.json" })
                            }
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text("Backup & Reset")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = {
                            showResetDialog = false
                            viewModel.onEvent(
                                SettingsUiEvent.ResetAllData(keepMonitoredApps = keepMonitoredAppsOnReset) {
                                    Toast.makeText(context, "Data wiped. Starting fresh!", Toast.LENGTH_SHORT).show()
                                    onDataReset()
                                }
                            )
                        }
                    ) {
                        Text("Wipe Without Backup", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { showResetDialog = false }) {
                        Text("Cancel")
                    }
                }
            }
        )
    }

    if (showSandboxDialog) {
        var testText by remember { mutableStateOf("Notification from com.chase.sig.android: Your card was charged $42.50 at Trader Joe's") }
        AlertDialog(
            onDismissRequest = {
                showSandboxDialog = false
                viewModel.onEvent(SettingsUiEvent.ClearParserTestResult)
            },
            title = { Text("Notification Parser Sandbox", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Test rule matching and merchant extraction live without modifying your transactions or database.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SuggestionChip(
                            onClick = { testText = "Notification from com.chase.sig.android: Your card was charged $42.50 at Trader Joe's" },
                            label = { Text("Chase", style = MaterialTheme.typography.labelSmall) }
                        )
                        SuggestionChip(
                            onClick = { testText = "Capital One: Alert: \$18.25 spent at Starbucks on card 1234" },
                            label = { Text("CapOne", style = MaterialTheme.typography.labelSmall) }
                        )
                        SuggestionChip(
                            onClick = { testText = "Cash App: You sent $15.00 to Alex for Dinner" },
                            label = { Text("CashApp", style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                    OutlinedTextField(
                        value = testText,
                        onValueChange = { testText = it },
                        label = { Text("Notification Raw Text") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { viewModel.onEvent(SettingsUiEvent.TestParseNotification(testText)) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Run Test Parse")
                    }

                    if (parserTestResult != null) {
                        val res = parserTestResult
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Extracted Amount: ${res.amount?.let { "$$it" } ?: "None"}", fontWeight = FontWeight.Bold)
                                Text("Extracted Merchant: \"${res.merchant}\"", fontWeight = FontWeight.Bold)
                                Text("Matched Category: ${res.matchedCategory}")
                                Text("Classification: ${if (res.isDiscretionary) "Want (Discretionary)" else "Need"}")
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showSandboxDialog = false
                    viewModel.onEvent(SettingsUiEvent.ClearParserTestResult)
                }) {
                    Text("Close")
                }
            }
        )
    }
}

/**
 * Opens the Android share sheet so the user can save or send an exported `.csv` transactions file.
 * Uses `FileProvider` for secure file URI sharing, falling back to plain text if needed.
 */
fun shareCsvFile(context: android.content.Context, file: File) {
    try {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Export Transactions"))
    } catch (_: Exception) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_TEXT, file.readText())
        }
        context.startActivity(Intent.createChooser(intent, "Export Transactions"))
    }
}

/**
 * Opens the Android share sheet so the user can save or send a full `.json` app backup file.
 * Uses `FileProvider` for secure file URI sharing, falling back to plain text if needed.
 */
fun shareJsonFile(context: android.content.Context, file: File) {
    try {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Save or Share Full App Backup"))
    } catch (_: Exception) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_TEXT, file.readText())
        }
        context.startActivity(Intent.createChooser(intent, "Save or Share Full App Backup"))
    }
}
