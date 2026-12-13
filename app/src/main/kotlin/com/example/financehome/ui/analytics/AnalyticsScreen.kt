/**
 * WHAT THIS FILE IS:
 * The Analytics tab UI—a scrollable financial report showing your Cash Flow summary (Inflow,
 * Outflow, Net Saved, and Savings Rate), a Needs vs. Wants split bar, a Category Donut Chart,
 * a Week-by-Week Spending Bar Chart, a 6-Month Cash Flow Trajectory Chart, and your Top Merchants.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Receives a computed `AnalyticsReport` (built by `AnalyticsEngine` / `DashboardViewModel`)
 *   and displays it in a vertically scrolling `LazyColumn`.
 * - Calls `onSelectPeriod(...)` when you tap a period chip (e.g. This Cycle, This Month, 3 Months),
 *   which tells the ViewModel to recalculate the `AnalyticsReport` for that time window.
 * - Delegates chart drawing to `DonutPieChart`, `WeeklyBarChart`, and `MonthlyTrendChart`.
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to tweak: card titles, colors (`0xFF3F51B5` for Needs, `0xFFFF9800` for Wants), rounded
 *   corner radii (`18.dp`, `16.dp`), and spacing.
 * - Leave alone: percentage math (`needsFraction`, `wantsFraction`, `avgTicket`, `sharePct`) and
 *   the `onSelectPeriod` callback.
 */
package com.example.financehome.ui.analytics

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.domain.AnalyticsPeriod
import com.example.financehome.domain.AnalyticsReport
import com.example.financehome.ui.analytics.components.DonutPieChart
import com.example.financehome.ui.analytics.components.MonthlyTrendChart
import com.example.financehome.ui.analytics.components.WeeklyBarChart
import com.example.financehome.ui.theme.financeColors
import com.example.financehome.ui.theme.tabularFigures
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Main scrollable Analytics dashboard screen.
 *
 * @param report Pre-calculated financial numbers, category slices, weekly bars, and monthly trends.
 * @param onSelectPeriod Triggered when the user taps a different time period chip at the top.
 * @param currencyFormat US dollar formatter shared across all cards and charts.
 * @param onDrillDownCategory Optional callback when tapping a category slice drill-down CTA.
 * @param onDrillDownMerchant Optional callback when tapping a merchant drill-down CTA.
 */
