/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: ReceiptItem.kt
 * ============================================================================
 * (a) What this file is:
 *     The database table blueprint (`@Entity`) for individual line items on an
 *     itemized store receipt (for example, "Milk $3.99", "Gas $42.00", "Tax $2.15")
 *     attached to a single bank transaction.
 *
 * (b) How it connects to the rest of the app:
 *     - `ForeignKey` links every `ReceiptItem` to its parent `Transaction`.
 *       `onDelete = ForeignKey.CASCADE` ensures that deleting a transaction
 *       automatically deletes all of its receipt line items too.
 *     - `ReceiptDao` saves, queries, and sums these line items by
 *       `ReceiptItemCategory` so the Receipt Analytics screen can show how
 *       much of a Walmart/Target trip went to groceries vs. household vs. tax.
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: The friendly `displayName` or `emoji` inside
 *       `ReceiptItemCategory` (for example, changing `"🧻"` or `"Fuel / Gas"`).
 *     - Leave alone: The enum identifiers (`GROCERY`, `FUEL`, etc.), `tableName`,
 *       `foreignKeys`, `indices`, and field names/types.
 * ============================================================================
 */
package com.example.financehome.data.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * Categories for individual items scanned or typed onto a receipt.
 * Each item carries a user-facing [displayName] and an [emoji] icon.
 */
enum class ReceiptItemCategory(val displayName: String, val emoji: String) {
    GROCERY("Groceries", "🛒"),
    FUEL("Fuel / Gas", "⛽"),
    HOUSEHOLD("Household", "🧻"),
    ELECTRONICS("Electronics", "🔌"),
    CLOTHING("Clothing", "👕"),
    TAX("Tax", "🧾"),
    OTHER("Other", "📦")
}

/**
 * Database table (`receipt_items`) storing one itemized line from a store receipt.
 *
 * Fields:
 * - [id]: Auto-generated unique ID (UUID) for this line item (`@PrimaryKey`).
 * - [transactionId]: ID of the parent [Transaction] this receipt belongs to.
 * - [name]: Item description (e.g., `"Bananas"` or `"Unleaded Fuel"`).
 * - [price]: Total line-item cost in dollars.
 * - [quantity]: Number of units/gallons/lbs; defaults to `1.0`.
 * - [unitPrice]: Optional per-unit price (e.g., price per gallon); defaults to `null`.
 * - [category]: Item category from [ReceiptItemCategory]; defaults to `GROCERY`.
 * - [notes]: Optional user note; defaults to `null`.
 */
@Entity(
    tableName = "receipt_items",
    foreignKeys = [
        ForeignKey(
            entity = Transaction::class,
            parentColumns = ["id"],
            childColumns = ["transactionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["transactionId"])]
)
data class ReceiptItem(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val transactionId: String,
    val name: String,
    val price: Double,
    val quantity: Double = 1.0,
    val unitPrice: Double? = null,
    val category: ReceiptItemCategory = ReceiptItemCategory.GROCERY,
    val notes: String? = null
)
