/**
 * WHAT THIS FILE IS:
 * The "brain" (ViewModel) behind the CSV Bank Statement Importer. It reads a bank or Cash App CSV
 * spreadsheet, figures out which columns hold the date, merchant, and money (including banks that
 * split spending and deposits into separate Debit and Credit columns), skips rows that are already
 * saved in your database, auto-categorizes merchants, and inserts the new rows on confirmation.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Driven by `CsvImportScreen.kt`, which watches `state` and `parsedRows`.
 * - Calls `transactionRepo.getAllTransactions()` first to build a duplicate-detection set
 *   (`CsvDedupKey`), and `transactionRepo.categorizeMerchant(...)` (which runs `AutoCategorizer`)
 *   to apply your learned category rules to each imported row.
 * - Calls `transactionRepo.insertTransactions(...)` when you tap "Import All".
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to tweak: adding extra date formats to `dateFormats` or extra column header keywords
 *   (e.g. `"payee"`) if your bank uses unusual column names.
 * - Leave alone: `parseSignedAmount`, the separate `debitVal` / `creditVal` logic, and `CsvDedupKey`
 *   matching—those prevent duplicate imports and reversed Debit/Credit signs.
 */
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

/**
 * Represents the current step of the CSV import wizard shown by `CsvImportScreen`.
 */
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

/**
 * One cleaned, categorized row ready to preview on screen before saving into Room.
 */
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

/**
 * ViewModel that parses CSV statements in the background (`Dispatchers.IO`), deduplicates against
 * existing transactions, and batch-saves confirmed rows.
 */
