/**
 * ============================================================================
 * CashFlowScreen.kt — The Main "Cash Flow" Tab Coordinator
 * ============================================================================
 *
 * WHAT THIS FILE IS IN EVERYDAY TERMS:
 * Think of this file as the main stage manager for the Cash Flow tab. Instead
 * of drawing every calendar square, paycheck slider, or time-clock button
 * itself, it arranges the cards from the other files in this folder in top-to-
 * bottom order and opens the right popup dialog or bottom sheet whenever you
 * tap something. It also lets you switch between the "Cash Flow" planner view
 * and the "Transactions" list view using the top tabs.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Talks to `DebtsViewModel` (the brain that holds live financial data in a
 *   `StateFlow` and saves changes to phone storage). Whenever you tap a button,
 *   toggle a bill paid, or clock in/out, this screen sends an event to
 *   `DebtsViewModel.onEvent(...)`, which recalculates everything in the
 *   background and pushes fresh numbers back to the screen automatically.
 * - Talks to `TransactionsViewModel` when you switch to the "Transactions"
 *   sub-tab or tap a transaction to inspect/edit its details.
 * - Coordinates all the specialized cards and sheets in this folder:
 *   `CashFlowHeroCard`, `CashFlowQuickClockAndPayStrip`, `CashFlowCalendarCard`,
 *   `CashFlowCycleObligationsCard`, `CashFlowWageHoursCard`,
 *   `SafeToSpendBreakdownSheet`, `UnrecognizedNotificationsSheet`, and all the
 *   dialogs in `CashFlowDialogs.kt`.
 *
 * SAFE FOR BEGINNERS TO EDIT:
 * - Card spacing (`Arrangement.spacedBy(12.dp)`), screen padding (`16.dp`),
 *   menu item text labels, and icon choices.
 * - Reordering the `item(key = ...)` cards inside the `LazyColumn` if you want
 *   cards stacked in a different order.
 *
 * LEAVE ALONE UNLESS YOU KNOW KOTLIN/COMPOSE:
 * - `viewModel.onEvent(...)` calls and `uiState.collectAsState()` wiring.
 * - Popup visibility booleans (`showEditPaycheckDialog`, etc.) and their
 *   callback connections.
 * ============================================================================
 */
package com.example.financehome.ui.cashflow

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.TimePunchEntity
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.isBillPaidForDate
import com.example.financehome.domain.CycleFilterMode
import com.example.financehome.domain.ObligationType
import com.example.financehome.domain.PaycheckCalculator
import com.example.financehome.domain.UpcomingObligationItem
import com.example.financehome.ui.debts.DebtsCashFlowUiEvent
import com.example.financehome.ui.debts.DebtsViewModel
import com.example.financehome.ui.debts.PayDebtDialog
import com.example.financehome.ui.settings.SpendingThresholdDialog
import com.example.financehome.ui.transactions.TransactionDetailSheetHost
import com.example.financehome.ui.transactions.TransactionsContent
import com.example.financehome.ui.transactions.TransactionsViewModel
import com.example.financehome.util.DateTimeUtils
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * Defines the two sub-tabs shown at the top of the Cash Flow screen:
 * 1. CASH_FLOW: The paycheck, Safe-to-Spend, time clock, and bill calendar planner.
 * 2. TRANSACTIONS: The searchable list of logged expenses and income.
 * Safe to edit the display text labels ("Cash Flow", "Transactions") or icons.
 */
enum class CashFlowScreenTab(val label: String, val icon: ImageVector) {
    CASH_FLOW("Cash Flow", Icons.Default.CalendarMonth),
    TRANSACTIONS("Transactions", Icons.Default.ReceiptLong)
}

