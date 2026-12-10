/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: MerchantBillRuleEntity.kt
 * ============================================================================
 * (a) What this file is:
 *     The database table blueprint (`@Entity`) for "remembered bill matches".
 *     For example, if you once linked a transaction from `"T-MOBILE"` to
 *     your `"Phone Bill"`, this table remembers that pairing so future
 *     T-Mobile charges automatically link to your Phone Bill and mark it paid.
 *
 * (b) How it connects to the rest of the app:
 *     - Saved and queried via `MerchantBillRuleDao`.
 *     - Checked when new bank notifications or transactions arrive to auto-link
 *       them to a `Bill` or `Debt` without manual effort.
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Comments only.
 *     - Leave alone: `tableName = "merchant_bill_rules"`, `@PrimaryKey`, and
 *       field names/types (must stay in sync with `AppDatabase.kt`).
 * ============================================================================
 */
package com.example.financehome.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Database table row (`merchant_bill_rules`) mapping a cleaned merchant name
 * directly to a recurring [Bill] or [Debt] ID.
 *
 * Fields:
 * - [normalizedMerchant]: Cleaned, standardized merchant string used as the unique `@PrimaryKey` (so each merchant maps to one rule).
 * - [billId]: ID of the target `Bill` (or `Debt`, if [isDebt] is `true`) to auto-link.
 * - [isDebt]: `true` if [billId] actually points to a `Debt` account instead of a `Bill`; defaults to `false`.
 * - [createdAtMillis]: Timestamp when this rule was saved; defaults to current phone time.
 */
@Entity(tableName = "merchant_bill_rules")
data class MerchantBillRuleEntity(
    @PrimaryKey val normalizedMerchant: String,
    val billId: String,
    val isDebt: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis()
)
