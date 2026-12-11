/**
 * PLAIN-ENGLISH OVERVIEW:
 * This file is the app's "Charts & Reports Math Engine." Given your list of saved transactions
 * and a chosen time window (like "This Month" or "Last 90 Days"), it computes cash flow totals,
 * Needs vs. Wants percentages, category pie-chart slices, weekly spending bars, 6-month trends,
 * and your top 5 merchants.
 *
 * WHY IT LIVES SEPARATELY FROM UI SCREENS ("MATH ENGINE"):
 * Doing grouping, sorting, and percentage math here (instead of inside Compose UI screens) keeps
 * the Analytics screen fast and readable, and lets automated tests verify every chart calculation.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Calls `DateRangeHelper.getRangeForAnalytics(...)` so "This Month" matches the Dashboard's month bounds.
 * - Calls `Transaction.isQualifiedSpending()` and `Transaction.isInternalTransfer()` from
 *   `TransactionSpendingRules.kt` so transfers, credit card payments, refunds, and work-reimbursable
 *   expenses don't inflate your personal spending charts.
 * - Returns an `AnalyticsReport` (defined in `AnalyticsModels.kt`) to `AnalyticsViewModel`.
 *
 * SAFE VS. UNSAFE TO EDIT:
 * - SAFE: Changing hex colors in `CategoryColors` or `FallbackPalette` if you want different chart colors,
 *   or changing `.take(5)` in `computeTopMerchants` to show more/fewer top merchants.
 * - LEAVE ALONE: `generateReport` signature and spending/transfer exclusion checks.
 */
package com.example.financehome.domain

import androidx.compose.ui.graphics.Color
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionType
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Pure analytics calculator that transforms raw [Transaction] lists into [AnalyticsReport] charts/metrics.
 */
object AnalyticsEngine {

    // Fixed color assignments for common spending categories so charts stay visually consistent.
    val CategoryColors = mapOf(
        "Groceries" to Color(0xFF2E7D32),       // Rich Green
        "Food & Dining" to Color(0xFFFF8F00),   // Amber/Orange
        "Dining" to Color(0xFFFF8F00),
        "Coffee" to Color(0xFF8D6E63),          // Warm Brown
        "Housing" to Color(0xFF303F9F),         // Deep Indigo
        "Rent" to Color(0xFF303F9F),
        "Utilities" to Color(0xFF0097A7),       // Cyan
        "Bills" to Color(0xFF0288D1),          // Light Blue
        "Transportation" to Color(0xFF00796B),  // Teal
        "Gas" to Color(0xFF00796B),
        "Shopping" to Color(0xFFC2185B),        // Pink
        "Entertainment" to Color(0xFF7B1FA2),   // Purple
        "Healthcare" to Color(0xFFD32F2F),      // Red
        "Health" to Color(0xFFD32F2F),
        "Debts" to Color(0xFF5E35B1),           // Deep Violet
        "Fees" to Color(0xFF6D4C41),            // Espresso Brown
        "Other" to Color(0xFF546E7A)            // Blue Grey
    )

    // Rotating backup palette used when a user creates a custom category not listed above.
    private val FallbackPalette = listOf(
        Color(0xFF1E88E5), Color(0xFF43A047), Color(0xFFFB8C00),
        Color(0xFF8E24AA), Color(0xFF00ACC1), Color(0xFFE53935),
        Color(0xFF3949AB), Color(0xFFF4511E), Color(0xFF7CB342),
        Color(0xFFD81B60), Color(0xFF00897B), Color(0xFF6D4C41)
    )

    /**
     * Picks a consistent chart [Color] for [category], trying exact match first, then partial
     * keyword match, then hashing unknown/custom names deterministically into [FallbackPalette].
     */
    fun getCategoryColor(category: String, index: Int = 0): Color {
        CategoryColors[category]?.let { return it }
        CategoryColors.entries.firstOrNull { it.key.contains(category, ignoreCase = true) }?.let { return it.value }
        val hashIndex = if (index != 0) index else (category.trim().lowercase(Locale.US).hashCode() and 0x7fffffff)
        return FallbackPalette[hashIndex % FallbackPalette.size]
    }

