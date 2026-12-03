package com.example.financehome.ui.cashflow

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.data.model.ShiftStatus
import com.example.financehome.data.model.TimePunchEntity
import com.example.financehome.domain.CycleFilterMode
import com.example.financehome.domain.CycleFinancialSummary
import com.example.financehome.domain.ObligationType
import com.example.financehome.domain.PayFrequency
import com.example.financehome.domain.PayPeriodTravelCompensation
import com.example.financehome.domain.PaycheckBreakdown
import com.example.financehome.domain.PaycheckCalculator
import com.example.financehome.domain.PaycheckConfig
import com.example.financehome.domain.SafeToSpendAlertLevel
import com.example.financehome.domain.SafeToSpendStatus
import com.example.financehome.domain.SpendingAlertConfig
import com.example.financehome.domain.UpcomingObligationItem
import com.example.financehome.domain.WageConfig
import com.example.financehome.domain.WageEstimate
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import com.example.financehome.ui.theme.ColorWarning
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Unified Paycheck & Cycle Hero Card merging summary metrics, segmented paycheck allocation
 * progress bar, and progressive-disclosure pill triggers into [SafeToSpendBreakdownSheet].
 */
@Composable
fun CashFlowHeroCard(
    breakdown: PaycheckBreakdown,
    config: PaycheckConfig,
    wageEstimate: WageEstimate,
    safeToSpendStatus: SafeToSpendStatus,
    cycleSummary: CycleFinancialSummary,
    spendingAlertConfig: SpendingAlertConfig,
    travelExtraIncluded: Double = 0.0,
    currencyFormat: NumberFormat,
    onEditPaycheck: () -> Unit,
    onOpenBreakdown: () -> Unit,
    onResetCycleFilter: () -> Unit = {},
    onEditCustomRange: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val dtf = remember { DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US) }
    val nextPayDateStr = remember(breakdown.currentPayDate, dtf) { breakdown.currentPayDate.format(dtf) }

    val safeColor = when (safeToSpendStatus.alertLevel) {
        SafeToSpendAlertLevel.DEFICIT_STOP -> MaterialTheme.colorScheme.error
        SafeToSpendAlertLevel.LOW_WARNING -> ColorWarning
        SafeToSpendAlertLevel.HEALTHY -> ColorIncome
    }
    val statusBadge = when (safeToSpendStatus.alertLevel) {
        SafeToSpendAlertLevel.DEFICIT_STOP -> "DEFICIT"
        SafeToSpendAlertLevel.LOW_WARNING -> "LOW"
        SafeToSpendAlertLevel.HEALTHY -> "HEALTHY"
    }

    val unpaidCount = remember(breakdown.obligationsDueInPeriod) {
        breakdown.obligationsDueInPeriod.count { !it.isPaid }
    }
    val bufferTarget = maxOf(breakdown.recommendedBuffer, spendingAlertConfig.lowCushionThreshold)
    val cycleSpent = cycleSummary.discretionarySpent

    // Segmented paycheck split values
    val billsSegment = maxOf(0.0, breakdown.perPaycheckReserve)
    val bufferSegment = maxOf(0.0, spendingAlertConfig.lowCushionThreshold)
    val spentSegment = maxOf(0.0, cycleSpent)
    val remainingSegment = maxOf(0.0, safeToSpendStatus.remainingSafeToSpend)
    val totalAlloc = (billsSegment + bufferSegment + spentSegment + remainingSegment).coerceAtLeast(1.0)

    val billsFraction = (billsSegment / totalAlloc).toFloat().coerceIn(0f, 1f)
    val bufferFraction = (bufferSegment / totalAlloc).toFloat().coerceIn(0f, 1f)
    val spentFraction = (spentSegment / totalAlloc).toFloat().coerceIn(0f, 1f)
    val remainingFraction = (remainingSegment / totalAlloc).toFloat().coerceIn(0f, 1f)

    val billsColor = MaterialTheme.colorScheme.primary
    val bufferColor = MaterialTheme.colorScheme.tertiary
    val spentColor = if (safeToSpendStatus.alertLevel == SafeToSpendAlertLevel.DEFICIT_STOP) ColorExpense else ColorWarning
    val remainingColor = ColorIncome

    Card(
        onClick = onOpenBreakdown,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top Meta Row: Payday countdown + Deposit pill + Edit trigger
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Event,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Column {
                        Text(
                            text = "Payday $nextPayDateStr • ${if (breakdown.daysUntilPay == 0L) "TODAY" else "${breakdown.daysUntilPay}d"}",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Deposit: ${currencyFormat.format(breakdown.currentTakeHomePay)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                            if (wageEstimate.overtimeHours > 0.0) {
                                Text(
                                    text = "• OT",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = ColorIncome
                                )
                            }
                            if (travelExtraIncluded > 0.0) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.FlightTakeoff,
                                        contentDescription = null,
                                        tint = ColorIncome,
                                        modifier = Modifier.size(11.dp)
                                    )
                                    Text(
                                        text = "+${currencyFormat.format(travelExtraIncluded)}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = ColorIncome
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(shape = RoundedCornerShape(8.dp), color = safeColor) {
                        Text(
                            text = statusBadge,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp),
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                    IconButton(
                        onClick = onEditPaycheck,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Edit Pay Schedule",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            if (cycleSummary.mode != CycleFilterMode.PAY_PERIOD) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    if (cycleSummary.mode == CycleFilterMode.CUSTOM_RANGE) {
                                        onEditCustomRange()
                                    }
                                }
                        ) {
                            Icon(
                                imageVector = Icons.Default.FilterList,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "${cycleSummary.mode.label}: ${cycleSummary.windowLabel}",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = onResetCycleFilter,
                            modifier = Modifier.size(22.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Reset filter to Pay Period",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }

            // Focal Metric: Safe to Spend
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = "Safe to Spend",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                        )
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = "Open Safe-to-Spend breakdown",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Text(
                        text = currencyFormat.format(safeToSpendStatus.remainingSafeToSpend),
                        style = MaterialTheme.typography.headlineLarge.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = safeColor
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    if (safeToSpendStatus.daysRemainingInCycle > 0 && safeToSpendStatus.remainingSafeToSpend > 0.0) {
                        Text(
                            text = "${currencyFormat.format(safeToSpendStatus.dailyPace)}/day",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = cycleSummary.windowLabel.ifBlank { config.frequency.displayName },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            // Segmented Horizontal Paycheck Split Bar (Bills | Buffer | Spent | Remaining)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)),
                    horizontalArrangement = Arrangement.spacedBy(1.5.dp)
                ) {
                    if (billsFraction > 0.01f) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .weight(billsFraction)
                                .background(billsColor)
                        )
                    }
                    if (bufferFraction > 0.01f) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .weight(bufferFraction)
                                .background(bufferColor)
                        )
                    }
                    if (spentFraction > 0.01f) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .weight(spentFraction)
                                .background(spentColor)
                        )
                    }
                    if (remainingFraction > 0.01f) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .weight(remainingFraction)
                                .background(remainingColor)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    HeroSegmentLegend("Bills", billsColor)
                    HeroSegmentLegend("Buffer", bufferColor)
                    HeroSegmentLegend("Spent", spentColor)
                    HeroSegmentLegend("Remaining", remainingColor)
                }
            }

            // Compact 3-Column Row of Tappable Metric Pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HeroMetricPill(
                    label = "Bills Remaining",
                    value = currencyFormat.format(breakdown.unpaidWindowObligationsTotal),
                    subLabel = if (unpaidCount == 0) "All paid ✓" else "$unpaidCount due",
                    valueColor = if (breakdown.unpaidWindowObligationsTotal > 0.0) billsColor else ColorIncome,
                    onClick = onOpenBreakdown,
                    modifier = Modifier.weight(1f)
                )
                HeroMetricPill(
                    label = "Buffer Target",
                    value = currencyFormat.format(bufferTarget),
                    subLabel = "Safety floor",
                    valueColor = bufferColor,
                    onClick = onOpenBreakdown,
                    modifier = Modifier.weight(1f)
                )
                HeroMetricPill(
                    label = "Cycle Spent",
                    value = currencyFormat.format(cycleSpent),
                    subLabel = if (cycleSummary.reimbursableTotal > 0.0) "+${currencyFormat.format(cycleSummary.reimbursableTotal)} work" else "${cycleSummary.discretionaryTransactions.size} tx",
                    valueColor = spentColor,
                    onClick = onOpenBreakdown,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun HeroSegmentLegend(label: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
        )
    }
}

