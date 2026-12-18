/**
 * ============================================================================
 * SafeToSpendBreakdownSheet.kt — Step-by-Step Safe-to-Spend Formula Sheet
 * ============================================================================
 *
 * WHAT THIS FILE IS IN EVERYDAY TERMS:
 * When you tap the big "Safe to Spend" Hero card, this bottom sheet slides up
 * to explain *exactly* how that number was calculated, line by line:
 *   Starting Cushion + Expected Deposit - Fixed Obligations Reserve - Discretionary Spending = Safe-to-Spend
 * Beneath the math formula, it also shows:
 * - Bills Remaining & Buffer Targets (with checkable due bills/debts and any
 *   upcoming 3-paycheck bonus months).
 * - Cycle Spending Breakdown (Fixed vs Discretionary vs excluded Work Refunds,
 *   plus the 8 most recent transactions in the window).
 * - A plain-English guardrail note explaining why paying a budgeted bill does
 *   not double-count against your Safe-to-Spend cash.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Opened by `CashFlowScreen` whenever `showSafeToSpendBreakdown` is true.
 * - Displays `CycleFinancialSummary`, `SafeToSpendStatus`, and
 *   `PaycheckBreakdown` supplied by `DebtsViewModel`.
 * - Forwards taps (`onToggleObligationPaid`, `onTransactionClick`,
 *   `onConfigureThreshold`, `onEditPaycheck`) back to `CashFlowScreen` ->
 *   `DebtsViewModel`.
 *
 * SAFE FOR BEGINNERS TO EDIT:
 * - Equation text, step descriptions, guardrail explanation text, padding,
 *   spacing, and `take(8)` (how many recent transactions to preview).
 *
 * LEAVE ALONE UNLESS YOU KNOW KOTLIN/COMPOSE:
 * - The `allWindowTxs` sorting/grouping logic and callback parameters.
 * ============================================================================
 */
package com.example.financehome.ui.cashflow

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionType
import com.example.financehome.domain.CycleFinancialSummary
import com.example.financehome.domain.ObligationType
import com.example.financehome.domain.PaycheckBreakdown
import com.example.financehome.domain.SafeToSpendAlertLevel
import com.example.financehome.domain.SafeToSpendStatus
import com.example.financehome.domain.SpendingAlertConfig
import com.example.financehome.domain.UpcomingObligationItem
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import com.example.financehome.ui.theme.ColorWarning
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

