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
import com.example.financehome.data.repository.ObligationTransactionSyncHelper
import com.example.financehome.data.repository.ReceiptRepository
import com.example.financehome.data.repository.TransactionRepository
import com.example.financehome.data.repository.TravelRepository
import com.example.financehome.domain.DateRangeHelper
import com.example.financehome.domain.MerchantNormalizer
import com.example.financehome.domain.PaycheckConfig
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
    private val selectedDateFilter = MutableStateFlow(TransactionDateFilter.ALL)
    private val selectedTypeFilter = MutableStateFlow(TransactionTypeFilter.ALL)

    private val filteredFlow = combine<Any?, TransactionFilterSnapshot>(
        transactionRepo.getAllTransactions(),
        searchQuery,
        selectedCategory,
        selectedDateFilter,
        selectedTypeFilter,
        billRepo.paycheckConfig
    ) { args ->
        @Suppress("UNCHECKED_CAST")
        val list = args[0] as List<Transaction>
        val query = args[1] as String
        val category = args[2] as String?
        val dateFilter = args[3] as TransactionDateFilter
        val typeFilter = args[4] as TransactionTypeFilter
        val paycheckConfig = args[5] as PaycheckConfig

        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val anchorPay = LocalDate.ofEpochDay(paycheckConfig.anchorPayDateEpochDay)
        val cycleRange = DateRangeHelper.getPayPeriodRange(anchorPay, paycheckConfig.frequency, today)
        val cycleStartMs = cycleRange.startDate.atStartOfDay(zone).toInstant().toEpochMilli()
        val cycleEndMs = cycleRange.endDate.atStartOfDay(zone).toInstant().toEpochMilli()
        val ymNow = YearMonth.from(today)
        val monthStartMs = ymNow.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val monthEndMs = ymNow.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()

        val filtered = list.filter { item ->
            try {
                val merch = item.merchant
                val cat = item.category
                val note = item.notes.orEmpty()
                val matchesQuery = query.isBlank() ||
                    merch.contains(query, ignoreCase = true) ||
                    cat.contains(query, ignoreCase = true) ||
                    note.contains(query, ignoreCase = true) ||
                    (item.yardNumber?.contains(query, ignoreCase = true) == true)
                val matchesCategory = category == null || cat.equals(category, ignoreCase = true)
                val matchesDate = when (dateFilter) {
                    TransactionDateFilter.ALL -> true
                    TransactionDateFilter.THIS_CYCLE -> item.timestampMillis in cycleStartMs until cycleEndMs
                    TransactionDateFilter.THIS_MONTH -> item.timestampMillis in monthStartMs until monthEndMs
                }
                val matchesType = when (typeFilter) {
                    TransactionTypeFilter.ALL -> true
                    TransactionTypeFilter.DEBIT -> item.type == TransactionType.DEBIT
                    TransactionTypeFilter.CREDIT -> item.type == TransactionType.CREDIT
                    TransactionTypeFilter.REIMBURSABLE -> item.isReimbursable || !item.linkedTravelExpenseId.isNullOrBlank()
                }
                matchesQuery && matchesCategory && matchesDate && matchesType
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
            selectedDateFilter = dateFilter,
            selectedTypeFilter = typeFilter,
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
                selectedDateFilter = filterSnap.selectedDateFilter,
                selectedTypeFilter = filterSnap.selectedTypeFilter,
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
            is TransactionsUiEvent.SelectDateFilter -> selectedDateFilter.value = event.filter
            is TransactionsUiEvent.SelectTypeFilter -> selectedTypeFilter.value = event.filter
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
                ObligationTransactionSyncHelper.deleteTransactionAndRollback(
                    transaction = event.transaction,
                    transactionRepo = transactionRepo,
                    billRepo = billRepo,
                    debtRepo = debtRepo
                )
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
            is TransactionsUiEvent.LinkTransactionToBill -> viewModelScope.launch {
                ObligationTransactionSyncHelper.linkTransactionToBill(
                    transactionId = event.transactionId,
                    billId = event.billId,
                    transactionRepo = transactionRepo,
                    billRepo = billRepo
                )
            }
            is TransactionsUiEvent.LinkTransactionToDebt -> viewModelScope.launch {
                ObligationTransactionSyncHelper.linkTransactionToDebt(
                    transactionId = event.transactionId,
                    debtId = event.debtId,
                    amount = event.amount,
                    transactionRepo = transactionRepo,
                    billRepo = billRepo,
                    debtRepo = debtRepo
                )
            }
            is TransactionsUiEvent.UnlinkTransactionObligation -> viewModelScope.launch {
                ObligationTransactionSyncHelper.unlinkTransactionObligation(
                    transactionId = event.transactionId,
                    transactionRepo = transactionRepo,
                    billRepo = billRepo,
                    debtRepo = debtRepo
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
                    val nearestDue = bill.findNearestDueDate(txDate)
                        ?: ObligationTransactionSyncHelper.findNearestDueDate(txDate, bill.dueDayOfMonth)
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
                    val nearestDue = ObligationTransactionSyncHelper.findNearestDueDate(txDate, debt.dueDayOfMonth)
                    debtRepo.payDebt(event.linkedDebtId, event.amount, targetDate = nearestDue, currentDate = txDate)
                } else {
                    debtRepo.payDebt(event.linkedDebtId, event.amount)
                }
            }
        }
    }

    private data class TransactionFilterSnapshot(
        val transactions: List<Transaction>,
        val filteredTransactions: List<Transaction>,
        val searchQuery: String,
        val selectedCategory: String?,
        val selectedDateFilter: TransactionDateFilter,
        val selectedTypeFilter: TransactionTypeFilter,
        val qualifiedSpendingTotal: Double
    )
}
