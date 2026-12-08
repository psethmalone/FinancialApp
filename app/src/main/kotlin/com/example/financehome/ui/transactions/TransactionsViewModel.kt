package com.example.financehome.ui.transactions

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.financehome.data.model.ReceiptItem
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionSource
import com.example.financehome.data.model.TransactionType
import com.example.financehome.data.repository.BillRepository
import com.example.financehome.data.repository.DebtRepository
import com.example.financehome.data.repository.ReceiptRepository
import com.example.financehome.data.repository.TransactionRepository
import com.example.financehome.data.repository.TravelRepository
import com.example.financehome.domain.MerchantNormalizer
import com.example.financehome.domain.isQualifiedSpending
import com.example.financehome.service.ParsedReceipt
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
class TransactionsViewModel @Inject constructor(
    private val transactionRepo: TransactionRepository,
    private val receiptRepo: ReceiptRepository,
    private val billRepo: BillRepository,
    private val debtRepo: DebtRepository,
    private val travelRepo: TravelRepository
) : ViewModel() {

    private val isScanningReceipt = MutableStateFlow(false)
    private val searchQuery = MutableStateFlow("")
    private val selectedCategory = MutableStateFlow<String?>(null)

    private val filteredFlow = combine(
        transactionRepo.getAllTransactions(),
        searchQuery,
        selectedCategory
    ) { list, query, category ->
        val filtered = list.filter { item ->
            try {
                val merch = item.merchant
                val cat = item.category
                val note = item.notes.orEmpty()
                val matchesQuery = query.isBlank() ||
                    merch.contains(query, ignoreCase = true) ||
                    cat.contains(query, ignoreCase = true) ||
                    note.contains(query, ignoreCase = true)
                val matchesCategory = category == null || cat.equals(category, ignoreCase = true)
                matchesQuery && matchesCategory
            } catch (_: Throwable) {
                true
            }
        }
        val qualifiedTotal = try {
            filtered.filter { it.isQualifiedSpending() }.sumOf { it.amount }
        } catch (_: Throwable) {
            0.0
        }
        TransactionFilterSnapshot(
            transactions = list,
            filteredTransactions = filtered,
            searchQuery = query,
            selectedCategory = category,
            qualifiedSpendingTotal = qualifiedTotal
        )
    }

    val uiState: StateFlow<TransactionsUiState> =
        combine(
            filteredFlow,
            billRepo.getAllBills(),
            debtRepo.getAllDebts(),
            isScanningReceipt
        ) { filterSnap, bills, debts, scanning ->
            TransactionsUiState(
                transactions = filterSnap.transactions,
                filteredTransactions = filterSnap.filteredTransactions,
                bills = bills,
                debts = debts,
                searchQuery = filterSnap.searchQuery,
                selectedCategory = filterSnap.selectedCategory,
                qualifiedSpendingTotal = filterSnap.qualifiedSpendingTotal,
                isScanningReceipt = scanning
            )
        }
            .flowOn(Dispatchers.Default)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = TransactionsUiState()
            )

    fun onEvent(event: TransactionsUiEvent) {
        when (event) {
            is TransactionsUiEvent.UpdateSearchQuery -> searchQuery.value = event.query
            is TransactionsUiEvent.SelectCategory -> {
                selectedCategory.value = if (selectedCategory.value == event.category) null else event.category
            }
            is TransactionsUiEvent.UpdateTransactionCategory -> viewModelScope.launch {
                val updated = event.transaction.copy(category = event.newCategory)
                travelRepo.updateTransactionWithTravelSync(updated)
            }
            is TransactionsUiEvent.UpdateTransactionDetails -> viewModelScope.launch {
                travelRepo.updateTransactionWithTravelSync(event.transaction)
            }
            is TransactionsUiEvent.ToggleDiscretionary -> viewModelScope.launch {
                transactionRepo.updateTransaction(event.transaction.copy(isDiscretionary = event.isDiscretionary))
            }
            is TransactionsUiEvent.ToggleReimbursable -> viewModelScope.launch {
                travelRepo.syncTransactionReimbursableFlag(event.transaction, event.isReimbursable)
            }
            is TransactionsUiEvent.SetReimbursementStatus -> viewModelScope.launch {
                travelRepo.setTransactionReimbursementStatus(event.transaction, event.newStatus)
            }
            is TransactionsUiEvent.DeleteTransaction -> viewModelScope.launch {
                transactionRepo.deleteTransaction(event.transaction)
            }
            is TransactionsUiEvent.MarkNoReceiptNeeded -> viewModelScope.launch {
                transactionRepo.markNoReceiptNeeded(event.transactionId, event.noReceipt)
            }
            is TransactionsUiEvent.AddManualTransaction -> viewModelScope.launch {
                val transaction = Transaction(
                    id = UUID.randomUUID().toString(),
                    amount = event.amount,
                    merchant = event.merchant.trim(),
                    category = event.category.trim().ifEmpty { "Uncategorized" },
                    type = event.type,
                    source = TransactionSource.MANUAL,
                    timestampMillis = System.currentTimeMillis(),
                    rawNotificationText = null,
                    notes = event.notes?.trim()?.ifEmpty { null },
                    isDiscretionary = event.isDiscretionary,
                    isSynced = false
                )
                transactionRepo.insertTransaction(transaction)
            }
            is TransactionsUiEvent.AddTransactionWithReceipt -> addTransactionWithReceiptInternal(event)
            is TransactionsUiEvent.AttachReceipt -> viewModelScope.launch {
                isScanningReceipt.value = true
                try {
                    val parsed = receiptRepo.processAndAttachReceipt(event.imageUriString, event.transactionId)
                    val linkedExpenseId = transactionRepo.getTransactionById(event.transactionId)?.linkedTravelExpenseId
                    if (linkedExpenseId != null) {
                        travelRepo.updateExpenseReceiptUri(
                            expenseId = linkedExpenseId,
                            uriString = event.imageUriString,
                            hasItemizedReceipt = parsed.items.isNotEmpty()
                        )
                    }
                    event.onDone?.invoke(Result.success(parsed))
                } catch (e: Exception) {
                    event.onDone?.invoke(Result.failure(e))
                } finally {
                    isScanningReceipt.value = false
                }
            }
            is TransactionsUiEvent.AddReceiptItem -> viewModelScope.launch {
                receiptRepo.addReceiptItem(event.item)
            }
            is TransactionsUiEvent.UpdateReceiptItem -> viewModelScope.launch {
                receiptRepo.updateReceiptItem(event.item)
            }
            is TransactionsUiEvent.DeleteReceiptItem -> viewModelScope.launch {
                receiptRepo.deleteReceiptItem(event.item)
            }
            is TransactionsUiEvent.RemoveReceipt -> viewModelScope.launch {
                val linkedExpenseId = transactionRepo.getTransactionById(event.transactionId)?.linkedTravelExpenseId
                receiptRepo.removeReceipt(event.transactionId)
                if (linkedExpenseId != null) {
                    travelRepo.updateExpenseReceiptUri(linkedExpenseId, null, hasItemizedReceipt = false)
                }
            }
            is TransactionsUiEvent.LinkTransactionToBill -> linkTransactionToBillInternal(event.transactionId, event.billId)
            is TransactionsUiEvent.LinkTransactionToDebt -> linkTransactionToDebtInternal(event.transactionId, event.debtId, event.amount)
            is TransactionsUiEvent.UnlinkTransactionObligation -> viewModelScope.launch {
                transactionRepo.updateTransactionLinks(
                    id = event.transactionId,
                    billId = null,
                    debtId = null,
                    isDiscretionary = true,
                    noReceiptNeeded = false
                )
            }
        }
    }

    fun getReceiptItems(transactionId: String): Flow<List<ReceiptItem>> =
        receiptRepo.getReceiptItems(transactionId)

    fun createReceiptCaptureFile(): Pair<File, Uri> =
        receiptRepo.createReceiptCaptureFile()

    suspend fun savePickedImageToInternalStorage(uri: Uri): String =
        receiptRepo.savePickedImageToInternalStorage(uri)

    suspend fun scanReceiptOnly(imageUriString: String): ParsedReceipt =
        receiptRepo.parseReceiptFromUri(imageUriString)

    private fun addTransactionWithReceiptInternal(event: TransactionsUiEvent.AddTransactionWithReceipt) {
        viewModelScope.launch {
            val transactionId = UUID.randomUUID().toString()
            val effectiveReimbursable = event.isReimbursable && event.type == TransactionType.DEBIT
            val cleanYard = event.yardNumber?.trim()?.ifEmpty { null }?.takeIf { effectiveReimbursable }
            val transaction = Transaction(
                id = transactionId,
                amount = event.amount,
                merchant = event.merchant.trim(),
                category = event.category.trim().ifEmpty { "Uncategorized" },
                type = event.type,
                source = TransactionSource.MANUAL,
                timestampMillis = System.currentTimeMillis(),
                rawNotificationText = null,
                notes = event.notes?.trim()?.ifEmpty { null },
                isDiscretionary = if (effectiveReimbursable) false else event.isDiscretionary,
                isSynced = false,
                receiptImageUri = event.receiptImageUri,
                hasItemizedReceipt = event.receiptItems.isNotEmpty(),
                noReceiptNeeded = event.noReceiptNeeded,
                linkedBillId = event.linkedBillId,
                linkedDebtId = event.linkedDebtId,
                isReimbursable = effectiveReimbursable,
                reimbursementStatus = if (effectiveReimbursable) com.example.financehome.domain.RefundableStatus.PENDING else com.example.financehome.domain.RefundableStatus.NONE,
                yardNumber = cleanYard
            )
            transactionRepo.insertTransaction(transaction)
            if (effectiveReimbursable) {
                travelRepo.syncTransactionReimbursableFlag(
                    transaction = transaction,
                    isReimbursable = true,
                    tripName = event.tripName.trim().ifBlank { "Work Trip" },
                    yardNumber = cleanYard
                )
            }

            if (event.receiptItems.isNotEmpty()) {
                val itemsWithId = event.receiptItems.map {
                    it.copy(
                        id = UUID.randomUUID().toString(),
                        transactionId = transactionId
                    )
                }
                receiptRepo.insertReceiptItems(itemsWithId)
            }

            val txDate = LocalDate.now()
            if (event.linkedBillId != null) {
                val normalized = MerchantNormalizer.normalize(event.merchant)
                if (normalized.isNotEmpty()) {
                    billRepo.saveMerchantRule(normalized, event.linkedBillId, isDebt = false)
                }
                val billsList = billRepo.getAllBills().firstOrNull() ?: emptyList()
                val bill = billsList.find { it.id == event.linkedBillId }
                if (bill != null) {
                    val nearestDue = bill.findNearestDueDate(txDate) ?: findNearestDueDate(txDate, bill.dueDayOfMonth)
                    billRepo.markOccurrencePaid(
                        bill = bill,
                        targetDate = nearestDue,
                        matchedTxId = transactionId,
                        currentDate = txDate,
                        paymentAmount = event.amount
                    )
                } else {
                    billRepo.markBillPaid(event.linkedBillId, true)
                }
            } else if (event.linkedDebtId != null) {
                val normalized = MerchantNormalizer.normalize(event.merchant)
                if (normalized.isNotEmpty()) {
                    billRepo.saveMerchantRule(normalized, event.linkedDebtId, isDebt = true)
                }
                val debt = debtRepo.getDebtById(event.linkedDebtId)
                if (debt != null) {
                    val nearestDue = findNearestDueDate(txDate, debt.dueDayOfMonth)
                    debtRepo.payDebt(event.linkedDebtId, event.amount, targetDate = nearestDue, currentDate = txDate)
                } else {
                    debtRepo.payDebt(event.linkedDebtId, event.amount)
                }
            }
        }
    }

    private fun linkTransactionToBillInternal(transactionId: String, billId: String) {
        viewModelScope.launch {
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
                val txDate = Instant.ofEpochMilli(tx.timestampMillis).atZone(ZoneId.systemDefault()).toLocalDate()
                val bill = (billRepo.getAllBills().firstOrNull() ?: emptyList()).find { it.id == billId }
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
                    billRepo.markBillPaid(billId, true)
                }
            } else {
                billRepo.markBillPaid(billId, true)
            }
        }
    }

    private fun linkTransactionToDebtInternal(transactionId: String, debtId: String, amount: Double) {
        viewModelScope.launch {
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
                val txDate = Instant.ofEpochMilli(tx.timestampMillis).atZone(ZoneId.systemDefault()).toLocalDate()
                val debt = debtRepo.getDebtById(debtId)
                if (debt != null) {
                    val nearestDue = findNearestDueDate(txDate, debt.dueDayOfMonth)
                    debtRepo.payDebt(debtId, amount, targetDate = nearestDue, currentDate = txDate)
                } else {
                    debtRepo.payDebt(debtId, amount)
                }
            } else {
                debtRepo.payDebt(debtId, amount)
            }
        }
    }

    private fun findNearestDueDate(referenceDate: LocalDate, dueDayOfMonth: Int): LocalDate {
        val candidateMonths = listOf(
            YearMonth.from(referenceDate).minusMonths(1),
            YearMonth.from(referenceDate),
            YearMonth.from(referenceDate).plusMonths(1)
        )
        return candidateMonths.map { ym ->
            ym.atDay(minOf(dueDayOfMonth, ym.lengthOfMonth()))
        }.minByOrNull { kotlin.math.abs(ChronoUnit.DAYS.between(referenceDate, it)) } ?: referenceDate
    }

    private data class TransactionFilterSnapshot(
        val transactions: List<Transaction>,
        val filteredTransactions: List<Transaction>,
        val searchQuery: String,
        val selectedCategory: String?,
        val qualifiedSpendingTotal: Double
    )
}
