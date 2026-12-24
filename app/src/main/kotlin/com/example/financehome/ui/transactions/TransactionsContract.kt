/**
 * WHAT THIS FILE IS:
 * The "menu of states and user actions" (often called a UI Contract) for the Transactions screen.
 * Think of it like a restaurant order slip: `TransactionsUiState` describes everything currently
 * shown on screen, and `TransactionsUiEvent` lists every button tap or action the user can trigger.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - `TransactionsViewModel` builds and emits `TransactionsUiState`, and listens for `TransactionsUiEvent`
 *   via `onEvent(...)`.
 * - `TransactionsScreen.kt`, `TransactionDetailSheet.kt`, and `AddTransactionScreen.kt` read the
 *   state to draw the UI and send events back when the user searches, filters, edits, attaches a
 *   receipt, or links a bill/debt/travel expense.
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to tweak: the display `label` text inside `TransactionDateFilter` and `TransactionTypeFilter`.
 * - Leave alone: class/property names and parameter types unless you also update `TransactionsViewModel`
 *   and every screen that constructs or reads these events.
 */
package com.example.financehome.ui.transactions

import androidx.compose.runtime.Immutable
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.ReceiptItem
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionType
import com.example.financehome.domain.CustomCategory
import com.example.financehome.service.ParsedReceipt

/**
 * Date range filter chips shown at the top of the Transactions tab.
 * `label` is the human-readable text displayed on each chip.
 */
enum class TransactionDateFilter(val label: String) {
    ALL("All Dates"),
    THIS_CYCLE("This Cycle"),
    THIS_MONTH("This Month")
}

/**
 * Transaction type filter chips (expenses, deposits, or work-reimbursable travel expenses).
 * `label` is the human-readable text displayed on each chip.
 */
enum class TransactionTypeFilter(val label: String) {
    ALL("All Types"),
    DEBIT("Debits"),
    CREDIT("Credits"),
    REIMBURSABLE("Work/Reimbursable")
}

/**
 * A complete snapshot of everything the Transactions tab needs to render right now.
 * `@Immutable` tells Compose its fields don't mutate in-place, helping the UI redraw smoothly.
 */
@Immutable
data class TransactionsUiState(
    /** Full list of all saved transactions from the database. */
    val transactions: List<Transaction> = emptyList(),
    /** Subset of transactions after applying search query, category, date, and type filters. */
    val filteredTransactions: List<Transaction> = emptyList(),
    /** Registered recurring bills, passed to dialogs so a transaction can be tagged as paying a bill. */
    val bills: List<Bill> = emptyList(),
    /** Registered debts, passed to dialogs so a transaction can be tagged as a debt payment. */
    val debts: List<Debt> = emptyList(),
    /** Current text typed into the search bar. */
    val searchQuery: String = "",
    /** Currently tapped category chip, or `null` for "All". */
    val selectedCategory: String? = null,
    /** Selected time window filter (All Dates, This Cycle, or This Month). */
    val selectedDateFilter: TransactionDateFilter = TransactionDateFilter.ALL,
    /** Selected transaction type filter (All, Debits, Credits, or Work/Reimbursable). */
    val selectedTypeFilter: TransactionTypeFilter = TransactionTypeFilter.ALL,
    /** Sum of "qualified" spending in `filteredTransactions` (excludes internal transfers, refunds, etc.). */
    val qualifiedSpendingTotal: Double = 0.0,
    /** User-created custom categories persisted on the device. */
    val customCategories: List<CustomCategory> = emptyList(),
    /** Combined list of built-in categories plus user-created custom categories (and in-use names). */
    val availableCategories: List<String> = PREDEFINED_CATEGORIES,
    /** Travel deployment/trip names and yard numbers available for inline reimbursement tagging. */
    val availableTripNames: List<String> = emptyList(),
    val availableYardNumbers: List<String> = emptyList(),
    /** Maps transaction IDs to their linked travel deployment/trip name. */
    val tripNameByTransactionId: Map<String, String> = emptyMap(),
    /** `true` while ML Kit is scanning a receipt image in the background. */
    val isScanningReceipt: Boolean = false
)

/**
 * Every action the Transactions UI can ask `TransactionsViewModel` to perform.
 * Using a `sealed interface` guarantees `when (event)` in the ViewModel handles every possible case.
 */