    /**
     * Generates a comprehensive [AnalyticsReport] from the full list of [transactions] for the
     * selected [period].
     *
     * Orchestrates five specialized helpers:
     * 1. [computeDateRange] (via `DateRangeHelper`) to pick exact start/end boundaries
     * 2. [computeCashFlow] for total income, spending, savings rate, and Needs vs. Wants
     * 3. [computeCategorySlices] for category pie chart percentages
     * 4. [computeWeeklyBars] for weekly spending bars & average weekly spend
     * 5. [computeMonthlyTrends] and [computeTopMerchants] for 6-month trends and top stores
     */
    fun generateReport(
        transactions: List<Transaction>,
        period: AnalyticsPeriod,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        debts: List<Debt> = emptyList()
    ): AnalyticsReport {
        val (startDate, endDate) = computeDateRange(period, today, transactions, zoneId)
        val debtsById = debts.associateBy { it.id }

        // Convert each transaction's epoch-millisecond timestamp into a local calendar date once up front.
        val transactionsWithDates = transactions.map { t ->
            val date = Instant.ofEpochMilli(t.timestampMillis).atZone(zoneId).toLocalDate()
            t to date
        }

        // Keep only transactions inside [startDate, endDate] for period-specific totals.
        val periodTransactions = transactionsWithDates.filter { (_, date) ->
            !date.isBefore(startDate) && !date.isAfter(endDate)
        }.map { it.first }

        // Cash flow summary (income, expense, savings, needs vs wants)
        val cashFlow = computeCashFlow(periodTransactions, debtsById)

        // Category breakdown (sorted largest to smallest)
        val categorySlices = computeCategorySlices(periodTransactions, cashFlow.totalExpense, debtsById)

        // Weekly breakdown (always uses transactionsWithDates so rolling windows have full history)
        val (weeklyBars, avgWeekly) = computeWeeklyBars(transactionsWithDates, period, startDate, endDate, today, debtsById)

        // Monthly trends across last 6 calendar months (independent of selected period filter)
        val monthlyTrends = computeMonthlyTrends(transactionsWithDates, today, debtsById)

        // Top 5 merchants in the selected period
        val topMerchants = computeTopMerchants(periodTransactions, debtsById)

        return AnalyticsReport(
            period = period,
            startDate = startDate,
            endDate = endDate,
            cashFlow = cashFlow,
            categorySlices = categorySlices,
            weeklyBars = weeklyBars,
            averageWeeklySpend = avgWeekly,
            monthlyTrends = monthlyTrends,
            topMerchants = topMerchants
        )
    }

    /**
     * Delegates to [DateRangeHelper.getRangeForAnalytics] so Analytics uses the same date rules
     * as the rest of the app.
     */
    private fun computeDateRange(
        period: AnalyticsPeriod,
        today: LocalDate,
        transactions: List<Transaction>,
        zoneId: ZoneId
    ): Pair<LocalDate, LocalDate> {
        val range = DateRangeHelper.getRangeForAnalytics(period, today, transactions, zoneId)
        return range.startDate to range.endDate
    }

