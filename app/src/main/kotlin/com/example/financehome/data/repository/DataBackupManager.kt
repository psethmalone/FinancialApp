package com.example.financehome.data.repository

import android.content.Context
import com.example.financehome.data.local.AppDatabase
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.CategoryRule
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.MerchantBillRuleEntity
import com.example.financehome.data.model.PortfolioHolding
import com.example.financehome.data.model.RefundableExpenseEntity
import com.example.financehome.data.model.TimePunchEntity
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TravelInfoRecordEntity
import com.example.financehome.data.model.TravelWeekEntity
import com.example.financehome.domain.PaycheckConfig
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
    val timePunches: List<TimePunchEntity> = emptyList()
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

        val paycheck = billRepo.paycheckConfig.value
        val cashBalance = billRepo.currentCashBalance.value
        val wage = wageRepo.wageConfig.value
        val alertConfig = spendingAlertRepo.config.value
        val filterConfig = notificationFilterRepo.config.value
        val travelPayConfig = travelRepo.travelPayConfig.value

        val onboardingPrefs = context.getSharedPreferences("finance_onboarding_prefs", Context.MODE_PRIVATE)
        val hasCompletedOnboarding = onboardingPrefs.getBoolean("has_completed_onboarding", true)

        AppBackupData(
            version = 1,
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
            timePunches = timePunches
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

            // Wipe existing database tables
            db.clearAllTables()

            // Restore database entities
            if (backup.transactions.isNotEmpty()) {
                val sanitizedTxs = backup.transactions.map { tx ->
                    val status: String? = tx.reimbursementStatus
                    if (status == null) {
                        tx.copy(reimbursementStatus = if (tx.isReimbursable) "PENDING" else "NONE")
                    } else {
                        tx
                    }
                }
                db.transactionDao().insertTransactions(sanitizedTxs)
            }
            if (backup.bills.isNotEmpty()) {
                db.billDao().insertBills(backup.bills)
            }
            if (backup.debts.isNotEmpty()) {
                db.debtDao().insertDebts(backup.debts)
            }
            if (backup.categoryRules.isNotEmpty()) {
                db.categoryRuleDao().insertRules(backup.categoryRules)
            }
            if (backup.merchantBillRules.isNotEmpty()) {
                backup.merchantBillRules.forEach { db.merchantBillRuleDao().upsertRule(it) }
            }
            if (backup.portfolioHoldings.isNotEmpty()) {
                db.portfolioDao().insertHoldings(backup.portfolioHoldings)
            }
            if (backup.travelWeeks.isNotEmpty()) {
                db.travelDao().insertTravelWeeks(backup.travelWeeks)
            }
            if (backup.refundableExpenses.isNotEmpty()) {
                db.travelDao().insertRefundableExpenses(backup.refundableExpenses)
            }
            if (backup.travelInfoRecords.isNotEmpty()) {
                db.travelDao().insertTravelInfoRecords(backup.travelInfoRecords)
            }
            val restoredPunches: List<TimePunchEntity>? = backup.timePunches
            if (!restoredPunches.isNullOrEmpty()) {
                db.wageDao().insertTimePunches(restoredPunches)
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

            if (backup.monitoredPackages.isNotEmpty() || backup.smsKeywords.isNotEmpty()) {
                notificationFilterRepo.saveFullConfig(
                    NotificationFilterConfig(
                        monitoredPackages = backup.monitoredPackages,
                        isSmsEnabled = backup.isSmsEnabled,
                        smsKeywords = backup.smsKeywords,
                        requireDollarSignForSms = true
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
        // Clear Room DB
        db.clearAllTables()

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
