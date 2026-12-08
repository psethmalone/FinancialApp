package com.example.financehome.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.Debt
import com.example.financehome.domain.MonthlyEventItem
import com.example.financehome.domain.OutlookStatusLevel
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import com.example.financehome.ui.theme.ColorWarning
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun UnifiedMonthlyHeroCard(
    outlook: DashboardMonthlyOutlook,
    currencyFormat: NumberFormat,
    onPreviousMonth: () -> Unit = {},
    onNextMonth: () -> Unit = {},
    onToggleBillPaid: (Bill, LocalDate) -> Unit,
    onToggleDebtPaid: (Debt, LocalDate) -> Unit = { _, _ -> },
    onNavigateToCashFlow: () -> Unit,
    onReconcileCashBalance: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showScheduleSheet by remember { mutableStateOf(false) }

    val statusBadgeColor: Color
    val statusTextColor: Color
    val statusIcon: ImageVector
    when (outlook.statusLevel) {
        OutlookStatusLevel.ON_TRACK -> {
            statusBadgeColor = ColorIncome.copy(alpha = 0.15f)
            statusTextColor = ColorIncome
            statusIcon = Icons.Default.CheckCircle
        }
        OutlookStatusLevel.TIGHT -> {
            statusBadgeColor = ColorWarning.copy(alpha = 0.18f)
            statusTextColor = ColorWarning
            statusIcon = Icons.Default.Info
        }
        OutlookStatusLevel.SHORTFALL -> {
            statusBadgeColor = ColorExpense.copy(alpha = 0.18f)
            statusTextColor = ColorExpense
            statusIcon = Icons.Default.Warning
        }
    }

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp)
        ) {
            val monthFormatter = remember { DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US) }
            // Tier A: Top Header with Month Switcher
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconButton(
                        onClick = onPreviousMonth,
                        enabled = outlook.monthOffset > 0,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ChevronLeft,
                            contentDescription = "Previous Month",
                            tint = if (outlook.monthOffset > 0) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Text(
                        text = outlook.selectedYearMonth.format(monthFormatter),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    IconButton(
                        onClick = onNextMonth,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = "Next Month",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Surface(
                    color = statusBadgeColor,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = statusIcon,
                            contentDescription = null,
                            tint = statusTextColor,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = outlook.statusLevel.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = statusTextColor
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = if (outlook.monthOffset == 0) {
                    "Projected End-of-Month Buffer"
                } else {
                    "Projected End Buffer (${outlook.selectedYearMonth.format(monthFormatter)})"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                text = currencyFormat.format(outlook.projectedEndOfMonthBalance),
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontFeatureSettings = "tnum",
                    color = if (outlook.projectedEndOfMonthBalance >= 0) MaterialTheme.colorScheme.onSurface else ColorExpense
                )
            )

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.clickable {
                    if (outlook.monthOffset == 0) onReconcileCashBalance() else onNavigateToCashFlow()
                }
            ) {
                Icon(
                    imageVector = Icons.Default.AccountBalanceWallet,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
                val bufferLabel = if (outlook.monthOffset == 0) "Current Available Balance" else "Rollover from Prior Month"
                Text(
                    text = "$bufferLabel: ${currencyFormat.format(outlook.currentAvailableBalance)}",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (outlook.monthOffset == 0) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Edit balance",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp)
                    )
                } else {
                    Text(
                        text = "→",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Tier B: Runway Bar + 3-Column Summary
            MonthlyRunwayBar(
                currentAvailableBalance = outlook.currentAvailableBalance,
                remainingBills = outlook.remainingBills,
                currencyFormat = currencyFormat
            )

            Spacer(modifier = Modifier.height(14.dp))

            MonthlySummaryMetricsRow(
                outlook = outlook,
                currencyFormat = currencyFormat
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Tier C: Immediate Next Event + Progressive Disclosure Sheet Trigger
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Spacer(modifier = Modifier.height(10.dp))

            val nextEvent = outlook.immediateNextEvent
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = outlook.chronologicalEvents.isNotEmpty()) {
                        showScheduleSheet = true
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (nextEvent != null) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ChronologicalEventIcon(event = nextEvent, sizeDp = 28)

                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = nextEvent.title,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (nextEvent.isPaid) {
                                    PaidBadge(
                                        onClick = {
                                            if (nextEvent.originalBill != null) {
                                                onToggleBillPaid(nextEvent.originalBill, nextEvent.date)
                                            } else if (nextEvent.originalDebt != null) {
                                                onToggleDebtPaid(nextEvent.originalDebt, nextEvent.date)
                                            }
                                        }
                                    )
                                }
                            }
                            Text(
                                text = "Due ${nextEvent.date.format(DateTimeFormatter.ofPattern("MMM d"))} • ${currencyFormat.format(nextEvent.amount)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (nextEvent.originalBill != null && !nextEvent.isPaid) {
                            FilledTonalButton(
                                onClick = { onToggleBillPaid(nextEvent.originalBill, nextEvent.date) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Text("Mark Paid", style = MaterialTheme.typography.labelSmall)
                            }
                        } else if (nextEvent.originalDebt != null && !nextEvent.isPaid) {
                            FilledTonalButton(
                                onClick = { onToggleDebtPaid(nextEvent.originalDebt, nextEvent.date) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Text("Mark Paid", style = MaterialTheme.typography.labelSmall)
                            }
                        }

                        if (outlook.chronologicalEvents.isNotEmpty()) {
                            IconButton(
                                onClick = { showScheduleSheet = true },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CalendarMonth,
                                    contentDescription = "View Monthly Schedule",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("🎉", fontSize = 16.sp)
                        Text(
                            text = "All obligations caught up!",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            if (outlook.chronologicalEvents.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                TextButton(
                    onClick = { showScheduleSheet = true },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text(
                        text = "View Schedule (${outlook.chronologicalEvents.size} events) ›",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
            }
        }
    }

    if (showScheduleSheet) {
        MonthlyScheduleSheet(
            outlook = outlook,
            currencyFormat = currencyFormat,
            onToggleBillPaid = onToggleBillPaid,
            onToggleDebtPaid = onToggleDebtPaid,
            onDismiss = { showScheduleSheet = false }
        )
    }
}

@Composable
private fun MonthlyRunwayBar(
    currentAvailableBalance: Double,
    remainingBills: Double,
    currencyFormat: NumberFormat
) {
    val bufferAmount = currentAvailableBalance.coerceAtLeast(0.0)
    val billsAmount = remainingBills.coerceAtLeast(0.0)
    val totalRunway = bufferAmount + billsAmount

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (totalRunway <= 0.0) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            )
        } else {
            val bufferWeight = when {
                bufferAmount <= 0.0 -> 0f
                billsAmount <= 0.0 -> 1f
                else -> (bufferAmount / totalRunway).toFloat().coerceIn(0.05f, 0.95f)
            }
            val billsWeight = 1f - bufferWeight

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp))
            ) {
                if (bufferWeight > 0f) {
                    Box(
                        modifier = Modifier
                            .weight(bufferWeight)
                            .fillMaxHeight()
                            .background(ColorIncome)
                    )
                }
                if (bufferWeight > 0f && billsWeight > 0f) {
                    Spacer(modifier = Modifier.width(2.dp))
                }
                if (billsWeight > 0f) {
                    Box(
                        modifier = Modifier
                            .weight(billsWeight)
                            .fillMaxHeight()
                            .background(
                                if (bufferAmount >= billsAmount) MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                else ColorExpense
                            )
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(ColorIncome)
                )
                Text(
                    text = "Buffer: ${currencyFormat.format(currentAvailableBalance)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            if (bufferAmount >= billsAmount) MaterialTheme.colorScheme.outline
                            else ColorExpense
                        )
                )
                Text(
                    text = "Unpaid Obligations: ${currencyFormat.format(remainingBills)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun MonthlySummaryMetricsRow(
    outlook: DashboardMonthlyOutlook,
    currencyFormat: NumberFormat
) {
    val expectedInflows = outlook.expectedInflows
    val remainingBills = outlook.remainingBills
    val totalObligations = outlook.totalObligations
    val totalUnpaidInMonth = (outlook.unpaidMonthlyBills + outlook.unpaidMonthlyDebts).coerceAtMost(totalObligations)
    val settledObligations = (totalObligations - totalUnpaidInMonth).coerceAtLeast(0.0)
    val settlementProgress = if (totalObligations > 0.0) {
        (settledObligations / totalObligations).toFloat().coerceIn(0f, 1f)
    } else 1f
    val monthlyCashNet = outlook.estimatedMonthlyIncome - totalObligations

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp, horizontal = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Monthly Financial Outlook",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary
                )
                if (outlook.estimatedMonthlyIncome > 0.0 || totalObligations > 0.0) {
                    val isCashNetPositive = monthlyCashNet >= 0.0
                    Surface(
                        color = if (isCashNetPositive) ColorIncome.copy(alpha = 0.14f) else ColorExpense.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "${if (isCashNetPositive) "Surplus" else "Deficit"}: ${if (isCashNetPositive) "+" else ""}${currencyFormat.format(monthlyCashNet)}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = if (isCashNetPositive) ColorIncome else ColorExpense,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            maxLines = 1
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (outlook.monthOffset == 0) "Remaining Inflows" else "Est. Income",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "+${currencyFormat.format(expectedInflows)}",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = ColorIncome,
                        maxLines = 1
                    )
                    if (outlook.payDaysCount > 0) {
                        Text(
                            text = "${currencyFormat.format(outlook.estimatedMonthlyIncome)} (${outlook.payDaysCount}x/mo)",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                VerticalDivider(
                    modifier = Modifier
                        .height(34.dp)
                        .padding(vertical = 2.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                )

                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Unpaid Due",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "-${currencyFormat.format(remainingBills)}",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = if (remainingBills > 0) ColorExpense else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                    if (outlook.totalObligations > 0.0) {
                        Text(
                            text = "Bills ${currencyFormat.format(outlook.totalMonthlyBills)} • Debt ${currencyFormat.format(outlook.totalMonthlyDebts)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                VerticalDivider(
                    modifier = Modifier
                        .height(34.dp)
                        .padding(vertical = 2.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                )

                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Cycle Net",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    val projectedNet = expectedInflows - remainingBills
                    val isNetPositive = projectedNet >= 0
                    Text(
                        text = "${if (isNetPositive) "+" else ""}${currencyFormat.format(projectedNet)}",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = if (isNetPositive) ColorIncome else ColorExpense,
                        maxLines = 1
                    )
                    Text(
                        text = "Full mo ${currencyFormat.format(outlook.totalObligations)} out",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (totalObligations > 0.0) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Obligations Settlement",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val pctSettled = (settlementProgress * 100f).toInt()
                        Text(
                            text = "${currencyFormat.format(settledObligations)} of ${currencyFormat.format(totalObligations)} ($pctSettled%)",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = if (settlementProgress >= 1f) ColorIncome else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    LinearProgressIndicator(
                        progress = { settlementProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = if (settlementProgress >= 1f) ColorIncome else MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * Progressive-disclosure modal bottom sheet displaying every remaining paycheck, bill, and debt payment
 * for the selected month without bloating the home overview card.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthlyScheduleSheet(
    outlook: DashboardMonthlyOutlook,
    currencyFormat: NumberFormat,
    onToggleBillPaid: (Bill, LocalDate) -> Unit,
    onToggleDebtPaid: (Debt, LocalDate) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val monthFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)

    val upcomingEvents = remember(outlook.chronologicalEvents) {
        outlook.chronologicalEvents.filter { !it.isPaid }
    }
    val settledEvents = remember(outlook.chronologicalEvents) {
        outlook.chronologicalEvents.filter { it.isPaid }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "${outlook.selectedYearMonth.format(monthFormatter)} Schedule",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "${upcomingEvents.size} upcoming • ${settledEvents.size} settled",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text("Close")
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (upcomingEvents.isNotEmpty()) {
                    item(key = "header_upcoming") {
                        Text(
                            text = "Upcoming (${upcomingEvents.size})",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    items(upcomingEvents) { event ->
                        ScheduleEventRow(
                            event = event,
                            currencyFormat = currencyFormat,
                            onToggleBillPaid = onToggleBillPaid,
                            onToggleDebtPaid = onToggleDebtPaid
                        )
                    }
                }
                if (settledEvents.isNotEmpty()) {
                    item(key = "header_settled") {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Settled (${settledEvents.size})",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    items(settledEvents) { event ->
                        ScheduleEventRow(
                            event = event,
                            currencyFormat = currencyFormat,
                            onToggleBillPaid = onToggleBillPaid,
                            onToggleDebtPaid = onToggleDebtPaid
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduleEventRow(
    event: MonthlyEventItem,
    currencyFormat: NumberFormat,
    onToggleBillPaid: (Bill, LocalDate) -> Unit,
    onToggleDebtPaid: (Debt, LocalDate) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ChronologicalEventIcon(event = event, sizeDp = 32)
                Column {
                    Text(
                        text = event.title,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${event.date.format(DateTimeFormatter.ofPattern("EEE, MMM d"))} • ${currencyFormat.format(event.amount)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            when {
                event.originalBill != null -> {
                    if (event.isPaid) {
                        PaidBadge(
                            onClick = { onToggleBillPaid(event.originalBill, event.date) },
                            horizontalPadDp = 8,
                            verticalPadDp = 4
                        )
                    } else {
                        OutlinedButton(
                            onClick = { onToggleBillPaid(event.originalBill, event.date) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Text("Mark Paid", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                event.originalDebt != null -> {
                    if (event.isPaid) {
                        PaidBadge(
                            onClick = { onToggleDebtPaid(event.originalDebt, event.date) },
                            horizontalPadDp = 8,
                            verticalPadDp = 4
                        )
                    } else {
                        OutlinedButton(
                            onClick = { onToggleDebtPaid(event.originalDebt, event.date) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Text("Pay", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                event.isIncome -> {
                    Surface(
                        color = ColorIncome.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "INFLOW",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = ColorIncome,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChronologicalEventIcon(event: MonthlyEventItem, sizeDp: Int) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(
                when {
                    event.isIncome -> ColorIncome.copy(alpha = 0.15f)
                    event.originalDebt != null -> ColorExpense.copy(alpha = 0.15f)
                    else -> MaterialTheme.colorScheme.primaryContainer
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = when {
                event.isIncome -> Icons.Default.ArrowUpward
                event.originalDebt != null -> Icons.Default.CreditCard
                else -> Icons.Default.Receipt
            },
            contentDescription = null,
            tint = when {
                event.isIncome -> ColorIncome
                event.originalDebt != null -> ColorExpense
                else -> MaterialTheme.colorScheme.primary
            },
            modifier = Modifier.size((sizeDp * 0.54f).dp)
        )
    }
}

@Composable
private fun PaidBadge(
    onClick: () -> Unit,
    horizontalPadDp: Int = 4,
    verticalPadDp: Int = 1
) {
    Surface(
        color = ColorIncome.copy(alpha = 0.15f),
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = "PAID",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = ColorIncome,
            modifier = Modifier.padding(horizontal = horizontalPadDp.dp, vertical = verticalPadDp.dp)
        )
    }
}
