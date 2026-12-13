/**
 * WHAT THIS FILE IS:
 * This file draws all of the compact, high-density "Bento" KPI tiles on the Home screen—the
 * square/rectangular cards that sit cleanly side-by-side in 2-column rows—plus the flat
 * `RecentActivityBentoSection` feed and the `PaycheckObligationsSheet` bill-checklist popup.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - `DashboardScreen.kt` picks which tiles to show based on `uiState.homeModules` and
 *   `HomeModuleType.partitionForBentoGrid(...)`.
 * - Each tile receives ready-to-draw state from `DashboardViewModel` (`SafeToSpendStatus`,
 *   `BillsThisCheckState`, `TravelDashboardSummary`, `HomeTimeClockState`, `StockWatchlistState`,
 *   `ProjectedValuesState`, etc.) and sends taps back via callbacks (`onClick`, `onPunchShift`,
 *   `onToggleBillPaid`, `onSelectTransaction`, etc.).
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to edit: Tile titles, corner radius (`18.dp`), minimum height (`122.dp`), `take(4)` max
 *   recent rows, and colors (`ColorIncome`, `ColorWarning`, `ColorExpense`).
 * - Leave alone: `isWide` parameter checks (which adapt a tile when it sits alone across a full
 *   row vs. half-width in a 2-column pair) and callback parameter names/types.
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.ShiftStatus
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TravelInfoRecordEntity
import com.example.financehome.domain.LiveCashBufferState
import com.example.financehome.domain.ObligationType
import com.example.financehome.domain.SafeToSpendAlertLevel
import com.example.financehome.domain.SafeToSpendStatus
import com.example.financehome.domain.TravelDashboardSummary
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import com.example.financehome.ui.theme.ColorWarning
import com.example.financehome.ui.theme.financeColors
import com.example.financehome.ui.travel.copyToClipboard
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Whole-dollar formatter (no `.00` cents) so compact KPI tiles stay crisp and readable. */
@Composable
private fun rememberCompactCurrencyFormat(): NumberFormat = remember {
    NumberFormat.getCurrencyInstance(Locale.US).apply { maximumFractionDigits = 0 }
}

/**
 * Shared Bento `Surface` container providing uniform rounded corners (`18.dp`), a subtle hairline
 * border, and a `Column` with `Arrangement.SpaceBetween` so paired tiles look balanced side-by-side.
 */
@Composable
fun BentoTileSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.52f),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            content = content
        )
    }
}

/**
 * Shared top header row used inside every Bento tile: small icon + bold title on the left,
 * and an optional badge, count, or refresh button (`trailing`) on the right.
 */
@Composable
private fun BentoTileHeader(
    title: String,
    icon: ImageVector,
    iconTint: Color,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .weight(1f)
                .padding(end = 4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        trailing?.invoke()
    }
}

/**
 * Compact Bento KPI tile showing how much discretionary spending room (`remainingSafeToSpend`)
 * is left until payday, your daily pace (`$/day`), a spent-percentage progress bar, and—when
 * spanning full width (`isWide`)—your live checking balance on the right.
 */
@Composable
fun SafeToSpendBentoTile(
    status: SafeToSpendStatus,
    currencyFormat: NumberFormat,
    isWide: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cashBufferState: LiveCashBufferState? = null,
    onReconcileCashBalance: (() -> Unit)? = null
) {
    val compactFormat = rememberCompactCurrencyFormat()
    // Color-code the tile green/amber/red based on PaycheckCalculator's alert level.
    val statusColor = when (status.alertLevel) {
        SafeToSpendAlertLevel.HEALTHY -> ColorIncome
        SafeToSpendAlertLevel.LOW_WARNING -> ColorWarning
        SafeToSpendAlertLevel.DEFICIT_STOP -> ColorExpense
    }
    val statusLabel = when (status.alertLevel) {
        SafeToSpendAlertLevel.HEALTHY -> "OK"
        SafeToSpendAlertLevel.LOW_WARNING -> "Low"
        SafeToSpendAlertLevel.DEFICIT_STOP -> "Over"
    }

    BentoTileSurface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 122.dp),
        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
    ) {
        BentoTileHeader(
            title = "Safe to Spend",
            icon = Icons.Default.Shield,
            iconTint = MaterialTheme.colorScheme.primary,
            trailing = {
                Surface(shape = RoundedCornerShape(6.dp), color = statusColor.copy(alpha = 0.16f)) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp),
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        )

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = currencyFormat.format(status.remainingSafeToSpend),
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = statusColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${compactFormat.format(status.dailyPaceRemaining)}/day • ${status.daysUntilPay}d left",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isWide && cashBufferState != null) {
                Column(
                    horizontalAlignment = Alignment.End,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = onReconcileCashBalance != null) {
                            onReconcileCashBalance?.invoke()
                        }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "Balance",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = currencyFormat.format(cashBufferState.liveBalance),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // `coerceIn(0f, 1f)` ensures the progress bar stays safely between 0% and 100%.
        LinearProgressIndicator(
            progress = { status.spentPercentage.coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp)),
            color = statusColor,
            trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
        )
    }
}

