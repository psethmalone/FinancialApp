/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: BillOccurrenceEntity.kt
 * ============================================================================
 * (a) What this file is:
 *     The database table blueprint for a single specific due-date instance of a
 *     bill (for example, "Rent due on May 1, 2026" as separate from "Rent due
 *     on June 1, 2026").
 *
 *     What is a database table (`@Entity`)?
 *     It's a saved spreadsheet tab inside the phone (`bill_occurrences`).
 *     Unlike the `bills` table—which stores the general rule ("Rent is $1,500
 *     every month")—this table tracks whether each individual calendar date
 *     was paid, when it was paid, and which bank transaction paid it.
 *
 * (b) How it connects to the rest of the app:
 *     - `ForeignKey` links every row here to a parent `Bill` in `Bill.kt`.
 *       `onDelete = ForeignKey.CASCADE` means if you delete a bill, Android
 *       automatically cleans up all of its occurrence rows so no orphan data
 *       is left behind.
 *     - `BillOccurrenceDao` reads and updates these rows.
 *     - The Bills & Calendar screens call `isBillPaidForDate(...)` at the
 *       bottom to quickly check if a specific date is paid.
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Default values like `amount: Double = 0.0` only if needed.
 *     - Leave alone: `tableName`, `primaryKeys`, `foreignKeys`, `indices`, and
 *       column names/types (editing them requires a database migration).
 * ============================================================================
 */
package com.example.financehome.data.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

// A "typealias" is just a nickname: anywhere code writes RecurringBillEntity, it means Bill.
typealias RecurringBillEntity = Bill

/**
 * Database table row tracking one specific scheduled due date of a [Bill].
 *
 * Notice `primaryKeys = ["billId", "dueDateEpochDay"]`: together, the bill ID
 * and the due date form a unique pair so there can only be one tracking row
 * per bill per due date. `indices` act like a book index so searches by `billId`
 * or `dueDateEpochDay` stay super fast.
 *
 * Fields:
 * - [billId]: ID of the parent [Bill] this occurrence belongs to.
 * - [dueDateEpochDay]: Scheduled due date stored as days since Jan 1, 1970.
 * - [isPaid]: `true` if this specific occurrence has been paid; defaults to `false`.
 * - [paidDateEpochDay]: Actual day the payment happened (in epoch days); `null` if unpaid.
 * - [matchedTransactionId]: ID of the [Transaction] that settled this bill; `null` if manually checked off.
 * - [amount]: Dollar amount for this specific occurrence; defaults to `0.0`.
 */
@Entity(
    tableName = "bill_occurrences",
    primaryKeys = ["billId", "dueDateEpochDay"],
    foreignKeys = [
        ForeignKey(
            entity = Bill::class,
            parentColumns = ["id"],
            childColumns = ["billId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("billId"),
        Index("dueDateEpochDay")
    ]
)
data class BillOccurrenceEntity(
    val billId: String,
    val dueDateEpochDay: Long,
    val isPaid: Boolean = false,
    val paidDateEpochDay: Long? = null,
    val matchedTransactionId: String? = null,
    val amount: Double = 0.0
)

/**
 * Helper extension function on a list of [BillOccurrenceEntity] rows.
 * Looks up whether [billId] on [dueDate] has a recorded paid status.
 * Returns `true` (paid), `false` (recorded unpaid), or `null` (no occurrence row exists yet).
 */
fun List<BillOccurrenceEntity>.isBillPaidForDate(billId: String, dueDate: java.time.LocalDate): Boolean? = try {
    // Search the list for the first row matching both the bill ID and exact epoch day, then grab its isPaid flag.
    firstOrNull { it.billId == billId && it.dueDateEpochDay == dueDate.toEpochDay() }?.isPaid
} catch (_: Throwable) {
    // If anything unexpected goes wrong during lookup, safely return null ("unknown") instead of crashing.
    null
}
