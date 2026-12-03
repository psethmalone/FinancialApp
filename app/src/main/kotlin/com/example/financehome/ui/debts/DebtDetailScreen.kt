package com.example.financehome.ui.debts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.unit.dp
import com.example.financehome.data.model.Debt
import com.example.financehome.domain.AmortizationRow
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val detailExtraPresets = listOf(0.0, 50.0, 100.0, 250.0, 500.0)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebtDetailScreen(
    debt: Debt,
    viewModel: DebtsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    val liveDebt = remember(uiState.debts, debt) {
        uiState.debts.firstOrNull { it.id == debt.id } ?: debt
    }

    var extraMonthlyPayment by remember { mutableStateOf(50.0) }
    var showAllAmortization by remember { mutableStateOf(false) }
    var showEditDialog by remember { mutableStateOf(false) }
    var showPayDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showCustomExtraDialog by remember { mutableStateOf(false) }

    val simulation = remember(liveDebt, extraMonthlyPayment) {
        viewModel.simulatePayoff(liveDebt, extraMonthlyPayment)
    }

    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale.US) }
    val monthlyInterestBurn = if (liveDebt.currentBalance > 0.0) liveDebt.currentBalance * liveDebt.apr / 12.0 else 0.0
    val progressFraction = if (liveDebt.originalBalance > 0.01) {
        ((liveDebt.originalBalance - liveDebt.currentBalance) / liveDebt.originalBalance).coerceIn(0.0, 1.0).toFloat()
    } else if (liveDebt.currentBalance <= 0.01) 1f else 0f
    val paidPercent = (progressFraction * 100f).roundToInt()

    val sliderMax = remember(liveDebt.currentBalance) {
        maxOf(1000f, ((liveDebt.currentBalance / 6.0).coerceAtLeast(1000.0)).toFloat())
    }
    val isCustomAmount = detailExtraPresets.none { abs(it - extraMonthlyPayment) < 0.01 }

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
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Spacer(modifier = Modifier.height(4.dp))
                // Debt Overview Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Current Balance", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Text(
                                text = currencyFormat.format(liveDebt.currentBalance),
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = if (liveDebt.currentBalance <= 0.01) ColorIncome else ColorExpense
                                ),
                                maxLines = 1,
                                softWrap = false,
                                textAlign = TextAlign.End,
                                modifier = Modifier.padding(start = 8.dp)
                            )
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
                                        .height(7.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                    color = ColorIncome,
                                    trackColor = MaterialTheme.colorScheme.surface
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Annual APR", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Text(
                                text = String.format(Locale.US, "%.2f%%", liveDebt.apr * 100.0),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                softWrap = false,
                                textAlign = TextAlign.End
                            )
                        }
                        if (monthlyInterestBurn >= 0.01) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Est. Monthly Interest", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                Text(
                                    text = "~${currencyFormat.format(monthlyInterestBurn)}/mo",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold, color = ColorExpense),
                                    maxLines = 1,
                                    softWrap = false,
                                    textAlign = TextAlign.End
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Minimum Payment (Due Day ${liveDebt.dueDayOfMonth})", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Text(
                                text = currencyFormat.format(liveDebt.minimumPayment),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                softWrap = false,
                                textAlign = TextAlign.End,
                                modifier = Modifier.padding(start = 8.dp)
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showEditDialog = true },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Edit Account")
                            }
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Mo", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), modifier = Modifier.weight(0.7f))
                    Text("Payment", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), modifier = Modifier.weight(1.3f))
                    Text("Principal", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), modifier = Modifier.weight(1.3f))
                    Text("Interest", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), modifier = Modifier.weight(1.3f))
                    Text("Balance", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), modifier = Modifier.weight(1.4f))
                }
            }

            val displayedRows = if (showAllAmortization) simulation.amortizationRows
            else simulation.amortizationRows.take(12)

            items(displayedRows) { row ->
                AmortizationTableRow(row = row, currencyFormat = currencyFormat)
            }

            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }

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
            onConfirmPayment = { amount ->
                viewModel.onEvent(DebtsCashFlowUiEvent.PayDebt(liveDebt, amount))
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

@Composable
fun AmortizationTableRow(
    row: AmortizationRow,
    currencyFormat: NumberFormat
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "#${row.month}",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(0.7f)
        )
        Text(
            text = currencyFormat.format(row.payment),
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.weight(1.3f)
        )
        Text(
            text = currencyFormat.format(row.principal),
            style = MaterialTheme.typography.bodySmall.copy(color = ColorIncome),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.weight(1.3f)
        )
        Text(
            text = currencyFormat.format(row.interest),
            style = MaterialTheme.typography.bodySmall.copy(color = ColorExpense),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.weight(1.3f)
        )
        Text(
            text = currencyFormat.format(row.remainingBalance),
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.weight(1.4f)
        )
    }
}

fun formatPayoffDate(millis: Long): String {
    if (millis == Long.MAX_VALUE) return "Never"
    val instant = Instant.ofEpochMilli(millis)
    val dateTime = instant.atZone(ZoneId.systemDefault()).toLocalDate()
    return dateTime.format(DateTimeFormatter.ofPattern("MMM yyyy"))
}
