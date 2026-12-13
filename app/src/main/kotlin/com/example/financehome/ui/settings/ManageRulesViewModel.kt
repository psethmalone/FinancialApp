/**
 * WHAT THIS FILE IS:
 * The "brain" (ViewModel) behind `ManageRulesScreen`. It streams your saved auto-categorization
 * rules from phone storage and lets the UI add, delete, or purge bad rules safely in the background.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Reads `transactionRepo.getAllRules()` from `TransactionRepository` (backed by Room).
 * - Validates new keywords against `NotificationParser.DISALLOWED_MERCHANT_WORDS` so generic
 *   app/domain words can't accidentally hijack unrelated bank notifications.
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to tweak: minimum keyword length (`< 2`) if you ever want stricter rules.
 * - Leave alone: `@HiltViewModel`, `@Inject constructor`, and `viewModelScope.launch` wrappers.
 */
package com.example.financehome.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.financehome.data.model.CategoryRule
import com.example.financehome.data.repository.CustomCategoryRepository
import com.example.financehome.data.repository.TransactionRepository
import com.example.financehome.domain.CategoryCatalog
import com.example.financehome.domain.CustomCategory
import com.example.financehome.ui.transactions.PREDEFINED_CATEGORIES
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

/**
 * ViewModel managing CRUD operations on `CategoryRule` rows for `ManageRulesScreen`.
 */
@HiltViewModel
class ManageRulesViewModel @Inject constructor(
    private val transactionRepo: TransactionRepository,
    private val customCategoryRepo: CustomCategoryRepository
) : ViewModel() {

    /** Live list of user-created custom categories so rules & settings can add/remove them. */
    val customCategories: StateFlow<List<CustomCategory>> = customCategoryRepo.customCategories

    /** Built-in + user-created categories combined for creating rules. */
    val availableCategories: StateFlow<List<String>> =
        customCategoryRepo.customCategories
            .map { custom -> CategoryCatalog.mergeCategoryNames(PREDEFINED_CATEGORIES, custom) }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = PREDEFINED_CATEGORIES
            )

    /** Adds or updates a persisted custom category. */
    fun addCustomCategory(
        name: String,
        icon: String = "🏷️",
        defaultIsDiscretionary: Boolean = false
    ): CustomCategory? = customCategoryRepo.addCategory(name, icon, defaultIsDiscretionary)

    /** Deletes a persisted custom category by name. */
    fun deleteCustomCategory(name: String) {
        customCategoryRepo.deleteCategory(name)
    }

    /** Live stream of all saved auto-categorization rules; updates the UI whenever a rule is added or removed. */
    val rules: StateFlow<List<CategoryRule>> =
        transactionRepo.getAllRules()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    /**
     * Trims and lowercases `keyword`, verifies it isn't too short or in `DISALLOWED_MERCHANT_WORDS`,
     * and saves a new `CategoryRule` into Room in the background.
     */
    fun addRule(
        keyword: String,
        category: String,
        isDiscretionary: Boolean,
        isRecurringRent: Boolean
    ) {
        val trimmed = keyword.trim().lowercase()
        if (trimmed.length < 2 || com.example.financehome.service.NotificationParser.DISALLOWED_MERCHANT_WORDS.contains(trimmed)) {
            return
        }
        viewModelScope.launch {
            val rule = CategoryRule(
                id = UUID.randomUUID().toString(),
                keyword = trimmed,
                category = category,
                isDiscretionary = isDiscretionary,
                isRecurringRent = isRecurringRent
            )
            transactionRepo.insertRule(rule)
        }
    }

    /**
     * Updates an existing `CategoryRule` in Room after trimming/validating its keyword.
     */
    fun updateRule(
        existing: CategoryRule,
        keyword: String,
        category: String,
        isDiscretionary: Boolean,
        isRecurringRent: Boolean
    ) {
        val trimmed = keyword.trim().lowercase()
        if (trimmed.length < 2 || com.example.financehome.service.NotificationParser.DISALLOWED_MERCHANT_WORDS.contains(trimmed)) {
            return
        }
        viewModelScope.launch {
            transactionRepo.updateRule(
                existing.copy(
                    keyword = trimmed,
                    category = category,
                    isDiscretionary = isDiscretionary,
                    isRecurringRent = isRecurringRent
                )
            )
        }
    }

    /** Removes any invalid/overly generic rules detected in the database. */
    fun purgeMalformedRules() {
        viewModelScope.launch {
            transactionRepo.purgeMalformedRules()
        }
    }

    /** Permanently deletes one `CategoryRule` from Room. */
    fun deleteRule(rule: CategoryRule) {
        viewModelScope.launch {
            transactionRepo.deleteRule(rule)
        }
    }
}