/**
 * The top-level Composable screen for the Cash Flow tab.
 *
 * Inputs:
 * - [viewModel]: `DebtsViewModel`, which supplies the live `uiState` (paycheck
 *   math, bills, debts, time punches, notifications) and handles user actions.
 * - [transactionsViewModel]: Supplies and edits the full transaction history
 *   shown on the Transactions sub-tab and when tapping a transaction row.
 * - [onNavigateToAddTransaction], [onNavigateToTravel], [onNavigateToDebts]:
 *   Navigation callbacks provided by the app's main router to jump to other screens.
 * - [initialTab]: Lets the caller open directly on Cash Flow or Transactions.
 * - [tabResetToken]: Incremented by navigation when an external caller wants to reset to [initialTab].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CashFlowScreen(
    viewModel: DebtsViewModel,
    transactionsViewModel: TransactionsViewModel,
    onNavigateToAddTransaction: () -> Unit = {},
    onNavigateToTravel: () -> Unit = {},
    onNavigateToDebts: () -> Unit = {},
    initialTab: CashFlowScreenTab = CashFlowScreenTab.CASH_FLOW,
    tabResetToken: Int = 0,
    modifier: Modifier = Modifier
) {
    // `rememberSaveable` keeps the active sub-tab alive across rotations and temporary navigation.
    var selectedScreenTab by rememberSaveable { mutableStateOf(initialTab) }
    // `LaunchedEffect(initialTab, tabResetToken)` syncs the tab when the app navigates here explicitly.
    LaunchedEffect(initialTab, tabResetToken) {
        selectedScreenTab = initialTab
    }
    var selectedTransactionForEdit by remember { mutableStateOf<Transaction?>(null) }

    // Subscribes to `DebtsViewModel`'s `StateFlow`. Whenever data changes in the
    // database (a bill is paid, a shift is punched, a rule is saved), `uiState`
    // updates automatically and Compose redraws only the affected cards.
    val uiState by viewModel.uiState.collectAsState()
    val transactionsUiState by transactionsViewModel.uiState.collectAsState()

    // Temporary "on/off" switches controlling which popup dialog or bottom sheet is visible.
    var showEditPaycheckDialog by remember { mutableStateOf(false) }
    var showEditWageDialog by remember { mutableStateOf(false) }
    var showEditShiftDialog by remember { mutableStateOf(false) }
    var editingShiftPunch by remember { mutableStateOf<TimePunchEntity?>(null) }
    var editingShiftInitialDate by remember { mutableStateOf<LocalDate?>(null) }
    var showLogPastPeriodDialog by remember { mutableStateOf(false) }
    var initialPastPeriodForDialog by remember { mutableStateOf<com.example.financehome.domain.WorkPayPeriod?>(null) }
    var showVerifyPaydayDialog by remember { mutableStateOf(false) }
    var showSpendingThresholdDialog by remember { mutableStateOf(false) }
    var showSafeToSpendBreakdown by remember { mutableStateOf(false) }
    var showPaycheckHoursSheet by remember { mutableStateOf(false) }
    var showUnrecognizedSheet by remember { mutableStateOf(false) }
    var showCustomDateRangePicker by remember { mutableStateOf(false) }
    var showCycleFilterMenu by remember { mutableStateOf(false) }
    var showTopBarEditMenu by remember { mutableStateOf(false) }
    var payingDebtTarget by remember { mutableStateOf<Pair<Debt, LocalDate?>?>(null) }
    // Holds a bill or debt awaiting user confirmation before reverting its PAID state to unpaid.
    var pendingUnmarkBillConfirm by remember { mutableStateOf<Pair<Bill, LocalDate>?>(null) }
    var pendingUnmarkDebtConfirm by remember { mutableStateOf<Pair<Debt, LocalDate>?>(null) }

    // Shared tap handler for bills and debts across the Hero breakdown, Calendar,
    // and Upcoming Obligations cards. Unpaid bills toggle immediately and unpaid debts
    // open `PayDebtDialog`; already-paid obligations ask for confirmation before unmarking.
    val handleObligationTap: (UpcomingObligationItem) -> Unit = { item ->
        if (item.type == ObligationType.BILL && item.originalBill != null) {
            val isPaid = item.isPaid ||
                (uiState.occurrences.isBillPaidForDate(item.originalBill.id, item.dueDate)
                    ?: item.originalBill.isPaidForDate(item.dueDate, LocalDate.now()))
            if (isPaid) {
                pendingUnmarkBillConfirm = item.originalBill to item.dueDate
            } else {
                viewModel.onEvent(DebtsCashFlowUiEvent.ToggleBillPaid(item.originalBill, item.dueDate))
            }
        } else if (item.type == ObligationType.DEBT && item.originalDebt != null) {
            val isPaid = item.isPaid || item.originalDebt.isPaidForDate(item.dueDate, LocalDate.now())
            if (isPaid) {
                pendingUnmarkDebtConfirm = item.originalDebt to item.dueDate
            } else {
                payingDebtTarget = item.originalDebt to item.dueDate
            }
        }
    }

    // Formats dollar amounts cleanly (for example, "$1,250.00").
    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale.US) }

    // `Scaffold` provides the standard page frame (holding the floating "+"
    // Add Transaction button on both sub-tabs and padding around the main content).
    Scaffold(
        floatingActionButton = {
            if (selectedScreenTab == CashFlowScreenTab.CASH_FLOW ||
                selectedScreenTab == CashFlowScreenTab.TRANSACTIONS
            ) {
                FloatingActionButton(
                    onClick = onNavigateToAddTransaction,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add Transaction")
                }
            }
        },
        modifier = modifier
    ) { innerPadding ->
        // `Column` stacks the tab bar, the filter/action bar, and the scrollable cards top-to-bottom.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Top segmented switcher between "Cash Flow" and "Transactions".
            TabRow(
                selectedTabIndex = selectedScreenTab.ordinal,
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                contentColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(12.dp))
            ) {
                CashFlowScreenTab.values().forEach { tab ->
                    Tab(
                        selected = selectedScreenTab == tab,
                        onClick = { selectedScreenTab = tab },
                        text = {
                            // `Row` places the tab icon and label side-by-side.
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(tab.icon, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text(
                                    text = tab.label,
                                    fontWeight = if (selectedScreenTab == tab) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    )
                }
            }

            if (selectedScreenTab == CashFlowScreenTab.CASH_FLOW) {
                // Action toolbar directly below the tabs:
                // Left side = Cycle Filter chip (Pay Period / Calendar Month / Custom Range).
                // Right side = Notification review bell, Work Travel button, Settings menu, and "+" Add Transaction.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box {
                        val cycleLabel = when (uiState.cycleFilterState.mode) {
                            CycleFilterMode.PAY_PERIOD -> "Pay Period"
                            CycleFilterMode.CALENDAR_MONTH -> "Calendar Month"
                            CycleFilterMode.CUSTOM_RANGE -> "Custom Range"
                        }
                        FilterChip(
                            selected = uiState.cycleFilterState.mode != CycleFilterMode.PAY_PERIOD,
                            onClick = { showCycleFilterMenu = true },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.FilterList,
                                    contentDescription = "Cycle Filter",
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text(cycleLabel, style = MaterialTheme.typography.labelMedium) }
                        )
                        // Dropdown lets you tell `DebtsViewModel` which date window to analyze.
                        DropdownMenu(
                            expanded = showCycleFilterMenu,
                            onDismissRequest = { showCycleFilterMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Pay Period") },
                                leadingIcon = {
                                    if (uiState.cycleFilterState.mode == CycleFilterMode.PAY_PERIOD) {
                                        Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    }
                                },
                                onClick = {
                                    viewModel.onEvent(DebtsCashFlowUiEvent.SetCycleFilterMode(CycleFilterMode.PAY_PERIOD))
                                    showCycleFilterMenu = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Calendar Month") },
                                leadingIcon = {
                                    if (uiState.cycleFilterState.mode == CycleFilterMode.CALENDAR_MONTH) {
                                        Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    }
                                },
                                onClick = {
                                    viewModel.onEvent(DebtsCashFlowUiEvent.SetCycleFilterMode(CycleFilterMode.CALENDAR_MONTH))
                                    showCycleFilterMenu = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Custom Range...") },
                                leadingIcon = {
                                    if (uiState.cycleFilterState.mode == CycleFilterMode.CUSTOM_RANGE) {
                                        Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    } else {
                                        Icon(Icons.Default.DateRange, contentDescription = null)
                                    }
                                },
                                onClick = {
                                    viewModel.onEvent(DebtsCashFlowUiEvent.SetCycleFilterMode(CycleFilterMode.CUSTOM_RANGE))
                                    showCycleFilterMenu = false
                                    showCustomDateRangePicker = true
                                }
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        // Bell icon shows a red count badge when bank alerts need manual review.
                        IconButton(onClick = { showUnrecognizedSheet = true }) {
                            if (uiState.unresolvedNotificationCount > 0) {
                                BadgedBox(
                                    badge = {
                                        Badge { Text(uiState.unresolvedNotificationCount.toString()) }
                                    }
                                ) {
                                    Icon(
                                        Icons.Default.NotificationsNone,
                                        contentDescription = "Unrecognized Notifications (${uiState.unresolvedNotificationCount})"
                                    )
                                }
                            } else {
                                Icon(
                                    Icons.Default.NotificationsNone,
                                    contentDescription = "Unrecognized Notifications"
                                )
                            }
                        }

                        // Airplane icon jumps to the Work Travel & Per Diem tracker screen.
                        IconButton(onClick = onNavigateToTravel) {
                            Icon(Icons.Default.FlightTakeoff, contentDescription = "Work Travel & Per Diem")
                        }

                        // Sliders icon opens a quick menu for Pay Schedule, Wage/Hours, and Spending Alert settings.
                        Box {
                            IconButton(onClick = { showTopBarEditMenu = true }) {
                                Icon(Icons.Default.Tune, contentDescription = "Paycheck & Budget Settings")
                            }
                            DropdownMenu(
                                expanded = showTopBarEditMenu,
                                onDismissRequest = { showTopBarEditMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Pay Schedule Settings") },
                                    leadingIcon = { Icon(Icons.Default.Event, contentDescription = null) },
                                    onClick = {
                                        showTopBarEditMenu = false
                                        showEditPaycheckDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Wage, Holiday & Hours") },
                                    leadingIcon = { Icon(Icons.Default.WorkOutline, contentDescription = null) },
                                    onClick = {
                                        showTopBarEditMenu = false
                                        showEditWageDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Buffer & Alert Thresholds") },
                                    leadingIcon = { Icon(Icons.Default.NotificationsActive, contentDescription = null) },
                                    onClick = {
                                        showTopBarEditMenu = false
                                        showSpendingThresholdDialog = true
                                    }
                                )
                            }
                        }
                    }
                }
            }

            when (selectedScreenTab) {
                CashFlowScreenTab.CASH_FLOW -> {
                    // `LazyColumn` is a scrollable vertical list that only draws the cards
                    // currently visible on screen; extra bottom padding prevents the FAB from
                    // covering the bottom obligation card.
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        contentPadding = PaddingValues(top = 6.dp, bottom = 84.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // 1. Unified Paycheck & Cycle Hero Card (Safe to Spend + Split Bar + 3 Metric Pills + Filter Pill)
                        item(key = "cash_flow_hero") {
                            CashFlowHeroCard(
                                breakdown = uiState.paycheckBreakdown,
                                config = uiState.paycheckConfig,
                                wageEstimate = uiState.wageEstimate,
                                safeToSpendStatus = uiState.safeToSpendStatus,
                                cycleSummary = uiState.cycleFinancialSummary,
                                spendingAlertConfig = uiState.spendingAlertConfig,
                                travelExtraIncluded = uiState.travelExtraIncomeIncluded,
                                currencyFormat = currencyFormat,
                                onEditPaycheck = { showEditPaycheckDialog = true },
                                onOpenBreakdown = { showSafeToSpendBreakdown = true },
                                onResetCycleFilter = {
                                    viewModel.onEvent(DebtsCashFlowUiEvent.SetCycleFilterMode(CycleFilterMode.PAY_PERIOD))
                                },
                                onEditCustomRange = { showCustomDateRangePicker = true }
                            )
                        }

                        // 2. Compact Inline Time Clock & Paycheck Strip (Tapping opens full Wage & Hours Modal Sheet)
                        item(key = "cash_flow_clock_pay_strip") {
                            CashFlowQuickClockAndPayStrip(
                                wageConfig = uiState.wageConfig,
                                wageEstimate = uiState.wageEstimate,
                                paycheckConfig = uiState.paycheckConfig,
                                travelCompensation = uiState.travelCompensation,
                                activeShift = uiState.activeShift,
                                recentPunches = uiState.timePunches,
                                todayWorkedHours = uiState.todayWorkedHours,
                                currencyFormat = currencyFormat,
                                onPunchShift = { viewModel.onEvent(DebtsCashFlowUiEvent.AdvanceShiftPunch) },
                                onOpenFullEstimator = { showPaycheckHoursSheet = true },
                                week1ClockedHours = uiState.week1ClockedHours,
                                week2ClockedHours = uiState.week2ClockedHours
                            )
                        }

                        // 3. Paydays & Due Dates Calendar
                        item(key = "cash_flow_calendar") {
                            CashFlowCalendarCard(
                                bills = uiState.bills,
                                debts = uiState.debts,
                                occurrences = uiState.occurrences,
                                paycheckConfig = uiState.paycheckConfig,
                                breakdown = uiState.paycheckBreakdown,
                                safeToSpendStatus = uiState.safeToSpendStatus,
                                wageEstimate = uiState.wageEstimate,
                                currencyFormat = currencyFormat,
                                wageConfig = uiState.wageConfig,
                                timePunches = uiState.timePunches,
                                travelWeeks = uiState.travelWeeks,
                                travelPayConfig = uiState.travelPayConfig,
                                onToggleBillPaid = { bill, date ->
                                    val isPaid = uiState.occurrences.isBillPaidForDate(bill.id, date)
                                        ?: bill.isPaidForDate(date, LocalDate.now())
                                    if (isPaid) {
                                        pendingUnmarkBillConfirm = bill to date
                                    } else {
                                        viewModel.onEvent(DebtsCashFlowUiEvent.ToggleBillPaid(bill, date))
                                    }
                                },
                                onToggleDebtPaid = { debt, date ->
                                    if (debt.isPaidForDate(date, LocalDate.now())) {
                                        pendingUnmarkDebtConfirm = debt to date
                                    } else {
                                        payingDebtTarget = debt to date
                                    }
                                },
                                onToggleObligationPaid = handleObligationTap
                            )
                        }

                        // 4. Concise Obligations Due This Pay Cycle (with Manage All link to Bills & Debt)
                        item(key = "cash_flow_cycle_obligations") {
                            CashFlowCycleObligationsCard(
                                breakdown = uiState.paycheckBreakdown,
                                currencyFormat = currencyFormat,
                                onToggleObligationPaid = handleObligationTap,
                                onManageAllObligations = onNavigateToDebts
                            )
                        }
                    }
                }
                CashFlowScreenTab.TRANSACTIONS -> {
                    TransactionsContent(
                        viewModel = transactionsViewModel,
                        onTransactionClick = { selectedTransactionForEdit = it }
                    )
                }
            }
        }
    }

    // Bottom sheet for viewing/editing any transaction tapped in the Transactions tab or breakdown sheets.
    TransactionDetailSheetHost(
        transaction = selectedTransactionForEdit,
        viewModel = transactionsViewModel,
        onDismiss = { selectedTransactionForEdit = null },
        onTransactionUpdated = { selectedTransactionForEdit = it }
    )

    // Popup to change pay frequency, typical take-home pay, anchor payday, and workweek start dates.
    if (showEditPaycheckDialog) {
        CashFlowEditPaycheckDialog(
            currentConfig = uiState.paycheckConfig,
            onDismiss = { showEditPaycheckDialog = false },
            onSave = { newConfig ->
                // Sends the updated schedule to `DebtsViewModel` so all pay periods recalculate.
                viewModel.onEvent(DebtsCashFlowUiEvent.UpdatePaycheckConfig(newConfig))
                showEditPaycheckDialog = false
            }
        )
    }

    // Popup to configure hourly rate, overtime, holiday pay, taxes, and current period hours.
    if (showEditWageDialog) {
        CashFlowEditWageDialog(
            currentConfig = uiState.wageConfig,
            frequency = uiState.paycheckConfig.frequency,
            onDismiss = { showEditWageDialog = false },
            onSave = { newConfig ->
                viewModel.onEvent(DebtsCashFlowUiEvent.UpdateWageConfig(newConfig))
                showEditWageDialog = false
            }
        )
    }

    // Popup to manually add, fix, or delete a Time Clock shift (clock in/lunch/clock out + PTO).
    if (showEditShiftDialog) {
        CashFlowEditShiftDialog(
            initialPunch = editingShiftPunch,
            recentPunches = uiState.timePunches,
            initialDate = editingShiftInitialDate,
            onDismiss = {
                showEditShiftDialog = false
                editingShiftInitialDate = null
            },
            onSave = { punch ->
                viewModel.onEvent(DebtsCashFlowUiEvent.SaveManualShiftPunch(punch))
                showEditShiftDialog = false
                editingShiftInitialDate = null
            },
            onDelete = { punch ->
                viewModel.onEvent(DebtsCashFlowUiEvent.DeleteShiftPunch(punch))
                showEditShiftDialog = false
                editingShiftInitialDate = null
            }
        )
    }

    // Popup to backfill or edit hours, holiday pay, and sick pay for an older ended pay period.
    if (showLogPastPeriodDialog) {
        CashFlowLogPastPeriodHoursDialog(
            paycheckConfig = uiState.paycheckConfig,
            existingHistoryGroups = uiState.shiftHistoryGroups,
            wageConfig = uiState.wageConfig,
            currencyFormat = currencyFormat,
            initialPeriod = initialPastPeriodForDialog,
            onDismiss = {
                showLogPastPeriodDialog = false
                initialPastPeriodForDialog = null
            },
            onSave = { submission ->
                viewModel.onEvent(
                    DebtsCashFlowUiEvent.SavePreviousPayPeriodHours(
                        period = submission.period,
                        week1Hours = submission.week1Hours,
                        week2Hours = submission.week2Hours,
                        notes = submission.notes,
                        week1HolidayHours = submission.week1HolidayHours,
                        week1HolidayPayAmount = submission.week1HolidayPayAmount,
                        week1SickHours = submission.week1SickHours,
                        week1SickPayAmount = submission.week1SickPayAmount,
                        week2HolidayHours = submission.week2HolidayHours,
                        week2HolidayPayAmount = submission.week2HolidayPayAmount,
                        week2SickHours = submission.week2SickHours,
                        week2SickPayAmount = submission.week2SickPayAmount
                    )
                )
                showLogPastPeriodDialog = false
                initialPastPeriodForDialog = null
            }
        )
    }

    // Popup to lock in the actual net paycheck deposited into your bank account.
    if (showVerifyPaydayDialog) {
        CashFlowVerifyPaydayDialog(
            estimatedNet = uiState.paycheckBreakdown.currentTakeHomePay,
            currencyFormat = currencyFormat,
            onDismiss = { showVerifyPaydayDialog = false },
            onConfirm = { actualNet ->
                viewModel.onEvent(DebtsCashFlowUiEvent.VerifyPaycheck(actualNet))
                showVerifyPaydayDialog = false
            }
        )
    }

    // Popup to set low-cushion warning dollar thresholds and test budget alerts.
    if (showSpendingThresholdDialog) {
        SpendingThresholdDialog(
            currentConfig = uiState.spendingAlertConfig,
            onDismiss = { showSpendingThresholdDialog = false },
            onSave = { updated ->
                viewModel.onEvent(DebtsCashFlowUiEvent.UpdateSpendingAlertConfig(updated))
                showSpendingThresholdDialog = false
            },
            onSendTestAlert = {
                viewModel.onEvent(DebtsCashFlowUiEvent.SendTestSpendingAlert)
            }
        )
    }

    // Full-screen-width bottom sheet showing the Safe-to-Spend math step-by-step.
    if (showSafeToSpendBreakdown) {
        SafeToSpendBreakdownSheet(
            summary = uiState.cycleFinancialSummary,
            status = uiState.safeToSpendStatus,
            currencyFormat = currencyFormat,
            onDismiss = { showSafeToSpendBreakdown = false },
            breakdown = uiState.paycheckBreakdown,
            spendingAlertConfig = uiState.spendingAlertConfig,
            travelExtraIncluded = uiState.travelExtraIncomeIncluded,
            onTransactionClick = { selectedTransactionForEdit = it },
            onToggleObligationPaid = handleObligationTap,
            onConfigureThreshold = {
                showSafeToSpendBreakdown = false
                showSpendingThresholdDialog = true
            },
            onEditPaycheck = {
                showSafeToSpendBreakdown = false
                showEditPaycheckDialog = true
            }
        )
    }

    // Full Paycheck, Hours & Time Clock bottom sheet opened by tapping the quick clock strip.
    if (showPaycheckHoursSheet) {
        ModalBottomSheet(
            onDismissRequest = { showPaycheckHoursSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 28.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Paycheck, Hours & Time Clock",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    IconButton(onClick = { showPaycheckHoursSheet = false }) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                // Hosts the full Wage & Hours editor, Time Clock controls, Travel payout, and Shift History.
                CashFlowWageHoursCard(
                    wageConfig = uiState.wageConfig,
                    wageEstimate = uiState.wageEstimate,
                    baselineEstimate = uiState.baselineWageEstimate,
                    paycheckConfig = uiState.paycheckConfig,
                    currencyFormat = currencyFormat,
                    onEditWage = { showEditWageDialog = true },
                    onEditPaySchedule = { showEditPaycheckDialog = true },
                    onAdjustW1 = { viewModel.onEvent(DebtsCashFlowUiEvent.AdjustWeek1Hours(it)) },
                    onAdjustW2 = { viewModel.onEvent(DebtsCashFlowUiEvent.AdjustWeek2Hours(it)) },
                    onVerifyPayday = { showVerifyPaydayDialog = true },
                    onResetPeriod = { viewModel.onEvent(DebtsCashFlowUiEvent.ResetPayPeriodHours) },
                    travelCompensation = uiState.travelCompensation,
                    activeShift = uiState.activeShift,
                    recentPunches = uiState.timePunches,
                    todayWorkedHours = uiState.todayWorkedHours,
                    cycleWorkedHours = uiState.cycleWorkedHours,
                    onSetWeekWorkedHours = { weekNum, workedHrs ->
                        viewModel.onEvent(DebtsCashFlowUiEvent.SetWeekHoursDirect(weekNum, workedHrs))
                    },
                    onSetWeekHolidayInputs = { weekNum, holHrs, holBonus ->
                        viewModel.onEvent(DebtsCashFlowUiEvent.SetWeekHolidayInputs(weekNum, holHrs, holBonus))
                    },
                    onSetWeekPtoInputs = { weekNum, holHrs, sickHrs ->
                        viewModel.onEvent(DebtsCashFlowUiEvent.SetWeekPtoInputs(weekNum, holHrs, sickHrs))
                    },
                    onPunchShift = { viewModel.onEvent(DebtsCashFlowUiEvent.AdvanceShiftPunch) },
                    onResetActiveShift = { viewModel.onEvent(DebtsCashFlowUiEvent.ResetActiveShift) },
                    onEditShiftPunch = { punch ->
                        editingShiftPunch = punch
                        editingShiftInitialDate = null
                        showEditShiftDialog = true
                    },
                    shiftHistoryGroups = uiState.shiftHistoryGroups,
                    onLogPastPeriodHours = { period ->
                        initialPastPeriodForDialog = period
                        showLogPastPeriodDialog = true
                    },
                    week1ClockedHours = uiState.week1ClockedHours,
                    week2ClockedHours = uiState.week2ClockedHours,
                    onFixWeekPunch = { weekNum, defaultDate ->
                        val workPeriod = PaycheckCalculator.getActiveWorkPeriod(uiState.paycheckConfig, LocalDate.now())
                        val weekStartEpoch = if (weekNum == 2 && workPeriod.week2Start != null) {
                            workPeriod.week2Start.toEpochDay()
                        } else {
                            workPeriod.week1Start.toEpochDay()
                        }
                        val weekEndEpoch = if (weekNum == 2 && workPeriod.week2End != null) {
                            workPeriod.week2End.toEpochDay()
                        } else {
                            workPeriod.week1End.toEpochDay()
                        }
                        val latestInWeek = uiState.timePunches.firstOrNull {
                            it.shiftDateEpochDay in weekStartEpoch until weekEndEpoch
                        }
                        editingShiftPunch = latestInWeek
                        editingShiftInitialDate = if (latestInWeek == null) defaultDate else null
                        showEditShiftDialog = true
                    }
                )
            }
        }
    }

    // Bottom sheet for reviewing bank/card notifications that couldn't be auto-categorized.
    if (showUnrecognizedSheet) {
        UnrecognizedNotificationsSheet(
            notifications = uiState.unrecognizedNotifications,
            currencyFormat = currencyFormat,
            onDismiss = { showUnrecognizedSheet = false },
            onLogTransaction = { id, amount, merchant, category, isDiscretionary, type ->
                viewModel.onEvent(
                    DebtsCashFlowUiEvent.LogUnrecognizedAsTransaction(
                        notificationId = id,
                        amount = amount,
                        merchant = merchant,
                        category = category,
                        isDiscretionary = isDiscretionary,
                        type = type
                    )
                )
            },
            onCreateRule = { pattern, category, isDiscretionary, id ->
                viewModel.onEvent(DebtsCashFlowUiEvent.CreateRuleFromUnrecognized(pattern, category, isDiscretionary, id))
            },
            onDismissNotification = { id ->
                viewModel.onEvent(DebtsCashFlowUiEvent.ResolveUnrecognizedNotification(id))
            },
            availableCategories = transactionsUiState.availableCategories,
            onDismissAll = {
                viewModel.onEvent(DebtsCashFlowUiEvent.ResolveAllUnrecognizedNotifications)
            }
        )
    }

    // Confirmation dialog before reverting an already-paid bill back to unpaid.
    pendingUnmarkBillConfirm?.let { (bill, targetDate) ->
        AlertDialog(
            onDismissRequest = { pendingUnmarkBillConfirm = null },
            title = { Text("Mark as Unpaid?") },
            text = {
                Text(
                    "Are you sure you want to mark \"${bill.name}\" as unpaid? Any linked payment transaction for this date will also be reverted."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.onEvent(DebtsCashFlowUiEvent.ToggleBillPaid(bill, targetDate))
                        pendingUnmarkBillConfirm = null
                    }
                ) {
                    Text("Mark Unpaid")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingUnmarkBillConfirm = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Confirmation dialog before reverting an already-paid debt cycle back to unpaid.
    pendingUnmarkDebtConfirm?.let { (debt, targetDate) ->
        AlertDialog(
            onDismissRequest = { pendingUnmarkDebtConfirm = null },
            title = { Text("Mark as Unpaid?") },
            text = {
                Text("Are you sure you want to mark \"${debt.name}\" as unpaid for this cycle?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.onEvent(DebtsCashFlowUiEvent.ToggleDebtPaid(debt, targetDate))
                        pendingUnmarkDebtConfirm = null
                    }
                ) {
                    Text("Mark Unpaid")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingUnmarkDebtConfirm = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Popup shown when tapping an unpaid debt so you can enter/confirm the payment amount.
    payingDebtTarget?.let { (debt, targetDate) ->
        PayDebtDialog(
            debt = debt,
            currencyFormat = currencyFormat,
            onDismiss = { payingDebtTarget = null },
            onConfirmPayment = { amount, feeAmount ->
                viewModel.onEvent(DebtsCashFlowUiEvent.PayDebt(debt, amount, targetDate, feeAmount))
                payingDebtTarget = null
            }
        )
    }

    // Calendar date-range picker shown when "Custom Range..." is chosen in the Cycle Filter menu.
    if (showCustomDateRangePicker) {
        val initialStartMillis = uiState.cycleFilterState.customStartDate?.let {
            DateTimeUtils.toStartOfDayMillis(it, ZoneId.of("UTC"))
        }
        val initialEndMillis = uiState.cycleFilterState.customEndDate?.let {
            DateTimeUtils.toStartOfDayMillis(it, ZoneId.of("UTC"))
        }
        val dateRangePickerState = rememberDateRangePickerState(
            initialSelectedStartDateMillis = initialStartMillis,
            initialSelectedEndDateMillis = initialEndMillis
        )
        DatePickerDialog(
            onDismissRequest = { showCustomDateRangePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val startMillis = dateRangePickerState.selectedStartDateMillis
                        val endMillis = dateRangePickerState.selectedEndDateMillis
                        if (startMillis != null && endMillis != null) {
                            val start = DateTimeUtils.toLocalDate(startMillis, ZoneId.of("UTC"))
                            val end = DateTimeUtils.toLocalDate(endMillis, ZoneId.of("UTC"))
                            viewModel.onEvent(DebtsCashFlowUiEvent.SetCustomCycleRange(start, end))
                        }
                        showCustomDateRangePicker = false
                    },
                    enabled = dateRangePickerState.selectedStartDateMillis != null && dateRangePickerState.selectedEndDateMillis != null
                ) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = { showCustomDateRangePicker = false }) { Text("Cancel") }
            }
        ) {
            DateRangePicker(
                state = dateRangePickerState,
                title = {
                    Text(
                        text = "Select Date Range",
                        modifier = Modifier.padding(start = 24.dp, top = 16.dp),
                        style = MaterialTheme.typography.titleMedium
                    )
                },
                headline = {
                    Text(
                        text = "Filter Transactions & Obligations",
                        modifier = Modifier.padding(start = 24.dp, bottom = 12.dp),
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                modifier = Modifier.weight(1f)
            )
        }
    }
}