@Composable
private fun HeroMetricPill(
    label: String,
    value: String,
    subLabel: String,
    valueColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.84f),
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontFeatureSettings = "tnum"
                ),
                color = valueColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = MaterialTheme.colorScheme.outline,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Concise list of scheduled bills and debt minimums for the active pay cycle,
 * rendered beneath [CashFlowCalendarCard] with a direct shortcut to Bills & Debt management.
 */
@Composable
fun CashFlowCycleObligationsCard(
    breakdown: PaycheckBreakdown,
    currencyFormat: NumberFormat,
    onToggleObligationPaid: (UpcomingObligationItem) -> Unit,
    onManageAllObligations: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val dtf = remember { DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US) }
    val obligations = breakdown.obligationsDueInPeriod
    val unpaidCount = obligations.count { !it.isPaid }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = if (unpaidCount == 0) ColorIncome else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            text = "Due This Pay Cycle (${obligations.size})",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = if (unpaidCount == 0) "All paid ✓" else "${currencyFormat.format(breakdown.unpaidWindowObligationsTotal)} remaining ($unpaidCount left)",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (unpaidCount == 0) ColorIncome else ColorExpense
                        )
                    }
                }
                if (onManageAllObligations != null) {
                    TextButton(
                        onClick = onManageAllObligations,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("Manage All →", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold))
                    }
                }
            }

            if (obligations.isEmpty()) {
                Text(
                    text = "No bills or debt minimums scheduled during this pay cycle.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    obligations.forEach { item ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onToggleObligationPaid(item) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Checkbox(
                                        checked = item.isPaid,
                                        onCheckedChange = { onToggleObligationPaid(item) },
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Column {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = item.name,
                                                style = MaterialTheme.typography.bodyMedium.copy(
                                                    fontWeight = FontWeight.Medium,
                                                    textDecoration = if (item.isPaid) TextDecoration.LineThrough else null
                                                ),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(4.dp),
                                                color = if (item.type == ObligationType.BILL) {
                                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                                                } else {
                                                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                                                }
                                            ) {
                                                Text(
                                                    text = if (item.type == ObligationType.BILL) "BILL" else "DEBT",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 9.sp),
                                                    color = if (item.type == ObligationType.BILL) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.secondary
                                                    },
                                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = "Due ${item.dueDate.format(dtf)} • ${item.subtitle}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Text(
                                    text = currencyFormat.format(item.amount),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = if (item.isPaid) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            if (breakdown.threePaycheckMonths.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CalendarMonth,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "3-Paycheck Months: ${breakdown.threePaycheckMonths.joinToString(", ")}",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }
        }
    }
}

