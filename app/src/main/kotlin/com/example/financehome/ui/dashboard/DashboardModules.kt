/**
 * WHAT THIS FILE IS:
 * This file contains two main groups of Home Dashboard UI pieces:
 *   1. Full-width standalone module cards (`CashBufferQuickCard`, `SafeToSpendHomeCard`,
 *      `BillsThisCheckHomeCard`, `StockWatchlistHomeCard`, `ProjectedValuesHomeCard`,
 *      `DebtFocusHomeCard`, `WorkTravelHomeCard`, `WorkTimeClockHomeCard`).
 *   2. The Home customization & reordering tools (`HomeModulesCustomizeSheet` for adding/hiding
 *      modules and pinning Android home-screen widgets, `detectModuleLongPress` for long-press
 *      to enter reorder mode, and `ReorderableModuleContainer` for dragging cards up/down).
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - `DashboardScreen.kt` uses `HomeModulesCustomizeSheet`, `ReorderableModuleContainer`, and
 *   `detectModuleLongPress` directly on the Home tab, and forwards taps via `DashboardUiEvent`.
 * - The widget pinning section in `HomeModulesCustomizeSheet` connects to Android's
 *   `AppWidgetManager` and the app's widget classes in `com.example.financehome.widget.*`.
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to edit: Card titles, button labels, corner radii (`18.dp`), spacing (`dp`), and widget
 *   descriptions.
 * - Leave alone: `pointerInput` / `awaitEachGesture` / `detectVerticalDragGestures` touch math
 *   in `detectModuleLongPress` and `ReorderableModuleContainer`, plus the `Build.VERSION.SDK_INT`
 *   widget-pinning compatibility checks.
 */
package com.example.financehome.ui.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.ShiftStatus
import com.example.financehome.data.model.TravelInfoRecordEntity
import com.example.financehome.domain.HomeModuleType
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
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.Build
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import com.example.financehome.ui.theme.ColorWarning
import com.example.financehome.widget.BillsThisCheckWidgetProvider
import com.example.financehome.widget.FinanceOverviewWidgetProvider
import com.example.financehome.widget.MoneyBufferWidgetProvider
import com.example.financehome.widget.SafeToSpendWidgetProvider
import com.example.financehome.widget.StocksProjectionsWidgetProvider
import com.example.financehome.widget.TimeClockWidgetProvider
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Full-width card showing your live checking cash buffer (`bufferState.liveBalance`), the last
 * reconciled baseline, net change since then, and quick "Reconcile" / "Log" buttons.
 */
@Composable
fun CashBufferQuickCard(
    bufferState: LiveCashBufferState,
    currencyFormat: NumberFormat,
    onReconcile: () -> Unit,
    onAddTransaction: () -> Unit,
    modifier: Modifier = Modifier
) {
    val deltaColor = when {
        bufferState.netDeltaSinceAnchor > 0.0 -> ColorIncome
        bufferState.netDeltaSinceAnchor < 0.0 -> ColorExpense
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        )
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AccountBalanceWallet,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Live Cash Buffer",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(
                        onClick = onReconcile,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(13.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Reconcile", style = MaterialTheme.typography.labelSmall)
                    }
                    FilledTonalButton(
                        onClick = onAddTransaction,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(13.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Log", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            Text(
                text = currencyFormat.format(bufferState.liveBalance),
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontFeatureSettings = "tnum"
                ),
                color = if (bufferState.liveBalance >= 0.0) MaterialTheme.colorScheme.onSurface else ColorExpense
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Reconciled: ${currencyFormat.format(bufferState.anchorBalance)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val sign = if (bufferState.netDeltaSinceAnchor >= 0) "+" else ""
                Text(
                    text = "Net activity: $sign${currencyFormat.format(bufferState.netDeltaSinceAnchor)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = deltaColor
                )
            }
        }
    }
}

/**
 * Full-width Daily Safe-to-Spend card showing remaining discretionary budget for this paycheck,
 * daily spending pace, days until payday, a progress bar, and optional Checking Cash + Month-End
 * estimate columns at the bottom.
 */
