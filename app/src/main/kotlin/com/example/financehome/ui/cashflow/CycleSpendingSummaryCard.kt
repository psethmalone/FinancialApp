/**
 * ============================================================================
 * CycleSpendingSummaryCard.kt — Window Spending vs. Refundable Work Expenses
 * ============================================================================
 *
 * WHAT THIS FILE IS IN EVERYDAY TERMS:
 * This card shows all money spent during the currently selected date window
 * ("Pay Period", "Calendar Month", or "Custom Range") split into three clear
 * buckets:
 * 1. Fixed: Rent, bills, and debt payments paid out of your fixed reserve.
 * 2. Discretionary: Everyday spending like groceries, dining, and shopping,
 *    compared against your target cushion.
 * 3. Refundable Work: Company/reimbursable expenses (like hotels or flights
 *    that your employer pays back), shown in its own callout strip and
 *    excluded from your Safe-to-Spend math so work travel doesn't falsely
 *    shrink your personal spending budget.
 *
 * It also shows a quick 3-item preview of recent transactions (tappable to
 * edit), a button to open a full-list bottom sheet if there are more than 3,
 * and an inline "Deposit - Fixed - Spent = Safe" formula bar at the bottom.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Receives `CycleFinancialSummary` calculated in `DebtsViewModel`.
 * - Sends `onTransactionClick`, `onSwitchToMonthView`, and `onLogTransaction`
 *   taps back to the parent screen.
 *
 * SAFE FOR BEGINNERS TO EDIT:
 * - Card titles, helper descriptions ("Excluded from Safe-to-Spend",
 *   "WINDOW PREVIEW (TAP TO EDIT)"), spacing, padding, and bucket colors.
 *
 * LEAVE ALONE UNLESS YOU KNOW KOTLIN/COMPOSE:
 * - `allWindowTxs` merge/sort logic and `remember(summary.windowLabel)` keys
 *   that reset expand/sheet state when you change date windows.
 * ============================================================================
 */
