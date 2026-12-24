/**
 * WHAT THIS FILE IS:
 * This is the shared "Traffic Cop" helper that keeps bank transactions, recurring bills, and
 * debt balances synchronized in one place. Whenever you link a bank charge to a bill or debt—or
 * unlink/delete it later—three separate tables (`transactions`, `bills`/`bill_occurrences`, and
 * `debts`) need to agree. Keeping that multi-step logic here prevents Home, Cash Flow, and
 * Swipe screens from updating one table and forgetting another.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Called by ViewModels/screens whenever the user links, unlinks, or deletes a transaction that
 *   pays a bill or debt.
 * - Coordinates `TransactionRepository`, `BillRepository`, and `DebtRepository` together, and
 *   uses `MerchantNormalizer` so future transactions from the same merchant can auto-match.
 * - Also provides `findNearestDueDate`, which `DebtRepository` uses to figure out which billing
 *   month a payment or reverted payment belongs to.
 *
 * SAFE TO EDIT vs. LEAVE ALONE:
 * - SAFE: Nothing here has UI text or user settings.
 * - LEAVE ALONE: All link/unlink/rollback sequencing—skipping a step here can leave bills marked
 *   paid after deletion or debts permanently reduced when a payment is unlinked.
 */
package com.example.financehome.data.repository

import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionSource
import com.example.financehome.data.model.TransactionType
import com.example.financehome.domain.MerchantNormalizer
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

/**
 * Shared coordinator (`object` means one global helper) for linking, unlinking, and deleting
 * bank transactions that settle recurring bills or debt minimum payments so Home, Cash Flow,
 * and Swipe views share one path.
 */
object ObligationTransactionSyncHelper {

    suspend fun insertPaymentFeeTransaction(
        transactionRepo: TransactionRepository,
        obligationName: String,
        principalAmount: Double,
        feeAmount: Double,
        timestampMillis: Long = System.currentTimeMillis()
    ) {
        val cleanFee = maxOf(0.0, feeAmount)
        if (cleanFee <= 0.005) return
        transactionRepo.insertTransaction(
            Transaction(
                id = UUID.randomUUID().toString(),
                amount = cleanFee,
                merchant = "${obligationName.trim()} Fee",
                category = "Fees",
                type = TransactionType.DEBIT,
                source = TransactionSource.MANUAL,
                timestampMillis = timestampMillis,
                rawNotificationText = null,
                notes = "Payment fee for ${obligationName.trim()} ($${String.format(Locale.US, "%.2f", principalAmount)})",
                isDiscretionary = false,
                isSynced = false,
                noReceiptNeeded = true
            )
        )
    }

    /**
     * Links a bank transaction ([transactionId]) to a recurring bill ([billId]), saves a merchant
     * auto-match rule for future payments, and marks the nearest bill due-date occurrence paid.
     * When [feeAmount] > 0, splits out the fee into a `"Fees"` transaction so the bill variance
     * tracks only the principal bill payment.
     */
    suspend fun linkTransactionToBill(
        transactionId: String,
        billId: String,
        transactionRepo: TransactionRepository,
        billRepo: BillRepository,
        currentDate: LocalDate = LocalDate.now(),
        feeAmount: Double = 0.0
    ) {
        val tx = transactionRepo.getTransactionById(transactionId)
        val cleanFee = maxOf(0.0, feeAmount)
        val principalAmount = if (tx != null && cleanFee > 0.005 && cleanFee < tx.amount) {
            val netPrincipal = (tx.amount - cleanFee).coerceAtLeast(0.01)
            transactionRepo.updateTransaction(tx.copy(amount = netPrincipal))
            netPrincipal
        } else {
            tx?.amount ?: 0.0
        }
        // Mark the transaction as a non-discretionary bill payment (no receipt needed).
        transactionRepo.updateTransactionLinks(
            id = transactionId,
            billId = billId,
            debtId = null,
            isDiscretionary = false,
            noReceiptNeeded = true
        )
        if (tx != null) {
            // Teach BillRepository to recognize this merchant automatically next month.
            val normalized = MerchantNormalizer.normalize(tx.merchant)
            if (normalized.isNotEmpty()) {
                billRepo.saveMerchantRule(normalized, billId, isDebt = false)
            }
            val txDate = Instant.ofEpochMilli(tx.timestampMillis)
                .atZone(ZoneId.systemDefault())
                .toLocalDate()
            val bill = (billRepo.getAllBillsSync()).find { it.id == billId }
            if (cleanFee > 0.005 && cleanFee < tx.amount) {
                insertPaymentFeeTransaction(
                    transactionRepo = transactionRepo,
                    obligationName = bill?.name ?: tx.merchant,
                    principalAmount = principalAmount,
                    feeAmount = cleanFee,
                    timestampMillis = tx.timestampMillis
                )
            }
            if (bill != null) {
                // Find the closest due date around the transaction date so we settle the right month.
                val nearestDue = bill.findNearestDueDate(txDate) ?: findNearestDueDate(txDate, bill.dueDayOfMonth)
                billRepo.markOccurrencePaid(
                    bill = bill,
                    targetDate = nearestDue,
                    matchedTxId = transactionId,
                    currentDate = txDate,
                    paymentAmount = principalAmount
                )
            } else {
                billRepo.markBillPaid(billId, true, currentDate = currentDate)
            }
        } else {
            billRepo.markBillPaid(billId, true, currentDate = currentDate)
        }
    }

