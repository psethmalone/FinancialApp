package com.example.financehome.domain

enum class HomeModuleType(
    val title: String,
    val description: String,
    val defaultEnabled: Boolean,
    val isBentoTile: Boolean = true
) {
    MONTHLY_OUTLOOK_HERO(
        title = "Monthly Buffer & Cash Runway",
        description = "Projected month-end buffer, live cash balance, inflows, and upcoming obligations",
        defaultEnabled = true,
        isBentoTile = false
    ),
    ACTION_ALERTS(
        title = "Pending Actions",
        description = "Uncategorized swipe badge and missing receipt quick-scanner",
        defaultEnabled = false,
        isBentoTile = false
    ),
    CASH_BUFFER_QUICK(
        title = "Cash Buffer & Money",
        description = "Live bank buffer showing increases/decreases as you earn or spend",
        defaultEnabled = false,
        isBentoTile = true
    ),
    SAFE_TO_SPEND(
        title = "Safe-to-Spend & Cash Hero",
        description = "Remaining paycheck safe-to-spend, daily pace, live cash balance, and month runway",
        defaultEnabled = true,
        isBentoTile = true
    ),
    BILLS_THIS_CHECK(
        title = "Bills This Paycheck",
        description = "Next due bills and debt minimums this check with 1-tap Mark Paid",
        defaultEnabled = true,
        isBentoTile = true
    ),
    STOCK_PRICES_PORTFOLIO(
        title = "Stock Prices & Watchlist",
        description = "Live stock & ETF quotes (SPY, VOO, QQQ, etc.) plus portfolio value",
        defaultEnabled = false,
        isBentoTile = true
    ),
    PROJECTED_VALUES(
        title = "Projected Values & Wealth",
        description = "Monthly surplus savings forecast and 5-year / 10-year growth projection",
        defaultEnabled = false,
        isBentoTile = true
    ),
    QUICK_STATS_SPEND_DEBT(
        title = "Monthly Spend vs. Debt",
        description = "Side-by-side summary of this month's spending and total active debt",
        defaultEnabled = false,
        isBentoTile = true
    ),
    TOP_CATEGORIES(
        title = "Top Spending Categories",
        description = "Interactive category breakdown chips for your top expenses",
        defaultEnabled = false,
        isBentoTile = false
    ),
    DEBT_PROGRESS(
        title = "Debt Payoff Focus",
        description = "Highest-APR payoff target, total balances, and monthly minimums",
        defaultEnabled = false,
        isBentoTile = true
    ),
    WORK_TRAVEL(
        title = "Work Travel & Per Diem",
        description = "Per diem, editable weekly bonuses, refundable expenses, and collapsible vault codes",
        defaultEnabled = true,
        isBentoTile = true
    ),
    WORK_TIME_CLOCK(
        title = "Work Time Clock",
        description = "4-state Punch In, Lunch & Clock Out tracker synced to paycheck hours",
        defaultEnabled = false,
        isBentoTile = true
    ),
    RECENT_ACTIVITY(
        title = "Recent Activity",
        description = "Latest transactions with tap-to-inspect details and receipts",
        defaultEnabled = true,
        isBentoTile = false
    );

    companion object {
        fun defaultOrder(): List<HomeModuleType> = entries.filter { it.defaultEnabled }

        /**
         * Groups consecutive Bento-tile modules into 2-up rows while preserving full-width
         * anchors (`MONTHLY_OUTLOOK_HERO`, `RECENT_ACTIVITY`, etc.) in their exact order.
         */
        fun partitionForBentoGrid(modules: List<HomeModuleType>): List<HomeBentoRow> {
            val rows = mutableListOf<HomeBentoRow>()
            val pendingTiles = mutableListOf<HomeModuleType>()

            fun flushTiles() {
                pendingTiles.chunked(2).forEach { pair ->
                    rows.add(HomeBentoRow.BentoPairRow(left = pair[0], right = pair.getOrNull(1)))
                }
                pendingTiles.clear()
            }

            modules.forEach { module ->
                if (module.isBentoTile) {
                    pendingTiles.add(module)
                } else {
                    flushTiles()
                    rows.add(HomeBentoRow.FullRow(module))
                }
            }
            flushTiles()
            return rows
        }
    }
}

sealed interface HomeBentoRow {
    data class FullRow(val module: HomeModuleType) : HomeBentoRow
    data class BentoPairRow(val left: HomeModuleType, val right: HomeModuleType?) : HomeBentoRow
}
