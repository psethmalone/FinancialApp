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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.financehome.data.model.TimePunchEntity
import com.example.financehome.data.model.Transaction
import com.example.financehome.domain.CycleFilterMode
import com.example.financehome.domain.ObligationType
import com.example.financehome.ui.debts.DebtsCashFlowUiEvent
import com.example.financehome.ui.debts.DebtsViewModel
import com.example.financehome.ui.settings.SpendingThresholdDialog
import com.example.financehome.ui.transactions.TransactionDetailSheetHost
import com.example.financehome.ui.transactions.TransactionsContent
import com.example.financehome.ui.transactions.TransactionsViewModel
import com.example.financehome.util.DateTimeUtils
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

enum class CashFlowScreenTab(val label: String, val icon: ImageVector) {
    CASH_FLOW("Cash Flow", Icons.Default.CalendarMonth),
    TRANSACTIONS("Transactions", Icons.Default.ReceiptLong)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CashFlowScreen(
    viewModel: DebtsViewModel,
    transactionsViewModel: TransactionsViewModel,
    onNavigateToAddTransaction: () -> Unit = {},
    onNavigateToTravel: () -> Unit = {},
    onNavigateToDebts: () -> Unit = {},
    initialTab: CashFlowScreenTab = CashFlowScreenTab.CASH_FLOW,
    modifier: Modifier = Modifier
) {
    var selectedScreenTab by remember { mutableStateOf(initialTab) }
    LaunchedEffect(initialTab) {
        selectedScreenTab = initialTab
    }
    var selectedTransactionForEdit by remember { mutableStateOf<Transaction?>(null) }

    val uiState by viewModel.uiState.collectAsState()

    var showEditPaycheckDialog by remember { mutableStateOf(false) }
    var showEditWageDialog by remember { mutableStateOf(false) }
    var showEditShiftDialog by remember { mutableStateOf(false) }
    var editingShiftPunch by remember { mutableStateOf<TimePunchEntity?>(null) }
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

    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale.US) }

    Scaffold(
        floatingActionButton = {
            if (selectedScreenTab == CashFlowScreenTab.TRANSACTIONS) {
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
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

                        IconButton(onClick = onNavigateToTravel) {
                            Icon(Icons.Default.FlightTakeoff, contentDescription = "Work Travel & Per Diem")
                        }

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

                        IconButton(onClick = onNavigateToAddTransaction) {
                            Icon(Icons.Default.Add, contentDescription = "Add Transaction")
                        }
                    }
                }
            }

            when (selectedScreenTab) {
                CashFlowScreenTab.CASH_FLOW -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp),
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
                                onOpenFullEstimator = { showPaycheckHoursSheet = true }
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
                                onToggleBillPaid = { bill, date ->
                                    viewModel.onEvent(DebtsCashFlowUiEvent.ToggleBillPaid(bill, date))
                                },
                                onToggleDebtPaid = { debt, date ->
                                    viewModel.onEvent(DebtsCashFlowUiEvent.ToggleDebtPaid(debt, date))
                                },
                                onToggleObligationPaid = { item ->
                                    if (item.type == ObligationType.BILL && item.originalBill != null) {
                                        viewModel.onEvent(DebtsCashFlowUiEvent.ToggleBillPaid(item.originalBill, item.dueDate))
                                    } else if (item.type == ObligationType.DEBT && item.originalDebt != null) {
                                        viewModel.onEvent(DebtsCashFlowUiEvent.ToggleDebtPaid(item.originalDebt, item.dueDate))
                                    }
                                }
                            )
                        }

                        // 4. Concise Obligations Due This Pay Cycle (with Manage All link to Bills & Debt)
                        item(key = "cash_flow_cycle_obligations") {
                            CashFlowCycleObligationsCard(
                                breakdown = uiState.paycheckBreakdown,
                                currencyFormat = currencyFormat,
                                onToggleObligationPaid = { item ->
                                    if (item.type == ObligationType.BILL && item.originalBill != null) {
                                        viewModel.onEvent(DebtsCashFlowUiEvent.ToggleBillPaid(item.originalBill, item.dueDate))
                                    } else if (item.type == ObligationType.DEBT && item.originalDebt != null) {
                                        viewModel.onEvent(DebtsCashFlowUiEvent.ToggleDebtPaid(item.originalDebt, item.dueDate))
                                    }
                                },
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

    TransactionDetailSheetHost(
        transaction = selectedTransactionForEdit,
        viewModel = transactionsViewModel,
        onDismiss = { selectedTransactionForEdit = null },
        onTransactionUpdated = { selectedTransactionForEdit = it }
    )

    if (showEditPaycheckDialog) {
        CashFlowEditPaycheckDialog(
            currentConfig = uiState.paycheckConfig,
            onDismiss = { showEditPaycheckDialog = false },
            onSave = { newConfig ->
                viewModel.onEvent(DebtsCashFlowUiEvent.UpdatePaycheckConfig(newConfig))
                showEditPaycheckDialog = false
            }
        )
    }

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

    if (showEditShiftDialog) {
        CashFlowEditShiftDialog(
            initialPunch = editingShiftPunch,
            recentPunches = uiState.timePunches,
            onDismiss = { showEditShiftDialog = false },
            onSave = { punch ->
                viewModel.onEvent(DebtsCashFlowUiEvent.SaveManualShiftPunch(punch))
                showEditShiftDialog = false
            },
            onDelete = { punch ->
                viewModel.onEvent(DebtsCashFlowUiEvent.DeleteShiftPunch(punch))
                showEditShiftDialog = false
            }
        )
    }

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

    if (showVerifyPaydayDialog) {
        CashFlowVerifyPaydayDialog(
            estimatedNet = uiState.wageEstimate.effectiveTakeHomePay,
            currencyFormat = currencyFormat,
            onDismiss = { showVerifyPaydayDialog = false },
            onConfirm = { actualNet ->
                viewModel.onEvent(DebtsCashFlowUiEvent.VerifyPaycheck(actualNet))
                showVerifyPaydayDialog = false
            }
        )
    }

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
            onToggleObligationPaid = { item ->
                if (item.type == ObligationType.BILL && item.originalBill != null) {
                    viewModel.onEvent(DebtsCashFlowUiEvent.ToggleBillPaid(item.originalBill, item.dueDate))
                } else if (item.type == ObligationType.DEBT && item.originalDebt != null) {
                    viewModel.onEvent(DebtsCashFlowUiEvent.ToggleDebtPaid(item.originalDebt, item.dueDate))
                }
            },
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
                    onPunchShift = { viewModel.onEvent(DebtsCashFlowUiEvent.AdvanceShiftPunch) },
                    onResetActiveShift = { viewModel.onEvent(DebtsCashFlowUiEvent.ResetActiveShift) },
                    onEditShiftPunch = { punch ->
                        editingShiftPunch = punch
                        showEditShiftDialog = true
                    },
                    shiftHistoryGroups = uiState.shiftHistoryGroups,
                    onLogPastPeriodHours = { period ->
                        initialPastPeriodForDialog = period
                        showLogPastPeriodDialog = true
                    }
                )
            }
        }
    }

    if (showUnrecognizedSheet) {
        UnrecognizedNotificationsSheet(
            notifications = uiState.unrecognizedNotifications,
            currencyFormat = currencyFormat,
            onDismiss = { showUnrecognizedSheet = false },
            onLogTransaction = { id, amount, merchant, category, isDiscretionary ->
                viewModel.onEvent(DebtsCashFlowUiEvent.LogUnrecognizedAsTransaction(id, amount, merchant, category, isDiscretionary))
            },
            onCreateRule = { pattern, category, isDiscretionary, id ->
                viewModel.onEvent(DebtsCashFlowUiEvent.CreateRuleFromUnrecognized(pattern, category, isDiscretionary, id))
            },
            onDismissNotification = { id ->
                viewModel.onEvent(DebtsCashFlowUiEvent.ResolveUnrecognizedNotification(id))
            }
        )
    }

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
