/**
 * WHAT THIS FILE IS:
 * This is the main **Bills & Debt** tab (`DebtsScreen`). It gives you one unified checklist of
 * every recurring bill and debt minimum payment, sorted by due date with unpaid items on top and
 * settled items tucked into a collapsible "Settled This Cycle" section—plus a toggleable
 * **"What-If Projections"** mode for simulating budget changes safely.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Reads live `DebtsCashFlowUiState` from `DebtsViewModel` (the same ViewModel used by Cash Flow).
 * - Uses `BillCardItem` / `DebtCardItem` (`DebtsObligationCards.kt`), `DebtPayoffOptimizerCard`
 *   (`DebtPayoffOptimizerCard.kt`), `BillDetailBottomSheet` (`BillDetailBottomSheet.kt`),
 *   `ProjectedHeroCard` / `ProjectedScenarioItemCard` (`ProjectedScenarioComponents.kt`), and
 *   the add/edit/pay/delete popups (`DebtsDialogs.kt`).
 * - Tapping a debt card calls `onDebtSelected(debt)` to navigate to `DebtDetailScreen`.
 *
 * SAFE TO EDIT vs. LEAVE ALONE:
 * - SAFE: Filter chip labels (`"All"`, `"Before Payday"`, `"Bills"`, `"Debts"`), button labels,
 *   and spacing/corner radii.
 * - LEAVE ALONE: `BackHandler` for leaving What-If mode, unique `LazyColumn` `key = { ... }` values
 *   (changing keys breaks smooth list animations), and `viewModel.onEvent(...)` wiring.
 */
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
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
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

/** Filter tabs across the top of the Bills & Debt screen. */
private enum class ObligationFilter { ALL, BEFORE_PAYDAY, BILLS, DEBTS }

/** Sort order options for the Bills & Debt checklist. */
private enum class ObligationSortOption(val label: String) {
    DUE_DATE("Due Date"),
    AMOUNT_DESC("Amount: High → Low"),
    APR_DESC("Highest APR"),
    NAME("Name (A–Z)")
}

/**
 * Wrapper ("sealed class") that lets bills and debts sit together in one combined sorted list
 * while keeping their distinct `BillCycleStatus` and `DebtCycleStatus` details intact.
 */
sealed class UnifiedObligation {
    data class BillObligation(val status: BillCycleStatus) : UnifiedObligation()
    data class DebtObligation(val status: DebtCycleStatus) : UnifiedObligation()

    /** Unique stable ID used as the `LazyColumn` item key (`bill_<id>` or `debt_<id>`). */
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

    /** Primary dollar amount shown on the card (used when sorting high-to-low). */
    val sortAmount: Double
        get() = when (this) {
            is BillObligation -> status.bill.amount
            is DebtObligation -> status.debt.currentBalance
        }

    /** Annual interest rate for debts, or -1.0 so bills sort after debts when sorting by APR. */
    val aprForSort: Double
        get() = when (this) {
            is BillObligation -> -1.0
            is DebtObligation -> status.debt.apr
        }

    /** Returns true if the obligation's name or category/type matches [query]. */
    fun matchesQuery(query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        return when (this) {
            is BillObligation -> status.bill.name.contains(q, ignoreCase = true) ||
                status.bill.category.contains(q, ignoreCase = true)
            is DebtObligation -> status.debt.name.contains(q, ignoreCase = true) ||
                status.debt.type.name.replace('_', ' ').contains(q, ignoreCase = true)
        }
    }
}

/** Sorts an active or settled list of obligations according to the user's chosen [option]. */
private fun sortObligations(
    items: List<UnifiedObligation>,
    option: ObligationSortOption
): List<UnifiedObligation> {
    return when (option) {
        ObligationSortOption.DUE_DATE -> items.sortedWith(
            compareBy<UnifiedObligation>({ it.displayDueDate }, { it.name.lowercase(Locale.US) })
        )
        ObligationSortOption.AMOUNT_DESC -> items.sortedWith(
            compareByDescending<UnifiedObligation> { it.sortAmount }
                .thenBy { it.displayDueDate }
                .thenBy { it.name.lowercase(Locale.US) }
        )
        ObligationSortOption.APR_DESC -> items.sortedWith(
            compareByDescending<UnifiedObligation> { it.aprForSort }
                .thenBy { it.displayDueDate }
                .thenBy { it.name.lowercase(Locale.US) }
        )
        ObligationSortOption.NAME -> items.sortedWith(
            compareBy<UnifiedObligation>({ it.name.lowercase(Locale.US) }, { it.displayDueDate })
        )
    }
}