    /**
     * Sums income (non-transfer credits) and qualified spending (via `isQualifiedSpending()`),
     * splitting spending into Needs (`!isDiscretionary`) vs. Wants (`isDiscretionary`).
     */
    private fun computeCashFlow(
        transactions: List<Transaction>,
        debtsById: Map<String, Debt> = emptyMap()
    ): CashFlowSummary {
        var totalIncome = 0.0
        var totalExpense = 0.0
        var needsTotal = 0.0
        var wantsTotal = 0.0

        for (t in transactions) {
            if (t.type == TransactionType.CREDIT) {
                // Only count real inbound money, not internal transfers from another personal account.
                if (!t.isInternalTransfer()) {
                    totalIncome += t.amount
                }
            } else if (t.isQualifiedSpending(debtsById)) {
                // `isQualifiedSpending()` already filters out transfers, card payments, refunds, and work-reimbursable items.
                totalExpense += t.amount
                if (t.isDiscretionary) {
                    wantsTotal += t.amount
                } else {
                    needsTotal += t.amount
                }
            }
        }

        val netSavings = totalIncome - totalExpense
        val savingsRate = if (totalIncome > 0) {
            maxOf(0.0, (netSavings / totalIncome) * 100.0)
        } else {
            0.0
        }

        val needsPercentage = if (totalExpense > 0) (needsTotal / totalExpense) * 100.0 else 0.0
        val wantsPercentage = if (totalExpense > 0) (wantsTotal / totalExpense) * 100.0 else 0.0

        return CashFlowSummary(
            totalIncome = totalIncome,
            totalExpense = totalExpense,
            netSavings = netSavings,
            savingsRate = savingsRate,
            needsTotal = needsTotal,
            wantsTotal = wantsTotal,
            needsPercentage = needsPercentage,
            wantsPercentage = wantsPercentage
        )
    }

    /**
     * Groups qualified spending transactions by category, computes each category's share of
     * [totalExpense], and assigns chart colors via [getCategoryColor].
     */
    private fun computeCategorySlices(
        transactions: List<Transaction>,
        totalExpense: Double,
        debtsById: Map<String, Debt> = emptyMap()
    ): List<CategorySlice> {
        val debits = transactions.filter { it.isQualifiedSpending(debtsById) }
        if (debits.isEmpty() || totalExpense <= 0.0) return emptyList()

        return debits.groupBy { it.category }
            .mapValues { entry ->
                val amount = entry.value.sumOf { it.amount }
                val count = entry.value.size
                amount to count
            }
            .toList()
            .sortedByDescending { it.second.first }
            .mapIndexed { index, (cat, pair) ->
                val (amount, count) = pair
                val percentage = (amount / totalExpense) * 100.0
                CategorySlice(
                    category = cat,
                    amount = amount,
                    percentage = percentage,
                    color = getCategoryColor(cat, index),
                    transactionCount = count
                )
            }
    }

