/**
 * PLAIN-ENGLISH OVERVIEW:
 * This file defines the building blocks ("modules") that can appear on your customizable Home
 * screen—such as Safe-to-Spend, Bills This Paycheck, Work Travel, and Recent Activity—and
 * organizes them into a clean "Bento grid" (a mix of full-width banners and side-by-side square-ish tiles).
 *
 * WHY IT LIVES SEPARATELY FROM UI SCREENS ("MATH ENGINE"):
 * Separating layout rules (which cards belong side-by-side vs. full-width) from Jetpack Compose
 * rendering code lets us verify the row-packing algorithm independently and keeps the Dashboard UI clean.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - `DashboardViewModel` and `UserPreferencesRepository` store which `HomeModuleType` items the
 *   user enabled and in what order.
 * - `DashboardScreen` calls `HomeModuleType.partitionForBentoGrid(enabledModules)` to turn that flat
 *   list into `FullRow` and `BentoPairRow` items before drawing them on screen.
 *
 * SAFE VS. UNSAFE TO EDIT:
 * - SAFE: Changing human-readable `title`, `description`, or `defaultEnabled = true/false` on a module.
 * - LEAVE ALONE: Enum entry names (e.g., `SAFE_TO_SPEND`, `WORK_TRAVEL`) because saved user
 *   preferences reference those exact names!
 */
package com.example.financehome.domain

/**
 * Every customizable card/tile available on the Home Dashboard.
 *
 * @property title Display name shown in the "Customize Home" sheet and card headers.
 * @property description Short explanation shown in the Customize Home picker.
 * @property defaultEnabled Whether new users see this module turned on by default.
 * @property isBentoTile If `true`, this card can sit side-by-side in a 2-column Bento row;
 *   if `false`, it always stretches across the full width of the screen.
 */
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
        /** Returns the starter list of Home modules enabled on a fresh install. */
        fun defaultOrder(): List<HomeModuleType> = entries.filter { it.defaultEnabled }

        /**
         * Bento tile partitioning: groups consecutive Bento-tile modules (`isBentoTile == true`)
         * into 2-column rows (`BentoPairRow`) while preserving full-width anchor cards (`FullRow`
         * such as `MONTHLY_OUTLOOK_HERO` or `RECENT_ACTIVITY`) in the user's exact custom order.
         *
         * HOW IT WORKS:
         * As we walk through [modules], Bento tiles wait in a temporary bucket (`pendingTiles`).
         * Whenever we hit a full-width card—or reach the end of the list—we call `flushTiles()`,
         * which pairs up waiting tiles 2 at a time (if there's an odd one left over, `right` is `null`
         * so it renders nicely as a half-width or single tile without scrambling order).
         */
        fun partitionForBentoGrid(modules: List<HomeModuleType>): List<HomeBentoRow> {
            val rows = mutableListOf<HomeBentoRow>()
            val pendingTiles = mutableListOf<HomeModuleType>()

            // Helper that turns accumulated Bento tiles into pairs of 2 and clears the waiting bucket.
            fun flushTiles() {
                pendingTiles.chunked(2).forEach { pair ->
                    rows.add(HomeBentoRow.BentoPairRow(left = pair[0], right = pair.getOrNull(1)))
                }
                pendingTiles.clear()
            }

            modules.forEach { module ->
                if (module.isBentoTile) {
                    // Save this compact tile to pair up with the next compact tile.
                    pendingTiles.add(module)
                } else {
                    // Flush any waiting compact tiles BEFORE placing this full-width banner so order never shifts.
                    flushTiles()
                    rows.add(HomeBentoRow.FullRow(module))
                }
            }
            // Flush any trailing compact tiles at the bottom of the dashboard.
            flushTiles()
            return rows
        }
    }
}

/**
 * Represents one visual row on the Home screen after Bento partitioning:
 * either a single full-width card ([FullRow]) or a 2-column side-by-side row ([BentoPairRow]).
 */
sealed interface HomeBentoRow {
    data class FullRow(val module: HomeModuleType) : HomeBentoRow
    data class BentoPairRow(val left: HomeModuleType, val right: HomeModuleType?) : HomeBentoRow
}
