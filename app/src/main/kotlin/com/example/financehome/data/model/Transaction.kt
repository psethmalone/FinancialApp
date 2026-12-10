/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: Transaction.kt
 * ============================================================================
 * (a) What this file is:
 *     The core database table blueprint (`@Entity`) for every money movement
 *     in the app—every purchase, bill payment, refund, or deposit.
 *
 *     What is a database table (`@Entity`)?
 *     `@Entity(tableName = "transactions")` creates a spreadsheet-like table
 *     named `transactions` inside the phone's SQLite database. Each row is one
 *     purchase or deposit, and each property (`amount`, `merchant`, `category`)
 *     is a column.
 *
 * (b) How it connects to the rest of the app:
 *     - `TransactionDao` saves, updates, and streams `Transaction` rows to the
 *       Dashboard, Transactions, Receipts, Bills, and Travel Expense screens.
 *     - `ReceiptItem`, `Bill`, `Debt`, and `RefundableExpenseEntity` can all
 *       link back to a `Transaction` via its `id`.
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Comments only.
 *     - Leave alone: `tableName = "transactions"`, enum names (`DEBIT`, `CREDIT`,
 *       `NOTIFICATION`, `CSV`, `MANUAL`), and column names/types/defaults
 *       (editing them requires a matching database migration in `AppDatabase.kt`).
 * ============================================================================
 */
package com.example.financehome.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

// ---------------------------------------------------------------------------
// Enums
// ---------------------------------------------------------------------------

/**
 * Direction of money flow:
 * - `DEBIT`: Money leaving your account (spending, bills, purchases).
 * - `CREDIT`: Money coming in (income, refunds, reimbursements).
 */
enum class TransactionType { DEBIT, CREDIT }

/**
 * How this transaction entered the app:
 * - `NOTIFICATION`: Captured automatically from a bank/card phone alert.
 * - `CSV`: Imported from a bank statement CSV file.
 * - `MANUAL`: Typed in by hand.
 */
enum class TransactionSource { NOTIFICATION, CSV, MANUAL }

// ---------------------------------------------------------------------------
// Entity
// ---------------------------------------------------------------------------

/**
 * Represents a single financial transaction captured from a notification,
 * imported from CSV, or entered manually by the user, stored in the
 * `transactions` database table (`@Entity`).
 *
 * [isDiscretionary] is used for opportunity-cost calculations — discretionary
 * spending is spending that could theoretically have been invested instead.
 *
 * [isSynced] tracks whether this record has been successfully pushed to the
 * remote backend; defaults to false on creation.
 *
 * Fields:
 * - [id]: Unique UUID string identifying this row (`@PrimaryKey`).
 * - [amount]: Dollar amount of the transaction (always positive; [type] shows direction).
 * - [merchant]: Store, person, or company name (e.g., `"Target"`, `"Shell"`).
 * - [category]: Budget category (e.g., `"Groceries"`, `"Dining"`, `"Utilities"`).
 * - [type]: [TransactionType.DEBIT] (expense) or [TransactionType.CREDIT] (income/refund).
 * - [source]: Where the record came from ([TransactionSource]).
 * - [timestampMillis]: Exact date & time of the transaction in milliseconds since Jan 1, 1970.
 * - [rawNotificationText]: Original raw alert text if captured from a notification; `null` otherwise.
 * - [notes]: Optional user memo; `null` if blank.
 * - [isDiscretionary]: `true` for Wants/optional spending, `false` for Needs/bills/work expenses.
 * - [isSynced]: `true` if pushed to remote backup; defaults to `false`.
 * - [receiptImageUri]: File path/URI to an attached receipt photo; defaults to `null`.
 * - [hasItemizedReceipt]: `true` if individual [ReceiptItem] lines were added; defaults to `false`.
 * - [noReceiptNeeded]: `true` if the user dismissed the "missing receipt" reminder; defaults to `false`.
 * - [linkedBillId]: ID of the [Bill] this transaction paid, if any; defaults to `null`.
 * - [linkedDebtId]: ID of the [Debt] this transaction paid, if any; defaults to `null`.
 * - [isReimbursable]: `true` if this is a work/travel expense expected to be paid back; defaults to `false`.
 * - [reimbursementStatus]: Tracking status (`"NONE"`, `"PENDING"`, `"SUBMITTED"`, `"REIMBURSED"`); defaults to `"NONE"`.
 * - [linkedTravelExpenseId]: ID of the matching [RefundableExpenseEntity] in Travel; defaults to `null`.
 * - [yardNumber]: Optional job-site / yard number tag for work expenses; defaults to `null`.
 */
@Entity(tableName = "transactions")
data class Transaction(
    @PrimaryKey val id: String,                    // UUID
    val amount: Double,
    val merchant: String,
    val category: String,
    val type: TransactionType,
    val source: TransactionSource,
    val timestampMillis: Long,
    val rawNotificationText: String?,
    val notes: String?,
    val isDiscretionary: Boolean,
    val isSynced: Boolean = false,
    val receiptImageUri: String? = null,
    val hasItemizedReceipt: Boolean = false,
    val noReceiptNeeded: Boolean = false,
    val linkedBillId: String? = null,
    val linkedDebtId: String? = null,
    val isReimbursable: Boolean = false,
    val reimbursementStatus: String = "NONE",
    val linkedTravelExpenseId: String? = null,
    val yardNumber: String? = null
)
