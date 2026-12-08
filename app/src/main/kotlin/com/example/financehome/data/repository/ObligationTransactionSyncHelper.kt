package com.example.financehome.data.repository

import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionType
import com.example.financehome.domain.MerchantNormalizer
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * Shared coordinator for linking, unlinking, and deleting bank transactions that settle
 * recurring bills or debt minimum payments so Home, Cash Flow, and Swipe views share one path.
 */
object ObligationTransactionSyncHelper {

    suspend fun linkTransactionToBill(
        transactionId: String,
        billId: String,
        transactionRepo: TransactionRepository,
        billRepo: BillRepository,
        currentDate: LocalDate = LocalDate.now()
    ) {
        val tx = transactionRepo.getTransactionById(transactionId)
        transactionRepo.updateTransactionLinks(
            id = transactionId,
            billId = billId,
            debtId = null,
            isDiscretionary = false,
            noReceiptNeeded = true
        )
        if (tx != null) {
            val normalized = MerchantNormalizer.normalize(tx.merchant)
            if (normalized.isNotEmpty()) {
                billRepo.saveMerchantRule(normalized, billId, isDebt = false)
            }
            val txDate = Instant.ofEpochMilli(tx.timestampMillis)
                .atZone(ZoneId.systemDefault())
                .toLocalDate()
            val bill = (billRepo.getAllBillsSync()).find { it.id == billId }
            if (bill != null) {
                val nearestDue = bill.findNearestDueDate(txDate) ?: findNearestDueDate(txDate, bill.dueDayOfMonth)
                billRepo.markOccurrencePaid(
                    bill = bill,
                    targetDate = nearestDue,
                    matchedTxId = transactionId,
                    currentDate = txDate,
                    paymentAmount = tx.amount
                )
            } else {
                billRepo.markBillPaid(billId, true, currentDate = currentDate)
            }
        } else {
            billRepo.markBillPaid(billId, true, currentDate = currentDate)
        }
    }

    suspend fun linkTransactionToDebt(
        transactionId: String,
        debtId: String,
        amount: Double,
        transactionRepo: TransactionRepository,
        billRepo: BillRepository,
        debtRepo: DebtRepository,
        currentDate: LocalDate = LocalDate.now()
    ) {
        val tx = transactionRepo.getTransactionById(transactionId)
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
            if (debt != null) {
                val nearestDue = findNearestDueDate(txDate, debt.dueDayOfMonth)
                debtRepo.payDebt(debtId, amount, targetDate = nearestDue, currentDate = txDate)
            } else {
                debtRepo.payDebt(debtId, amount, currentDate = currentDate)
            }
        } else {
            debtRepo.payDebt(debtId, amount, currentDate = currentDate)
        }
    }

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
        transactionRepo.updateTransactionLinks(
            id = transactionId,
            billId = null,
            debtId = null,
            isDiscretionary = true,
            noReceiptNeeded = false
        )
    }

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
