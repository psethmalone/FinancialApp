/**
 * What this file is:
 * This is the "brain" (ViewModel) for the Work Travel Hub (`TravelScreen`). It collects saved
 * travel weeks, refundable expenses, Travel Vault booking records, bank transactions, and paycheck
 * schedule settings, runs all travel pay & linking math in the background, and exposes a single
 * live `TravelUiState` to the screen.
 *
 * How it connects to the rest of the app:
 * - Talks to `TravelRepository` to read/save travel weeks, refundable expenses, and Travel Vault info.
 * - Talks to `ReceiptRepository` to save receipt photos, run OCR receipt scanning, and edit receipt line items.
 * - Talks to `BillRepository` (`billRepo.paycheckConfig`) so travel weeks are automatically grouped into
 *   your Active Pay Period vs archived Pay Period History.
 * - Calls `TravelCalculator` (domain layer) for per-diem & weekly bonus math, pay-period partitioning,
 *   and deployment-linked Travel Vault receipt filtering.
 *
 * Safe for beginners to edit vs leave alone:
 * - Safe to edit: small limits like `.take(40)` (how many candidate bank debits appear in the link picker)
 *   or `.coerceIn(0, 7)` / `.coerceIn(1, 7)` if days-per-week bounds ever changed.
 * - Leave alone: `combine(...)` streams, `StateFlow` setup, `attachReceiptInternal`, and
 *   `DeleteRefundableExpense` logic (which carefully protects linked bank transactions and their receipts).
 */
package com.example.financehome.ui.travel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.financehome.data.model.ReceiptItem
import com.example.financehome.data.model.RefundableExpenseEntity
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionType
import com.example.financehome.data.model.TravelInfoRecordEntity
import com.example.financehome.data.repository.BillRepository
import com.example.financehome.data.repository.ReceiptRepository
import com.example.financehome.data.repository.TravelRepository
import com.example.financehome.domain.PaycheckConfig
import com.example.financehome.domain.RefundableStatus
import com.example.financehome.domain.TravelCalculator
import com.example.financehome.domain.TravelInfoType
import com.example.financehome.domain.TravelPayConfig
import com.example.financehome.service.ParsedReceipt
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/**
 * ViewModel for the Work Travel Hub (`TravelScreen`).
 * Uses a primary private constructor so production builds inject `BillRepository`'s live paycheck
 * schedule via Hilt (`@Inject constructor`), while tests can construct it without `BillRepository`.
 */
