/**
 * WHAT THIS FILE IS:
 * A custom-drawn interactive Donut Pie Chart (`DonutPieChart`) and category breakdown legend used
 * on the Analytics screen to show how much you spent in each category.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Called by `AnalyticsScreen.kt` with `report.categorySlices` and `report.cashFlow.totalExpense`.
 * - Uses Jetpack Compose's low-level `Canvas` (`drawArc`) to paint curved ring segments in a circle,
 *   plus `detectTapGestures` so tapping any slice on the ring (or any row in the legend below)
 *   highlights that slice and shows its exact dollar amount and percentage inside the donut hole.
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to tweak: the tiny-slice cutoff (`3.0` percent grouped into `"Other"`), the `"Other"` slice
 *   color (`0xFF9E9E9E`), and gap angle (`2.2f` degrees between slices).
 * - Leave alone: the `atan2` angle hit-test math and `Stroke` / `drawArc` geometry—those keep taps
 *   lined up with the drawn ring segments and prevent text from overflowing the center hole.
 */
package com.example.financehome.ui.analytics.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.min
import com.example.financehome.domain.CategorySlice
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Draws an interactive category Donut chart with a clickable legend beneath it.
 *
 * @param slices List of spending categories with amounts, percentages, and colors.
 * @param totalAmount Total spending for the selected period (shown in the center when no slice is tapped).
 * @param currencyFormat US dollar formatter for center readout and legend rows.
 */
