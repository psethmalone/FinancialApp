/**
 * WHAT THIS FILE IS:
 * This is the app's "Bank Transaction & Category Manager" (a Repository). It sits between the
 * phone's Room database (`TransactionDao` and `CategoryRuleDao`) and the screens that show
 * your purchases, spending totals, swipe-to-categorize cards, and receipt queues.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Screens listen to `Flow` streams (`getAllTransactions`, `getDiscretionaryTransactions`,
 *   `getSpendingTotalByCategory`) that update live whenever a purchase is added or edited.
 * - Uses `AutoCategorizer` (from `domain`) together with saved user `CategoryRule` rows to
 *   guess categories for merchant names.
 * - `ObligationTransactionSyncHelper` calls `updateTransactionLinks`, `getTransactionsForDebt`,
 *   and `deleteTransaction` so linked bills and debts stay in sync when transactions change.
 *
 * SAFE TO EDIT vs. LEAVE ALONE:
 * - SAFE: Default `"Uncategorized"` fallback label or `limit = 10` for missing-receipt queries.
 * - LEAVE ALONE: DAO calls and `updateTransactionLinks` parameters—other helpers rely on them
 *   to keep bill/debt links consistent.
 */
package com.example.financehome.data.repository

import com.example.financehome.data.local.CategoryRuleDao
import com.example.financehome.data.local.CategoryTotal
import com.example.financehome.data.local.TransactionDao
import com.example.financehome.data.model.CategoryRule
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionType
import com.example.financehome.domain.AutoCategorizer
import com.example.financehome.domain.CategorizationResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.YearMonth
import java.time.ZoneOffset
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Singleton Repository providing live `Flow` streams and background `suspend` write helpers for
 * bank transactions and user-created category rules.
 */
