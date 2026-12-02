package com.example.financehome.ui.debts

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoGraph
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.Debt
import java.text.NumberFormat
import java.util.Locale

enum class ObligationTab { ALL, BILLS, DEBTS, PROJECTED }
private enum class ObligationFilter { ALL, BILLS, DEBTS }

sealed class UnifiedObligation {
    data class BillObligation(val bill: Bill) : UnifiedObligation()
    data class DebtObligation(val debt: Debt) : UnifiedObligation()

    val id: String
        get() = when (this) {
            is BillObligation -> "bill_${bill.id}"
            is DebtObligation -> "debt_${debt.id}"
        }

    val dueDayOfMonth: Int
        get() = when (this) {
            is BillObligation -> bill.dueDayOfMonth
            is DebtObligation -> debt.dueDayOfMonth
        }

    val name: String
        get() = when (this) {
            is BillObligation -> bill.name
            is DebtObligation -> debt.name
        }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebtsScreen(
    viewModel: DebtsViewModel,
    onDebtSelected: (Debt) -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()

    var activeFilter by remember { mutableStateOf(ObligationFilter.ALL) }
    var showProjectionsView by remember { mutableStateOf(false) }
    var showAddDebtDialog by remember { mutableStateOf(false) }
    var showAddBillDialog by remember { mutableStateOf(false) }
    var showAddObligationChoiceDialog by remember { mutableStateOf(false) }
    var showAddHypotheticalDialog by remember { mutableStateOf(false) }
    var showEditIncomeDialog by remember { mutableStateOf(false) }
    var itemToEditScenario by remember { mutableStateOf<ProjectedScenarioItem?>(null) }
    var debtToEdit by remember { mutableStateOf<Debt?>(null) }
    var debtToPay by remember { mutableStateOf<Debt?>(null) }
    var debtToDelete by remember { mutableStateOf<Debt?>(null) }
    var billToPay by remember { mutableStateOf<Bill?>(null) }

    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale.US) }

    BackHandler(enabled = showProjectionsView) {
        showProjectionsView = false
    }

    val allObligations = remember(uiState.bills, uiState.debts) {
        val b = uiState.bills.map { UnifiedObligation.BillObligation(it) }
        val d = uiState.debts.map { UnifiedObligation.DebtObligation(it) }
        (b + d).sortedWith(compareBy({ it.dueDayOfMonth }, { it.name }))
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (showProjectionsView) {
                        IconButton(onClick = { showProjectionsView = false }) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Back to Bills & Debt")
                        }
                    }
                },
                title = {
                    Text(
                        text = if (showProjectionsView) "What-If Projections" else "Bills & Debt",
                        fontWeight = FontWeight.Bold
                    )
                },
                actions = {
                    if (!showProjectionsView) {
                        FilledTonalButton(
                            onClick = { showProjectionsView = true },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .padding(end = 4.dp)
                                .height(32.dp)
                        ) {
                            Icon(Icons.Default.AutoGraph, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("What-If", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    IconButton(
                        onClick = {
                            if (showProjectionsView) {
                                showAddHypotheticalDialog = true
                            } else {
                                when (activeFilter) {
                                    ObligationFilter.ALL -> showAddObligationChoiceDialog = true
                                    ObligationFilter.BILLS -> showAddBillDialog = true
                                    ObligationFilter.DEBTS -> showAddDebtDialog = true
                                }
                            }
                        }
                    ) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = if (showProjectionsView) {
                                "Add Simulated Expense"
                            } else {
                                when (activeFilter) {
                                    ObligationFilter.ALL -> "Add Obligation"
                                    ObligationFilter.BILLS -> "Add Bill"
                                    ObligationFilter.DEBTS -> "Add Debt"
                                }
                            }
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    if (showProjectionsView) {
                        showAddHypotheticalDialog = true
                    } else {
                        when (activeFilter) {
                            ObligationFilter.ALL -> showAddObligationChoiceDialog = true
                            ObligationFilter.BILLS -> showAddBillDialog = true
                            ObligationFilter.DEBTS -> showAddDebtDialog = true
                        }
                    }
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = if (showProjectionsView) {
                        "Add Simulated Expense"
                    } else {
                        when (activeFilter) {
                            ObligationFilter.ALL -> "Add Obligation"
                            ObligationFilter.BILLS -> "Add Bill"
                            ObligationFilter.DEBTS -> "Add Debt"
                        }
                    }
                )
            }
        },
        modifier = modifier
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!showProjectionsView) {
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Total Monthly Fixed Obligations",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Icon(Icons.Default.Receipt, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = currencyFormat.format(uiState.totalMonthlyFixedNut) + "/mo",
                                style = MaterialTheme.typography.headlineLarge.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    text = "Bills: ${currencyFormat.format(uiState.totalMonthlyBills)}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                                )
                                Text(
                                    text = "Debt Minimums: ${currencyFormat.format(uiState.totalMonthlyDebtMinimums)}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Total Outstanding Debt: ${currencyFormat.format(uiState.totalDebt)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.75f)
                            )
                        }
                    }
                }

                item {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item {
                            FilterChip(
                                selected = activeFilter == ObligationFilter.ALL,
                                onClick = { activeFilter = ObligationFilter.ALL },
                                label = { Text("All (${allObligations.size})") }
                            )
                        }
                        item {
                            FilterChip(
                                selected = activeFilter == ObligationFilter.BILLS,
                                onClick = { activeFilter = ObligationFilter.BILLS },
                                label = { Text("Bills (${uiState.bills.size})") }
                            )
                        }
                        item {
                            FilterChip(
                                selected = activeFilter == ObligationFilter.DEBTS,
                                onClick = { activeFilter = ObligationFilter.DEBTS },
                                label = { Text("Debts (${uiState.debts.size})") }
                            )
                        }
                    }
                }

                when (activeFilter) {
                    ObligationFilter.ALL -> {
                        if (allObligations.isEmpty()) {
                            item { EmptyAllObligationsCard(onAddObligation = { showAddObligationChoiceDialog = true }) }
                        } else {
                            items(allObligations, key = { it.id }) { item ->
                                when (item) {
                                    is UnifiedObligation.BillObligation -> BillCardItem(
                                        bill = item.bill,
                                        currencyFormat = currencyFormat,
                                        onTogglePaid = {
                                            if (item.bill.isPaidThisMonth) {
                                                viewModel.onEvent(DebtsCashFlowUiEvent.ToggleBillPaid(item.bill))
                                            } else {
                                                billToPay = item.bill
                                            }
                                        },
                                        onDelete = { viewModel.onEvent(DebtsCashFlowUiEvent.DeleteBill(item.bill)) }
                                    )
                                    is UnifiedObligation.DebtObligation -> DebtCardItem(
                                        debt = item.debt,
                                        currencyFormat = currencyFormat,
                                        onClick = { onDebtSelected(item.debt) },
                                        onEdit = { debtToEdit = item.debt },
                                        onPay = { debtToPay = item.debt },
                                        onTogglePaid = { viewModel.onEvent(DebtsCashFlowUiEvent.ToggleDebtPaid(item.debt)) },
                                        onDelete = { debtToDelete = item.debt }
                                    )
                                }
                            }
                        }
                    }
                    ObligationFilter.BILLS -> {
                        if (uiState.bills.isEmpty()) {
                            item { EmptyBillsCard(onAddBill = { showAddBillDialog = true }) }
                        } else {
                            items(uiState.bills, key = { it.id }) { bill ->
                                BillCardItem(
                                    bill = bill,
                                    currencyFormat = currencyFormat,
                                    onTogglePaid = {
                                        if (bill.isPaidThisMonth) {
                                            viewModel.onEvent(DebtsCashFlowUiEvent.ToggleBillPaid(bill))
                                        } else {
                                            billToPay = bill
                                        }
                                    },
                                    onDelete = { viewModel.onEvent(DebtsCashFlowUiEvent.DeleteBill(bill)) }
                                )
                            }
                        }
                    }
                    ObligationFilter.DEBTS -> {
                        if (uiState.debts.isEmpty()) {
                            item { EmptyDebtsCard(onAddDebt = { showAddDebtDialog = true }) }
                        } else {
                            item {
                                DebtPayoffOptimizerCard(
                                    comparison = uiState.multiDebtComparison,
                                    currentExtra = uiState.extraMonthlyPayoffBudget,
                                    currencyFormat = currencyFormat,
                                    onExtraChanged = { viewModel.onEvent(DebtsCashFlowUiEvent.SetExtraMonthlyPayoffBudget(it)) }
                                )
                            }
                            items(uiState.debts, key = { it.id }) { debt ->
                                DebtCardItem(
                                    debt = debt,
                                    currencyFormat = currencyFormat,
                                    onClick = { onDebtSelected(debt) },
                                    onEdit = { debtToEdit = debt },
                                    onPay = { debtToPay = debt },
                                    onTogglePaid = { viewModel.onEvent(DebtsCashFlowUiEvent.ToggleDebtPaid(debt)) },
                                    onDelete = { debtToDelete = debt }
                                )
                            }
                        }
                    }
                }
            } else {
                item {
                    ProjectedHeroCard(
                        summary = uiState.projectedSummary,
                        currencyFormat = currencyFormat,
                        onResetToActuals = { viewModel.onEvent(DebtsCashFlowUiEvent.ResetScenarioToActuals) }
                    )
                }
                item {
                    ProjectedIncomeFrequencyCard(
                        summary = uiState.projectedSummary,
                        currencyFormat = currencyFormat,
                        onEditIncome = { showEditIncomeDialog = true },
                        onFrequencySelected = { viewModel.onEvent(DebtsCashFlowUiEvent.UpdateProjectedFrequency(it)) }
                    )
                }
                item {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Simulated Obligations (${uiState.projectedSummary.enabledItemsCount}/${uiState.projectedSummary.totalItemsCount} active)",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "Toggle checkboxes to exclude expenses. Tap amount to simulate rate changes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                item {
                    OutlinedButton(onClick = { showAddHypotheticalDialog = true }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Add Hypothetical Expense")
                    }
                }
                if (uiState.projectedScenarioItems.isEmpty()) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("No bills or debts found to project.", style = MaterialTheme.typography.bodyMedium)
                                Spacer(modifier = Modifier.height(8.dp))
                                Button(onClick = { showAddHypotheticalDialog = true }) { Text("Add a Hypothetical Expense") }
                            }
                        }
                    }
                } else {
                    items(uiState.projectedScenarioItems, key = { it.id }) { item ->
                        ProjectedScenarioItemCard(
                            item = item,
                            currencyFormat = currencyFormat,
                            onToggleEnabled = { viewModel.onEvent(DebtsCashFlowUiEvent.ToggleScenarioItemEnabled(item.id)) },
                            onEditAmount = { itemToEditScenario = item },
                            onRemove = if (item.isHypothetical) {
                                { viewModel.onEvent(DebtsCashFlowUiEvent.RemoveHypotheticalItem(item.id)) }
                            } else null
                        )
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(80.dp)) }
        }
    }

    if (showAddBillDialog) {
        AddBillDialog(
            onDismiss = { showAddBillDialog = false },
            onAddBill = { name, amount, dueDay, category, isAutoPay, notes ->
                viewModel.onEvent(DebtsCashFlowUiEvent.AddBill(name, amount, dueDay, category, isAutoPay, notes))
                showAddBillDialog = false
            }
        )
    }

    if (showAddDebtDialog) {
        AddDebtDialog(
            onDismiss = { showAddDebtDialog = false },
            onAddDebt = { name, balance, apr, minPayment, type, dueDay ->
                viewModel.onEvent(DebtsCashFlowUiEvent.AddDebt(name, balance, apr, minPayment, type, dueDay))
                showAddDebtDialog = false
            }
        )
    }

    if (showAddObligationChoiceDialog) {
        AddObligationChoiceDialog(
            onDismiss = { showAddObligationChoiceDialog = false },
            onChooseAddBill = { showAddBillDialog = true },
            onChooseAddDebt = { showAddDebtDialog = true }
        )
    }

    if (showAddHypotheticalDialog) {
        AddHypotheticalExpenseDialog(
            onDismiss = { showAddHypotheticalDialog = false },
            onAdd = { name, amount, type, dueDay ->
                viewModel.onEvent(DebtsCashFlowUiEvent.AddHypotheticalItem(name, amount, type, dueDay))
            }
        )
    }

    if (showEditIncomeDialog) {
        EditProjectedIncomeDialog(
            currentIncome = uiState.projectedSummary.projectedIncomePerPaycheck,
            currencyFormat = currencyFormat,
            onDismiss = { showEditIncomeDialog = false },
            onSave = { viewModel.onEvent(DebtsCashFlowUiEvent.UpdateProjectedIncome(it)) }
        )
    }

    itemToEditScenario?.let { item ->
        EditScenarioAmountDialog(
            item = item,
            currencyFormat = currencyFormat,
            onDismiss = { itemToEditScenario = null },
            onSave = { viewModel.onEvent(DebtsCashFlowUiEvent.UpdateScenarioItemAmount(item.id, it)) }
        )
    }

    billToPay?.let { bill ->
        ConfirmPayBillDialog(
            bill = bill,
            currencyFormat = currencyFormat,
            onDismiss = { billToPay = null },
            onConfirm = {
                viewModel.onEvent(DebtsCashFlowUiEvent.PayBill(bill))
                billToPay = null
            }
        )
    }

    debtToEdit?.let { editing ->
        EditDebtDialog(
            debt = editing,
            onDismiss = { debtToEdit = null },
            onSave = { name, curBal, origBal, apr, minPay, dueDay, type ->
                viewModel.onEvent(DebtsCashFlowUiEvent.EditDebt(editing.id, name, curBal, origBal, apr, minPay, dueDay, type))
                debtToEdit = null
            },
            onDelete = {
                debtToDelete = editing
                debtToEdit = null
            }
        )
    }

    debtToDelete?.let { target ->
        DeleteDebtConfirmDialog(
            debtName = target.name,
            onConfirm = {
                viewModel.onEvent(DebtsCashFlowUiEvent.DeleteDebt(target))
                debtToDelete = null
            },
            onDismiss = { debtToDelete = null }
        )
    }

    debtToPay?.let { debt ->
        PayDebtDialog(
            debt = debt,
            currencyFormat = currencyFormat,
            onDismiss = { debtToPay = null },
            onConfirmPayment = { amount ->
                viewModel.onEvent(DebtsCashFlowUiEvent.PayDebt(debt, amount))
                debtToPay = null
            }
        )
    }
}
