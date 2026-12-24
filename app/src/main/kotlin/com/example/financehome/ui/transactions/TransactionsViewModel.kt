/**
 * WHAT THIS FILE IS:
 * The "brain" (ViewModel) behind the Transactions tab, Add Transaction screen, and Transaction Detail sheet.
 * It keeps the screen up-to-date whenever saved transactions, bills, debts, receipts, or travel expenses change.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Reads live data from `TransactionRepository`, `BillRepository`, `DebtRepository`, `ReceiptRepository`,
 *   and `TravelRepository`.
 * - Coordinates `ObligationTransactionSyncHelper` so that linking, unlinking, or deleting a transaction
 *   automatically marks the matching Bill occurrence paid (or rolls it back) and updates the Debt balance
 *   and `BillOccurrenceDao` / `DebtRepository` in sync.
 * - Coordinates `TravelRepository` (`updateTransactionWithTravelSync`, `syncTransactionReimbursableFlag`,
 *   `setTransactionReimbursementStatus`, `updateExpenseReceiptUri`) so edits to a work-travel transaction or
 *   its receipt photo stay mirrored in the Travel Reimbursements tab.
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to tweak: default fallback strings like `"Uncategorized"` or `"Work Trip"`.
 * - Leave alone: the `combine(...)` pipeline, `ObligationTransactionSyncHelper` calls, and `travelRepo`
 *   sync calls—changing those can make Bills, Debts, Receipts, and Travel fall out of sync.
 */
package com.example.financehome.ui.transactions

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.financehome.data.model.ReceiptItem
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionSource
import com.example.financehome.data.model.TransactionType
import com.example.financehome.data.repository.BillRepository
import com.example.financehome.data.repository.CustomCategoryRepository
import com.example.financehome.data.repository.DebtRepository
import com.example.financehome.data.repository.ObligationTransactionSyncHelper
import com.example.financehome.data.repository.ReceiptRepository
import com.example.financehome.data.repository.TransactionRepository
import com.example.financehome.data.repository.TravelRepository
import com.example.financehome.domain.CategoryCatalog
import com.example.financehome.domain.CustomCategory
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

/**
 * Hilt-managed ViewModel for all transaction list, detail, receipt, and bill/debt/travel sync actions.
 */
