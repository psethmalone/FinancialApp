/**
 * WHAT THIS FILE IS:
 * This is the "Home Screen Layout Manager" (a Repository). It remembers which dashboard cards
 * (`HomeModuleType`) you have turned on and what order they appear in on the Home screen.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Exposes `activeModules` as a `StateFlow` (a live broadcast box that automatically updates
 *   the Home screen whenever you add, remove, or reorder a card).
 * - Saves your card order as a comma-separated list in `SharedPreferences`
 *   (`"finance_home_modules_prefs"`), and falls back to `HomeModuleType.defaultOrder()` on first
 *   launch or reset.
 * - `DataBackupManager` reads `activeModules` when exporting a backup and calls `setModulesByNames`
 *   / `resetToDefaults` during restore or full reset.
 *
 * SAFE TO EDIT vs. LEAVE ALONE:
 * - SAFE: Nothing directly here—if you want to change the default Home cards, edit
 *   `HomeModuleType.defaultOrder()` in the `domain` folder.
 * - LEAVE ALONE: The `KEY_*_SEEDED` migration flags inside `loadModules()`, which upgrade older
 *   app installs cleanly without wiping a user's customized layout.
 */
package com.example.financehome.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.example.financehome.domain.HomeModuleType
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Singleton Repository that loads, updates, reorders, and persists the list of visible Home
 * dashboard cards (`HomeModuleType`).
 */
