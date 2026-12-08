package com.example.financehome.data.repository

import android.content.Context
import android.util.Base64
import androidx.room.withTransaction
import com.example.financehome.data.local.AppDatabase
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.BillOccurrenceEntity
import com.example.financehome.data.model.CategoryRule
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.MerchantBillRuleEntity
import com.example.financehome.data.model.PayPeriodWageEntity
import com.example.financehome.data.model.PortfolioHolding
import com.example.financehome.data.model.PortfolioTrade
import com.example.financehome.data.model.ReceiptItem
import com.example.financehome.data.model.RefundableExpenseEntity
import com.example.financehome.data.model.TimePunchEntity
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TravelInfoRecordEntity
import com.example.financehome.data.model.TravelWeekEntity
import com.example.financehome.data.model.UnrecognizedNotification
import com.example.financehome.domain.PaycheckConfig
import com.example.financehome.domain.PayoffStrategy
import com.example.financehome.domain.SpendingAlertConfig
import com.example.financehome.domain.TravelPayConfig
import com.example.financehome.domain.WageConfig
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class AppBackupData(
    val version: Int = 1,
    val timestampMillis: Long = System.currentTimeMillis(),
    val transactions: List<Transaction> = emptyList(),
    val bills: List<Bill> = emptyList(),
    val debts: List<Debt> = emptyList(),
    val categoryRules: List<CategoryRule> = emptyList(),
    val merchantBillRules: List<MerchantBillRuleEntity> = emptyList(),
    val portfolioHoldings: List<PortfolioHolding> = emptyList(),
    val paycheckConfig: PaycheckConfig? = null,
    val currentCashBalance: Double = 0.0,
    val wageConfig: WageConfig? = null,
    val spendingAlertConfig: SpendingAlertConfig? = null,
    val monitoredPackages: Set<String> = emptySet(),
    val smsKeywords: Set<String> = emptySet(),
    val isSmsEnabled: Boolean = true,
    val hasCompletedOnboarding: Boolean = true,
    val activeHomeModules: List<String> = emptyList(),
    val travelPayConfig: TravelPayConfig? = null,
    val travelWeeks: List<TravelWeekEntity> = emptyList(),
    val refundableExpenses: List<RefundableExpenseEntity> = emptyList(),
    val travelInfoRecords: List<TravelInfoRecordEntity> = emptyList(),
    val timePunches: List<TimePunchEntity> = emptyList(),
    val receiptItems: List<ReceiptItem> = emptyList(),
    val billOccurrences: List<BillOccurrenceEntity> = emptyList(),
    val portfolioTrades: List<PortfolioTrade> = emptyList(),
    val payPeriodWages: List<PayPeriodWageEntity> = emptyList(),
    val unrecognizedNotifications: List<UnrecognizedNotification> = emptyList(),
    val payoffStrategy: String? = null,
    val extraPayoffBudget: Double? = null,
    val emergencyFundGoal: Double? = null,
    val requireDollarSignForSms: Boolean = true,
    val receiptFilesBase64: Map<String, String> = emptyMap()
)

