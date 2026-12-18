/**
 * WHAT THIS FILE IS:
 * This is the main "Hero Card" at the top of the Home Dashboard (`UnifiedMonthlyHeroCard`),
 * plus its slide-up details popup (`MonthlyScheduleSheet`). Together they answer:
 * "How much money will I have left at the end of this month (or future months), what income
 * is coming in, and what bills or debts are due next?"
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Receives a pre-computed `DashboardMonthlyOutlook` snapshot from `DashboardViewModel`
 *   (via `DashboardScreen`).
 * - Sends user taps back up through callbacks: `<` / `>` month arrows (`onPreviousMonth` /
 *   `onNextMonth`), tapping the checking balance (`onReconcileCashBalance`), or tapping "Pay"
 *   (`onToggleBillPaid` / `onToggleDebtPaid`).
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to edit: Display labels (like `"Projected End Buffer"` or `"Est. Income"`), rounded
 *   corner sizes (`dp`), padding, and badge colors (`ColorIncome`, `ColorWarning`, `ColorExpense`).
 * - Leave alone: The callback parameter signatures and math safety guards (`coerceIn`, `coerceAtLeast`).
 */
package com.example.financehome.ui.dashboard

import androidx.compose.foundation.BorderStroke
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
import com.example.financehome.domain.SafeToSpendAlertLevel
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import com.example.financehome.ui.theme.ColorWarning
import com.example.financehome.ui.theme.financeColors
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The primary full-width Hero Card on Home showing:
 * 1. Month switcher (`< Month Year >`) and status badge (On Track / Tight / Shortfall).
 * 2. Projected End-of-Month Buffer + tappable checking balance (or prior-month rollover).
 * 3. `MonthlySummaryMetricsRow` (Est. Income, Obligations, Monthly Net, and settlement progress bar).
 * 4. The immediate next upcoming bill, debt, or paycheck with a quick "Pay" button and a
 *    "Schedule ›" trigger that opens `MonthlyScheduleSheet`.
 */
