/**
 * WHAT THIS FILE IS:
 * This is the app's "Debt Manager" (a Repository). In this app, a Repository is the data
 * manager sitting between the phone's Room database and the screens you see—screens ask
 * DebtRepository to read, add, pay, or undo debt records instead of writing raw database SQL.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Talks to `DebtDao` (the database translator for the `debts` table) to save and stream
 *   every loan/credit card row live as a `Flow`.
 * - Works hand-in-hand with `ObligationTransactionSyncHelper` when a bank transaction is
 *   linked, unlinked, or deleted: `ObligationTransactionSyncHelper` calls `payDebt` when you
 *   link a payment transaction, and calls `revertDebtPayment` to cleanly restore the balance
 *   and due-date status if that transaction is later unlinked or deleted.
 *
 * SAFE TO EDIT vs. LEAVE ALONE:
 * - SAFE: The default `dueDayOfMonth = 15` fallback if a screen doesn't specify one.
 * - LEAVE ALONE: `revertDebtPayment` rollback math and `DebtDao` calls—changing these can cause
 *   debt balances or "Paid This Month" badges to drift out of sync with linked transactions.
 */
package com.example.financehome.data.repository

import com.example.financehome.data.local.DebtDao
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.DebtType
import kotlinx.coroutines.flow.Flow
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single source of truth for [Debt] data.
 *
 * All reactive reads return [Flow] backed by Room so that the UI
 * recomposes automatically on any database change. Write helpers are
 * plain `suspend` functions safe to call from any coroutine context.
 */
