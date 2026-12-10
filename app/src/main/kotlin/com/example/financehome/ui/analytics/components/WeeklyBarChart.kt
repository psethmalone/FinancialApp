/**
 * WHAT THIS FILE IS:
 * A custom Week-by-Week Spending bar chart (`WeeklyBarChart`) that displays weekly spending columns
 * side-by-side, overlays a horizontal average benchmark line, and lets you tap any week to compare
 * it against your weekly average.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Called by `AnalyticsScreen.kt` with `report.weeklyBars` and `report.averageWeeklySpend`.
 * - Scales each bar's height proportionally in Compose (`(bar.spending / ceiling) * 120.dp`),
 *   highlighting the current week in the primary theme color and any tapped week in tertiary.
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to tweak: bar width (`28.dp`), title/pill labels, and corner radius (`6.dp`).
 * - Leave alone: `ceiling` calculation (`maxOf(maxSpend, averageWeeklySpend * 1.25, 10.0)`) and
 *   `.coerceIn(...)`, which keep bars and the average reference line aligned and crash-free.
 */
package com.example.financehome.ui.analytics.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.domain.WeeklyBarData
import java.text.NumberFormat
import java.util.Locale

/**
 * Draws a weekly spending bar chart with an average-spend benchmark line and tap-to-inspect banner.
 */
@Composable
fun WeeklyBarChart(
    weeklyBars: List<WeeklyBarData>,
    averageWeeklySpend: Double,
    currencyFormat: NumberFormat,
    modifier: Modifier = Modifier
) {
    if (weeklyBars.isEmpty()) {
        Text(
            text = "No weekly data available",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }

    // Tracks which week bar was tapped so we can highlight it and show "+/- vs avg" above the bars.
    var selectedBarIndex by remember(weeklyBars) { mutableStateOf<Int?>(null) }
    val selectedBar = selectedBarIndex?.let { weeklyBars.getOrNull(it) }
    val maxSpend = weeklyBars.maxOfOrNull { it.spending } ?: 1.0
    // Leave 25% headroom above the average (and at least $10) so the chart never looks squashed.
    val ceiling = maxOf(maxSpend, averageWeeklySpend * 1.25, 10.0)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Average benchmark pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Week-by-Week Spending",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
            )
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Text(
                    text = "Avg: ${currencyFormat.format(averageWeeklySpend)}/wk",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }

        if (selectedBar != null) {
            val diff = selectedBar.spending - averageWeeklySpend
            val diffPrefix = if (diff >= 0) "+" else "-"
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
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
                        text = "${selectedBar.weekLabel}: ${currencyFormat.format(selectedBar.spending)}",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "$diffPrefix${currencyFormat.format(kotlin.math.abs(diff))} vs avg",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Bars Container: Box lets us layer the horizontal average line underneath the week columns
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
                .padding(top = 16.dp, bottom = 4.dp)
        ) {
            // Horizontal Average Line positioned at the exact proportional height of `averageWeeklySpend`
            if (averageWeeklySpend > 0) {
                val avgFraction = (averageWeeklySpend / ceiling).toFloat().coerceIn(0.05f, 0.95f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomStart)
                        .padding(bottom = (avgFraction * 120).dp)
                        .height(1.dp)
                        .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                )
            }

            // Columns for each week
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .align(Alignment.BottomCenter),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.Bottom
            ) {
                weeklyBars.forEachIndexed { idx, bar ->
                    // Scale bar height between 2% and 100% of 120.dp so even tiny weeks remain tappable.
                    val fraction = (bar.spending / ceiling).toFloat().coerceIn(0.02f, 1f)
                    val barHeight = (fraction * 120).dp
                    val isSelected = selectedBarIndex == idx

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                selectedBarIndex = if (isSelected) null else idx
                            }
                    ) {
                        // Amount above bar
                        Text(
                            text = if (bar.spending > 0) String.format(Locale.US, "$%.0f", bar.spending) else "$0",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = if (bar.isCurrentWeek || isSelected) FontWeight.Bold else FontWeight.Normal
                            ),
                            color = if (bar.isCurrentWeek || isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        // Vertical bar
                        Box(
                            modifier = Modifier
                                .width(28.dp)
                                .height(barHeight)
                                .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                .background(
                                    when {
                                        isSelected -> MaterialTheme.colorScheme.tertiary
                                        bar.isCurrentWeek -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                                    }
                                )
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        // Week label below
                        Text(
                            text = bar.weekLabel,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.sp,
                                fontWeight = if (bar.isCurrentWeek) FontWeight.Bold else FontWeight.Normal
                            ),
                            color = if (bar.isCurrentWeek) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
