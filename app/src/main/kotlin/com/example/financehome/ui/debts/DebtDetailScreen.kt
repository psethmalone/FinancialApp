/**
 * WHAT THIS FILE IS:
 * This is the full-screen detail view (`DebtDetailScreen`) that opens when you tap any debt
 * card (credit card, auto loan, student loan, mortgage). It shows:
 * - Current balance, paydown progress bar, APR, and monthly interest cost.
 * - An interactive "Extra Principal Payment Simulator" slider + chips to test how extra monthly
 *   dollars shrink your payoff timeline and total interest.
 * - Recent payment history and a month-by-month Amortization Breakdown table.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Collects live `uiState` from `DebtsViewModel` so making a payment or editing the debt updates
 *   this screen immediately.
 * - Calls `viewModel.simulatePayoff(...)` (backed by `DebtCalculator`) whenever you drag the
 *   extra-payment slider, and dispatches `EditDebt`, `PayDebt`, and `DeleteDebt` events back to
 *   `DebtsViewModel.onEvent(...)`.
 * - Reuses `DetailStatTile` and `ObligationPaymentHistoryRow` from `BillDetailBottomSheet.kt`,
 *   plus `PayDebtDialog`, `EditDebtDialog`, and `DeleteDebtConfirmDialog` from `DebtsDialogs.kt`.
 *
 * SAFE TO EDIT vs. LEAVE ALONE:
 * - SAFE: `detailExtraPresets` chip amounts (`0.0, 50.0, 100.0, 250.0, 500.0`), APR warning color
 *   cutoffs (`20.0`, `10.0`), and card spacing/labels.
 * - LEAVE ALONE: `simulatePayoff` calls, `progressFraction` / `monthlyInterestBurn` math, and
 *   `viewModel.onEvent(...)` wiring.
 */
package com.example.financehome.ui.debts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.data.model.Debt
import com.example.financehome.domain.AmortizationRow
import com.example.financehome.domain.PayoffStrategy
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import com.example.financehome.ui.theme.ColorWarning
import com.example.financehome.ui.theme.tabularFigures
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

// Preset extra-payment chip amounts shown above the simulator slider.
private val detailExtraPresets = listOf(0.0, 50.0, 100.0, 250.0, 500.0)

