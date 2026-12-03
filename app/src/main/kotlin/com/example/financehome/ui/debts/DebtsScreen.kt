package com.example.financehome.ui.debts

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.Debt
import com.example.financehome.domain.BillCycleStatus
import com.example.financehome.domain.DebtCycleStatus
import com.example.financehome.domain.ObligationsSummaryInsights
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import com.example.financehome.ui.theme.ColorWarning
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

enum class ObligationTab { ALL, BILLS, DEBTS, PROJECTED }
private enum class ObligationFilter { ALL, BEFORE_PAYDAY, BILLS, DEBTS }

sealed class UnifiedObligation {
    data class BillObligation(val status: BillCycleStatus) : UnifiedObligation()
    data class DebtObligation(val status: DebtCycleStatus) : UnifiedObligation()

    val id: String
        get() = when (this) {
            is BillObligation -> "bill_${status.bill.id}"
            is DebtObligation -> "debt_${status.debt.id}"
        }

    val displayDueDate: LocalDate
        get() = when (this) {
            is BillObligation -> status.displayDueDate
            is DebtObligation -> status.displayDueDate
        }

    val isPaidOrSettled: Boolean
        get() = when (this) {
            is BillObligation -> status.isPaidThisCycle
            is DebtObligation -> status.isPaidThisCycle || status.isSettledInFull
        }

    val isDueBeforeNextPaycheck: Boolean
        get() = when (this) {
            is BillObligation -> status.isDueBeforeNextPaycheck
            is DebtObligation -> status.isDueBeforeNextPaycheck
        }

