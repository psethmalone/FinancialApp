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

@Immutable
data class SettingsUiState(
    val isCloudSyncEnabled: Boolean = false,
    val hasNotificationPermission: Boolean = false,
    val isPostNotificationsGranted: Boolean = false,
    val isListenerConnected: Boolean = false,
    val exportState: String? = null,
    val notificationLogs: List<NotificationLogItem> = emptyList(),
    val notificationFilterConfig: NotificationFilterConfig = NotificationFilterConfig(
        monitoredPackages = emptySet(),
        isSmsEnabled = false,
        smsKeywords = emptySet(),
        requireDollarSignForSms = true
    ),
    val spendingAlertConfig: SpendingAlertConfig = SpendingAlertConfig(),
    val simulationFeedback: String? = null,
    val backupState: String? = null,
    val isBackingUp: Boolean = false,
    val isRestoring: Boolean = false,
    val isResetting: Boolean = false,
    val parserTestResult: ParserTestResult? = null,
    val updateCheckResult: UpdateCheckResult = UpdateCheckResult.Idle,
    val downloadState: DownloadState = DownloadState.Idle,
    val updateRepo: String = "",
    val isAutoCheckUpdatesEnabled: Boolean = true,
    val showUpdateDialog: Boolean = false
)

sealed interface SettingsUiEvent {
    data class LoadSettings(val context: Context) : SettingsUiEvent
    data class CheckNotificationPermission(val context: Context) : SettingsUiEvent
    data class RebindListenerService(val context: Context) : SettingsUiEvent
    data class SetCloudSyncEnabled(val context: Context, val enabled: Boolean) : SettingsUiEvent
    data class ExportTransactionsAsCsv(val context: Context, val onExportReady: (File) -> Unit) : SettingsUiEvent
    data class ExportFullBackup(val onBackupReady: (File) -> Unit) : SettingsUiEvent
    data class RestoreBackupFromUri(val context: Context, val uri: Uri, val onComplete: (String) -> Unit) : SettingsUiEvent
    data class ResetAllData(val keepMonitoredApps: Boolean = false, val onComplete: () -> Unit) : SettingsUiEvent
    data class TestParseNotification(val rawText: String, val title: String? = null, val packageName: String? = null) : SettingsUiEvent
    data object ClearParserTestResult : SettingsUiEvent
    data class UpdateSpendingAlertConfig(val config: SpendingAlertConfig) : SettingsUiEvent
    data class SendTestSpendingAlert(val level: SafeToSpendAlertLevel = SafeToSpendAlertLevel.LOW_WARNING) : SettingsUiEvent
    data class ToggleMonitoredPackage(val packageName: String) : SettingsUiEvent
    data class SetPackageMonitored(val packageName: String, val enabled: Boolean) : SettingsUiEvent
    data class SetSmsEnabled(val enabled: Boolean) : SettingsUiEvent
    data class SetRequireDollarSignForSms(val enabled: Boolean) : SettingsUiEvent
    data class AddSmsKeyword(val keyword: String) : SettingsUiEvent
    data class RemoveSmsKeyword(val keyword: String) : SettingsUiEvent
    data object ResetSmsKeywords : SettingsUiEvent
    data class SimulateCashApp(val context: Context) : SettingsUiEvent
    data class SimulateAllyBank(val context: Context) : SettingsUiEvent
    data class SimulateBankSms(val context: Context) : SettingsUiEvent
    data class SimulateCustom(val context: Context, val text: String) : SettingsUiEvent
    data object CheckForUpdates : SettingsUiEvent
    data object OpenUpdateDialog : SettingsUiEvent
    data class StartDownload(val downloadUrl: String) : SettingsUiEvent
    data object DismissUpdateDialog : SettingsUiEvent
    data class SetUpdateRepo(val repo: String) : SettingsUiEvent
    data class SetAutoCheckUpdates(val enabled: Boolean) : SettingsUiEvent
}