/**
 * Root composable for the **Bills & Debt** screen.
 *
 * Watches `viewModel.uiState`, manages temporary dialog/sheet state locally with `remember`, and
 * switches cleanly between the normal Obligations list and the "What-If Projections" sandbox.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebtsScreen(
    viewModel: DebtsViewModel,
    onDebtSelected: (Debt) -> Unit,
    modifier: Modifier = Modifier
) {
    // Collects live updates from DebtsViewModel whenever bills, debts, occurrences, or paychecks change.
    val uiState by viewModel.uiState.collectAsState()

    // Local screen-only UI states (saved across configuration changes/navigation for filter, search, sort, and settled collapse).
    var activeFilter by rememberSaveable { mutableStateOf(ObligationFilter.ALL) }
    var showProjectionsView by remember { mutableStateOf(false) }
    var showSettledSection by rememberSaveable { mutableStateOf(true) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var sortOption by rememberSaveable { mutableStateOf(ObligationSortOption.DUE_DATE) }
    var expandOptimizerOnAll by rememberSaveable { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }

    // Confirmation state when the user taps an already-paid obligation to unmark it.
    var pendingUnmarkBillStatus by remember { mutableStateOf<BillCycleStatus?>(null) }
    var pendingUnmarkDebtStatus by remember { mutableStateOf<DebtCycleStatus?>(null) }

    var showAddDebtDialog by remember { mutableStateOf(false) }
    var showAddBillDialog by remember { mutableStateOf(false) }
    var showAddObligationChoiceDialog by remember { mutableStateOf(false) }
    var showAddHypotheticalDialog by remember { mutableStateOf(false) }
    var showEditIncomeDialog by remember { mutableStateOf(false) }
    var itemToEditScenario by remember { mutableStateOf<ProjectedScenarioItem?>(null) }

    var debtToEdit by remember { mutableStateOf<Debt?>(null) }
    var debtStatusToPay by remember { mutableStateOf<DebtCycleStatus?>(null) }
    var debtToDelete by remember { mutableStateOf<Debt?>(null) }

    var billStatusToPay by remember { mutableStateOf<BillCycleStatus?>(null) }
    var billToEdit by remember { mutableStateOf<Bill?>(null) }
    var billToDelete by remember { mutableStateOf<Bill?>(null) }
    var selectedBillIdForSheet by remember { mutableStateOf<String?>(null) }

    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale.US) }
    val summary = uiState.obligationsSummary

    // Intercept the Android system Back gesture when in What-If Projections so it returns to Bills & Debt.
    BackHandler(enabled = showProjectionsView) {
        showProjectionsView = false
    }

    // Merge bills and debts into one list sorted: unpaid first (0) before settled (1), then earliest due date, then A-Z.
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

    val baseItemsForTab = when (activeFilter) {
        ObligationFilter.ALL -> allObligations
        ObligationFilter.BEFORE_PAYDAY -> beforePaydayItems
        ObligationFilter.BILLS -> uiState.billStatuses.map { UnifiedObligation.BillObligation(it) }
        ObligationFilter.DEBTS -> uiState.debtStatuses.map { UnifiedObligation.DebtObligation(it) }
    }
    val filteredItems = remember(baseItemsForTab, searchQuery) {
        if (searchQuery.isBlank()) baseItemsForTab else baseItemsForTab.filter { it.matchesQuery(searchQuery) }
    }
    val activeItems = remember(filteredItems, sortOption) {
        sortObligations(filteredItems.filter { !it.isPaidOrSettled }, sortOption)
    }
    val settledItems = remember(filteredItems, sortOption) {
        sortObligations(filteredItems.filter { it.isPaidOrSettled }, sortOption)
    }

    // Resolve the live BillCycleStatus for the open bottom sheet so paying/marking it updates the sheet immediately.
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
            // Context-aware '+' button: adds a hypothetical item in What-If mode, or a bill/debt in normal mode.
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
                .testTag("debts_obligations_list")
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!showProjectionsView) {
                // --- NORMAL BILLS & DEBT VIEW ---
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    ObligationsHeroCard(
                        summary = summary,
                        hasDebts = uiState.debts.isNotEmpty(),
                        currencyFormat = currencyFormat,
                        onBeforePaydayClick = { activeFilter = ObligationFilter.BEFORE_PAYDAY }
                    )
                }

                // Filter chip strip + "What-If" sandbox toggle button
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

                // Search bar + Sort dropdown row below the filter chips.
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search bills & debts...", style = MaterialTheme.typography.bodySmall) },
                            leadingIcon = {
                                Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(Icons.Default.Close, contentDescription = "Clear Search", modifier = Modifier.size(18.dp))
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            textStyle = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )

                        Box {
                            FilterChip(
                                selected = sortOption != ObligationSortOption.DUE_DATE,
                                onClick = { showSortMenu = true },
                                leadingIcon = {
                                    Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Sort Obligations", modifier = Modifier.size(16.dp))
                                },
                                label = {
                                    Text(
                                        text = sortOption.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                            DropdownMenu(
                                expanded = showSortMenu,
                                onDismissRequest = { showSortMenu = false }
                            ) {
                                ObligationSortOption.entries.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(option.label) },
                                        leadingIcon = {
                                            if (sortOption == option) {
                                                Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                            }
                                        },
                                        onClick = {
                                            sortOption = option
                                            showSortMenu = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // Local helper composable to draw either a BillCardItem or a DebtCardItem cleanly.
                // Guard un-marking already-paid obligations behind a confirmation dialog.
                @Composable
                fun ObligationRow(item: UnifiedObligation) {
                    when (item) {
                        is UnifiedObligation.BillObligation -> BillCardItem(
                            status = item.status,
                            currencyFormat = currencyFormat,
                            onClick = { selectedBillIdForSheet = item.status.bill.id },
                            onTogglePaid = {
                                if (item.status.isPaidThisCycle) {
                                    pendingUnmarkBillStatus = item.status
                                } else {
                                    viewModel.onEvent(DebtsCashFlowUiEvent.ToggleBillPaid(item.status.bill, item.status.actionTargetDate))
                                }
                            },
                            onPayBill = { billStatusToPay = item.status },
                            onEdit = { billToEdit = item.status.bill },
                            onDelete = { billToDelete = item.status.bill },
                            onUndoLastPaid = item.status.lastSettledDate?.let { settledDate ->
                                {
                                    viewModel.onEvent(
                                        DebtsCashFlowUiEvent.ToggleBillPaid(item.status.bill, settledDate)
                                    )
                                }
                            }
                        )
                        is UnifiedObligation.DebtObligation -> DebtCardItem(
                            status = item.status,
                            activeStrategy = uiState.selectedPayoffStrategy,
                            currencyFormat = currencyFormat,
                            onClick = { onDebtSelected(item.status.debt) },
                            onEdit = { debtToEdit = item.status.debt },
                            onPay = { debtStatusToPay = item.status },
                            onTogglePaid = {
                                if (item.status.isPaidThisCycle) {
                                    pendingUnmarkDebtStatus = item.status
                                } else {
                                    viewModel.onEvent(DebtsCashFlowUiEvent.ToggleDebtPaid(item.status.debt, item.status.actionTargetDate))
                                }
                            },
                            onDelete = { debtToDelete = item.status.debt }
                        )
                    }
                }

                if (filteredItems.isEmpty()) {
                    if (baseItemsForTab.isNotEmpty() && searchQuery.isNotBlank()) {
                        item {
                            EmptyObligationPlaceholder(
                                icon = Icons.Default.SearchOff,
                                title = "No matching obligations",
                                body = "No bills or debts matched \"${searchQuery.trim()}\".",
                                ctaLabel = "Clear Search",
                                onClick = { searchQuery = "" }
                            )
                        }
                    } else {
                        when (activeFilter) {
                            ObligationFilter.ALL -> item { EmptyAllObligationsCard(onAddObligation = { showAddObligationChoiceDialog = true }) }
                            ObligationFilter.BILLS -> item { EmptyBillsCard(onAddBill = { showAddBillDialog = true }) }
                            ObligationFilter.DEBTS -> item { EmptyDebtsCard(onAddDebt = { showAddDebtDialog = true }) }
                            ObligationFilter.BEFORE_PAYDAY -> {
                                if (allObligations.isEmpty()) {
                                    item { EmptyAllObligationsCard(onAddObligation = { showAddObligationChoiceDialog = true }) }
                                } else {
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
                                }
                            }
                        }
                    }
                } else {
                    // On the All filter when active debts exist, show a compact collapsible Debt Payoff Strategy card.
                    if (activeFilter == ObligationFilter.ALL && uiState.debtStatuses.any { !it.isSettledInFull }) {
                        item(key = "all_payoff_strategy_card") {
                            val priorityDebt = uiState.debtStatuses.firstOrNull { it.isPriorityTarget && !it.isSettledInFull }
                                ?: uiState.debtStatuses.firstOrNull { !it.isSettledInFull }
                            val strategyLabel = if (uiState.selectedPayoffStrategy == com.example.financehome.domain.PayoffStrategy.AVALANCHE) {
                                "Avalanche"
                            } else {
                                "Snowball"
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = "Debt Payoff Strategy",
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                            )
                                            Text(
                                                text = priorityDebt?.let {
                                                    "$strategyLabel • #1 ${it.debt.name} (${String.format(Locale.US, "%.2f%%", it.debt.apr * 100.0)} APR)"
                                                } ?: strategyLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        TextButton(onClick = { expandOptimizerOnAll = !expandOptimizerOnAll }) {
                                            Text(if (expandOptimizerOnAll) "Hide" else "Show Optimizer")
                                        }
                                    }
                                }
                                if (expandOptimizerOnAll) {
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
                            }
                        }
                    }

                    // On the Debts filter, show the interactive Snowball vs. Avalanche optimizer card at the top.
                    if (activeFilter == ObligationFilter.DEBTS) {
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
                    }

                    // Split visible items into unpaid active obligations (grouped into Due This Cycle vs Upcoming Later)
                    // and already-settled items, sorted by sortOption.
                    val keyPrefix = activeFilter.name.lowercase(Locale.US)
                    if (activeFilter != ObligationFilter.BEFORE_PAYDAY) {
                        val dueThisCycle = activeItems.filter { it.isDueBeforeNextPaycheck }
                        val upcomingLater = activeItems.filter { !it.isDueBeforeNextPaycheck }
                        if (dueThisCycle.isNotEmpty()) {
                            val dueSum = dueThisCycle.sumOf {
                                when (it) {
                                    is UnifiedObligation.BillObligation -> it.status.bill.amount
                                    is UnifiedObligation.DebtObligation -> it.status.debt.minimumPayment
                                }
                            }
                            item(key = "section_due_this_cycle_$keyPrefix") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 6.dp, bottom = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Due This Cycle (${dueThisCycle.size})",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = ColorWarning
                                    )
                                    Text(
                                        text = currencyFormat.format(dueSum),
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            items(dueThisCycle, key = { "${keyPrefix}_due_${it.id}" }) { item ->
                                ObligationRow(item)
                            }
                        }
                        if (upcomingLater.isNotEmpty()) {
                            val laterSum = upcomingLater.sumOf {
                                when (it) {
                                    is UnifiedObligation.BillObligation -> it.status.bill.amount
                                    is UnifiedObligation.DebtObligation -> it.status.debt.minimumPayment
                                }
                            }
                            item(key = "section_upcoming_later_$keyPrefix") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp, bottom = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Upcoming Later (${upcomingLater.size})",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = currencyFormat.format(laterSum),
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            items(upcomingLater, key = { "${keyPrefix}_later_${it.id}" }) { item ->
                                ObligationRow(item)
                            }
                        }
                    } else {
                        items(activeItems, key = { "${keyPrefix}_${it.id}" }) { item ->
                            ObligationRow(item)
                        }
                    }

                    if (settledItems.isNotEmpty()) {
                        item(key = "settled_header_$keyPrefix") {
                            SettledGroupHeader(
                                count = settledItems.size,
                                expanded = showSettledSection,
                                onToggle = { showSettledSection = !showSettledSection }
                            )
                        }
                        if (showSettledSection) {
                            items(settledItems, key = { "${keyPrefix}_settled_${it.id}" }) { item ->
                                ObligationRow(item)
                            }
                        }
                    }
                }
            } else {
                // --- WHAT-IF PROJECTIONS SANDBOX VIEW ---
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

            item { Spacer(modifier = Modifier.height(96.dp)) }
        }
    }

    // Bottom sheet & popup dialogs controlled by the state variables above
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
                if (status.isPaidThisCycle) {
                    pendingUnmarkBillStatus = status
                } else {
                    viewModel.onEvent(DebtsCashFlowUiEvent.ToggleBillPaid(status.bill, status.actionTargetDate))
                }
            },
            onEditBill = {
                selectedBillIdForSheet = null
                billToEdit = status.bill
            },
            onDeleteBill = {
                selectedBillIdForSheet = null
                billToDelete = status.bill
            },
            onUndoLastPaid = status.lastSettledDate?.let { settledDate ->
                {
                    viewModel.onEvent(DebtsCashFlowUiEvent.ToggleBillPaid(status.bill, settledDate))
                }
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
            onConfirm = { actualAmount, feeAmount, updateRecurringDefault ->
                viewModel.onEvent(
                    DebtsCashFlowUiEvent.PayBill(
                        bill = status.bill,
                        targetDate = status.actionTargetDate,
                        paymentAmount = actualAmount,
                        updateRecurringAmount = updateRecurringDefault,
                        feeAmount = feeAmount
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

    debtStatusToPay?.let { status ->
        PayDebtDialog(
            debt = status.debt,
            currencyFormat = currencyFormat,
            onDismiss = { debtStatusToPay = null },
            onConfirmPayment = { amount, feeAmount ->
                viewModel.onEvent(
                    DebtsCashFlowUiEvent.PayDebt(
                        debt = status.debt,
                        paymentAmount = amount,
                        targetDate = status.actionTargetDate,
                        feeAmount = feeAmount
                    )
                )
                debtStatusToPay = null
            }
        )
    }

    // Confirmation dialog before un-marking an already-paid recurring bill.
    pendingUnmarkBillStatus?.let { status ->
        AlertDialog(
            onDismissRequest = { pendingUnmarkBillStatus = null },
            title = { Text("Mark as Unpaid?") },
            text = {
                Text(
                    "Are you sure you want to mark \"${status.bill.name}\" as unpaid for this cycle? Any linked payment transaction will also be reverted."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.onEvent(DebtsCashFlowUiEvent.ToggleBillPaid(status.bill, status.actionTargetDate))
                        pendingUnmarkBillStatus = null
                    }
                ) {
                    Text("Mark Unpaid")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingUnmarkBillStatus = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Confirmation dialog before un-marking an already-paid debt cycle.
    pendingUnmarkDebtStatus?.let { status ->
        AlertDialog(
            onDismissRequest = { pendingUnmarkDebtStatus = null },
            title = { Text("Mark as Unpaid?") },
            text = {
                Text("Are you sure you want to mark \"${status.debt.name}\" as unpaid for this cycle?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.onEvent(DebtsCashFlowUiEvent.ToggleDebtPaid(status.debt, status.actionTargetDate))
                        pendingUnmarkDebtStatus = null
                    }
                ) {
                    Text("Mark Unpaid")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingUnmarkDebtStatus = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

/**
 * Top summary hero card on `DebtsScreen`: shows total monthly fixed obligations ("Fixed Nut"),
 * monthly bills vs. debt minimums split, this month's settlement progress bar, per-check reserve,
 * and total remaining debt balance.
 */
@OptIn(ExperimentalLayoutApi::class)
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )
                // Tapping this urgency pill jumps directly to the "Before Payday" filter tab.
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
                            color = pillColor,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = currencyFormat.format(summary.totalMonthlyFixedNut) + "/mo",
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Bills ${currencyFormat.format(summary.totalMonthlyBillsNormalized)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "•",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Debt Mins ${currencyFormat.format(summary.totalMonthlyDebtMinimums)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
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
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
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
                            ),
                            maxLines = 1,
                            softWrap = false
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
                            maxLines = 2
                        )
                        Text(
                            text = if (summary.dueBeforeNextPaycheckCount > 0) {
                                "${currencyFormat.format(summary.dueBeforeNextPaycheckTotal)} due before $nextPayStr"
                            } else {
                                "Clear before $nextPayStr"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = if (summary.dueBeforeNextPaycheckCount > 0) ColorWarning else ColorIncome,
                            maxLines = 2,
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
                            maxLines = 2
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
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * Clickable accordion header that expands or collapses the "Settled This Cycle" section at the
 * bottom of the obligations list.
 */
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
