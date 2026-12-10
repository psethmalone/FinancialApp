/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: Converters.kt
 * ============================================================================
 * (a) What this file is:
 *     A "translator" for the phone's SQLite database. SQLite only knows how
 *     to store simple building blocks like text (`String`), numbers (`Int`,
 *     `Long`, `Double`), and bytes—it does NOT know what Kotlin `enum` choices
 *     (like `BillRecurrence.BI_WEEKLY`) or `LocalDate` calendar objects are.
 *     This file teaches Room how to turn those Kotlin types into plain text
 *     when saving, and back into Kotlin objects when reading.
 *
 * (b) How it connects to the rest of the app:
 *     `AppDatabase.kt` attaches this class using `@TypeConverters(Converters::class)`,
 *     so every DAO and `@Entity` table in the app automatically uses these
 *     translators behind the scenes.
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Comments only.
 *     - Leave alone: All `@TypeConverter` function signatures and fallback
 *       values—changing how saved strings are parsed can prevent older rows
 *       in the phone's database from loading cleanly.
 * ============================================================================
 */
package com.example.financehome.data.local

import androidx.room.TypeConverter
import com.example.financehome.data.model.DebtType
import com.example.financehome.data.model.TransactionSource
import com.example.financehome.data.model.TransactionType

/**
 * Room [TypeConverter]s for all enum types and date types used by the database entities.
 *
 * Each enum is persisted as its [name] string so that the stored values remain
 * human-readable in the SQLite file and are resilient to ordinal reordering
 * (meaning you can reorder enum items later without breaking saved rows).
 */
class Converters {

    // ── TransactionType ──────────────────────────────────────────────────────

    /** Turns a [TransactionType] enum (`DEBIT`/`CREDIT`) into text so SQLite can save it. */
    @TypeConverter
    fun fromTransactionType(value: TransactionType): String = value.name

    /** Turns saved text (`"DEBIT"`/`"CREDIT"`) back into a [TransactionType] enum when reading. */
    @TypeConverter
    fun toTransactionType(value: String): TransactionType =
        TransactionType.valueOf(value)

    // ── TransactionSource ────────────────────────────────────────────────────

    /** Turns a [TransactionSource] enum (`NOTIFICATION`/`CSV`/`MANUAL`) into text for storage. */
    @TypeConverter
    fun fromTransactionSource(value: TransactionSource): String = value.name

    /** Turns saved source text back into a [TransactionSource] enum. */
    @TypeConverter
    fun toTransactionSource(value: String): TransactionSource =
        TransactionSource.valueOf(value)

    // ── DebtType ─────────────────────────────────────────────────────────────

    /** Turns a [DebtType] enum (`CREDIT_CARD`, `LOAN`, etc.) into text for storage. */
    @TypeConverter
    fun fromDebtType(value: DebtType): String = value.name

    /** Turns saved debt-type text back into a [DebtType] enum. */
    @TypeConverter
    fun toDebtType(value: String): DebtType =
        DebtType.valueOf(value)

    // ── TradeAction & TradeSource ─────────────────────────────────────────────

    /** Turns a [TradeAction] (`BUY`/`SELL`) into text for storage. */
    @TypeConverter
    fun fromTradeAction(value: com.example.financehome.data.model.TradeAction): String = value.name

    /** Turns saved trade-action text back into a [TradeAction]. */
    @TypeConverter
    fun toTradeAction(value: String): com.example.financehome.data.model.TradeAction =
        com.example.financehome.data.model.TradeAction.valueOf(value)

    /** Turns a [TradeSource] (`NOTIFICATION`/`MANUAL`) into text for storage. */
    @TypeConverter
    fun fromTradeSource(value: com.example.financehome.data.model.TradeSource): String = value.name

    /** Turns saved trade-source text back into a [TradeSource]. */
    @TypeConverter
    fun toTradeSource(value: String): com.example.financehome.data.model.TradeSource =
        com.example.financehome.data.model.TradeSource.valueOf(value)

    // ── ReceiptItemCategory ──────────────────────────────────────────────────

    /** Turns a [ReceiptItemCategory] (`GROCERY`, `FUEL`, etc.) into text for storage. */
    @TypeConverter
    fun fromReceiptItemCategory(value: com.example.financehome.data.model.ReceiptItemCategory): String = value.name

    /**
     * Turns saved receipt-category text back into a [ReceiptItemCategory].
     * Uses `try/catch` so if an old or unknown label appears, it safely falls back to `OTHER`.
     */
    @TypeConverter
    fun toReceiptItemCategory(value: String): com.example.financehome.data.model.ReceiptItemCategory =
        try {
            com.example.financehome.data.model.ReceiptItemCategory.valueOf(value)
        } catch (_: Exception) {
            com.example.financehome.data.model.ReceiptItemCategory.OTHER
        }

    // ── BillRecurrence ───────────────────────────────────────────────────────

    /** Turns a [BillRecurrence] (`MONTHLY`, `WEEKLY`, etc.) into text; defaults null to `"MONTHLY"`. */
    @TypeConverter
    fun fromBillRecurrence(value: com.example.financehome.data.model.BillRecurrence?): String =
        (value ?: com.example.financehome.data.model.BillRecurrence.MONTHLY).name

    /**
     * Turns saved recurrence text back into a [BillRecurrence].
     * Safely defaults to `MONTHLY` if the database value is missing or unrecognized.
     */
    @TypeConverter
    fun toBillRecurrence(value: String?): com.example.financehome.data.model.BillRecurrence =
        try {
            if (value != null) com.example.financehome.data.model.BillRecurrence.valueOf(value)
            else com.example.financehome.data.model.BillRecurrence.MONTHLY
        } catch (_: Exception) {
            com.example.financehome.data.model.BillRecurrence.MONTHLY
        }

    // ── LocalDate (ISO-8601 YYYY-MM-DD) ──────────────────────────────────────

    /** Converts a Kotlin [LocalDate] into `"YYYY-MM-DD"` text (or `null` if none). */
    @TypeConverter
    fun fromLocalDate(date: java.time.LocalDate?): String? = date?.toString()

    /** Parses `"YYYY-MM-DD"` text back into a [LocalDate] (or `null` if blank/invalid). */
    @TypeConverter
    fun toLocalDate(value: String?): java.time.LocalDate? =
        try {
            value?.let { java.time.LocalDate.parse(it) }
        } catch (_: Exception) {
            null
        }
}