package com.example.financehome.ui.cashflow

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.WorkOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionType
import com.example.financehome.domain.CycleFilterMode
import com.example.financehome.domain.CycleFinancialSummary
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import com.example.financehome.ui.theme.ColorWarning
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Displays Window Spending totals, Fixed vs. Discretionary comparison cards,
 * Refundable Work expense exclusion strip, recent window transactions preview,
 * an optional full-list bottom sheet, and the inline Safe-to-Spend formula strip.
 *
 * Inputs:
 * - [summary]: Pre-bucketed spending totals and transaction lists for the active
 *   window from `DebtsViewModel`.
 * - [onTransactionClick]: Opens the transaction editor when a row is tapped.
 * - [onSwitchToMonthView], [onLogTransaction]: Quick actions shown when the
 *   active window has 0 transactions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CycleSpendingSummaryCard(
    summary: CycleFinancialSummary,
    currencyFormat: NumberFormat,
    onTransactionClick: (Transaction) -> Unit = {},
    onSwitchToMonthView: (() -> Unit)? = null,
    onLogTransaction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    // Use the allocated cushion if set; otherwise fall back to the starting cushion.
    val targetCushion = if (summary.allocatedCushion > 0.0) summary.allocatedCushion else summary.initialCushion
    val isDiscretionaryOver = summary.discretionarySpent > targetCushion && targetCushion > 0
    val discretionaryAccent = if (isDiscretionaryOver) ColorExpense else ColorWarning

    // Combine Fixed, Discretionary, and Refundable Work transactions into one
    // newest-first list tagged with their bucket name for display.
    val allWindowTxs = remember(summary.fixedTransactions, summary.discretionaryTransactions, summary.reimbursableTransactions) {
        (summary.fixedTransactions.map { it to "Fixed" } +
            summary.discretionaryTransactions.map { it to "Discretionary" } +
            summary.reimbursableTransactions.map { it to "Refundable Work" })
            .sortedByDescending { it.first.timestampMillis }
    }
    // Temporary UI state: whether the preview list is expanded and whether the
    // full "Inspect All" bottom sheet is open (resets if the date window changes).
    var showTransactions by remember(summary.windowLabel) { mutableStateOf(allWindowTxs.isNotEmpty()) }
    var showAllTransactionsSheet by remember(summary.windowLabel) { mutableStateOf(false) }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header with window label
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
                        imageVector = Icons.Default.DateRange,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Window Spending",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                ) {
                    Text(
                        text = summary.mode.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Text(
                text = summary.windowLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Total Spent Hero
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column {
                    Text(
                        text = "Total Spent in Window",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = currencyFormat.format(summary.totalSpent),
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                if (allWindowTxs.isNotEmpty()) {
                    TextButton(
                        onClick = { showTransactions = !showTransactions },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "${allWindowTxs.size} transaction${if (allWindowTxs.size == 1) "" else "s"}",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        Icon(
                            imageVector = if (showTransactions) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                } else {
                    Text(
                        text = "0 transactions",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // Two-Column Breakdown: Fixed vs Discretionary
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Fixed Obligations Pill Card
                Card(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Receipt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Fixed (${summary.fixedTransactions.size})",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Text(
                            text = currencyFormat.format(summary.fixedSpent),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        Text(
                            text = "Rent, bills & debt payments (from reserve)",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.outline,
                            lineHeight = 12.sp
                        )
                    }
                }

                // Discretionary Spending Pill Card
                Card(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isDiscretionaryOver) ColorExpense.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surface
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ShoppingCart,
                                contentDescription = null,
                                tint = discretionaryAccent,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Discretionary (${summary.discretionaryTransactions.size})",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = discretionaryAccent
                            )
                        }

                        Text(
                            text = currencyFormat.format(summary.discretionarySpent),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (isDiscretionaryOver) ColorExpense else MaterialTheme.colorScheme.onSurface
                        )

                        Text(
                            text = if (isDiscretionaryOver) "⚠️ Over cushion (${currencyFormat.format(targetCushion)})"
                            else "Food, dining, shopping vs ${currencyFormat.format(targetCushion)} cushion",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = if (isDiscretionaryOver) ColorExpense else MaterialTheme.colorScheme.outline,
                            lineHeight = 12.sp
                        )
                    }
                }
            }

            // Refundable Work Expenses callout strip when present
            if (summary.reimbursableTransactions.isNotEmpty() || summary.reimbursableTotal > 0.0) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.WorkOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(16.dp)
                            )
                            Column {
                                Text(
                                    text = "Refundable Work (${summary.reimbursableTransactions.size})",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                                Text(
                                    text = "Excluded from Safe-to-Spend",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.75f)
                                )
                            }
                        }
                        Text(
                            text = currencyFormat.format(summary.reimbursableTotal),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }

            // Itemized Window Activity or Empty-Window Guidance
            if (allWindowTxs.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "No transactions recorded in ${summary.windowLabel}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (summary.mode != CycleFilterMode.CALENDAR_MONTH && onSwitchToMonthView != null) {
                                OutlinedButton(
                                    onClick = onSwitchToMonthView,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Month View", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            if (onLogTransaction != null) {
                                FilledTonalButton(
                                    onClick = onLogTransaction,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Log Expense", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            } else {
                AnimatedVisibility(visible = showTransactions) {
                    val dateFormat = remember { SimpleDateFormat("MMM d", Locale.US) }
                    val displayed = allWindowTxs.take(3)
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "WINDOW PREVIEW (TAP TO EDIT)",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.5.sp,
                                    fontSize = 10.sp
                                ),
                                color = MaterialTheme.colorScheme.primary
                            )
                            displayed.forEachIndexed { idx, (tx, bucket) ->
                                val isCredit = tx.type == TransactionType.CREDIT
                                val bucketColor = when (bucket) {
                                    "Fixed" -> MaterialTheme.colorScheme.primary
                                    "Refundable Work" -> MaterialTheme.colorScheme.tertiary
                                    else -> ColorWarning
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { onTransactionClick(tx) }
                                        .padding(vertical = 4.dp, horizontal = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(
                                            text = tx.merchant.ifBlank { tx.category },
                                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = dateFormat.format(Date(tx.timestampMillis)),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.outline
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(4.dp),
                                                color = bucketColor.copy(alpha = 0.14f)
                                            ) {
                                                Text(
                                                    text = bucket,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                                    color = bucketColor,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                            if (tx.category.isNotBlank()) {
                                                Text(
                                                    text = tx.category,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = (if (isCredit) "+" else "-") + currencyFormat.format(tx.amount),
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                        color = if (isCredit) ColorIncome else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                if (idx < displayed.lastIndex) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                                }
                            }
                            if (allWindowTxs.size > 3) {
                                TextButton(
                                    onClick = { showAllTransactionsSheet = true },
                                    modifier = Modifier.align(Alignment.CenterHorizontally),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Icon(Icons.Default.OpenInFull, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Inspect All ${allWindowTxs.size} Window Transactions",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Full-list bottom sheet opened when tapping "Inspect All X Window Transactions".
            if (showAllTransactionsSheet) {
                val dateFormat = remember { SimpleDateFormat("MMM d, h:mm a", Locale.US) }
                ModalBottomSheet(
                    onDismissRequest = { showAllTransactionsSheet = false },
                    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp)
                            .padding(bottom = 32.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "${summary.windowLabel} (${allWindowTxs.size})",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        allWindowTxs.forEach { (tx, bucket) ->
                            val isCredit = tx.type == TransactionType.CREDIT
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        showAllTransactionsSheet = false
                                        onTransactionClick(tx)
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(tx.merchant.ifBlank { tx.category }, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                                        Text(
                                            text = "${dateFormat.format(Date(tx.timestampMillis))} • $bucket • ${tx.category}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = (if (isCredit) "+" else "-") + currencyFormat.format(tx.amount),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                        color = if (isCredit) ColorIncome else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Embedded Safe-to-Spend Formula Strip
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "FORMULA BREAKDOWN",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp,
                            fontSize = 10.sp
                        ),
                        color = MaterialTheme.colorScheme.primary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(horizontalAlignment = Alignment.Start) {
                            Text("Deposit", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.outline)
                            Text(currencyFormat.format(summary.expectedDeposit), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.primary)
                        }
                        Text("–", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Fixed", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.outline)
                            Text(currencyFormat.format(summary.fixedObligationsTotal), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.outline)
                        }
                        Text("–", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Spent", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.outline)
                            Text(currencyFormat.format(summary.discretionarySpent), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = if (summary.discretionarySpent > targetCushion && targetCushion > 0) ColorExpense else ColorWarning)
                        }
                        Text("=", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Safe", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.outline)
                            Text(
                                currencyFormat.format(summary.remainingSafeToSpend),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = if (summary.remainingSafeToSpend >= 0) ColorIncome else ColorExpense
                            )
                        }
                    }
                }
            }
        }
    }
}