sealed interface TransactionsUiEvent {
    /** User typed or cleared the search box text. */
    data class UpdateSearchQuery(val query: String) : TransactionsUiEvent
    /** User tapped a category filter chip (or tapped "All" with `null`). */
    data class SelectCategory(val category: String?) : TransactionsUiEvent
    /** User tapped a date-range filter chip. */
    data class SelectDateFilter(val filter: TransactionDateFilter) : TransactionsUiEvent
    /** User tapped a transaction type filter chip. */
    data class SelectTypeFilter(val filter: TransactionTypeFilter) : TransactionsUiEvent
    /** Resets search query, category filter, date filter, and type filter at once. */
    data object ClearAllFilters : TransactionsUiEvent
    /** Applies an explicit category or merchant search filter (used for Analytics drill-down). */
    data class ApplyDrillDownFilter(val category: String? = null, val searchQuery: String = "") : TransactionsUiEvent
    /** User changed a transaction's category inside the detail sheet (also syncs to linked Travel if any). */
    data class UpdateTransactionCategory(val transaction: Transaction, val newCategory: String) : TransactionsUiEvent
    /** User edited merchant, amount, date, notes, or yard number in the detail sheet. */
    data class UpdateTransactionDetails(val transaction: Transaction) : TransactionsUiEvent
    /** User flipped the "Discretionary Spending" switch on a transaction. */
    data class ToggleDiscretionary(val transaction: Transaction, val isDiscretionary: Boolean) : TransactionsUiEvent
    /** User flipped the "Refundable Work Expense" switch (syncs with TravelRepository). */
    data class ToggleReimbursable(val transaction: Transaction, val isReimbursable: Boolean) : TransactionsUiEvent
    /** User changed work reimbursement stage: PENDING, SUBMITTED, or REIMBURSED. */
    data class SetReimbursementStatus(val transaction: Transaction, val newStatus: String) : TransactionsUiEvent
    /** User updated Deployment / Trip Name or Yard Number on a reimbursable transaction. */
    data class UpdateTransactionTravelMetadata(
        val transaction: Transaction,
        val tripName: String,
        val yardNumber: String?
    ) : TransactionsUiEvent
    /** User deleted a transaction (also rolls back any linked bill or debt payment). */
    data class DeleteTransaction(val transaction: Transaction) : TransactionsUiEvent
    /** User toggled whether a transaction needs a receipt photo. */
    data class MarkNoReceiptNeeded(val transactionId: String, val noReceipt: Boolean = true) : TransactionsUiEvent
    /** Simple manual transaction entry without receipt items or bill/debt linking. */
    data class AddManualTransaction(
        val amount: Double,
        val merchant: String,
        val category: String,
        val type: TransactionType,
        val notes: String?,
        val isDiscretionary: Boolean
    ) : TransactionsUiEvent
    /** Full transaction creation from `AddTransactionScreen`, including optional receipt, bill/debt link, or travel tag. */
    data class AddTransactionWithReceipt(
        val amount: Double,
        val merchant: String,
        val category: String,
        val type: TransactionType,
        val notes: String?,
        val isDiscretionary: Boolean,
        val receiptImageUri: String?,
        val receiptItems: List<ReceiptItem>,
        val noReceiptNeeded: Boolean = false,
        val linkedBillId: String? = null,
        val linkedDebtId: String? = null,
        val isReimbursable: Boolean = false,
        val tripName: String = "Work Trip",
        val yardNumber: String? = null,
        val feeAmount: Double = 0.0,
        val timestampMillis: Long? = null,
        val includeInBalance: Boolean = true
    ) : TransactionsUiEvent
    /** User attached a new receipt photo to an existing transaction; triggers OCR scanning. */
    data class AttachReceipt(
        val transactionId: String,
        val imageUriString: String,
        val onDone: ((Result<ParsedReceipt>) -> Unit)? = null
    ) : TransactionsUiEvent
    /** User manually added a single line item to a receipt. */
    data class AddReceiptItem(val item: ReceiptItem) : TransactionsUiEvent
    /** User edited an existing itemized receipt line item. */
    data class UpdateReceiptItem(val item: ReceiptItem) : TransactionsUiEvent
    /** User deleted an itemized receipt line item. */
    data class DeleteReceiptItem(val item: ReceiptItem) : TransactionsUiEvent
    /** User removed the attached receipt photo and items from a transaction. */
    data class RemoveReceipt(val transactionId: String) : TransactionsUiEvent
    /** User tagged an existing transaction as paying a specific Bill (with optional processing fee). */
    data class LinkTransactionToBill(val transactionId: String, val billId: String, val feeAmount: Double = 0.0) : TransactionsUiEvent
    /** User tagged an existing transaction as paying toward a specific Debt (with optional processing fee). */
    data class LinkTransactionToDebt(val transactionId: String, val debtId: String, val amount: Double, val feeAmount: Double = 0.0) : TransactionsUiEvent
    /** User unlinked a transaction from its Bill or Debt and rolled back the paid status/balance. */
    data class UnlinkTransactionObligation(val transactionId: String) : TransactionsUiEvent
    /** User created a new custom category (saved in SharedPreferences for all pickers). */
    data class AddCustomCategory(
        val name: String,
        val icon: String = "🏷️",
        val defaultIsDiscretionary: Boolean = false
    ) : TransactionsUiEvent
    /** User removed a custom category from their saved category list. */
    data class DeleteCustomCategory(val name: String) : TransactionsUiEvent
}