@Composable
fun AnalyticsScreen(
    report: AnalyticsReport,
    onSelectPeriod: (AnalyticsPeriod) -> Unit,
    currencyFormat: NumberFormat,
    modifier: Modifier = Modifier,
    onDrillDownCategory: ((String) -> Unit)? = null,
    onDrillDownMerchant: ((String) -> Unit)? = null
) {
    val semColors = MaterialTheme.financeColors
    // Format start and end dates once per report change (e.g. "Nov 1 – Nov 30").
    val dtf = remember { DateTimeFormatter.ofPattern("MMM d", Locale.US) }
    val dateRangeSubtitle = remember(report.startDate, report.endDate, dtf) {
        "${report.startDate.format(dtf)} – ${report.endDate.format(dtf)}"
    }

    // `LazyColumn` renders each analytics card vertically as you scroll down.
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Period Filter Chips (horizontally scrollable row at the very top)
        item {
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AnalyticsPeriod.values().forEach { period ->
                    FilterChip(
                        selected = report.period == period,
                        onClick = { onSelectPeriod(period) },
                        label = { Text(period.displayName) },
                        leadingIcon = if (report.period == period) {
                            {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        } else null
                    )
                }
            }
        }

        // Cash Flow KPI Card: Inflow vs Outflow vs Net Saved + Savings Rate badge
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Cash Flow Summary",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = dateRangeSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // Savings Rate Badge
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (report.cashFlow.netSavings >= 0) semColors.income.copy(alpha = 0.15f) else semColors.expense.copy(alpha = 0.15f)
                        ) {
                            Text(
                                text = if (report.cashFlow.netSavings >= 0) {
                                    String.format(Locale.US, "%.1f%% Saved", report.cashFlow.savingsRate)
                                } else {
                                    "Deficit"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold).tabularFigures(),
                                color = if (report.cashFlow.netSavings >= 0) semColors.income else semColors.expense,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        // Inflow (ArrowUpward in income green)
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Default.ArrowUpward,
                                    contentDescription = null,
                                    tint = semColors.income,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Inflow",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = currencyFormat.format(report.cashFlow.totalIncome),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = semColors.income
                                ).tabularFigures()
                            )
                        }

                        // Outflow (ArrowDownward in expense red)
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Default.ArrowDownward,
                                    contentDescription = null,
                                    tint = semColors.expense,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Outflow",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = currencyFormat.format(report.cashFlow.totalExpense),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = semColors.expense
                                ).tabularFigures()
                            )
                        }

                        // Net
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Net Saved",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = currencyFormat.format(report.cashFlow.netSavings),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = if (report.cashFlow.netSavings >= 0) semColors.income else semColors.expense
                                ).tabularFigures()
                            )
                        }
                    }
                }
            }
        }

        // Needs vs Wants (50/30/20 Rule) Card
        if (report.cashFlow.totalExpense > 0) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Needs vs. Wants Split",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = "Total Outflow: ${currencyFormat.format(report.cashFlow.totalExpense)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // Dual progress bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(5.dp))
                        ) {
                            val needsFraction = (report.cashFlow.needsPercentage / 100f).toFloat().coerceIn(0f, 1f)
                            val wantsFraction = (report.cashFlow.wantsPercentage / 100f).toFloat().coerceIn(0f, 1f)

                            if (needsFraction > 0f) {
                                Box(
                                    modifier = Modifier
                                        .weight(needsFraction)
                                        .fillMaxHeight()
                                        .background(Color(0xFF3F51B5))
                                )
                            }
                            if (wantsFraction > 0f) {
                                Box(
                                    modifier = Modifier
                                        .weight(wantsFraction)
                                        .fillMaxHeight()
                                        .background(Color(0xFFFF9800))
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF3F51B5))
                                )
                                Text(
                                    text = "Needs: ${currencyFormat.format(report.cashFlow.needsTotal)} (${String.format(Locale.US, "%.0f%%", report.cashFlow.needsPercentage)})",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFFF9800))
                                )
                                Text(
                                    text = "Wants: ${currencyFormat.format(report.cashFlow.wantsTotal)} (${String.format(Locale.US, "%.0f%%", report.cashFlow.wantsPercentage)})",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }
            }
        }

        // Spending by Category Donut Chart Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = "Spending by Category",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )

                    DonutPieChart(
                        slices = report.categorySlices,
                        totalAmount = report.cashFlow.totalExpense,
                        currencyFormat = currencyFormat,
                        onViewCategoryTransactions = onDrillDownCategory
                    )
                }
            }
        }

        // Week-over-Week Comparative Bar Chart Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp)
                ) {
                    WeeklyBarChart(
                        weeklyBars = report.weeklyBars,
                        averageWeeklySpend = report.averageWeeklySpend,
                        currencyFormat = currencyFormat
                    )
                }
            }
        }

        // 6-Month Cash Flow Trajectory Chart Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp)
                ) {
                    MonthlyTrendChart(
                        monthlyTrends = report.monthlyTrends,
                        currencyFormat = currencyFormat
                    )
                }
            }
        }

        // Top Merchants Card
        if (report.topMerchants.isNotEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        var expandedMerchant by remember(report.topMerchants) { mutableStateOf<String?>(null) }
                        Text(
                            text = "Top Spending Merchants",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )

                        report.topMerchants.forEachIndexed { idx, merchant ->
                            val isExpanded = expandedMerchant == merchant.merchant
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        expandedMerchant = if (isExpanded) null else merchant.merchant
                                    }
                                    .padding(vertical = 4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = "${idx + 1}",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                                )
                                            }
                                        }

                                        Column {
                                            Text(
                                                text = merchant.merchant,
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                                            )
                                            Text(
                                                text = "${merchant.count} ${if (merchant.count == 1) "transaction" else "transactions"}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.outline
                                            )
                                        }
                                    }

                                    Text(
                                        text = currencyFormat.format(merchant.amount),
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = semColors.expense
                                        ).tabularFigures()
                                    )
                                }
                                if (isExpanded && merchant.count > 0) {
                                    val avgTicket = merchant.amount / merchant.count
                                    val sharePct = if (report.cashFlow.totalExpense > 0.0) {
                                        (merchant.amount / report.cashFlow.totalExpense) * 100.0
                                    } else 0.0
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 34.dp, top = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Avg ticket: ${currencyFormat.format(avgTicket)} • ${String.format(Locale.US, "%.1f%%", sharePct)} of period outflow",
                                            style = MaterialTheme.typography.labelSmall.tabularFigures(),
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (onDrillDownMerchant != null) {
                                            TextButton(
                                                onClick = { onDrillDownMerchant(merchant.merchant) },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                            ) {
                                                Text(
                                                    text = "View Transactions ›",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(80.dp))
        }
    }
}
