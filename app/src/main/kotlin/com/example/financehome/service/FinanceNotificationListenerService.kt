/**
 * ============================================================================
 * FILE: FinanceNotificationListenerService.kt
 * ============================================================================
 * WHAT THIS FILE IS IN EVERYDAY TERMS:
 * Think of this file as a silent background "ear" for your phone. Once you turn
 * on Notification Access in Android Settings, Android automatically wakes this
 * service up whenever a notification arrives on your lock screen or status bar.
 * It checks whether that notification came from a bank, card, Cash App,
 * brokerage, or bank SMS alert, turns it into a saved transaction or stock
 * trade, and warns you if you are running low on your safe-to-spend cushion.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - NotificationFilterRepository: Checks which apps and SMS alerts you chose
 *   to monitor in Settings.
 * - NotificationParser: Uses text pattern matching (regex) to pull out the
 *   dollar amount, store name, or stock trade details.
 * - AppDatabase (Room) & AutoCategorizer: Saves new transactions to your phone's
 *   local database and guesses a spending category (like Groceries or Fuel).
 * - BillRepository & DebtRepository: Checks if a charge paid one of your
 *   recurring bills or debts so it gets marked paid automatically.
 * - UnrecognizedNotificationRepository & NotificationLogRepository: Keeps a
 *   diagnostic log so you can inspect skipped or unrecognized bank alerts.
 * - WidgetUpdateHelper: Tells your home-screen widgets to redraw with fresh
 *   balances right after a purchase is saved.
 * - SpendingAlertManager: Calculates your remaining Safe-to-Spend balance and
 *   posts a push alert if your paycheck cushion is low or depleted.
 *
 * WHAT IS SAFE FOR A BEGINNER TO EDIT VS. LEAVE ALONE:
 * - SAFE TO EDIT: The 30-second duplicate window (`deduplicationWindowMs`),
 *   the 10-day bill/debt matching window (`10L` / `<= 10`), the fallback
 *   financial app keywords (`"bank"`, `"chase"`, etc.), and the wording of the
 *   receipt reminder notification in `showReceiptPromptNotification`.
 * - LEAVE ALONE: The `NotificationListenerService` class setup, Hilt
 *   `@EntryPoint` wiring, `FLAG_GROUP_SUMMARY` filter, `PendingIntent` flags,
 *   and `goAsync`/background coroutine setup — changing those can cause Android
 *   to stop delivering notifications or crash in the background.
 * ============================================================================
 */
package com.example.financehome.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.financehome.MainActivity
import com.example.financehome.R
import com.example.financehome.data.local.AppDatabase
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionSource
import com.example.financehome.data.model.TransactionType
import com.example.financehome.data.repository.NotificationFilterRepository
import com.example.financehome.data.repository.NotificationLogRepository
import com.example.financehome.data.repository.ObligationTransactionSyncHelper
import com.example.financehome.data.repository.PaydayDepositSyncHelper
import com.example.financehome.domain.AutoCategorizer
import com.example.financehome.domain.isPayrollOrIncomeDeposit
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.abs

import android.content.ComponentName
import android.content.pm.PackageManager
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Android's built-in NotificationListenerService subclass that stays connected
 * in the background and receives every posted status-bar notification.
 */
class FinanceNotificationListenerService : NotificationListenerService() {

    /**
     * Hilt "EntryPoint" bridge used by background services.
     * Because Android (not our app's UI) creates this service, normal constructor
     * injection doesn't run here — this interface lets the service ask Hilt for
     * our repositories and alert manager safely.
     */
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface ServiceEntryPoint {
        fun logRepository(): NotificationLogRepository
        fun portfolioRepository(): com.example.financehome.data.repository.PortfolioRepository
        fun filterRepository(): com.example.financehome.data.repository.NotificationFilterRepository
        fun spendingAlertManager(): SpendingAlertManager
        fun unrecognizedNotificationRepository(): com.example.financehome.data.repository.UnrecognizedNotificationRepository
        fun billRepository(): com.example.financehome.data.repository.BillRepository
        fun debtRepository(): com.example.financehome.data.repository.DebtRepository
    }

