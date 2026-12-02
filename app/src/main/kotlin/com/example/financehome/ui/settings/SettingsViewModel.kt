package com.example.financehome.ui.settings

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.financehome.BuildConfig
import com.example.financehome.data.model.DownloadState
import com.example.financehome.data.model.UpdateCheckResult
import com.example.financehome.data.repository.AppUpdateRepository
import com.example.financehome.data.repository.DataBackupManager
import com.example.financehome.data.repository.NotificationFilterRepository
import com.example.financehome.data.repository.NotificationLogRepository
import com.example.financehome.data.repository.SpendingAlertRepository
import com.example.financehome.data.repository.TransactionRepository
import com.example.financehome.domain.AutoCategorizer
import com.example.financehome.service.FinanceNotificationListenerService
import com.example.financehome.service.NotificationParser
import com.example.financehome.service.SpendingAlertManager
import com.example.financehome.sync.DailySyncWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

data class ParserTestResult(
    val amount: Double?,
    val merchant: String,
    val matchedCategory: String,
    val isDiscretionary: Boolean,
    val rawText: String
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val transactionRepo: TransactionRepository,
    private val appUpdateRepo: AppUpdateRepository,
    private val notificationLogRepo: NotificationLogRepository,
    private val notificationFilterRepo: NotificationFilterRepository,
    private val spendingAlertRepo: SpendingAlertRepository,
    private val spendingAlertManager: SpendingAlertManager,
    private val backupManager: DataBackupManager
) : ViewModel() {

    private val isCloudSyncEnabled = MutableStateFlow(false)
    private val hasNotificationPermission = MutableStateFlow(false)
    private val isPostNotificationsGranted = MutableStateFlow(false)
    private val exportState = MutableStateFlow<String?>(null)
    private val simulationFeedback = MutableStateFlow<String?>(null)
    private val backupState = MutableStateFlow<String?>(null)
    private val isBackingUp = MutableStateFlow(false)
    private val isRestoring = MutableStateFlow(false)
    private val isResetting = MutableStateFlow(false)
    private val parserTestResult = MutableStateFlow<ParserTestResult?>(null)
    private val updateCheckResult = MutableStateFlow<UpdateCheckResult>(UpdateCheckResult.Idle)
    private val downloadState = MutableStateFlow<DownloadState>(DownloadState.Idle)
    private val updateRepo = MutableStateFlow(appUpdateRepo.getUpdateRepo())
    private val isAutoCheckUpdatesEnabled = MutableStateFlow(appUpdateRepo.isAutoCheckEnabled())
    private val showUpdateDialog = MutableStateFlow(false)

    private val permissionsAndSyncFlow = combine(
        isCloudSyncEnabled,
        hasNotificationPermission,
        isPostNotificationsGranted,
        FinanceNotificationListenerService.isConnected
    ) { cloud, listenerPerm, postPerm, listenerConnected ->
        arrayOf(cloud, listenerPerm, postPerm, listenerConnected)
    }

    private val statusFeedbackFlow = combine(
        exportState,
        simulationFeedback,
        backupState,
        isBackingUp,
        isRestoring,
        isResetting,
        parserTestResult
    ) { args ->
        args
    }

    private val updateFlow = combine(
        updateCheckResult,
        downloadState,
        updateRepo,
        isAutoCheckUpdatesEnabled,
        showUpdateDialog
    ) { result, dl, repo, autoCheck, showDlg ->
        UpdateSnapshot(result, dl, repo, autoCheck, showDlg)
    }

    val uiState: StateFlow<SettingsUiState> =
        combine(
            permissionsAndSyncFlow,
            statusFeedbackFlow,
            updateFlow,
            notificationLogRepo.logs,
            notificationFilterRepo.config,
            spendingAlertRepo.config
        ) { args ->
            @Suppress("UNCHECKED_CAST")
            val perms = args[0] as Array<Any?>
            @Suppress("UNCHECKED_CAST")
            val fb = args[1] as Array<Any?>
            val upd = args[2] as UpdateSnapshot
            @Suppress("UNCHECKED_CAST")
            val logs = args[3] as List<com.example.financehome.data.repository.NotificationLogItem>
            val filterCfg = args[4] as com.example.financehome.data.repository.NotificationFilterConfig
            val alertCfg = args[5] as com.example.financehome.domain.SpendingAlertConfig

            SettingsUiState(
                isCloudSyncEnabled = perms[0] as Boolean,
                hasNotificationPermission = perms[1] as Boolean,
                isPostNotificationsGranted = perms[2] as Boolean,
                isListenerConnected = perms[3] as Boolean,
                exportState = fb[0] as String?,
                simulationFeedback = fb[1] as String?,
                backupState = fb[2] as String?,
                isBackingUp = fb[3] as Boolean,
                isRestoring = fb[4] as Boolean,
                isResetting = fb[5] as Boolean,
                parserTestResult = fb[6] as ParserTestResult?,
                updateCheckResult = upd.updateCheckResult,
                downloadState = upd.downloadState,
                updateRepo = upd.updateRepo,
                isAutoCheckUpdatesEnabled = upd.isAutoCheckUpdatesEnabled,
                showUpdateDialog = upd.showUpdateDialog,
                notificationLogs = logs,
                notificationFilterConfig = filterCfg,
                spendingAlertConfig = alertCfg
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = SettingsUiState(
                updateRepo = appUpdateRepo.getUpdateRepo(),
                isAutoCheckUpdatesEnabled = appUpdateRepo.isAutoCheckEnabled()
            )
        )

    fun onEvent(event: SettingsUiEvent) {
        when (event) {
            is SettingsUiEvent.LoadSettings -> {
                val prefs = event.context.getSharedPreferences("financehome_prefs", Context.MODE_PRIVATE)
                isCloudSyncEnabled.value = prefs.getBoolean("cloud_sync_enabled", false)
                checkNotificationPermissionInternal(event.context)
            }
            is SettingsUiEvent.CheckNotificationPermission -> checkNotificationPermissionInternal(event.context)
            is SettingsUiEvent.RebindListenerService -> {
                FinanceNotificationListenerService.rebindService(event.context)
                checkNotificationPermissionInternal(event.context)
            }
            is SettingsUiEvent.SetCloudSyncEnabled -> {
                isCloudSyncEnabled.value = event.enabled
                event.context.getSharedPreferences("financehome_prefs", Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean("cloud_sync_enabled", event.enabled)
                    .apply()
                if (event.enabled) DailySyncWorker.schedule(event.context)
            }
            is SettingsUiEvent.ExportTransactionsAsCsv -> exportTransactionsAsCsvInternal(event.context, event.onExportReady)
            is SettingsUiEvent.ExportFullBackup -> exportFullBackupInternal(event.onBackupReady)
            is SettingsUiEvent.RestoreBackupFromUri -> restoreBackupFromUriInternal(event.context, event.uri, event.onComplete)
            is SettingsUiEvent.ResetAllData -> resetAllDataInternal(event.keepMonitoredApps, event.onComplete)
            is SettingsUiEvent.TestParseNotification -> viewModelScope.launch {
                val parser = NotificationParser()
                val amount = parser.extractProbableAmount(event.rawText)
                val merchant = parser.extractProbableMerchant(event.rawText, event.title, event.packageName)
                val rules = transactionRepo.getAllRules().first()
                val result = AutoCategorizer.categorize(merchant, rules)
                parserTestResult.value = ParserTestResult(
                    amount = amount,
                    merchant = merchant,
                    matchedCategory = result.category,
                    isDiscretionary = result.isDiscretionary,
                    rawText = event.rawText
                )
            }
            SettingsUiEvent.ClearParserTestResult -> parserTestResult.value = null
            is SettingsUiEvent.UpdateSpendingAlertConfig -> spendingAlertRepo.updateConfig(event.config)
            is SettingsUiEvent.SendTestSpendingAlert -> spendingAlertManager.sendTestAlert(event.level)
            is SettingsUiEvent.ToggleMonitoredPackage -> notificationFilterRepo.togglePackageMonitored(event.packageName)
            is SettingsUiEvent.SetPackageMonitored -> notificationFilterRepo.setPackageMonitored(event.packageName, event.enabled)
            is SettingsUiEvent.SetSmsEnabled -> notificationFilterRepo.setSmsEnabled(event.enabled)
            is SettingsUiEvent.SetRequireDollarSignForSms -> notificationFilterRepo.setRequireDollarSignForSms(event.enabled)
            is SettingsUiEvent.AddSmsKeyword -> notificationFilterRepo.addSmsKeyword(event.keyword)
            is SettingsUiEvent.RemoveSmsKeyword -> notificationFilterRepo.removeSmsKeyword(event.keyword)
            SettingsUiEvent.ResetSmsKeywords -> notificationFilterRepo.resetKeywordsToDefault()
            is SettingsUiEvent.SimulateCashApp -> viewModelScope.launch {
                val res = notificationLogRepo.simulateNotification(
                    event.context,
                    NotificationParser.PACKAGE_CASH_APP,
                    "Cash App",
                    "You paid $12.50 to McDonald's"
                )
                simulationFeedback.value = if (res != null) "✓ Simulated Cash App: \$12.50 to McDonald's captured!" else "Simulation failed"
            }
            is SettingsUiEvent.SimulateAllyBank -> viewModelScope.launch {
                val res = notificationLogRepo.simulateNotification(
                    event.context,
                    NotificationParser.PACKAGE_ALLY_BANK,
                    "Ally Bank Debit Card",
                    "A $45.00 transaction was made using your Ally Bank Debit Card at WALMART"
                )
                simulationFeedback.value = if (res != null) "✓ Simulated Ally Bank: \$45.00 at WALMART captured!" else "Simulation failed"
            }
            is SettingsUiEvent.SimulateBankSms -> viewModelScope.launch {
                val res = notificationLogRepo.simulateNotification(
                    event.context,
                    "com.google.android.apps.messaging",
                    "Chase",
                    "Chase: You made a $24.50 purchase at SHELL OIL on Nov 24 using card 1234."
                )
                simulationFeedback.value = if (res != null) "✓ Simulated Bank SMS: ${res.merchant} \$${res.amount} captured!" else "Simulation failed"
            }
            is SettingsUiEvent.SimulateCustom -> viewModelScope.launch {
                val res = notificationLogRepo.simulateNotification(
                    event.context,
                    "com.generic.bank",
                    "Bank Alert",
                    event.text
                )
                simulationFeedback.value = if (res != null) "✓ Captured: ${res.merchant} \$${res.amount}!" else "❌ Could not parse transaction from this text"
            }
            SettingsUiEvent.CheckForUpdates -> checkForUpdatesInternal()
            SettingsUiEvent.OpenUpdateDialog -> showUpdateDialog.value = true
            is SettingsUiEvent.StartDownload -> viewModelScope.launch {
                appUpdateRepo.downloadApk(event.downloadUrl).collect { state -> downloadState.value = state }
            }
            SettingsUiEvent.DismissUpdateDialog -> showUpdateDialog.value = false
            is SettingsUiEvent.SetUpdateRepo -> {
                appUpdateRepo.setUpdateRepo(event.repo)
                updateRepo.value = appUpdateRepo.getUpdateRepo()
            }
            is SettingsUiEvent.SetAutoCheckUpdates -> {
                appUpdateRepo.setAutoCheckEnabled(event.enabled)
                isAutoCheckUpdatesEnabled.value = event.enabled
            }
        }
    }

    private fun checkNotificationPermissionInternal(context: Context) {
        val enabledPackages = NotificationManagerCompat.getEnabledListenerPackages(context)
        hasNotificationPermission.value = enabledPackages.contains(context.packageName)
        isPostNotificationsGranted.value = NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun exportFullBackupInternal(onBackupReady: (File) -> Unit) {
        viewModelScope.launch {
            isBackingUp.value = true
            try {
                val file = backupManager.exportBackupToFile()
                backupState.value = "Backup created: ${file.name}"
                onBackupReady(file)
            } catch (e: Exception) {
                backupState.value = "Backup failed: ${e.message}"
            } finally {
                isBackingUp.value = false
            }
        }
    }

    private fun restoreBackupFromUriInternal(context: Context, uri: android.net.Uri, onComplete: (String) -> Unit) {
        viewModelScope.launch {
            isRestoring.value = true
            try {
                val json = context.contentResolver.openInputStream(uri)?.use { stream ->
                    stream.bufferedReader().use { it.readText() }
                } ?: throw IllegalArgumentException("Could not read file from selected URI")
                backupManager.restoreFromJson(json)
                    .onSuccess { summary ->
                        backupState.value = summary
                        onComplete(summary)
                    }
                    .onFailure { err ->
                        backupState.value = "Restore failed: ${err.message}"
                        onComplete("Restore failed: ${err.message}")
                    }
            } catch (e: Exception) {
                backupState.value = "Restore error: ${e.message}"
                onComplete("Restore error: ${e.message}")
            } finally {
                isRestoring.value = false
            }
        }
    }

    private fun resetAllDataInternal(keepMonitoredApps: Boolean, onComplete: () -> Unit) {
        viewModelScope.launch {
            isResetting.value = true
            try {
                backupManager.resetAllData(keepMonitoredApps = keepMonitoredApps)
                backupState.value = "All data reset successfully."
                onComplete()
            } catch (e: Exception) {
                backupState.value = "Reset failed: ${e.message}"
            } finally {
                isResetting.value = false
            }
        }
    }

    private fun checkForUpdatesInternal() {
        viewModelScope.launch {
            updateCheckResult.value = UpdateCheckResult.Checking
            val result = appUpdateRepo.checkForUpdate()
            result.onSuccess { info ->
                if (info != null && info.isNewer) {
                    val cached = appUpdateRepo.getCachedApk(info.versionName)
                    downloadState.value = if (cached != null) DownloadState.Success(cached) else DownloadState.Idle
                    updateCheckResult.value = UpdateCheckResult.UpdateAvailable(info)
                    showUpdateDialog.value = true
                } else if (info != null) {
                    updateCheckResult.value = UpdateCheckResult.UpToDate(info.versionName)
                } else {
                    updateCheckResult.value = UpdateCheckResult.UpToDate(BuildConfig.VERSION_NAME)
                }
            }.onFailure { error ->
                updateCheckResult.value = UpdateCheckResult.Error(error.localizedMessage ?: "Check failed")
            }
        }
    }

    private fun exportTransactionsAsCsvInternal(context: Context, onExportReady: (File) -> Unit) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                try {
                    val transactions = transactionRepo.getAllTransactions().first()
                    val dateStr = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                    val file = File(context.cacheDir, "financehome_transactions_$dateStr.csv")
                    FileOutputStream(file).use { out ->
                        val writer = out.bufferedWriter()
                        writer.write("id,date,merchant,category,type,amount,isDiscretionary,source,notes\n")
                        val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                        transactions.forEach { t ->
                            val date = dateFormat.format(Date(t.timestampMillis))
                            val cleanMerchant = t.merchant.replace("\"", "\"\"")
                            val cleanNotes = (t.notes ?: "").replace("\"", "\"\"")
                            writer.write("\"${t.id}\",\"$date\",\"$cleanMerchant\",\"${t.category}\",\"${t.type}\",${t.amount},${t.isDiscretionary},\"${t.source}\",\"$cleanNotes\"\n")
                        }
                        writer.flush()
                    }
                    withContext(Dispatchers.Main) {
                        exportState.value = "Exported ${transactions.size} transactions"
                        onExportReady(file)
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        exportState.value = "Export failed: ${e.message}"
                    }
                }
            }
        }
    }

    private data class UpdateSnapshot(
        val updateCheckResult: UpdateCheckResult,
        val downloadState: DownloadState,
        val updateRepo: String,
        val isAutoCheckUpdatesEnabled: Boolean,
        val showUpdateDialog: Boolean
    )
}
