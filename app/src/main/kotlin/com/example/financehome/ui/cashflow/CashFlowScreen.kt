package com.example.financehome.ui.cashflow

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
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
    var showVerifyPaydayDialog by remember { mutableStateOf(false) }
    var showSpendingThresholdDialog by remember { mutableStateOf(false) }
    var showSafeToSpendBreakdown by remember { mutableStateOf(false) }
    var showUnrecognizedSheet by remember { mutableStateOf(false) }
    var showCustomDateRangePicker by remember { mutableStateOf(false) }

    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale.US) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (selectedScreenTab == CashFlowScreenTab.CASH_FLOW) "Cash Flow & Payday" else "Transactions",
                        fontWeight = FontWeight.Bold
                    )
                },
                actions = {
                    if (selectedScreenTab == CashFlowScreenTab.CASH_FLOW) {
                        if (uiState.unresolvedNotificationCount > 0) {
                            IconButton(onClick = { showUnrecognizedSheet = true }) {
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
                            }
                        }
                        IconButton(onClick = onNavigateToTravel) {
                            Icon(Icons.Default.FlightTakeoff, contentDescription = "Work Travel & Per Diem")
                        }
                        IconButton(onClick = { showSpendingThresholdDialog = true }) {
                            Icon(Icons.Default.NotificationsActive, contentDescription = "Spending Alert Thresholds")
                        }
                        IconButton(onClick = { showEditWageDialog = true }) {
                            Icon(Icons.Default.Tune, contentDescription = "Wage & Payday Settings")
                        }
                    } else {
                        IconButton(onClick = onNavigateToAddTransaction) {
                            Icon(Icons.Default.Add, contentDescription = "Add Transaction")
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onNavigateToAddTransaction,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Transaction")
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

            when (selectedScreenTab) {
                CashFlowScreenTab.CASH_FLOW -> {
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        SegmentedButton(
                            selected = uiState.cycleFilterState.mode == CycleFilterMode.PAY_PERIOD,
                            onClick = { viewModel.onEvent(DebtsCashFlowUiEvent.SetCycleFilterMode(CycleFilterMode.PAY_PERIOD)) },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 3),
                            label = { Text("Pay Period", maxLines = 1, style = MaterialTheme.typography.labelSmall) }
                        )
                        SegmentedButton(
                            selected = uiState.cycleFilterState.mode == CycleFilterMode.CALENDAR_MONTH,
                            onClick = { viewModel.onEvent(DebtsCashFlowUiEvent.SetCycleFilterMode(CycleFilterMode.CALENDAR_MONTH)) },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 3),
                            label = { Text("Month", maxLines = 1, style = MaterialTheme.typography.labelSmall) }
                        )
                        SegmentedButton(
                            selected = uiState.cycleFilterState.mode == CycleFilterMode.CUSTOM_RANGE,
                            onClick = {
                                viewModel.onEvent(DebtsCashFlowUiEvent.SetCycleFilterMode(CycleFilterMode.CUSTOM_RANGE))
                                showCustomDateRangePicker = true
                            },
                            shape = SegmentedButtonDefaults.itemShape(index = 2, count = 3),
                            label = { Text("Custom", maxLines = 1, style = MaterialTheme.typography.labelSmall) }
                        )
                    }

                    if (uiState.cycleFilterState.mode == CycleFilterMode.CUSTOM_RANGE) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Custom: ${uiState.cycleFilterState.customStartDate ?: LocalDate.now()} → ${uiState.cycleFilterState.customEndDate ?: LocalDate.now()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                            TextButton(onClick = { showCustomDateRangePicker = true }) {
                                Icon(Icons.Default.DateRange, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Select Dates", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

                    AnimatedVisibility(visible = uiState.unresolvedNotificationCount > 0) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                                .clickable { showUnrecognizedSheet = true },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    Icons.Default.NotificationsActive,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(24.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${uiState.unresolvedNotificationCount} Unparsed Bank Notification${if (uiState.unresolvedNotificationCount > 1) "s" else ""}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    Text(
                                        text = "Tap to review, quickly log expense, or teach merchant rules",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                                    )
                                }
                                Icon(
                                    Icons.Default.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        contentPadding = PaddingValues(top = 8.dp, bottom = 80.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // 1. Consolidated Cash Flow Summary Card (Payday, Expected Deposit, Cushion, Safe-to-Spend)
                        item {
                            CashFlowSummaryCard(
                                breakdown = uiState.paycheckBreakdown,
                                config = uiState.paycheckConfig,
                                wageEstimate = uiState.wageEstimate,
                                baselineEstimate = uiState.baselineWageEstimate,
                                safeToSpendStatus = uiState.safeToSpendStatus,
                                travelExtraIncluded = uiState.travelExtraIncomeIncluded,
                                currencyFormat = currencyFormat,
                                onEditPaycheck = { showEditPaycheckDialog = true },
                                onConfigureThreshold = { showSpendingThresholdDialog = true },
                                onSafeToSpendClick = { showSafeToSpendBreakdown = true }
                            )
                        }

                        // 2. Window Spending Card (Fixed, Discretionary & Refundable with Modal Drill-Down)
                        item {
                            CycleSpendingSummaryCard(
                                summary = uiState.cycleFinancialSummary,
                                currencyFormat = currencyFormat,
                                onTransactionClick = { selectedTransactionForEdit = it },
                                onSwitchToMonthView = {
                                    viewModel.onEvent(DebtsCashFlowUiEvent.SetCycleFilterMode(CycleFilterMode.CALENDAR_MONTH))
                                },
                                onLogTransaction = onNavigateToAddTransaction
                            )
                        }

                        // 3. Interactive Paydays & Due Dates Calendar + Progressive Paycheck Schedule Sheet
                        item {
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

                        // 4. Paycheck Allocation Card
                        item {
                            CashFlowPaycheckPlannerCard(
                                breakdown = uiState.paycheckBreakdown,
                                config = uiState.paycheckConfig,
                                safeToSpendStatus = uiState.safeToSpendStatus,
                                currencyFormat = currencyFormat,
                                onEditPaycheck = { showEditPaycheckDialog = true },
                                onToggleObligationPaid = { item ->
                                    if (item.type == ObligationType.BILL && item.originalBill != null) {
                                        viewModel.onEvent(DebtsCashFlowUiEvent.ToggleBillPaid(item.originalBill, item.dueDate))
                                    } else if (item.type == ObligationType.DEBT && item.originalDebt != null) {
                                        viewModel.onEvent(DebtsCashFlowUiEvent.ToggleDebtPaid(item.originalDebt))
                                    }
                                }
                            )
                        }

                        // 6. Weekly Wage, Holiday Pay, Travel Comp & Time Clock Card
                        item {
                            CashFlowWageHoursCard(
                                wageConfig = uiState.wageConfig,
                                wageEstimate = uiState.wageEstimate,
                                baselineEstimate = uiState.baselineWageEstimate,
                                paycheckConfig = uiState.paycheckConfig,
                                currencyFormat = currencyFormat,
                                onEditWage = { showEditWageDialog = true },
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
                                }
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
            onDismiss = { showSafeToSpendBreakdown = false }
        )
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
