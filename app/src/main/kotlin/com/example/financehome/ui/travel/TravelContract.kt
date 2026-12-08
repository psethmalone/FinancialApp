package com.example.financehome.ui.travel

import androidx.compose.runtime.Immutable
import com.example.financehome.data.model.ReceiptItem
import com.example.financehome.data.model.RefundableExpenseEntity
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TravelInfoRecordEntity
import com.example.financehome.data.model.TravelWeekEntity
import com.example.financehome.domain.PaycheckConfig
import com.example.financehome.domain.TravelBonusMode
import com.example.financehome.domain.TravelDashboardSummary
import com.example.financehome.domain.TravelInfoType
import com.example.financehome.domain.TravelPayConfig
import com.example.financehome.domain.TravelSchedulePartition
import com.example.financehome.domain.TravelWeekBreakdown
import com.example.financehome.service.ParsedReceipt
import java.time.LocalDate

@Immutable
data class TravelUiState(
    val travelPayConfig: TravelPayConfig = TravelPayConfig(),
    val paycheckConfig: PaycheckConfig = PaycheckConfig(),
    val summary: TravelDashboardSummary = TravelDashboardSummary(),
    val weekBreakdowns: List<TravelWeekBreakdown> = emptyList(),
    val schedulePartition: TravelSchedulePartition = TravelSchedulePartition(),
    val refundableExpenses: List<RefundableExpenseEntity> = emptyList(),
    val reimbursableTransactions: List<Transaction> = emptyList(),
    val unlinkedReimbursableTransactions: List<Transaction> = emptyList(),
    val candidateTransactionsForLinking: List<Transaction> = emptyList(),
    val linkedTransactionsByExpenseId: Map<String, Transaction> = emptyMap(),
    val vaultExpensesByRecordId: Map<String, List<RefundableExpenseEntity>> = emptyMap(),
    val isScanningReceipt: Boolean = false,
    val infoSearchQuery: String = "",
    val selectedInfoType: TravelInfoType? = null,
    val filteredInfoRecords: List<TravelInfoRecordEntity> = emptyList()
)

sealed interface TravelUiEvent {
    data class UpdateInfoSearchQuery(val query: String) : TravelUiEvent
    data class SelectInfoType(val type: TravelInfoType?) : TravelUiEvent
    data class UpdateDefaultConfig(
        val dailyPerDiemRate: Double,
        val weeklyBonusRate: Double,
        val bonusMode: TravelBonusMode,
        val targetDaysForFullBonus: Int,
        val includeActiveInPaycheck: Boolean,
        val catSupportWeeklyBonus: Double = 250.0
    ) : TravelUiEvent
    data class SaveTravelWeek(
        val id: String? = null,
        val weekStartDate: LocalDate,
        val daysOut: Int,
        val perDiemDailyRate: Double,
        val weeklyBonusRate: Double,
        val bonusMode: TravelBonusMode,
        val targetDaysForFullBonus: Int,
        val bonusOverrideAmount: Double? = null,
        val isIncludedInPaycheck: Boolean = true,
        val isPaidOut: Boolean = false,
        val notes: String? = null,
        val isCatSupport: Boolean = false
    ) : TravelUiEvent
    data class AdjustWeekDaysOut(val week: TravelWeekEntity, val delta: Int) : TravelUiEvent
    data class ToggleWeekCatSupport(val week: TravelWeekEntity) : TravelUiEvent
    data class ToggleWeekPaidOut(val week: TravelWeekEntity) : TravelUiEvent
    data class ToggleWeekIncludedInPaycheck(val week: TravelWeekEntity) : TravelUiEvent
    data class DeleteTravelWeek(val week: TravelWeekEntity) : TravelUiEvent
    data class AddRefundableExpense(
        val merchant: String,
        val amount: Double,
        val category: String,
        val tripName: String,
        val notes: String?,
        val alsoLogBankTransaction: Boolean,
        val receiptImageUri: String? = null,
        val yardNumber: String? = null,
        val confirmationCode: String? = null,
        val ticketNumber: String? = null
    ) : TravelUiEvent
    data class UpdateRefundableExpenseDetails(
        val expense: RefundableExpenseEntity,
        val tripName: String,
        val yardNumber: String?,
        val notes: String?,
        val confirmationCode: String? = expense.confirmationCode,
        val ticketNumber: String? = expense.ticketNumber,
        val merchant: String = expense.merchant,
        val amount: Double = expense.amount,
        val category: String = expense.category,
        val expenseDateMillis: Long = expense.expenseDateMillis
    ) : TravelUiEvent
    data class UpdateRefundableStatus(
        val expense: RefundableExpenseEntity,
        val newStatus: String,
        val alsoLogReimbursementCredit: Boolean = false
    ) : TravelUiEvent
    data class SetTransactionReimbursementStatus(
        val transaction: Transaction,
        val newStatus: String,
        val tripName: String = "Work Trip",
        val yardNumber: String? = null
    ) : TravelUiEvent
    data class LinkTransactionToExpense(
        val expenseId: String,
        val transaction: Transaction
    ) : TravelUiEvent
    data class CreateBankTransactionForExpense(
        val expense: RefundableExpenseEntity
    ) : TravelUiEvent
    data class AttachExpenseReceipt(
        val expenseId: String,
        val imageUriString: String,
        val onDone: ((Result<ParsedReceipt>) -> Unit)? = null
    ) : TravelUiEvent
    data class RemoveExpenseReceipt(val expense: RefundableExpenseEntity) : TravelUiEvent
    data class AddExpenseReceiptItem(val expense: RefundableExpenseEntity, val item: ReceiptItem) : TravelUiEvent
    data class UpdateExpenseReceiptItem(val item: ReceiptItem) : TravelUiEvent
    data class DeleteExpenseReceiptItem(val item: ReceiptItem) : TravelUiEvent
    data class DeleteRefundableExpense(val expense: RefundableExpenseEntity) : TravelUiEvent
    data class SaveTravelInfoRecord(
        val id: String? = null,
        val recordType: TravelInfoType,
        val title: String,
        val providerName: String,
        val confirmationCode: String,
        val ticketNumber: String,
        val travelDateText: String,
        val secondaryDetails: String,
        val notes: String? = null,
        val isPinned: Boolean = false,
        val tripName: String? = null,
        val yardNumber: String? = null
    ) : TravelUiEvent
    data class ToggleTravelInfoPinned(val record: TravelInfoRecordEntity) : TravelUiEvent
    data class DeleteTravelInfo(val record: TravelInfoRecordEntity) : TravelUiEvent
    data class BatchUpdateTripStatus(
        val tripName: String?,
        val newStatus: String,
        val alsoLogReimbursementCredit: Boolean = false
    ) : TravelUiEvent
}