/**
 * Compact Bento KPI tile showing unpaid bills & debt minimums due in the current paycheck
 * window (`unpaidTotal`), paid count (`paidCount/totalCount`), and the next unpaid item.
 * Tapping opens `PaycheckObligationsSheet`. When wide, includes a quick "Mark Paid"/"Pay" button.
 */
@Composable
fun BillsThisCheckBentoTile(
    state: BillsThisCheckState,
    currencyFormat: NumberFormat,
    isWide: Boolean,
    onOpenSheet: () -> Unit,
    onToggleBillPaid: (Bill, LocalDate) -> Unit,
    onToggleDebtPaid: (Debt, LocalDate) -> Unit,
    modifier: Modifier = Modifier
) {
    val compactFormat = rememberCompactCurrencyFormat()
    val dateFmt = remember { DateTimeFormatter.ofPattern("MMM d", Locale.US) }
    val nextUnpaid = remember(state.obligations) {
        state.obligations.filter { !it.isPaid }.minByOrNull { it.dueDate }
    }
    val hasUnpaid = state.unpaidTotal > 0.01

    BentoTileSurface(
        onClick = onOpenSheet,
        modifier = modifier.heightIn(min = 122.dp)
    ) {
        BentoTileHeader(
            title = "Due This Check",
            icon = Icons.Default.EventNote,
            iconTint = MaterialTheme.colorScheme.primary,
            trailing = {
                Text(
                    text = "${state.paidCount}/${state.totalCount}",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (!hasUnpaid && state.totalCount > 0) ColorIncome else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        )

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (hasUnpaid) currencyFormat.format(state.unpaidTotal) else "$0",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = if (hasUnpaid) ColorExpense else ColorIncome,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val subText = when {
                    nextUnpaid != null -> "${nextUnpaid.name} • ${compactFormat.format(nextUnpaid.amount)}"
                    state.totalCount > 0 -> "All paid ✓"
                    else -> "None scheduled"
                }
                Text(
                    text = subText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (nextUnpaid == null && state.totalCount > 0) ColorIncome else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isWide && nextUnpaid != null) {
                FilledTonalButton(
                    onClick = {
                        when (nextUnpaid.type) {
                            ObligationType.BILL -> nextUnpaid.originalBill?.let { onToggleBillPaid(it, nextUnpaid.dueDate) }
                            ObligationType.DEBT -> nextUnpaid.originalDebt?.let { onToggleDebtPaid(it, nextUnpaid.dueDate) }
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.height(28.dp)
                ) {
                    Text(
                        text = if (nextUnpaid.type == ObligationType.BILL) "Mark Paid" else "Pay",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        val footerLabel = if (nextUnpaid != null) {
            "Due ${nextUnpaid.dueDate.format(dateFmt)} • Tap list ›"
        } else {
            "${state.payDate.format(dateFmt)}–${state.followingPayDate.format(dateFmt)} ›"
        }
        Text(
            text = footerLabel,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Compact or full-width Work Travel Bento tile showing active travel days out, extra per-diem
 * & bonus income, pending work refunds, a quick-copy chip for pinned confirmation codes, and a
 * camera shortcut (`onSnapReceipt`) to log a travel receipt fast.
 */
@Composable
fun WorkTravelBentoTile(
    summary: TravelDashboardSummary,
    pinnedInfos: List<TravelInfoRecordEntity>,
    currencyFormat: NumberFormat,
    isWide: Boolean,
    onOpenTravel: () -> Unit,
    onSnapReceipt: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val compactFormat = rememberCompactCurrencyFormat()
    val totalPendingRefund = summary.pendingReimbursementTotal + summary.submittedReimbursementTotal

    BentoTileSurface(
        onClick = onOpenTravel,
        modifier = modifier.heightIn(min = if (isWide) 88.dp else 122.dp)
    ) {
        if (isWide) {
            // Wide horizontal layout: icon + summary on left, copyable travel code + camera on right.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.FlightTakeoff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Work Travel • ${summary.activeDaysOutTotal}d out",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildString {
                                append("Per Diem & Bonus: +${compactFormat.format(summary.activeExtraIncomeTotal)}")
                                if (totalPendingRefund > 0.01) {
                                    append(" • Refunds due: ${compactFormat.format(totalPendingRefund)}")
                                }
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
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
                    if (pinnedInfos.isNotEmpty()) {
                        val firstCode = pinnedInfos.firstOrNull {
                            it.confirmationCode.isNotBlank() || it.ticketNumber.isNotBlank()
                        }
                        if (firstCode != null) {
                            val copyCode = firstCode.confirmationCode.ifBlank { firstCode.ticketNumber }
                            AssistChip(
                                onClick = { copyToClipboard(context, firstCode.title, copyCode) },
                                label = {
                                    Text(
                                        text = copyCode,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        maxLines = 1
                                    )
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy travel code", modifier = Modifier.size(13.dp))
                                },
                                modifier = Modifier.height(28.dp)
                            )
                        }
                    }
                    if (onSnapReceipt != null) {
                        FilledTonalIconButton(
                            onClick = onSnapReceipt,
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(Icons.Default.CameraAlt, contentDescription = "Snap Receipt", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        } else {
            // Half-width vertical tile layout when paired next to another Bento tile.
            BentoTileHeader(
                title = "Work Travel",
                icon = Icons.Default.FlightTakeoff,
                iconTint = MaterialTheme.colorScheme.primary,
                trailing = {
                    Text(
                        text = "${summary.activeDaysOutTotal}d out",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "+${currencyFormat.format(summary.activeExtraIncomeTotal)}",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontFeatureSettings = "tnum"
                ),
                color = ColorIncome,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (totalPendingRefund > 0.01) {
                        "${compactFormat.format(totalPendingRefund)} refunds due"
                    } else {
                        "Vault & Per Diem"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (totalPendingRefund > 0.01) ColorWarning else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (onSnapReceipt != null) {
                    IconButton(onClick = onSnapReceipt, modifier = Modifier.size(24.dp)) {
                        Icon(
                            imageVector = Icons.Default.CameraAlt,
                            contentDescription = "Snap Receipt",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Compact Bento KPI tile for the 4-step Work Time Clock (`Punch In` -> `Lunch` -> `Return` ->
 * `Clock Out`). Displays hours worked in the current pay cycle + today, and advances the shift
 * state immediately via `onPunchShift`.
 */
@Composable
fun WorkTimeClockBentoTile(
    state: HomeTimeClockState,
    isWide: Boolean,
    onPunchShift: () -> Unit,
    onOpenCashFlow: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Map the current shift status consistently across Light/Dark themes and ask before Clock Out.
    val status = ShiftStatus.fromString(state.activeShift?.status)
    val semColors = MaterialTheme.financeColors
    val haptic = LocalHapticFeedback.current
    var showClockOutConfirm by remember { mutableStateOf(false) }

    val statusColor = when (status) {
        ShiftStatus.CLOCKED_OUT -> MaterialTheme.colorScheme.onSurfaceVariant
        ShiftStatus.WORKING -> semColors.income
        ShiftStatus.ON_LUNCH -> semColors.warning
        ShiftStatus.POST_LUNCH -> semColors.income
    }
    val (buttonLabel, buttonColor, buttonTextColor) = when (status) {
        ShiftStatus.CLOCKED_OUT -> Triple("Punch In", MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary)
        ShiftStatus.WORKING -> Triple("Lunch", semColors.warningContainer, semColors.onWarningContainer)
        ShiftStatus.ON_LUNCH -> Triple("Return", semColors.incomeContainer, semColors.onIncomeContainer)
        ShiftStatus.POST_LUNCH -> Triple("Clock Out", semColors.expense, MaterialTheme.colorScheme.onError)
    }

    val triggerPunch: () -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (status == ShiftStatus.POST_LUNCH) {
            showClockOutConfirm = true
        } else {
            onPunchShift()
        }
    }

    BentoTileSurface(
        onClick = onOpenCashFlow,
        modifier = modifier.heightIn(min = 122.dp)
    ) {
        BentoTileHeader(
            title = "Time Clock",
            icon = Icons.Default.AccessTime,
            iconTint = statusColor,
            trailing = {
                Text(
                    text = status.displayLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp),
                    color = statusColor
                )
            }
        )

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = String.format(Locale.US, "%.1fh", state.cycleWorkedHours),
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
                Text(
                    text = buildString {
                        append(String.format(Locale.US, "Today %.1fh • OT %.1fh", state.todayWorkedHours, state.overtimeHours))
                        if (state.sickHours > 0.0) {
                            append(String.format(Locale.US, " • +%.1fh S/V", state.sickHours))
                        }
                        if (state.holidayHours > 0.0) {
                            append(String.format(Locale.US, " • +%.1fh Hol", state.holidayHours))
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (state.overtimeHours > 0.0) semColors.income else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isWide) {
                Button(
                    onClick = triggerPunch,
                    colors = ButtonDefaults.buttonColors(containerColor = buttonColor, contentColor = buttonTextColor),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Text(buttonLabel, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                }
            }
        }

        if (!isWide) {
            Spacer(modifier = Modifier.height(6.dp))
            Button(
                onClick = triggerPunch,
                colors = ButtonDefaults.buttonColors(containerColor = buttonColor, contentColor = buttonTextColor),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(30.dp)
            ) {
                Text(buttonLabel, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold))
            }
        }
    }

    if (showClockOutConfirm) {
        AlertDialog(
            onDismissRequest = { showClockOutConfirm = false },
            title = { Text("Clock Out Shift?") },
            text = { Text("End your current shift now and record today's worked hours?") },
            confirmButton = {
                Button(
                    onClick = {
                        showClockOutConfirm = false
                        onPunchShift()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = semColors.expense)
                ) {
                    Text("Clock Out")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClockOutConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

/**
 * Compact Bento KPI tile showing your live checking cash buffer (`liveBalance`), net change
 * since your last reconciliation (`netDeltaSinceAnchor`), and a quick '+' button to log a
 * transaction. Tapping the tile opens the Reconcile Cash Balance dialog.
 */
@Composable
fun CashBufferBentoTile(
    bufferState: LiveCashBufferState,
    currencyFormat: NumberFormat,
    onReconcile: () -> Unit,
    onAddTransaction: () -> Unit,
    modifier: Modifier = Modifier
) {
    val compactFormat = rememberCompactCurrencyFormat()
    val sign = if (bufferState.netDeltaSinceAnchor >= 0) "+" else ""
    val deltaColor = if (bufferState.netDeltaSinceAnchor >= 0) ColorIncome else ColorExpense

    BentoTileSurface(
        onClick = onReconcile,
        modifier = modifier.heightIn(min = 122.dp)
    ) {
        BentoTileHeader(
            title = "Cash Buffer",
            icon = Icons.Default.AccountBalanceWallet,
            iconTint = MaterialTheme.colorScheme.primary,
            trailing = {
                IconButton(onClick = onAddTransaction, modifier = Modifier.size(22.dp)) {
                    Icon(Icons.Default.Add, contentDescription = "Log Transaction", modifier = Modifier.size(16.dp))
                }
            }
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = currencyFormat.format(bufferState.liveBalance),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum"),
            color = if (bufferState.liveBalance >= 0) MaterialTheme.colorScheme.onSurface else ColorExpense,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "End Mo ${compactFormat.format(bufferState.projectedMonthEndBuffer)} • Net $sign${compactFormat.format(bufferState.netDeltaSinceAnchor)}",
            style = MaterialTheme.typography.labelSmall,
            color = deltaColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Compact Bento KPI tile summarizing total remaining debt (`totalDebt`), active debt count,
 * and the highest-APR debt to prioritize first. Tapping jumps to the Debts screen.
 */
@Composable
fun DebtFocusBentoTile(
    debts: List<Debt>,
    totalDebt: Double,
    currencyFormat: NumberFormat,
    onNavigateToDebts: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeDebts = debts.filter { it.currentBalance > 0.0 }
    val highestApr = activeDebts.maxByOrNull { it.apr }

    BentoTileSurface(
        onClick = onNavigateToDebts,
        modifier = modifier.heightIn(min = 122.dp)
    ) {
        BentoTileHeader(
            title = "Debt Focus",
            icon = Icons.Default.CreditCard,
            iconTint = if (totalDebt > 0) ColorExpense else ColorIncome,
            trailing = {
                Text(
                    text = "${activeDebts.size} active",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = currencyFormat.format(totalDebt),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum"),
            color = if (totalDebt > 0) ColorExpense else ColorIncome,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = highestApr?.let {
                "Top APR: ${it.name} (${String.format(Locale.US, "%.1f", it.apr * 100.0)}%)"
            } ?: "Debt free ✓",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Compact Bento KPI tile showing total spending for the current calendar month (`monthlySpend`)
 * alongside total debt. Tapping opens the Charts & Trends Analytics view.
 */
@Composable
fun QuickStatsBentoTile(
    monthlySpend: Double,
    totalDebt: Double,
    currencyFormat: NumberFormat,
    onOpenAnalytics: () -> Unit,
    modifier: Modifier = Modifier
) {
    val compactFormat = rememberCompactCurrencyFormat()
    BentoTileSurface(
        onClick = onOpenAnalytics,
        modifier = modifier.heightIn(min = 122.dp)
    ) {
        BentoTileHeader(
            title = "Month Spend",
            icon = Icons.Default.TrendingDown,
            iconTint = ColorExpense
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = currencyFormat.format(monthlySpend),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "Debt ${compactFormat.format(totalDebt)} • Tap chart ›",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Compact Bento KPI tile showing your total stock portfolio value (or the top watchlist ticker
 * if you own 0 shares yet), a mini ticker price strip (up to 4 when wide, 2 when half-width),
 * and a manual refresh button. Tapping opens the Invest tab.
 */
@Composable
fun StockWatchlistBentoTile(
    state: StockWatchlistState,
    currencyFormat: NumberFormat,
    isWide: Boolean,
    onRefresh: () -> Unit,
    onOpenInvest: () -> Unit,
    modifier: Modifier = Modifier
) {
    val compactFormat = rememberCompactCurrencyFormat()
    val firstQuote = state.quotes.firstOrNull()

    BentoTileSurface(
        onClick = onOpenInvest,
        modifier = modifier.heightIn(min = 122.dp)
    ) {
        BentoTileHeader(
            title = "Stocks",
            icon = Icons.Default.ShowChart,
            iconTint = MaterialTheme.colorScheme.primary,
            trailing = {
                IconButton(
                    onClick = onRefresh,
                    enabled = !state.isRefreshing,
                    modifier = Modifier.size(22.dp)
                ) {
                    if (state.isRefreshing) {
                        CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh Prices", modifier = Modifier.size(15.dp))
                    }
                }
            }
        )
        Spacer(modifier = Modifier.height(6.dp))
        val heroValue = if (state.hasHoldingsWithShares) {
            currencyFormat.format(state.totalPortfolioValue)
        } else {
            firstQuote?.let { "${it.ticker} ${currencyFormat.format(it.price)}" } ?: "Watchlist"
        }
        Text(
            text = heroValue,
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        val tickerLine = state.quotes.take(if (isWide) 4 else 2)
            .joinToString(" • ") { "${it.ticker} ${compactFormat.format(it.price)}" }
        Text(
            text = tickerLine.ifBlank { "Open Invest tab ›" },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Compact Bento KPI tile showing your projected 10-year compound wealth (`projected10YearWealth`)
 * and monthly investable surplus (`projectedMonthlySurplus`). Tapping opens the Invest tab.
 */
@Composable
fun ProjectedValuesBentoTile(
    state: ProjectedValuesState,
    currencyFormat: NumberFormat,
    onOpenInvest: () -> Unit,
    modifier: Modifier = Modifier
) {
    val compactFormat = rememberCompactCurrencyFormat()
    BentoTileSurface(
        onClick = onOpenInvest,
        modifier = modifier.heightIn(min = 122.dp),
        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.42f)
    ) {
        BentoTileHeader(
            title = "10-Yr Growth",
            icon = Icons.Default.AutoGraph,
            iconTint = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = compactFormat.format(state.projected10YearWealth),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "+${compactFormat.format(state.projectedMonthlySurplus)}/mo surplus",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Flat divider-separated recent activity feed placed cleanly below the Bento tile grid
 * without adding another heavy outer Card container. Shows up to 4 transactions (filtered if
 * `selectedCategory` is active), each clickable to open `TransactionDetailSheet`.
 */
@Composable
fun RecentActivityBentoSection(
    recentTransactions: List<Transaction>,
    currencyFormat: NumberFormat,
    onViewAll: () -> Unit,
    onSelectTransaction: (Transaction) -> Unit,
    selectedCategory: String? = null,
    onClearCategoryFilter: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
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
                Text(
                    text = if (selectedCategory != null) "Recent: $selectedCategory" else "Recent Activity",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (selectedCategory != null && onClearCategoryFilter != null) {
                    AssistChip(
                        onClick = onClearCategoryFilter,
                        label = { Text("Clear", style = MaterialTheme.typography.labelSmall) },
                        trailingIcon = {
                            Icon(Icons.Default.Close, contentDescription = "Clear filter", modifier = Modifier.size(14.dp))
                        },
                        modifier = Modifier.height(26.dp)
                    )
                }
            }
            TextButton(
                onClick = onViewAll,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
            ) {
                Text("Cash Flow →", style = MaterialTheme.typography.labelMedium)
            }
        }

        if (recentTransactions.isEmpty()) {
            Text(
                text = if (selectedCategory != null) "No transactions in $selectedCategory." else "No recent transactions yet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        } else {
            val items = recentTransactions.take(4)
            items.forEachIndexed { index, transaction ->
                TransactionItemRow(
                    transaction = transaction,
                    currencyFormat = currencyFormat,
                    modifier = Modifier.clickable { onSelectTransaction(transaction) }
                )
                if (index < items.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                }
            }
        }
    }
}

/**
 * Drill-down `ModalBottomSheet` opened when tapping the "Due This Check" Bento tile,
 * showing every scheduled bill and debt payment for the current paycheck window (sorted with
 * unpaid items first, then by due date) so you can mark items paid or open Cash Flow.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaycheckObligationsSheet(
    state: BillsThisCheckState,
    currencyFormat: NumberFormat,
    onToggleBillPaid: (Bill, LocalDate) -> Unit,
    onToggleDebtPaid: (Debt, LocalDate) -> Unit,
    onOpenCashFlow: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val dateFmt = remember { DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US) }
    val shortFmt = remember { DateTimeFormatter.ofPattern("MMM d", Locale.US) }

    // `ModalBottomSheet` slides up from the bottom of the screen over a dimmed backdrop.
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Due This Paycheck",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "${state.payDate.format(shortFmt)} – ${state.followingPayDate.format(shortFmt)} • ${currencyFormat.format(state.unpaidTotal)} remaining",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = {
                    onDismiss()
                    onOpenCashFlow()
                }) {
                    Text("Cash Flow")
                }
            }

            if (state.obligations.isEmpty()) {
                Text(
                    text = "No scheduled bills or debt minimums in this check window.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(state.obligations.sortedWith(compareBy({ it.isPaid }, { it.dueDate }))) { item ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = item.name,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Due ${item.dueDate.format(dateFmt)} • ${currencyFormat.format(item.amount)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (item.isPaid) {
                                    Surface(
                                        color = ColorIncome.copy(alpha = 0.15f),
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable {
                                                when (item.type) {
                                                    ObligationType.BILL -> item.originalBill?.let { onToggleBillPaid(it, item.dueDate) }
                                                    ObligationType.DEBT -> item.originalDebt?.let { onToggleDebtPaid(it, item.dueDate) }
                                                }
                                            }
                                    ) {
                                        Text(
                                            text = "PAID",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = ColorIncome,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = {
                                            when (item.type) {
                                                ObligationType.BILL -> item.originalBill?.let { onToggleBillPaid(it, item.dueDate) }
                                                ObligationType.DEBT -> item.originalDebt?.let { onToggleDebtPaid(it, item.dueDate) }
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.height(30.dp)
                                    ) {
                                        Text(
                                            text = if (item.type == ObligationType.BILL) "Mark Paid" else "Pay",
                                            style = MaterialTheme.typography.labelSmall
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