@HiltViewModel
class CsvImportViewModel @Inject constructor(
    private val transactionRepo: TransactionRepository
) : ViewModel() {

    /** Current UI step (Idle -> Parsing -> Preview -> Importing -> Success / Error). */
    val state = MutableStateFlow<CsvImportState>(CsvImportState.Idle)
    /** List of non-duplicate rows parsed from the selected CSV file. */
    val parsedRows = MutableStateFlow<List<CsvParsedRow>>(emptyList())
    /** Indices of rows currently checked for import on the Preview screen. */
    val selectedRowIndices = MutableStateFlow<Set<Int>>(emptySet())

    /**
     * Opens and reads the chosen CSV file on a background I/O thread (`Dispatchers.IO`),
     * compares every row against existing transactions to skip duplicates, and updates `state`
     * to `Preview` (or `Error` if empty/unrecognized).
     */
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

                    // Row 0 is column headers (normalized to lowercase); the remaining rows are transactions.
                    val headers = allLines.first().map { it.trim().lowercase(Locale.US) }
                    val dataRows = allLines.drop(1)

                    // Build a fast lookup set of every transaction already stored in Room so re-importing
                    // the same bank statement never creates duplicate entries.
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

                    // Switch back to the Main thread to publish the preview list to the screen.
                    withContext(Dispatchers.Main) {
                        parsedRows.value = parseResult.rows
                        selectedRowIndices.value = parseResult.rows.indices.toSet()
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

    /** Fingerprint used to detect duplicates: same merchant + exact cents + Debit/Credit + calendar day. */
    private data class CsvDedupKey(
        val merchantKey: String,
        val cents: Long,
        val type: TransactionType,
        val epochDay: Long
    )

    /** Bundles the parsed rows together with counts of skipped duplicates and unreadable rows. */
    private data class CsvParseResult(
        val rows: List<CsvParsedRow>,
        val duplicateCount: Int,
        val skippedRowCount: Int
    )

    /**
     * Converts raw CSV money text like `"$1,234.56"`, `"-45.00"`, or accounting-style `"($12.50)"`
     * into a signed `Double` (negative if wrapped in parentheses or starting with `-`).
     */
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

    /**
     * Matches CSV header names to columns, handles either a single Amount column OR separate
     * Debit/Credit columns, parses dates, skips duplicates in `existingKeys`, and applies
     * `AutoCategorizer` rules via `transactionRepo.categorizeMerchant(...)`.
     */
    private suspend fun parseRowsWithHeaders(
        headers: List<String>,
        rows: List<Array<String>>,
        existingKeys: Set<CsvDedupKey>
    ): CsvParseResult {
        val isCashApp = headers.any { it.contains("transaction type") || it.contains("currency amount") || it.contains("cash app") }

        // Locate column positions flexibly so different banks' column orders all work.
        val dateIdx = headers.indexOfFirst { it.contains("date") }
        val amountIdx = headers.indexOfFirst { it.contains("amount") || it.contains("total") }
        val debitIdx = headers.indexOfFirst { it.contains("debit") || it.contains("withdrawal") || it.contains("outflow") }
        val creditIdx = headers.indexOfFirst { it.contains("credit") || it.contains("deposit") || it.contains("inflow") }
        val typeIdx = headers.indexOfFirst { it == "type" || it.contains("transaction type") }
        val descIdx = headers.indexOfFirst { it.contains("description") || it.contains("merchant") || it.contains("to/from") || it.contains("name") }

        // Bail out if the file has no recognizable money columns at all.
        if (amountIdx < 0 && debitIdx < 0 && creditIdx < 0) {
            return CsvParseResult(emptyList(), 0, rows.size)
        }

        val results = mutableListOf<CsvParsedRow>()
        var duplicateCount = 0
        var skippedRowCount = 0
        val zone = ZoneId.systemDefault()
        // Try common US & ISO date formats in strict mode (`isLenient = false`) so invalid dates don't silently shift.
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
            // Check separate Debit and Credit columns first (many banks leave one blank and fill the other).
            val debitVal = if (debitIdx >= 0) parseSignedAmount(row.getOrNull(debitIdx))?.let { abs(it) }?.takeIf { it > 0.0 } else null
            val creditVal = if (creditIdx >= 0) parseSignedAmount(row.getOrNull(creditIdx))?.let { abs(it) }?.takeIf { it > 0.0 } else null
            val singleAmount = if (amountIdx >= 0) parseSignedAmount(row.getOrNull(amountIdx)) else null

            // Turn separate Debit/Credit values into one signed number (negative = Debit/outflow, positive = Credit/inflow).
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

            // Parse the date column into epoch milliseconds, skipping summary/footer rows with unparseable dates.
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
            // Determine whether money went out (DEBIT) or came in (CREDIT) using columns, sign, or Cash App keywords.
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
            // Skip this row if an identical transaction already exists in Room.
            if (existingKeys.contains(dedupKey)) {
                duplicateCount++
                continue
            }

            // Auto-categorize via repository rules (runs AutoCategorizer using your learned CategoryRules)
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

    /** Toggles whether a single previewed row at `index` will be imported. */
    fun toggleRowSelection(index: Int) {
        val current = selectedRowIndices.value.toMutableSet()
        if (current.contains(index)) current.remove(index) else current.add(index)
        selectedRowIndices.value = current
    }

    /** Checks every parsed row in the Preview list for import. */
    fun selectAllRows() {
        selectedRowIndices.value = parsedRows.value.indices.toSet()
    }

    /** Unchecks every parsed row in the Preview list. */
    fun deselectAllRows() {
        selectedRowIndices.value = emptySet()
    }

    /**
     * Converts selected `parsedRows` into Room `Transaction` records tagged with
     * `TransactionSource.CSV` and inserts them in one batch.
     */
    fun confirmImport() {
        val selected = selectedRowIndices.value
        val rows = parsedRows.value.filterIndexed { index, _ -> index in selected }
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

    /** Clears preview rows, selections, and returns the importer back to the Idle file-picker screen. */
    fun reset() {
        parsedRows.value = emptyList()
        selectedRowIndices.value = emptySet()
        state.value = CsvImportState.Idle
    }
}