/**
 * Full-screen detail, extra-principal simulator, payment history, and amortization schedule for [debt].
 *
 * Always reads the latest matching account from `viewModel.uiState` (`liveDebt`) so edits or
 * payments made here appear immediately without leaving the screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebtDetailScreen(
    debt: Debt,
    viewModel: DebtsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Subscribes to live DebtsViewModel state; screen redraws automatically whenever Room data changes.
    val uiState by viewModel.uiState.collectAsState()
    // Look up the freshest copy of this debt from uiState (falls back to the passed-in debt snapshot).
    val liveDebt = remember(uiState.debts, debt) {
        uiState.debts.firstOrNull { it.id == debt.id } ?: debt
    }
    val liveDebtStatus = remember(uiState.debtStatuses, liveDebt.id) {
        uiState.debtStatuses.firstOrNull { it.debt.id == liveDebt.id }
    }
    val paymentHistory = remember(uiState.debtPaymentHistory, liveDebt.id) {
        uiState.debtPaymentHistory[liveDebt.id].orEmpty()
    }
    val shortDateFormatter = remember { DateTimeFormatter.ofPattern("MMM d", Locale.US) }
    val fullDateFormatter = remember { DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US) }

    // Temporary UI states for the simulator slider, table/history expand toggles, and confirmation popups.
    var extraMonthlyPayment by remember { mutableStateOf(50.0) }
    var showAllAmortization by remember { mutableStateOf(false) }
    var showAllPayments by remember { mutableStateOf(false) }
    var showEditDialog by remember { mutableStateOf(false) }
    var showPayDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showCustomExtraDialog by remember { mutableStateOf(false) }

    // Re-run the payoff simulation only when the debt balance/APR or slider amount changes.
    val simulation = remember(liveDebt, extraMonthlyPayment) {
        viewModel.simulatePayoff(liveDebt, extraMonthlyPayment)
    }

    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale.US) }
    // Convert decimal APR (e.g. 0.2199) back to percentage (21.99%) for display and color coding.
    val aprPercent = liveDebt.apr * 100.0
    val aprColor = when {
        aprPercent >= 20.0 -> ColorExpense
        aprPercent >= 10.0 -> ColorWarning
        else -> ColorIncome
    }
    // Estimated interest accruing this month = current balance * (annual APR / 12 months).
    val monthlyInterestBurn = if (liveDebt.currentBalance > 0.0) liveDebt.currentBalance * liveDebt.apr / 12.0 else 0.0
    // Paydown progress from original starting balance down to $0, clamped between 0.0 (0%) and 1.0 (100%).
    val progressFraction = if (liveDebt.originalBalance > 0.01) {
        ((liveDebt.originalBalance - liveDebt.currentBalance) / liveDebt.originalBalance).coerceIn(0.0, 1.0).toFloat()
    } else if (liveDebt.currentBalance <= 0.01) 1f else 0f
    val paidPercent = (progressFraction * 100f).roundToInt()

    // Slider scales up for large debts (at least $1,000, or ~1/6th of current balance).
    val sliderMax = remember(liveDebt.currentBalance) {
        maxOf(1000f, ((liveDebt.currentBalance / 6.0).coerceAtLeast(1000.0)).toFloat())
    }
    val isCustomAmount = detailExtraPresets.none { abs(it - extraMonthlyPayment) < 0.01 }

    // Scaffold provides the standard top app bar and scrolling body area.
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(liveDebt.name, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showEditDialog = true }) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit Debt")
                    }
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete Debt", tint = MaterialTheme.colorScheme.error)
                    }
                }
            )
        },
        modifier = modifier
    ) { innerPadding ->
        // LazyColumn renders only visible rows on screen for smooth scrolling even with long 360-month tables.
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Spacer(modifier = Modifier.height(4.dp))
                // Unified Overview Card matching BillDetailBottomSheet language
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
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
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = iconForDebtType(liveDebt.type),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = "Current Balance",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = currencyFormat.format(liveDebt.currentBalance),
                                        style = MaterialTheme.typography.headlineSmall.copy(
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (liveDebt.currentBalance <= 0.01) ColorIncome else ColorExpense
                                        ),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }

                            Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                liveDebtStatus?.let { st ->
                                    if (st.isSettledInFull) {
                                        Surface(shape = RoundedCornerShape(6.dp), color = ColorIncome.copy(alpha = 0.16f)) {
                                            Text(
                                                text = "Paid Off",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = ColorIncome,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    } else {
                                        UrgencyStatusChip(
                                            urgency = st.urgency,
                                            displayDueDate = st.displayDueDate,
                                            daysUntilDue = st.daysUntilDue
                                        )
                                    }
                                    // Highlight if this debt is the #1 focus in the user's selected Avalanche/Snowball plan.
                                    if (st.isPriorityTarget && !st.isSettledInFull) {
                                        val tag = if (uiState.selectedPayoffStrategy == PayoffStrategy.AVALANCHE) "#1 Avalanche" else "#1 Snowball"
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer
                                        ) {
                                            Text(
                                                text = tag,
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (liveDebt.originalBalance > 0.01) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Paydown Progress: $paidPercent%",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (paidPercent > 0) ColorIncome else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "Orig: ${currencyFormat.format(liveDebt.originalBalance)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { progressFraction },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp)),
                                    color = ColorIncome,
                                    trackColor = MaterialTheme.colorScheme.surface
                                )
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DetailStatTile(
                                label = "APR",
                                value = String.format(Locale.US, "%.2f%%", aprPercent),
                                valueColor = aprColor,
                                modifier = Modifier.weight(1f)
                            )
                            DetailStatTile(
                                label = "Interest / Mo",
                                value = if (liveDebt.currentBalance <= 0.01) "$0.00" else "~${currencyFormat.format(monthlyInterestBurn)}",
                                valueColor = if (monthlyInterestBurn >= 0.01 && liveDebt.currentBalance > 0.01) ColorExpense else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            DetailStatTile(
                                label = "Min • Day ${liveDebt.dueDayOfMonth}",
                                value = currencyFormat.format(liveDebt.minimumPayment),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (liveDebtStatus?.isDueBeforeNextPaycheck == true) {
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
                                        text = "Minimum due before your ${uiState.obligationsSummary.nextPaydayDate.format(shortDateFormatter)} payday",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onTertiaryContainer
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { showPayDialog = true },
                                enabled = liveDebt.currentBalance > 0.01,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Default.Payment, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (liveDebt.currentBalance <= 0.01) "Paid Off" else "Pay Debt")
                            }
                            OutlinedButton(
                                onClick = { showEditDialog = true },
                                modifier = Modifier.weight(0.75f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Edit")
                            }
                        }
                    }
                }
            }

            // Timeline & Extra Principal Calculator
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Extra Principal Payment Simulator",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )

                        Text(
                            text = "Additional monthly payment: +${currencyFormat.format(extraMonthlyPayment)}",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(detailExtraPresets) { preset ->
                                val selected = abs(extraMonthlyPayment - preset) < 0.01
                                FilterChip(
                                    selected = selected,
                                    onClick = { extraMonthlyPayment = preset },
                                    label = {
                                        Text(
                                            if (preset == 0.0) "$0" else "+$${preset.toInt()}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                                        )
                                    }
                                )
                            }
                            item {
                                FilterChip(
                                    selected = isCustomAmount,
                                    onClick = { showCustomExtraDialog = true },
                                    leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp)) },
                                    label = {
                                        Text(
                                            if (isCustomAmount) "+${currencyFormat.format(extraMonthlyPayment)}" else "Custom",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                                        )
                                    }
                                )
                            }
                        }

                        // Snap slider steps to the nearest $10 so dragging feels clean and predictable.
                        Slider(
                            value = extraMonthlyPayment.toFloat().coerceIn(0f, sliderMax),
                            onValueChange = { extraMonthlyPayment = (it / 10).roundToInt() * 10.0 },
                            valueRange = 0f..sliderMax
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.2f))

                        // Payoff Timeline Comparison
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    text = "Payoff Date",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = when {
                                        liveDebt.currentBalance <= 0.01 -> "Paid Off"
                                        simulation.monthsToPayoff < 0 -> "Never (Payment < Interest)"
                                        else -> formatPayoffDate(simulation.payoffDateMillis)
                                    },
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                if (simulation.monthsSaved > 0) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Speed,
                                            contentDescription = null,
                                            tint = ColorIncome,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "${simulation.monthsSaved} months sooner!",
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                color = ColorIncome
                                            )
                                        )
                                    }
                                }
                            }

                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "Total Interest",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = currencyFormat.format(simulation.totalInterest),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                if (simulation.interestSaved > 0) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Savings,
                                            contentDescription = null,
                                            tint = ColorIncome,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "Save ${currencyFormat.format(simulation.interestSaved)}",
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                color = ColorIncome
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Payment History Section (shared with BillDetailBottomSheet)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Payment History (${paymentHistory.size})",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    if (paymentHistory.isNotEmpty()) {
                        Text(
                            text = "Total ${currencyFormat.format(paymentHistory.sumOf { it.amount })}",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold).tabularFigures(),
                            color = ColorIncome
                        )
                    }
                }
            }

            if (paymentHistory.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "No logged payments yet. Tapping Pay Debt records a linked Cash Flow transaction here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            } else {
                val displayedPayments = if (showAllPayments) paymentHistory else paymentHistory.take(6)
                items(displayedPayments, key = { it.id }) { record ->
                    ObligationPaymentHistoryRow(
                        record = record,
                        referenceAmount = liveDebt.minimumPayment,
                        currencyFormat = currencyFormat,
                        dateFormatter = fullDateFormatter
                    )
                }
                if (paymentHistory.size > 6) {
                    item {
                        TextButton(
                            onClick = { showAllPayments = !showAllPayments },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (showAllPayments) "Show Less" else "Show All (${paymentHistory.size})")
                        }
                    }
                }
            }

            // Amortization Schedule Table Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Amortization Breakdown",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    TextButton(onClick = { showAllAmortization = !showAllAmortization }) {
                        Text(if (showAllAmortization) "Show Less" else "Show All (${simulation.amortizationRows.size} mo)")
                    }
                }
            }

            // Table Columns Header
            item {
                AmortizationHeader()
            }

            // Show only the first 12 months by default so the screen stays compact unless "Show All" is tapped.
            val displayedRows = if (showAllAmortization) simulation.amortizationRows
            else simulation.amortizationRows.take(12)

            items(displayedRows) { row ->
                AmortizationTableRow(row = row, currencyFormat = currencyFormat)
            }

            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }

    // Popups below only appear while their boolean state flag is `true`.
    if (showCustomExtraDialog) {
        CustomExtraPaymentDialog(
            title = "Custom Extra Principal",
            subtitle = "Enter any extra monthly principal amount to simulate paying toward ${liveDebt.name}.",
            initialAmount = extraMonthlyPayment,
            currencyFormat = currencyFormat,
            onApply = {
                extraMonthlyPayment = it
                showCustomExtraDialog = false
            },
            onDismiss = { showCustomExtraDialog = false }
        )
    }

    if (showEditDialog) {
        EditDebtDialog(
            debt = liveDebt,
            onDismiss = { showEditDialog = false },
            onSave = { name, curBal, origBal, apr, minPay, dueDay, type ->
                viewModel.onEvent(DebtsCashFlowUiEvent.EditDebt(liveDebt.id, name, curBal, origBal, apr, minPay, dueDay, type))
                showEditDialog = false
            },
            onDelete = {
                showEditDialog = false
                showDeleteConfirm = true
            }
        )
    }

    if (showPayDialog) {
        PayDebtDialog(
            debt = liveDebt,
            currencyFormat = currencyFormat,
            onDismiss = { showPayDialog = false },
            onConfirmPayment = { amount, feeAmount ->
                viewModel.onEvent(DebtsCashFlowUiEvent.PayDebt(liveDebt, amount, feeAmount = feeAmount))
                showPayDialog = false
            }
        )
    }

    if (showDeleteConfirm) {
        DeleteDebtConfirmDialog(
            debtName = liveDebt.name,
            onConfirm = {
                showDeleteConfirm = false
                viewModel.onEvent(DebtsCashFlowUiEvent.DeleteDebt(liveDebt))
                onBack()
            },
            onDismiss = { showDeleteConfirm = false }
        )
    }
}

/**
 * Draws the aligned column headers for the Amortization Breakdown table.
 */