/**
 * Compact inline strip providing 1-tap 4-state Time Clock punching and opening the full
 * Paycheck, Hours & Travel Estimator modal sheet without nesting secondary tabs.
 */
@Composable
fun CashFlowQuickClockAndPayStrip(
    wageConfig: WageConfig,
    wageEstimate: WageEstimate,
    paycheckConfig: PaycheckConfig,
    travelCompensation: PayPeriodTravelCompensation,
    activeShift: TimePunchEntity?,
    recentPunches: List<TimePunchEntity>,
    todayWorkedHours: Double,
    currencyFormat: NumberFormat,
    onPunchShift: () -> Unit,
    onOpenFullEstimator: () -> Unit,
    modifier: Modifier = Modifier
) {
    val status = ShiftStatus.fromString(activeShift?.status)
    val latestShift = recentPunches.firstOrNull()
    val timeFmt = remember { DateTimeFormatter.ofPattern("h:mm a", Locale.US) }
    fun fmtTs(millis: Long?): String = millis?.let {
        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalTime().format(timeFmt)
    } ?: "--"

    val (buttonLabel, buttonColor, badgeColor) = when (status) {
        ShiftStatus.CLOCKED_OUT -> Triple("Punch In", ColorIncome, MaterialTheme.colorScheme.outline)
        ShiftStatus.WORKING -> Triple("Start Lunch", ColorWarning, ColorIncome)
        ShiftStatus.ON_LUNCH -> Triple("End Lunch", ColorIncome, ColorWarning)
        ShiftStatus.POST_LUNCH -> Triple("Clock Out", ColorExpense, ColorIncome)
    }

    val punchSummary = when (status) {
        ShiftStatus.CLOCKED_OUT -> latestShift?.clockOutTime?.let { "Last out ${fmtTs(it)}" } ?: "Ready to clock in"
        ShiftStatus.WORKING -> "In ${fmtTs(activeShift?.clockInTime)}"
        ShiftStatus.ON_LUNCH -> "Lunch ${fmtTs(activeShift?.lunchOutTime)}"
        ShiftStatus.POST_LUNCH -> "Back ${fmtTs(activeShift?.lunchInTime)}"
    }

    val workPeriod = remember(paycheckConfig) {
        PaycheckCalculator.getActiveWorkPeriod(paycheckConfig)
    }
    val activeWeekNumber = remember(workPeriod) {
        workPeriod.weekNumberFor(LocalDate.now())
    }
    val hoursSummary = if (paycheckConfig.frequency == PayFrequency.WEEKLY) {
        String.format(Locale.US, "W1 %.1fh", wageConfig.week1Hours)
    } else {
        val wkTag = activeWeekNumber?.let { " (Wk $it)" } ?: ""
        String.format(Locale.US, "W1 %.1fh • W2 %.1fh%s", wageConfig.week1Hours, wageConfig.week2Hours, wkTag)
    }

    val combinedPayout = wageEstimate.effectiveTakeHomePay + travelCompensation.totalExtraIncome

    Surface(
        onClick = onOpenFullEstimator,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AccessTime,
                        contentDescription = null,
                        tint = buttonColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = punchSummary,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = badgeColor.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = status.displayLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 9.sp),
                            color = badgeColor,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = buildString {
                            append(String.format(Locale.US, "Today %.2fh • ", todayWorkedHours))
                            append(hoursSummary)
                            append(" • ${currencyFormat.format(combinedPayout)}")
                            if (wageEstimate.holidayHours > 0.0) {
                                append(" +Hol")
                            }
                            if (travelCompensation.totalExtraIncome > 0.0) {
                                append(" +Travel")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = "Open Hours & Travel Estimator",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }

            Button(
                onClick = onPunchShift,
                colors = ButtonDefaults.buttonColors(containerColor = buttonColor),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.height(34.dp)
            ) {
                Text(
                    text = buttonLabel,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                )
            }
        }
    }
}