    /**
     * Links a bank transaction ([transactionId]) to a debt ([debtId]), saves a merchant rule,
     * and calls `debtRepo.payDebt` to subtract principal [amount] and mark that billing cycle paid.
     * When [feeAmount] > 0, splits out the fee into a `"Fees"` transaction so debt principal
     * reductions and rollbacks never deduct fees from the debt balance.
     */
    suspend fun linkTransactionToDebt(
        transactionId: String,
        debtId: String,
        amount: Double,
        transactionRepo: TransactionRepository,
        billRepo: BillRepository,
        debtRepo: DebtRepository,
        currentDate: LocalDate = LocalDate.now(),
        feeAmount: Double = 0.0
    ) {
        val tx = transactionRepo.getTransactionById(transactionId)
        val cleanFee = maxOf(0.0, feeAmount)
        val principalAmount = if (tx != null && cleanFee > 0.005 && cleanFee < tx.amount) {
            val netPrincipal = (tx.amount - cleanFee).coerceAtLeast(0.01)
            transactionRepo.updateTransaction(tx.copy(amount = netPrincipal))
            netPrincipal
        } else {
            amount
        }
        // Point the transaction to this debt and clear any old bill link.
        transactionRepo.updateTransactionLinks(
            id = transactionId,
            billId = null,
            debtId = debtId,
            isDiscretionary = false,
            noReceiptNeeded = true
        )
        if (tx != null) {
            val normalized = MerchantNormalizer.normalize(tx.merchant)
            if (normalized.isNotEmpty()) {
                billRepo.saveMerchantRule(normalized, debtId, isDebt = true)
            }
            val txDate = Instant.ofEpochMilli(tx.timestampMillis)
                .atZone(ZoneId.systemDefault())
                .toLocalDate()
            val debt = debtRepo.getDebtById(debtId)
            if (cleanFee > 0.005 && cleanFee < tx.amount) {
                insertPaymentFeeTransaction(
                    transactionRepo = transactionRepo,
                    obligationName = debt?.name ?: tx.merchant,
                    principalAmount = principalAmount,
                    feeAmount = cleanFee,
                    timestampMillis = tx.timestampMillis
                )
            }
            if (debt != null) {
                val targetDue = resolveDebtTargetDueDate(debt, txDate, currentDate)
                debtRepo.payDebt(debtId, principalAmount, targetDate = targetDue, currentDate = currentDate)
            } else {
                debtRepo.payDebt(debtId, principalAmount, currentDate = currentDate)
            }
        } else {
            debtRepo.payDebt(debtId, principalAmount, currentDate = currentDate)
        }
    }

    /**
     * Unlinks [transactionId] from any bill or debt: first rolls back the bill/debt side via
     * [rollbackObligationsForTransaction], then clears the link fields on the transaction itself.
     */
    suspend fun unlinkTransactionObligation(
        transactionId: String,
        transactionRepo: TransactionRepository,
        billRepo: BillRepository,
        debtRepo: DebtRepository,
        currentDate: LocalDate = LocalDate.now()
    ) {
        val tx = transactionRepo.getTransactionById(transactionId)
        if (tx != null) {
            rollbackObligationsForTransaction(tx, transactionRepo, billRepo, debtRepo, currentDate)
        }
        // Reset back to a normal discretionary expense now that it is no longer tied to a bill/debt.
        transactionRepo.updateTransactionLinks(
            id = transactionId,
            billId = null,
            debtId = null,
            isDiscretionary = true,
            noReceiptNeeded = false
        )
    }

    /**
     * Cleanly deletes [transaction] after rolling back any bill occurrence or debt balance payment
     * it had settled, so deleting a transaction never leaves stale "Paid" status behind.
     */
    suspend fun deleteTransactionAndRollback(
        transaction: Transaction,
        transactionRepo: TransactionRepository,
        billRepo: BillRepository,
        debtRepo: DebtRepository,
        currentDate: LocalDate = LocalDate.now()
    ) {
        rollbackObligationsForTransaction(transaction, transactionRepo, billRepo, debtRepo, currentDate)
        transactionRepo.deleteTransaction(transaction)
    }

