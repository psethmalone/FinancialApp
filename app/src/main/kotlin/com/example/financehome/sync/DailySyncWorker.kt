/**
 * ============================================================================
 * FILE: DailySyncWorker.kt
 * ============================================================================
 * WHAT THIS FILE IS IN EVERYDAY TERMS:
 * Think of this file as an automated overnight maintenance crew managed by
 * Android's `WorkManager` system. Even if you haven't opened the app all day,
 * WorkManager waits until your phone has internet access and wakes this worker
 * up once every 24 hours to:
 *   1. Download the latest "SPY" S&P 500 price for your local market cache
 *      and clean out price cache entries older than 7 days.
 *   2. Back up any newly added transactions, debts, and bills to Firebase
 *      Firestore (ONLY if you turned on Cloud Sync in Settings).
 *   3. Tell all home-screen widgets to redraw with updated stock prices.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Scheduled at app startup via `DailySyncWorker.schedule(context)`.
 * - Uses Hilt's `WidgetEntryPoint` to borrow `MarketDataRepository`.
 * - Reads and updates your local `AppDatabase` (Room) tables (`transactionDao`,
 *   `debtDao`, `billDao`, `marketPriceDao`).
 * - Talks to `FirebaseAuth` and `FirebaseFirestore` when cloud backup is on.
 * - Calls `WidgetUpdateHelper.refreshAllWidgets(..., forceStockRefresh = true)`
 *   so your home screen stays fresh without needing to open the app.
 *
 * WHAT IS SAFE FOR A BEGINNER TO EDIT VS. LEAVE ALONE:
 * - SAFE TO EDIT: The repeat interval (`1, TimeUnit.DAYS`), the 7-day cache
 *   cleanup window (`7L`), or the batch chunk size (`400`, as long as it stays
 *   safely below Firestore's 500-operation batch limit).
 * - LEAVE ALONE: `CoroutineWorker` inheritance, `Result.success()` / `Result.retry()`,
 *   `ExistingPeriodicWorkPolicy.KEEP`, and the Firestore collection/field names
 *   (changing field names would break compatibility with existing cloud backups).
 * ============================================================================
 */
package com.example.financehome.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.financehome.data.local.AppDatabase
import com.example.financehome.widget.WidgetEntryPoint
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

/**
 * WorkManager `CoroutineWorker` that runs background maintenance once a day:
 * 1. Refreshes the latest SPY price in the local cache (for phantom portfolio)
 * 2. Syncs unsynced transactions/debts/bills to Firestore (if cloud sync is enabled)
 * 3. Refreshes all active home-screen widgets
 */
