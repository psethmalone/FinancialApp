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

@Singleton
class HomeModulesRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("finance_home_modules_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_ENABLED_MODULES_ORDER = "enabled_modules_order"
        private const val KEY_WORK_TRAVEL_SEEDED = "work_travel_seeded_v39"
    }

    private val _activeModules = MutableStateFlow(loadModules())
    val activeModules: StateFlow<List<HomeModuleType>> = _activeModules.asStateFlow()

    private fun loadModules(): List<HomeModuleType> {
        val raw = prefs.getString(KEY_ENABLED_MODULES_ORDER, null)
            ?: run {
                prefs.edit().putBoolean(KEY_WORK_TRAVEL_SEEDED, true).apply()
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
        if (parsed.isNotEmpty() && !prefs.getBoolean(KEY_WORK_TRAVEL_SEEDED, false)) {
            if (!parsed.contains(HomeModuleType.WORK_TRAVEL)) {
                val recentIdx = parsed.indexOf(HomeModuleType.RECENT_ACTIVITY)
                if (recentIdx >= 0) parsed.add(recentIdx, HomeModuleType.WORK_TRAVEL) else parsed.add(HomeModuleType.WORK_TRAVEL)
                saveModules(parsed)
            }
            prefs.edit().putBoolean(KEY_WORK_TRAVEL_SEEDED, true).apply()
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
            .apply()
        _activeModules.value = HomeModuleType.defaultOrder()
    }
}