@HiltViewModel
class TravelViewModel private constructor(
    private val travelRepo: TravelRepository,
    private val receiptRepo: ReceiptRepository,
    private val paycheckConfigFlow: Flow<PaycheckConfig>
) : ViewModel() {

    // Main constructor used automatically by Android/Hilt dependency injection.
    @Inject
    constructor(
        travelRepo: TravelRepository,
        receiptRepo: ReceiptRepository,
        billRepo: BillRepository
    ) : this(travelRepo, receiptRepo, billRepo.paycheckConfig)

    // Convenience constructor using default PaycheckConfig (used mainly in unit tests).
    constructor(
        travelRepo: TravelRepository,
        receiptRepo: ReceiptRepository
    ) : this(travelRepo, receiptRepo, flowOf(PaycheckConfig()))

    // Temporary UI state held in memory while the Travel Hub is open (search text, category chip, OCR spinner).
    private val infoSearchQuery = MutableStateFlow("")
    private val selectedInfoType = MutableStateFlow<TravelInfoType?>(null)
    private val isScanningReceipt = MutableStateFlow(false)

    // Bundles search text, type chip, unfiltered Vault records, and filtered Vault records in one flow.
    private data class VaultRecordsSnapshot(
        val query: String,
        val typeFilter: TravelInfoType?,
        val allRecords: List<TravelInfoRecordEntity>,
        val filteredRecords: List<TravelInfoRecordEntity>
    )

    // Live-filters Travel Vault cards whenever saved records, the search box, or the type chip changes.
    // Searches across title, provider, confirmation/PNR, ticket/KTN, date, details, deployment name, Yard #, and notes.
    private val recordsFilterFlow = combine(
        travelRepo.travelInfoRecords,
        infoSearchQuery,
        selectedInfoType
    ) { records, query, typeFilter ->
        val trimmed = query.trim()
        val filtered = records.filter { rec ->
            val matchesType = typeFilter == null || TravelInfoType.fromString(rec.recordType) == typeFilter
            val matchesQuery = trimmed.isBlank() ||
                rec.title.contains(trimmed, ignoreCase = true) ||
                rec.providerName.contains(trimmed, ignoreCase = true) ||
                rec.confirmationCode.contains(trimmed, ignoreCase = true) ||
                rec.ticketNumber.contains(trimmed, ignoreCase = true) ||
                rec.travelDateText.contains(trimmed, ignoreCase = true) ||
                rec.secondaryDetails.contains(trimmed, ignoreCase = true) ||
                (rec.tripName?.contains(trimmed, ignoreCase = true) == true) ||
                (rec.yardNumber?.contains(trimmed, ignoreCase = true) == true) ||
                (rec.notes?.contains(trimmed, ignoreCase = true) == true)
            matchesType && matchesQuery
        }
        VaultRecordsSnapshot(
            query = query,
            typeFilter = typeFilter,
            allRecords = records,
            filteredRecords = filtered
        )
    }

    // Pairs your default travel pay rates with your biweekly paycheck schedule.
    private val configsFlow = combine(
        travelRepo.travelPayConfig,
        paycheckConfigFlow
    ) { travelCfg, payCfg ->
        travelCfg to payCfg
    }

    // Bundles bank transactions, work-tagged transactions, and the OCR loading flag so the main `combine` fits 5 inputs.
    private val transactionsGroupFlow = combine(
        travelRepo.allTransactions,
        travelRepo.reimbursableTransactions,
        isScanningReceipt
    ) { allTxs, reimbTxs, scanning ->
        Triple(allTxs, reimbTxs, scanning)
    }

    /**
     * Master live `StateFlow` observed by `TravelScreen`.
     * Whenever any saved week, expense, receipt, bank transaction, or Travel Vault card changes in
     * Room storage, this block automatically recalculates everything on a background thread (`Dispatchers.Default`).
     */
    val uiState: StateFlow<TravelUiState> =
        combine(
            configsFlow,
            travelRepo.travelWeeks,
            travelRepo.refundableExpenses,
            recordsFilterFlow,
            transactionsGroupFlow
        ) { configPair, weeks, expenses, recordState, txGroup ->
            val (config, payConfig) = configPair
            // Compute top-bar totals (active extra pay, active days out, pending/reimbursed refund totals).
            val summary = TravelCalculator.summarize(weeks, expenses, payConfig)
            // Split travel weeks into the current Active Work Pay Period vs archived Pay Period History.
            val schedulePartition = TravelCalculator.partitionWeeksByPayPeriod(weeks, payConfig)
            val (allTxs, reimbTxs, scanning) = txGroup
            // Build fast lookup maps so each refundable expense knows its linked bank transaction (if any).
            val txById = allTxs.associateBy { it.id }
            val linkedExpenseIds = expenses.mapNotNull { it.linkedTransactionId }.toSet()
            val linkedMap = expenses.mapNotNull { exp ->
                exp.linkedTransactionId?.let { txId -> txById[txId]?.let { exp.id to it } }
            }.toMap()
            // For every Travel Vault card (even when search-filtered), find qualifying receipt-backed expenses
            // matching its Deployment Name or Yard #.
            val vaultExpensesMap = recordState.allRecords.associate { rec ->
                rec.id to TravelCalculator.filterReceiptedVaultExpenses(rec, expenses, linkedMap)
            }
            // Work-tagged bank debits that don't yet have a refundable trip container.
            val unlinkedReimb = reimbTxs.filter { tx ->
                tx.type == TransactionType.DEBIT &&
                    tx.linkedTravelExpenseId == null &&
                    !linkedExpenseIds.contains(tx.id)
            }
            // Up to 40 recent unlinked debit transactions that can be manually linked to a refundable expense.
            val candidateDebits = allTxs.filter { tx ->
                tx.type == TransactionType.DEBIT && !linkedExpenseIds.contains(tx.id)
            }.take(40)

            TravelUiState(
                travelPayConfig = config,
                paycheckConfig = payConfig,
                summary = summary,
                weekBreakdowns = weeks.map { TravelCalculator.calculateWeekBreakdown(it) },
                schedulePartition = schedulePartition,
                refundableExpenses = expenses,
                reimbursableTransactions = reimbTxs,
                unlinkedReimbursableTransactions = unlinkedReimb,
                candidateTransactionsForLinking = candidateDebits,
                linkedTransactionsByExpenseId = linkedMap,
                vaultExpensesByRecordId = vaultExpensesMap,
                isScanningReceipt = scanning,
                infoSearchQuery = recordState.query,
                selectedInfoType = recordState.typeFilter,
                allInfoRecords = recordState.allRecords,
                filteredInfoRecords = recordState.filteredRecords
            )
        }
            .flowOn(Dispatchers.Default)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = TravelUiState()
            )

    /** Creates a temporary image file + URI so the phone camera can save a snapped receipt photo. */
    fun createReceiptCaptureFile(): Pair<File, Uri> = receiptRepo.createReceiptCaptureFile()

    /** Copies a photo chosen from the phone's gallery into private app storage (`suspend` = background work). */
    suspend fun savePickedImageToInternalStorage(uri: Uri): String = receiptRepo.savePickedImageToInternalStorage(uri)

    /** Runs OCR text recognition on a receipt photo before the expense is saved (to pre-fill merchant & amount). */
    suspend fun scanReceiptOnly(imageUriString: String): ParsedReceipt =
        receiptRepo.parseReceiptFromUri(imageUriString)

    /** Streams itemized receipt line items if this expense is linked to a bank transaction. */
    fun getReceiptItemsForExpense(expense: RefundableExpenseEntity): Flow<List<ReceiptItem>> {
        val txId = expense.linkedTransactionId ?: return flowOf(emptyList())
        return receiptRepo.getReceiptItems(txId)
    }

    /**
     * Attaches a receipt photo to an expense and scans it with OCR.
     * If the expense has a linked bank transaction, `processAndAttachReceipt` also saves the parsed
     * line items onto that bank transaction so both screens stay in sync; otherwise it only parses
     * the image and stores the photo URI on the travel expense.
     */
    private suspend fun attachReceiptInternal(
        expenseId: String,
        linkedTransactionId: String?,
        imageUriString: String
    ): ParsedReceipt {
        val parsed = if (linkedTransactionId != null) {
            receiptRepo.processAndAttachReceipt(imageUriString, linkedTransactionId)
        } else {
            receiptRepo.parseReceiptFromUri(imageUriString)
        }
        travelRepo.updateExpenseReceiptUri(
            expenseId = expenseId,
            uriString = imageUriString,
            hasItemizedReceipt = linkedTransactionId != null && parsed.items.isNotEmpty()
        )
        return parsed
    }

    /**
     * Handles every `TravelUiEvent` sent by `TravelScreen`.
     * Database and OCR operations run inside `viewModelScope.launch` so they execute off the UI thread.
     */
    fun onEvent(event: TravelUiEvent) {
        when (event) {
            is TravelUiEvent.UpdateInfoSearchQuery -> infoSearchQuery.value = event.query
            is TravelUiEvent.SelectInfoType -> selectedInfoType.value = event.type
            // Save updated default per diem, Business/CAT bonus rates, and bonus growth formula.
            is TravelUiEvent.UpdateDefaultConfig -> {
                travelRepo.updateTravelPayConfig(
                    TravelPayConfig(
                        dailyPerDiemRate = maxOf(0.0, event.dailyPerDiemRate),
                        weeklyBonusRate = maxOf(0.0, event.weeklyBonusRate),
                        bonusMode = event.bonusMode,
                        targetDaysForFullBonus = event.targetDaysForFullBonus.coerceIn(1, 7),
                        includeActiveTravelIncomeInPaycheck = event.includeActiveInPaycheck,
                        catSupportWeeklyBonus = maxOf(0.0, event.catSupportWeeklyBonus)
                    )
                )
            }
            // Create or update a travel week, reading the current PaycheckConfig so the week gets tagged to the right pay period.
            is TravelUiEvent.SaveTravelWeek -> viewModelScope.launch {
                val activePayConfig = paycheckConfigFlow.first()
                travelRepo.saveTravelWeek(
                    id = event.id,
                    weekStartDate = event.weekStartDate,
                    daysOut = event.daysOut,
                    perDiemDailyRate = event.perDiemDailyRate,
                    weeklyBonusRate = event.weeklyBonusRate,
                    bonusMode = event.bonusMode,
                    targetDaysForFullBonus = event.targetDaysForFullBonus,
                    bonusOverrideAmount = event.bonusOverrideAmount,
                    isIncludedInPaycheck = event.isIncludedInPaycheck,
                    isPaidOut = event.isPaidOut,
                    notes = event.notes,
                    paycheckConfig = activePayConfig,
                    isCatSupport = event.isCatSupport,
                    autoIncrementDays = event.autoIncrementDays,
                    tripStartDate = event.tripStartDate
                )
            }
            // Adjust days out via the +/- buttons on a week card (from today's effective days out) and pause auto-increment.
            is TravelUiEvent.AdjustWeekDaysOut -> viewModelScope.launch {
                val effectiveDays = TravelCalculator.resolveEffectiveDaysOut(event.week)
                travelRepo.updateWeekDaysOut(event.week, (effectiveDays + event.delta).coerceIn(0, 7))
            }
            // Toggle automatic +1 day/day counting on an active travel week.
            is TravelUiEvent.ToggleWeekAutoIncrement -> viewModelScope.launch {
                travelRepo.toggleWeekAutoIncrement(event.week)
            }
            // Toggle strictly this week between Business Support and CAT Support weekly bonus rates.
            is TravelUiEvent.ToggleWeekCatSupport -> viewModelScope.launch {
                travelRepo.toggleWeekCatSupport(event.week)
            }
            is TravelUiEvent.ToggleWeekPaidOut -> viewModelScope.launch {
                travelRepo.toggleWeekPaidOut(event.week)
            }
            is TravelUiEvent.ToggleWeekIncludedInPaycheck -> viewModelScope.launch {
                travelRepo.toggleWeekIncludedInPaycheck(event.week)
            }
            is TravelUiEvent.DeleteTravelWeek -> viewModelScope.launch {
                travelRepo.deleteTravelWeek(event.week)
            }
            // Save a new refundable expense (optionally creating a linked bank transaction) and OCR-scan any attached receipt.
            is TravelUiEvent.AddRefundableExpense -> viewModelScope.launch {
                val created = travelRepo.addRefundableExpense(
                    merchant = event.merchant,
                    amount = event.amount,
                    category = event.category,
                    tripName = event.tripName,
                    notes = event.notes,
                    alsoLogBankTransaction = event.alsoLogBankTransaction,
                    receiptImageUri = event.receiptImageUri,
                    yardNumber = event.yardNumber,
                    confirmationCode = event.confirmationCode,
                    ticketNumber = event.ticketNumber
                )
                if (!event.receiptImageUri.isNullOrBlank()) {
                    isScanningReceipt.value = true
                    try {
                        attachReceiptInternal(created.id, created.linkedTransactionId, event.receiptImageUri)
                    } catch (_: Exception) {
                    } finally {
                        isScanningReceipt.value = false
                    }
                }
            }
            // Bidirectional edit: updates the travel expense AND propagates merchant, amount, category, date, and Yard # to any linked bank transaction.
            is TravelUiEvent.UpdateRefundableExpenseDetails -> viewModelScope.launch {
                travelRepo.updateRefundableExpenseDetails(
                    expense = event.expense,
                    tripName = event.tripName,
                    yardNumber = event.yardNumber,
                    notes = event.notes,
                    confirmationCode = event.confirmationCode,
                    ticketNumber = event.ticketNumber,
                    merchant = event.merchant,
                    amount = event.amount,
                    category = event.category,
                    expenseDateMillis = event.expenseDateMillis
                )
            }
            is TravelUiEvent.UpdateRefundableStatus -> viewModelScope.launch {
                travelRepo.updateRefundableStatus(
                    expense = event.expense,
                    newStatus = event.newStatus,
                    reimbursedAmount = event.expense.amount,
                    alsoLogReimbursementCredit = event.alsoLogReimbursementCredit
                )
            }
            // Converts an unlinked work-tagged bank transaction into a tracked refundable expense container.
            is TravelUiEvent.SetTransactionReimbursementStatus -> viewModelScope.launch {
                travelRepo.setTransactionReimbursementStatus(
                    transaction = event.transaction,
                    newStatus = event.newStatus,
                    tripName = event.tripName,
                    yardNumber = event.yardNumber
                )
            }
            is TravelUiEvent.LinkTransactionToExpense -> viewModelScope.launch {
                travelRepo.linkTransactionToExpense(event.expenseId, event.transaction)
            }
            // Creates a matching bank transaction for a standalone expense and attaches any existing receipt photo + line items to it.
            is TravelUiEvent.CreateBankTransactionForExpense -> viewModelScope.launch {
                val createdTx = travelRepo.createLinkedBankTransactionForExpense(event.expense)
                val uri = event.expense.receiptImageUri
                if (!uri.isNullOrBlank()) {
                    runCatching {
                        val parsed = receiptRepo.processAndAttachReceipt(uri, createdTx.id)
                        travelRepo.updateExpenseReceiptUri(
                            event.expense.id,
                            uri,
                            hasItemizedReceipt = parsed.items.isNotEmpty()
                        )
                    }
                }
            }
            is TravelUiEvent.AttachExpenseReceipt -> viewModelScope.launch {
                isScanningReceipt.value = true
                try {
                    val expense = travelRepo.getRefundableById(event.expenseId)
                    val parsed = attachReceiptInternal(event.expenseId, expense?.linkedTransactionId, event.imageUriString)
                    event.onDone?.invoke(Result.success(parsed))
                } catch (e: Exception) {
                    event.onDone?.invoke(Result.failure(e))
                } finally {
                    isScanningReceipt.value = false
                }
            }
            is TravelUiEvent.RemoveExpenseReceipt -> viewModelScope.launch {
                val linkedTxId = event.expense.linkedTransactionId
                if (linkedTxId != null) {
                    receiptRepo.removeReceipt(linkedTxId)
                }
                travelRepo.updateExpenseReceiptUri(event.expense.id, null, hasItemizedReceipt = false)
            }
            is TravelUiEvent.AddExpenseReceiptItem -> viewModelScope.launch {
                val linkedTxId = event.expense.linkedTransactionId ?: return@launch
                receiptRepo.addReceiptItem(event.item.copy(transactionId = linkedTxId))
            }
            is TravelUiEvent.UpdateExpenseReceiptItem -> viewModelScope.launch {
                receiptRepo.updateReceiptItem(event.item)
            }
            is TravelUiEvent.DeleteExpenseReceiptItem -> viewModelScope.launch {
                receiptRepo.deleteReceiptItem(event.item)
            }
            is TravelUiEvent.DeleteRefundableExpense -> viewModelScope.launch {
                // Keep any linked bank transaction's receipt photo and line items intact; only
                // detach the reimbursement container unless it was a standalone expense.
                travelRepo.deleteRefundableExpense(event.expense)
            }
            is TravelUiEvent.SaveTravelInfoRecord -> viewModelScope.launch {
                travelRepo.saveTravelInfoRecord(
                    id = event.id,
                    recordType = event.recordType,
                    title = event.title,
                    providerName = event.providerName,
                    confirmationCode = event.confirmationCode,
                    ticketNumber = event.ticketNumber,
                    travelDateText = event.travelDateText,
                    secondaryDetails = event.secondaryDetails,
                    notes = event.notes,
                    isPinned = event.isPinned,
                    tripName = event.tripName,
                    yardNumber = event.yardNumber
                )
            }
            is TravelUiEvent.ToggleTravelInfoPinned -> viewModelScope.launch {
                travelRepo.toggleTravelInfoPinned(event.record)
            }
            is TravelUiEvent.DeleteTravelInfo -> viewModelScope.launch {
                travelRepo.deleteTravelInfo(event.record)
            }
            // Marks all open expenses for a selected trip (or all trips if tripName is null) as Submitted or Reimbursed.
            is TravelUiEvent.BatchUpdateTripStatus -> viewModelScope.launch {
                travelRepo.batchUpdateTripReimbursementStatus(
                    tripName = event.tripName,
                    newStatus = event.newStatus,
                    alsoLogReimbursementCredit = event.alsoLogReimbursementCredit
                )
            }
        }
    }
}