@Singleton
class DataBackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: AppDatabase,
    private val billRepo: BillRepository,
    private val wageRepo: WageRepository,
    private val spendingAlertRepo: SpendingAlertRepository,
    private val notificationFilterRepo: NotificationFilterRepository,
    private val homeModulesRepo: HomeModulesRepository,
    private val travelRepo: TravelRepository
) {
    private val gson: Gson = GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create()

    suspend fun createBackup(): AppBackupData = withContext(Dispatchers.IO) {
        val txs = db.transactionDao().getAllTransactions().first()
        val bills = db.billDao().getAllBills().first()
        val debts = db.debtDao().getAllDebts().first()
        val rules = db.categoryRuleDao().getAllRules().first()
        val merchantRules = db.merchantBillRuleDao().getAllRulesList()
        val holdings = db.portfolioDao().getAllHoldings().first()
        val travelWeeks = db.travelDao().getAllTravelWeeksList()
        val refundableExpenses = db.travelDao().getAllRefundableExpensesList()
        val travelInfoRecords = db.travelDao().getAllTravelInfoRecordsList()
        val timePunches = db.wageDao().getAllTimePunchesList()
        val receiptItems = db.receiptDao().getAllReceiptItemsList()
        val billOccurrences = db.billOccurrenceDao().getAllOccurrencesList()
        val portfolioTrades = db.portfolioDao().getAllTrades().first()
        val payPeriodWages = db.wageDao().getAllWagePeriodsList()
        val unrecognizedNotifications = db.unrecognizedNotificationDao().getAllList()

        val receiptsDir = File(context.filesDir, "receipts")
        val encodedReceiptFiles = if (receiptsDir.exists() && receiptsDir.isDirectory) {
            receiptsDir.listFiles()
                ?.filter { it.isFile && it.length() in 1L..1_500_000L }
                ?.associate { file ->
                    file.name to Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
                }
                .orEmpty()
        } else {
            emptyMap()
        }

        val paycheck = billRepo.paycheckConfig.value
        val cashBalance = billRepo.currentCashBalance.value
        val wage = wageRepo.wageConfig.value
        val alertConfig = spendingAlertRepo.config.value
        val filterConfig = notificationFilterRepo.config.value
        val travelPayConfig = travelRepo.travelPayConfig.value

        val onboardingPrefs = context.getSharedPreferences("finance_onboarding_prefs", Context.MODE_PRIVATE)
        val hasCompletedOnboarding = onboardingPrefs.getBoolean("has_completed_onboarding", true)

        AppBackupData(
            version = 2,
            timestampMillis = System.currentTimeMillis(),
            transactions = txs,
            bills = bills,
            debts = debts,
            categoryRules = rules,
            merchantBillRules = merchantRules,
            portfolioHoldings = holdings,
            paycheckConfig = paycheck,
            currentCashBalance = cashBalance,
            wageConfig = wage,
            spendingAlertConfig = alertConfig,
            monitoredPackages = filterConfig.monitoredPackages,
            smsKeywords = filterConfig.smsKeywords,
            isSmsEnabled = filterConfig.isSmsEnabled,
            hasCompletedOnboarding = hasCompletedOnboarding,
            activeHomeModules = homeModulesRepo.activeModules.value.map { it.name },
            travelPayConfig = travelPayConfig,
            travelWeeks = travelWeeks,
            refundableExpenses = refundableExpenses,
            travelInfoRecords = travelInfoRecords,
            timePunches = timePunches,
            receiptItems = receiptItems,
            billOccurrences = billOccurrences,
            portfolioTrades = portfolioTrades,
            payPeriodWages = payPeriodWages,
            unrecognizedNotifications = unrecognizedNotifications,
            payoffStrategy = billRepo.preferredPayoffStrategy.value.name,
            extraPayoffBudget = billRepo.extraPayoffBudget.value,
            emergencyFundGoal = billRepo.emergencyFundGoal.value,
            requireDollarSignForSms = filterConfig.requireDollarSignForSms,
            receiptFilesBase64 = encodedReceiptFiles
        )
    }

    suspend fun exportBackupJson(): String = withContext(Dispatchers.IO) {
        val data = createBackup()
        gson.toJson(data)
    }

    suspend fun exportBackupToFile(): File = withContext(Dispatchers.IO) {
        val json = exportBackupJson()
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "financehome_backup_$timeStamp.json"
        val backupDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "backups")
        if (!backupDir.exists()) backupDir.mkdirs()
        val file = File(backupDir, fileName)
        FileOutputStream(file).use { it.write(json.toByteArray()) }
        file
    }

    suspend fun restoreFromJson(jsonString: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val backup = gson.fromJson(jsonString, AppBackupData::class.java)
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid or empty backup JSON"))

            val receiptsDir = File(context.filesDir, "receipts")
            val restoredFilesMap: Map<String, String>? = backup.receiptFilesBase64
            if (!restoredFilesMap.isNullOrEmpty()) {
                if (!receiptsDir.exists()) receiptsDir.mkdirs()
                restoredFilesMap.forEach { (rawName, base64Data) ->
                    val safeName = File(rawName).name
                    if (safeName.isNotBlank()) {
                        runCatching {
                            val bytes = Base64.decode(base64Data, Base64.DEFAULT)
                            File(receiptsDir, safeName).writeBytes(bytes)
                        }
                    }
                }
            }

            fun remapReceiptUri(rawUri: String?): String? {
                if (rawUri.isNullOrBlank()) return rawUri
                val marker = "/receipts/"
                val idx = rawUri.indexOf(marker)
                if (idx >= 0) {
                    val fileName = rawUri.substring(idx + marker.length).substringBefore("?")
                    val restoredFile = File(receiptsDir, fileName)
                    if (restoredFile.exists()) return restoredFile.toURI().toString()
                }
                return rawUri
            }

            // Atomically replace database tables so a failed restore rolls back safely
            db.withTransaction {
                db.clearAllTables()

                val rawTxs: List<Transaction>? = backup.transactions
                if (!rawTxs.isNullOrEmpty()) {
                    val sanitizedTxs = rawTxs.map { tx ->
                        val status: String? = tx.reimbursementStatus
                        val remappedUri = remapReceiptUri(tx.receiptImageUri)
                        if (status == null) {
                            tx.copy(
                                reimbursementStatus = if (tx.isReimbursable) "PENDING" else "NONE",
                                receiptImageUri = remappedUri
                            )
                        } else {
                            tx.copy(receiptImageUri = remappedUri)
                        }
                    }
                    db.transactionDao().insertTransactions(sanitizedTxs)
                }
                val rawBills: List<Bill>? = backup.bills
                if (!rawBills.isNullOrEmpty()) {
                    db.billDao().insertBills(rawBills)
                }
                val rawDebts: List<Debt>? = backup.debts
                if (!rawDebts.isNullOrEmpty()) {
                    db.debtDao().insertDebts(rawDebts)
                }
                val rawRules: List<CategoryRule>? = backup.categoryRules
                if (!rawRules.isNullOrEmpty()) {
                    db.categoryRuleDao().insertRules(rawRules)
                }
                val rawMerchantRules: List<MerchantBillRuleEntity>? = backup.merchantBillRules
                if (!rawMerchantRules.isNullOrEmpty()) {
                    rawMerchantRules.forEach { db.merchantBillRuleDao().upsertRule(it) }
                }
                val rawHoldings: List<PortfolioHolding>? = backup.portfolioHoldings
                if (!rawHoldings.isNullOrEmpty()) {
                    db.portfolioDao().insertHoldings(rawHoldings)
                }
                val rawTrades: List<PortfolioTrade>? = backup.portfolioTrades
                if (!rawTrades.isNullOrEmpty()) {
                    db.portfolioDao().insertTrades(rawTrades)
                }
                val rawTravelWeeks: List<TravelWeekEntity>? = backup.travelWeeks
                if (!rawTravelWeeks.isNullOrEmpty()) {
                    db.travelDao().insertTravelWeeks(rawTravelWeeks)
                }
                val rawExpenses: List<RefundableExpenseEntity>? = backup.refundableExpenses
                if (!rawExpenses.isNullOrEmpty()) {
                    db.travelDao().insertRefundableExpenses(
                        rawExpenses.map { it.copy(receiptImageUri = remapReceiptUri(it.receiptImageUri)) }
                    )
                }
                val rawTravelInfo: List<TravelInfoRecordEntity>? = backup.travelInfoRecords
                if (!rawTravelInfo.isNullOrEmpty()) {
                    db.travelDao().insertTravelInfoRecords(rawTravelInfo)
                }
                val restoredPunches: List<TimePunchEntity>? = backup.timePunches
                if (!restoredPunches.isNullOrEmpty()) {
                    db.wageDao().insertTimePunches(restoredPunches)
                }
                val rawWagePeriods: List<PayPeriodWageEntity>? = backup.payPeriodWages
                if (!rawWagePeriods.isNullOrEmpty()) {
                    db.wageDao().insertWagePeriods(rawWagePeriods)
                }
                val rawReceiptItems: List<ReceiptItem>? = backup.receiptItems
                if (!rawReceiptItems.isNullOrEmpty()) {
                    db.receiptDao().insertReceiptItems(rawReceiptItems)
                }
                val rawBillOccurrences: List<BillOccurrenceEntity>? = backup.billOccurrences
                if (!rawBillOccurrences.isNullOrEmpty()) {
                    db.billOccurrenceDao().upsertOccurrences(rawBillOccurrences)
                }
                val rawUnrecNotifs: List<UnrecognizedNotification>? = backup.unrecognizedNotifications
                if (!rawUnrecNotifs.isNullOrEmpty()) {
                    db.unrecognizedNotificationDao().insertAll(rawUnrecNotifs)
                }
            }

            // Restore SharedPreferences & In-Memory Configs
            backup.paycheckConfig?.let { billRepo.updatePaycheckConfig(it) }
            billRepo.updateCurrentCashBalance(backup.currentCashBalance)
            backup.wageConfig?.let { w ->
                val multRaw = (w.holidayPayMultiplier as Double?) ?: 1.5
                val w1Hol = (w.week1HolidayHours as Double?) ?: 0.0
                val w2Hol = (w.week2HolidayHours as Double?) ?: 0.0
                val w1Bonus = (w.week1HolidayBonusAmount as Double?) ?: 0.0
                val w2Bonus = (w.week2HolidayBonusAmount as Double?) ?: 0.0
                wageRepo.updateWageConfig(
                    w.copy(
                        holidayPayMultiplier = if (multRaw <= 0.0 && w.holidayPayRate == null) 1.5 else multRaw,
                        week1HolidayHours = w1Hol,
                        week2HolidayHours = w2Hol,
                        week1HolidayBonusAmount = w1Bonus,
                        week2HolidayBonusAmount = w2Bonus
                    )
                )
            }
            backup.spendingAlertConfig?.let { spendingAlertRepo.updateConfig(it) }
            backup.travelPayConfig?.let { travelRepo.updateTravelPayConfig(it) }
            backup.payoffStrategy?.let { raw ->
                runCatching { PayoffStrategy.valueOf(raw) }.getOrNull()?.let { billRepo.updatePayoffStrategy(it) }
            }
            backup.extraPayoffBudget?.let { billRepo.updateExtraPayoffBudget(it) }
            backup.emergencyFundGoal?.let { billRepo.updateEmergencyFundGoal(it) }

            val restoredRequireDollar: Boolean = (backup.requireDollarSignForSms as Boolean?) ?: true
            if (backup.monitoredPackages.isNotEmpty() || backup.smsKeywords.isNotEmpty()) {
                notificationFilterRepo.saveFullConfig(
                    NotificationFilterConfig(
                        monitoredPackages = backup.monitoredPackages,
                        isSmsEnabled = backup.isSmsEnabled,
                        smsKeywords = backup.smsKeywords,
                        requireDollarSignForSms = restoredRequireDollar
                    )
                )
            }

            if (backup.activeHomeModules.isNotEmpty()) {
                homeModulesRepo.setModulesByNames(backup.activeHomeModules)
            }

            context.getSharedPreferences("finance_onboarding_prefs", Context.MODE_PRIVATE)
                .edit()
                .putBoolean("has_completed_onboarding", backup.hasCompletedOnboarding)
                .apply()

            val summary = "Restored ${backup.transactions.size} transactions, ${backup.bills.size} bills, ${backup.debts.size} debts, and settings."
            Result.success(summary)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun resetAllData(keepMonitoredApps: Boolean = false) = withContext(Dispatchers.IO) {
        // Clear Room DB & receipt image files
        db.clearAllTables()
        File(context.filesDir, "receipts").deleteRecursively()

        // Clear Preferences
        context.getSharedPreferences("finance_paycheck_prefs", Context.MODE_PRIVATE).edit().clear().apply()
        context.getSharedPreferences("finance_wage_prefs", Context.MODE_PRIVATE).edit().clear().apply()
        context.getSharedPreferences("finance_spending_alert_prefs", Context.MODE_PRIVATE).edit().clear().apply()
        context.getSharedPreferences("financehome_prefs", Context.MODE_PRIVATE).edit().clear().apply()
        context.getSharedPreferences("finance_onboarding_prefs", Context.MODE_PRIVATE).edit().clear().apply()
        travelRepo.resetPrefsToDefaults()

        if (!keepMonitoredApps) {
            context.getSharedPreferences("finance_notification_filter_prefs", Context.MODE_PRIVATE).edit().clear().apply()
            notificationFilterRepo.resetToDefaults()
        }

        // Reset in-memory stateflows to fresh defaults
        billRepo.updatePaycheckConfig(PaycheckConfig())
        billRepo.updateCurrentCashBalance(0.0)
        billRepo.updateEmergencyFundGoal(5000.0)
        billRepo.resetPayoffPrefsToDefaults()
        wageRepo.updateWageConfig(WageConfig())
        spendingAlertRepo.updateConfig(SpendingAlertConfig())
        homeModulesRepo.resetToDefaults()

        // Set onboarding completed to false so the onboarding flow shows
        context.getSharedPreferences("finance_onboarding_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("has_completed_onboarding", false)
            .apply()
    }

    fun hasCompletedOnboarding(): Boolean {
        val prefs = context.getSharedPreferences("finance_onboarding_prefs", Context.MODE_PRIVATE)
        if (!prefs.contains("has_completed_onboarding")) {
            // For existing installations that already have transactions or bills configured,
            // default to true so we don't unexpectedly block an existing user.
            // On a brand new install or after reset, it will be false.
            val paycheckPrefs = context.getSharedPreferences("finance_paycheck_prefs", Context.MODE_PRIVATE)
            val hasExistingData = paycheckPrefs.contains("pay_frequency")
            prefs.edit().putBoolean("has_completed_onboarding", hasExistingData).apply()
            return hasExistingData
        }
        return prefs.getBoolean("has_completed_onboarding", false)
    }

    fun setOnboardingCompleted(completed: Boolean = true) {
        context.getSharedPreferences("finance_onboarding_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("has_completed_onboarding", completed)
            .apply()
    }
}