    /**
     * Builds weekly spending bars and calculates the average weekly spend.
     * - For `THIS_MONTH` / `LAST_MONTH`: splits the month into 4 calendar buckets (Days 1-7, 8-14, 15-21, 22-end).
     * - For `LAST_30_DAYS` / `LAST_90_DAYS` / `ALL_TIME`: builds rolling 7-day chunks ending at [endDate].
     */
    private fun computeWeeklyBars(
        transactionsWithDates: List<Pair<Transaction, LocalDate>>,
        period: AnalyticsPeriod,
        startDate: LocalDate,
        endDate: LocalDate,
        today: LocalDate,
        debtsById: Map<String, Debt> = emptyMap()
    ): Pair<List<WeeklyBarData>, Double> {
        val bars = mutableListOf<WeeklyBarData>()

        if (period == AnalyticsPeriod.THIS_MONTH || period == AnalyticsPeriod.LAST_MONTH) {
            // Divide month into 4 calendar week buckets: Days 1-7, 8-14, 15-21, 22-end
            val month = startDate.month
            val year = startDate.year
            val totalDays = startDate.lengthOfMonth()

            val weekRanges = listOf(
                1 to 7,
                8 to 14,
                15 to 21,
                22 to totalDays
            )

            weekRanges.forEachIndexed { idx, (startDay, endDay) ->
                val wStart = LocalDate.of(year, month, startDay)
                val wEnd = LocalDate.of(year, month, minOf(endDay, totalDays))

                val spend = transactionsWithDates
                    .filter { (t, date) -> t.isQualifiedSpending(debtsById) && !date.isBefore(wStart) && !date.isAfter(wEnd) }
                    .sumOf { it.first.amount }

                val isCurrent = !today.isBefore(wStart) && !today.isAfter(wEnd)

                bars.add(
                    WeeklyBarData(
                        weekLabel = "W${idx + 1} (${wStart.dayOfMonth}-${wEnd.dayOfMonth})",
                        startDate = wStart,
                        endDate = wEnd,
                        spending = spend,
                        isCurrentWeek = isCurrent
                    )
                )
            }
        } else {
            // 4 rolling 7-day chunks ending at endDate (or 8 chunks for Last 90 Days)
            var currentEnd = endDate
            val numWeeks = if (period == AnalyticsPeriod.LAST_90_DAYS) 8 else 4

            val dtf = DateTimeFormatter.ofPattern("M/d", Locale.US)
            for (i in 0 until numWeeks) {
                val currentStart = currentEnd.minusDays(6)
                val spend = transactionsWithDates
                    .filter { (t, date) -> t.isQualifiedSpending(debtsById) && !date.isBefore(currentStart) && !date.isAfter(currentEnd) }
                    .sumOf { it.first.amount }

                val isCurrent = !today.isBefore(currentStart) && !today.isAfter(currentEnd)

                bars.add(
                    0, // prepend so oldest is on the left
                    WeeklyBarData(
                        weekLabel = "${currentStart.format(dtf)}-${currentEnd.format(dtf)}",
                        startDate = currentStart,
                        endDate = currentEnd,
                        spending = spend,
                        isCurrentWeek = isCurrent
                    )
                )
                currentEnd = currentStart.minusDays(1)
            }
        }

        val totalSpending = bars.sumOf { it.spending }
        val avgWeekly = if (bars.isNotEmpty()) totalSpending / bars.size else 0.0

        return bars to avgWeekly
    }

    /**
     * Computes monthly income, qualified spending, and net cash flow across the past 6 calendar
     * months (oldest to newest) for the multi-month trend chart.
     */
    private fun computeMonthlyTrends(
        transactionsWithDates: List<Pair<Transaction, LocalDate>>,
        today: LocalDate,
        debtsById: Map<String, Debt> = emptyMap()
    ): List<MonthlyTrendData> {
        val trends = mutableListOf<MonthlyTrendData>()
        val dtf = DateTimeFormatter.ofPattern("MMM", Locale.US)

        // Past 6 calendar months (5 months ago down to 0 = current month)
        for (i in 5 downTo 0) {
            val ym = YearMonth.from(today).minusMonths(i.toLong())
            val start = ym.atDay(1)
            val end = ym.atEndOfMonth()

            val monthTxs = transactionsWithDates.filter { (_, date) ->
                !date.isBefore(start) && !date.isAfter(end)
            }

            var income = 0.0
            var expense = 0.0
            for ((t, _) in monthTxs) {
                if (t.type == TransactionType.CREDIT) {
                    if (!t.isInternalTransfer()) {
                        income += t.amount
                    }
                } else if (t.isQualifiedSpending(debtsById)) {
                    expense += t.amount
                }
            }

            trends.add(
                MonthlyTrendData(
                    monthLabel = start.format(dtf),
                    year = ym.year,
                    month = ym.monthValue,
                    income = income,
                    expense = expense,
                    net = income - expense
                )
            )
        }

        return trends
    }

    /**
     * Ranks merchants by total qualified spending in the period and returns the top 5.
     */
    private fun computeTopMerchants(
        transactions: List<Transaction>,
        debtsById: Map<String, Debt> = emptyMap()
    ): List<MerchantSpend> {
        return transactions.filter { it.isQualifiedSpending(debtsById) }
            .groupBy { it.merchant }
            .map { (merchant, txList) ->
                MerchantSpend(
                    merchant = merchant,
                    amount = txList.sumOf { it.amount },
                    count = txList.size
                )
            }
            .sortedByDescending { it.amount }
            .take(5)
    }
}