@Singleton
class TransactionRepository @Inject constructor(
    private val transactionDao: TransactionDao,
    private val categoryRuleDao: CategoryRuleDao
) {

    /** Live stream of all saved transactions, automatically updated whenever the database changes. */
    fun getAllTransactions(): Flow<List<Transaction>> =
        transactionDao.getAllTransactions()

    /** Live stream of discretionary (non-bill, non-debt, non-reimbursable) purchases. */
    fun getDiscretionaryTransactions(): Flow<List<Transaction>> =
        transactionDao.getDiscretionaryTransactions()

    /** Live stream filtered in memory to transactions still labeled `"Uncategorized"`. */
    fun getUncategorizedTransactions(): Flow<List<Transaction>> =
        transactionDao.getAllTransactions().map { list ->
            list.filter { it.category.equals("Uncategorized", ignoreCase = true) }
        }

    /** Live stream of up to [limit] recent purchases that don't yet have a receipt attached. */
    fun getTransactionsMissingReceipts(limit: Int = 10): Flow<List<Transaction>> =
        transactionDao.getTransactionsMissingReceipts(limit)

    /** Live stream of summed spending grouped by category name for charts and breakdowns. */
    fun getSpendingTotalByCategory(): Flow<List<CategoryTotal>> =
        transactionDao.getSpendingTotalByCategory()

    /** Live stream of transactions whose timestamp falls between [startMs] and [endMs]. */
    fun getTransactionsByDateRange(startMs: Long, endMs: Long): Flow<List<Transaction>> =
        transactionDao.getTransactionsByDateRange(startMs, endMs)

    /**
     * Live stream of total DEBIT spending for a given [year] and [month] (1–12), computed by
     * summing all debit transactions between the 1st and last second of that UTC month.
     */
    fun getMonthlySpendingTotal(year: Int, month: Int): Flow<Double> {
        val yearMonth = YearMonth.of(year, month)
        val startMs = yearMonth.atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        val endMs = yearMonth.atEndOfMonth().atTime(23, 59, 59).toInstant(ZoneOffset.UTC).toEpochMilli()

        return transactionDao.getTransactionsByDateRange(startMs, endMs).map { transactions ->
            transactions.filter { it.type == TransactionType.DEBIT }.sumOf { it.amount }
        }
    }

    /** Live stream of total spending between [startMs] and [endMs] calculated directly in SQLite. */
    fun getSpendingBetween(startMs: Long, endMs: Long): Flow<Double> =
        transactionDao.getSpendingBetween(startMs, endMs)

    /** One-shot (`suspend`) version of [getSpendingBetween] for background workers/calculators. */
    suspend fun getSpendingBetweenSync(startMs: Long, endMs: Long): Double =
        transactionDao.getSpendingBetweenSync(startMs, endMs)

    /** Inserts or replaces a single [Transaction] row in Room. */
    suspend fun insertTransaction(t: Transaction) = transactionDao.insertTransaction(t)

    /**
     * Creates a new `MANUAL` transaction from user-entered form fields and saves it to Room.
     * Blank categories default to `"Uncategorized"`.
     */
    suspend fun addManualTransaction(
        amount: Double,
        merchant: String,
        category: String,
        type: TransactionType = TransactionType.DEBIT,
        notes: String? = null,
        isDiscretionary: Boolean = true
    ): Transaction {
        val transaction = Transaction(
            id = java.util.UUID.randomUUID().toString(),
            amount = amount,
            merchant = merchant.trim(),
            category = category.trim().ifEmpty { "Uncategorized" },
            type = type,
            source = com.example.financehome.data.model.TransactionSource.MANUAL,
            timestampMillis = System.currentTimeMillis(),
            rawNotificationText = null,
            notes = notes?.trim()?.ifEmpty { null },
            isDiscretionary = isDiscretionary,
            isSynced = false
        )
        transactionDao.insertTransaction(transaction)
        return transaction
    }

    /** Bulk-inserts a list of transactions (for example during CSV/SMS import). */
    suspend fun insertTransactions(list: List<Transaction>) = transactionDao.insertTransactions(list)

    /** Saves edits to an existing transaction [t]. */
    suspend fun updateTransaction(t: Transaction) = transactionDao.updateTransaction(t)

    /** Removes [t] from the database (prefer `ObligationTransactionSyncHelper.deleteTransactionAndRollback` if linked). */
    suspend fun deleteTransaction(t: Transaction) = transactionDao.deleteTransaction(t)

    // Category Rules operations
    /** Live stream of custom merchant-to-category rules created by the user. */
    fun getAllRules(): Flow<List<CategoryRule>> = categoryRuleDao.getAllRules()

    /** Saves a new or updated merchant [rule]. */
    suspend fun insertRule(rule: CategoryRule) = categoryRuleDao.insertRule(rule)

    /** Updates an existing merchant [rule] in place. */
    suspend fun updateRule(rule: CategoryRule) = categoryRuleDao.updateRule(rule)

    /** Deletes a custom [rule]. */
    suspend fun deleteRule(rule: CategoryRule) = categoryRuleDao.deleteRule(rule)

    /** Deletes a custom category rule by its [id]. */
    suspend fun deleteRuleById(id: String) = categoryRuleDao.deleteRuleById(id)

    /** Cleans up any broken/blank category rules in the database. */
    suspend fun purgeMalformedRules(): Int = categoryRuleDao.purgeMalformedRules()

    /**
     * Asks `AutoCategorizer` to pick the best category for [merchant] by checking the user's
     * saved `CategoryRule`s first, then falling back to built-in merchant keyword rules.
     */
    suspend fun categorizeMerchant(merchant: String): CategorizationResult {
        val userRules = categoryRuleDao.getAllRulesList()
        return AutoCategorizer.categorize(merchant, userRules)
    }

    /** Updates every existing transaction matching [merchant] to use [category] and [isDiscretionary]. */
    suspend fun batchCategorizeByMerchant(
        merchant: String,
        category: String,
        isDiscretionary: Boolean,
        notes: String?
    ): Int {
        return transactionDao.updateCategoryForMerchant(
            merchant = merchant.trim(),
            category = category,
            isDiscretionary = isDiscretionary,
            notes = notes
        )
    }

    /** Flags transaction [id] as not needing a receipt photo so it leaves the missing-receipt queue. */
    suspend fun markNoReceiptNeeded(id: String, noReceipt: Boolean = true) {
        transactionDao.markNoReceiptNeeded(id, noReceipt)
    }

    /** Marks all transactions currently missing a receipt as "No Receipt Needed". */
    suspend fun markAllMissingAsNoReceipt() {
        transactionDao.markAllMissingAsNoReceipt()
    }

    /**
     * Updates the [billId] and [debtId] link columns on transaction [id].
     * Called by `ObligationTransactionSyncHelper` whenever a transaction is linked or unlinked.
     */
    suspend fun updateTransactionLinks(
        id: String,
        billId: String?,
        debtId: String?,
        isDiscretionary: Boolean = false,
        noReceiptNeeded: Boolean = true
    ): Int {
        return transactionDao.updateTransactionLinks(id, billId, debtId, isDiscretionary, noReceiptNeeded)
    }

    /** Returns all transactions currently linked to [debtId] (used when rolling back a debt payment). */
    suspend fun getTransactionsForDebt(debtId: String): List<Transaction> =
        transactionDao.getTransactionsForDebt(debtId)

    /** Looks up a single transaction by its [id], or returns `null` if it doesn't exist. */
    suspend fun getTransactionById(id: String): Transaction? = transactionDao.getTransactionById(id)
}