    /**
     * Reverses both bill-occurrence settlements (via `billRepo.unmarkOccurrencesForTransaction`)
     * and debt balance reductions (via `debtRepo.revertDebtPayment`) for [tx].
     */
    private suspend fun rollbackObligationsForTransaction(
        tx: Transaction,
        transactionRepo: TransactionRepository,
        billRepo: BillRepository,
        debtRepo: DebtRepository,
        currentDate: LocalDate
    ) {
        billRepo.unmarkOccurrencesForTransaction(tx, currentDate = currentDate)
        val debtId = tx.linkedDebtId
        if (debtId != null && tx.type == TransactionType.DEBIT) {
            // Fetch all remaining transactions linked to this debt so revertDebtPayment knows
            // whether another payment still covers the same due cycle.
            val remainingDebits = transactionRepo.getTransactionsForDebt(debtId)
            debtRepo.revertDebtPayment(
                debtId = debtId,
                amount = tx.amount,
                revertedTxId = tx.id,
                revertedTimestampMillis = tx.timestampMillis,
                remainingLinkedDebits = remainingDebits,
                currentDate = currentDate
            )
        }
    }

    /**
     * Toggles a bill's paid state for [targetDate] while keeping the live checking balance accurate:
     * - Marking PAID inserts a linked `Bill: <name>` DEBIT transaction so active Balance subtracts
     *   the paid obligation (`income - obligations - spending`).
     * - Unmarking PAID removes a quick-marked manual transaction (`notes == QUICK_MARK_NOTE`) and
     *   restores the active Balance, while leaving real bank notification transactions intact.
     */
    private const val QUICK_MARK_NOTE = "Quick-marked paid"
    private const val QUICK_MARK_DEBT_NOTE = "Quick-marked debt paid"

    /**
     * Toggles a debt's paid state for [targetDate] while keeping live Bank Balance in sync:
     * - Marking PAID reduces the debt balance via `debtRepo.payDebt` and inserts a linked
     *   `MANUAL` `DEBIT` transaction so Bank Balance deducts the minimum payment.
     * - Unmarking PAID removes a quick-marked manual transaction (`notes == QUICK_MARK_DEBT_NOTE`)
     *   and reverts the debt balance/cycle cleanly, or falls back to `debtRepo.toggleDebtPaid`.
     */
    suspend fun toggleDebtPaidWithLedger(
        debt: com.example.financehome.data.model.Debt,
        targetDate: LocalDate?,
        debtRepo: DebtRepository,
        transactionRepo: TransactionRepository,
        currentDate: LocalDate = LocalDate.now()
    ) {
        val dueDate = targetDate ?: debt.getEffectiveNextDueDate(currentDate)
        val wasPaid = debt.isPaidForDate(dueDate, currentDate)

        if (!wasPaid) {
            val paymentAmt = debt.minimumPayment.coerceAtLeast(0.0)
            debtRepo.payDebt(
                debtId = debt.id,
                amount = paymentAmt,
                targetDate = dueDate,
                currentDate = currentDate
            )
            if (paymentAmt > 0.0) {
                transactionRepo.insertTransaction(
                    Transaction(
                        id = UUID.randomUUID().toString(),
                        amount = paymentAmt,
                        merchant = "${debt.name} Payment",
                        category = "Debts",
                        type = TransactionType.DEBIT,
                        source = TransactionSource.MANUAL,
                        timestampMillis = System.currentTimeMillis(),
                        rawNotificationText = null,
                        notes = QUICK_MARK_DEBT_NOTE,
                        isDiscretionary = false,
                        isSynced = false,
                        noReceiptNeeded = true,
                        linkedDebtId = debt.id
                    )
                )
            }
        } else {
            val linkedDebits = transactionRepo.getTransactionsForDebt(debt.id)
                .filter { it.type == TransactionType.DEBIT }
                .sortedByDescending { it.timestampMillis }
            val quickMarkedTx = linkedDebits.firstOrNull {
                it.source == TransactionSource.MANUAL && it.notes == QUICK_MARK_DEBT_NOTE
            }
            if (quickMarkedTx != null) {
                transactionRepo.deleteTransaction(quickMarkedTx)
                val remainingDebits = transactionRepo.getTransactionsForDebt(debt.id)
                debtRepo.revertDebtPayment(
                    debtId = debt.id,
                    amount = quickMarkedTx.amount,
                    revertedTxId = quickMarkedTx.id,
                    revertedTimestampMillis = quickMarkedTx.timestampMillis,
                    remainingLinkedDebits = remainingDebits,
                    currentDate = currentDate
                )
            } else {
                debtRepo.toggleDebtPaid(debt, dueDate)
            }
        }
    }

