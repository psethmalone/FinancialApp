/**
 * WHAT THIS FILE IS:
 * The "Custom Categories Locker" (Repository). It saves the user's own spending categories
 * (name, emoji icon, and default Need vs. Want setting) in `SharedPreferences` and streams updates
 * live to every screen that lets you pick or filter categories.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Injected by Hilt into `TransactionsViewModel`, `SwipeCategorizeViewModel`, `ManageRulesViewModel`,
 *   `DebtsViewModel`, and `DataBackupManager`.
 * - Reads and writes JSON inside `"finance_custom_categories_prefs"` so custom categories survive
 *   app restarts without changing the Room SQLite schema.
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to edit: UI-facing validation defaults (such as `"🏷️"` default icon).
 * - Leave alone: `PREFS_NAME`, `KEY_CUSTOM_CATEGORIES`, and case-insensitive duplicate checks.
 */
package com.example.financehome.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.example.financehome.domain.CustomCategory
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Singleton Repository storing user-created [CustomCategory] entries in `SharedPreferences`.
 */
@Singleton
class CustomCategoryRepository @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val listType = object : TypeToken<List<CustomCategory>>() {}.type

    companion object {
        private const val PREFS_NAME = "finance_custom_categories_prefs"
        private const val KEY_CUSTOM_CATEGORIES = "custom_categories_json"
    }

    private val _customCategories = MutableStateFlow(loadCategories())

    /** Live list of user-created custom categories observed across pickers and settings. */
    val customCategories: StateFlow<List<CustomCategory>> = _customCategories.asStateFlow()

    /** Reads the saved JSON array from `SharedPreferences`, returning an empty list on first run. */
    private fun loadCategories(): List<CustomCategory> {
        val raw = prefs.getString(KEY_CUSTOM_CATEGORIES, null) ?: return emptyList()
        return try {
            val parsed: List<CustomCategory>? = gson.fromJson(raw, listType)
            sanitizeList(parsed.orEmpty())
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Trims names, ensures non-blank icons, and drops case-insensitive duplicates. */
    private fun sanitizeList(items: List<CustomCategory>): List<CustomCategory> {
        val seen = HashSet<String>()
        val cleaned = ArrayList<CustomCategory>(items.size)
        for (item in items) {
            val cleanName = item.name.trim()
            if (cleanName.isEmpty()) continue
            val key = cleanName.lowercase(Locale.US)
            if (seen.add(key)) {
                cleaned.add(
                    item.copy(
                        name = cleanName,
                        icon = item.icon.trim().ifEmpty { "🏷️" }
                    )
                )
            }
        }
        return cleaned
    }

    private fun saveList(items: List<CustomCategory>) {
        val cleaned = sanitizeList(items)
        prefs.edit().putString(KEY_CUSTOM_CATEGORIES, gson.toJson(cleaned)).apply()
        _customCategories.value = cleaned
    }

    /**
     * Adds a new custom category if its trimmed name is non-blank and doesn't already exist
     * (case-insensitive). Returns the saved [CustomCategory] (or the existing match if present).
     */
    fun addCategory(
        name: String,
        icon: String = "🏷️",
        defaultIsDiscretionary: Boolean = false
    ): CustomCategory? {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return null
        val cleanIcon = icon.trim().ifEmpty { "🏷️" }
        val current = _customCategories.value
        val existing = current.firstOrNull { it.name.equals(cleanName, ignoreCase = true) }
        if (existing != null) {
            // Update icon/discretionary metadata if the user re-submitted an existing custom category.
            val updated = current.map {
                if (it.name.equals(cleanName, ignoreCase = true)) {
                    it.copy(icon = cleanIcon, defaultIsDiscretionary = defaultIsDiscretionary)
                } else it
            }
            saveList(updated)
            return existing.copy(icon = cleanIcon, defaultIsDiscretionary = defaultIsDiscretionary)
        }
        val created = CustomCategory(
            name = cleanName,
            icon = cleanIcon,
            defaultIsDiscretionary = defaultIsDiscretionary
        )
        saveList(current + created)
        return created
    }

    /** Deletes a custom category by [name] (case-insensitive). Built-in categories are unaffected. */
    fun deleteCategory(name: String) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return
        saveList(_customCategories.value.filterNot { it.name.equals(cleanName, ignoreCase = true) })
    }

    /** Replaces the entire custom-category list (used when restoring a full JSON backup). */
    fun replaceAll(categories: List<CustomCategory>) {
        saveList(categories)
    }

    /** Clears all custom categories (used during Factory Reset). */
    fun resetToDefaults() {
        prefs.edit().clear().apply()
        _customCategories.value = emptyList()
    }
}
