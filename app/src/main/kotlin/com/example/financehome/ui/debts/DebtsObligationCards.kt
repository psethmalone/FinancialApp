/**
 * WHAT THIS FILE IS:
 * This file contains the visual "cards" and status chips drawn inside the Bills & Debt screen
 * (`DebtsScreen`)—one card template (`ObligationCardShell`) shared by both recurring bills
 * (`BillCardItem`) and debts (`DebtCardItem`), plus empty-state placeholder cards.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Reads computed status objects (`BillCycleStatus` and `DebtCycleStatus`) produced by
 *   `ObligationInsightsCalculator` inside `DebtsViewModel`.
 * - Sends user taps (checking the paid circle, opening the 3-dot overflow menu, tapping to view
 *   details/history, editing, paying, or deleting) back to `DebtsScreen`, which triggers the
 *   matching `DebtsCashFlowUiEvent` on `DebtsViewModel`.
 *
 * SAFE TO EDIT vs. LEAVE ALONE:
 * - SAFE: Category/debt icons, badge colors, text labels (`"Before Payday"`, `"Auto"`, `"Paid Off"`),
 *   APR color cutoffs (`20.0`, `10.0`), and card corner radii/padding.
 * - LEAVE ALONE: Callback parameters (`onTogglePaid`, `onPayBill`, `onPay`, etc.) and
 *   `isSettledInFull` / `isPaidThisCycle` guard checks so paid-off debts cannot be accidentally paid twice.
 */
package com.example.financehome.ui.debts

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.data.model.BillRecurrence
import com.example.financehome.data.model.DebtType
import com.example.financehome.domain.BillCycleStatus
import com.example.financehome.domain.DebtCycleStatus
import com.example.financehome.domain.DueUrgency
import com.example.financehome.domain.PayoffStrategy
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import com.example.financehome.ui.theme.ColorWarning
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** Picks a Material icon matching a bill's [category] (e.g., Home for Housing, Bolt for Utilities). */
fun categoryIconForBill(category: String): ImageVector {
    return when (category.lowercase(Locale.US)) {
        "housing" -> Icons.Default.Home
        "utilities" -> Icons.Default.Bolt
        "insurance" -> Icons.Default.VerifiedUser
        "phone/internet" -> Icons.Default.Wifi
        "subscriptions" -> Icons.Default.Subscriptions
        else -> Icons.Default.Receipt
    }
}

/** Picks a Material icon matching a debt's [type] (Credit Card, Mortgage, Loan, or Other). */
fun iconForDebtType(type: DebtType): ImageVector {
    return when (type) {
        DebtType.CREDIT_CARD -> Icons.Default.CreditCard
        DebtType.MORTGAGE -> Icons.Default.Home
        DebtType.LOAN -> Icons.Default.AccountBalance
        DebtType.OTHER -> Icons.Default.Payments
    }
}

/**
 * Small color-coded pill showing how urgent a bill or debt minimum is (`Overdue`, `Due Today`,
 * `In Xd`, `Due Date`, or green `Paid`), shared by cards, `BillDetailBottomSheet`, and `DebtDetailScreen`.
 */
