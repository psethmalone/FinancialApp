package com.example.financehome.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeModuleModelsTest {

    @Test
    fun defaultOrderContainsCleanDailyEssentialsAndRetainsOverviewModules() {
        val defaults = HomeModuleType.defaultOrder()
        assertEquals(
            listOf(
                HomeModuleType.SAFE_TO_SPEND,
                HomeModuleType.BILLS_THIS_CHECK,
                HomeModuleType.WORK_TRAVEL,
                HomeModuleType.RECENT_ACTIVITY
            ),
            defaults
        )
        assertTrue(defaults.size == defaults.distinct().size)
        assertTrue(HomeModuleType.entries.contains(HomeModuleType.MONTHLY_OUTLOOK_HERO))
        assertTrue(HomeModuleType.entries.contains(HomeModuleType.STOCK_PRICES_PORTFOLIO))
        assertTrue(HomeModuleType.entries.contains(HomeModuleType.PROJECTED_VALUES))
        assertTrue(HomeModuleType.entries.contains(HomeModuleType.WORK_TIME_CLOCK))
    }
}