@Singleton
class DebtRepository @Inject constructor(
    private val debtDao: DebtDao,
) {

    // ── Reactive reads ────────────────────────────────────────────────────────

    /** Emits the full list of debts, ordered by current balance descending. */
    fun getAllDebts(): Flow<List<Debt>> = debtDao.getAllDebts()

    // ── One-shot reads ────────────────────────────────────────────────────────

    /**
     * Fetches a single debt by its unique [id] once (`suspend` means it runs off the main UI
     * thread so the screen stays smooth), or returns `null` if not found.
     */
    suspend fun getDebtById(id: String): Debt? = debtDao.getDebtById(id)

    // ── Writes ────────────────────────────────────────────────────────────────

    /**
     * Creates and persists a new [Debt] in the database via [DebtDao.insertDebt].
     *
     * Note: [apr] should be passed as a **fraction** (e.g. 0.2199 for 21.99 %).
     * The UI layer is responsible for converting from percentage input.
     */
    suspend fun addDebt(
        name: String,
        balance: Double,
        apr: Double,
        minimumPayment: Double,
        type: DebtType,
        dueDayOfMonth: Int = 15
    ) {
        val debt = Debt(
            id = UUID.randomUUID().toString(),
            name = name,
            originalBalance = balance,
            currentBalance = balance,
            apr = apr,
            minimumPayment = minimumPayment,
            type = type,
            createdAtMillis = System.currentTimeMillis(),
            isSynced = false,
            // Clamp due day between 1 and 31 so invalid calendar days cannot be saved.
            dueDayOfMonth = dueDayOfMonth.coerceIn(1, 31),
            isPaidThisMonth = false
        )
        debtDao.insertDebt(debt)
    }

    /** Saves edits to an existing [debt] row (name, balance, APR, due day, etc.). */
    suspend fun updateDebt(debt: Debt) = debtDao.updateDebt(debt)

    /** Permanently removes [debt] from the local database. */
    suspend fun deleteDebt(debt: Debt) = debtDao.deleteDebt(debt)

    /**
     * Flips a debt's paid/unpaid state for [targetDate] (defaulting to this month's due date)
     * without changing `currentBalance`—useful for manually checking off a minimum payment.
     */
    suspend fun toggleDebtPaid(
        debt: Debt,
        targetDate: java.time.LocalDate? = null,
        currentDate: java.time.LocalDate = java.time.LocalDate.now()
    ) {
        // Safely clamp dueDayOfMonth to the actual number of days in the current month (e.g., Feb 28).
        val thisMonthDue = try {
            currentDate.withDayOfMonth(minOf(debt.dueDayOfMonth, currentDate.lengthOfMonth()))
        } catch (_: Exception) {
            currentDate
        }
        val dueToSettle = targetDate ?: thisMonthDue
        val currentlyPaid = debt.isPaidForDate(dueToSettle, currentDate)
        if (currentlyPaid) {
            unmarkDebtPaid(debt, targetDate = dueToSettle, currentDate = currentDate)
        } else {
            markDebtPaidForCycle(debt, targetDate = dueToSettle, currentDate = currentDate)
        }
    }

    /**
     * Marks a debt cycle as paid on [targetDate] and advances its `nextDueDateEpochDay` to the
     * following billing cycle without subtracting money from `currentBalance`.
     */
    suspend fun markDebtPaidForCycle(
        debt: Debt,
        targetDate: java.time.LocalDate? = null,
        currentDate: java.time.LocalDate = java.time.LocalDate.now()
    ) {
        val currentNextDue = debt.getEffectiveNextDueDate(currentDate)
        val dueToSettle = targetDate ?: currentNextDue
        // Only push the next due date forward if we are settling the current (or earlier) due cycle.
        val advancedDue = if (debt.nextDueDateEpochDay <= 0L || !dueToSettle.isAfter(currentNextDue)) {
            debt.advanceDueDate(dueToSettle)
        } else {
            currentNextDue
        }
        val isPaidThisMonth = (dueToSettle.year == currentDate.year && dueToSettle.monthValue == currentDate.monthValue) ||
            debt.isPaidThisMonth
        val timestamp = System.currentTimeMillis()

        debtDao.updateDebtSettlement(
            id = debt.id,
            nextDueDateEpochDay = advancedDue.toEpochDay(),
            lastSettledDateEpochDay = dueToSettle.toEpochDay(),
            isPaid = isPaidThisMonth,
            timestamp = timestamp
        )
    }

    /**
     * Undoes a manual "paid" checkmark for [targetDate] and restores `nextDueDateEpochDay` back
     * to that due date so the debt shows as due again.
     */
    suspend fun unmarkDebtPaid(
        debt: Debt,
        targetDate: java.time.LocalDate? = null,
        currentDate: java.time.LocalDate = java.time.LocalDate.now()
    ) {
        val thisMonthDue = try {
            currentDate.withDayOfMonth(minOf(debt.dueDayOfMonth, currentDate.lengthOfMonth()))
        } catch (_: Exception) {
            currentDate
        }
        val target = targetDate ?: thisMonthDue
        val isThisCurrentMonth = (target.year == currentDate.year && target.monthValue == currentDate.monthValue)
        val isStillPaidThisMonth = if (isThisCurrentMonth) false else debt.isPaidThisMonth
        val restoredNextDue = target.toEpochDay()

        debtDao.updateDebtSettlement(
            id = debt.id,
            nextDueDateEpochDay = restoredNextDue,
            lastSettledDateEpochDay = null,
            isPaid = isStillPaidThisMonth,
            timestamp = null
        )
    }

    /**
     * Records an actual payment of [amount] toward [debtId]: subtracts [amount] from
     * `currentBalance` (never below `0.0`), advances the next due date, and stamps the payment time.
     * Called directly from Debt screens and via `ObligationTransactionSyncHelper.linkTransactionToDebt`.
     */
    suspend fun payDebt(
        debtId: String,
        amount: Double,
        targetDate: java.time.LocalDate? = null,
        currentDate: java.time.LocalDate = java.time.LocalDate.now()
    ) {
        val debt = debtDao.getDebtById(debtId) ?: return
        // Never let a payment push the remaining balance below zero.
        val newBalance = maxOf(0.0, debt.currentBalance - amount)
        val safeDay = debt.dueDayOfMonth.coerceIn(1, 31)
        val rawDueToSettle = targetDate
            ?: ObligationTransactionSyncHelper.resolveDebtTargetDueDate(debt, currentDate, currentDate)
        val dueToSettle = rawDueToSettle.withDayOfMonth(minOf(safeDay, rawDueToSettle.lengthOfMonth()))
        val existingLastSettled = debt.lastSettledDateEpochDay?.let { java.time.LocalDate.ofEpochDay(it) }
        val updatedLastSettled = if (existingLastSettled != null && existingLastSettled.isAfter(dueToSettle)) {
            existingLastSettled
        } else {
            dueToSettle
        }
        val currentNextDue = debt.getEffectiveNextDueDate(currentDate)
        val advancedFromSettled = debt.advanceDueDate(updatedLastSettled)
        val updatedNextDue = if (debt.nextDueDateEpochDay <= 0L) {
            advancedFromSettled
        } else {
            maxOf(currentNextDue, advancedFromSettled)
        }
        val thisMonthDue = currentDate.withDayOfMonth(minOf(safeDay, currentDate.lengthOfMonth()))
        val isPaidThisMonth = (dueToSettle == thisMonthDue) ||
            (updatedLastSettled == thisMonthDue) ||
            (debt.isPaidThisMonth && updatedLastSettled.isAfter(thisMonthDue))
        val timestamp = System.currentTimeMillis()

        debtDao.updateDebt(
            debt.copy(
                currentBalance = newBalance,
                nextDueDateEpochDay = updatedNextDue.toEpochDay(),
                lastSettledDateEpochDay = updatedLastSettled.toEpochDay(),
                isPaidThisMonth = isPaidThisMonth,
                lastPaidTimestampMillis = timestamp
            )
        )
    }

    /**
     * Reverts a linked debt payment transaction on unlink or delete, restoring [currentBalance]
     * and rolling back cycle settlement metadata unless another remaining payment settles it.
     *
     * Called by `ObligationTransactionSyncHelper` so deleting or unlinking a bank transaction
     * cleanly reverses its effect without leaving phantom balance reductions behind.
     */
    suspend fun revertDebtPayment(
        debtId: String,
        amount: Double,
        revertedTxId: String,
        revertedTimestampMillis: Long,
        remainingLinkedDebits: List<com.example.financehome.data.model.Transaction>,
        currentDate: java.time.LocalDate = java.time.LocalDate.now()
    ) {
        val debt = debtDao.getDebtById(debtId) ?: return
        // Exclude the transaction being removed so we only check other payments still linked to this debt.
        val remainingOthers = remainingLinkedDebits.filter { it.id != revertedTxId }
        val maxCap = maxOf(debt.originalBalance, debt.currentBalance)
        // Add the payment back, capped at originalBalance so we never inflate a debt past what it started at.
        val restoredBalance = if (maxCap > 0.0) {
            minOf(maxCap, debt.currentBalance + maxOf(0.0, amount))
        } else {
            debt.currentBalance + maxOf(0.0, amount)
        }
        val zone = java.time.ZoneId.systemDefault()
        val safeDay = debt.dueDayOfMonth.coerceIn(1, 31)
        val revertedDate = java.time.Instant.ofEpochMilli(revertedTimestampMillis).atZone(zone).toLocalDate()
        val revertedMonthDue = revertedDate.withDayOfMonth(minOf(safeDay, revertedDate.lengthOfMonth()))
        // Ask ObligationTransactionSyncHelper which due date this reverted transaction originally settled.
        val revertedNearestDue = ObligationTransactionSyncHelper.findNearestDueDate(revertedDate, safeDay)

        val lastSettledDate = debt.lastSettledDateEpochDay?.let { java.time.LocalDate.ofEpochDay(it) }
        val revertedDue = when (lastSettledDate) {
            revertedMonthDue -> revertedMonthDue
            revertedNearestDue -> revertedNearestDue
            else -> revertedMonthDue
        }

        val remainingLatestDate = remainingOthers.maxOfOrNull { it.timestampMillis }?.let { ms ->
            java.time.Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
        }
        // Check whether a second linked payment already covers that same due cycle.
        val stillPaidSameDue = remainingOthers.any { other ->
            val d = java.time.Instant.ofEpochMilli(other.timestampMillis).atZone(zone).toLocalDate()
            val otherMonthDue = d.withDayOfMonth(minOf(safeDay, d.lengthOfMonth()))
            otherMonthDue == revertedDue ||
                ObligationTransactionSyncHelper.findNearestDueDate(d, safeDay) == revertedDue
        }

        val nextDueDate = debt.getEffectiveNextDueDate(currentDate)
        val thisMonthDue = currentDate.withDayOfMonth(minOf(safeDay, currentDate.lengthOfMonth()))

        val updatedLastSettled: Long?
        val updatedNextDue: Long
        val updatedIsPaidThisMonth: Boolean
        val updatedTimestamp: Long?

        // Choose the right due-date rollback depending on whether another payment still settles this cycle.
        if (!stillPaidSameDue && lastSettledDate != null && lastSettledDate == revertedDue) {
            val fallbackSettled = remainingLatestDate?.let {
                it.withDayOfMonth(minOf(safeDay, it.lengthOfMonth()))
            }
            updatedLastSettled = fallbackSettled?.toEpochDay()
            updatedNextDue = minOf(revertedDue, nextDueDate).toEpochDay()
            updatedIsPaidThisMonth = fallbackSettled == thisMonthDue
            updatedTimestamp = remainingOthers.maxOfOrNull { it.timestampMillis }
        } else if (!stillPaidSameDue && lastSettledDate == null && debt.isPaidThisMonth && revertedDue == thisMonthDue) {
            updatedLastSettled = null
            updatedNextDue = debt.nextDueDateEpochDay
            updatedIsPaidThisMonth = false
            updatedTimestamp = remainingOthers.maxOfOrNull { it.timestampMillis }
        } else {
            updatedLastSettled = debt.lastSettledDateEpochDay
            updatedNextDue = debt.nextDueDateEpochDay
            updatedIsPaidThisMonth = debt.isPaidThisMonth
            updatedTimestamp = debt.lastPaidTimestampMillis
        }

        debtDao.updateDebt(
            debt.copy(
                currentBalance = restoredBalance,
                nextDueDateEpochDay = updatedNextDue,
                lastSettledDateEpochDay = updatedLastSettled,
                isPaidThisMonth = updatedIsPaidThisMonth,
                lastPaidTimestampMillis = updatedTimestamp
            )
        )
    }
}
