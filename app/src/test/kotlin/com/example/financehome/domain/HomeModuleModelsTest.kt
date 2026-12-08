package com.example.financehome.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeModuleModelsTest {

    @Test
    fun defaultOrderContainsCleanOverviewEssentialsAndRetainsOptionalModules() {
        val defaults = HomeModuleType.defaultOrder()
        assertEquals(
            listOf(
                HomeModuleType.MONTHLY_OUTLOOK_HERO,
                HomeModuleType.SAFE_TO_SPEND,
                HomeModuleType.BILLS_THIS_CHECK,
                HomeModuleType.WORK_TRAVEL,
                HomeModuleType.RECENT_ACTIVITY
            ),
            defaults
        )
        assertTrue(defaults.size == defaults.distinct().size)
        assertTrue(HomeModuleType.entries.contains(HomeModuleType.STOCK_PRICES_PORTFOLIO))
        assertTrue(HomeModuleType.entries.contains(HomeModuleType.PROJECTED_VALUES))
        assertTrue(HomeModuleType.entries.contains(HomeModuleType.WORK_TIME_CLOCK))
    }

    @Test
    fun partitionForBentoGrid_pairsConsecutiveTilesAndPreservesFullWidthAnchors() {
        val defaultRows = HomeModuleType.partitionForBentoGrid(HomeModuleType.defaultOrder())
        assertEquals(
            listOf(
                HomeBentoRow.FullRow(HomeModuleType.MONTHLY_OUTLOOK_HERO),
                HomeBentoRow.BentoPairRow(HomeModuleType.SAFE_TO_SPEND, HomeModuleType.BILLS_THIS_CHECK),
                HomeBentoRow.BentoPairRow(HomeModuleType.WORK_TRAVEL, null),
                HomeBentoRow.FullRow(HomeModuleType.RECENT_ACTIVITY)
            ),
            defaultRows
        )

        val twoByTwoRows = HomeModuleType.partitionForBentoGrid(
            listOf(
                HomeModuleType.MONTHLY_OUTLOOK_HERO,
                HomeModuleType.SAFE_TO_SPEND,
                HomeModuleType.BILLS_THIS_CHECK,
                HomeModuleType.WORK_TRAVEL,
                HomeModuleType.WORK_TIME_CLOCK,
                HomeModuleType.TOP_CATEGORIES,
                HomeModuleType.DEBT_PROGRESS
            )
        )
        assertEquals(
            listOf(
                HomeBentoRow.FullRow(HomeModuleType.MONTHLY_OUTLOOK_HERO),
                HomeBentoRow.BentoPairRow(HomeModuleType.SAFE_TO_SPEND, HomeModuleType.BILLS_THIS_CHECK),
                HomeBentoRow.BentoPairRow(HomeModuleType.WORK_TRAVEL, HomeModuleType.WORK_TIME_CLOCK),
                HomeBentoRow.FullRow(HomeModuleType.TOP_CATEGORIES),
                HomeBentoRow.BentoPairRow(HomeModuleType.DEBT_PROGRESS, null)
            ),
            twoByTwoRows
        )
    }
}