@HiltViewModel
class TransactionsViewModel @Inject constructor(
    private val transactionRepo: TransactionRepository,
    private val receiptRepo: ReceiptRepository,
    private val billRepo: BillRepository,
    private val debtRepo: DebtRepository,
    private val travelRepo: TravelRepository,
    private val customCategoryRepo: CustomCategoryRepository
) : ViewModel() {

    // Temporary in-memory UI states (live filters + receipt OCR progress flag).
    private val isScanningReceipt = MutableStateFlow(false)
    private val searchQuery = MutableStateFlow("")
    private val selectedCategory = MutableStateFlow<String?>(null)
    private val selectedDateFilter = MutableStateFlow(TransactionDateFilter.ALL)
    private val selectedTypeFilter = MutableStateFlow(TransactionTypeFilter.ALL)

    // Combines all saved transactions with the current search text, category, date window, type filter,
    // and paycheck settings so the list re-filters automatically whenever any of them changes.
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

        // Convert the current pay cycle and calendar month into millisecond boundaries for fast timestamp checks.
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
        // Sum only genuine spending (excluding internal transfers, refunds, and work-reimbursable items).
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

    // Combines available travel trip names and yard numbers so detail sheets can offer 1-tap chips.
    private val travelMetadataFlow = combine(
        travelRepo.refundableExpenses,
        travelRepo.travelInfoRecords
    ) { expenses, infoRecords ->
        val tripNames = (expenses.map { it.tripName.trim() } + infoRecords.mapNotNull { it.tripName?.trim() })
            .filter { it.isNotBlank() }
            .distinct()
        val yards = (expenses.mapNotNull { it.yardNumber?.trim() } + infoRecords.mapNotNull { it.yardNumber?.trim() })
            .filter { it.isNotBlank() }
            .distinct()
        val tripByExpenseId = expenses.associateBy({ it.id }, { it.tripName })
        val tripByTxId = buildMap<String, String> {
            expenses.forEach { exp ->
                exp.linkedTransactionId?.let { txId -> put(txId, exp.tripName) }
            }
        }
        TravelMetadataSnapshot(
            availableTripNames = tripNames,
            availableYardNumbers = yards,
            tripNameByExpenseId = tripByExpenseId,
            tripNameByTransactionId = tripByTxId
        )
    }

    /**
     * Public `StateFlow` watched by the UI screens.
     * Merges the filtered transactions with live Bills, Debts, Travel metadata, and scanning state.
     * `flowOn(Dispatchers.Default)` runs filtering off the main UI thread so scrolling stays smooth.
     */
    val uiState: StateFlow<TransactionsUiState> =
        combine(
            filteredFlow,
            combine(billRepo.getAllBills(), debtRepo.getAllDebts()) { bills, debts -> bills to debts },
            customCategoryRepo.customCategories,
            travelMetadataFlow,
            isScanningReceipt
        ) { filterSnap, obligationsPair, customCats, travelMeta, scanning ->
            val (bills, debts) = obligationsPair
            val debtsById = debts.associateBy { it.id }
            val qualifiedTotal = try {
                filterSnap.filteredTransactions.filter { it.isQualifiedSpending(debtsById) }.sumOf { it.amount }
            } catch (_: Throwable) {
                filterSnap.qualifiedSpendingTotal
            }
            val mergedCategories = CategoryCatalog.mergeCategoryNames(
                predefined = PREDEFINED_CATEGORIES,
                customCategories = customCats,
                extraNames = filterSnap.transactions.map { it.category }
            )
            val resolvedTripByTxId = buildMap {
                putAll(travelMeta.tripNameByTransactionId)
                filterSnap.transactions.forEach { tx ->
                    tx.linkedTravelExpenseId?.let { expId ->
                        travelMeta.tripNameByExpenseId[expId]?.let { putIfAbsent(tx.id, it) }
                    }
                }
            }
            TransactionsUiState(
                transactions = filterSnap.transactions,
                filteredTransactions = filterSnap.filteredTransactions,
                bills = bills,
                debts = debts,
                searchQuery = filterSnap.searchQuery,
                selectedCategory = filterSnap.selectedCategory,
                selectedDateFilter = filterSnap.selectedDateFilter,
                selectedTypeFilter = filterSnap.selectedTypeFilter,
                qualifiedSpendingTotal = qualifiedTotal,
                customCategories = customCats,
                availableCategories = mergedCategories,
                availableTripNames = travelMeta.availableTripNames,
                availableYardNumbers = travelMeta.availableYardNumbers,
                tripNameByTransactionId = resolvedTripByTxId,
                isScanningReceipt = scanning
            )
        }
            .flowOn(Dispatchers.Default)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = TransactionsUiState()
            )

    /**
     * Central event router called by the UI whenever the user searches, filters, edits,
     * attaches a receipt, or links/unlinks a Bill, Debt, or Travel expense.
     */
    fun onEvent(event: TransactionsUiEvent) {
        when (event) {
            is TransactionsUiEvent.UpdateSearchQuery -> searchQuery.value = event.query
            is TransactionsUiEvent.SelectCategory -> {
                selectedCategory.value = if (selectedCategory.value == event.category) null else event.category
            }
            is TransactionsUiEvent.SelectDateFilter -> selectedDateFilter.value = event.filter
            is TransactionsUiEvent.SelectTypeFilter -> selectedTypeFilter.value = event.filter
            TransactionsUiEvent.ClearAllFilters -> {
                searchQuery.value = ""
                selectedCategory.value = null
                selectedDateFilter.value = TransactionDateFilter.ALL
                selectedTypeFilter.value = TransactionTypeFilter.ALL
            }
            is TransactionsUiEvent.ApplyDrillDownFilter -> {
                selectedCategory.value = event.category
                searchQuery.value = event.searchQuery
                selectedDateFilter.value = TransactionDateFilter.ALL
                selectedTypeFilter.value = TransactionTypeFilter.ALL
            }
            is TransactionsUiEvent.UpdateTransactionCategory -> viewModelScope.launch {
                val updated = event.transaction.copy(category = event.newCategory)
                // Updates both the Transaction row and any linked TravelExpense row.
                travelRepo.updateTransactionWithTravelSync(updated)
            }
            is TransactionsUiEvent.UpdateTransactionDetails -> viewModelScope.launch {
                // Keeps merchant, amount, date, category, yard, and notes synced with Travel if linked.
                travelRepo.updateTransactionWithTravelSync(event.transaction)
            }
            is TransactionsUiEvent.ToggleDiscretionary -> viewModelScope.launch {
                transactionRepo.updateTransaction(event.transaction.copy(isDiscretionary = event.isDiscretionary))
            }
            is TransactionsUiEvent.ToggleReimbursable -> viewModelScope.launch {
                // Creates or removes a linked TravelExpense entry when the user flips "Refundable Work Expense".
                travelRepo.syncTransactionReimbursableFlag(event.transaction, event.isReimbursable)
            }
            is TransactionsUiEvent.SetReimbursementStatus -> viewModelScope.launch {
                // Updates PENDING / SUBMITTED / REIMBURSED on both the transaction and its linked TravelExpense,
                // crediting Bank Balance automatically (deduplicated) when marked REIMBURSED.
                travelRepo.setTransactionReimbursementStatus(
                    transaction = event.transaction,
                    newStatus = event.newStatus,
                    alsoLogReimbursementCredit = (event.newStatus == com.example.financehome.domain.RefundableStatus.REIMBURSED)
                )
            }
            is TransactionsUiEvent.UpdateTransactionTravelMetadata -> viewModelScope.launch {
                // Updates Deployment / Trip Name and Yard Number on both Transaction and TravelExpense.
                travelRepo.updateTransactionTravelMetadata(
                    transaction = event.transaction,
                    tripName = event.tripName,
                    yardNumber = event.yardNumber
                )
            }
            is TransactionsUiEvent.DeleteTransaction -> viewModelScope.launch {
                // Uses ObligationTransactionSyncHelper so deleting a transaction also rolls back any linked
                // bill payment occurrence or restores the linked debt balance before removing the row.
                billRepo.removeBalanceIncludedTransactionId(event.transaction.id)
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
                    // Runs ML Kit OCR on the receipt photo and saves extracted line items to Room.
                    val parsed = receiptRepo.processAndAttachReceipt(event.imageUriString, event.transactionId)
                    // If this transaction is linked to a work travel expense, mirror the receipt photo there too.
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
                // Also clear the receipt URI on the linked TravelExpense if one exists.
                if (linkedExpenseId != null) {
                    travelRepo.updateExpenseReceiptUri(linkedExpenseId, null, hasItemizedReceipt = false)
                }
            }
            is TransactionsUiEvent.LinkTransactionToBill -> viewModelScope.launch {
                // Tags the transaction to the Bill, learns a merchant rule, and marks the nearest bill due occurrence paid.
                ObligationTransactionSyncHelper.linkTransactionToBill(
                    transactionId = event.transactionId,
                    billId = event.billId,
                    transactionRepo = transactionRepo,
                    billRepo = billRepo,
                    feeAmount = event.feeAmount
                )
            }
            is TransactionsUiEvent.LinkTransactionToDebt -> viewModelScope.launch {
                // Tags the transaction to the Debt, learns a merchant rule, and subtracts the payment from the debt balance.
                ObligationTransactionSyncHelper.linkTransactionToDebt(
                    transactionId = event.transactionId,
                    debtId = event.debtId,
                    amount = event.amount,
                    transactionRepo = transactionRepo,
                    billRepo = billRepo,
                    debtRepo = debtRepo,
                    feeAmount = event.feeAmount
                )
            }
            is TransactionsUiEvent.UnlinkTransactionObligation -> viewModelScope.launch {
                // Unlinks the Bill or Debt and reverses the paid status / debt balance change.
                ObligationTransactionSyncHelper.unlinkTransactionObligation(
                    transactionId = event.transactionId,
                    transactionRepo = transactionRepo,
                    billRepo = billRepo,
                    debtRepo = debtRepo
                )
            }
            is TransactionsUiEvent.AddCustomCategory -> {
                customCategoryRepo.addCategory(
                    name = event.name,
                    icon = event.icon,
                    defaultIsDiscretionary = event.defaultIsDiscretionary
                )
            }
            is TransactionsUiEvent.DeleteCustomCategory -> {
                customCategoryRepo.deleteCategory(event.name)
                if (selectedCategory.value.equals(event.name, ignoreCase = true)) {
                    selectedCategory.value = null
                }
            }
        }
    }

    /** Returns a live stream (`Flow`) of itemized receipt lines belonging to a specific transaction. */
    fun getReceiptItems(transactionId: String): Flow<List<ReceiptItem>> =
        receiptRepo.getReceiptItems(transactionId)

    /** Asks `ReceiptRepository` to create a temporary image file + `content:` URI for the Android camera. */
    fun createReceiptCaptureFile(): Pair<File, Uri> =
        receiptRepo.createReceiptCaptureFile()

    /** Copies a gallery-picked image into the app's private storage so it won't disappear if deleted from Photos. */
    suspend fun savePickedImageToInternalStorage(uri: Uri): String =
        receiptRepo.savePickedImageToInternalStorage(uri)

    /** Runs ML Kit receipt text extraction on an image without yet saving it to a transaction (used on Add Transaction). */
    suspend fun scanReceiptOnly(imageUriString: String): ParsedReceipt =
        receiptRepo.parseReceiptFromUri(imageUriString)

    /**
     * Inserts a brand-new transaction from `AddTransactionScreen` and keeps three other areas in sync:
     * 1. If marked as a refundable work expense, creates a matching `TravelExpense` via `travelRepo`.
     * 2. If receipt items were scanned, saves them linked to this new transaction's `id`.
     * 3. If tagged to a Bill or Debt, saves a merchant matching rule and marks that Bill occurrence paid
     *    or subtracts the payment from the Debt balance.
     */
    private fun addTransactionWithReceiptInternal(event: TransactionsUiEvent.AddTransactionWithReceipt) {
        viewModelScope.launch {
            val transactionId = UUID.randomUUID().toString()
            // Only outgoing expenses (DEBIT) can be work-reimbursable.
            val effectiveReimbursable = event.isReimbursable && event.type == TransactionType.DEBIT
            val cleanYard = event.yardNumber?.trim()?.ifEmpty { null }?.takeIf { effectiveReimbursable }
            val transaction = Transaction(
                id = transactionId,
                amount = event.amount,
                merchant = event.merchant.trim(),
                category = event.category.trim().ifEmpty { "Uncategorized" },
                type = event.type,
                source = TransactionSource.MANUAL,
                timestampMillis = event.timestampMillis ?: System.currentTimeMillis(),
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
            if (event.includeInBalance && transaction.timestampMillis <= billRepo.cashBufferState.value.anchorTimestampMillis) {
                billRepo.addBalanceIncludedTransactionId(transactionId)
            }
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

            val txDate = java.time.Instant.ofEpochMilli(transaction.timestampMillis)
                .atZone(java.time.ZoneId.systemDefault())
                .toLocalDate()
            if (event.linkedBillId != null) {
                // Teach the app that future transactions from this normalized merchant belong to this bill.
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
                if (event.feeAmount > 0.005) {
                    ObligationTransactionSyncHelper.insertPaymentFeeTransaction(
                        transactionRepo = transactionRepo,
                        obligationName = bill?.name ?: event.merchant,
                        principalAmount = event.amount,
                        feeAmount = event.feeAmount,
                        timestampMillis = transaction.timestampMillis
                    )
                }
            } else if (event.linkedDebtId != null) {
                // Teach the app that future transactions from this normalized merchant pay down this debt.
                val normalized = MerchantNormalizer.normalize(event.merchant)
                if (normalized.isNotEmpty()) {
                    billRepo.saveMerchantRule(normalized, event.linkedDebtId, isDebt = true)
                }
                val debt = debtRepo.getDebtById(event.linkedDebtId)
                if (debt != null) {
                    val targetDue = ObligationTransactionSyncHelper.resolveDebtTargetDueDate(debt, txDate)
                    debtRepo.payDebt(event.linkedDebtId, event.amount, targetDate = targetDue, currentDate = LocalDate.now())
                } else {
                    debtRepo.payDebt(event.linkedDebtId, event.amount)
                }
                if (event.feeAmount > 0.005) {
                    ObligationTransactionSyncHelper.insertPaymentFeeTransaction(
                        transactionRepo = transactionRepo,
                        obligationName = debt?.name ?: event.merchant,
                        principalAmount = event.amount,
                        feeAmount = event.feeAmount,
                        timestampMillis = transaction.timestampMillis
                    )
                }
            }
        }
    }

    /** Internal bundle holding the latest filtered transactions and filter values before Bills/Debts are combined in. */
    private data class TransactionFilterSnapshot(
        val transactions: List<Transaction>,
        val filteredTransactions: List<Transaction>,
        val searchQuery: String,
        val selectedCategory: String?,
        val selectedDateFilter: TransactionDateFilter,
        val selectedTypeFilter: TransactionTypeFilter,
        val qualifiedSpendingTotal: Double
    )

    /** Internal bundle holding available travel trips, yards, and transaction-to-trip mappings. */
    private data class TravelMetadataSnapshot(
        val availableTripNames: List<String>,
        val availableYardNumbers: List<String>,
        val tripNameByExpenseId: Map<String, String>,
        val tripNameByTransactionId: Map<String, String>
    )
}
