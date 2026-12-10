/**
 * PLAIN-ENGLISH OVERVIEW:
 * Bank statements often print messy store names like "WALMART #4512 INC." or "STARBUCKS STORE 0819".
 * This file cleans those messy strings down to simple, consistent names ("walmart", "starbucks")
 * so the app recognizes that two purchases came from the exact same store.
 *
 * WHY IT LIVES SEPARATELY FROM UI SCREENS ("MATH ENGINE"):
 * Text-cleaning rules belong in the `domain` layer rather than inside UI screens so both
 * transaction categorization and merchant matching use the exact same cleanup logic.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Called by transaction import/matching code (and alongside `AutoCategorizer`) when comparing
 *   merchants or learning custom rules from user corrections.
 *
 * SAFE VS. UNSAFE TO EDIT:
 * - SAFE: Adjusting the regex cleanup patterns inside `normalize` if you want to strip additional
 *   suffixes (carefully, as regex typos can strip useful words).
 * - LEAVE ALONE: `package`, `object MerchantNormalizer`, and `normalize(merchant: String)` signature.
 */
package com.example.financehome.domain

import java.util.Locale

/**
 * Utility object that converts raw bank/receipt merchant names into clean lowercase text.
 */
object MerchantNormalizer {

    /**
     * Normalizes a [merchant] name string for matching:
     * - Lowercases text so "Target" and "TARGET" match
     * - Strips store/location identifiers (#1234, *1234, store 1234)
     * - Strips corporate suffixes (inc, llc, corp, ltd, co)
     * - Strips 4+ digit reference codes, non-alphanumeric punctuation, and extra spaces
     */
    fun normalize(merchant: String): String {
        var cleaned = merchant.lowercase(Locale.US).trim()
        if (cleaned.isEmpty()) return ""

        // Remove store IDs or reference codes like #1234, *1234, * 1234, store 1234
        cleaned = cleaned.replace(Regex("""[#*]\s*\d+"""), " ")
        cleaned = cleaned.replace(Regex("""\bstore\s*\d+\b"""), " ")
        // Strip legal business suffixes so "Amazon LLC" and "Amazon" become identical.
        cleaned = cleaned.replace(Regex("""\b(inc|llc|corp|corporation|ltd|co)\b\.?"""), " ")
        // Remove trailing or isolated reference numbers (4+ digits)
        cleaned = cleaned.replace(Regex("""\b\d{4,}\b"""), " ")
        // Remove special punctuation, keep letters, numbers and basic spaces
        cleaned = cleaned.replace(Regex("""[^a-z0-9\s]"""), " ")
        // Collapse multiple spaces into one single space and trim ends.
        cleaned = cleaned.replace(Regex("""\s+"""), " ").trim()

        return cleaned
    }
}
