/**
 * ============================================================================
 * FILE: SpendingAlertManager.kt
 * ============================================================================
 * WHAT THIS FILE IS IN EVERYDAY TERMS:
 * Think of this file as your real-time spending watchdog. Right after a debit
 * purchase is captured, it checks your current bank balance, subtracts upcoming
 * bills and debt payments for this paycheck, and calculates how much "Safe-to-Spend"
 * cushion you still have left until payday. Depending on your alert settings,
 * it posts a helpful Android notification — either a normal purchase update, a
 * low-cushion warning, or an urgent "STOP SPENDING" alert — complete with tap
 * buttons to scan a receipt or jump to Cash Flow.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Called by `FinanceNotificationListenerService` whenever a new DEBIT
 *   transaction is saved, and by Settings when you tap "Send Test Alert".
 * - Reads your alert toggles from `SpendingAlertRepository`.
 * - Reads bills, paycheck schedule, and live cash balance from `BillRepository`
 *   and `BillDao`, debts from `DebtDao`, transactions from `TransactionDao`,
 *   and wage/overtime info from `WageRepository`.
 * - Delegates all paycheck math to `WageCalculator` and `PaycheckCalculator`
 *   so the alert numbers match your Dashboard and Cash Flow tabs.
 *
 * WHAT IS SAFE FOR A BEGINNER TO EDIT VS. LEAVE ALONE:
 * - SAFE TO EDIT: Notification titles, body wording, emojis, and action button
 *   labels (`"📷 Add Receipt"`, `"📊 View Cash Flow"`), or the test sample
 *   numbers in `sendTestAlert`.
 * - LEAVE ALONE: The `@Singleton` / `@Inject` Hilt constructor, `PendingIntent`
 *   request codes and flags, `NotificationChannel` setup, and the fixed-
 *   obligation filtering logic in `computeCurrentSafeToSpendStatus`.
 * ============================================================================
 */
package com.example.financehome.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.financehome.MainActivity
import com.example.financehome.R
import com.example.financehome.data.local.BillDao
import com.example.financehome.data.local.DebtDao
import com.example.financehome.data.local.TransactionDao
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionType
import com.example.financehome.data.repository.BillRepository
import com.example.financehome.data.repository.SpendingAlertRepository
import com.example.financehome.data.repository.WageRepository
import com.example.financehome.domain.PaycheckCalculator
import com.example.financehome.domain.SafeToSpendAlertLevel
import com.example.financehome.domain.SafeToSpendStatus
import com.example.financehome.domain.WageCalculator
import com.example.financehome.domain.isInternalTransfer
import com.example.financehome.domain.isQualifiedSpending
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * Singleton manager (meaning only one shared copy exists across the entire app)
 * responsible for evaluating Safe-to-Spend status after expenses and posting
 * rich Android alerts.
 *
 * `@Inject constructor` tells Hilt to automatically supply all the repositories
 * and Room DAOs listed here whenever another class asks for `SpendingAlertManager`.
 */
