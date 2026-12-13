/**
 * WHAT THIS FILE IS:
 * The "menu of states and user actions" (UI Contract) for the Settings screen.
 * `SettingsUiState` holds every toggle, permission check, backup progress flag, update status,
 * and log list shown on Settings; `SettingsUiEvent` lists every action the user can trigger.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - `SettingsViewModel` builds and emits `SettingsUiState` and processes every `SettingsUiEvent`
 *   inside `onEvent(...)`.
 * - `SettingsScreen.kt` (along with `MonitoredAppsDialog` and `SpendingThresholdDialog`) reads
 *   `SettingsUiState` and sends events back to `SettingsViewModel`.
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to tweak: default empty values if adding a new optional field alongside ViewModel updates.
 * - Leave alone: existing property/event names and types unless you update both `SettingsViewModel`
 *   and `SettingsScreen` at the same time.
 */
package com.example.financehome.ui.settings

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import com.example.financehome.data.model.DownloadState
import com.example.financehome.data.model.UpdateCheckResult
import com.example.financehome.data.repository.NotificationFilterConfig
import com.example.financehome.data.repository.NotificationLogItem
import com.example.financehome.domain.SafeToSpendAlertLevel
import com.example.financehome.domain.SpendingAlertConfig
import java.io.File

/**
 * Immutable snapshot of all settings, permissions, backup/restore progress, update status,
 * and developer diagnostics currently displayed on `SettingsScreen`.
 */
@Immutable
data class SettingsUiState(
    /** Whether background cloud mirroring to Firebase Firestore is turned on. */
    val isCloudSyncEnabled: Boolean = false,
    /** Whether Android's "Notification Access" permission is granted so FinanceHome can read bank alerts. */
    val hasNotificationPermission: Boolean = false,
    /** Whether Android 13+ POST_NOTIFICATIONS permission is granted so FinanceHome can show push alerts. */
    val isPostNotificationsGranted: Boolean = false,
    /** Whether `FinanceNotificationListenerService` is actively bound/connected by Android right now. */
    val isListenerConnected: Boolean = false,
    /** Status text after exporting transactions as a CSV file. */
    val exportState: String? = null,
    /** Recent notification capture/parse logs displayed inside Developer & Diagnostics. */
    val notificationLogs: List<NotificationLogItem> = emptyList(),
    /** Saved list of monitored bank app packages, SMS enable switch, and allowed SMS keywords. */
    val notificationFilterConfig: NotificationFilterConfig = NotificationFilterConfig(
        monitoredPackages = emptySet(),
        isSmsEnabled = false,
        smsKeywords = emptySet(),
        requireDollarSignForSms = true
    ),
    /** Saved Safe-to-Spend alert toggles and low-cushion dollar threshold. */
    val spendingAlertConfig: SpendingAlertConfig = SpendingAlertConfig(),
    /** Feedback banner shown after running one of the notification simulators. */
    val simulationFeedback: String? = null,
    /** Status message after a JSON backup, restore, or full data wipe. */
    val backupState: String? = null,
    /** `true` while building and writing the full JSON backup file. */
    val isBackingUp: Boolean = false,
    /** `true` while reading and restoring a JSON backup file into Room. */
    val isRestoring: Boolean = false,
    /** `true` while wiping all app data in the Danger Zone. */
    val isResetting: Boolean = false,
    /** Latest output from the live Notification Parser Sandbox tester, or `null` if cleared. */
    val parserTestResult: ParserTestResult? = null,
    /** Current GitHub/manifest app update check status (Idle, Checking, UpdateAvailable, UpToDate, Error). */
    val updateCheckResult: UpdateCheckResult = UpdateCheckResult.Idle,
    /** Current APK download progress when installing an in-app update. */
    val downloadState: DownloadState = DownloadState.Idle,
    /** GitHub `owner/repo` or custom JSON URL where FinanceHome checks for app updates. */
    val updateRepo: String = "",
    /** Whether the app silently checks for updates on launch/resume. */
    val isAutoCheckUpdatesEnabled: Boolean = true,
    /** Controls visibility of the `UpdateDialog` popup. */
    val showUpdateDialog: Boolean = false
)

/**
 * Every button tap, toggle change, or system action that `SettingsScreen` can send to `SettingsViewModel`.
 */