@Composable
fun UrgencyStatusChip(
    urgency: DueUrgency,
    displayDueDate: LocalDate,
    daysUntilDue: Long,
    modifier: Modifier = Modifier
) {
    val shortFormatter = remember { DateTimeFormatter.ofPattern("MMM d", Locale.US) }
    val dateLabel = remember(displayDueDate) { displayDueDate.format(shortFormatter) }

    // Map DueUrgency enum to a triple of (display text, background tint, text color).
    val (text, bgColor, textColor) = when (urgency) {
        DueUrgency.OVERDUE -> Triple(
            "Overdue ${-daysUntilDue}d • $dateLabel",
            ColorExpense.copy(alpha = 0.14f),
            ColorExpense
        )
        DueUrgency.DUE_TODAY -> Triple(
            "Due Today • $dateLabel",
            ColorExpense.copy(alpha = 0.14f),
            ColorExpense
        )
        DueUrgency.DUE_SOON -> Triple(
            if (daysUntilDue == 1L) "Tomorrow • $dateLabel" else "In ${daysUntilDue}d • $dateLabel",
            ColorWarning.copy(alpha = 0.18f),
            ColorWarning
        )
        DueUrgency.UPCOMING -> Triple(
            "Due $dateLabel",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
        DueUrgency.PAID -> Triple(
            "Paid • $dateLabel",
            ColorIncome.copy(alpha = 0.14f),
            ColorIncome
        )
    }

    Surface(
        shape = RoundedCornerShape(6.dp),
        color = bgColor,
        modifier = modifier
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
            color = textColor,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

/**
 * Shared visual skeleton used by both `BillCardItem` and `DebtCardItem` so bills and debts share
 * one clean layout: left paid-toggle circle, middle title + wrapping chips + optional body info,
 * right amount + cadence/minimum, and a 3-dot `DropdownMenu`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ObligationCardShell(
    title: String,
    isCompletedVisual: Boolean,
    strikeThroughTitle: Boolean,
    isUrgent: Boolean,
    isPriorityHighlight: Boolean = false,
    checkEnabled: Boolean = true,
    checkContentDescription: String,
    optionsContentDescription: String,
    rightPrimaryText: String,
    rightPrimaryColor: Color,
    rightPrimarySuffix: String? = null,
    rightSecondaryText: String? = null,
    onCardClick: () -> Unit,
    onCheckClick: () -> Unit,
    titleBadges: @Composable RowScope.() -> Unit = {},
    chipRowContent: @Composable FlowRowScope.() -> Unit,
    bodyExtraContent: @Composable ColumnScope.() -> Unit = {},
    menuItemsContent: @Composable ColumnScope.(closeMenu: () -> Unit) -> Unit
) {
    // Remembers whether this card's 3-dot overflow menu is currently open.
    var showMenu by remember { mutableStateOf(false) }

    // Highlight #1 payoff targets in primary color, or overdue/due-today items in red.
    val border = when {
        isPriorityHighlight -> BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
        isUrgent -> BorderStroke(1.dp, ColorExpense.copy(alpha = 0.45f))
        else -> null
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onCardClick),
        shape = RoundedCornerShape(16.dp),
        border = border,
        colors = CardDefaults.cardColors(
            containerColor = if (isCompletedVisual) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f) else MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isCompletedVisual) 0.dp else 1.5.dp)
    ) {
        // Row lays out: [Check Circle] | [Title + Chips + Extra Body] | [Dollar Amount + 3-Dot Menu]
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onCheckClick,
                enabled = checkEnabled,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = if (isCompletedVisual) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                    contentDescription = checkContentDescription,
                    tint = if (isCompletedVisual) ColorIncome else MaterialTheme.colorScheme.outline
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            textDecoration = if (strikeThroughTitle) TextDecoration.LineThrough else TextDecoration.None
                        ),
                        color = if (isCompletedVisual) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    titleBadges()
                }

                // FlowRow automatically wraps badges onto a second line on narrow phones so text never clips.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    content = chipRowContent
                )

                bodyExtraContent()
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 6.dp)
            ) {
                Column(horizontalAlignment = Alignment.End) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = rightPrimaryText,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = rightPrimaryColor
                            ),
                            maxLines = 1,
                            softWrap = false,
                            textAlign = TextAlign.End
                        )
                        if (rightPrimarySuffix != null) {
                            Text(
                                text = rightPrimarySuffix,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 1.dp, bottom = 1.dp)
                            )
                        }
                    }
                    if (rightSecondaryText != null) {
                        Text(
                            text = rightSecondaryText,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                Box {
                    IconButton(
                        onClick = { showMenu = true },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = optionsContentDescription,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        menuItemsContent { showMenu = false }
                    }
                }
            }
        }
    }
}

/**
 * Renders one recurring bill row inside `DebtsScreen` using [ObligationCardShell].
 *
 * - Tapping the card opens `BillDetailBottomSheet` (`onClick`).
 * - Tapping the check circle opens `ConfirmPayBillDialog` (`onPayBill`) when unpaid, or marks
 *   the cycle unpaid (`onTogglePaid`) when already paid.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BillCardItem(
    status: BillCycleStatus,
    currencyFormat: NumberFormat,
    onClick: () -> Unit,
    onTogglePaid: () -> Unit,
    onPayBill: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onUndoLastPaid: (() -> Unit)? = null
) {
    val bill = status.bill
    val isPaid = status.isPaidThisCycle
    val isUrgent = !isPaid && (status.urgency == DueUrgency.OVERDUE || status.urgency == DueUrgency.DUE_TODAY)
    // Append cadence suffix for non-monthly bills (e.g. "$45.00/2wk").
    val cadenceShort = when (bill.recurrence) {
        BillRecurrence.MONTHLY -> null
        BillRecurrence.BI_WEEKLY -> "/2wk"
        BillRecurrence.WEEKLY -> "/wk"
        BillRecurrence.YEARLY -> "/yr"
    }
    val shortFormatter = remember { DateTimeFormatter.ofPattern("MMM d", Locale.US) }

    // Build an optional single-line subtitle showing last paid date (for weekly/bi-weekly) and notes.
    val subline = buildString {
        if ((bill.recurrence == BillRecurrence.WEEKLY || bill.recurrence == BillRecurrence.BI_WEEKLY) && status.lastSettledDate != null) {
            append("Last paid ")
            append(status.lastSettledDate.format(shortFormatter))
        }
        if (!bill.notes.isNullOrBlank()) {
            if (isNotEmpty()) append(" • ")
            append(bill.notes)
        }
    }

    ObligationCardShell(
        title = bill.name,
        isCompletedVisual = isPaid,
        strikeThroughTitle = isPaid,
        isUrgent = isUrgent,
        checkContentDescription = if (isPaid) "Mark Unpaid" else "Pay Bill",
        optionsContentDescription = "Options for ${bill.name}",
        rightPrimaryText = currencyFormat.format(bill.amount),
        rightPrimaryColor = if (isPaid) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
        rightPrimarySuffix = cadenceShort,
        rightSecondaryText = if (bill.recurrence != BillRecurrence.MONTHLY) "~${currencyFormat.format(status.monthlyEquivalentAmount)}/mo" else null,
        onCardClick = onClick,
        onCheckClick = { if (isPaid) onTogglePaid() else onPayBill() },
        titleBadges = {
            if (bill.isAutoPay) {
                BadgePill(
                    text = "Auto",
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            if (bill.recurrence != BillRecurrence.MONTHLY) {
                BadgePill(
                    text = bill.recurrence.displayName,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        },
        chipRowContent = {
            UrgencyStatusChip(
                urgency = status.urgency,
                displayDueDate = status.displayDueDate,
                daysUntilDue = status.daysUntilDue
            )
            if (status.isDueBeforeNextPaycheck) {
                BadgePill(
                    text = "Before Payday",
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    cornerRadius = 6.dp
                )
            }
            Text(
                text = bill.category,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
        },
        bodyExtraContent = {
            if (subline.isNotEmpty()) {
                Text(
                    text = subline,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        menuItemsContent = { closeMenu ->
            DropdownMenuItem(
                text = { Text(if (isPaid) "Mark Unpaid" else "Pay / Adjust Amount") },
                leadingIcon = {
                    Icon(
                        imageVector = if (isPaid) Icons.AutoMirrored.Filled.Undo else Icons.Default.Payment,
                        contentDescription = null
                    )
                },
                onClick = {
                    closeMenu()
                    if (isPaid) onTogglePaid() else onPayBill()
                }
            )
            if (!isPaid) {
                DropdownMenuItem(
                    text = { Text("Mark Paid (Quick)") },
                    leadingIcon = { Icon(Icons.Default.CheckCircleOutline, contentDescription = null) },
                    onClick = {
                        closeMenu()
                        onTogglePaid()
                    }
                )
                if (status.lastSettledDate != null && onUndoLastPaid != null) {
                    DropdownMenuItem(
                        text = { Text("Undo Paid (${status.lastSettledDate.format(shortFormatter)})") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null) },
                        onClick = {
                            closeMenu()
                            onUndoLastPaid()
                        }
                    )
                }
            }
            DropdownMenuItem(
                text = { Text("Details & History") },
                leadingIcon = { Icon(Icons.Default.History, contentDescription = null) },
                onClick = {
                    closeMenu()
                    onClick()
                }
            )
            DropdownMenuItem(
                text = { Text("Edit Bill") },
                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                onClick = {
                    closeMenu()
                    onEdit()
                }
            )
            DropdownMenuItem(
                text = { Text("Delete Bill", color = MaterialTheme.colorScheme.error) },
                leadingIcon = {
                    Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                },
                onClick = {
                    closeMenu()
                    onDelete()
                }
            )
        }
    )
}

/**
 * Renders one debt account row inside `DebtsScreen` using [ObligationCardShell].
 *
 * Shows current balance, minimum monthly payment, APR %, estimated monthly interest burn, a
 * paydown progress bar, and a `#1 Avalanche` / `#1 Snowball` badge if this account is the active
 * priority payoff target.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DebtCardItem(
    status: DebtCycleStatus,
    activeStrategy: PayoffStrategy,
    currencyFormat: NumberFormat,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onPay: () -> Unit,
    onTogglePaid: () -> Unit = {},
    onDelete: (() -> Unit)? = null
) {
    val debt = status.debt
    val aprPercent = debt.apr * 100.0
    val aprColor = when {
        aprPercent >= 20.0 -> ColorExpense
        aprPercent >= 10.0 -> ColorWarning
        else -> ColorIncome
    }
    val isPaid = status.isPaidThisCycle
    val isUrgent = !isPaid && !status.isSettledInFull &&
        (status.urgency == DueUrgency.OVERDUE || status.urgency == DueUrgency.DUE_TODAY)
    // Turn enum names like CREDIT_CARD into readable "Credit card".
    val debtTypeLabel = remember(debt.type) {
        debt.type.name.replace("_", " ").lowercase().replaceFirstChar { it.uppercase() }
    }

    ObligationCardShell(
        title = debt.name,
        isCompletedVisual = isPaid,
        strikeThroughTitle = status.isSettledInFull,
        isUrgent = isUrgent,
        isPriorityHighlight = status.isPriorityTarget && !status.isSettledInFull,
        checkEnabled = !status.isSettledInFull,
        checkContentDescription = if (isPaid) "Mark Unpaid" else "Pay Debt",
        optionsContentDescription = "Options for ${debt.name}",
        rightPrimaryText = currencyFormat.format(debt.currentBalance),
        rightPrimaryColor = when {
            status.isSettledInFull -> ColorIncome
            isPaid -> MaterialTheme.colorScheme.outline
            else -> ColorExpense
        },
        rightSecondaryText = if (status.isSettledInFull) {
            "Balance $0.00"
        } else {
            "Min ${currencyFormat.format(debt.minimumPayment)}/mo"
        },
        onCardClick = onClick,
        onCheckClick = {
            if (!status.isSettledInFull) {
                if (isPaid) onTogglePaid() else onPay()
            }
        },
        titleBadges = {
            if (status.isPriorityTarget && !status.isSettledInFull) {
                BadgePill(
                    text = if (activeStrategy == PayoffStrategy.AVALANCHE) "#1 Avalanche" else "#1 Snowball",
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        },
        chipRowContent = {
            if (status.isSettledInFull) {
                BadgePill(
                    text = "Paid Off",
                    containerColor = ColorIncome.copy(alpha = 0.16f),
                    contentColor = ColorIncome,
                    cornerRadius = 6.dp
                )
            } else {
                UrgencyStatusChip(
                    urgency = status.urgency,
                    displayDueDate = status.displayDueDate,
                    daysUntilDue = status.daysUntilDue
                )
            }
            if (status.isDueBeforeNextPaycheck) {
                BadgePill(
                    text = "Before Payday",
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    cornerRadius = 6.dp
                )
            }
            Text(
                text = debtTypeLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
        },
        bodyExtraContent = {
            // APR + monthly interest burn (wraps cleanly on compact screens)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = String.format(Locale.US, "%.2f%% APR", aprPercent),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, color = aprColor),
                    maxLines = 1,
                    softWrap = false
                )
                if (status.estimatedMonthlyInterest >= 0.01 && !status.isSettledInFull) {
                    Text(
                        text = "• ~${currencyFormat.format(status.estimatedMonthlyInterest)}/mo interest",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            // Sleek paydown bar once principal reduction starts (> 0.5% paid off)
            if (debt.originalBalance > 0.01 && status.payoffProgressFraction > 0.005f) {
                val paidPercent = (status.payoffProgressFraction * 100f).roundToInt()
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Paid off $paidPercent%",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                            color = ColorIncome
                        )
                        Text(
                            text = "of ${currencyFormat.format(debt.originalBalance)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    LinearProgressIndicator(
                        progress = { status.payoffProgressFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = ColorIncome,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                }
            }
        },
        menuItemsContent = { closeMenu ->
            if (!status.isSettledInFull) {
                DropdownMenuItem(
                    text = { Text("Pay Debt") },
                    leadingIcon = { Icon(Icons.Default.Payment, contentDescription = null) },
                    onClick = {
                        closeMenu()
                        onPay()
                    }
                )
                DropdownMenuItem(
                    text = { Text(if (isPaid) "Mark Unpaid" else "Mark Paid (Quick)") },
                    leadingIcon = {
                        Icon(
                            imageVector = if (isPaid) Icons.AutoMirrored.Filled.Undo else Icons.Default.CheckCircleOutline,
                            contentDescription = null
                        )
                    },
                    onClick = {
                        closeMenu()
                        onTogglePaid()
                    }
                )
            }
            DropdownMenuItem(
                text = { Text("Amortization & Details") },
                leadingIcon = { Icon(Icons.Default.Analytics, contentDescription = null) },
                onClick = {
                    closeMenu()
                    onClick()
                }
            )
            DropdownMenuItem(
                text = { Text("Edit Debt") },
                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                onClick = {
                    closeMenu()
                    onEdit()
                }
            )
            if (onDelete != null) {
                DropdownMenuItem(
                    text = { Text("Delete Debt", color = MaterialTheme.colorScheme.error) },
                    leadingIcon = {
                        Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    },
                    onClick = {
                        closeMenu()
                        onDelete()
                    }
                )
            }
        }
    )
}

/** Tiny rounded badge chip for tags like `"Auto"`, `"#1 Avalanche"`, and `"Before Payday"`. */
@Composable
private fun BadgePill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    cornerRadius: androidx.compose.ui.unit.Dp = 5.dp
) {
    Surface(
        shape = RoundedCornerShape(cornerRadius),
        color = containerColor
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
            color = contentColor,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
        )
    }
}

/** Empty-state card shown when the user selects the Bills filter and has no bills yet. */
@Composable
fun EmptyBillsCard(onAddBill: () -> Unit) {
    EmptyObligationPlaceholder(
        icon = Icons.Default.Receipt,
        title = "No recurring bills added yet",
        body = "Add Rent, Utilities, Car Insurance, Wi-Fi, or Subscriptions to calculate your equalized paycheck cushion.",
        ctaLabel = "Add Your First Bill",
        onClick = onAddBill
    )
}

/** Empty-state card shown when the user selects the Debts filter and has no debts yet. */
@Composable
fun EmptyDebtsCard(onAddDebt: () -> Unit) {
    EmptyObligationPlaceholder(
        icon = Icons.Default.CreditCard,
        title = "No debts added yet",
        body = "Add credit cards, auto loans, mortgages, or student loans to project payoff timelines and test extra principal payments.",
        ctaLabel = "Add Your First Debt",
        onClick = onAddDebt
    )
}

/** Empty-state card shown on the All filter when neither bills nor debts exist yet. */
@Composable
fun EmptyAllObligationsCard(onAddObligation: () -> Unit) {
    EmptyObligationPlaceholder(
        icon = Icons.AutoMirrored.Filled.ReceiptLong,
        title = "No obligations yet",
        body = "Add recurring bills and debts to track your complete monthly fixed commitments and paycheck reserve.",
        ctaLabel = "Add Your First Obligation",
        onClick = onAddObligation
    )
}

/** Reusable centered empty-state card with an [icon], [title], [body] hint, and optional [ctaLabel] button. */
@Composable
fun EmptyObligationPlaceholder(
    icon: ImageVector,
    title: String,
    body: String,
    ctaLabel: String,
    onClick: (() -> Unit)?
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(56.dp))
            Spacer(modifier = Modifier.height(12.dp))
            Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), textAlign = TextAlign.Center)
            Spacer(modifier = Modifier.height(6.dp))
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            if (onClick != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Button(onClick = onClick) { Text(ctaLabel) }
            }
        }
    }
}