@Composable
private fun AmortizationHeader() {
    val headerStyle = MaterialTheme.typography.labelSmall.copy(
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp
    ).tabularFigures()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Mo",
            style = headerStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.55f)
        )
        Text(
            text = "Payment",
            style = headerStyle,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1.1f)
        )
        Text(
            text = "Principal",
            style = headerStyle,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1.1f)
        )
        Text(
            text = "Interest",
            style = headerStyle,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1.0f)
        )
        Text(
            text = "Balance",
            style = headerStyle,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1.25f)
        )
    }
}

/**
 * Formats dollar amounts compactly for narrow amortization columns:
 * `$1,000+` rounds to whole dollars (e.g. `$1,250`) and `< $1,000` shows 2 decimals (e.g. `$245.50`).
 */
private fun formatCompactAmortizationDollar(amount: Double): String {
    val absVal = abs(amount)
    val prefix = if (amount < -0.005) "-" else ""
    return if (absVal >= 1000.0) {
        "${prefix}$${String.format(Locale.US, "%,.0f", absVal)}"
    } else {
        "${prefix}$${String.format(Locale.US, "%,.2f", absVal)}"
    }
}

/**
 * Draws one month's row in the Amortization Breakdown table: month number, total payment,
 * principal reduction (green), interest charged (red), and ending balance.
 */