    val name: String
        get() = when (this) {
            is BillObligation -> status.bill.name
            is DebtObligation -> status.debt.name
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
    var showSettledSection by remember { mutableStateOf(true) }

    var showAddDebtDialog by remember { mutableStateOf(false) }
    var showAddBillDialog by remember { mutableStateOf(false) }
    var showAddObligationChoiceDialog by remember { mutableStateOf(false) }
    var showAddHypotheticalDialog by remember { mutableStateOf(false) }
    var showEditIncomeDialog by remember { mutableStateOf(false) }
    var itemToEditScenario by remember { mutableStateOf<ProjectedScenarioItem?>(null) }

    var debtToEdit by remember { mutableStateOf<Debt?>(null) }
    var debtToPay by remember { mutableStateOf<Debt?>(null) }
    var debtToDelete by remember { mutableStateOf<Debt?>(null) }

    var billStatusToPay by remember { mutableStateOf<BillCycleStatus?>(null) }
    var billToEdit by remember { mutableStateOf<Bill?>(null) }
    var billToDelete by remember { mutableStateOf<Bill?>(null) }
    var selectedBillIdForSheet by remember { mutableStateOf<String?>(null) }

    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale.US) }
    val summary = uiState.obligationsSummary

    BackHandler(enabled = showProjectionsView) {
        showProjectionsView = false
    }

    val allObligations = remember(uiState.billStatuses, uiState.debtStatuses) {
        val b = uiState.billStatuses.map { UnifiedObligation.BillObligation(it) }
        val d = uiState.debtStatuses.map { UnifiedObligation.DebtObligation(it) }
        (b + d).sortedWith(
            compareBy<UnifiedObligation>(
                { if (it.isPaidOrSettled) 1 else 0 },
                { it.displayDueDate },
                { it.name.lowercase() }
            )
        )
    }

    val beforePaydayItems = remember(allObligations) {
        allObligations.filter { it.isDueBeforeNextPaycheck }
    }

    val selectedBillStatusForSheet = remember(selectedBillIdForSheet, uiState.billStatuses) {
        selectedBillIdForSheet?.let { id -> uiState.billStatuses.firstOrNull { it.bill.id == id } }
    }

    Scaffold(
        topBar = {
            if (showProjectionsView) {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { showProjectionsView = false }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Bills & Debt")
                        }
                    },
                    title = {
                        Text(
                            text = "What-If Projections",
                            fontWeight = FontWeight.Bold
                        )
                    },
                    actions = {
                        IconButton(onClick = { showAddHypotheticalDialog = true }) {
                            Icon(Icons.Default.Add, contentDescription = "Add Simulated Expense")
                        }
                    }
                )
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    if (showProjectionsView) {
                        showAddHypotheticalDialog = true
                    } else {
                        when (activeFilter) {
                            ObligationFilter.ALL, ObligationFilter.BEFORE_PAYDAY -> showAddObligationChoiceDialog = true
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
                            ObligationFilter.ALL, ObligationFilter.BEFORE_PAYDAY -> "Add Obligation"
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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!showProjectionsView) {
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    ObligationsHeroCard(
                        summary = summary,
                        hasDebts = uiState.debts.isNotEmpty(),
                        currencyFormat = currencyFormat,
                        onBeforePaydayClick = { activeFilter = ObligationFilter.BEFORE_PAYDAY }
                    )
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LazyRow(
                            modifier = Modifier.weight(1f),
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
                                    selected = activeFilter == ObligationFilter.BEFORE_PAYDAY,
                                    onClick = { activeFilter = ObligationFilter.BEFORE_PAYDAY },
                                    label = { Text("Before Payday (${beforePaydayItems.size})") }
                                )
                            }
                            item {
                                FilterChip(
                                    selected = activeFilter == ObligationFilter.BILLS,
                                    onClick = { activeFilter = ObligationFilter.BILLS },
                                    label = { Text("Bills (${uiState.billStatuses.size})") }
                                )
                            }
                            item {
                                FilterChip(
                                    selected = activeFilter == ObligationFilter.DEBTS,
                                    onClick = { activeFilter = ObligationFilter.DEBTS },
                                    label = { Text("Debts (${uiState.debtStatuses.size})") }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        FilledTonalButton(
                            onClick = { showProjectionsView = true },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Icon(Icons.Default.AutoGraph, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("What-If", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                when (activeFilter) {
                    ObligationFilter.ALL -> {
                        if (allObligations.isEmpty()) {
                            item { EmptyAllObligationsCard(onAddObligation = { showAddObligationChoiceDialog = true }) }
                        } else {
                            val activeItems = allObligations.filter { !it.isPaidOrSettled }
                            val settledItems = allObligations.filter { it.isPaidOrSettled }

                            items(activeItems, key = { it.id }) { item ->
                                when (item) {
                                    is UnifiedObligation.BillObligation -> BillCardItem(
                                        status = item.status,
                                        currencyFormat = currencyFormat,
                                        onClick = { selectedBillIdForSheet = item.status.bill.id },
                                        onTogglePaid = {
                                            viewModel.onEvent(DebtsCashFlowUiEvent.ToggleBillPaid(item.status.bill, item.status.actionTargetDate))
                                        },
                                        onPayBill = { billStatusToPay = item.status },
                                        onEdit = { billToEdit = item.status.bill },
                                        onDelete = { billToDelete = item.status.bill }
                                    )
                                    is UnifiedObligation.DebtObligation -> DebtCardItem(
                                        status = item.status,
                                        activeStrategy = uiState.selectedPayoffStrategy,
                                        currencyFormat = currencyFormat,
                                        onClick = { onDebtSelected(item.status.debt) },
                                        onEdit = { debtToEdit = item.status.debt },
                                        onPay = { debtToPay = item.status.debt },
                                        onTogglePaid = {
                                            viewModel.onEvent(DebtsCashFlowUiEvent.ToggleDebtPaid(item.status.debt, item.status.actionTargetDate))
                                        },
                                        onDelete = { debtToDelete = item.status.debt }
                                    )
                                }
                            }

                            if (settledItems.isNotEmpty()) {
                                item(key = "settled_header_all") {
                                    SettledGroupHeader(
                                        count = settledItems.size,
                                        expanded = showSettledSection,
                                        onToggle = { showSettledSection = !showSettledSection }
                                    )
                                }
                                if (showSettledSection) {
                                    items(settledItems, key = { it.id }) { item ->
                                        when (item) {
                                            is UnifiedObligation.BillObligation -> BillCardItem(
                                                status = item.status,
                                                currencyFormat = currencyFormat,
                                                onClick = { selectedBillIdForSheet = item.status.bill.id },
                                                onTogglePaid = {
                                                    viewModel.onEvent(DebtsCashFlowUiEvent.ToggleBillPaid(item.status.bill, item.status.actionTargetDate))
                                                },
                                                onPayBill = { billStatusToPay = item.status },
                                                onEdit = { billToEdit = item.status.bill },
                                                onDelete = { billToDelete = item.status.bill }
                                            )
                                            is UnifiedObligation.DebtObligation -> DebtCardItem(
                                                status = item.status,
                                                activeStrategy = uiState.selectedPayoffStrategy,
                                                currencyFormat = currencyFormat,
                                                onClick = { onDebtSelected(item.status.debt) },
                                                onEdit = { debtToEdit = item.status.debt },
                                                onPay = { debtToPay = item.status.debt },
                                                onTogglePaid = {
                                                    viewModel.onEvent(DebtsCashFlowUiEvent.ToggleDebtPaid(item.status.debt, item.status.actionTargetDate))
                                                },
                                                onDelete = { debtToDelete = item.status.debt }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    ObligationFilter.BEFORE_PAYDAY -> {
                        if (allObligations.isEmpty()) {
                            item { EmptyAllObligationsCard(onAddObligation = { showAddObligationChoiceDialog = true }) }
                        } else if (beforePaydayItems.isEmpty()) {
                            val payDateStr = summary.nextPaydayDate.format(DateTimeFormatter.ofPattern("MMM d", Locale.US))
                            item {
                                EmptyObligationPlaceholder(
                                    icon = Icons.Default.CheckCircle,
                                    title = "All caught up before $payDateStr!",
                                    body = "You have no unpaid bills or debt minimums due before your next paycheck.",
                                    ctaLabel = "View All Obligations",
                                    onClick = { activeFilter = ObligationFilter.ALL }
                                )
                            }
                        } else {
                            items(beforePaydayItems, key = { "bp_${it.id}" }) { item ->
                                when (item) {
                                    is UnifiedObligation.BillObligation -> BillCardItem(
                                        status = item.status,
                                        currencyFormat = currencyFormat,
                                        onClick = { selectedBillIdForSheet = item.status.bill.id },
                                        onTogglePaid = {
                                            viewModel.onEvent(DebtsCashFlowUiEvent.ToggleBillPaid(item.status.bill, item.status.actionTargetDate))
                                        },
                                        onPayBill = { billStatusToPay = item.status },
                                        onEdit = { billToEdit = item.status.bill },
                                        onDelete = { billToDelete = item.status.bill }
                                    )
                                    is UnifiedObligation.DebtObligation -> DebtCardItem(
                                        status = item.status,
                                        activeStrategy = uiState.selectedPayoffStrategy,
                                        currencyFormat = currencyFormat,
                                        onClick = { onDebtSelected(item.status.debt) },
                                        onEdit = { debtToEdit = item.status.debt },
                                        onPay = { debtToPay = item.status.debt },
                                        onTogglePaid = {
                                            viewModel.onEvent(DebtsCashFlowUiEvent.ToggleDebtPaid(item.status.debt, item.status.actionTargetDate))
                                        },
                                        onDelete = { debtToDelete = item.status.debt }
                                    )
                                }
                            }
                        }
                    }

                    ObligationFilter.BILLS -> {
                        if (uiState.billStatuses.isEmpty()) {
                            item { EmptyBillsCard(onAddBill = { showAddBillDialog = true }) }
                        } else {
                            val activeBills = uiState.billStatuses.filter { !it.isPaidThisCycle }
                            val settledBills = uiState.billStatuses.filter { it.isPaidThisCycle }

                            items(activeBills, key = { it.bill.id }) { status ->
                                BillCardItem(
                                    status = status,
                                    currencyFormat = currencyFormat,
                                    onClick = { selectedBillIdForSheet = status.bill.id },
                                    onTogglePaid = {
                                        viewModel.onEvent(DebtsCashFlowUiEvent.ToggleBillPaid(status.bill, status.actionTargetDate))
                                    },
                                    onPayBill = { billStatusToPay = status },
                                    onEdit = { billToEdit = status.bill },
                                    onDelete = { billToDelete = status.bill }
                                )
                            }

                            if (settledBills.isNotEmpty()) {
                                item(key = "settled_header_bills") {
                                    SettledGroupHeader(
                                        count = settledBills.size,
                                        expanded = showSettledSection,
                                        onToggle = { showSettledSection = !showSettledSection }
                                    )
                                }
                                if (showSettledSection) {
                                    items(settledBills, key = { it.bill.id }) { status ->
                                        BillCardItem(
                                            status = status,
                                            currencyFormat = currencyFormat,
                                            onClick = { selectedBillIdForSheet = status.bill.id },
                                            onTogglePaid = {
                                                viewModel.onEvent(DebtsCashFlowUiEvent.ToggleBillPaid(status.bill, status.actionTargetDate))
                                            },
                                            onPayBill = { billStatusToPay = status },
                                            onEdit = { billToEdit = status.bill },
                                            onDelete = { billToDelete = status.bill }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    ObligationFilter.DEBTS -> {
                        if (uiState.debtStatuses.isEmpty()) {
                            item { EmptyDebtsCard(onAddDebt = { showAddDebtDialog = true }) }
                        } else {
                            item {
                                DebtPayoffOptimizerCard(
                                    comparison = uiState.multiDebtComparison,
                                    selectedStrategy = uiState.selectedPayoffStrategy,
                                    priorityDebtStatus = uiState.debtStatuses.firstOrNull { it.isPriorityTarget },
                                    currentExtra = uiState.extraMonthlyPayoffBudget,
                                    availableFreeCashHint = maxOf(0.0, uiState.safeToSpendStatus.remainingSafeToSpend),
                                    currencyFormat = currencyFormat,
                                    onExtraChanged = { viewModel.onEvent(DebtsCashFlowUiEvent.SetExtraMonthlyPayoffBudget(it)) },
                                    onStrategySelected = { viewModel.onEvent(DebtsCashFlowUiEvent.SetPayoffStrategy(it)) }
                                )
                            }
                            val activeDebts = uiState.debtStatuses.filter { !it.isPaidThisCycle && !it.isSettledInFull }
                            val settledDebts = uiState.debtStatuses.filter { it.isPaidThisCycle || it.isSettledInFull }

                            items(activeDebts, key = { it.debt.id }) { status ->
                                DebtCardItem(
                                    status = status,
                                    activeStrategy = uiState.selectedPayoffStrategy,
                                    currencyFormat = currencyFormat,
                                    onClick = { onDebtSelected(status.debt) },
                                    onEdit = { debtToEdit = status.debt },
                                    onPay = { debtToPay = status.debt },
                                    onTogglePaid = {
                                        viewModel.onEvent(DebtsCashFlowUiEvent.ToggleDebtPaid(status.debt, status.actionTargetDate))
                                    },
                                    onDelete = { debtToDelete = status.debt }
                                )
                            }

                            if (settledDebts.isNotEmpty()) {
                                item(key = "settled_header_debts") {
                                    SettledGroupHeader(
                                        count = settledDebts.size,
                                        expanded = showSettledSection,
                                        onToggle = { showSettledSection = !showSettledSection }
                                    )
                                }
                                if (showSettledSection) {
                                    items(settledDebts, key = { it.debt.id }) { status ->
                                        DebtCardItem(
                                            status = status,
                                            activeStrategy = uiState.selectedPayoffStrategy,
                                            currencyFormat = currencyFormat,
                                            onClick = { onDebtSelected(status.debt) },
                                            onEdit = { debtToEdit = status.debt },
                                            onPay = { debtToPay = status.debt },
                                            onTogglePaid = {
                                                viewModel.onEvent(DebtsCashFlowUiEvent.ToggleDebtPaid(status.debt, status.actionTargetDate))
                                            },
                                            onDelete = { debtToDelete = status.debt }
                                        )
                                    }
                                }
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

    selectedBillStatusForSheet?.let { status ->
        BillDetailBottomSheet(
            status = status,
            paymentHistory = uiState.billPaymentHistory[status.bill.id].orEmpty(),
            nextPaydayDate = summary.nextPaydayDate,
            currencyFormat = currencyFormat,
            onDismiss = { selectedBillIdForSheet = null },
            onPayBill = {
                selectedBillIdForSheet = null
                billStatusToPay = status
            },
            onTogglePaid = {
                viewModel.onEvent(DebtsCashFlowUiEvent.ToggleBillPaid(status.bill, status.actionTargetDate))
            },
            onEditBill = {
                selectedBillIdForSheet = null
                billToEdit = status.bill
            },
            onDeleteBill = {
                selectedBillIdForSheet = null
                billToDelete = status.bill
            }
        )
    }

    if (showAddBillDialog) {
        AddBillDialog(
            onDismiss = { showAddBillDialog = false },
            onAddBill = { name, amount, dueDay, category, isAutoPay, notes, recurrence, nextDueEpoch ->
                viewModel.onEvent(
                    DebtsCashFlowUiEvent.AddBill(
                        name = name,
                        amount = amount,
                        dueDayOfMonth = dueDay,
                        category = category,
                        isAutoPay = isAutoPay,
                        notes = notes,
                        recurrence = recurrence,
                        nextDueDateEpochDay = nextDueEpoch
                    )
                )
                showAddBillDialog = false
            }
        )
    }

    billToEdit?.let { editing ->
        EditBillDialog(
            bill = editing,
            onDismiss = { billToEdit = null },
            onSave = { name, amount, dueDay, category, isAutoPay, notes, recurrence, nextDueEpoch ->
                viewModel.onEvent(
                    DebtsCashFlowUiEvent.EditBill(
                        id = editing.id,
                        name = name,
                        amount = amount,
                        dueDayOfMonth = dueDay,
                        category = category,
                        isAutoPay = isAutoPay,
                        notes = notes,
                        recurrence = recurrence,
                        nextDueDateEpochDay = nextDueEpoch
                    )
                )
                billToEdit = null
            },
            onDelete = {
                billToDelete = editing
                billToEdit = null
            }
        )
    }

    billToDelete?.let { target ->
        DeleteBillConfirmDialog(
            billName = target.name,
            onConfirm = {
                viewModel.onEvent(DebtsCashFlowUiEvent.DeleteBill(target))
                billToDelete = null
            },
            onDismiss = { billToDelete = null }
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

    billStatusToPay?.let { status ->
        ConfirmPayBillDialog(
            bill = status.bill,
            dueDate = status.actionTargetDate,
            currencyFormat = currencyFormat,
            onDismiss = { billStatusToPay = null },
            onConfirm = { actualAmount, updateRecurringDefault ->
                viewModel.onEvent(
                    DebtsCashFlowUiEvent.PayBill(
                        bill = status.bill,
                        targetDate = status.actionTargetDate,
                        paymentAmount = actualAmount,
                        updateRecurringAmount = updateRecurringDefault
                    )
                )
                billStatusToPay = null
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

@Composable
private fun ObligationsHeroCard(
    summary: ObligationsSummaryInsights,
    hasDebts: Boolean,
    currencyFormat: NumberFormat,
    onBeforePaydayClick: () -> Unit
) {
    val shortFormatter = remember { DateTimeFormatter.ofPattern("MMM d", Locale.US) }
    val nextPayStr = summary.nextPaydayDate.format(shortFormatter)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Monthly Fixed Obligations",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = when {
                        summary.overdueCount > 0 -> ColorExpense.copy(alpha = 0.14f)
                        summary.dueBeforeNextPaycheckCount > 0 -> ColorWarning.copy(alpha = 0.16f)
                        else -> ColorIncome.copy(alpha = 0.14f)
                    },
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onBeforePaydayClick)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        val pillColor = when {
                            summary.overdueCount > 0 -> ColorExpense
                            summary.dueBeforeNextPaycheckCount > 0 -> ColorWarning
                            else -> ColorIncome
                        }
                        Icon(Icons.Default.Schedule, contentDescription = null, tint = pillColor, modifier = Modifier.size(13.dp))
                        Text(
                            text = when {
                                summary.overdueCount > 0 -> "${summary.overdueCount} Overdue"
                                summary.dueBeforeNextPaycheckCount > 0 -> "${summary.dueBeforeNextPaycheckCount} Due Before $nextPayStr"
                                else -> "Next Pay $nextPayStr"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                            color = pillColor
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Text(
                    text = currencyFormat.format(summary.totalMonthlyFixedNut) + "/mo",
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = "Bills ${currencyFormat.format(summary.totalMonthlyBillsNormalized)} • Mins ${currencyFormat.format(summary.totalMonthlyDebtMinimums)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 8.dp, bottom = 3.dp)
                )
            }

            if (summary.totalCountThisMonth > 0) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "This Month: ${summary.paidCountThisMonth}/${summary.totalCountThisMonth} settled (${currencyFormat.format(summary.thisMonthPaidTotal)})",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (summary.thisMonthRemainingTotal <= 0.01) {
                                "All settled"
                            } else {
                                "${currencyFormat.format(summary.thisMonthRemainingTotal)} left"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                color = if (summary.thisMonthRemainingTotal <= 0.01) ColorIncome else MaterialTheme.colorScheme.onSurface
                            )
                        )
                    }
                    LinearProgressIndicator(
                        progress = { summary.thisMonthPaidFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = ColorIncome,
                        trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onBeforePaydayClick)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "Per-Check Reserve",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = currencyFormat.format(summary.perPaycheckReserve),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            softWrap = false
                        )
                        Text(
                            text = if (summary.dueBeforeNextPaycheckCount > 0) {
                                "${currencyFormat.format(summary.dueBeforeNextPaycheckTotal)} due before $nextPayStr"
                            } else {
                                "Clear before $nextPayStr"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = if (summary.dueBeforeNextPaycheckCount > 0) ColorWarning else ColorIncome,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "Total Debt",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = currencyFormat.format(summary.totalCurrentDebt),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Bold,
                                color = if (summary.totalCurrentDebt <= 0.01) ColorIncome else MaterialTheme.colorScheme.onSurface
                            ),
                            maxLines = 1,
                            softWrap = false
                        )
                        val paidPct = (summary.overallDebtPayoffFraction * 100f).roundToInt()
                        Text(
                            text = when {
                                summary.totalCurrentDebt > 0.01 && summary.totalMonthlyInterestBurn >= 0.5 ->
                                    "$paidPct% paid • ~${currencyFormat.format(summary.totalMonthlyInterestBurn)}/mo int"
                                summary.totalCurrentDebt > 0.01 -> "$paidPct% paid off"
                                hasDebts -> "All debts paid off!"
                                else -> "No active debt"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettledGroupHeader(
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onToggle)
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
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = ColorIncome, modifier = Modifier.size(16.dp))
                Text(
                    text = "Settled This Cycle ($count)",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (expanded) "Collapse" else "Expand",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
