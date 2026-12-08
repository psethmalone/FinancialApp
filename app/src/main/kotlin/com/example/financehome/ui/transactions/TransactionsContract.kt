package com.example.financehome.ui.transactions

import androidx.compose.runtime.Immutable
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.ReceiptItem
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionType
import com.example.financehome.service.ParsedReceipt

enum class TransactionDateFilter(val label: String) {
    ALL("All Dates"),
    THIS_CYCLE("This Cycle"),
    THIS_MONTH("This Month")
}

enum class TransactionTypeFilter(val label: String) {
    ALL("All Types"),
    DEBIT("Debits"),
    CREDIT("Credits"),
    REIMBURSABLE("Work/Reimbursable")
}

@Immutable
data class TransactionsUiState(
    val transactions: List<Transaction> = emptyList(),
    val filteredTransactions: List<Transaction> = emptyList(),
    val bills: List<Bill> = emptyList(),
    val debts: List<Debt> = emptyList(),
    val searchQuery: String = "",
    val selectedCategory: String? = null,
    val selectedDateFilter: TransactionDateFilter = TransactionDateFilter.ALL,
    val selectedTypeFilter: TransactionTypeFilter = TransactionTypeFilter.ALL,
    val qualifiedSpendingTotal: Double = 0.0,
    val isScanningReceipt: Boolean = false
)

sealed interface TransactionsUiEvent {
    data class UpdateSearchQuery(val query: String) : TransactionsUiEvent
    data class SelectCategory(val category: String?) : TransactionsUiEvent
    data class SelectDateFilter(val filter: TransactionDateFilter) : TransactionsUiEvent
    data class SelectTypeFilter(val filter: TransactionTypeFilter) : TransactionsUiEvent
    data class UpdateTransactionCategory(val transaction: Transaction, val newCategory: String) : TransactionsUiEvent
    data class UpdateTransactionDetails(val transaction: Transaction) : TransactionsUiEvent
    data class ToggleDiscretionary(val transaction: Transaction, val isDiscretionary: Boolean) : TransactionsUiEvent
    data class ToggleReimbursable(val transaction: Transaction, val isReimbursable: Boolean) : TransactionsUiEvent
    data class SetReimbursementStatus(val transaction: Transaction, val newStatus: String) : TransactionsUiEvent
    data class DeleteTransaction(val transaction: Transaction) : TransactionsUiEvent
    data class MarkNoReceiptNeeded(val transactionId: String, val noReceipt: Boolean = true) : TransactionsUiEvent
    data class AddManualTransaction(
        val amount: Double,
        val merchant: String,
        val category: String,
        val type: TransactionType,
        val notes: String?,
        val isDiscretionary: Boolean
    ) : TransactionsUiEvent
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
        val yardNumber: String? = null
    ) : TransactionsUiEvent
    data class AttachReceipt(
        val transactionId: String,
        val imageUriString: String,
        val onDone: ((Result<ParsedReceipt>) -> Unit)? = null
    ) : TransactionsUiEvent
    data class AddReceiptItem(val item: ReceiptItem) : TransactionsUiEvent
    data class UpdateReceiptItem(val item: ReceiptItem) : TransactionsUiEvent
    data class DeleteReceiptItem(val item: ReceiptItem) : TransactionsUiEvent
    data class RemoveReceipt(val transactionId: String) : TransactionsUiEvent
    data class LinkTransactionToBill(val transactionId: String, val billId: String) : TransactionsUiEvent
    data class LinkTransactionToDebt(val transactionId: String, val debtId: String, val amount: Double) : TransactionsUiEvent
    data class UnlinkTransactionObligation(val transactionId: String) : TransactionsUiEvent
}
