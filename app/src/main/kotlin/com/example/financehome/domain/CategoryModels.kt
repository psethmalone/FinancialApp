/**
 * WHAT THIS FILE IS:
 * Plain data models and helper functions for managing both built-in spending categories and
 * user-created custom categories across Transactions, Swipe-to-Categorize, Rules, and Analytics.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - `CustomCategoryRepository` saves and streams a list of [CustomCategory] entries.
 * - `TransactionsViewModel`, `SwipeCategorizeViewModel`, `ManageRulesViewModel`, and `AnalyticsEngine`
 *   call `CategoryCatalog` helpers so every screen sees the exact same combined category list.
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to edit: Emoji choices in `CATEGORY_EMOJI_PRESETS` and default labels in `PREDEFINED_CATEGORY_NAMES`.
 * - Leave alone: Data class property names on `CustomCategory` (changing them breaks saved backup files).
 */
package com.example.financehome.domain

import androidx.compose.runtime.Immutable
import java.util.Locale

/**
 * Represents one user-created spending/income category saved on the phone.
 *
 * @property name Display name shown in chips and reports (e.g., `"Pets"`, `"Coffee"`, `"Side Hustle"`).
 * @property icon Optional emoji badge used on swipe cards and custom category pills.
 * @property defaultIsDiscretionary When `true`, new swipe rules/entries default to "Want" instead of "Need".
 */
@Immutable
data class CustomCategory(
    val name: String,
    val icon: String = "🏷️",
    val defaultIsDiscretionary: Boolean = false
)

/**
 * Pure helper functions for merging built-in and custom categories without duplicates.
 */
object CategoryCatalog {

    /** Emoji choices offered when creating a new custom category. */
    val CATEGORY_EMOJI_PRESETS: List<String> = listOf(
        "🏷️", "☕", "🐾", "🎁", "✈️", "🛠️",
        "🎓", "🏋️", "👶", "🎮", "🚗", "🌿"
    )

    /**
     * Merges a [predefined] category list with the user's [customCategories], removing blanks and
     * case-insensitive duplicates while preserving predefined order first.
     */
    fun mergeCategoryNames(
        predefined: List<String>,
        customCategories: List<CustomCategory>,
        extraNames: List<String> = emptyList()
    ): List<String> {
        val seenLower = HashSet<String>()
        val result = ArrayList<String>(predefined.size + customCategories.size + extraNames.size)

        fun addIfUnique(raw: String) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return
            val key = trimmed.lowercase(Locale.US)
            if (seenLower.add(key)) {
                result.add(trimmed)
            }
        }

        predefined.forEach(::addIfUnique)
        customCategories.forEach { addIfUnique(it.name) }
        extraNames.forEach(::addIfUnique)
        return result
    }
}