@Composable
fun DonutPieChart(
    slices: List<CategorySlice>,
    totalAmount: Double,
    currencyFormat: NumberFormat,
    modifier: Modifier = Modifier,
    onViewCategoryTransactions: ((String) -> Unit)? = null
) {
    // Remembers whichever slice the user tapped so we can highlight it and display it in the center.
    var selectedSlice by remember { mutableStateOf<CategorySlice?>(null) }

    // Pre-aggregate slices under 3% into "Other" so the ring stays readable without sliver-thin wedges.
    val displaySlices = remember(slices) {
        if (slices.isEmpty()) emptyList()
        else {
            val major = mutableListOf<CategorySlice>()
            var otherAmt = 0.0
            var otherCount = 0
            var otherPct = 0.0

            slices.forEach { slice ->
                if (slice.percentage < 3.0) {
                    otherAmt += slice.amount
                    otherCount += slice.transactionCount
                    otherPct += slice.percentage
                } else {
                    major.add(slice)
                }
            }

            if (otherAmt > 0.0) {
                major.add(
                    CategorySlice(
                        category = "Other",
                        amount = otherAmt,
                        percentage = otherPct,
                        color = Color(0xFF9E9E9E),
                        transactionCount = otherCount
                    )
                )
            }
            major
        }
    }

    // Reset selection if slices change (for example, when the user switches time periods).
    LaunchedEffect(displaySlices) {
        selectedSlice = null
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (displaySlices.isEmpty() || totalAmount <= 0.0) {
            Box(
                modifier = Modifier
                    .size(180.dp)
                    .padding(8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No spending recorded in this period",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            // Responsive Donut Chart with non-overlapping butt-cap segments and bounded center text
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                val outerDiameter = min(maxWidth * 0.72f, 216.dp).coerceIn(156.dp, min(maxWidth, 216.dp))
                val canvasPadding = 12.dp
                val ringBoxSize = outerDiameter - (canvasPadding * 2)
                val strokeRatio = 0.145f
                val maxStrokeRatio = strokeRatio * 1.12f
                // Clear inner hole width inscribed inside the expanded stroke so center text never touches the ring.
                val safeCenterWidth = (ringBoxSize * (1f - 2f * maxStrokeRatio) * 0.84f).coerceAtLeast(88.dp)

                Box(
                    modifier = Modifier
                        .size(outerDiameter)
                        .padding(canvasPadding),
                    contentAlignment = Alignment.Center
                ) {
                    // `Canvas` lets us draw exact geometric arcs and handle finger taps by angle & radius.
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(displaySlices) {
                                detectTapGestures { offset ->
                                    // Measure how far the tap landed from the circle's center (dx, dy, dist).
                                    val center = Offset(size.width / 2f, size.height / 2f)
                                    val dx = offset.x - center.x
                                    val dy = offset.y - center.y
                                    val dist = sqrt(dx * dx + dy * dy)
                                    val baseStroke = size.width * strokeRatio
                                    val maxStroke = size.width * maxStrokeRatio
                                    val ringRadius = (size.width - maxStroke) / 2f
                                    val minHit = ringRadius - baseStroke * 0.75f
                                    val maxHit = ringRadius + maxStroke * 0.6f

                                    // Only match a slice if the user tapped on the ring itself (not outside or dead center).
                                    if (dist in minHit..maxHit) {
                                        // Convert (dx, dy) into a 0..360 degree clockwise angle starting from 12 o'clock (-90°).
                                        var touchAngle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                                        touchAngle = (touchAngle + 90f + 360f) % 360f

                                        var currentAngle = 0f
                                        var found: CategorySlice? = null
                                        for (slice in displaySlices) {
                                            val sweep = (slice.percentage.toFloat() / 100f) * 360f
                                            if (touchAngle >= currentAngle && touchAngle <= currentAngle + sweep) {
                                                found = slice
                                                break
                                            }
                                            currentAngle += sweep
                                        }
                                        // Tapping an already-selected slice clears the selection.
                                        selectedSlice = if (selectedSlice == found) null else found
                                    } else {
                                        selectedSlice = null
                                    }
                                }
                            }
                    ) {
                        val strokeWidth = size.width * strokeRatio
                        val maxStroke = size.width * maxStrokeRatio
                        val chartRadius = (size.width - maxStroke) / 2f
                        val topLeft = Offset(
                            x = size.width / 2f - chartRadius,
                            y = size.height / 2f - chartRadius
                        )
                        val arcSize = Size(chartRadius * 2f, chartRadius * 2f)

                        // Start drawing from 12 o'clock (-90 degrees) and step clockwise around 360 degrees.
                        var startAngle = -90f
                        val hasMultipleSlices = displaySlices.size > 1
                        val gapAngle = if (hasMultipleSlices) 2.2f else 0f
                        val capStyle = if (hasMultipleSlices) StrokeCap.Butt else StrokeCap.Round

                        for (slice in displaySlices) {
                            val totalSweep = (slice.percentage.toFloat() / 100f) * 360f
                            val actualSweep = maxOf(0.8f, totalSweep - gapAngle)
                            val segmentStart = startAngle + (gapAngle / 2f)

                            // Dim unselected slices and thicken the active slice by 12% when one is selected.
                            val isHighlighted = selectedSlice == null || selectedSlice == slice
                            val sliceColor = if (isHighlighted) slice.color else slice.color.copy(alpha = 0.35f)
                            val actualStroke = if (selectedSlice == slice) strokeWidth * 1.12f else strokeWidth

                            // `useCenter = false` + `Stroke` draws a hollow ring arc instead of a solid pie wedge.
                            drawArc(
                                color = sliceColor,
                                startAngle = segmentStart,
                                sweepAngle = actualSweep,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = Stroke(width = actualStroke, cap = capStyle)
                            )

                            startAngle += totalSweep
                        }
                    }

                    // Center Content strictly bounded inside inner donut hole
                    val currentDisplaySlice = selectedSlice
                    val displayAmountText = remember(currentDisplaySlice, totalAmount, currencyFormat) {
                        currencyFormat.format(currentDisplaySlice?.amount ?: totalAmount)
                    }
                    val amountFontSize = when {
                        displayAmountText.length <= 7 -> 16.sp
                        displayAmountText.length <= 10 -> 14.sp
                        else -> 12.sp
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .widthIn(max = safeCenterWidth)
                            .padding(horizontal = 4.dp)
                    ) {
                        if (currentDisplaySlice != null) {
                            Text(
                                text = currentDisplaySlice.category,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 11.sp
                                ),
                                color = currentDisplaySlice.color,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = displayAmountText,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = amountFontSize,
                                    fontFeatureSettings = "tnum"
                                ),
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = String.format(Locale.US, "%.1f%%", currentDisplaySlice.percentage),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                maxLines = 1
                            )
                        } else {
                            Text(
                                text = "Total Spent",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                maxLines = 1
                            )
                            Text(
                                text = displayAmountText,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = amountFontSize,
                                    fontFeatureSettings = "tnum"
                                ),
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${displaySlices.size} categories",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = MaterialTheme.colorScheme.outline,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            val activeSlice = selectedSlice
            if (activeSlice != null && activeSlice.category != "Other" && onViewCategoryTransactions != null) {
                TextButton(
                    onClick = { onViewCategoryTransactions(activeSlice.category) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "View ${activeSlice.category} Transactions ›",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Category Legend List with non-colliding weights and tabular numerals
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                displaySlices.forEach { slice ->
                    val isSelected = selectedSlice == slice
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedSlice = if (isSelected) null else slice }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                    ) {
                                        Surface(
                                            color = slice.color,
                                            modifier = Modifier.fillMaxSize()
                                        ) {}
                                    }
                                    Text(
                                        text = slice.category,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Text(
                                        text = "(${slice.transactionCount})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.outline,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = currencyFormat.format(slice.amount),
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    Text(
                                        text = String.format(Locale.US, "%.1f%%", slice.percentage),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFeatureSettings = "tnum"
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.End,
                                        modifier = Modifier.widthIn(min = 42.dp),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(4.dp))

                            // Colored percentage fill bar
                            LinearProgressIndicator(
                                progress = { (slice.percentage / 100.0).toFloat().coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp)),
                                color = slice.color,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            )
                        }
                    }
                }
            }
        }
    }
}
