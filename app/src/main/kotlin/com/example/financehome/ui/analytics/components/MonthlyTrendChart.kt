/**
 * WHAT THIS FILE IS:
 * A custom-built 6-Month Cash Flow Trajectory bar chart (`MonthlyTrendChart`) that draws
 * side-by-side Income (green) and Outflow (red) vertical bars for each recent month.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Called by `AnalyticsScreen.kt` with `report.monthlyTrends` (a list of `MonthlyTrendData`
 *   computed by `AnalyticsEngine`).
 * - Rather than using a heavy third-party charting library, it scales each bar's height directly
 *   in Compose (`(value / ceiling) * 120.dp`) and lets you tap any month column to inspect its exact
 *   Income, Outflow, and Net Saved banner at the top.
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to tweak: bar width (`10.dp`), chart max bar height (`120`), title text, and colors
 *   (`ColorIncome`, `ColorExpense`).
 * - Leave alone: the `ceiling` scaling math (`maxOf(maxVal, 100.0)`) and `.coerceIn(0.01f, 1f)`,
 *   which prevent divide-by-zero crashes when a month has $0 activity.
 */
package com.example.financehome.ui.analytics.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.example.financehome.domain.MonthlyTrendData
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import java.text.NumberFormat

/**
 * Draws a grouped vertical bar chart comparing monthly Income vs. Outflow.
 * Tapping a month highlights it and reveals a summary strip with exact dollar totals.
 */
@Composable
fun MonthlyTrendChart(
    monthlyTrends: List<MonthlyTrendData>,
    currencyFormat: NumberFormat,
    modifier: Modifier = Modifier
) {
    if (monthlyTrends.isEmpty()) return

    // Tracks which month column the user tapped (null = none selected).
    var selectedTrendIndex by remember(monthlyTrends) { mutableStateOf<Int?>(null) }
    val selectedTrend = selectedTrendIndex?.let { monthlyTrends.getOrNull(it) }
    // Find the tallest bar across all months so every other bar scales proportionally beneath it.
    val maxVal = monthlyTrends.maxOfOrNull { maxOf(it.income, it.expense) } ?: 1.0
    val ceiling = maxOf(maxVal, 100.0)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Legend: title on the left, green Income / red Outflow dots on the right
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "6-Month Cash Flow Trajectory",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
            )

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(ColorIncome)
                    )
                    Text("Income", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(ColorExpense)
                    )
                    Text("Outflow", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // Detail strip shown when a month is tapped: shows In, Out, and Net (+ or -).
        if (selectedTrend != null) {
            val net = selectedTrend.income - selectedTrend.expense
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${selectedTrend.monthLabel}: In ${currencyFormat.format(selectedTrend.income)} • Out ${currencyFormat.format(selectedTrend.expense)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = (if (net >= 0) "+" else "") + currencyFormat.format(net),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (net >= 0) ColorIncome else ColorExpense
                    )
                }
            }
        }

        // Grouped Bar Chart: each month is a bottom-aligned Column containing two side-by-side Box bars
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
                .padding(top = 10.dp, bottom = 4.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .align(Alignment.BottomCenter),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.Bottom
            ) {
                monthlyTrends.forEachIndexed { idx, trend ->
                    // Scale dollar values into a 0.01..1.0 fraction of the 120.dp maximum bar height.
                    val incomeFraction = (trend.income / ceiling).toFloat().coerceIn(0.01f, 1f)
                    val expenseFraction = (trend.expense / ceiling).toFloat().coerceIn(0.01f, 1f)

                    val incomeHeight = (incomeFraction * 120).dp
                    val expenseHeight = (expenseFraction * 120).dp
                    val isSelected = selectedTrendIndex == idx

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                selectedTrendIndex = if (isSelected) null else idx
                            }
                    ) {
                        // Dual bars side-by-side
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            // Income bar
                            Box(
                                modifier = Modifier
                                    .width(10.dp)
                                    .height(incomeHeight)
                                    .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                    .background(if (isSelected) ColorIncome else ColorIncome.copy(alpha = 0.85f))
                            )
                            // Expense bar
                            Box(
                                modifier = Modifier
                                    .width(10.dp)
                                    .height(expenseHeight)
                                    .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                    .background(if (isSelected) ColorExpense else ColorExpense.copy(alpha = 0.85f))
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        // Month label
                        Text(
                            text = trend.monthLabel,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                            ),
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