@Singleton
class SpendingAlertManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val spendingAlertRepo: SpendingAlertRepository,
    private val billRepo: BillRepository,
    private val billDao: BillDao,
    private val debtDao: DebtDao,
    private val transactionDao: TransactionDao,
    private val wageRepo: WageRepository
) {
    /**
     * Constants for the Android notification channel and unique notification IDs.
     */
    companion object {
        const val CHANNEL_ID = "spending_alerts"
        const val NOTIFICATION_ID_BASE = 4000
    }

    // Grab Android's system NotificationManager service so we can post alerts
    private val notificationManager: NotificationManager? =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    // `init` runs once as soon as this manager is created, registering our channel on Android 8+
    init {
        createNotificationChannel()
    }

    /**
     * Registers a high-importance Android NotificationChannel ("Safe-to-Spend & Threshold Alerts").
     * Required on Android 8.0 (API O) and newer; without a channel, Android silently drops alerts.
     */
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Safe-to-Spend & Threshold Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Warns when your paycheck cushion is low or depleted, and tracks safe-to-spend balance"
                enableVibration(true)
            }
            notificationManager?.createNotificationChannel(channel)
        }
    }

    /**
     * Checks user-defined spending thresholds after a new expense transaction is recorded,
     * and posts an actionable alert notification if conditions are met.
     *
     * Marked `suspend` because reading bills, debts, and transactions from Room runs
     * asynchronously without blocking the main thread.
     */
    suspend fun checkAndPostAlert(transaction: Transaction) {
        // Only alert on money going out (DEBIT), never on deposits or refunds
        if (transaction.type != TransactionType.DEBIT) return

        // Read the user's alert preferences (master switch, deficit alert, per-purchase alert)
        val config = spendingAlertRepo.config.value
        if (!config.isAlertsEnabled) return

        // Calculate live Safe-to-Spend status for the current pay cycle
        val status = computeCurrentSafeToSpendStatus()

        val currencyFormat = NumberFormat.getCurrencyInstance(Locale.US)
        val amountStr = currencyFormat.format(transaction.amount)
        val remainingStr = currencyFormat.format(status.remainingSafeToSpend)
        val dailyStr = currencyFormat.format(status.dailyPaceRemaining)

        val title: String
        val body: String

        // Pick the highest-priority alert message that matches the user's current cushion
        when {
            // Case 1: Deficit / Overspend
            status.isDeficit && config.alertOnDeficit -> {
                val deficitStr = currencyFormat.format(-status.remainingSafeToSpend)
                title = "🚨 STOP SPENDING: Paycheck Cushion Depleted!"
                body = "Spent $amountStr at ${transaction.merchant}. You are $deficitStr over your safe-to-spend cushion!"
            }
            // Case 2: Low Cushion Threshold Reached
            status.isLowWarning -> {
                title = "⚠️ Low Safe-to-Spend: $remainingStr Remaining"
                body = "Spent $amountStr at ${transaction.merchant}. Only $remainingStr left for ${status.daysUntilPay} days until payday ($dailyStr/day pace)."
            }
            // Case 3: Every Purchase Balance Update
            config.notifyOnEveryPurchase -> {
                title = "Card Expense: $amountStr at ${transaction.merchant}"
                body = "$remainingStr Safe-to-Spend remaining ($dailyStr/day for ${status.daysUntilPay} days)"
            }
            else -> return
        }

        postSpendingNotification(
            // Derive a stable per-transaction notification ID so different purchases don't overwrite each other
            notificationId = NOTIFICATION_ID_BASE + abs(transaction.id.hashCode() % 1000),
            title = title,
            body = body,
            transactionId = transaction.id
        )
    }

    /**
     * Computes the real-time SafeToSpendStatus incorporating current pay cycle spending.
     *
     * Step-by-step math:
     * 1. Fetch latest saved bills, debts, occurrences, paycheck/wage settings, and cash balance.
     * 2. Estimate expected take-home pay using `WageCalculator` (if auto-sync is enabled).
     * 3. Subtract your emergency `lowCushionThreshold` from `currentBalance` to get usable `bufferCushion`.
     * 4. Run `PaycheckCalculator.calculateBreakdown(...)` to reserve money for upcoming bills/debts.
     * 5. Filter all transactions down to the active pay cycle `[startMs, endMs)`, remove fixed
     *    obligations (bills/debts/rent), and compute `spentThisCycle = max(0, debits - credits)`.
     * 6. Feed `spentThisCycle` into `PaycheckCalculator.calculateSafeToSpendStatus(...)`.
     */
    suspend fun computeCurrentSafeToSpendStatus(currentDate: LocalDate = LocalDate.now()): SafeToSpendStatus {
        val paycheckConfig = billRepo.paycheckConfig.value
        val alertConfig = spendingAlertRepo.config.value
        // `.first()` grabs the current snapshot from Room's live Flow without listening forever
        val bills = billDao.getAllBills().first()
        val debts = debtDao.getAllDebts().first()
        val occurrences = billRepo.allOccurrences.first()
        val wageConfig = wageRepo.wageConfig.value

        val wageEstimate = WageCalculator.calculateEstimate(wageConfig, paycheckConfig.frequency)
        val baselineWageEstimate = WageCalculator.calculateBaselineEstimate(wageConfig, paycheckConfig.frequency)

        val currentTakeHome = if (wageConfig.autoSyncPaycheckPlanner) {
            wageEstimate.effectiveTakeHomePay
        } else {
            paycheckConfig.typicalTakeHomePay
        }
        val baselineTakeHome = if (wageConfig.autoSyncPaycheckPlanner) {
            baselineWageEstimate.effectiveTakeHomePay
        } else {
            paycheckConfig.typicalTakeHomePay
        }

        val currentBalance = billRepo.currentCashBalance.value
        // Only money above the user's protected low-cushion threshold counts as spendable cash buffer
        val bufferCushion = (currentBalance - alertConfig.lowCushionThreshold).coerceAtLeast(0.0)
        val breakdown = PaycheckCalculator.calculateBreakdown(
            bills = bills,
            debts = debts,
            config = paycheckConfig,
            currentDate = currentDate,
            currentTakeHomePay = currentTakeHome,
            baselineTakeHomePay = baselineTakeHome,
            isCurrentPeriodOvertime = wageEstimate.overtimeHours > 0.0,
            currentPeriodOvertimeHours = wageEstimate.overtimeHours,
            availableCashBuffer = bufferCushion,
            occurrences = occurrences,
            wageEstimate = if (wageConfig.autoSyncPaycheckPlanner) wageEstimate else null
        )

        val anchorPayDate = LocalDate.ofEpochDay(paycheckConfig.anchorPayDateEpochDay)
        val activeCycle = PaycheckCalculator.getActivePayCycle(
            anchorPayDate = anchorPayDate,
            frequency = paycheckConfig.frequency,
            currentDate = currentDate
        )

        // Convert pay-cycle start/end dates into millisecond timestamps to filter transactions
        val startMs = activeCycle.startDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val endMs = activeCycle.endDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

        val allTxs = transactionDao.getAllTransactions().first()
        val paidOccurrenceTxIds = occurrences.mapNotNull { it.matchedTransactionId }.toSet()

        // Strictly bounded to the active pay cycle window [startMs, endMs)
        val cycleTxs = allTxs.filter { it.timestampMillis in startMs until endMs }

        // Cleanly filter out fixed obligations (bills, rent, debts, non-discretionary)
        val discretionaryTxs = cycleTxs.filter { tx ->
            !PaycheckCalculator.isFixedObligationTransaction(
                transaction = tx,
                bills = bills,
                debts = debts,
                paidOccurrenceTxIds = paidOccurrenceTxIds
            )
        }

        // Net qualified discretionary debits against non-transfer discretionary credits/refunds
        val debits = discretionaryTxs.filter { it.isQualifiedSpending() }.sumOf { it.amount }
        val credits = discretionaryTxs.filter { it.type == TransactionType.CREDIT && !it.isInternalTransfer() }.sumOf { it.amount }
        val spentThisCycle = maxOf(0.0, debits - credits)

        return PaycheckCalculator.calculateSafeToSpendStatus(
            breakdown = breakdown,
            config = paycheckConfig,
            spentThisCycle = spentThisCycle,
            alertConfig = alertConfig,
            currentDate = currentDate,
            cycleStartDate = activeCycle.startDate,
            nextPayDate = activeCycle.endDate,
            currentCashBalance = currentBalance,
            availableBufferCushion = bufferCushion
        )
    }

    /**
     * Posts a notification with deep links to Cash Flow and Receipt Capture.
     * Uses `PendingIntent`s (delayed action tickets handed to Android) so tapping the
     * notification body or its action buttons opens the exact right screen inside MainActivity.
     */
    private fun postSpendingNotification(
        notificationId: Int,
        title: String,
        body: String,
        transactionId: String? = null
    ) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            Log.w("SpendingAlertManager", "Cannot post notification: App notifications are disabled in Android Settings!")
            return
        }

        // Main tap intent -> opens Cash Flow tab
        val mainIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_INITIAL_TAB, "CASH_FLOW")
            if (transactionId != null) {
                putExtra(MainActivity.EXTRA_TRANSACTION_ID, transactionId)
            }
        }
        val mainPendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            mainIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // BigTextStyle lets the alert expand cleanly so long dollar messages aren't cut off with "..."
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(mainPendingIntent)

        // Action 1: Add Receipt (if transaction exists) — uses unique requestCode `notificationId + 1`
        if (transactionId != null) {
            val receiptIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_TRANSACTION_ID, transactionId)
                putExtra(MainActivity.EXTRA_OPEN_RECEIPT_CAPTURE, true)
            }
            val receiptPendingIntent = PendingIntent.getActivity(
                context,
                notificationId + 1,
                receiptIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                android.R.drawable.ic_menu_camera,
                "📷 Add Receipt",
                receiptPendingIntent
            )
        }

        // Action 2: View Cash Flow — uses unique requestCode `notificationId + 2`
        val cashFlowIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_INITIAL_TAB, "CASH_FLOW")
        }
        val cashFlowPendingIntent = PendingIntent.getActivity(
            context,
            notificationId + 2,
            cashFlowIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        builder.addAction(
            android.R.drawable.ic_dialog_info,
            "📊 View Cash Flow",
            cashFlowPendingIntent
        )

        notificationManager?.notify(notificationId, builder.build())
    }

    /**
     * Sends a test alert for instant user verification in Settings so you can preview
     * how Deficit, Low Warning, or Healthy alerts look without waiting for a card swipe.
     */
    fun sendTestAlert(level: SafeToSpendAlertLevel = SafeToSpendAlertLevel.LOW_WARNING) {
        val currencyFormat = NumberFormat.getCurrencyInstance(Locale.US)
        val title: String
        val body: String

        when (level) {
            SafeToSpendAlertLevel.DEFICIT_STOP -> {
                title = "🚨 STOP SPENDING: Paycheck Cushion Depleted!"
                body = "Spent $48.50 at Target. You are ${currencyFormat.format(23.50)} over your safe-to-spend cushion for this paycheck!"
            }
            SafeToSpendAlertLevel.LOW_WARNING -> {
                val threshold = spendingAlertRepo.config.value.lowCushionThreshold
                title = "⚠️ Low Safe-to-Spend: ${currencyFormat.format(threshold * 0.65)} Remaining"
                body = "Spent $24.00 at Grocery Mart. Only ${currencyFormat.format(threshold * 0.65)} left for 5 days until payday (${currencyFormat.format(13.00)}/day pace)."
            }
            SafeToSpendAlertLevel.HEALTHY -> {
                title = "Card Expense: $32.50 at Shell Oil"
                body = "${currencyFormat.format(485.00)} Safe-to-Spend remaining (${currencyFormat.format(48.50)}/day for 10 days)"
            }
        }

        postSpendingNotification(
            notificationId = NOTIFICATION_ID_BASE + 999,
            title = title,
            body = body
        )
    }
}
