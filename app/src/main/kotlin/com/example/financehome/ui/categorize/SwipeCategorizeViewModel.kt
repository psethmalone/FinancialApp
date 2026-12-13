/**
 * WHAT THIS FILE IS:
 * The "brain" (ViewModel) behind `SwipeCategorizeScreen`. It streams all transactions still marked
 * "Uncategorized", batch-updates matching merchants when you swipe, and teaches `AutoCategorizer`
 * new rules so future notifications and CSV imports classify themselves automatically.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Reads uncategorized transactions from `TransactionRepository` (`getUncategorizedTransactions()`).
 * - When you classify a swipe card, `categorizeTransaction(...)` calls `transactionRepo.batchCategorizeByMerchant(...)`
 *   to tag every matching uncategorized transaction at once, AND calls `transactionRepo.insertRule(...)`
 *   to save a `CategoryRule` into Room.
 * - That saved `CategoryRule` table is what `AutoCategorizer.categorize(...)` reads whenever a new
 *   bank notification arrives or a CSV statement is imported, and what `ManageRulesScreen` lets you edit later.
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to tweak: the toast display duration (`delay(3000)`) and feedback message wording.
 * - Leave alone: `batchCategorizeByMerchant(...)` + `insertRule(...)` logic—that's the core
 *   "learn as you swipe" connection to `AutoCategorizer`.
 */
package com.example.financehome.ui.categorize

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.financehome.data.model.CategoryRule
import com.example.financehome.data.model.ReceiptItem
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.repository.CustomCategoryRepository
import com.example.financehome.data.repository.ReceiptRepository
import com.example.financehome.data.repository.TransactionRepository
import com.example.financehome.domain.CustomCategory
import com.example.financehome.service.ParsedReceipt
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import javax.inject.Inject

/**
 * ViewModel for the swipe-to-categorize queue and automatic rule learning.
 */
