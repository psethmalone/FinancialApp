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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.data.model.BillRecurrence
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

@Composable
fun UrgencyStatusChip(
    urgency: DueUrgency,
    displayDueDate: LocalDate,
    daysUntilDue: Long,
    modifier: Modifier = Modifier
) {
    val shortFormatter = remember { DateTimeFormatter.ofPattern("MMM d", Locale.US) }
    val dateLabel = remember(displayDueDate) { displayDueDate.format(shortFormatter) }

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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BillCardItem(
    status: BillCycleStatus,
    currencyFormat: NumberFormat,
    onClick: () -> Unit,
    onTogglePaid: () -> Unit,
    onPayBill: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val bill = status.bill
    val isPaid = status.isPaidThisCycle
    var showMenu by remember { mutableStateOf(false) }

    val urgentBorder = if (!isPaid && (status.urgency == DueUrgency.OVERDUE || status.urgency == DueUrgency.DUE_TODAY)) {
        BorderStroke(1.dp, ColorExpense.copy(alpha = 0.45f))
    } else null

    val cadenceShort = when (bill.recurrence) {
        BillRecurrence.MONTHLY -> null
        BillRecurrence.BI_WEEKLY -> "/2wk"
        BillRecurrence.WEEKLY -> "/wk"
        BillRecurrence.YEARLY -> "/yr"
    }

    val shortFormatter = remember { DateTimeFormatter.ofPattern("MMM d", Locale.US) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        border = urgentBorder,
        colors = CardDefaults.cardColors(
            containerColor = if (isPaid) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f) else MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isPaid) 0.dp else 1.5.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { if (isPaid) onTogglePaid() else onPayBill() },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = if (isPaid) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                    contentDescription = if (isPaid) "Mark Unpaid" else "Pay Bill",
                    tint = if (isPaid) ColorIncome else MaterialTheme.colorScheme.outline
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
                        text = bill.name,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            textDecoration = if (isPaid) TextDecoration.LineThrough else TextDecoration.None
                        ),
                        color = if (isPaid) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (bill.isAutoPay) {
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        ) {
                            Text(
                                text = "Auto",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                    if (bill.recurrence != BillRecurrence.MONTHLY) {
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                        ) {
                            Text(
                                text = bill.recurrence.displayName,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    UrgencyStatusChip(
                        urgency = status.urgency,
                        displayDueDate = status.displayDueDate,
                        daysUntilDue = status.daysUntilDue
                    )
                    if (status.isDueBeforeNextPaycheck) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f)
                        ) {
                            Text(
                                text = "Before Payday",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = bill.category,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                }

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
                if (subline.isNotEmpty()) {
                    Text(
                        text = subline,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 6.dp)
            ) {
                Column(horizontalAlignment = Alignment.End) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = currencyFormat.format(bill.amount),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = if (isPaid) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface
                            ),
                            maxLines = 1,
                            softWrap = false,
                            textAlign = TextAlign.End
                        )
                        if (cadenceShort != null) {
                            Text(
                                text = cadenceShort,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 1.dp, bottom = 1.dp)
                            )
                        }
                    }
                    if (bill.recurrence != BillRecurrence.MONTHLY) {
                        Text(
                            text = "~${currencyFormat.format(status.monthlyEquivalentAmount)}/mo",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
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
                            contentDescription = "Bill Options",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(if (isPaid) "Mark Unpaid" else "Pay / Adjust Amount") },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (isPaid) Icons.AutoMirrored.Filled.Undo else Icons.Default.Payment,
                                    contentDescription = null
                                )
                            },
                            onClick = {
                                showMenu = false
                                if (isPaid) onTogglePaid() else onPayBill()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Details & History") },
                            leadingIcon = { Icon(Icons.Default.History, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                onClick()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Edit Bill") },
                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                onEdit()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Delete Bill", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = {
                                showMenu = false
                                onDelete()
                            }
                        )
                    }
                }
            }
        }
    }
}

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
    val cardBorder = when {
        status.isPriorityTarget && !status.isSettledInFull -> BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
        !isPaid && (status.urgency == DueUrgency.OVERDUE || status.urgency == DueUrgency.DUE_TODAY) -> BorderStroke(1.dp, ColorExpense.copy(alpha = 0.45f))
        else -> null
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        border = cardBorder,
        colors = CardDefaults.cardColors(
            containerColor = if (isPaid) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f) else MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isPaid) 0.dp else 1.5.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(onClick = onTogglePaid, modifier = Modifier.size(38.dp)) {
                        Icon(
                            imageVector = if (isPaid) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                            contentDescription = if (isPaid) "Mark Unpaid" else "Mark Paid",
                            tint = if (isPaid) ColorIncome else MaterialTheme.colorScheme.outline
                        )
                    }

                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = debt.name,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                textDecoration = if (status.isSettledInFull) TextDecoration.LineThrough else TextDecoration.None
                            ),
                            color = if (isPaid) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (status.isSettledInFull) {
                                Surface(shape = RoundedCornerShape(6.dp), color = ColorIncome.copy(alpha = 0.16f)) {
                                    Text(
                                        text = "Paid Off",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                        color = ColorIncome,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            } else {
                                UrgencyStatusChip(
                                    urgency = status.urgency,
                                    displayDueDate = status.displayDueDate,
                                    daysUntilDue = status.daysUntilDue
                                )
                            }

                            if (status.isPriorityTarget && !status.isSettledInFull) {
                                val strategyTag = if (activeStrategy == PayoffStrategy.AVALANCHE) "#1 Avalanche" else "#1 Snowball"
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        text = strategyTag,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }

                            if (status.isDueBeforeNextPaycheck) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f)
                                ) {
                                    Text(
                                        text = "Before Payday",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Column(
                    horizontalAlignment = Alignment.End,
                    modifier = Modifier.padding(start = 8.dp)
                ) {
                    Text(
                        text = currencyFormat.format(debt.currentBalance),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            color = if (status.isSettledInFull) ColorIncome else ColorExpense
                        ),
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = debt.type.name.replace("_", " ").lowercase().replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Paydown Progress Bar (shown once principal paydown has started)
            if (debt.originalBalance > 0.01 && status.payoffProgressFraction > 0.005f) {
                val paidPercent = (status.payoffProgressFraction * 100f).roundToInt()
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Paydown: $paidPercent%",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = ColorIncome
                        )
                        Text(
                            text = "of ${currencyFormat.format(debt.originalBalance)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    LinearProgressIndicator(
                        progress = { status.payoffProgressFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = ColorIncome,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("APR:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = String.format(Locale.US, "%.2f%%", aprPercent),
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold, color = aprColor),
                        maxLines = 1,
                        softWrap = false
                    )
                    if (status.estimatedMonthlyInterest >= 0.50 && !status.isSettledInFull) {
                        Text(
                            text = "(~${currencyFormat.format(status.estimatedMonthlyInterest)}/mo)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Min:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = currencyFormat.format(debt.minimumPayment) + "/mo",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        onClick = onEdit,
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Edit", style = MaterialTheme.typography.labelSmall)
                    }

                    if (onDelete != null) {
                        IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Delete ${debt.name}",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                Button(
                    onClick = onPay,
                    enabled = !status.isSettledInFull,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(Icons.Default.Payment, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (status.isSettledInFull) "Paid Off" else "Pay Debt", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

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