class DailySyncWorker(
    private val context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    /**
     * Entry point called automatically by Android's WorkManager on a background thread.
     * Marked `suspend` so network calls and database queries can wait cleanly without
     * freezing anything. Returns `Result.success()` when done or `Result.retry()` so
     * WorkManager automatically tries again later if something (like Wi-Fi) hiccupped.
     */
    override suspend fun doWork(): Result {
        return try {
            // Read the simple Settings toggle stored in SharedPreferences
            val prefs = context.getSharedPreferences("financehome_prefs", Context.MODE_PRIVATE)
            val cloudSyncEnabled = prefs.getBoolean("cloud_sync_enabled", false)

            // Always refresh SPY price cache
            refreshSpyPrice()

            // Post expected payday deposit if today is payday and no bank SMS already recorded it.
            runCatching {
                val entry = EntryPointAccessors.fromApplication(
                    applicationContext,
                    WidgetEntryPoint::class.java
                )
                com.example.financehome.data.repository.PaydayDepositSyncHelper.syncDuePaydayDeposits(
                    billRepo = entry.billRepository(),
                    wageRepo = entry.wageRepository(),
                    travelRepo = entry.travelRepository(),
                    transactionRepo = entry.transactionRepository()
                )
            }

            // Sync to Firestore only if enabled
            if (cloudSyncEnabled) {
                syncToFirestore()
            }

            // Redraw all home-screen widgets and allow them to fetch fresh stock quotes
            com.example.financehome.widget.WidgetUpdateHelper.refreshAllWidgets(context, forceStockRefresh = true)

            Result.success()
        } catch (e: Exception) {
            android.util.Log.e("DailySyncWorker", "Sync failed", e)
            // Ask WorkManager to reschedule and retry later with backoff
            Result.retry()
        }
    }

    /**
     * Fetches the latest "SPY" S&P 500 quote via `MarketDataRepository` (which caches
     * it locally in Room) and deletes cached quotes older than 7 days to save space.
     */
    private suspend fun refreshSpyPrice() {
        val db = AppDatabase.getDatabase(context)
        val priceDao = db.marketPriceDao()

        // `runCatching` wraps the network lookup so a stock API glitch won't crash the sync
        val fetchedPrice = runCatching {
            val entry = EntryPointAccessors.fromApplication(
                applicationContext,
                WidgetEntryPoint::class.java
            )
            entry.marketDataRepository().getCurrentPrice("SPY", forceRefresh = true)
        }.getOrNull()

        // Delete entries older than 7 days (7 * 24h * 60m * 60s * 1000ms) to keep cache lean
        val sevenDaysAgo = System.currentTimeMillis() - (7L * 24 * 60 * 60 * 1000)
        priceDao.deleteOlderThan(sevenDaysAgo)

        android.util.Log.d("DailySyncWorker", "SPY cache refreshed (price=$fetchedPrice)")
    }

    /**
     * Uploads any locally saved transactions and debts that haven't been synced yet
     * (plus all recurring bills) to your private user folder in Firebase Firestore.
     *
     * Uses anonymous Firebase sign-in if needed, groups writes into chunks of 400
     * (because Firestore rejects batches over 500 writes), and marks local rows as
     * synced only after the cloud upload finishes.
     */
    private suspend fun syncToFirestore() {
        val auth = FirebaseAuth.getInstance()
        val firestore = FirebaseFirestore.getInstance()

        // Ensure we have an anonymous Firebase user ID so data stays scoped to this device/user
        if (auth.currentUser == null) {
            auth.signInAnonymously().await()
        }

        val uid = auth.currentUser?.uid ?: return
        val db = AppDatabase.getDatabase(context)

        // Sync unsynced transactions in safe <500 write batches (400 per batch)
        val unsyncedTransactions = db.transactionDao().getUnsyncedTransactions()
        if (unsyncedTransactions.isNotEmpty()) {
            unsyncedTransactions.chunked(400).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { transaction ->
                    val ref = firestore.collection("users").document(uid)
                        .collection("transactions").document(transaction.id)
                    val data = mapOf(
                        "id" to transaction.id,
                        "amount" to transaction.amount,
                        "merchant" to transaction.merchant,
                        "category" to transaction.category,
                        "type" to transaction.type.name,
                        "source" to transaction.source.name,
                        "timestampMillis" to transaction.timestampMillis,
                        "notes" to transaction.notes,
                        "isDiscretionary" to transaction.isDiscretionary,
                        "isReimbursable" to transaction.isReimbursable,
                        "reimbursementStatus" to transaction.reimbursementStatus,
                        "linkedBillId" to transaction.linkedBillId,
                        "linkedDebtId" to transaction.linkedDebtId,
                        "yardNumber" to transaction.yardNumber
                    )
                    // SetOptions.merge() updates fields safely without deleting extra cloud fields
                    batch.set(ref, data, SetOptions.merge())
                }
                batch.commit().await()
                // Only mark rows synced after Firestore confirms the batch succeeded
                chunk.forEach { t ->
                    db.transactionDao().markSynced(t.id)
                }
            }
            android.util.Log.d("DailySyncWorker", "Synced ${unsyncedTransactions.size} transactions")
        }

        // Sync unsynced debts in safe batches of 400
        val unsyncedDebts = db.debtDao().getUnsyncedDebts()
        if (unsyncedDebts.isNotEmpty()) {
            unsyncedDebts.chunked(400).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { debt ->
                    val ref = firestore.collection("users").document(uid)
                        .collection("debts").document(debt.id)
                    val data = mapOf(
                        "id" to debt.id,
                        "name" to debt.name,
                        "originalBalance" to debt.originalBalance,
                        "currentBalance" to debt.currentBalance,
                        "apr" to debt.apr,
                        "minimumPayment" to debt.minimumPayment,
                        "type" to debt.type.name,
                        "dueDayOfMonth" to debt.dueDayOfMonth,
                        "nextDueDateEpochDay" to debt.nextDueDateEpochDay,
                        "lastSettledDateEpochDay" to debt.lastSettledDateEpochDay,
                        "isPaidThisMonth" to debt.isPaidThisMonth,
                        "createdAtMillis" to debt.createdAtMillis
                    )
                    batch.set(ref, data, SetOptions.merge())
                }
                batch.commit().await()
                chunk.forEach { d ->
                    db.debtDao().markSynced(d.id)
                }
            }
            android.util.Log.d("DailySyncWorker", "Synced ${unsyncedDebts.size} debts")
        }

        // Sync recurring bills in safe batches of 400 (`.first()` gets current Room list)
        val allBills = db.billDao().getAllBills().first()
        if (allBills.isNotEmpty()) {
            allBills.chunked(400).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { bill ->
                    val ref = firestore.collection("users").document(uid)
                        .collection("bills").document(bill.id)
                    val data = mapOf(
                        "id" to bill.id,
                        "name" to bill.name,
                        "amount" to bill.amount,
                        "dueDayOfMonth" to bill.dueDayOfMonth,
                        "category" to bill.category,
                        "isAutoPay" to bill.isAutoPay,
                        "isPaidThisMonth" to bill.isPaidThisMonth,
                        "recurrence" to bill.recurrence.name,
                        "nextDueDateEpochDay" to bill.nextDueDateEpochDay,
                        "lastSettledDateEpochDay" to bill.lastSettledDateEpochDay
                    )
                    batch.set(ref, data, SetOptions.merge())
                }
                batch.commit().await()
            }
            android.util.Log.d("DailySyncWorker", "Synced ${allBills.size} bills")
        }
    }

    companion object {
        const val WORK_NAME = "DailySyncWorker"

        /**
         * Schedules this worker to run once per day with a network connectivity requirement.
         * Safe to call multiple times (such as every app launch) — `ExistingPeriodicWorkPolicy.KEEP`
         * keeps the existing schedule instead of resetting the 24-hour timer or creating duplicates.
         */
        fun schedule(context: Context) {
            // Only run when the phone has an active internet connection
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = PeriodicWorkRequestBuilder<DailySyncWorker>(1, TimeUnit.DAYS)
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