    // SupervisorJob ensures one failed notification save doesn't crash future notifications
    private val serviceJob = SupervisorJob()
    // Dispatchers.IO runs database and repository work on a background I/O thread so the UI stays smooth
    private val serviceScope = CoroutineScope(Dispatchers.IO + serviceJob)
    // Pure-Kotlin text parser that extracts amounts, merchants, and trades from notification text
    private val parser = NotificationParser()
    // Wait window (30,000 ms = 30 seconds) used to ignore duplicate alerts for the same charge
    private val deduplicationWindowMs = 30_000L   // 30 seconds

    /** Structured holder for text extracted from standard and MessagingStyle notifications. */
    data class ExtractedNotificationFields(
        val title: String?,
        val text: String?,
        val bigText: String?,
        val subText: String?
    )

    /**
     * Shared constants and connection state visible to the rest of the app
     * (for example, Settings watches `isConnected` to show whether Android is listening).
     */
    companion object {
        private const val TAG = "FinanceNotification"
        private val SMS_USD_AMOUNT_REGEX = Regex("""\bUSD\s*[\d,]+""", RegexOption.IGNORE_CASE)

        // MutableStateFlow holds a live boolean that pushes updates whenever the service connects/disconnects
        private val _isConnected = MutableStateFlow(false)
        // Read-only StateFlow exposed to screens so they can observe connection status safely
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        /**
         * Reads title, body, MessagingStyle message bundles (`EXTRA_MESSAGES`), and InboxStyle
         * lines (`EXTRA_TEXT_LINES`) so modern Google/Samsung SMS & RCS notifications are captured
         * even when the primary `EXTRA_TEXT` field is collapsed or blank.
         */
        @Suppress("DEPRECATION")
        fun extractNotificationFields(extras: Bundle): ExtractedNotificationFields {
            val rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            val conversationTitle = extras.getCharSequence("android.conversationTitle")?.toString()
            val title = rawTitle?.takeIf { it.isNotBlank() } ?: conversationTitle

            val rawText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            val rawBigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()

            val msgBundles = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            val latestMessagePair = msgBundles
                ?.mapNotNull { it as? Bundle }
                ?.lastOrNull { bundle ->
                    !bundle.getCharSequence("text")?.toString().isNullOrBlank()
                }
            val latestMessageText = latestMessagePair?.getCharSequence("text")?.toString()
            val latestMessageSender = latestMessagePair?.getCharSequence("sender")?.toString()

            val inboxLatestLine = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                ?.lastOrNull { !it.isNullOrBlank() }
                ?.toString()

            val effectiveText = when {
                !latestMessageText.isNullOrBlank() -> latestMessageText
                !rawText.isNullOrBlank() -> rawText
                !inboxLatestLine.isNullOrBlank() -> inboxLatestLine
                else -> null
            }
            val effectiveBigText = when {
                !latestMessageText.isNullOrBlank() && !rawBigText.isNullOrBlank() && rawBigText != latestMessageText -> rawBigText
                else -> rawBigText
            }
            val effectiveTitle = title?.takeIf { it.isNotBlank() } ?: latestMessageSender?.takeIf { it.isNotBlank() }

            return ExtractedNotificationFields(
                title = effectiveTitle,
                text = effectiveText,
                bigText = effectiveBigText,
                subText = subText
            )
        }

        /**
         * Requests a listener rebind only when OS listener permission is granted and the
         * service is not already actively connected, avoiding disruptive PackageManager toggles.
         * Callers (like MainActivity or Settings) use this to nudge Android to reconnect
         * if the OS temporarily unbound the listener in the background.
         */
        fun rebindService(context: Context) {
            // Skip if we are already actively connected
            if (_isConnected.value) return
            // Check Android's list of apps granted Notification Access permission
            val enabledPackages = NotificationManagerCompat.getEnabledListenerPackages(context)
            if (!enabledPackages.contains(context.packageName)) return
            val componentName = ComponentName(context, FinanceNotificationListenerService::class.java)
            // On Android 7.0+ (API N), ask the OS cleanly to rebind this service
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                try {
                    requestRebind(componentName)
                    Log.i(TAG, "Requested NotificationListenerService rebind")
                    return
                } catch (e: Exception) {
                    Log.w(TAG, "requestRebind failed, falling back to component toggle", e)
                }
            }
            // Fallback for older Android versions: briefly disable then re-enable the service component
            try {
                val pm = context.packageManager
                pm.setComponentEnabledSetting(
                    componentName,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
                pm.setComponentEnabledSetting(
                    componentName,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to toggle listener component", e)
            }
        }
    }

    /**
     * Called automatically by Android when the OS successfully binds to this listener.
     * Updates live `isConnected` state and records a CONNECTED event in diagnostics.
     */
    override fun onListenerConnected() {
        super.onListenerConnected()
        _isConnected.value = true
        Log.i(TAG, "Notification listener connected successfully!")
        getEntryPoint()?.logRepository()?.logEvent(
            packageName = "system",
            summaryText = "Notification Listener Connected",
            status = "CONNECTED",
            isSuccess = true
        )
        // Inspect notifications currently sitting in the tray in case an SMS/bank alert arrived while disconnected.
        serviceScope.launch {
            val active = runCatching { activeNotifications }.getOrNull().orEmpty()
            active.forEach { sbn ->
                runCatching { processStatusBarNotification(sbn, isCatchUp = true) }
            }
        }
    }

    /**
     * Called automatically by Android if the OS disconnects this listener (e.g., low memory
     * or system restart). Marks `isConnected` false, logs the event, and asks Android to rebind.
     */
    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        _isConnected.value = false
        Log.w(TAG, "Notification listener disconnected! Attempting rebind...")
        getEntryPoint()?.logRepository()?.logEvent(
            packageName = "system",
            summaryText = "Notification Listener Disconnected",
            status = "DISCONNECTED",
            isSuccess = false
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                requestRebind(ComponentName(this, FinanceNotificationListenerService::class.java))
            } catch (e: Exception) {
                Log.e(TAG, "requestRebind failed", e)
            }
        }
    }

    /**
     * Helper that fetches our Hilt ServiceEntryPoint from the Application context.
     * Returns null instead of crashing if the app isn't fully initialized yet.
     */
    private fun getEntryPoint(): ServiceEntryPoint? {
        return try {
            EntryPointAccessors.fromApplication(
                applicationContext,
                ServiceEntryPoint::class.java
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get ServiceEntryPoint", e)
            null
        }
    }

    /**
     * Called when Android shuts down this service. Cancels any pending background jobs
     * so we don't leak memory or keep running work after shutdown.
     */
    override fun onDestroy() {
        super.onDestroy()
        _isConnected.value = false
        serviceScope.cancel()
    }

    /**
     * Called by Android every time ANY app posts a new notification to the status bar.
     *
     * @param sbn StatusBarNotification wrapper containing the sender app's package name
     *            (like "com.chase.sig.android") and the notification text fields.
     *
     * Step-by-step flow:
     * 0. Ignore Android "group summary" headers (folder headers for bundled alerts).
     * 1. Check NotificationFilterRepository so we only inspect apps/SMS you opted into.
     * 2. Ask NotificationParser if it's a brokerage trade (like Fidelity Buy/Sell).
     * 3. Otherwise ask NotificationParser for a bank/card transaction; if unrecognized
     *    but looks financial, queue it for review in the Unrecognized Inbox.
     * 4. Hand recognized transactions off to `persistIfNotDuplicate` on a background thread.
     */
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        processStatusBarNotification(sbn, isCatchUp = false)
    }

    private fun processStatusBarNotification(sbn: StatusBarNotification, isCatchUp: Boolean) {
        val notification = sbn.notification ?: return
        // Android posts a "group summary" wrapper when an app bundles 2+ alerts (e.g. "2 new messages").
        // Ignoring FLAG_GROUP_SUMMARY stops us from parsing a vague header or double-counting.
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val packageName = sbn.packageName ?: return
        val extras = notification.extras ?: return

        val fields = extractNotificationFields(extras)
        val title = fields.title
        val text = fields.text
        val bigText = fields.bigText
        val subText = fields.subText

        val entryPoint = getEntryPoint()
        val logRepo = entryPoint?.logRepository()
        val filterRepo = entryPoint?.filterRepository()

        // 0. Filter check: Ensure the app is in user's monitored list
        if (filterRepo != null) {
            val config = filterRepo.config.value
            val isSms = filterRepo.isSmsApp(packageName)
            val isMonitored = filterRepo.isPackageMonitored(packageName)

            if (!isMonitored) {
                // If it contains financial signs, log why it was skipped so user has visibility in diagnostics!
                val sampleText = listOfNotNull(title, text, bigText).joinToString(" ")
                if (sampleText.contains("$") ||
                    SMS_USD_AMOUNT_REGEX.containsMatchIn(sampleText) ||
                    packageName.contains("bank", ignoreCase = true) ||
                    packageName.contains("pay", ignoreCase = true) ||
                    packageName.contains("card", ignoreCase = true) ||
                    packageName.contains("credit", ignoreCase = true) ||
                    packageName.contains("citi", ignoreCase = true) ||
                    packageName.contains("capitalone", ignoreCase = true)
                ) {
                    logRepo?.logEvent(
                        packageName = packageName,
                        summaryText = sampleText.take(120),
                        status = "Skipped: App not monitored (Enable in Settings)",
                        isSuccess = false
                    )
                }
                return
            }

            // If it's an SMS/text messaging app, apply smart bank text filtering
            // so personal texts from friends ("I owe you $10") are ignored unless they contain bank keywords.
            if (isSms) {
                val combinedText = listOfNotNull(title, text, bigText, subText).joinToString(" ")
                val hasCurrencyMarker = combinedText.contains("$") || SMS_USD_AMOUNT_REGEX.containsMatchIn(combinedText)

                if (!config.isSmsEnabled) {
                    if (hasCurrencyMarker) {
                        logRepo?.logEvent(packageName, combinedText.take(120), "Skipped SMS: SMS scanning disabled in Settings", false)
                    }
                    return
                }

                if (config.requireDollarSignForSms && !hasCurrencyMarker) {
                    return
                }

                // Match against saved keywords plus built-in defaults so upgraded users aren't missing deposit/acct triggers.
                val effectiveKeywords = config.smsKeywords + NotificationFilterRepository.DEFAULT_SMS_KEYWORDS
                val hasBankKeyword = effectiveKeywords.any { keyword ->
                    combinedText.contains(keyword, ignoreCase = true)
                }

                if (!hasBankKeyword) {
                    if (hasCurrencyMarker) {
                        logRepo?.logEvent(packageName, combinedText.take(120), "Skipped SMS: No matching bank keyword", false)
                    }
                    return
                }
            }
        }

        // 1. Check for Fidelity / Brokerage trade execution alerts first
        val brokerageTrade = parser.parseBrokerageTrade(packageName, title, text, bigText, subText)
        if (brokerageTrade != null) {
            logRepo?.logEvent(
                packageName = packageName,
                summaryText = "Trade: ${brokerageTrade.action} ${brokerageTrade.shares} ${brokerageTrade.ticker} @ $${brokerageTrade.pricePerShare}",
                status = "Parsed Fidelity/Brokerage Trade",
                isSuccess = true
            )
            // Launch background coroutine to save the stock/ETF trade into PortfolioRepository
            serviceScope.launch {
                try {
                    val entry = EntryPointAccessors.fromApplication(
                        applicationContext,
                        ServiceEntryPoint::class.java
                    )
                    entry.portfolioRepository().recordBrokerageNotificationTrade(brokerageTrade)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to persist brokerage trade", e)
                }
            }
            return
        }

        // 2. Standard banking transaction parsing
        val parsed = parser.parse(packageName, title, text, bigText, subText)
        val combinedSummary = listOfNotNull(title, text, bigText).filter { it.isNotBlank() }.joinToString(" - ")

        if (parsed == null) {
            // Even if no regex pattern matched, check if this looks like a money app or contains "$"
            val isFinancialApp = packageName.contains("cash", ignoreCase = true) ||
                packageName.contains("ally", ignoreCase = true) ||
                packageName.contains("bank", ignoreCase = true) ||
                packageName.contains("pay", ignoreCase = true) ||
                packageName.contains("chase", ignoreCase = true) ||
                packageName.contains("fidelity", ignoreCase = true) ||
                packageName.contains("capitalone", ignoreCase = true) ||
                packageName.contains("citi", ignoreCase = true) ||
                packageName.contains("wells", ignoreCase = true) ||
                combinedSummary.contains("$") ||
                SMS_USD_AMOUNT_REGEX.containsMatchIn(combinedSummary)

            if (isFinancialApp && !isCatchUp) {
                logRepo?.logEvent(
                    packageName = packageName,
                    summaryText = combinedSummary.take(120),
                    status = "Unrecognized Notification Queued",
                    isSuccess = false
                )
                // Save to UnrecognizedNotificationRepository so you can review and teach the app later
                serviceScope.launch {
                    try {
                        val entry = getEntryPoint()
                        entry?.unrecognizedNotificationRepository()?.saveUnrecognized(
                            com.example.financehome.data.model.UnrecognizedNotification(
                                packageName = packageName,
                                title = title,
                                text = text,
                                bigText = bigText,
                                rawText = combinedSummary.ifBlank { "Notification from $packageName" }
                            )
                        )
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to save unrecognized notification", e)
                    }
                }
            }
            return
        }

        // Hand off the parsed transaction to our background coroutine to check duplicates & save
        val dupWindow = if (isCatchUp) 24L * 60L * 60L * 1000L else deduplicationWindowMs
        serviceScope.launch {
            persistIfNotDuplicate(parsed, packageName, logRepo, dupWindow)
        }
    }

    /**
     * Saves a parsed bank/card transaction to the local Room database if the exact same
     * amount + merchant hasn't already been saved within [dupWindowMs].
     */
    private suspend fun persistIfNotDuplicate(
        parsed: ParsedTransaction,
        packageName: String,
        logRepo: NotificationLogRepository?,
        dupWindowMs: Long = deduplicationWindowMs
    ) {
        val db = AppDatabase.getDatabase(applicationContext)
        val transactionDao = db.transactionDao()
        val ruleDao = db.categoryRuleDao()

        val nowMs = System.currentTimeMillis()
        val windowStart = nowMs - dupWindowMs

        // Query Room database to see if this same amount + merchant arrived in the last 30s
        val isDuplicate = transactionDao.existsRecentTransaction(
            amount = parsed.amount,
            merchant = parsed.merchant,
            windowStart = windowStart
        )

        if (isDuplicate) {
            logRepo?.logEvent(
                packageName = packageName,
                summaryText = "${parsed.merchant}: \$${parsed.amount}",
                status = "Skipped (duplicate within 30s)",
                isSuccess = false
            )
            return
        }

        // Auto-categorize based on user rules and built-in dictionary
        val userRules = ruleDao.getAllRulesList()
        val match = AutoCategorizer.categorize(parsed.merchant, userRules)

        val txId = UUID.randomUUID().toString()
        val txDate = LocalDate.now()
        val entryPoint = getEntryPoint()
        val billRepo = entryPoint?.billRepository()
        val debtRepo = entryPoint?.debtRepository()

        var matchedBillId: String? = null
        var matchedDebtId: String? = null
        var isDiscretionary = match.isDiscretionary

        // Check if this merchant has a saved Merchant-to-Bill or Merchant-to-Debt rule
        val matchedRule = if (billRepo != null) {
            billRepo.findMatchingRule(parsed.merchant)
        } else {
            // Fallback: look up rules directly from Room DAO if Hilt repository isn't ready
            val normalizedMerchant = com.example.financehome.domain.MerchantNormalizer.normalize(parsed.merchant)
            val rules = db.merchantBillRuleDao().getAllRulesList()
            rules.firstOrNull { it.normalizedMerchant == normalizedMerchant }
                ?: rules.firstOrNull { normalizedMerchant.contains(it.normalizedMerchant) || it.normalizedMerchant.contains(normalizedMerchant) }
        }

        if (matchedRule != null) {
            if (!matchedRule.isDebt) {
                // Rule points to a recurring Bill: try to settle its nearest due occurrence
                val settledPair = billRepo?.matchAndSettleOccurrence(
                    merchant = parsed.merchant,
                    txAmount = parsed.amount,
                    txDate = txDate,
                    txId = txId
                )
                if (settledPair != null) {
                    matchedBillId = settledPair.first.id
                    isDiscretionary = false
                } else if (billRepo == null) {
                    // Direct DAO fallback if repository is unavailable: settle bill within +-10 days
                    val bill = db.billDao().getBillById(matchedRule.billId)
                    val nearestDueDate = bill?.findNearestDueDate(txDate, maxWindowDays = 10L)
                    if (bill != null && nearestDueDate != null) {
                        val existingOcc = db.billOccurrenceDao().getOccurrence(bill.id, nearestDueDate.toEpochDay())
                        if (existingOcc == null || !existingOcc.isPaid) {
                            db.billOccurrenceDao().upsertOccurrence(
                                com.example.financehome.data.model.BillOccurrenceEntity(
                                    billId = bill.id,
                                    dueDateEpochDay = nearestDueDate.toEpochDay(),
                                    isPaid = true,
                                    paidDateEpochDay = txDate.toEpochDay(),
                                    matchedTransactionId = txId,
                                    amount = parsed.amount
                                )
                            )
                            val nextDue = bill.advanceDueDate(nearestDueDate)
                            val isCurrentMo = nearestDueDate.year == txDate.year && nearestDueDate.monthValue == txDate.monthValue
                            db.billDao().updateSettlement(
                                id = bill.id,
                                nextDueDateEpochDay = nextDue.toEpochDay(),
                                lastSettledDateEpochDay = nearestDueDate.toEpochDay(),
                                isPaid = isCurrentMo,
                                timestamp = nowMs
                            )
                            matchedBillId = bill.id
                            isDiscretionary = false
                        }
                    }
                }
            } else {
                // Rule points to a Debt (like a credit card or loan payment): reduce its balance and settle target cycle
                val debt = debtRepo?.getDebtById(matchedRule.billId) ?: db.debtDao().getDebtById(matchedRule.billId)
                if (debt != null) {
                    val targetDue = ObligationTransactionSyncHelper.resolveDebtTargetDueDate(debt, txDate, txDate)
                    if (debtRepo != null) {
                        debtRepo.payDebt(debt.id, parsed.amount, targetDate = targetDue, currentDate = txDate)
                    } else {
                        // Direct DAO fallback mirroring DebtRepository.payDebt
                        val newBalance = maxOf(0.0, debt.currentBalance - parsed.amount)
                        val existingLastSettled = debt.lastSettledDateEpochDay?.let { LocalDate.ofEpochDay(it) }
                        val updatedLastSettled = if (existingLastSettled != null && existingLastSettled.isAfter(targetDue)) {
                            existingLastSettled
                        } else {
                            targetDue
                        }
                        val currentNextDue = debt.getEffectiveNextDueDate(txDate)
                        val advancedFromSettled = debt.advanceDueDate(updatedLastSettled)
                        val updatedNextDue = if (debt.nextDueDateEpochDay <= 0L) {
                            advancedFromSettled
                        } else {
                            maxOf(currentNextDue, advancedFromSettled)
                        }
                        val safeDay = debt.dueDayOfMonth.coerceIn(1, 31)
                        val thisMonthDue = txDate.withDayOfMonth(minOf(safeDay, txDate.lengthOfMonth()))
                        val isPaidThisMonth = (targetDue == thisMonthDue) ||
                            (updatedLastSettled == thisMonthDue) ||
                            (debt.isPaidThisMonth && updatedLastSettled.isAfter(thisMonthDue))
                        db.debtDao().updateDebt(
                            debt.copy(
                                currentBalance = newBalance,
                                nextDueDateEpochDay = updatedNextDue.toEpochDay(),
                                lastSettledDateEpochDay = updatedLastSettled.toEpochDay(),
                                isPaidThisMonth = isPaidThisMonth,
                                lastPaidTimestampMillis = System.currentTimeMillis()
                            )
                        )
                    }
                    matchedDebtId = debt.id
                    isDiscretionary = false
                }
            }
        }

        // Build the Transaction record and insert it into Room storage
        val transaction = Transaction(
            id = txId,
            amount = parsed.amount,
            merchant = parsed.merchant,
            type = parsed.type,
            category = match.category,
            source = TransactionSource.NOTIFICATION,
            isDiscretionary = isDiscretionary,
            timestampMillis = nowMs,
            rawNotificationText = parsed.rawText,
            notes = if (match.isRecurringRent) "Monthly Rent / Fixed Obligation" else null,
            isSynced = false,
            noReceiptNeeded = (parsed.type == TransactionType.CREDIT || matchedBillId != null || matchedDebtId != null),
            linkedBillId = matchedBillId,
            linkedDebtId = matchedDebtId
        )

        // If a real bank deposit notification arrives on/near payday, replace any automatic payday
        // placeholder (`auto_payday_...`) in the +-2 day window so Balance doesn't double-count.
        val isPayrollCredit = transaction.type == TransactionType.CREDIT &&
            (transaction.isPayrollOrIncomeDeposit() || parsed.merchant.contains("Deposit", ignoreCase = true))
        if (isPayrollCredit) {
            val zone = java.time.ZoneId.systemDefault()
            val rangeStartMs = txDate.minusDays(2).atStartOfDay(zone).toInstant().toEpochMilli()
            val rangeEndMs = txDate.plusDays(3).atStartOfDay(zone).toInstant().toEpochMilli() - 1L
            val nearbyTxs = transactionDao.getTransactionsByDateRange(rangeStartMs, rangeEndMs).first()
            nearbyTxs.filter { existing ->
                existing.id.startsWith(PaydayDepositSyncHelper.AUTO_PAYDAY_TX_PREFIX) ||
                    existing.notes?.contains(PaydayDepositSyncHelper.PAYDAY_EPOCH_NOTE_TAG) == true
            }.forEach { placeholder ->
                transactionDao.deleteTransaction(placeholder)
            }
        }

        transactionDao.insertTransaction(transaction)
        // Tell all home-screen widgets to refresh with the new transaction
        com.example.financehome.widget.WidgetUpdateHelper.refreshAllWidgets(applicationContext)
        // For outgoing spending (DEBIT), post a Safe-to-Spend alert or fallback receipt prompt
        if (transaction.type == TransactionType.DEBIT) {
            val alertManager = getEntryPoint()?.spendingAlertManager()
            if (alertManager != null) {
                alertManager.checkAndPostAlert(transaction)
            } else if (transaction.linkedBillId == null && transaction.linkedDebtId == null) {
                showReceiptPromptNotification(transaction)
            }
        }

        logRepo?.logEvent(
            packageName = packageName,
            summaryText = "${parsed.merchant}: \$${parsed.amount} (${match.category})",
            status = "CAPTURED & LOGGED",
            isSuccess = true
        )
        Log.i(TAG, "Successfully captured transaction: ${parsed.merchant} \$${parsed.amount}")
    }

    /**
     * Fallback notification shown when a new expense is captured but `SpendingAlertManager`
     * isn't available. Tapping it uses a PendingIntent (delayed launch ticket) to open
     * MainActivity directly onto the camera receipt scanner for this transaction.
     */
    private fun showReceiptPromptNotification(transaction: Transaction) {
        val channelId = "receipt_prompts"
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        // Android 8.0+ requires registering a NotificationChannel before showing notifications
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Receipt Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Reminds you to scan receipts for new bank transactions"
            }
            manager.createNotificationChannel(channel)
        }

        // Intent telling MainActivity which transaction ID to attach a receipt photo to
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_TRANSACTION_ID, transaction.id)
            putExtra(MainActivity.EXTRA_OPEN_RECEIPT_CAPTURE, true)
        }
        // PendingIntent hands Android permission to fire our Intent later when the user taps
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            transaction.id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val formattedAmount = String.format(java.util.Locale.US, "$%.2f", transaction.amount)
        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("New Expense: $formattedAmount at ${transaction.merchant}")
            .setContentText("Tap to scan or attach receipt to itemize groceries & fuel")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        manager.notify(transaction.id.hashCode(), notification)
    }
}