@Composable
fun AmortizationTableRow(
    row: AmortizationRow,
    currencyFormat: NumberFormat
) {
    val cellStyle = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp).tabularFigures()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "#${row.month}",
            style = cellStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.55f)
        )
        Text(
            text = formatCompactAmortizationDollar(row.payment),
            style = cellStyle,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1.1f)
        )
        Text(
            text = formatCompactAmortizationDollar(row.principal),
            style = cellStyle.copy(color = ColorIncome),
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1.1f)
        )
        Text(
            text = formatCompactAmortizationDollar(row.interest),
            style = cellStyle.copy(color = ColorExpense),
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1.0f)
        )
        Text(
            text = formatCompactAmortizationDollar(row.remainingBalance),
            style = cellStyle.copy(fontWeight = FontWeight.SemiBold),
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1.25f)
        )
    }
}

/**
 * Converts a future payoff timestamp ([millis]) into a friendly `"MMM yyyy"` label (e.g. `"Aug 2028"`),
 * or `"Never"` when `Long.MAX_VALUE` indicates the payment cannot keep up with monthly interest.
 */
fun formatPayoffDate(millis: Long): String {
    if (millis == Long.MAX_VALUE) return "Never"
    val instant = Instant.ofEpochMilli(millis)
    val dateTime = instant.atZone(ZoneId.systemDefault()).toLocalDate()
    return dateTime.format(DateTimeFormatter.ofPattern("MMM yyyy"))
}