@HiltViewModel
class SwipeCategorizeViewModel @Inject constructor(
    private val transactionRepo: TransactionRepository,
    private val receiptRepo: ReceiptRepository,
    private val customCategoryRepo: CustomCategoryRepository
) : ViewModel() {

    /** Live list of user-created custom categories appended to swipe options. */
    val customCategories: StateFlow<List<CustomCategory>> = customCategoryRepo.customCategories

    /** Saves a new custom category and persists it immediately for all pickers. */
    fun addCustomCategory(
        name: String,
        icon: String = "🏷️",
        defaultIsDiscretionary: Boolean = false
    ): CustomCategory? = customCategoryRepo.addCategory(name, icon, defaultIsDiscretionary)

    /** `true` while a receipt photo opened from the swipe card is being scanned by ML Kit. */
    val isScanningReceipt = MutableStateFlow(false)

    /** Live list of transactions waiting to be categorized; automatically shrinks as each card is tagged. */
    val uncategorizedTransactions: StateFlow<List<Transaction>> =
        transactionRepo.getUncategorizedTransactions()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    // Temporary banner message shown at the top of the screen for 3 seconds after each swipe.
    private val _batchMessage = MutableStateFlow<String?>(null)
    val batchMessage: StateFlow<String?> = _batchMessage.asStateFlow()

    // IDs of cards the user chose to skip during this session so they move to the back of the queue.
    private val _skippedIds = MutableStateFlow<Set<String>>(emptySet())
    val skippedIds: StateFlow<Set<String>> = _skippedIds.asStateFlow()

    // Stack of recent categorizations so the user can undo the previous swipe/tap cleanly.
    private data class CategorizationUndoEntry(
        val previousTransactions: List<Transaction>,
        val createdRuleId: String?,
        val merchantLabel: String
    )

    private val undoStack = ArrayDeque<CategorizationUndoEntry>()
    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    /**
     * Temporarily skips [transactionId] for this session so the next uncategorized card appears.
     * If every uncategorized item has been skipped, resets the skip set so the queue cycles cleanly.
     */
    fun skipTransaction(transactionId: String) {
        val nextSkipped = _skippedIds.value + transactionId
        val allSkipped = uncategorizedTransactions.value.isNotEmpty() &&
            uncategorizedTransactions.value.all { it.id in nextSkipped }
        _skippedIds.value = if (allSkipped) emptySet() else nextSkipped
    }

    /**
     * Restores the exact pre-batch transaction rows from the last swipe/tap and deletes any rule
     * that swipe created.
     */
    fun undoLastCategorization() {
        val entry = undoStack.removeLastOrNull() ?: return
        _canUndo.value = undoStack.isNotEmpty()
        viewModelScope.launch {
            if (entry.previousTransactions.isNotEmpty()) {
                transactionRepo.insertTransactions(entry.previousTransactions)
            }
            if (entry.createdRuleId != null) {
                transactionRepo.deleteRuleById(entry.createdRuleId)
            }
            val msg = if (entry.merchantLabel.isNotBlank()) {
                "Undid categorization for '${entry.merchantLabel}'"
            } else {
                "Undid last categorization"
            }
            showTemporaryBanner(msg)
        }
    }

    /** Shows [message] in the top toast banner for 3 seconds unless replaced by a newer message. */
    private suspend fun showTemporaryBanner(message: String) {
        _batchMessage.value = message
        delay(3000)
        if (_batchMessage.value == message) {
            _batchMessage.value = null
        }
    }

    /**
     * Classifies the current transaction (plus any other uncategorized ones from the same merchant),
     * snapshots matching rows beforehand so `undoLastCategorization()` can revert them, optionally
     * saves a new `CategoryRule` so `AutoCategorizer` remembers this merchant forever, and shows a
     * brief confirmation banner.
     *
     * @param transaction The card the user just swiped.
     * @param category Chosen category name (e.g. "Groceries").
     * @param isDiscretionary `true` for Want / Discretionary, `false` for Need / Essential.
     * @param isRecurringRent `true` when tagged as Rent/Mortgage so future rules also mark rent.
     * @param rememberRule When `true`, inserts a `CategoryRule` into Room for `AutoCategorizer`.
     */
    fun categorizeTransaction(
        transaction: Transaction,
        category: String,
        isDiscretionary: Boolean,
        isRecurringRent: Boolean = false,
        rememberRule: Boolean = true
    ) {
        viewModelScope.launch {
            val updatedNotes = if (isRecurringRent) {
                "Monthly Rent / Fixed Obligation"
            } else transaction.notes

            val trimmedMerchant = transaction.merchant.trim()
            val allTransactionsBefore = transactionRepo.getAllTransactions().firstOrNull().orEmpty()
            // Snapshot every row that `batchCategorizeByMerchant` (or fallback single update) will touch.
            val snapshot = if (trimmedMerchant.isNotEmpty()) {
                allTransactionsBefore.filter { it.merchant.equals(trimmedMerchant, ignoreCase = true) }
            } else {
                emptyList()
            }.ifEmpty { listOf(transaction) }

            // 1. Batch update all matching transactions with the same merchant in Room
            val updatedCount = transactionRepo.batchCategorizeByMerchant(
                merchant = transaction.merchant,
                category = category,
                isDiscretionary = isDiscretionary,
                notes = updatedNotes
            )

            // Fallback: also ensure this exact transaction is updated if merchant was blank
            if (updatedCount == 0) {
                transactionRepo.updateTransaction(
                    transaction.copy(
                        category = category,
                        isDiscretionary = isDiscretionary,
                        notes = updatedNotes
                    )
                )
            }

            // 2. Save rule so future spends from this merchant are automatically categorized by AutoCategorizer
            var createdRuleId: String? = null
            if (rememberRule && transaction.merchant.isNotBlank()) {
                val rule = CategoryRule(
                    id = UUID.randomUUID().toString(),
                    keyword = trimmedMerchant,
                    category = category,
                    isDiscretionary = isDiscretionary,
                    isRecurringRent = isRecurringRent
                )
                transactionRepo.insertRule(rule)
                createdRuleId = rule.id
            }

            // 3. Record undo snapshot (keep stack bounded to 20 actions) and clear any stale skips
            if (undoStack.size >= 20) {
                undoStack.removeFirst()
            }
            undoStack.addLast(
                CategorizationUndoEntry(
                    previousTransactions = snapshot,
                    createdRuleId = createdRuleId,
                    merchantLabel = trimmedMerchant
                )
            )
            _canUndo.value = true
            val touchedIds = snapshot.map { it.id }.toSet()
            if (touchedIds.any { it in _skippedIds.value }) {
                _skippedIds.value = _skippedIds.value - touchedIds
            }

            // 4. Show batch feedback for 3 seconds, then clear it unless another swipe already replaced it
            val msg = if (updatedCount > 1) {
                "Auto-tagged $updatedCount '${transaction.merchant}' transactions as $category"
            } else {
                "Tagged '${transaction.merchant}' as $category"
            }
            showTemporaryBanner(msg)
        }
    }

    /** Updates just the category on a single transaction (used if edited from the receipt detail sheet). */
    fun updateTransactionCategory(transaction: Transaction, newCategory: String) {
        viewModelScope.launch {
            transactionRepo.updateTransaction(transaction.copy(category = newCategory))
        }
    }

    /** Saves edited transaction fields back to Room. */
    fun updateTransactionDetails(transaction: Transaction) {
        viewModelScope.launch {
            transactionRepo.updateTransaction(transaction)
        }
    }

    /** Flips the Discretionary (Want vs. Need) flag on a single transaction. */
    fun toggleDiscretionary(transaction: Transaction, isDiscretionary: Boolean) {
        viewModelScope.launch {
            transactionRepo.updateTransaction(transaction.copy(isDiscretionary = isDiscretionary))
        }
    }

    /** Permanently deletes a transaction from Room. */
    fun deleteTransaction(transaction: Transaction) {
        viewModelScope.launch {
            transactionRepo.deleteTransaction(transaction)
        }
    }

    /** Streams itemized receipt rows belonging to the given transaction. */
    fun getReceiptItems(transactionId: String): Flow<List<ReceiptItem>> =
        receiptRepo.getReceiptItems(transactionId)

    /** Creates a temporary camera capture file + URI for snapping a receipt. */
    fun createReceiptCaptureFile(): Pair<File, Uri> =
        receiptRepo.createReceiptCaptureFile()

    /** Copies a gallery image into internal app storage. */
    suspend fun savePickedImageToInternalStorage(uri: Uri): String =
        receiptRepo.savePickedImageToInternalStorage(uri)

    /** Runs ML Kit OCR on an attached receipt image and saves any detected line items. */
    fun attachReceipt(transactionId: String, imageUriString: String, onDone: ((Result<ParsedReceipt>) -> Unit)? = null) {
        viewModelScope.launch {
            isScanningReceipt.value = true
            try {
                val parsed = receiptRepo.processAndAttachReceipt(imageUriString, transactionId)
                onDone?.invoke(Result.success(parsed))
            } catch (e: Exception) {
                onDone?.invoke(Result.failure(e))
            } finally {
                isScanningReceipt.value = false
            }
        }
    }

    /** Manually adds a receipt line item via `ReceiptRepository`. */
    fun addReceiptItem(item: ReceiptItem) {
        viewModelScope.launch { receiptRepo.addReceiptItem(item) }
    }

    /** Updates an existing receipt line item via `ReceiptRepository`. */
    fun updateReceiptItem(item: ReceiptItem) {
        viewModelScope.launch { receiptRepo.updateReceiptItem(item) }
    }

    /** Deletes a receipt line item via `ReceiptRepository`. */
    fun deleteReceiptItem(item: ReceiptItem) {
        viewModelScope.launch { receiptRepo.deleteReceiptItem(item) }
    }

    /** Removes the receipt photo and items from a transaction. */
    fun removeReceipt(transactionId: String) {
        viewModelScope.launch { receiptRepo.removeReceipt(transactionId) }
    }

    /** Marks whether a transaction needs a receipt photo. */
    fun markNoReceiptNeeded(transactionId: String, noReceipt: Boolean = true) {
        viewModelScope.launch { transactionRepo.markNoReceiptNeeded(transactionId, noReceipt) }
    }
}
