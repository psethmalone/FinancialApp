/**
 * PLAIN-ENGLISH OVERVIEW:
 * This file defines the "report card" data models used by the Analytics screen—holding things
 * like pie-chart category slices, weekly bar-chart data, 6-month income/expense trends, and
 * your top 5 most-visited merchants.
 *
 * WHY IT LIVES SEPARATELY FROM UI SCREENS ("MATH ENGINE"):
 * Keeping the data shapes separate from the chart UI lets `AnalyticsEngine` crunch all the numbers
 * in pure Kotlin and hand a clean, ready-to-draw [AnalyticsReport] to Jetpack Compose charts.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Built by `AnalyticsEngine.generateReport(...)`.
 * - `AnalyticsPeriod` is passed to `DateRangeHelper.getRangeForAnalytics(...)`.
 * - Displayed by `AnalyticsScreen` and `AnalyticsViewModel`.
 *
 * SAFE VS. UNSAFE TO EDIT:
 * - SAFE: Changing `displayName` strings on [AnalyticsPeriod] (e.g., `"This Month"`).
 * - LEAVE ALONE: Enum names and data class property names/types.
 */
package com.example.financehome.domain

import androidx.compose.ui.graphics.Color
import java.time.LocalDate

/**
 * Time-window filter options shown at the top of the Analytics screen.
 */
enum class AnalyticsPeriod(val displayName: String) {
    THIS_MONTH("This Month"),
    LAST_MONTH("Last Month"),
    LAST_30_DAYS("Last 30 Days"),
    LAST_90_DAYS("Last 90 Days"),
    ALL_TIME("All Time")
}

/**
 * One slice of the spending-by-category donut/pie chart.
 *
 * @property category Category name (e.g., `"Groceries"`).
 * @property amount Total dollars spent in this category.
 * @property percentage Share of total spending (`0.0` to `100.0`).
 * @property color Chart color assigned by `AnalyticsEngine.getCategoryColor`.
 * @property transactionCount How many purchases fell into this category.
 */
data class CategorySlice(
    val category: String,
    val amount: Double,
    val percentage: Double, // 0.0 to 100.0
    val color: Color,
    val transactionCount: Int
)

/**
 * High-level income vs. expense summary, including Needs vs. Wants breakdown.
 *
 * @property totalIncome Total non-transfer credits (deposits) in the period.
 * @property totalExpense Total qualified consumer spending (debits) in the period.
 * @property netSavings `totalIncome - totalExpense`.
 * @property savingsRate Percentage of income saved (`0.0` if netSavings is negative or income is 0).
 * @property needsTotal Spending marked non-discretionary (`isDiscretionary == false`).
 * @property wantsTotal Spending marked discretionary (`isDiscretionary == true`).
 * @property needsPercentage Share of `totalExpense` spent on Needs.
 * @property wantsPercentage Share of `totalExpense` spent on Wants.
 */
data class CashFlowSummary(
    val totalIncome: Double,
    val totalExpense: Double,
    val netSavings: Double,
    val savingsRate: Double, // percentage e.g. 25.5
    val needsTotal: Double,
    val wantsTotal: Double,
    val needsPercentage: Double,
    val wantsPercentage: Double
)

/**
 * One vertical bar in the Weekly Spending bar chart.
 */
data class WeeklyBarData(
    val weekLabel: String,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val spending: Double,
    val isCurrentWeek: Boolean
)

/**
 * One month column in the 6-month Income vs. Expense trend chart.
 */
data class MonthlyTrendData(
    val monthLabel: String,
    val year: Int,
    val month: Int,
    val income: Double,
    val expense: Double,
    val net: Double
)

/**
 * One row in the Top Merchants leaderboard.
 */
data class MerchantSpend(
    val merchant: String,
    val amount: Double,
    val count: Int
)

/**
 * Complete bundle of analytics metrics and chart datasets returned by `AnalyticsEngine.generateReport`.
 */
data class AnalyticsReport(
    val period: AnalyticsPeriod,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val cashFlow: CashFlowSummary,
    val categorySlices: List<CategorySlice>,
    val weeklyBars: List<WeeklyBarData>,
    val averageWeeklySpend: Double,
    val monthlyTrends: List<MonthlyTrendData>,
    val topMerchants: List<MerchantSpend>
)
