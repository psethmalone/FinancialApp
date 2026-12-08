package com.example.financehome.ui.travel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.financehome.data.model.ReceiptItem
import com.example.financehome.data.model.RefundableExpenseEntity
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionType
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

@HiltViewModel
class TravelViewModel private constructor(
    private val travelRepo: TravelRepository,
    private val receiptRepo: ReceiptRepository,
    private val paycheckConfigFlow: Flow<PaycheckConfig>
) : ViewModel() {

    @Inject
    constructor(
        travelRepo: TravelRepository,
        receiptRepo: ReceiptRepository,
        billRepo: BillRepository
    ) : this(travelRepo, receiptRepo, billRepo.paycheckConfig)

    constructor(
        travelRepo: TravelRepository,
        receiptRepo: ReceiptRepository
    ) : this(travelRepo, receiptRepo, flowOf(PaycheckConfig()))

    private val infoSearchQuery = MutableStateFlow("")
    private val selectedInfoType = MutableStateFlow<TravelInfoType?>(null)
    private val isScanningReceipt = MutableStateFlow(false)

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
        Triple(query, typeFilter, filtered)
    }

    private val configsFlow = combine(
        travelRepo.travelPayConfig,
        paycheckConfigFlow
    ) { travelCfg, payCfg ->
        travelCfg to payCfg
    }

    private val transactionsGroupFlow = combine(
        travelRepo.allTransactions,
        travelRepo.reimbursableTransactions,
        isScanningReceipt
    ) { allTxs, reimbTxs, scanning ->
        Triple(allTxs, reimbTxs, scanning)
    }

    val uiState: StateFlow<TravelUiState> =
        combine(
            configsFlow,
            travelRepo.travelWeeks,
            travelRepo.refundableExpenses,
            recordsFilterFlow,
            transactionsGroupFlow
        ) { configPair, weeks, expenses, recordState, txGroup ->
            val (config, payConfig) = configPair
            val summary = TravelCalculator.summarize(weeks, expenses, payConfig)
            val schedulePartition = TravelCalculator.partitionWeeksByPayPeriod(weeks, payConfig)
            val (allTxs, reimbTxs, scanning) = txGroup
            val txById = allTxs.associateBy { it.id }
            val linkedExpenseIds = expenses.mapNotNull { it.linkedTransactionId }.toSet()
            val linkedMap = expenses.mapNotNull { exp ->
                exp.linkedTransactionId?.let { txId -> txById[txId]?.let { exp.id to it } }
            }.toMap()
            val vaultExpensesMap = recordState.third.associate { rec ->
                rec.id to TravelCalculator.filterReceiptedVaultExpenses(rec, expenses, linkedMap)
            }
            val unlinkedReimb = reimbTxs.filter { tx ->
                tx.type == TransactionType.DEBIT &&
                    tx.linkedTravelExpenseId == null &&
                    !linkedExpenseIds.contains(tx.id)
            }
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
                infoSearchQuery = recordState.first,
                selectedInfoType = recordState.second,
                filteredInfoRecords = recordState.third
            )
        }
            .flowOn(Dispatchers.Default)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = TravelUiState()
            )

    fun createReceiptCaptureFile(): Pair<File, Uri> = receiptRepo.createReceiptCaptureFile()

    suspend fun savePickedImageToInternalStorage(uri: Uri): String = receiptRepo.savePickedImageToInternalStorage(uri)

    suspend fun scanReceiptOnly(imageUriString: String): ParsedReceipt =
        receiptRepo.parseReceiptFromUri(imageUriString)

    fun getReceiptItemsForExpense(expense: RefundableExpenseEntity): Flow<List<ReceiptItem>> {
        val txId = expense.linkedTransactionId ?: return flowOf(emptyList())
        return receiptRepo.getReceiptItems(txId)
    }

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

    fun onEvent(event: TravelUiEvent) {
        when (event) {
            is TravelUiEvent.UpdateInfoSearchQuery -> infoSearchQuery.value = event.query
            is TravelUiEvent.SelectInfoType -> selectedInfoType.value = event.type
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
                    isCatSupport = event.isCatSupport
                )
            }
            is TravelUiEvent.AdjustWeekDaysOut -> viewModelScope.launch {
                travelRepo.updateWeekDaysOut(event.week, (event.week.daysOut + event.delta).coerceIn(0, 7))
            }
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