@Composable
fun SafeToSpendHomeCard(
    status: SafeToSpendStatus,
    currencyFormat: NumberFormat,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cashBufferState: LiveCashBufferState? = null,
    projectedEndOfMonthBalance: Double? = null,
    onReconcileCashBalance: (() -> Unit)? = null
) {
    val badgeColor: Color
    val textColor: Color
    val badgeLabel: String
    when (status.alertLevel) {
        SafeToSpendAlertLevel.HEALTHY -> {
            badgeColor = ColorIncome.copy(alpha = 0.16f)
            textColor = ColorIncome
            badgeLabel = "HEALTHY"
        }
        SafeToSpendAlertLevel.LOW_WARNING -> {
            badgeColor = ColorWarning.copy(alpha = 0.18f)
            textColor = ColorWarning
            badgeLabel = "LOW CUSHION"
        }
        SafeToSpendAlertLevel.DEFICIT_STOP -> {
            badgeColor = ColorExpense.copy(alpha = 0.18f)
            textColor = ColorExpense
            badgeLabel = "OVER BUDGET"
        }
    }

    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        )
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Daily Safe-to-Spend",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                }

                Surface(shape = RoundedCornerShape(8.dp), color = badgeColor) {
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = textColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = currencyFormat.format(status.remainingSafeToSpend),
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = textColor
                    )
                    Text(
                        text = "Spent ${currencyFormat.format(status.spentThisCycle)} of ${currencyFormat.format(status.initialCushion)} check",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "${currencyFormat.format(status.dailyPaceRemaining)}/day",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${status.daysUntilPay}d to payday",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            LinearProgressIndicator(
                progress = { status.spentPercentage.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = textColor,
                trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)
            )

            if (cashBufferState != null || projectedEndOfMonthBalance != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (cashBufferState != null) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .then(
                                    if (onReconcileCashBalance != null) {
                                        Modifier.clickable(onClick = onReconcileCashBalance)
                                    } else {
                                        Modifier
                                    }
                                )
                                .padding(end = 8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "Checking Cash",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (onReconcileCashBalance != null) {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = "Edit cash balance",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                            Text(
                                text = currencyFormat.format(cashBufferState.liveBalance),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = if (cashBufferState.liveBalance >= 0.0) MaterialTheme.colorScheme.onSurface else ColorExpense,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (projectedEndOfMonthBalance != null) {
                        Column(
                            horizontalAlignment = Alignment.End,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = "Est. Month End",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = currencyFormat.format(projectedEndOfMonthBalance),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = if (projectedEndOfMonthBalance >= 0.0) ColorIncome else ColorExpense,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Full-width card listing up to 3 scheduled bills/debt minimums due during the current paycheck
 * window, each with a "Mark Paid" button or green "PAID" badge, plus a link to Cash Flow.
 */
@Composable
fun BillsThisCheckHomeCard(
    state: BillsThisCheckState,
    currencyFormat: NumberFormat,
    onToggleBillPaid: (Bill, LocalDate) -> Unit,
    onToggleDebtPaid: (Debt, LocalDate) -> Unit,
    onOpenCashFlow: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dateFmt = DateTimeFormatter.ofPattern("MMM d", Locale.US)

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        )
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
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.EventNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Bills This Paycheck",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                    Text(
                        text = "${state.payDate.format(dateFmt)} – ${state.followingPayDate.format(dateFmt)} • ${state.paidCount}/${state.totalCount} paid",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = currencyFormat.format(state.unpaidTotal),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = if (state.unpaidTotal > 0.0) ColorExpense else ColorIncome
                    )
                    Text(
                        text = if (state.unpaidTotal > 0.0) "remaining due" else "all covered",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (state.obligations.isEmpty()) {
                Text(
                    text = "No scheduled bills or debt minimums in this check window.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                state.obligations
                    .sortedWith(compareBy({ it.isPaid }, { it.dueDate }))
                    .take(3)
                    .forEach { item ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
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
                                    color = ColorIncome.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable {
                                            if (item.type == ObligationType.BILL && item.originalBill != null) {
                                                onToggleBillPaid(item.originalBill, item.dueDate)
                                            } else if (item.type == ObligationType.DEBT && item.originalDebt != null) {
                                                onToggleDebtPaid(item.originalDebt, item.dueDate)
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
                                FilledTonalButton(
                                    onClick = {
                                        if (item.type == ObligationType.BILL && item.originalBill != null) {
                                            onToggleBillPaid(item.originalBill, item.dueDate)
                                        } else if (item.type == ObligationType.DEBT && item.originalDebt != null) {
                                            onToggleDebtPaid(item.originalDebt, item.dueDate)
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.height(28.dp)
                                ) {
                                    Text("Mark Paid", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = onOpenCashFlow,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) {
                    val moreCount = (state.obligations.size - 3).coerceAtLeast(0)
                    Text(
                        text = if (moreCount > 0) "+$moreCount more in Paycheck Schedule →" else "Paycheck Schedule →",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

/**
 * Full-width Stock Prices & Watchlist card featuring a horizontally scrolling `LazyRow` of
 * ticker tiles, a Refresh button, and an Add Ticker popup dialog (`showAddTickerDialog`).
 */
@Composable
fun StockWatchlistHomeCard(
    state: StockWatchlistState,
    currencyFormat: NumberFormat,
    onRefresh: () -> Unit,
    onAddTicker: (String) -> Unit,
    onOpenInvest: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Controls whether the "Add Stock / ETF Ticker" AlertDialog is open on screen.
    var showAddTickerDialog by remember { mutableStateOf(false) }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        )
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
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onOpenInvest() }
                ) {
                    Icon(
                        imageVector = Icons.Default.ShowChart,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "Stock Prices & Watchlist",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        if (state.hasHoldingsWithShares) {
                            val glSign = if (state.totalPortfolioGainLoss >= 0) "+" else ""
                            Text(
                                text = "Portfolio: ${currencyFormat.format(state.totalPortfolioValue)} ($glSign${currencyFormat.format(state.totalPortfolioGainLoss)})",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.totalPortfolioGainLoss >= 0) ColorIncome else ColorExpense
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { showAddTickerDialog = true },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add Ticker", modifier = Modifier.size(18.dp))
                    }
                    IconButton(
                        onClick = onRefresh,
                        enabled = !state.isRefreshing,
                        modifier = Modifier.size(32.dp)
                    ) {
                        if (state.isRefreshing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh Prices", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // `LazyRow` scrolls stock ticker cards horizontally side-by-side.
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(state.quotes, key = { it.ticker }) { q ->
                    Surface(
                        onClick = onOpenInvest,
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface
                    ) {
                        Column(
                            modifier = Modifier
                                .widthIn(min = 96.dp)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = q.ticker,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = if (q.price > 0.0) currencyFormat.format(q.price) else "--",
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (q.sharesOwned > 0.0) {
                                Text(
                                    text = "${String.format(Locale.US, "%.2f", q.sharesOwned)} sh • ${currencyFormat.format(q.marketValue)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (q.gainLoss >= 0) ColorIncome else ColorExpense
                                )
                            } else {
                                Text(
                                    text = "Watchlist",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddTickerDialog) {
        var tickerText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddTickerDialog = false },
            title = { Text("Add Stock / ETF Ticker", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = tickerText,
                    onValueChange = { tickerText = it.uppercase() },
                    label = { Text("Symbol (e.g. NVDA, VTI, AAPL)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (tickerText.isNotBlank()) {
                            onAddTicker(tickerText)
                            showAddTickerDialog = false
                        }
                    }
                ) {
                    Text("Add")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddTickerDialog = false }) { Text("Cancel") }
            }
        )
    }
}

/**
 * Full-width card showing Month-End Buffer, Monthly Surplus, and 5-Yr / 10-Yr projected wealth
 * in a 2x2 grid of `ProjectionMiniTile` boxes.
 */
@Composable
fun ProjectedValuesHomeCard(
    state: ProjectedValuesState,
    currencyFormat: NumberFormat,
    onOpenInvest: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onOpenInvest,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
        )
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoGraph,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Projected Values & Growth",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                }
                Text(
                    text = "${String.format(Locale.US, "%.0f", state.assumedRatePercent)}% avg/yr",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ProjectionMiniTile(
                    label = "Month-End Buffer",
                    value = currencyFormat.format(state.projectedEndOfMonthBuffer),
                    valueColor = if (state.projectedEndOfMonthBuffer >= 0.0) ColorIncome else ColorExpense,
                    modifier = Modifier.weight(1f)
                )
                ProjectionMiniTile(
                    label = "Monthly Surplus",
                    value = currencyFormat.format(state.projectedMonthlySurplus),
                    valueColor = if (state.projectedMonthlySurplus >= 0.0) ColorIncome else ColorExpense,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ProjectionMiniTile(
                    label = "5-Yr Projected",
                    value = currencyFormat.format(state.projected5YearWealth),
                    valueColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                ProjectionMiniTile(
                    label = "10-Yr Projected",
                    value = currencyFormat.format(state.projected10YearWealth),
                    valueColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/** Small rounded metric box used inside `ProjectedValuesHomeCard` (label above bold number). */
@Composable
private fun ProjectionMiniTile(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontFeatureSettings = "tnum"
                ),
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Full-width Debt Payoff Focus card showing total debt balance, combined minimum monthly
 * payments, and the highest-APR debt target to pay off first.
 */
@Composable
fun DebtFocusHomeCard(
    debts: List<Debt>,
    totalDebt: Double,
    currencyFormat: NumberFormat,
    onNavigateToDebts: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeDebts = debts.filter { it.currentBalance > 0.0 }
    val highestApr = activeDebts.maxByOrNull { it.apr }
    val totalMins = activeDebts.sumOf { it.minimumPayment }

    Card(
        onClick = onNavigateToDebts,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.CreditCard, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Text("Debt Payoff Focus", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                }
                Text("${activeDebts.size} active", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Text(
                    text = currencyFormat.format(totalDebt),
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                    color = if (totalDebt > 0) ColorExpense else ColorIncome
                )
                Text(
                    text = "Min: ${currencyFormat.format(totalMins)}/mo",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (highestApr != null) {
                Text(
                    text = "Top APR Target: ${highestApr.name} (${String.format(Locale.US, "%.1f", highestApr.apr * 100.0)}% APR)",
                    style = MaterialTheme.typography.labelSmall,
                    color = ColorExpense
                )
            }
        }
    }
}

/**
 * Full-width Work Travel & Per Diem card showing days out, per-diem/bonus earnings, refundable
 * expenses due, an expandable "Pinned Vault Codes" drawer with one-tap Copy, and a "Snap Receipt" button.
 */
@Composable
fun WorkTravelHomeCard(
    summary: TravelDashboardSummary,
    pinnedInfos: List<TravelInfoRecordEntity>,
    currencyFormat: NumberFormat,
    onOpenTravel: () -> Unit,
    onSnapReceipt: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val totalPendingRefund = summary.pendingReimbursementTotal + summary.submittedReimbursementTotal
    var showPinnedVault by remember { mutableStateOf(false) }

    Card(
        onClick = onOpenTravel,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        )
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.FlightTakeoff, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Text("Work Travel & Per Diem", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                }
                Text(
                    text = "${summary.activeDaysOutTotal} days out",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Per Diem & Bonus", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = "+${currencyFormat.format(summary.activeExtraIncomeTotal)}",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                        color = ColorIncome
                    )
                }
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Text("Refundable Due", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = currencyFormat.format(totalPendingRefund),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                        color = if (totalPendingRefund > 0) ColorWarning else MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            if (pinnedInfos.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showPinnedVault = !showPinnedVault }
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Pinned Vault Codes (${pinnedInfos.size})",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Icon(
                        imageVector = if (showPinnedVault) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (showPinnedVault) "Collapse vault codes" else "Expand vault codes",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (showPinnedVault) {
                    pinnedInfos.take(2).forEach { info ->
                        val primaryCopy = info.confirmationCode.ifBlank { info.ticketNumber }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = listOf(info.providerName, info.title).filter { it.isNotBlank() }.distinct().joinToString(" • "),
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val detailText = listOfNotNull(
                                        info.confirmationCode.takeIf { it.isNotBlank() }?.let { "Conf: $it" },
                                        info.ticketNumber.takeIf { it.isNotBlank() }?.let { "Tkt/ID: $it" },
                                        info.travelDateText.takeIf { it.isNotBlank() }
                                    ).joinToString(" • ")
                                    if (detailText.isNotBlank()) {
                                        Text(
                                            text = detailText,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (primaryCopy.isNotBlank()) {
                                    TextButton(
                                        onClick = { copyToClipboard(context, "Travel Code", primaryCopy) },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Copy", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = if (onSnapReceipt != null) Arrangement.SpaceBetween else Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onSnapReceipt != null) {
                    FilledTonalButton(
                        onClick = onSnapReceipt,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhotoCamera,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Snap Receipt", style = MaterialTheme.typography.labelSmall)
                    }
                }
                Text(
                    text = "Open Travel & Vault →",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

/**
 * Full-width Work Time Clock card showing your current shift status, punch times, hours worked
 * today and this cycle, synced W1/W2 target hours, a primary shift-punch button, and Reset Shift.
 */
@Composable
fun WorkTimeClockHomeCard(
    state: HomeTimeClockState,
    onPunchShift: () -> Unit,
    onResetActiveShift: () -> Unit,
    onOpenCashFlow: () -> Unit,
    modifier: Modifier = Modifier
) {
    val status = ShiftStatus.fromString(state.activeShift?.status)
    val semColors = MaterialTheme.financeColors
    val haptic = LocalHapticFeedback.current
    var showClockOutConfirm by remember { mutableStateOf(false) }
    var showResetShiftConfirm by remember { mutableStateOf(false) }

    val timeFmt = remember { DateTimeFormatter.ofPattern("h:mm a", Locale.US) }
    fun fmtTs(millis: Long?): String = millis?.let {
        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalTime().format(timeFmt)
    } ?: "--"

    val (buttonLabel, buttonColor, badgeColor) = when (status) {
        ShiftStatus.CLOCKED_OUT -> Triple("Punch In", MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.outline)
        ShiftStatus.WORKING -> Triple("Start Lunch", semColors.warning, semColors.income)
        ShiftStatus.ON_LUNCH -> Triple("End Lunch", semColors.income, semColors.warning)
        ShiftStatus.POST_LUNCH -> Triple("Clock Out", semColors.expense, semColors.income)
    }

    val punchSummary = when (status) {
        ShiftStatus.CLOCKED_OUT ->
            state.latestShift?.clockOutTime?.let { "Last out: ${fmtTs(it)}" } ?: "Ready to clock in"
        ShiftStatus.WORKING -> "In: ${fmtTs(state.activeShift?.clockInTime)}"
        ShiftStatus.ON_LUNCH -> "In: ${fmtTs(state.activeShift?.clockInTime)} • Lunch: ${fmtTs(state.activeShift?.lunchOutTime)}"
        ShiftStatus.POST_LUNCH -> "In: ${fmtTs(state.activeShift?.clockInTime)} • Back: ${fmtTs(state.activeShift?.lunchInTime)}"
    }

    Card(
        onClick = onOpenCashFlow,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        )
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AccessTime,
                        contentDescription = null,
                        tint = buttonColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Work Time Clock",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = badgeColor.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = status.displayLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = badgeColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = punchSummary,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = buildString {
                            append(
                                String.format(
                                    Locale.US,
                                    "Today: %.2fh • Cycle: %.2fh • OT: %.1fh",
                                    state.todayWorkedHours,
                                    state.cycleWorkedHours,
                                    state.overtimeHours
                                )
                            )
                            if (state.sickHours > 0.0) {
                                append(String.format(Locale.US, " • Sick/Vac: %.1fh", state.sickHours))
                            }
                            if (state.holidayHours > 0.0) {
                                append(String.format(Locale.US, " • Hol: %.1fh", state.holidayHours))
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (state.overtimeHours > 0.0) semColors.income else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = buildString {
                            append(
                                if (state.isWeeklySchedule) {
                                    String.format(Locale.US, "Synced W1: %.1fh", state.week1Hours)
                                } else {
                                    String.format(Locale.US, "W1 %.1fh • W2 %.1fh (Wk %d)", state.week1Hours, state.week2Hours, state.currentWeekNumber)
                                }
                            )
                            if (state.workPeriodLabel.isNotBlank()) {
                                append(" • ${state.workPeriodLabel}")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        if (status == ShiftStatus.POST_LUNCH) {
                            showClockOutConfirm = true
                        } else {
                            onPunchShift()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = buttonColor),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = buttonLabel,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (state.activeShift != null) {
                    TextButton(
                        onClick = { showResetShiftConfirm = true },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = semColors.expense)
                    ) {
                        Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Reset Shift", style = MaterialTheme.typography.labelSmall)
                    }
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }
                Text(
                    text = "Edit Punches & Paycheck →",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary
                )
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
                TextButton(onClick = { showClockOutConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showResetShiftConfirm) {
        AlertDialog(
            onDismissRequest = { showResetShiftConfirm = false },
            title = { Text("Reset Active Shift?") },
            text = { Text("Discard the current active clock-in without logging worked hours?") },
            confirmButton = {
                Button(
                    onClick = {
                        showResetShiftConfirm = false
                        onResetActiveShift()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = semColors.expense)
                ) {
                    Text("Reset Shift")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetShiftConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

/**
 * Slide-up `ModalBottomSheet` opened by tapping "Modules" on Home.
 * Lets the user:
 * - Reorder or hide active Home modules (`On Your Home Screen`).
 * - Add hidden modules back (`Available to Add`).
 * - Pin any of the 6 live Android home-screen widgets directly to their phone launcher.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeModulesCustomizeSheet(
    activeModules: List<HomeModuleType>,
    onAddModule: (HomeModuleType) -> Unit,
    onRemoveModule: (HomeModuleType) -> Unit,
    onMoveUp: (HomeModuleType) -> Unit,
    onMoveDown: (HomeModuleType) -> Unit,
    onResetDefaults: () -> Unit,
    onDismiss: () -> Unit,
    onStartReorderMode: (() -> Unit)? = null
) {
    // Only show modules in "Available to Add" that aren't already on the Home screen.
    val availableToAdd = HomeModuleType.entries.filterNot { activeModules.contains(it) }
    var showResetModulesConfirm by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Customize Home Modules",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "Long-press any Bento tile (~1s) or tap Reorder below to arrange.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onStartReorderMode != null) {
                        TextButton(onClick = {
                            onDismiss()
                            onStartReorderMode()
                        }) {
                            Text("Reorder")
                        }
                    }
                    TextButton(onClick = { showResetModulesConfirm = true }) {
                        Text("Reset")
                    }
                    Button(
                        onClick = onDismiss,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Text("Done", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Text(
                        text = "On Your Home Screen (${activeModules.size})",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                items(activeModules, key = { "active_${it.name}" }) { module ->
                    val idx = activeModules.indexOf(module)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(module.title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold))
                                Text(module.description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { onMoveUp(module) },
                                    enabled = idx > 0,
                                    modifier = Modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp)
                                ) {
                                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Move Up")
                                }
                                IconButton(
                                    onClick = { onMoveDown(module) },
                                    enabled = idx < activeModules.lastIndex,
                                    modifier = Modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp)
                                ) {
                                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Move Down")
                                }
                                IconButton(
                                    onClick = { onRemoveModule(module) },
                                    modifier = Modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp)
                                ) {
                                    Icon(Icons.Default.RemoveCircleOutline, contentDescription = "Remove", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }

                if (availableToAdd.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Available to Add (${availableToAdd.size})",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }

                    items(availableToAdd, key = { "avail_${it.name}" }) { module ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 1.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(module.title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold))
                                    Text(module.description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                FilledTonalButton(
                                    onClick = { onAddModule(module) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(32.dp)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Add", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }

                item {
                    val context = LocalContext.current
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Android Home Screen Widgets",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Pin live widgets directly to your phone's home screen:",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))

                    val widgetSpecs = listOf(
                        Triple("Work Time Clock (3x2)", "4-state Punch In, Lunch & Clock Out + synced hours", TimeClockWidgetProvider::class.java),
                        Triple("Overview (4x2)", "Buffer, Safe-to-Spend, Bills & Stocks", FinanceOverviewWidgetProvider::class.java),
                        Triple("Cash Buffer & Money", "Live checking buffer + net delta", MoneyBufferWidgetProvider::class.java),
                        Triple("Safe to Spend", "Remaining cushion, pace & days left", SafeToSpendWidgetProvider::class.java),
                        Triple("Bills This Paycheck", "Upcoming bills due this check", BillsThisCheckWidgetProvider::class.java),
                        Triple("Stocks & Projected Values", "Live prices + 5Y / 10Y projections", StocksProjectionsWidgetProvider::class.java)
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        widgetSpecs.forEach { (name, desc, cls) ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(name, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold))
                                        Text(desc, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                                val mgr = AppWidgetManager.getInstance(context)
                                                if (mgr != null && mgr.isRequestPinAppWidgetSupported) {
                                                    val requested = mgr.requestPinAppWidget(ComponentName(context, cls), null, null)
                                                    if (!requested) {
                                                        Toast.makeText(context, "Long-press your home screen and select Widgets → FinanceHome", Toast.LENGTH_LONG).show()
                                                    }
                                                } else {
                                                    Toast.makeText(context, "Long-press your home screen and select Widgets → FinanceHome", Toast.LENGTH_LONG).show()
                                                }
                                            } else {
                                                Toast.makeText(context, "Long-press your home screen and select Widgets → FinanceHome", Toast.LENGTH_LONG).show()
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                        modifier = Modifier.height(30.dp)
                                    ) {
                                        Icon(Icons.Default.Widgets, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Pin", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showResetModulesConfirm) {
        AlertDialog(
            onDismissRequest = { showResetModulesConfirm = false },
            title = { Text("Reset Home Modules?") },
            text = { Text("Restore the default Home dashboard layout and module order?") },
            confirmButton = {
                Button(onClick = {
                    showResetModulesConfirm = false
                    onResetDefaults()
                }) {
                    Text("Reset")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetModulesConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

/**
 * Detects a sustained finger hold (~850ms) on the top header zone (`headerZonePx`) of any
 * module card—even when inner Cards or buttons handle taps—without blocking normal short taps
 * or vertical scrolling.
 */
fun Modifier.detectModuleLongPress(
    enabled: Boolean,
    onLongPress: () -> Unit
): Modifier {
    if (!enabled) return this
    return this.pointerInput(enabled) {
        val touchSlop = viewConfiguration.touchSlop
        val headerZonePx = 64.dp.toPx()
        val longPressTimeoutMs = (viewConfiguration.longPressTimeoutMillis + 350L).coerceAtLeast(850L)
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // Only trigger long-press reorder from the top header strip so inner content scrolls/taps cleanly.
            if (down.position.y > headerZonePx) return@awaitEachGesture
            var cancelled = false
            val expired = withTimeoutOrNull(longPressTimeoutMs) {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                    if (change == null || change.changedToUpIgnoreConsumed()) {
                        cancelled = true
                        break
                    }
                    // If the user's finger moves farther than touchSlop, they are scrolling, not holding.
                    if ((change.position - down.position).getDistance() > touchSlop) {
                        cancelled = true
                        break
                    }
                }
            }
            if (expired == null && !cancelled) {
                onLongPress()
            }
        }
    }
}

/**
 * Wrapper used around each module card on Home.
 * - When `isReorderMode` is `false`, it simply listens for a long-press to enter reorder mode.
 * - When `isReorderMode` is `true`, it draws a highlighted border and a top bar with a draggable
 *   handle (`≡`), Up/Down arrow buttons, and a Hide (`X`) button.
 */
@Composable
fun ReorderableModuleContainer(
    moduleType: HomeModuleType,
    isReorderMode: Boolean,
    isDragging: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onEnterReorderMode: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
    onDragStart: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    if (!isReorderMode) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .detectModuleLongPress(enabled = true, onLongPress = onEnterReorderMode)
        ) {
            content()
        }
        return
    }

    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnDragDelta by rememberUpdatedState(onDragDelta)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(
            width = if (isDragging) 2.dp else 1.5.dp,
            color = MaterialTheme.colorScheme.primary.copy(alpha = if (isDragging) 1f else 0.55f)
        ),
        shadowElevation = if (isDragging) 8.dp else 0.dp,
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .pointerInput(moduleType) {
                            detectVerticalDragGestures(
                                onDragStart = { currentOnDragStart() },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    currentOnDragDelta(dragAmount)
                                },
                                onDragEnd = { currentOnDragEnd() },
                                onDragCancel = { currentOnDragEnd() }
                            )
                        }
                ) {
                    Icon(
                        imageVector = Icons.Default.DragHandle,
                        contentDescription = "Drag to reorder ${moduleType.title}",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = moduleType.title,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onMoveUp,
                        enabled = canMoveUp,
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            Icons.Default.KeyboardArrowUp,
                            contentDescription = "Move ${moduleType.title} up",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onMoveDown,
                        enabled = canMoveDown,
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            Icons.Default.KeyboardArrowDown,
                            contentDescription = "Move ${moduleType.title} down",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onRemove,
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Hide ${moduleType.title}",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Box(modifier = Modifier.padding(6.dp)) {
                content()
            }
        }
    }
}
