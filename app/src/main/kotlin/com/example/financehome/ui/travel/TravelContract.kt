/**
 * What this file is:
 * This is the "menu and order slip" (UI Contract) for the Work Travel Hub (`TravelScreen`).
 * It defines:
 * 1. `TravelUiState` — all the data the Travel Hub displays across its 3 tabs (`Per Diem & Bonus`,
 *    `Refundable`, and `Travel Vault`).
 * 2. `TravelUiEvent` — every user action (changing days out, toggling Business vs CAT support,
 *    logging/editing refundable expenses, scanning receipts, linking bank transactions, or saving
 *    booking records in the Travel Vault).
 *
 * How it connects to the rest of the app:
 * - `TravelViewModel` builds `TravelUiState` from `TravelRepository`, `ReceiptRepository`, and
 *   `BillRepository` (for pay-period dates) and reacts to every `TravelUiEvent`.
 * - `TravelScreen` and `TravelVaultRecordSheet` read `TravelUiState` and fire `TravelUiEvent`s.
 *
 * Safe for beginners to edit vs leave alone:
 * - Safe to tweak: default fallback strings like `"Work Trip"` or default `catSupportWeeklyBonus = 250.0`
 *   if you want a different default value.
 * - Leave alone: property names, types, and `sealed interface` definitions, since the ViewModel and UI
 *   depend on these exact names.
 */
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

/**
 * A single, immutable snapshot of everything shown in the Work Travel Hub.
 * (`@Immutable` tells Compose this object won't change behind its back, keeping scrolling smooth.)
 *
 * - `travelPayConfig` / `paycheckConfig`: Your default per diem & bonus rates and biweekly pay-period schedule.
 * - `summary`: Totals for the top summary strip (active extra pay, active days out, pending/reimbursed refunds).
 * - `weekBreakdowns` / `schedulePartition`: All logged travel weeks split into the active pay period
 *   vs archived Pay Period History.
 * - `refundableExpenses`: Saved reimbursable work expenses (Gas, Airfare, Laundry, Hotel, etc.).
 * - `reimbursableTransactions` / `unlinkedReimbursableTransactions`: Bank transactions flagged as work-reimbursable
 *   that haven't been put into a trip expense container yet.
 * - `candidateTransactionsForLinking` / `linkedTransactionsByExpenseId`: Existing bank debits you can attach
 *   to an expense, and a lookup map of expense ID -> its linked bank transaction.
 * - `vaultExpensesByRecordId`: For each Travel Vault card, the qualifying receipted expenses matching its
 *   Deployment/Trip Name or Yard #.
 * - `isScanningReceipt`: True while OCR is reading a receipt photo.
 * - `infoSearchQuery` / `selectedInfoType` / `allInfoRecords` / `filteredInfoRecords`: Search bar,
 *   category chip, full list, and filtered booking cards in the Travel Vault tab.
 */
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
    val allInfoRecords: List<TravelInfoRecordEntity> = emptyList(),
    val filteredInfoRecords: List<TravelInfoRecordEntity> = emptyList()
)

/**
 * Every button tap, toggle, edit, and form save that `TravelScreen` can send to `TravelViewModel`.
 */
sealed interface TravelUiEvent {
    // --- Travel Vault tab search & filter ---
    data class UpdateInfoSearchQuery(val query: String) : TravelUiEvent
    data class SelectInfoType(val type: TravelInfoType?) : TravelUiEvent

    // --- Top-right Travel Rates Editor (updates default rates for future weeks) ---
    data class UpdateDefaultConfig(
        val dailyPerDiemRate: Double,
        val weeklyBonusRate: Double,
        val bonusMode: TravelBonusMode,
        val targetDaysForFullBonus: Int,
        val includeActiveInPaycheck: Boolean,
        val catSupportWeeklyBonus: Double = 250.0
    ) : TravelUiEvent

    // --- Per Diem & Bonus tab: create/edit a travel week, +/- days out, auto-increment, toggle Business vs CAT, paid out, or delete ---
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
        val isCatSupport: Boolean = false,
        val autoIncrementDays: Boolean = false,
        val tripStartDate: LocalDate? = null
    ) : TravelUiEvent
    data class AdjustWeekDaysOut(val week: TravelWeekEntity, val delta: Int) : TravelUiEvent
    data class ToggleWeekAutoIncrement(val week: TravelWeekEntity) : TravelUiEvent
    data class ToggleWeekCatSupport(val week: TravelWeekEntity) : TravelUiEvent
    data class ToggleWeekPaidOut(val week: TravelWeekEntity) : TravelUiEvent
    data class ToggleWeekIncludedInPaycheck(val week: TravelWeekEntity) : TravelUiEvent
    data class DeleteTravelWeek(val week: TravelWeekEntity) : TravelUiEvent

    // --- Refundable tab: create/edit refundable expenses, update status, link/create bank transactions, manage receipts ---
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
    // Bidirectional edit: updates the expense container AND syncs merchant/amount/category/date/yard # to any linked bank transaction.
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

    // --- Travel Vault tab: save/edit, pin to Home, or delete booking/ID cards ---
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

    // --- Quick Batch Reconcile: mark all pending/open items in a trip as Submitted or Reimbursed ---
    data class BatchUpdateTripStatus(
        val tripName: String?,
        val newStatus: String,
        val alsoLogReimbursementCredit: Boolean = false
    ) : TravelUiEvent
}