    suspend fun toggleBillPaidWithLedger(
        bill: Bill,
        targetDate: LocalDate?,
        billRepo: BillRepository,
        transactionRepo: TransactionRepository,
        currentDate: LocalDate = LocalDate.now()
    ) {
        val dueDate = targetDate ?: bill.getEffectiveNextDueDate(currentDate)
        val existing = billRepo.getOccurrence(bill.id, dueDate)
        val wasPaid = existing?.isPaid ?: bill.isPaidForDate(dueDate, currentDate)

        if (!wasPaid) {
            var createdTxId: String? = null
            if (bill.amount > 0.0 && existing?.matchedTransactionId == null) {
                val tx = Transaction(
                    id = UUID.randomUUID().toString(),
                    amount = bill.amount,
                    merchant = "Bill: ${bill.name}",
                    category = bill.category.trim().ifBlank { "Bills & Utilities" },
                    type = TransactionType.DEBIT,
                    source = TransactionSource.MANUAL,
                    timestampMillis = System.currentTimeMillis(),
                    rawNotificationText = null,
                    notes = QUICK_MARK_NOTE,
                    isDiscretionary = false,
                    isSynced = false,
                    noReceiptNeeded = true,
                    linkedBillId = bill.id
                )
                transactionRepo.insertTransaction(tx)
                createdTxId = tx.id
            }
            billRepo.markBillPaidForCycle(
                bill = bill,
                dueToSettle = dueDate,
                currentDate = currentDate,
                matchedTxId = createdTxId ?: existing?.matchedTransactionId,
                paymentAmount = bill.amount
            )
        } else {
            val linkedTx = existing?.matchedTransactionId?.let { txId ->
                transactionRepo.getTransactionById(txId)
            }
            billRepo.unmarkBillPaid(
                bill = bill,
                dueToUnsettle = dueDate,
                currentDate = currentDate
            )
            if (linkedTx != null &&
                linkedTx.source == TransactionSource.MANUAL &&
                linkedTx.notes == QUICK_MARK_NOTE
            ) {
                transactionRepo.deleteTransaction(linkedTx)
            }
        }
    }

    /**
     * Resolves which scheduled monthly due date a debt payment made on [txDate] should settle:
     * 1. If the payment's own calendar-month due date (`txMonthDue`) is still unpaid, settle `txMonthDue`
     *    (fixes late-month payments like Dec 24 for a 1st-of-month debt, and early-month payments like
     *    Dec 4 for a 28th-of-month debt).
     * 2. If `txMonthDue` is already paid and the nearest due date is next month (still unpaid), settle
     *    that early next-month cycle.
     * 3. Otherwise return `txMonthDue` so extra payments in an already-paid month reduce principal
     *    without jumping cycles.
     */
    fun resolveDebtTargetDueDate(
        debt: com.example.financehome.data.model.Debt,
        txDate: LocalDate,
        currentDate: LocalDate = LocalDate.now()
    ): LocalDate {
        val safeDay = debt.dueDayOfMonth.coerceIn(1, 31)
        val txMonthDue = txDate.withDayOfMonth(minOf(safeDay, txDate.lengthOfMonth()))
        if (!debt.isPaidForDate(txMonthDue, currentDate)) {
            return txMonthDue
        }
        val nearestDue = findNearestDueDate(txDate, safeDay)
        return if (nearestDue.isAfter(txMonthDue) && !debt.isPaidForDate(nearestDue, currentDate)) {
            nearestDue
        } else {
            txMonthDue
        }
    }

    /**
     * Given a [referenceDate] and a monthly [dueDayOfMonth] (1–31), checks the previous, current,
     * and next calendar months and returns whichever due date is closest in days.
     */
    fun findNearestDueDate(referenceDate: LocalDate, dueDayOfMonth: Int): LocalDate {
        val safeDay = dueDayOfMonth.coerceIn(1, 31)
        val candidateMonths = listOf(
            YearMonth.from(referenceDate).minusMonths(1),
            YearMonth.from(referenceDate),
            YearMonth.from(referenceDate).plusMonths(1)
        )
        return candidateMonths.map { ym ->
            ym.atDay(minOf(safeDay, ym.lengthOfMonth()))
        }.minByOrNull { abs(ChronoUnit.DAYS.between(referenceDate, it)) } ?: referenceDate
    }
}
