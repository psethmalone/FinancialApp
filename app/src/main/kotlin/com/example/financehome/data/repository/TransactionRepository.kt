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

@Singleton
class TransactionRepository @Inject constructor(
    private val transactionDao: TransactionDao,
    private val categoryRuleDao: CategoryRuleDao
) {

    fun getAllTransactions(): Flow<List<Transaction>> =
        transactionDao.getAllTransactions()

    fun getDiscretionaryTransactions(): Flow<List<Transaction>> =
        transactionDao.getDiscretionaryTransactions()

    fun getUncategorizedTransactions(): Flow<List<Transaction>> =
        transactionDao.getAllTransactions().map { list ->
            list.filter { it.category.equals("Uncategorized", ignoreCase = true) }
        }

    fun getTransactionsMissingReceipts(limit: Int = 10): Flow<List<Transaction>> =
        transactionDao.getTransactionsMissingReceipts(limit)

    fun getSpendingTotalByCategory(): Flow<List<CategoryTotal>> =
        transactionDao.getSpendingTotalByCategory()

    fun getTransactionsByDateRange(startMs: Long, endMs: Long): Flow<List<Transaction>> =
        transactionDao.getTransactionsByDateRange(startMs, endMs)

    fun getMonthlySpendingTotal(year: Int, month: Int): Flow<Double> {
        val yearMonth = YearMonth.of(year, month)
        val startMs = yearMonth.atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        val endMs = yearMonth.atEndOfMonth().atTime(23, 59, 59).toInstant(ZoneOffset.UTC).toEpochMilli()

        return transactionDao.getTransactionsByDateRange(startMs, endMs).map { transactions ->
            transactions.filter { it.type == TransactionType.DEBIT }.sumOf { it.amount }
        }
    }

    fun getSpendingBetween(startMs: Long, endMs: Long): Flow<Double> =
        transactionDao.getSpendingBetween(startMs, endMs)

    suspend fun getSpendingBetweenSync(startMs: Long, endMs: Long): Double =
        transactionDao.getSpendingBetweenSync(startMs, endMs)

    suspend fun insertTransaction(t: Transaction) = transactionDao.insertTransaction(t)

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

    suspend fun insertTransactions(list: List<Transaction>) = transactionDao.insertTransactions(list)

    suspend fun updateTransaction(t: Transaction) = transactionDao.updateTransaction(t)

    suspend fun deleteTransaction(t: Transaction) = transactionDao.deleteTransaction(t)

    // Category Rules operations
    fun getAllRules(): Flow<List<CategoryRule>> = categoryRuleDao.getAllRules()

    suspend fun insertRule(rule: CategoryRule) = categoryRuleDao.insertRule(rule)

    suspend fun deleteRule(rule: CategoryRule) = categoryRuleDao.deleteRule(rule)

    suspend fun deleteRuleById(id: String) = categoryRuleDao.deleteRuleById(id)

    suspend fun purgeMalformedRules(): Int = categoryRuleDao.purgeMalformedRules()

    suspend fun categorizeMerchant(merchant: String): CategorizationResult {
        val userRules = categoryRuleDao.getAllRulesList()
        return AutoCategorizer.categorize(merchant, userRules)
    }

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

    suspend fun markNoReceiptNeeded(id: String, noReceipt: Boolean = true) {
        transactionDao.markNoReceiptNeeded(id, noReceipt)
    }

    suspend fun markAllMissingAsNoReceipt() {
        transactionDao.markAllMissingAsNoReceipt()
    }

    suspend fun updateTransactionLinks(
        id: String,
        billId: String?,
        debtId: String?,
        isDiscretionary: Boolean = false,
        noReceiptNeeded: Boolean = true
    ): Int {
        return transactionDao.updateTransactionLinks(id, billId, debtId, isDiscretionary, noReceiptNeeded)
    }

    suspend fun getTransactionsForDebt(debtId: String): List<Transaction> =
        transactionDao.getTransactionsForDebt(debtId)

    suspend fun getTransactionById(id: String): Transaction? = transactionDao.getTransactionById(id)
}
