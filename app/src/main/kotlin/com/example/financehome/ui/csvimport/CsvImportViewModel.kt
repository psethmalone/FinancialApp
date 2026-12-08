package com.example.financehome.ui.csvimport

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionSource
import com.example.financehome.data.model.TransactionType
import com.example.financehome.data.repository.TransactionRepository
import com.opencsv.CSVReader
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.roundToLong

sealed class CsvImportState {
    object Idle : CsvImportState()
    object Parsing : CsvImportState()
    data class Preview(
        val totalRows: Int,
        val duplicateCount: Int = 0,
        val skippedRowCount: Int = 0
    ) : CsvImportState()
    object Importing : CsvImportState()
    data class Success(val count: Int) : CsvImportState()
    data class Error(val message: String) : CsvImportState()
}

data class CsvParsedRow(
    val merchant: String,
    val amount: Double,
    val type: TransactionType,
    val dateText: String,
    val timestampMillis: Long,
    val category: String = "Uncategorized",
    val isDiscretionary: Boolean = true,
    val isRecurringRent: Boolean = false
)

@HiltViewModel
class CsvImportViewModel @Inject constructor(
    private val transactionRepo: TransactionRepository
) : ViewModel() {

    val state = MutableStateFlow<CsvImportState>(CsvImportState.Idle)
    val parsedRows = MutableStateFlow<List<CsvParsedRow>>(emptyList())

    fun parseFile(context: Context, uri: Uri) {
        viewModelScope.launch {
            state.value = CsvImportState.Parsing
            withContext(Dispatchers.IO) {
                try {
                    val inputStream = context.contentResolver.openInputStream(uri)
                        ?: throw IllegalArgumentException("Could not open file")

                    val reader = CSVReader(InputStreamReader(inputStream))
                    val allLines = reader.readAll()
                    reader.close()

                    if (allLines.isEmpty()) {
                        withContext(Dispatchers.Main) {
                            state.value = CsvImportState.Error("CSV file is empty.")
                        }
                        return@withContext
                    }

                    val headers = allLines.first().map { it.trim().lowercase(Locale.US) }
                    val dataRows = allLines.drop(1)
                    val existingKeys = transactionRepo.getAllTransactions().first().map { tx ->
                        val localDay = Instant.ofEpochMilli(tx.timestampMillis)
                            .atZone(ZoneId.systemDefault())
                            .toLocalDate()
                            .toEpochDay()
                        CsvDedupKey(
                            merchantKey = tx.merchant.trim().lowercase(Locale.US),
                            cents = (abs(tx.amount) * 100.0).roundToLong(),
                            type = tx.type,
                            epochDay = localDay
                        )
                    }.toSet()

                    val parseResult = parseRowsWithHeaders(headers, dataRows, existingKeys)

                    if (parseResult.rows.isEmpty()) {
                        val msg = if (parseResult.duplicateCount > 0) {
                            "All ${parseResult.duplicateCount} CSV rows already exist in your transactions."
                        } else {
                            "Could not find recognizable transactions in this CSV."
                        }
                        withContext(Dispatchers.Main) {
                            state.value = CsvImportState.Error(msg)
                        }
                        return@withContext
                    }

                    withContext(Dispatchers.Main) {
                        parsedRows.value = parseResult.rows
                        state.value = CsvImportState.Preview(
                            totalRows = parseResult.rows.size,
                            duplicateCount = parseResult.duplicateCount,
                            skippedRowCount = parseResult.skippedRowCount
                        )
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        state.value = CsvImportState.Error(e.message ?: "Failed to read CSV")
                    }
                }
            }
        }
    }

    private data class CsvDedupKey(
        val merchantKey: String,
        val cents: Long,
        val type: TransactionType,
        val epochDay: Long
    )

    private data class CsvParseResult(
        val rows: List<CsvParsedRow>,
        val duplicateCount: Int,
        val skippedRowCount: Int
    )

    private fun parseSignedAmount(raw: String?): Double? {
        val cleaned = raw?.trim().orEmpty()
        if (cleaned.isEmpty()) return null
        val isParenNeg = cleaned.startsWith("(") && cleaned.endsWith(")")
        val normalized = cleaned
            .removePrefix("(")
            .removeSuffix(")")
            .replace("$", "")
            .replace(",", "")
            .trim()
        val num = normalized.toDoubleOrNull() ?: return null
        return if (isParenNeg) -abs(num) else num
    }

    private suspend fun parseRowsWithHeaders(
        headers: List<String>,
        rows: List<Array<String>>,
        existingKeys: Set<CsvDedupKey>
    ): CsvParseResult {
        val isCashApp = headers.any { it.contains("transaction type") || it.contains("currency amount") || it.contains("cash app") }

        val dateIdx = headers.indexOfFirst { it.contains("date") }
        val amountIdx = headers.indexOfFirst { it.contains("amount") || it.contains("total") }
        val debitIdx = headers.indexOfFirst { it.contains("debit") || it.contains("withdrawal") || it.contains("outflow") }
        val creditIdx = headers.indexOfFirst { it.contains("credit") || it.contains("deposit") || it.contains("inflow") }
        val typeIdx = headers.indexOfFirst { it == "type" || it.contains("transaction type") }
        val descIdx = headers.indexOfFirst { it.contains("description") || it.contains("merchant") || it.contains("to/from") || it.contains("name") }

        if (amountIdx < 0 && debitIdx < 0 && creditIdx < 0) {
            return CsvParseResult(emptyList(), 0, rows.size)
        }

        val results = mutableListOf<CsvParsedRow>()
        var duplicateCount = 0
        var skippedRowCount = 0
        val zone = ZoneId.systemDefault()
        val dateFormats = listOf(
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd",
            "MM/dd/yyyy",
            "M/d/yyyy",
            "MM/dd/yy"
        ).map { pattern ->
            SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
        }

        for (row in rows) {
            val debitVal = if (debitIdx >= 0) parseSignedAmount(row.getOrNull(debitIdx))?.let { abs(it) }?.takeIf { it > 0.0 } else null
            val creditVal = if (creditIdx >= 0) parseSignedAmount(row.getOrNull(creditIdx))?.let { abs(it) }?.takeIf { it > 0.0 } else null
            val singleAmount = if (amountIdx >= 0) parseSignedAmount(row.getOrNull(amountIdx)) else null

            val resolvedSignedAmount: Double = when {
                debitVal != null && creditVal == null -> -debitVal
                creditVal != null && debitVal == null -> creditVal
                singleAmount != null -> singleAmount
                else -> {
                    skippedRowCount++
                    continue
                }
            }
            if (resolvedSignedAmount == 0.0) {
                skippedRowCount++
                continue
            }

            val rawDate = if (dateIdx >= 0) row.getOrNull(dateIdx)?.trim().orEmpty() else ""
            val timestamp: Long = if (dateIdx >= 0) {
                var parsedMs: Long? = null
                if (rawDate.isNotEmpty()) {
                    for (df in dateFormats) {
                        try {
                            val d = df.parse(rawDate)
                            if (d != null) {
                                parsedMs = d.time
                                break
                            }
                        } catch (_: Exception) {}
                    }
                }
                if (parsedMs == null) {
                    skippedRowCount++
                    continue
                }
                parsedMs
            } else {
                System.currentTimeMillis()
            }

            val merchant = (if (descIdx >= 0) row.getOrNull(descIdx) else null)
                ?.trim()
                ?.ifEmpty { "Bank Transaction" }
                ?: "Bank Transaction"
            val typeCol = if (typeIdx >= 0) row.getOrNull(typeIdx)?.trim().orEmpty() else ""
            val isDebit = when {
                debitVal != null && creditVal == null -> true
                creditVal != null && debitVal == null -> false
                else -> resolvedSignedAmount < 0 ||
                    typeCol.contains("debit", ignoreCase = true) ||
                    (isCashApp && row.any { it.contains("payment", ignoreCase = true) || it.contains("sent", ignoreCase = true) })
            }
            val absAmount = abs(resolvedSignedAmount)
            val txType = if (isDebit) TransactionType.DEBIT else TransactionType.CREDIT
            val epochDay = Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate().toEpochDay()
            val dedupKey = CsvDedupKey(
                merchantKey = merchant.lowercase(Locale.US),
                cents = (absAmount * 100.0).roundToLong(),
                type = txType,
                epochDay = epochDay
            )
            if (existingKeys.contains(dedupKey)) {
                duplicateCount++
                continue
            }

            // Auto-categorize via repository rules
            val match = transactionRepo.categorizeMerchant(merchant)

            results.add(
                CsvParsedRow(
                    merchant = merchant,
                    amount = absAmount,
                    type = txType,
                    dateText = rawDate.ifEmpty { Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate().toString() },
                    timestampMillis = timestamp,
                    category = match.category,
                    isDiscretionary = match.isDiscretionary,
                    isRecurringRent = match.isRecurringRent
                )
            )
        }

        return CsvParseResult(results, duplicateCount, skippedRowCount)
    }

    fun confirmImport() {
        val rows = parsedRows.value
        if (rows.isEmpty()) return

        viewModelScope.launch {
            state.value = CsvImportState.Importing
            val entities = rows.map { r ->
                val rentNote = if (r.isRecurringRent) "Monthly Rent / Fixed Obligation" else "Imported from CSV (${r.dateText})"
                Transaction(
                    id = UUID.randomUUID().toString(),
                    amount = r.amount,
                    merchant = r.merchant,
                    category = r.category,
                    type = r.type,
                    source = TransactionSource.CSV,
                    timestampMillis = r.timestampMillis,
                    rawNotificationText = null,
                    notes = rentNote,
                    isDiscretionary = r.isDiscretionary,
                    isSynced = false
                )
            }
            transactionRepo.insertTransactions(entities)
            state.value = CsvImportState.Success(entities.size)
        }
    }

    fun reset() {
        parsedRows.value = emptyList()
        state.value = CsvImportState.Idle
    }
}