@Singleton
class HomeModulesRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    // Simple key-value storage on the phone dedicated to Home screen card order.
    private val prefs: SharedPreferences =
        context.getSharedPreferences("finance_home_modules_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_ENABLED_MODULES_ORDER = "enabled_modules_order"
        private const val KEY_WORK_TRAVEL_SEEDED = "work_travel_seeded_v39"
        private const val KEY_CLEAN_HOME_SEEDED = "clean_home_seeded_v54"
        private const val KEY_UNIFIED_OVERVIEW_SEEDED = "unified_overview_seeded_v55"
    }

    // Internal editable StateFlow; screens read the read-only `activeModules` version below.
    private val _activeModules = MutableStateFlow(loadModules())
    val activeModules: StateFlow<List<HomeModuleType>> = _activeModules.asStateFlow()

    /**
     * Reads the saved comma-separated list of module names from `SharedPreferences`, runs
     * one-time migrations for older app versions if needed, and falls back to `defaultOrder()`.
     */
    private fun loadModules(): List<HomeModuleType> {
        val raw = prefs.getString(KEY_ENABLED_MODULES_ORDER, null)
            ?: run {
                // First install (no saved list yet): mark migration flags done and use defaults.
                prefs.edit()
                    .putBoolean(KEY_WORK_TRAVEL_SEEDED, true)
                    .putBoolean(KEY_CLEAN_HOME_SEEDED, true)
                    .putBoolean(KEY_UNIFIED_OVERVIEW_SEEDED, true)
                    .apply()
                return HomeModuleType.defaultOrder()
            }
        if (raw.isBlank()) return emptyList()
        // Convert each saved text name back into a HomeModuleType enum, ignoring unknown old names.
        val parsed = raw.split(",")
            .mapNotNull { name ->
                try {
                    HomeModuleType.valueOf(name.trim())
                } catch (_: Exception) {
                    null
                }
            }
            .distinct()
            .toMutableList()
        if (!prefs.getBoolean(KEY_UNIFIED_OVERVIEW_SEEDED, false)) {
            val overviewOnlyTypes = setOf(
                HomeModuleType.STOCK_PRICES_PORTFOLIO,
                HomeModuleType.PROJECTED_VALUES,
                HomeModuleType.QUICK_STATS_SPEND_DEBT,
                HomeModuleType.TOP_CATEGORIES,
                HomeModuleType.ACTION_ALERTS
            )
            // Migrate bloated legacy defaults cleanly or restore MONTHLY_OUTLOOK_HERO at index 0 from v1.0.54 split
            val migrated = if (parsed.size >= 7 || parsed.all { it in overviewOnlyTypes || it in HomeModuleType.defaultOrder() }) {
                HomeModuleType.defaultOrder()
            } else {
                val updated = parsed.toMutableList()
                if (!updated.contains(HomeModuleType.MONTHLY_OUTLOOK_HERO)) {
                    updated.add(0, HomeModuleType.MONTHLY_OUTLOOK_HERO)
                }
                updated.ifEmpty { HomeModuleType.defaultOrder() }
            }
            prefs.edit()
                .putBoolean(KEY_WORK_TRAVEL_SEEDED, true)
                .putBoolean(KEY_CLEAN_HOME_SEEDED, true)
                .putBoolean(KEY_UNIFIED_OVERVIEW_SEEDED, true)
                .putString(KEY_ENABLED_MODULES_ORDER, migrated.joinToString(",") { it.name })
                .apply()
            return migrated
        }
        return parsed.ifEmpty { HomeModuleType.defaultOrder() }
    }

    /** Saves [modules] to `SharedPreferences` and updates `_activeModules` so the UI refreshes immediately. */
    private fun saveModules(modules: List<HomeModuleType>) {
        val serialized = modules.joinToString(",") { it.name }
        prefs.edit().putString(KEY_ENABLED_MODULES_ORDER, serialized).apply()
        _activeModules.value = modules
    }

    /** Appends [type] to the Home screen if it is not already enabled. */
    fun addModule(type: HomeModuleType) {
        val current = _activeModules.value.toMutableList()
        if (!current.contains(type)) {
            current.add(type)
            saveModules(current)
        }
    }

    /** Hides [type] from the Home screen. */
    fun removeModule(type: HomeModuleType) {
        val current = _activeModules.value.filterNot { it == type }
        saveModules(current)
    }

    /** Shows [type] if hidden, or hides it if currently visible. */
    fun toggleModule(type: HomeModuleType) {
        if (_activeModules.value.contains(type)) {
            removeModule(type)
        } else {
            addModule(type)
        }
    }

    /** Moves [type] one slot earlier (higher) on the Home screen. */
    fun moveModuleUp(type: HomeModuleType) {
        val list = _activeModules.value.toMutableList()
        val index = list.indexOf(type)
        if (index > 0) {
            val prev = list[index - 1]
            list[index - 1] = type
            list[index] = prev
            saveModules(list)
        }
    }

    /** Moves [type] one slot later (lower) on the Home screen. */
    fun moveModuleDown(type: HomeModuleType) {
        val list = _activeModules.value.toMutableList()
        val index = list.indexOf(type)
        if (index >= 0 && index < list.lastIndex) {
            val next = list[index + 1]
            list[index + 1] = type
            list[index] = next
            saveModules(list)
        }
    }

    /** Moves a card from [fromIndex] to [toIndex] during drag-and-drop reordering. */
    fun moveModule(fromIndex: Int, toIndex: Int) {
        val list = _activeModules.value.toMutableList()
        if (fromIndex !in list.indices || toIndex !in list.indices || fromIndex == toIndex) return
        val item = list.removeAt(fromIndex)
        list.add(toIndex, item)
        saveModules(list)
    }

    /** Replaces the active card order with [modules] (deduplicated). */
    fun setModulesOrder(modules: List<HomeModuleType>) {
        saveModules(modules.distinct())
    }

    /** Restores a saved module list from string [names] (used by `DataBackupManager`), falling back to defaults if empty. */
    fun setModulesByNames(names: List<String>) {
        val resolved = names.mapNotNull { name ->
            try {
                HomeModuleType.valueOf(name)
            } catch (_: Exception) {
                null
            }
        }
        saveModules(if (resolved.isNotEmpty()) resolved else HomeModuleType.defaultOrder())
    }

    /** Clears custom card order and restores `HomeModuleType.defaultOrder()`. */
    fun resetToDefaults() {
        prefs.edit()
            .remove(KEY_ENABLED_MODULES_ORDER)
            .putBoolean(KEY_WORK_TRAVEL_SEEDED, true)
            .putBoolean(KEY_CLEAN_HOME_SEEDED, true)
            .putBoolean(KEY_UNIFIED_OVERVIEW_SEEDED, true)
            .apply()
        _activeModules.value = HomeModuleType.defaultOrder()
    }
}