/**
 * Modal bottom sheet showing the complete Safe-to-Spend math equation, itemized
 * unpaid bills/debts, recent window transactions, and quick-jump buttons to
 * edit Pay Schedule or Buffer Alert Thresholds.
 *
 * Inputs:
 * - [summary], [status], [breakdown]: Pre-calculated cash flow figures from `DebtsViewModel`.
 * - [spendingAlertConfig]: Used to display the effective buffer target floor.
 * - [travelExtraIncluded]: Travel/per-diem dollars included in Expected Deposit.
 * - [onTransactionClick], [onToggleObligationPaid], [onConfigureThreshold],
 *   [onEditPaycheck]: Action callbacks routed through `CashFlowScreen`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SafeToSpendBreakdownSheet(
    summary: CycleFinancialSummary,
    status: SafeToSpendStatus,
    currencyFormat: NumberFormat,
    onDismiss: () -> Unit,
    breakdown: PaycheckBreakdown? = null,
    spendingAlertConfig: SpendingAlertConfig? = null,
    travelExtraIncluded: Double = 0.0,
    onTransactionClick: (Transaction) -> Unit = {},
    onToggleObligationPaid: (UpcomingObligationItem) -> Unit = {},
    onConfigureThreshold: (() -> Unit)? = null,
    onEditPaycheck: (() -> Unit)? = null
) {
    // Combine Fixed, Discretionary, and Refundable Work transactions into one
    // newest-first list so the "Recent Window Transactions" section can display them.
    val allWindowTxs = remember(
        summary.fixedTransactions,
        summary.discretionaryTransactions,
        summary.reimbursableTransactions
    ) {
        (summary.fixedTransactions.map { it to "Fixed" } +
            summary.discretionaryTransactions.map { it to "Discretionary" } +
            summary.reimbursableTransactions.map { it to "Refundable Work" })
            .sortedByDescending { it.first.timestampMillis }
    }
    val dateFormat = remember { SimpleDateFormat("MMM d", Locale.US) }
    val obligationDtf = remember { DateTimeFormatter.ofPattern("MMM d", Locale.US) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Paycheck & Safe-to-Spend Breakdown",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = summary.windowLabel.ifBlank { "Active Pay Cycle" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (breakdown?.fundedFromPayDate != null && breakdown.fundedFromTakeHomePay != null) {
                        val dtfHdr = remember { DateTimeFormatter.ofPattern("MMM d", Locale.US) }
                        Text(
                            text = "Funded by ${breakdown.fundedFromPayDate.format(dtfHdr)} check (${currencyFormat.format(breakdown.fundedFromTakeHomePay)})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onEditPaycheck != null) {
                        IconButton(onClick = onEditPaycheck) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit Pay Schedule")
                        }
                    }
                    if (onConfigureThreshold != null) {
                        IconButton(onClick = onConfigureThreshold) {
                            Icon(Icons.Default.Tune, contentDescription = "Configure Buffer Threshold")
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }
            }

            // Formula Hero Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "THE BUDGET EQUATION",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.sp),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Initial Cushion + Expected Deposit - Fixed Obligations - Discretionary Spending = Safe-to-Spend",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace
                        ),
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            // Step-by-Step Breakdown List
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FormulaStepRow(
                        icon = Icons.Default.AccountBalanceWallet,
                        label = "Starting Cushion",
                        description = "Rollover cash buffer from prior cycle",
                        amount = currencyFormat.format(summary.initialCushion),
                        color = ColorIncome,
                        prefix = "+"
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                    val fundedDate = breakdown?.fundedFromPayDate
                    val fundedPay = breakdown?.fundedFromTakeHomePay
                    val displayTravel = if (fundedDate != null && fundedPay != null) {
                        breakdown.fundedFromTravelExtra
                    } else {
                        travelExtraIncluded
                    }
                    FormulaStepRow(
                        icon = Icons.Default.Payments,
                        label = if (fundedDate != null && fundedPay != null) {
                            "Current Cycle Check (${fundedDate.format(obligationDtf)})"
                        } else {
                            "Expected Deposit"
                        },
                        description = if (displayTravel > 0.01) {
                            "Net deposit incl. ${currencyFormat.format(displayTravel)} travel (per diem tax-free)"
                        } else {
                            "Net deposit funding this spending window"
                        },
                        amount = currencyFormat.format(summary.expectedDeposit),
                        color = MaterialTheme.colorScheme.primary,
                        prefix = "+"
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                    FormulaStepRow(
                        icon = Icons.Default.Receipt,
                        label = "Fixed Obligations Reserve",
                        description = "Protected funds reserved for bills, rent, & loan minimums",
                        amount = currencyFormat.format(summary.fixedObligationsTotal),
                        color = MaterialTheme.colorScheme.outline,
                        prefix = "-"
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                    val targetCushion = if (summary.allocatedCushion > 0.0) summary.allocatedCushion else summary.initialCushion
                    FormulaStepRow(
                        icon = Icons.Default.ShoppingCart,
                        label = "Discretionary Spending",
                        description = "Debits spent this cycle minus refunds (food, shopping, dining)",
                        amount = currencyFormat.format(summary.discretionarySpent),
                        color = if (targetCushion > 0 && summary.discretionarySpent > targetCushion) ColorExpense else ColorWarning,
                        prefix = "-"
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), thickness = 2.dp)

                    // Result Row
                    val resultColor = when (summary.alertLevel) {
                        SafeToSpendAlertLevel.DEFICIT_STOP -> MaterialTheme.colorScheme.error
                        SafeToSpendAlertLevel.LOW_WARNING -> ColorWarning
                        SafeToSpendAlertLevel.HEALTHY -> ColorIncome
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "= Remaining Safe-to-Spend",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (summary.daysRemaining > 0 && summary.remainingSafeToSpend > 0) {
                                Text(
                                    text = "${currencyFormat.format(summary.dailyPace)}/day for ${summary.daysRemaining} days left",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Text(
                            text = currencyFormat.format(summary.remainingSafeToSpend),
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                            color = resultColor
                        )
                    }
                }
            }

            // Bills Remaining & Buffer Targets
            if (breakdown != null) {
                val lowFloor = spendingAlertConfig?.lowCushionThreshold ?: status.lowThreshold
                val bufferTarget = maxOf(breakdown.recommendedBuffer, lowFloor)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Bills Remaining & Buffer Targets",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            BreakdownPillTile(
                                label = "Unpaid Bills",
                                value = currencyFormat.format(breakdown.unpaidWindowObligationsTotal),
                                sub = "Bills ${currencyFormat.format(breakdown.unpaidWindowBillsTotal)} • Debt ${currencyFormat.format(breakdown.unpaidWindowDebtsTotal)}",
                                modifier = Modifier.weight(1f)
                            )
                            BreakdownPillTile(
                                label = "Buffer Target",
                                value = currencyFormat.format(bufferTarget),
                                sub = "Steady reserve ${currencyFormat.format(breakdown.perPaycheckReserve)}",
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (breakdown.obligationsDueInPeriod.isNotEmpty()) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            Text(
                                text = "Due This Pay Cycle (${breakdown.obligationsDueInPeriod.size})",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.primary
                            )
                            breakdown.obligationsDueInPeriod.forEach { item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surface)
                                        .clickable { onToggleObligationPaid(item) }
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
                                            Text(
                                                text = item.name,
                                                style = MaterialTheme.typography.bodySmall.copy(
                                                    fontWeight = FontWeight.SemiBold,
                                                    textDecoration = if (item.isPaid) TextDecoration.LineThrough else null
                                                ),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${if (item.type == ObligationType.BILL) "Bill" else "Debt"} • Due ${item.dueDate.format(obligationDtf)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Text(
                                        text = currencyFormat.format(item.amount),
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold)
                                    )
                                }
                            }
                        }

                        if (breakdown.threePaycheckMonths.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "3-Paycheck Bonus Months: ${breakdown.threePaycheckMonths.joinToString(", ")}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Cycle Window Spending & Itemized Transactions
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Cycle Spending Breakdown",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BreakdownPillTile(
                            label = "Fixed Spent",
                            value = currencyFormat.format(summary.fixedSpent),
                            sub = "${summary.fixedTransactions.size} tx",
                            modifier = Modifier.weight(1f)
                        )
                        BreakdownPillTile(
                            label = "Discretionary",
                            value = currencyFormat.format(summary.discretionarySpent),
                            sub = "${summary.discretionaryTransactions.size} tx",
                            modifier = Modifier.weight(1f)
                        )
                        if (summary.reimbursableTotal > 0.0 || summary.reimbursableTransactions.isNotEmpty()) {
                            BreakdownPillTile(
                                label = "Work Refund",
                                value = currencyFormat.format(summary.reimbursableTotal),
                                sub = "Excluded",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    if (allWindowTxs.isNotEmpty()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Text(
                            text = "Recent Window Transactions (${allWindowTxs.size})",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary
                        )
                        allWindowTxs.take(8).forEach { (tx, bucket) ->
                            val isCredit = tx.type == TransactionType.CREDIT
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surface)
                                    .clickable {
                                        onDismiss()
                                        onTransactionClick(tx)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = tx.merchant,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "$bucket • ${dateFormat.format(Date(tx.timestampMillis))}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = "${if (isCredit) "+" else "-"}${currencyFormat.format(tx.amount)}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (isCredit) ColorIncome else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            // Explanatory Guardrail Note
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Why Fixed Bills Don't Drain Your Cushion: Your fixed recurring obligations (bills, rent, debts) are budgeted into the reserve upfront. When you pay a bill, it is fulfilled from this reserve—preventing paid bills from double-counting against your discretionary spending money.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }
    }
}

/**
 * Compact white summary tile used inside [SafeToSpendBreakdownSheet] (e.g., "Unpaid Bills",
 * "Buffer Target", "Fixed Spent", "Discretionary", "Work Refund").
 */
@Composable
private fun BreakdownPillTile(
    label: String,
    value: String,
    sub: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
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
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = MaterialTheme.colorScheme.outline,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Draws one row of the step-by-step budget equation (icon, title, explanation, and
 * signed dollar amount like "+$1,800.00" or "-$450.00").
 */
@Composable
private fun FormulaStepRow(
    icon: ImageVector,
    label: String,
    description: String,
    amount: String,
    color: Color,
    prefix: String
) {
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
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(20.dp)
            )
            Column {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Text(
            text = "$prefix$amount",
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
            color = color
        )
    }
}