@Composable
fun UnifiedMonthlyHeroCard(
    outlook: DashboardMonthlyOutlook,
    currencyFormat: NumberFormat,
    onPreviousMonth: () -> Unit = {},
    onNextMonth: () -> Unit = {},
    onResetToCurrentMonth: () -> Unit = {},
    onToggleBillPaid: (Bill, LocalDate) -> Unit,
    onToggleDebtPaid: (Debt, LocalDate) -> Unit = { _, _ -> },
    onNavigateToCashFlow: () -> Unit,
    onReconcileCashBalance: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    // `remember { mutableStateOf(false) }` keeps track of whether the slide-up Monthly Schedule
    // bottom sheet is currently open (`true`) or closed (`false`).
    var showScheduleSheet by remember { mutableStateOf(false) }

    val semColors = MaterialTheme.financeColors
    // Pick green, amber, or red colors and icon to match the month's outlook health.
    val statusBadgeColor: Color
    val statusTextColor: Color
    val statusIcon: ImageVector
    when (outlook.statusLevel) {
        OutlookStatusLevel.ON_TRACK -> {
            statusBadgeColor = semColors.income.copy(alpha = 0.15f)
            statusTextColor = semColors.income
            statusIcon = Icons.Default.CheckCircle
        }
        OutlookStatusLevel.TIGHT -> {
            statusBadgeColor = semColors.warning.copy(alpha = 0.18f)
            statusTextColor = semColors.warning
            statusIcon = Icons.Default.Info
        }
        OutlookStatusLevel.SHORTFALL -> {
            statusBadgeColor = semColors.expense.copy(alpha = 0.18f)
            statusTextColor = semColors.expense
            statusIcon = Icons.Default.Warning
        }
    }

    // `Card` draws a rounded container box around the whole Hero module.
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.52f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = modifier.fillMaxWidth()
    ) {
        // `Column` stacks the header, hero number, 3-column summary, and next-event footer top-to-bottom.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp)
        ) {
            val monthFormatter = remember { DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US) }
            // Tier A: Top Header with Month Switcher (`Row` places arrows + title left, badge right)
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
                        modifier = Modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp).size(40.dp)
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
                        modifier = Modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp).size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = "Next Month",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    // 1-tap "Today" jump pill whenever viewing a future month.
                    if (outlook.monthOffset > 0) {
                        Surface(
                            onClick = onResetToCurrentMonth,
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        ) {
                            Text(
                                text = "Today",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                // `Surface` creates the small pill-shaped status badge ("On Track", "Tight", "Shortfall").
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

            // Hero Metric: Buffer per Paycheck (primary headline), plus Balance & End-of-Month Buffer
            val compactHeroFmt = remember(currencyFormat) {
                NumberFormat.getCurrencyInstance(Locale.US).apply { maximumFractionDigits = 0 }
            }
            val primaryBufferValue = if (outlook.monthOffset == 0) {
                outlook.paycheckBufferRemaining
            } else {
                outlook.basePaycheckBuffer
            }
            val primaryBufferColor = when {
                outlook.monthOffset > 0 && outlook.basePaycheckBuffer >= 0.0 -> MaterialTheme.colorScheme.onSurface
                outlook.monthOffset > 0 -> ColorExpense
                outlook.safeToSpendAlertLevel == SafeToSpendAlertLevel.DEFICIT_STOP -> ColorExpense
                outlook.safeToSpendAlertLevel == SafeToSpendAlertLevel.LOW_WARNING -> ColorWarning
                else -> ColorIncome
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (outlook.monthOffset == 0) {
                        "Buffer per Paycheck"
                    } else {
                        "Est. Buffer / Paycheck • ${outlook.selectedYearMonth.format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.US))}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    text = currencyFormat.format(primaryBufferValue),
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontFeatureSettings = "tnum",
                        color = primaryBufferColor
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (outlook.monthOffset == 0) {
                    Text(
                        text = "Base ${compactHeroFmt.format(outlook.basePaycheckBuffer)}/check • ${outlook.daysUntilPay}d until payday",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Active Balance (Income - Obligations - Spending) left + End-of-Month Buffer pill right
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                if (outlook.monthOffset == 0) onReconcileCashBalance() else onNavigateToCashFlow()
                            }
                            .padding(vertical = 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AccountBalanceWallet,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        val bufferLabel = if (outlook.monthOffset == 0) "Balance" else "Prior Rollover"
                        Text(
                            text = "$bufferLabel: ${currencyFormat.format(outlook.currentAvailableBalance)}",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (outlook.monthOffset == 0) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Edit balance",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Surface(
                        color = if (outlook.projectedEndOfMonthBalance >= 0.0) {
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                        } else {
                            ColorExpense.copy(alpha = 0.14f)
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { showScheduleSheet = true }
                    ) {
                        Text(
                            text = "End Mo: ${compactHeroFmt.format(outlook.projectedEndOfMonthBalance)}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = if (outlook.projectedEndOfMonthBalance >= 0.0) ColorIncome else ColorExpense,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Clean 3-column Monthly Summary + single Settlement progress bar
            MonthlySummaryMetricsRow(
                outlook = outlook,
                currencyFormat = currencyFormat,
                onOpenBreakdown = { showScheduleSheet = true }
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Single Compact Footer Row: Immediate Next Event + Schedule trigger
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
            Spacer(modifier = Modifier.height(10.dp))

            val nextEvent = outlook.immediateNextEvent
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = outlook.chronologicalEvents.isNotEmpty()) {
                        showScheduleSheet = true
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (nextEvent != null) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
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
                            val nextDateLabel = nextEvent.date.format(DateTimeFormatter.ofPattern("MMM d", Locale.US))
                            Text(
                                text = "$nextDateLabel • ${currencyFormat.format(nextEvent.amount)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (nextEvent.originalBill != null && !nextEvent.isPaid) {
                            FilledTonalButton(
                                onClick = { onToggleBillPaid(nextEvent.originalBill, nextEvent.date) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Text("Pay", style = MaterialTheme.typography.labelSmall)
                            }
                        } else if (nextEvent.originalDebt != null && !nextEvent.isPaid) {
                            FilledTonalButton(
                                onClick = { onToggleDebtPaid(nextEvent.originalDebt, nextEvent.date) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Text("Pay", style = MaterialTheme.typography.labelSmall)
                            }
                        }

                        Text(
                            text = if (outlook.chronologicalEvents.isNotEmpty()) {
                                "Schedule (${outlook.chronologicalEvents.size}) ›"
                            } else {
                                "Details ›"
                            },
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = ColorIncome,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "All obligations caught up",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (outlook.chronologicalEvents.isNotEmpty()) {
                        Text(
                            text = "Schedule (${outlook.chronologicalEvents.size}) ›",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }

    // Slide-up bottom sheet opened when tapping Est. Income, travel extras, or the Schedule footer.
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

/**
 * Inside box of `UnifiedMonthlyHeroCard` showing three equal-width columns (`Est. Income`,
 * `Obligations`, `Monthly Net`), an optional travel/refunds highlight pill, and a progress bar
 * tracking what percentage of this month's bills & debt minimums are already paid.
 */
@Composable
private fun MonthlySummaryMetricsRow(
    outlook: DashboardMonthlyOutlook,
    currencyFormat: NumberFormat,
    onOpenBreakdown: () -> Unit
) {
    // Whole-dollar formatter (no cents) so the 3 columns fit comfortably on narrow phones.
    val compactFormat = remember(currencyFormat) {
        NumberFormat.getCurrencyInstance(Locale.US).apply { maximumFractionDigits = 0 }
    }
    // Calculate how much of the month's total obligations (bills + debts) has been settled so far.
    val totalObligations = outlook.totalObligations
    val totalUnpaidInMonth = (outlook.unpaidMonthlyBills + outlook.unpaidMonthlyDebts).coerceAtMost(totalObligations)
    val settledObligations = (totalObligations - totalUnpaidInMonth).coerceAtLeast(0.0)
    val settlementProgress = if (totalObligations > 0.0) {
        (settledObligations / totalObligations).toFloat().coerceIn(0f, 1f)
    } else 1f
    val travelExtraTotal = outlook.estimatedPerDiemIncome + outlook.estimatedTravelBonusIncome
    val refundsTotal = outlook.estimatedRefundsIncome

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 1. Est. Income (All pay cycles in month + travel per diem/bonus + refunds).
                // Tapping this column opens the full Income Breakdown sheet (`onOpenBreakdown`).
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenBreakdown)
                        .padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Est. Income",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "+${compactFormat.format(outlook.estimatedMonthlyIncome)}",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = ColorIncome,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val incomeSub = when {
                        outlook.monthOffset == 0 ->
                            "${compactFormat.format(outlook.expectedInflows)} left • +Bal"
                        outlook.payDaysCount > 0 ->
                            "${outlook.payDaysCount} ${if (outlook.payDaysCount == 1) "check" else "checks"} • 80h base"
                        else -> "This month"
                    }
                    Text(
                        text = incomeSub,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                VerticalDivider(
                    modifier = Modifier
                        .height(34.dp)
                        .padding(vertical = 2.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                )

                // 2. Obligations (Full month bills + debt minimums)
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Obligations",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "-${compactFormat.format(totalObligations)}",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = if (outlook.remainingBills > 0.01) ColorExpense else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (totalObligations > 0.0 && outlook.remainingBills <= 0.01) {
                            "All settled"
                        } else {
                            "${compactFormat.format(outlook.remainingBills)} unpaid"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = if (totalObligations > 0.0 && outlook.remainingBills <= 0.01) {
                            ColorIncome
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                VerticalDivider(
                    modifier = Modifier
                        .height(34.dp)
                        .padding(vertical = 2.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                )

                // 3. End-of-Month Buffer (Remaining Income + Active Balance - Unpaid Obligations)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenBreakdown)
                        .padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "End Buffer",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    val endBufferPositive = outlook.projectedEndOfMonthBalance >= 0.0
                    Text(
                        text = compactFormat.format(outlook.projectedEndOfMonthBalance),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = if (endBufferPositive) ColorIncome else ColorExpense,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = outlook.statusLevel.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Optional highlight banner when the month includes travel per diem, bonuses, or refunds.
            if (travelExtraTotal > 0.01 || refundsTotal > 0.01) {
                val parts = buildList {
                    if (outlook.estimatedPerDiemIncome > 0.01) {
                        add("${compactFormat.format(outlook.estimatedPerDiemIncome)} per diem")
                    }
                    if (outlook.estimatedTravelBonusIncome > 0.01) {
                        add("${compactFormat.format(outlook.estimatedTravelBonusIncome)} bonus")
                    }
                    if (refundsTotal > 0.01) {
                        add("${compactFormat.format(refundsTotal)} refunds")
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(ColorIncome.copy(alpha = 0.09f))
                        .clickable(onClick = onOpenBreakdown)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Inc. ${parts.joinToString(" • ")}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Medium,
                            fontFeatureSettings = "tnum"
                        ),
                        color = ColorIncome,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "Details ›",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // Settlement progress bar showing how much of this month's bills & debt minimums are paid.
            if (totalObligations > 0.0) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Bills & Debt Settled",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val pctSettled = (settlementProgress * 100f).toInt()
                        Text(
                            text = "${compactFormat.format(settledObligations)} / ${compactFormat.format(totalObligations)} ($pctSettled%)",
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
                            .height(5.dp)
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
 * Slide-up `ModalBottomSheet` ("progressive disclosure" = keeping the main card clean while
 * letting you tap in for full details) displaying:
 * - `MonthlyIncomeBreakdownCard`: wages per pay cycle, travel per diem, bonuses, and refunds.
 * - `LazyColumn` list of every upcoming and settled bill, debt, and paycheck in this month.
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
    // `skipPartiallyExpanded = true` opens the bottom sheet straight to its full height.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val monthFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)

    // Split the month's events into unpaid ("Upcoming") and already-paid ("Settled") groups.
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
                        text = "${outlook.selectedYearMonth.format(monthFormatter)} Overview",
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

            // `LazyColumn` scrolls the income breakdown and event rows smoothly inside the sheet.
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 500.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "income_breakdown_card") {
                    MonthlyIncomeBreakdownCard(
                        outlook = outlook,
                        currencyFormat = currencyFormat
                    )
                }
                if (upcomingEvents.isNotEmpty()) {
                    item(key = "header_upcoming") {
                        Spacer(modifier = Modifier.height(2.dp))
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

/**
 * Green summary card inside `MonthlyScheduleSheet` breaking down where `estimatedMonthlyIncome`
 * comes from: base paycheck wages, travel per diem, travel weekly bonuses, and work refunds.
 */
@Composable
private fun MonthlyIncomeBreakdownCard(
    outlook: DashboardMonthlyOutlook,
    currencyFormat: NumberFormat
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ColorIncome.copy(alpha = 0.08f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Estimated Income Breakdown",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "+${currencyFormat.format(outlook.estimatedMonthlyIncome)}",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = ColorIncome
                )
            }

            IncomeBreakdownLine(
                label = "Paycheck Wages (${outlook.payDaysCount} ${if (outlook.payDaysCount == 1) "cycle" else "cycles"})",
                amount = outlook.estimatedBasePaychecksIncome,
                currencyFormat = currencyFormat
            )
            if (outlook.estimatedPerDiemIncome > 0.01) {
                IncomeBreakdownLine(
                    label = "Travel Per Diem (Tax-Free)",
                    amount = outlook.estimatedPerDiemIncome,
                    currencyFormat = currencyFormat
                )
            }
            if (outlook.estimatedTravelBonusIncome > 0.01) {
                IncomeBreakdownLine(
                    label = "Travel Weekly Bonuses (After Tax)",
                    amount = outlook.estimatedTravelBonusIncome,
                    currencyFormat = currencyFormat
                )
            }
            if (outlook.settledRefundsIncome > 0.01) {
                IncomeBreakdownLine(
                    label = "Received Refunds & Reimbursements",
                    amount = outlook.settledRefundsIncome,
                    currencyFormat = currencyFormat
                )
            }
            if (outlook.pendingRefundsIncome > 0.01) {
                IncomeBreakdownLine(
                    label = "Pending Work Refunds",
                    amount = outlook.pendingRefundsIncome,
                    currencyFormat = currencyFormat
                )
            }
            if (outlook.refundSourceLabels.isNotEmpty() && outlook.estimatedRefundsIncome > 0.01) {
                outlook.refundSourceLabels.forEach { sourceLabel ->
                    Text(
                        text = "• $sourceLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }

            if (outlook.monthOffset == 0) {
                HorizontalDivider(color = ColorIncome.copy(alpha = 0.25f))
                if (outlook.expectedInflows < outlook.estimatedMonthlyIncome - 0.5) {
                    IncomeBreakdownLine(
                        label = "Remaining Expected Inflows",
                        amount = outlook.expectedInflows,
                        currencyFormat = currencyFormat
                    )
                }
                IncomeBreakdownLine(
                    label = "Active Balance (Income − Bills − Spend)",
                    amount = outlook.currentAvailableBalance,
                    currencyFormat = currencyFormat,
                    showPlus = false
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Remaining Checks + Active Balance",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = currencyFormat.format(outlook.expectedInflows + outlook.currentAvailableBalance),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = ColorIncome
                    )
                }
            }
        }
    }
}

/** One label-on-left / dollar-amount-on-right row inside `MonthlyIncomeBreakdownCard`. */
@Composable
private fun IncomeBreakdownLine(
    label: String,
    amount: Double,
    currencyFormat: NumberFormat,
    showPlus: Boolean = true
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        )
        Text(
            text = if (showPlus && amount >= 0.0) "+${currencyFormat.format(amount)}" else currencyFormat.format(amount),
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum"
            ),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

/**
 * One row inside `MonthlyScheduleSheet` representing a single bill, debt payment, or paycheck/inflow.
 * Shows an icon, title, date + amount, and either a "Mark Paid"/"Pay" button or a green "PAID"/"INFLOW" badge.
 */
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
                Column(modifier = Modifier.padding(end = 8.dp)) {
                    Text(
                        text = event.title,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append(event.date.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)))
                            append(" • ")
                            append(currencyFormat.format(event.amount))
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (event.isIncome && event.subtitle.isNotBlank()) {
                        Text(
                            text = event.subtitle,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = ColorIncome,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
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
                            text = if (event.isPaid) "RECEIVED" else "INFLOW",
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

/** Circular icon badge distinguishing income (green arrow up), debt (red card), and bills (receipt). */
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

/** Tappable green "PAID" pill used on bills/debts so users can also tap it to undo a paid mark. */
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