sealed interface SettingsUiEvent {
    /** Loads saved preferences and refreshes notification permissions (called on screen resume). */
    data class LoadSettings(val context: Context) : SettingsUiEvent
    /** Re-checks Android notification listener & post-notifications permissions. */
    data class CheckNotificationPermission(val context: Context) : SettingsUiEvent
    /** Asks Android to rebind/wake up `FinanceNotificationListenerService`. */
    data class RebindListenerService(val context: Context) : SettingsUiEvent
    /** Turns Firebase cloud sync on/off and schedules `DailySyncWorker` when enabled. */
    data class SetCloudSyncEnabled(val context: Context, val enabled: Boolean) : SettingsUiEvent
    /** Writes all transactions to a CSV file in cache and passes the `File` to `onExportReady` to share. */
    data class ExportTransactionsAsCsv(val context: Context, val onExportReady: (File) -> Unit) : SettingsUiEvent
    /** Exports the entire database & preferences into a JSON backup file via `DataBackupManager`. */
    data class ExportFullBackup(val onBackupReady: (File) -> Unit) : SettingsUiEvent
    /** Reads a user-picked JSON backup file and restores all data via `DataBackupManager`. */
    data class RestoreBackupFromUri(val context: Context, val uri: Uri, val onComplete: (String) -> Unit) : SettingsUiEvent
    /** Wipes local Room tables and preferences (optionally preserving monitored bank apps). */
    data class ResetAllData(val keepMonitoredApps: Boolean = false, val onComplete: () -> Unit) : SettingsUiEvent
    /** Runs `NotificationParser` + `AutoCategorizer` on sample text without saving to the database. */
    data class TestParseNotification(val rawText: String, val title: String? = null, val packageName: String? = null) : SettingsUiEvent
    /** Clears the sandbox parser test output card. */
    data object ClearParserTestResult : SettingsUiEvent
    /** Saves updated Safe-to-Spend spending alert thresholds. */
    data class UpdateSpendingAlertConfig(val config: SpendingAlertConfig) : SettingsUiEvent
    /** Fires a sample push notification so the user can test alert delivery. */
    data class SendTestSpendingAlert(val level: SafeToSpendAlertLevel = SafeToSpendAlertLevel.LOW_WARNING) : SettingsUiEvent
    /** Enables or disables notification monitoring for a single app package ID. */
    data class ToggleMonitoredPackage(val packageName: String) : SettingsUiEvent
    /** Explicitly sets monitoring on or off for a package ID (used when adding a custom package). */
    data class SetPackageMonitored(val packageName: String, val enabled: Boolean) : SettingsUiEvent
    /** Enables or disables SMS bank alert parsing. */
    data class SetSmsEnabled(val enabled: Boolean) : SettingsUiEvent
    /** Toggles requiring a `$` sign in SMS alerts. */
    data class SetRequireDollarSignForSms(val enabled: Boolean) : SettingsUiEvent
    /** Adds a bank keyword to the SMS filter list. */
    data class AddSmsKeyword(val keyword: String) : SettingsUiEvent
    /** Removes a bank keyword from the SMS filter list. */
    data class RemoveSmsKeyword(val keyword: String) : SettingsUiEvent
    /** Restores default SMS bank keywords. */
    data object ResetSmsKeywords : SettingsUiEvent
    /** Simulates an incoming Cash App notification to test end-to-end capture. */
    data class SimulateCashApp(val context: Context) : SettingsUiEvent
    /** Simulates an incoming Ally Bank notification to test end-to-end capture. */
    data class SimulateAllyBank(val context: Context) : SettingsUiEvent
    /** Simulates an incoming Chase SMS notification to test end-to-end capture. */
    data class SimulateBankSms(val context: Context) : SettingsUiEvent
    /** Simulates a custom user-entered bank notification text. */
    data class SimulateCustom(val context: Context, val text: String) : SettingsUiEvent
    /** Queries `AppUpdateRepository` (GitHub releases / manifest) for a newer APK version. */
    data object CheckForUpdates : SettingsUiEvent
    /** Opens the update install popup dialog. */
    data object OpenUpdateDialog : SettingsUiEvent
    /** Starts downloading the new APK from `downloadUrl` and tracks progress in `downloadState`. */
    data class StartDownload(val downloadUrl: String) : SettingsUiEvent
    /** Cancels an active APK download and clears any partial installer file. */
    data object CancelUpdateDownload : SettingsUiEvent
    /** Closes the update install popup dialog. */
    data object DismissUpdateDialog : SettingsUiEvent
    /** Saves a new GitHub `owner/repo` or custom update manifest URL. */
    data class SetUpdateRepo(val repo: String) : SettingsUiEvent
    /** Enables or disables automatic update checks on app launch/resume. */
    data class SetAutoCheckUpdates(val enabled: Boolean) : SettingsUiEvent
}
