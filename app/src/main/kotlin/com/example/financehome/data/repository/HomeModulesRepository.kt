package com.example.financehome.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.example.financehome.domain.HomeModuleType
import com.example.financehome.domain.HomeViewMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class HomeModulesRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("finance_home_modules_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_ENABLED_MODULES_ORDER = "enabled_modules_order"
        private const val KEY_WORK_TRAVEL_SEEDED = "work_travel_seeded_v39"
        private const val KEY_CLEAN_HOME_SEEDED = "clean_home_seeded_v54"
        private const val KEY_HOME_VIEW_MODE = "home_view_mode_v54"
    }

    private val _activeModules = MutableStateFlow(loadModules())
    val activeModules: StateFlow<List<HomeModuleType>> = _activeModules.asStateFlow()

    private val _viewMode = MutableStateFlow(loadViewMode())
    val viewMode: StateFlow<HomeViewMode> = _viewMode.asStateFlow()

    private fun loadViewMode(): HomeViewMode {
        val raw = prefs.getString(KEY_HOME_VIEW_MODE, null) ?: return HomeViewMode.DAILY
        return runCatching { HomeViewMode.valueOf(raw) }.getOrDefault(HomeViewMode.DAILY)
    }

    fun setViewMode(mode: HomeViewMode) {
        prefs.edit().putString(KEY_HOME_VIEW_MODE, mode.name).apply()
        _viewMode.value = mode
    }

    private fun loadModules(): List<HomeModuleType> {
        val raw = prefs.getString(KEY_ENABLED_MODULES_ORDER, null)
            ?: run {
                prefs.edit()
                    .putBoolean(KEY_WORK_TRAVEL_SEEDED, true)
                    .putBoolean(KEY_CLEAN_HOME_SEEDED, true)
                    .apply()
                return HomeModuleType.defaultOrder()
            }
        if (raw.isBlank()) return emptyList()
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
        if (!prefs.getBoolean(KEY_CLEAN_HOME_SEEDED, false)) {
            val overviewOnlyTypes = setOf(
                HomeModuleType.MONTHLY_OUTLOOK_HERO,
                HomeModuleType.STOCK_PRICES_PORTFOLIO,
                HomeModuleType.PROJECTED_VALUES,
                HomeModuleType.QUICK_STATS_SPEND_DEBT,
                HomeModuleType.TOP_CATEGORIES,
                HomeModuleType.ACTION_ALERTS
            )
            // Migrate legacy bloated 7+ module default stacks cleanly into Daily essentials; Overview now houses big-picture cards
            val migrated = if (parsed.size >= 7 || parsed.all { it in overviewOnlyTypes || it in HomeModuleType.defaultOrder() }) {
                HomeModuleType.defaultOrder()
            } else {
                parsed.ifEmpty { HomeModuleType.defaultOrder() }
            }
            prefs.edit()
                .putBoolean(KEY_WORK_TRAVEL_SEEDED, true)
                .putBoolean(KEY_CLEAN_HOME_SEEDED, true)
                .putString(KEY_ENABLED_MODULES_ORDER, migrated.joinToString(",") { it.name })
                .apply()
            return migrated
        }
        return parsed.ifEmpty { HomeModuleType.defaultOrder() }
    }

    private fun saveModules(modules: List<HomeModuleType>) {
        val serialized = modules.joinToString(",") { it.name }
        prefs.edit().putString(KEY_ENABLED_MODULES_ORDER, serialized).apply()
        _activeModules.value = modules
    }

    fun addModule(type: HomeModuleType) {
        val current = _activeModules.value.toMutableList()
        if (!current.contains(type)) {
            current.add(type)
            saveModules(current)
        }
    }

    fun removeModule(type: HomeModuleType) {
        val current = _activeModules.value.filterNot { it == type }
        saveModules(current)
    }

    fun toggleModule(type: HomeModuleType) {
        if (_activeModules.value.contains(type)) {
            removeModule(type)
        } else {
            addModule(type)
        }
    }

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

    fun moveModule(fromIndex: Int, toIndex: Int) {
        val list = _activeModules.value.toMutableList()
        if (fromIndex !in list.indices || toIndex !in list.indices || fromIndex == toIndex) return
        val item = list.removeAt(fromIndex)
        list.add(toIndex, item)
        saveModules(list)
    }

    fun setModulesOrder(modules: List<HomeModuleType>) {
        saveModules(modules.distinct())
    }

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

    fun resetToDefaults() {
        prefs.edit()
            .remove(KEY_ENABLED_MODULES_ORDER)
            .putBoolean(KEY_WORK_TRAVEL_SEEDED, true)
            .putBoolean(KEY_CLEAN_HOME_SEEDED, true)
            .apply()
        _activeModules.value = HomeModuleType.defaultOrder()
    }
}
