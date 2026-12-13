/**
 * WHAT THIS FILE IS:
 * This file draws the slide-up "Bill Details & Payment History" bottom sheet (`BillDetailBottomSheet`)
 * that opens when you tap any recurring bill card on the Bills & Debt screen, plus two small
 * reusable helper widgets (`DetailStatTile` and `ObligationPaymentHistoryRow`) shared with `DebtDetailScreen`.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Receives a live `BillCycleStatus` and `List<BillPaymentRecord>` computed by `DebtsViewModel`
 *   (via `ObligationInsightsCalculator` from `BillOccurrenceEntity` and `Transaction` rows).
 * - Sends user taps (`onPayBill`, `onTogglePaid`, `onEditBill`, `onDeleteBill`, `onUndoLastPaid`)
 *   back to `DebtsScreen`, which routes them to `DebtsViewModel.onEvent(...)`.
 *
 * SAFE TO EDIT vs. LEAVE ALONE:
 * - SAFE: Date format patterns (`"MMM d, yyyy"`), padding, rounded corner sizes, and explanatory copy.
 * - LEAVE ALONE: Function parameters and the `average()` / `diff` math used to highlight bill spikes.
 */
package com.example.financehome.ui.debts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.data.model.BillRecurrence
import com.example.financehome.domain.BillCycleStatus
import com.example.financehome.domain.BillPaymentRecord
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import com.example.financehome.ui.theme.tabularFigures
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/**
 * Slide-up modal sheet showing full details for one recurring bill ([status]), quick action buttons
 * (Pay Bill, Mark Unpaid, Undo last paid, Edit, Delete), and up to 12 historical payments
 * ([paymentHistory]) so the user can spot utility price creep over time.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BillDetailBottomSheet(
    status: BillCycleStatus,
    paymentHistory: List<BillPaymentRecord>,
    nextPaydayDate: LocalDate,
    currencyFormat: NumberFormat,
    onDismiss: () -> Unit,
    onPayBill: () -> Unit,
    onTogglePaid: () -> Unit,
    onEditBill: () -> Unit,
    onDeleteBill: () -> Unit,
    onUndoLastPaid: (() -> Unit)? = null
) {
    val bill = status.bill
    // remember { ... } creates each DateTimeFormatter once instead of rebuilding it on every screen redraw.
    val fullDateFormatter = remember { DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US) }
    val shortDateFormatter = remember { DateTimeFormatter.ofPattern("MMM d", Locale.US) }
    var showAllPayments by remember(bill.id) { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        // Column stacks all sections vertically inside a scrollable container (`verticalScroll`).
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top Title + Quick Actions (Row places category icon, bill name, and Edit/Delete icons side-by-side)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = categoryIconForBill(bill.category),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = bill.name,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${bill.category} • ${bill.recurrence.displayName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onEditBill) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit Bill")
                    }
                    IconButton(onClick = onDeleteBill) {
                        Icon(
                            Icons.Default.DeleteOutline,
                            contentDescription = "Delete Bill",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            // Summary Card: displays scheduled amount, urgency chip, due date, per-check reserve, and notes
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Scheduled Amount",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = currencyFormat.format(bill.amount),
                                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold)
                                )
                                // Show normalized monthly cost if the bill runs weekly, bi-weekly, or yearly.
                                if (bill.recurrence != BillRecurrence.MONTHLY) {
                                    Text(
                                        text = "(~${currencyFormat.format(status.monthlyEquivalentAmount)}/mo)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(bottom = 4.dp)
                                    )
                                }
                            }
                        }
                        UrgencyStatusChip(
                            urgency = status.urgency,
                            displayDueDate = status.displayDueDate,
                            daysUntilDue = status.daysUntilDue
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    // Three equal-width stat tiles (`weight(1f)` each)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DetailStatTile(
                            label = if (status.isPaidThisCycle) "Next Due" else "Due Date",
                            value = status.nextUpcomingDueDate.format(fullDateFormatter),
                            modifier = Modifier.weight(1f)
                        )
                        DetailStatTile(
                            label = "Per Check",
                            value = currencyFormat.format(status.perPaycheckShare),
                            modifier = Modifier.weight(1f)
                        )
                        DetailStatTile(
                            label = "Payment Mode",
                            value = if (bill.isAutoPay) "Auto-Pay" else "Manual",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Callout banner when this bill falls due before the user's next paycheck arrives
                    if (status.isDueBeforeNextPaycheck) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    Icons.Default.Schedule,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Due before your ${nextPaydayDate.format(shortDateFormatter)} payday",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                        }
                    }

                    if (!bill.notes.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.Notes,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = bill.notes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Action Buttons: shows "Mark Unpaid" if already paid, or "Pay Bill" (+ optional Undo for weekly/bi-weekly)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (status.isPaidThisCycle) {
                    FilledTonalButton(
                        onClick = onTogglePaid,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Mark Unpaid")
                    }
                } else {
                    Button(
                        onClick = onPayBill,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.Payment, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Pay Bill")
                    }
                    if (status.lastSettledDate != null && onUndoLastPaid != null) {
                        FilledTonalButton(
                            onClick = onUndoLastPaid,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Undo ${status.lastSettledDate.format(shortDateFormatter)}", maxLines = 1, softWrap = false)
                        }
                    }
                }
                OutlinedButton(
                    onClick = onEditBill,
                    modifier = Modifier.weight(0.75f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Edit")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            // Payment History & Variance: compares historical average payment vs. the budgeted bill amount
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Payment History (${paymentHistory.size})",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                )
                if (paymentHistory.isNotEmpty()) {
                    val avg = paymentHistory.map { it.amount }.average()
                    val avgDiff = avg - bill.amount
                    // Red if average exceeds budgeted by > $0.50, green if under by > $0.50.
                    val diffColor = when {
                        avgDiff > 0.5 -> ColorExpense
                        avgDiff < -0.5 -> ColorIncome
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Text(
                        text = "Avg ${currencyFormat.format(avg)}",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = diffColor
                    )
                }
            }

            if (paymentHistory.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No logged payments yet. Paying a bill records a linked Cash Flow transaction here so you can track utility swings and subscription increases.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                val totalTracked = paymentHistory.sumOf { it.amount }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Total Tracked",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = currencyFormat.format(totalTracked),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold).tabularFigures()
                        )
                    }
                }

                // Show the 12 most recent payments by default, with a toggle to view older entries.
                val displayedPayments = if (showAllPayments) paymentHistory else paymentHistory.take(12)
                displayedPayments.forEach { record ->
                    ObligationPaymentHistoryRow(
                        record = record,
                        referenceAmount = bill.amount,
                        currencyFormat = currencyFormat,
                        dateFormatter = fullDateFormatter
                    )
                }
                if (paymentHistory.size > 12) {
                    TextButton(
                        onClick = { showAllPayments = !showAllPayments },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (showAllPayments) "Show Less" else "Show All (${paymentHistory.size})")
                    }
                }
            }
        }
    }
}

/**
 * Small stat tile used inside both `BillDetailBottomSheet` and `DebtDetailScreen` to show
 * a tiny uppercase-style [label] above a bold [value] (optionally tinted with [valueColor]).
 */
@Composable
fun DetailStatTile(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                color = valueColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Shared row displaying one historical payment ([record]) for either a bill or a debt, along
 * with a `+$X` / `-$X` variance label whenever the paid amount differed from [referenceAmount].
 */
@Composable
fun ObligationPaymentHistoryRow(
    record: BillPaymentRecord,
    referenceAmount: Double,
    currencyFormat: NumberFormat,
    dateFormatter: DateTimeFormatter
) {
    val diff = record.amount - referenceAmount
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = record.date.format(dateFormatter),
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold)
            )
            Text(
                text = record.notes?.takeIf { it.isNotBlank() } ?: record.merchant,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = currencyFormat.format(record.amount),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold).tabularFigures(),
                maxLines = 1,
                softWrap = false
            )
            // Only display a variance tag if the difference exceeds 1 cent.
            if (abs(diff) > 0.01) {
                Text(
                    text = (if (diff > 0) "+" else "-") + currencyFormat.format(abs(diff)),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                    color = if (diff > 0) ColorExpense else ColorIncome
                )
            }
        }
    }
}
