/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: CategoryRule.kt
 * ============================================================================
 * (a) What this file is:
 *     The database table blueprint for an automatic "sorting rule". Whenever
 *     a bank transaction comes in from a merchant (like `"STARBUCKS"`), these
 *     rules tell the app which category to put it in (`"Coffee"` or `"Dining"`)
 *     and whether it counts as a Want (`isDiscretionary = true`) or a Need
 *     (`isDiscretionary = false`).
 *
 * (b) How it connects to the rest of the app:
 *     - Saved in the `category_rules` database table via `CategoryRuleDao`.
 *     - Checked by the notification parser and CSV importer whenever new
 *       `Transaction` rows are created so you don't have to categorize the same
 *       store by hand every time.
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Comments only (rules themselves are created and edited
 *       inside the running app's Settings / Rules UI).
 *     - Leave alone: `tableName = "category_rules"`, field names, and types
 *       unless you also add a migration in `AppDatabase.kt`.
 * ============================================================================
 */
package com.example.financehome.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Represents an auto-categorization rule stored as a row in the `category_rules`
 * database table (`@Entity`).
 *
 * When a transaction arrives with a merchant name that contains [keyword] (case-insensitive),
 * it is automatically assigned [category], flagged as discretionary ([isDiscretionary] = true for Wants,
 * false for Needs), and tagged if it represents a recurring monthly obligation like rent ([isRecurringRent]).
 *
 * Fields:
 * - [id]: Unique rule ID (`@PrimaryKey`).
 * - [keyword]: Text snippet to look for in merchant names (e.g., `"target"`, `"netflix"`).
 * - [category]: Budget category to assign when matched (e.g., `"Groceries"`).
 * - [isDiscretionary]: `true` for Wants / optional spending; `false` for Needs / essentials.
 * - [isRecurringRent]: `true` if this rule identifies a recurring rent payment; defaults to `false`.
 * - [createdAtMillis]: Timestamp when the rule was created; defaults to current phone time.
 */
@Entity(tableName = "category_rules")
data class CategoryRule(
    @PrimaryKey val id: String,
    val keyword: String,
    val category: String,
    val isDiscretionary: Boolean,
    val isRecurringRent: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis()
)
