package com.example.financehome.domain

enum class HomeViewMode(val label: String) {
    DAILY("Daily"),
    OVERVIEW("Overview")
}

enum class HomeModuleType(
    val title: String,
    val description: String,
    val defaultEnabled: Boolean
) {
    MONTHLY_OUTLOOK_HERO(
        title = "Monthly Buffer & Cash Runway",
        description = "Projected month-end buffer, live cash balance, inflows, and upcoming obligations",
        defaultEnabled = false
    ),
    ACTION_ALERTS(
        title = "Pending Actions",
        description = "Uncategorized swipe badge and missing receipt quick-scanner",
        defaultEnabled = false
    ),
    CASH_BUFFER_QUICK(
        title = "Cash Buffer & Money",
        description = "Live bank buffer showing increases/decreases as you earn or spend",
        defaultEnabled = false
    ),
    SAFE_TO_SPEND(
        title = "Safe-to-Spend & Cash Hero",
        description = "Remaining paycheck safe-to-spend, daily pace, live cash balance, and month runway",
        defaultEnabled = true
    ),
    BILLS_THIS_CHECK(
        title = "Bills This Paycheck",
        description = "Next due bills and debt minimums this check with 1-tap Mark Paid",
        defaultEnabled = true
    ),
    STOCK_PRICES_PORTFOLIO(
        title = "Stock Prices & Watchlist",
        description = "Live stock & ETF quotes (SPY, VOO, QQQ, etc.) plus portfolio value",
        defaultEnabled = false
    ),
    PROJECTED_VALUES(
        title = "Projected Values & Wealth",
        description = "Monthly surplus savings forecast and 5-year / 10-year growth projection",
        defaultEnabled = false
    ),
    QUICK_STATS_SPEND_DEBT(
        title = "Monthly Spend vs. Debt",
        description = "Side-by-side summary of this month's spending and total active debt",
        defaultEnabled = false
    ),
    TOP_CATEGORIES(
        title = "Top Spending Categories",
        description = "Interactive category breakdown chips for your top expenses",
        defaultEnabled = false
    ),
    DEBT_PROGRESS(
        title = "Debt Payoff Focus",
        description = "Highest-APR payoff target, total balances, and monthly minimums",
        defaultEnabled = false
    ),
    WORK_TRAVEL(
        title = "Work Travel & Per Diem",
        description = "Per diem, editable weekly bonuses, refundable expenses, and collapsible vault codes",
        defaultEnabled = true
    ),
    WORK_TIME_CLOCK(
        title = "Work Time Clock",
        description = "4-state Punch In, Lunch & Clock Out tracker synced to paycheck hours",
        defaultEnabled = false
    ),
    RECENT_ACTIVITY(
        title = "Recent Activity",
        description = "Latest transactions with tap-to-inspect details and receipts",
        defaultEnabled = true
    );

    companion object {
        fun defaultOrder(): List<HomeModuleType> = entries.filter { it.defaultEnabled }
    }
}
