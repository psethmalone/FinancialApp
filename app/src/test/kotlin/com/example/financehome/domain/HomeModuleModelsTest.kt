package com.example.financehome.domain

import org.junit.Assert.assertTrue
import org.junit.Test

class HomeModuleModelsTest {

    @Test
    fun defaultOrderContainsCoreFinancialModules() {
        val defaults = HomeModuleType.defaultOrder()
        assertTrue(defaults.contains(HomeModuleType.MONTHLY_OUTLOOK_HERO))
        assertTrue(defaults.contains(HomeModuleType.SAFE_TO_SPEND))
        assertTrue(defaults.contains(HomeModuleType.BILLS_THIS_CHECK))
        assertTrue(defaults.contains(HomeModuleType.STOCK_PRICES_PORTFOLIO))
        assertTrue(defaults.contains(HomeModuleType.PROJECTED_VALUES))
        assertTrue(defaults.size == defaults.distinct().size)
        assertTrue(HomeModuleType.entries.contains(HomeModuleType.WORK_TIME_CLOCK))
    }
}
